package com.example.ava.esphome.services

import com.example.ava.server.ClientId
import com.example.esphomeproto.api.HomeassistantActionRequest
import com.example.esphomeproto.api.homeassistantActionRequest
import com.example.esphomeproto.api.homeassistantServiceMap
import com.google.protobuf.MessageLite

/**
 * Fires Home Assistant events the way ESPHome's `homeassistant.event` does:
 * `HomeassistantActionRequest{service = event, is_event = true, data}`, to every client that sent
 * `SubscribeHomeassistantServicesRequest`. With no such client the event is dropped.
 */
interface HomeAssistantEvents {
    suspend fun fire(event: String, data: Map<String, String>)
}

/**
 * [HomeAssistantEvents] over a set of targets.
 * @param targets the clients subscribed to events right now
 * @param send queues a message for one client; must not block on the network
 */
class HomeAssistantEventSender(
    private val targets: () -> Collection<ClientId>,
    private val send: suspend (ClientId, MessageLite) -> Unit,
) : HomeAssistantEvents {
    override suspend fun fire(event: String, data: Map<String, String>) {
        val message = eventMessage(event, data)
        for (client in targets()) {
            send(client, message)
        }
    }

    companion object {
        fun eventMessage(event: String, data: Map<String, String>): HomeassistantActionRequest =
            homeassistantActionRequest {
                service = event
                isEvent = true
                this.data += data.map { (k, v) ->
                    homeassistantServiceMap {
                        key = k
                        value = v
                    }
                }
            }
    }
}
