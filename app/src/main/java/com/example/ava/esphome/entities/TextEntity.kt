package com.example.ava.esphome.entities

import com.example.esphomeproto.api.EntityCategory
import com.example.esphomeproto.api.ListEntitiesRequest
import com.example.esphomeproto.api.TextCommandRequest
import com.example.esphomeproto.api.TextMode
import com.example.esphomeproto.api.listEntitiesTextResponse
import com.example.esphomeproto.api.textStateResponse
import com.google.protobuf.MessageLite
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * A text entity (`ListEntitiesTextResponse` / `TextStateResponse` / `TextCommandRequest`).
 * ioBroker.assistant reads min/max length (UTF-8 bytes), pattern and mode (password). A command
 * outside the length limits or not matching [pattern] is ignored, as the firmware does.
 */
class TextEntity(
    val key: Int,
    val name: String,
    val objectId: String,
    val minLength: Int = 0,
    val maxLength: Int = 255,
    val pattern: String = "",
    val mode: TextMode = TextMode.TEXT_MODE_TEXT,
    val icon: String = "",
    val entityCategory: EntityCategory = EntityCategory.ENTITY_CATEGORY_CONFIG,
    val getState: Flow<String>,
    val setState: suspend (String) -> Unit
) : Entity {
    private val regex = pattern.takeIf { it.isNotEmpty() }?.let { runCatching { Regex(it) }.getOrNull() }

    fun accepts(value: String): Boolean {
        val bytes = value.encodeToByteArray().size
        if (bytes < minLength || bytes > maxLength) return false
        return regex?.matches(value) ?: true
    }

    override fun handleMessage(message: MessageLite) = flow {
        when (message) {
            is ListEntitiesRequest -> emit(listEntitiesTextResponse {
                key = this@TextEntity.key
                name = this@TextEntity.name
                objectId = this@TextEntity.objectId
                icon = this@TextEntity.icon
                minLength = this@TextEntity.minLength
                maxLength = this@TextEntity.maxLength
                pattern = this@TextEntity.pattern
                mode = this@TextEntity.mode
                entityCategory = this@TextEntity.entityCategory
            })

            is TextCommandRequest -> {
                if (message.key == key && accepts(message.state))
                    setState(message.state)
            }
        }
    }

    override fun subscribe() = getState.map {
        textStateResponse {
            key = this@TextEntity.key
            state = it
        }
    }
}
