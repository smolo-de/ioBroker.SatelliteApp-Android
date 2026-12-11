package com.example.ava.esphome.entities

import com.example.esphomeproto.api.EntityCategory
import com.example.esphomeproto.api.ListEntitiesRequest
import com.example.esphomeproto.api.eventResponse
import com.example.esphomeproto.api.listEntitiesEventResponse
import com.google.protobuf.MessageLite
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import timber.log.Timber

/**
 * An event entity (`ListEntitiesEventResponse` / `EventResponse`), e.g. `confirm_answer` with the
 * types `yes`/`no`. An event is not a state: a client that subscribes gets no replay, only events
 * fired afterwards (like the firmware). ioBroker.assistant reads [eventTypes] and the event type.
 */
class EventEntity(
    val key: Int,
    val name: String,
    val objectId: String,
    val eventTypes: List<String>,
    val deviceClass: String = "",
    val icon: String = "",
    val entityCategory: EntityCategory = EntityCategory.ENTITY_CATEGORY_NONE,
) : Entity {
    private val events = MutableSharedFlow<String>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    /**
     * Fires [eventType] to every client subscribed to states. A type not in [eventTypes] is
     * rejected (logged, returns false), as the firmware does.
     */
    fun trigger(eventType: String): Boolean {
        if (eventType !in eventTypes) {
            Timber.w("Event $objectId: unknown type $eventType ignored")
            return false
        }
        return events.tryEmit(eventType)
    }

    override fun handleMessage(message: MessageLite) = flow {
        if (message is ListEntitiesRequest) emit(listEntitiesEventResponse {
            key = this@EventEntity.key
            name = this@EventEntity.name
            objectId = this@EventEntity.objectId
            icon = this@EventEntity.icon
            deviceClass = this@EventEntity.deviceClass
            entityCategory = this@EventEntity.entityCategory
            eventTypes += this@EventEntity.eventTypes
        })
    }

    override fun subscribe(): Flow<MessageLite> = events.map {
        eventResponse {
            key = this@EventEntity.key
            eventType = it
        }
    }
}
