package com.example.ava.language

import com.example.ava.satellite.DisplayLanguage
import com.example.ava.satellite.DisplaySettings
import com.example.ava.satellite.KeepScreenOn
import com.example.ava.ui.screens.settings.LanguageChoice
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The UI language rule (docs/ARCHITECTURE.md §1, §7.2) and the completeness of the German resources. */
class LanguageTest {
    private val german = Locale.GERMANY
    private val austrian = Locale("de", "AT")
    private val english = Locale.US
    private val french = Locale.FRANCE
    private val russian = Locale("ru", "RU")

    @Test
    fun the_system_language_gives_deutsch_for_german_and_english_for_every_other() {
        assertEquals(DisplayLanguage.DE, DisplayLanguage.fromLocale(german))
        assertEquals(DisplayLanguage.DE, DisplayLanguage.fromLocale(austrian))
        assertEquals(DisplayLanguage.EN, DisplayLanguage.fromLocale(english))
        assertEquals(DisplayLanguage.EN, DisplayLanguage.fromLocale(french))
        // Русский is not offered: a Russian system gets English
        assertEquals(DisplayLanguage.EN, DisplayLanguage.fromLocale(russian))
    }

    @Test
    fun an_explicit_choice_wins_over_the_system() {
        assertEquals(DisplayLanguage.EN, DisplayLanguage.resolve("en", german))
        assertEquals(DisplayLanguage.DE, DisplayLanguage.resolve("de", french))
        assertEquals(DisplayLanguage.DE, DisplayLanguage.resolve(null, german))
        assertEquals(DisplayLanguage.EN, DisplayLanguage.resolve(null, russian))
        // a stored code that is not offered (an earlier "ru") counts as System
        assertEquals(DisplayLanguage.DE, DisplayLanguage.resolve("ru", german))
        assertEquals(DisplayLanguage.EN, DisplayLanguage.resolve("ru", russian))
        assertEquals(DisplayLanguage.EN, DisplayLanguage.resolve("xx", english))
        assertEquals(DisplayLanguage.EN, DisplaySettings(language = "en").displayLanguage)
        assertEquals(DisplayLanguage.DE, DisplaySettings(language = "de").displayLanguage)
    }

    @Test
    fun the_resources_are_overridden_only_where_android_would_pick_other_ones() {
        // System on a German or English system: Android picks values-de / values itself
        assertNull(overrideLocale(null, german))
        assertNull(overrideLocale(null, austrian))
        assertNull(overrideLocale(null, english))
        // the choice equals the system language
        assertNull(overrideLocale("de", german))
        assertNull(overrideLocale("en", english))
        // an explicit other language
        assertEquals("en", overrideLocale("en", german)?.language)
        assertEquals("de", overrideLocale("de", english)?.language)
        assertEquals("de", overrideLocale("de", french)?.language)
        // System on another language: English, also if German comes second in the system's list
        assertEquals("en", overrideLocale(null, french)?.language)
        assertEquals("en", overrideLocale(null, russian)?.language)
    }

    @Test
    fun the_picker_offers_system_deutsch_english() {
        assertEquals(listOf(null, DisplayLanguage.DE, DisplayLanguage.EN), LanguageChoice.entries.map { it.language })
        assertEquals(LanguageChoice.SYSTEM, LanguageChoice.of(null))
        assertEquals(LanguageChoice.DE, LanguageChoice.of("de"))
        assertEquals(LanguageChoice.EN, LanguageChoice.of("en"))
        assertEquals(LanguageChoice.SYSTEM, LanguageChoice.of("ru"))
        assertFalse(DisplayLanguage.RU in DisplayLanguage.OFFERED)
    }

    @Test
    fun keep_screen_on_modes() {
        assertEquals(KeepScreenOn.CHARGING, DisplaySettings().keepScreenOnMode)
        assertEquals(KeepScreenOn.CHARGING, KeepScreenOn.ofCode("bogus"))
        assertFalse(KeepScreenOn.NEVER.keepOn(true))
        assertFalse(KeepScreenOn.CHARGING.keepOn(false))
        assertTrue(KeepScreenOn.CHARGING.keepOn(true))
        assertTrue(KeepScreenOn.ALWAYS.keepOn(false))
        assertFalse(DisplaySettings().fullScreen)
    }

    // ---- the resources -------------------------------------------------------------------------------------

    private fun resDir(): File =
        listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    /** name → text of the translatable strings of [file]. */
    private fun strings(file: File): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        return (0 until nodes.length).map { nodes.item(it) as Element }
            .filter { it.getAttribute("translatable") != "false" }
            .associate { it.getAttribute("name") to it.textContent }
    }

    private val placeholder = Regex("""%(\d+\$)?[-#+ 0,(]*\d*(\.\d+)?[a-zA-Z%]""")

    private fun placeholders(text: String) = placeholder.findAll(text).map { it.value }.filter { it != "%%" }.sorted().toList()

    @Test
    fun every_english_string_has_a_german_one_with_the_same_placeholders() {
        val en = strings(File(resDir(), "values/strings.xml"))
        val de = strings(File(resDir(), "values-de/strings.xml"))
        assertTrue(en.size > 100, "English strings: ${en.size}")
        assertEquals(emptySet(), en.keys - de.keys, "missing in values-de")
        assertEquals(emptySet(), de.keys - en.keys, "only in values-de")
        for ((name, text) in en) {
            assertEquals(placeholders(text), placeholders(de.getValue(name)), "placeholders of $name")
            assertTrue(de.getValue(name).isNotBlank(), "empty German $name")
        }
        assertEquals(listOf("%1\$s"), placeholders(de.getValue("satellite_state_server_error")))
    }

    @Test
    fun the_app_name_is_not_translated() {
        val all = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(resDir(), "values-de/strings.xml")).getElementsByTagName("string")
        val names = (0 until all.length).map { (all.item(it) as Element).getAttribute("name") }
        assertFalse("app_name" in names)
    }
}
