package com.example.ava

import com.example.ava.esphome.Connected
import com.example.ava.esphome.voiceassistant.AudioResult
import com.example.ava.esphome.voiceassistant.Listening
import com.example.ava.esphome.voiceassistant.VoiceAssistant
import com.example.ava.stubs.StubVoiceInput
import com.example.ava.stubs.StubVoiceOutput
import com.google.protobuf.MessageLite
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** WP3: while the screen is locked ([VoiceAssistant.wakeWordBlocked]) a wake word starts nothing. */
class WakeWordBlockedTest {
    @Test
    fun a_wake_word_is_ignored_while_blocked_and_works_again_afterwards() = runTest {
        val voiceInput = StubVoiceInput()
        val voiceAssistant = VoiceAssistant(coroutineContext, voiceInput, StubVoiceOutput()).apply {
            start()
            onConnected()
            advanceUntilIdle()
        }
        val sent = mutableListOf<MessageLite>()
        val job = voiceAssistant.subscribe().onEach { sent += it }.launchIn(this)
        var locked = true
        voiceAssistant.wakeWordBlocked = { locked }

        voiceInput.audioResults.emit(AudioResult.WakeDetected("wake word"))
        advanceUntilIdle()
        assertEquals(Connected, voiceAssistant.state.value)
        assertFalse(voiceInput.isStreaming)
        assertTrue(sent.isEmpty())

        locked = false
        voiceInput.audioResults.emit(AudioResult.WakeDetected("wake word"))
        advanceUntilIdle()
        assertEquals(Listening, voiceAssistant.state.value)
        assertEquals(1, sent.size)

        job.cancel()
        voiceAssistant.close()
    }
}
