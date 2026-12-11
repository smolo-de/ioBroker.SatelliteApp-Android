package com.example.ava.autostart

import com.example.ava.esphome.nodeName
import com.example.ava.settings.AVA_DEFAULT_NAME
import com.example.ava.settings.VoiceSatelliteSettings
import com.example.ava.settings.defaultDeviceName
import com.example.ava.settings.voiceSatelliteDefaults
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** WP5: the boot decision (docs/ARCHITECTURE.md §7.2 "Start") and the default device name. */
class AutostartTest {
    private val o = 26 // minSdk
    private val p = 28
    private val q = 29
    private val u = 34

    @Test
    fun autostart_off_does_nothing() {
        for (sdk in listOf(o, q, u)) for (overlay in listOf(false, true)) for (home in listOf(false, true)) {
            assertEquals(BootAction.NOTHING, bootAction(false, sdk, overlay, home))
        }
    }

    @Test
    fun below_android_10_the_app_opens_itself() {
        assertEquals(BootAction.OPEN_ACTIVITY, bootAction(true, o, canDrawOverlays = false, isHomeApp = false))
        assertEquals(BootAction.OPEN_ACTIVITY, bootAction(true, p, canDrawOverlays = false, isHomeApp = false))
    }

    @Test
    fun from_android_10_it_opens_with_the_overlay_permission_and_notifies_without() {
        assertEquals(BootAction.OPEN_ACTIVITY, bootAction(true, q, canDrawOverlays = true, isHomeApp = false))
        assertEquals(BootAction.OPEN_ACTIVITY, bootAction(true, u, canDrawOverlays = true, isHomeApp = false))
        assertEquals(BootAction.NOTIFY, bootAction(true, q, canDrawOverlays = false, isHomeApp = false))
        assertEquals(BootAction.NOTIFY, bootAction(true, u, canDrawOverlays = false, isHomeApp = false))
    }

    @Test
    fun the_home_app_is_started_by_android_itself() {
        assertEquals(BootAction.NOTHING, bootAction(true, u, canDrawOverlays = false, isHomeApp = true))
        assertEquals(BootAction.NOTHING, bootAction(true, u, canDrawOverlays = true, isHomeApp = true))
        assertEquals(BootAction.NOTHING, bootAction(true, o, canDrawOverlays = false, isHomeApp = true))
    }

    @Test
    fun the_overlay_hint_shows_only_when_it_matters() {
        assertTrue(needsOverlayPermission(true, u, canDrawOverlays = false))
        assertFalse(needsOverlayPermission(true, u, canDrawOverlays = true))
        assertFalse(needsOverlayPermission(false, u, canDrawOverlays = false))
        assertFalse(needsOverlayPermission(true, p, canDrawOverlays = false))
    }

    // ---- default device name ---------------------------------------------------------------------------

    @Test
    fun a_fresh_install_is_named_after_the_device() {
        assertEquals("Küche Tablet", defaultDeviceName("  Küche Tablet ", "SM-X200"))
        assertEquals("SM-X200", defaultDeviceName(null, "SM-X200"))
        assertEquals("SM-X200", defaultDeviceName("   ", "SM-X200"))
        assertEquals(AVA_DEFAULT_NAME, defaultDeviceName(null, ""))
        assertEquals(64, defaultDeviceName("x".repeat(200), null).length)
    }

    @Test
    fun an_existing_install_keeps_its_name() {
        // as microphoneDefaults: only a fresh install (no settings file) gets the device name
        var asked = 0
        assertEquals(VoiceSatelliteSettings(), voiceSatelliteDefaults(settingsFileExists = true) { asked++; "Pixel 8" })
        assertEquals(0, asked)
        assertEquals("Pixel 8", voiceSatelliteDefaults(settingsFileExists = false) { "Pixel 8" }.name)
        assertEquals(AVA_DEFAULT_NAME, VoiceSatelliteSettings().name)
    }

    @Test
    fun unusual_names_still_give_a_valid_node_name() {
        val mac = "AA:BB:CC:DD:EE:FF"
        val valid = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?-ddeeff$")
        for (name in listOf(
            "Küche Tablet", "Galaxy Tab S9 FE+", "Wohnzimmer 🛋️ Wand", "🏠🏠", "Ünïcödé — Gerät", "   ",
            "Samsung Galaxy Tab Active5 Pro 5G (Werkstatt)", "a--b", "-x-", "日本語の端末",
        )) {
            val node = nodeName(name, mac)
            assertTrue(valid.matches(node), "$name → $node")
            assertTrue(node.length <= 31, "$name → $node is ${node.length} long")
        }
        assertEquals("k-che-tablet-ddeeff", nodeName("Küche Tablet", mac))
        assertEquals("wohnzimmer-wand-ddeeff", nodeName("Wohnzimmer 🛋️ Wand", mac))
        assertEquals("satellite-ddeeff", nodeName("🏠🏠", mac))
        assertEquals("satellite-ddeeff", nodeName("日本語の端末", mac))
    }
}
