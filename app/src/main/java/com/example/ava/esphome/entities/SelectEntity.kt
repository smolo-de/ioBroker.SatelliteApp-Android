package com.example.ava.esphome.entities

import com.example.esphomeproto.api.EntityCategory
import com.example.esphomeproto.api.ListEntitiesRequest
import com.example.esphomeproto.api.SelectCommandRequest
import com.example.esphomeproto.api.listEntitiesSelectResponse
import com.example.esphomeproto.api.selectStateResponse
import com.google.protobuf.MessageLite
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * A select entity (`ListEntitiesSelectResponse` / `SelectStateResponse` / `SelectCommandRequest`).
 * ioBroker.assistant reads [options]. A command with a value that is not an option is ignored, as
 * the firmware does. A state of "" is reported as missing.
 */
class SelectEntity(
    val key: Int,
    val name: String,
    val objectId: String,
    val options: List<String>,
    val icon: String = "",
    val entityCategory: EntityCategory = EntityCategory.ENTITY_CATEGORY_CONFIG,
    val getState: Flow<String>,
    val setState: suspend (String) -> Unit
) : Entity {
    override fun handleMessage(message: MessageLite) = flow {
        when (message) {
            is ListEntitiesRequest -> emit(listEntitiesSelectResponse {
                key = this@SelectEntity.key
                name = this@SelectEntity.name
                objectId = this@SelectEntity.objectId
                icon = this@SelectEntity.icon
                options += this@SelectEntity.options
                entityCategory = this@SelectEntity.entityCategory
            })

            is SelectCommandRequest -> {
                if (message.key == key && message.state in options)
                    setState(message.state)
            }
        }
    }

    override fun subscribe() = getState.map {
        selectStateResponse {
            key = this@SelectEntity.key
            state = it
            missingState = it.isEmpty()
        }
    }
}
