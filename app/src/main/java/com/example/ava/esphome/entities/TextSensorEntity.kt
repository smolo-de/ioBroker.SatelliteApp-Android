package com.example.ava.esphome.entities

import com.example.esphomeproto.api.EntityCategory
import com.example.esphomeproto.api.ListEntitiesRequest
import com.example.esphomeproto.api.listEntitiesTextSensorResponse
import com.example.esphomeproto.api.textSensorStateResponse
import com.google.protobuf.MessageLite
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/** A text sensor (`ListEntitiesTextSensorResponse` / `TextSensorStateResponse`), read-only. null = missing state. */
class TextSensorEntity(
    val key: Int,
    val name: String,
    val objectId: String,
    val deviceClass: String = "",
    val icon: String = "",
    val entityCategory: EntityCategory = EntityCategory.ENTITY_CATEGORY_NONE,
    val getState: Flow<String?>
) : Entity {
    override fun handleMessage(message: MessageLite) = flow {
        if (message is ListEntitiesRequest) emit(listEntitiesTextSensorResponse {
            key = this@TextSensorEntity.key
            name = this@TextSensorEntity.name
            objectId = this@TextSensorEntity.objectId
            icon = this@TextSensorEntity.icon
            deviceClass = this@TextSensorEntity.deviceClass
            entityCategory = this@TextSensorEntity.entityCategory
        })
    }

    override fun subscribe() = getState.map {
        textSensorStateResponse {
            key = this@TextSensorEntity.key
            if (it == null) missingState = true else state = it
        }
    }
}
