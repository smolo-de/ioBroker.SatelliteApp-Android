package com.example.ava.esphome

import com.example.esphomeproto.api.DeviceInfoResponse
import com.example.esphomeproto.api.VoiceAssistantFeature
import com.example.esphomeproto.api.deviceInfoResponse

/**
 * ESPHome release the device reports (`DeviceInfoResponse.esphome_version`, mDNS TXT `version`).
 * Matches the api.proto vintage of `:esphomeproto` (2026.1: password auth removed). Clients only
 * log it; protocol behaviour follows the API version of the Hello exchange (1.10).
 */
const val ESPHOME_VERSION = "2026.1.0"

/** Voice feature flags, as Ava announces them. */
val VOICE_FEATURE_FLAGS = VoiceAssistantFeature.VOICE_ASSISTANT.flag or
        VoiceAssistantFeature.API_AUDIO.flag or
        VoiceAssistantFeature.TIMERS.flag or
        VoiceAssistantFeature.ANNOUNCE.flag or
        VoiceAssistantFeature.START_CONVERSATION.flag

/** Longest node name slug, so that slug + "-" + 6 hex stays within ESPHome's 31 characters. */
private const val MAX_SLUG_LENGTH = 24

/**
 * ESPHome node name for [friendlyName] and [macAddress]: `<slug>-<last 6 hex of the MAC>`, e.g.
 * "Küche Tablet", "AA:BB:CC:DD:EE:FF" → "k-che-tablet-ddeeff". Only `a-z`, `0-9` and `-`.
 */
fun nodeName(friendlyName: String, macAddress: String): String {
    val slug = friendlyName.lowercase()
        .replace(Regex("[^a-z0-9]+"), "-")
        .trim('-')
        .take(MAX_SLUG_LENGTH)
        .trimEnd('-')
        .ifEmpty { "satellite" }
    val hex = macAddress.lowercase().filter { it in '0'..'9' || it in 'a'..'f' }
    return if (hex.length >= 6) "$slug-${hex.takeLast(6)}" else slug
}

/** The `DeviceInfoResponse` of this device (docs/ARCHITECTURE.md §6.1). */
fun buildDeviceInfo(
    friendlyName: String,
    macAddress: String,
    model: String,
    manufacturer: String,
    projectName: String,
    projectVersion: String,
): DeviceInfoResponse = deviceInfoResponse {
    name = nodeName(friendlyName, macAddress)
    this.friendlyName = friendlyName
    this.macAddress = macAddress
    this.model = model
    this.manufacturer = manufacturer
    esphomeVersion = ESPHOME_VERSION
    this.projectName = projectName
    this.projectVersion = projectVersion
    voiceAssistantFeatureFlags = VOICE_FEATURE_FLAGS
}
