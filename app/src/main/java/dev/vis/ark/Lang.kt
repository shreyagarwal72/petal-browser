package dev.vis.ark

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.vis.ark.data.Prefs
import org.json.JSONObject

/**
 * Ark's languages. English is what the code is written in: a text people read is marked with [t], as in
 * `"Settings".t` or `"Closed %s".t(title)`. Every other language is one file, assets/lang/<code>.json, that
 * maps each English text to its own; a text it doesn't have yet is shown in English. tools/lang/lang.py lists
 * what a language is missing.
 */
object Lang {
    /** The languages there is a file for, with their own names. English needs none. */
    val NAMES = linkedMapOf(
        "en" to "English", "cs" to "Čeština", "de" to "Deutsch", "el" to "Ελληνικά", "es" to "Español", "fr" to "Français",
        "it" to "Italiano", "ja" to "日本語", "ko" to "한국어", "nl" to "Nederlands", "pl" to "Polski", "pt" to "Português (Brasil)",
        "ru" to "Русский", "sv" to "Svenska", "tr" to "Türkçe", "uk" to "Українська", "zh" to "简体中文",
    )

    /** The language in use. */
    var code by mutableStateOf("en")
        private set

    // Read by every marked text, so screens redraw in the new language the moment it changes.
    private var table by mutableStateOf<Map<String, String>>(emptyMap())
    private var app: Context? = null

    /**
     * Picks the language: the one chosen in Settings › Appearance, otherwise the phone's ([system], or the
     * app's current one). Called at start, when the phone's language changes and when the setting does.
     */
    fun apply(ctx: Context, system: java.util.Locale? = null) {
        val a = ctx.applicationContext.also { app = it }
        val loc = system ?: a.resources.configuration.locales[0]
        // Chinese is in simplified characters only: a phone set to traditional ones gets English, not those.
        val phone = if (loc.language == "zh" && (loc.script == "Hant" || loc.country in setOf("TW", "HK", "MO"))) "en" else loc.language
        val want = Prefs.language.ifBlank { phone }.takeIf { it in NAMES } ?: "en"
        if (want == code) return
        table = if (want == "en") emptyMap() else load(a, want)
        code = want
    }

    private fun load(ctx: Context, code: String): Map<String, String> = runCatching {
        val o = JSONObject(ctx.assets.open("lang/$code.json").bufferedReader().use { it.readText() })
        HashMap<String, String>(o.length() * 2).also { m -> o.keys().forEach { k -> o.optString(k).takeIf { it.isNotEmpty() }?.let { m[k] = it } } }
    }.getOrDefault(emptyMap())

    fun of(text: String): String = table[text] ?: text
}

/** This text in the language Ark is showing. */
val String.t: String get() = Lang.of(this)

/** This text in the language Ark is showing, with [args] put in place of its %s, %d… */
fun String.t(vararg args: Any?): String {
    val own = Lang.of(this)
    return runCatching { own.format(*args) }.getOrElse { runCatching { format(*args) }.getOrDefault(this) }
}
