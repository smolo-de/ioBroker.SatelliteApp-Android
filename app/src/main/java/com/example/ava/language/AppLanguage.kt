package com.example.ava.language

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import com.example.ava.satellite.DisplayLanguage
import java.util.Locale

/**
 * The UI language of the whole app (docs/ARCHITECTURE.md §1, §7.2). `DisplaySettings.language` (DataStore) is the
 * single source; it drives the Kotlin string tables directly and Ava's Android resources (`values/` English,
 * `values-de/` German) through a locale override of the activity and service contexts.
 *
 * A context is created before anything could read DataStore (`attachBaseContext` is synchronous), so the chosen
 * code is mirrored into a small [SharedPreferences][android.content.SharedPreferences] file: [store] writes it
 * (whenever the setting changes: `AvaApplication`, `MainActivity`), [wrap] reads it.
 */
object AppLanguage {
    private const val PREFS = "app_language"
    private const val KEY = "language"

    /** The mirrored explicit choice: a language code, or null = the system's. */
    fun stored(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)

    /** Mirrors [code] (null = system) synchronously, so a context created right after sees it. */
    fun store(context: Context, code: String?) {
        if (stored(context) == code) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            if (code == null) remove(KEY) else putString(KEY, code)
        }.commit()
    }

    /** The language of the system, not of any app override (Android's first locale). */
    fun systemLocale(): Locale = Resources.getSystem().configuration.locales.get(0) ?: Locale.getDefault()

    /** The UI language for the mirrored choice. */
    fun current(context: Context): DisplayLanguage = DisplayLanguage.resolve(stored(context), systemLocale())

    /**
     * [base] with the resources of the chosen language: a configuration context whose locale is the resolved
     * language, or [base] itself when Android would pick the right resources anyway (see [overrideLocale]).
     * Works on every API level from 26 without AppCompat: the override is a configuration delta (only the locale),
     * so night mode, font scale and density stay those of [base].
     */
    fun wrap(base: Context): Context {
        val locale = overrideLocale(stored(base), systemLocale()) ?: return base
        val delta = Configuration().apply { setLocales(LocaleList(locale)) }
        return base.createConfigurationContext(delta)
    }
}

/**
 * The locale to force on the resources for the explicit choice [code] (null = system) on a system in [system],
 * or null when none is needed. Android resolves resources over the system's whole locale list, but the rule of
 * the app looks at the first language only (German → Deutsch, every other → English): a French system with German
 * second would otherwise get German resources next to English tables. So the override is applied exactly when the
 * resolved language differs from the system's first language: never for "System" on a German or English system.
 */
fun overrideLocale(code: String?, system: Locale): Locale? {
    val language = DisplayLanguage.resolve(code, system)
    return if (language.code == system.language) null else Locale(language.code)
}

/** This context with the resources of the chosen UI language, freshly (the choice may have changed). */
fun Context.localized(): Context = AppLanguage.wrap(this)
