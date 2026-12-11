package com.example.ava.esphome.entities

import com.example.esphomeproto.api.EntityCategory
import com.example.esphomeproto.api.ListEntitiesRequest
import com.example.esphomeproto.api.SensorStateClass
import com.example.esphomeproto.api.listEntitiesSensorResponse
import com.example.esphomeproto.api.sensorStateResponse
import com.google.protobuf.MessageLite
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * A numeric sensor (`ListEntitiesSensorResponse` / `SensorStateResponse`), read-only.
 * A state of null (or NaN) is reported as missing. ioBroker.assistant reads the unit and
 * accuracy decimals.
 */
class SensorEntity(
    val key: Int,
    val name: String,
    val objectId: String,
    val unitOfMeasurement: String = "",
    val accuracyDecimals: Int = 0,
    val deviceClass: String = "",
    val stateClass: SensorStateClass = SensorStateClass.STATE_CLASS_NONE,
    val icon: String = "",
    val entityCategory: EntityCategory = EntityCategory.ENTITY_CATEGORY_NONE,
    val getState: Flow<Float?>
) : Entity {
    override fun handleMessage(message: MessageLite) = flow {
        if (message is ListEntitiesRequest) emit(listEntitiesSensorResponse {
            key = this@SensorEntity.key
            name = this@SensorEntity.name
            objectId = this@SensorEntity.objectId
            icon = this@SensorEntity.icon
            unitOfMeasurement = this@SensorEntity.unitOfMeasurement
            accuracyDecimals = this@SensorEntity.accuracyDecimals
            deviceClass = this@SensorEntity.deviceClass
            stateClass = this@SensorEntity.stateClass
            entityCategory = this@SensorEntity.entityCategory
        })
    }

    override fun subscribe() = getState.map {
        sensorStateResponse {
            key = this@SensorEntity.key
            if (it == null || it.isNaN()) missingState = true else state = it
        }
    }
}
