'use strict';

/*
 * Interop check of the app's ESPHome server against the adapters' own client code. Started by the JVM test
 * `SatelliteInteropTest` (app/src/test), which runs the real EspHomeDevice on localhost; not meant to be run alone.
 *
 * Two clients at the same time, like in a real installation:
 *  1. "voice": a raw socket that performs the handshake of ioBroker.assistant (src/lib/voice/esphome.ts, handshake()):
 *     Hello(1.10) → AuthenticationRequest → DeviceInfoRequest → ListEntitiesRequest → SubscribeStatesRequest →
 *     SubscribeVoiceAssistantRequest{subscribe, flags=API_AUDIO} → VoiceAssistantConfigurationRequest.
 *  2. "display": ioBroker.satellite-display's own lib/satellite.js (SatelliteLink over @2colors/esphome-native-api):
 *     connect, list actions, reach `ready`, call every mandatory tile action (plus page_title) with the arguments the
 *     adapter sends, receive the `esphome.tile_input` event of a touch the JVM side makes on the real display core.
 *
 * Environment: SAT_PORT (server port), SAT_DISPLAY_DIR (clone of ioBroker.satellite-display with node_modules).
 * Output: one JSON object per line on stdout ({step: ...}); exit code 0 = all steps passed.
 */

const net = require('node:net');
const path = require('node:path');

const port = Number(process.env.SAT_PORT);
const displayDir = process.env.SAT_DISPLAY_DIR;
const TIMEOUT_MS = Number(process.env.SAT_TIMEOUT_MS || 30000);

function out(obj) {
    process.stdout.write(`${JSON.stringify(obj)}\n`);
}

function fail(reason) {
    out({ step: 'fail', reason });
    process.exit(1);
}

if (!port || !displayDir) {
    fail('SAT_PORT and SAT_DISPLAY_DIR are required');
}

const { SatelliteLink } = require(path.join(displayDir, 'lib', 'satellite.js'));
const { pb } = require(path.join(displayDir, 'node_modules', '@2colors', 'esphome-native-api', 'lib', 'utils', 'messages'));

// ---------------------------------------------------------------- voice client (handshake of esphome.ts)

/** Message ids of api.proto used by the voice client. */
const IDS = {
    HelloRequest: 1,
    HelloResponse: 2,
    AuthenticationRequest: 3,
    AuthenticationResponse: 4,
    DisconnectRequest: 5,
    DisconnectResponse: 6,
    PingRequest: 7,
    PingResponse: 8,
    DeviceInfoRequest: 9,
    DeviceInfoResponse: 10,
    ListEntitiesRequest: 11,
    ListEntitiesDoneResponse: 19,
    SubscribeStatesRequest: 20,
    SubscribeVoiceAssistantRequest: 89,
    VoiceAssistantRequest: 90,
    VoiceAssistantConfigurationRequest: 121,
    VoiceAssistantConfigurationResponse: 122,
};
const NAMES = Object.fromEntries(Object.entries(IDS).map(([k, v]) => [v, k]));

function varint(n) {
    const bytes = [];
    do {
        let b = n & 0x7f;
        n >>>= 7;
        if (n) {
            b |= 0x80;
        }
        bytes.push(b);
    } while (n);
    return bytes;
}

function encode(name, message) {
    const payload = Buffer.from(message.serializeBinary());
    return Buffer.concat([Buffer.from([0, ...varint(payload.length), ...varint(IDS[name])]), payload]);
}

function readVarint(buf, offset) {
    let value = 0;
    let shift = 0;
    while (offset < buf.length) {
        const b = buf[offset++];
        value |= (b & 0x7f) << shift;
        if (!(b & 0x80)) {
            return { value: value >>> 0, offset };
        }
        shift += 7;
    }
    return null;
}

function startVoiceClient(onEvent) {
    const socket = net.createConnection({ host: '127.0.0.1', port });
    let rx = Buffer.alloc(0);
    const send = (name, msg) => socket.write(encode(name, msg));
    socket.setNoDelay(true);
    socket.on('connect', () => {
        const hello = new pb.HelloRequest();
        hello.setClientInfo('ioBroker.assistant');
        hello.setApiVersionMajor(1);
        hello.setApiVersionMinor(10);
        send('HelloRequest', hello);
        const auth = new pb.AuthenticationRequest();
        auth.setPassword('');
        send('AuthenticationRequest', auth);
        send('DeviceInfoRequest', new pb.DeviceInfoRequest());
        send('ListEntitiesRequest', new pb.ListEntitiesRequest());
        send('SubscribeStatesRequest', new pb.SubscribeStatesRequest());
        const subscribe = new pb.SubscribeVoiceAssistantRequest();
        subscribe.setSubscribe(true);
        subscribe.setFlags(1); // SUBSCRIBE_API_AUDIO
        send('SubscribeVoiceAssistantRequest', subscribe);
        send('VoiceAssistantConfigurationRequest', new pb.VoiceAssistantConfigurationRequest());
    });
    socket.on('data', data => {
        rx = Buffer.concat([rx, data]);
        for (;;) {
            if (!rx.length) {
                break;
            }
            if (rx[0] !== 0) {
                fail(`voice: bad preamble ${rx[0]}`);
            }
            const len = readVarint(rx, 1);
            const id = len && readVarint(rx, len.offset);
            if (!id || id.offset + len.value > rx.length) {
                break;
            }
            const payload = rx.subarray(id.offset, id.offset + len.value);
            rx = rx.subarray(id.offset + len.value);
            const name = NAMES[id.value];
            if (name === 'PingRequest') {
                send('PingResponse', new pb.PingResponse());
            }
            if (name && pb[name]) {
                onEvent(name, pb[name].deserializeBinary(payload));
            }
        }
    });
    let closing = false;
    socket.on('error', e => {
        // A reset while this script closes its own connection is no failure (the goodbye may cross the reset of
        // a socket the device already closed); any other error is.
        if (closing && (e.code === 'ECONNRESET' || e.code === 'EPIPE')) {
            out({ step: 'voice-reset-on-close', code: e.code });
            return;
        }
        fail(`voice: ${e.message}`);
    });
    socket.on('close', () => onEvent('closed', null));
    return {
        close() {
            closing = true;
            try {
                socket.write(encode('DisconnectRequest', new pb.DisconnectRequest()));
            } catch {
                /* gone */
            }
            socket.end();
        },
        ping() {
            send('PingRequest', new pb.PingRequest());
        },
    };
}

