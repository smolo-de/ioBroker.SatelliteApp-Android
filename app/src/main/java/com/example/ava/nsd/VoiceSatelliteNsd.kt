package com.example.ava.nsd

import android.content.Context
import com.example.ava.esphome.ESPHOME_VERSION

/**
 * Announces the device as `_esphomelib._tcp`, like ESPHome firmware. ioBroker.assistant's discovery
 * reads the TXT keys `mac`, `friendly_name`, `version`, `platform`, `board`, `project_name` and
 * `api_encryption`/`api_encryption_supported` (absent = plain text); it then classifies the device
 * by the voice flags of its DeviceInfoResponse (probe connection: Hello + DeviceInfoRequest).
 *
 * @param name instance name; the ESPHome node name, the same as DeviceInfoResponse.name
 */
fun registerVoiceSatelliteNsd(
    context: Context,
    name: String,
    port: Int,
    macAddress: String,
    friendlyName: String = "",
    projectName: String = "",
    projectVersion: String = "",
): NsdRegistration {
    val attributes = linkedMapOf(
        "version" to ESPHOME_VERSION,
        "mac" to macAddress,
        "board" to "host",
        "platform" to "HOST",
        "network" to "wifi"
    )
    if (friendlyName.isNotEmpty()) attributes["friendly_name"] = friendlyName
    if (projectName.isNotEmpty()) attributes["project_name"] = projectName
    if (projectVersion.isNotEmpty()) attributes["project_version"] = projectVersion
    val nsdRegistration = NsdRegistration(
        name = name,
        type = "_esphomelib._tcp",
        port = port,
        attributes = attributes
    )
    nsdRegistration.register(context)
    return nsdRegistration
}
