package com.example.ava.esphome.entities

import com.example.esphomeproto.api.ButtonCommandRequest
import com.example.esphomeproto.api.EntityCategory
import com.example.esphomeproto.api.ListEntitiesRequest
import com.example.esphomeproto.api.listEntitiesButtonResponse
import com.google.protobuf.MessageLite
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow

/** A button entity (`ListEntitiesButtonResponse` / `ButtonCommandRequest`). It has no state. */
class ButtonEntity(
    val key: Int,
    val name: String,
    val objectId: String,
    val deviceClass: String = "",
    val icon: String = "",
    val entityCategory: EntityCategory = EntityCategory.ENTITY_CATEGORY_NONE,
    val onPress: suspend () -> Unit
) : Entity {
    override fun handleMessage(message: MessageLite) = flow {
        when (message) {
            is ListEntitiesRequest -> emit(listEntitiesButtonResponse {
                key = this@ButtonEntity.key
                name = this@ButtonEntity.name
                objectId = this@ButtonEntity.objectId
                icon = this@ButtonEntity.icon
                deviceClass = this@ButtonEntity.deviceClass
                entityCategory = this@ButtonEntity.entityCategory
            })

            is ButtonCommandRequest -> {
                if (message.key == key)
                    onPress()
            }
        }
    }

    override fun subscribe(): Flow<MessageLite> = emptyFlow()
}
