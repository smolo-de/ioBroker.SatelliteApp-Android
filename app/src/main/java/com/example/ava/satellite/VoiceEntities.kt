package com.example.ava.satellite

import com.example.ava.esphome.entities.Entity
import com.example.ava.esphome.entities.EventEntity
import com.example.ava.esphome.entities.TextEntity
import com.example.esphomeproto.api.EntityCategory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The entity instances of the voice UI (docs/ARCHITECTURE.md §6.5), as base/display.yaml declares them:
 *
 * - `confirm_answer`: event, types `yes` / `no`: a touch on Ja / Nein; ioBroker.assistant takes it as the spoken
 *   answer while its question is open.
 * - `media_title`: text (max. 48): the title of the now-playing bar, written by ioBroker; kept in memory only
 *   (the firmware's template text does not restore either).
 *
 * Created before the device ([all] goes into its entity list), so their keys are fixed here.
 */
class VoiceEntities {
    val confirmAnswer = EventEntity(
        key = CONFIRM_ANSWER_KEY,
        name = "Confirm answer",
        objectId = "confirm_answer",
        eventTypes = listOf("yes", "no"),
        icon = "mdi:gesture-tap-button",
    )

    private val _mediaTitle = MutableStateFlow("")
    val mediaTitle: StateFlow<String> = _mediaTitle.asStateFlow()

    val mediaTitleEntity = TextEntity(
        key = MEDIA_TITLE_KEY,
        name = "Media title",
        objectId = "media_title",
        maxLength = 48,
        icon = "mdi:radio",
        entityCategory = EntityCategory.ENTITY_CATEGORY_NONE,
        getState = _mediaTitle,
        setState = { _mediaTitle.value = it },
    )

    val all: List<Entity> get() = listOf(confirmAnswer, mediaTitleEntity)

    companion object {
        // Ava's entities use 0..3; WP4 instances start at 20 (stable: the adapters match by object id, but keep them)
        const val CONFIRM_ANSWER_KEY = 20
        const val MEDIA_TITLE_KEY = 21
    }
}