// ---------------------------------------------------------------- run

const timer = setTimeout(() => fail(`timeout after ${TIMEOUT_MS} ms`), TIMEOUT_MS);

const voiceSeen = new Set();
let voiceReady = false;
let voiceClosed = false;
let display = null;
let voice = null;
let finished = false;

function maybeVoiceReady() {
    const need = ['HelloResponse', 'AuthenticationResponse', 'DeviceInfoResponse', 'ListEntitiesDoneResponse', 'VoiceAssistantConfigurationResponse'];
    if (!voiceReady && need.every(n => voiceSeen.has(n))) {
        voiceReady = true;
        out({ step: 'voice-ready', seen: [...voiceSeen] });
        startDisplay();
    }
}

voice = startVoiceClient((name, msg) => {
    if (name === 'closed') {
        voiceClosed = true;
        if (!finished) {
            fail('voice connection closed by the device');
        }
        return;
    }
    voiceSeen.add(name);
    if (name === 'AuthenticationResponse' && msg.getInvalidPassword()) {
        fail('voice: password rejected');
    }
    if (name === 'DeviceInfoResponse') {
        out({
            step: 'device-info',
            name: msg.getName(),
            friendlyName: msg.getFriendlyName(),
            mac: msg.getMacAddress(),
            voiceFlags: msg.getVoiceAssistantFeatureFlags(),
        });
    }
    if (name === 'PingResponse' && finished) {
        out({ step: 'voice-alive' });
        voice.close();
        display && display.stop();
        clearTimeout(timer);
        setTimeout(() => process.exit(0), 200);
    }
    maybeVoiceReady();
});

function startDisplay() {
    display = new SatelliteLink({ host: '127.0.0.1', port, encryptionKey: '', clientInfo: 'ioBroker.satellite-display' });
    display.on('problem', message => out({ step: 'display-problem', message }));
    display.on('incompatible', missing => fail(`display: incompatible, missing ${missing.join(', ')}`));
    display.on('ready', () => {
        out({
            step: 'display-ready',
            actions: [...display.actions.entries()].map(([name, a]) => ({ name, key: a.key, args: a.args })),
        });
        // the layout of src/lib/layout.js: sizes s/w, cells col 0..1 × row 0..3
        const calls = [
            ['tile_set', { page: 1, slot: 2, col: 0, row: 1, size: 's', type: 'value', label: 'Wohnzimmer', unit: '°C', icon: 'thermometer', decimals: 1, min: -10.5, max: 40 }],
            ['tile_value', { page: 1, slot: 2, value: 21.5 }],
            ['tile_set', { page: 1, slot: 3, col: 1, row: 1, size: 's', type: 'value', label: 'Tür', unit: '', icon: '', decimals: 0, min: 0, max: 100 }],
            ['tile_text', { page: 1, slot: 3, value: 'Hallo Welt' }],
            ['tile_set', { page: 1, slot: 4, col: 0, row: 0, size: 'w', type: 'switch', label: 'Licht', unit: '', icon: 'lightbulb', decimals: 0, min: 0, max: 1 }],
            ['tile_state', { page: 1, slot: 4, on: true }],
            ['tile_set', { page: 1, slot: 5, col: 0, row: 2, size: 'w', type: 'chart', label: 'Verlauf', unit: 'W', icon: '', decimals: 0, min: 0, max: 0 }],
            ['tile_history', { page: 1, slot: 5, points: [1.5, -2, 3.25] }],
            ['tile_set', { page: 4, slot: 0, col: 0, row: 0, size: 's', type: 'value', label: 'Weg', unit: '', icon: '', decimals: 0, min: 0, max: 100 }],
            ['tile_clear', { page: 4 }],
        ];
        if (display.actions.has('page_title')) {
            calls.push(['page_title', { page: 1, title: 'Wohnen' }]);
        }
        for (const [name, data] of calls) {
            if (!display.call(name, data)) {
                fail(`display: call ${name} refused`);
            }
        }
        out({ step: 'called', count: calls.length });
    });
    display.on('input', input => {
        out({ step: 'input', input });
        finished = true;
        // The voice connection must still be up after all this.
        voice.ping();
    });
    display.start();
}

process.on('uncaughtException', e => fail(`uncaught: ${e && e.stack ? e.stack : e}`));
void voiceClosed;
