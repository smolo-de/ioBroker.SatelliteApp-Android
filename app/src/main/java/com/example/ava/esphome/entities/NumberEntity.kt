package com.example.ava.esphome.entities

import com.example.esphomeproto.api.EntityCategory
import com.example.esphomeproto.api.ListEntitiesRequest
import com.example.esphomeproto.api.NumberCommandRequest
import com.example.esphomeproto.api.NumberMode
import com.example.esphomeproto.api.listEntitiesNumberResponse
import com.example.esphomeproto.api.numberStateResponse
import com.google.protobuf.MessageLite
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * A number entity (`ListEntitiesNumberResponse` / `NumberStateResponse` / `NumberCommandRequest`).
 * ioBroker.assistant reads min, max, step and unit. A command outside [minValue]..[maxValue] is
 * ignored, as the firmware does.
 */
class NumberEntity(
    val key: Int,
    val name: String,
    val objectId: String,
    val minValue: Float,
    val maxValue: Float,
    val step: Float,
    val unitOfMeasurement: String = "",
    val mode: NumberMode = NumberMode.NUMBER_MODE_AUTO,
    val deviceClass: String = "",
    val icon: String = "",
    val entityCategory: EntityCategory = EntityCategory.ENTITY_CATEGORY_CONFIG,
    val getState: Flow<Float>,
    val setState: suspend (Float) -> Unit
) : Entity {
    override fun handleMessage(message: MessageLite) = flow {
        when (message) {
            is ListEntitiesRequest -> emit(listEntitiesNumberResponse {
                key = this@NumberEntity.key
                name = this@NumberEntity.name
                objectId = this@NumberEntity.objectId
                icon = this@NumberEntity.icon
                minValue = this@NumberEntity.minValue
                maxValue = this@NumberEntity.maxValue
                step = this@NumberEntity.step
                unitOfMeasurement = this@NumberEntity.unitOfMeasurement
                mode = this@NumberEntity.mode
                deviceClass = this@NumberEntity.deviceClass
                entityCategory = this@NumberEntity.entityCategory
            })

            is NumberCommandRequest -> {
                if (message.key == key && !message.state.isNaN() && message.state in minValue..maxValue)
                    setState(message.state)
            }
        }
    }

    override fun subscribe() = getState.map {
        numberStateResponse {
            key = this@NumberEntity.key
            state = it
            missingState = it.isNaN()
        }
    }
}
