package dev.vis.ark.browser

import dev.vis.ark.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Firefox add-ons from addons.mozilla.org: search, and plain-language permissions. */
object Addons {
    data class Found(
        val guid: String, val name: String, val summary: String, val icon: String?, val xpi: String,
        val users: Long, val rating: Double, val permissions: List<String>, val page: String,
    )

    /** Add-ons that work on Firefox for Android, most used first. */
    suspend fun search(q: String): List<Found> = withContext(Dispatchers.IO) {
        val lang = java.util.Locale.getDefault().toLanguageTag()
        val url = "https://addons.mozilla.org/api/v5/addons/search/?app=android&type=extension&sort=users&page_size=25&lang=$lang" +
            (if (q.isNotBlank()) "&q=" + URLEncoder.encode(q.trim(), "UTF-8") else "&promoted=recommended")
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000; readTimeout = 15_000
            setRequestProperty("User-Agent", "Ark/${dev.vis.ark.BuildConfig.VERSION_NAME}")
        }
        try {
            if (c.responseCode != 200) error("addons.mozilla.org answered %s".t(c.responseCode))
            val arr = JSONObject(c.inputStream.bufferedReader().use { it.readText() }).getJSONArray("results")
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.getJSONObject(i)
                val file = o.optJSONObject("current_version")?.optJSONObject("file") ?: return@mapNotNull null
                fun text(k: String) = localized(o.opt(k), lang)
                val perms = file.optJSONArray("permissions")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty() +
                    file.optJSONArray("host_permissions")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
                Found(
                    o.optString("guid"), text("name"), text("summary"), o.optString("icon_url").ifBlank { null }, file.optString("url"),
                    o.optLong("average_daily_users"), o.optJSONObject("ratings")?.optDouble("average") ?: 0.0, perms.distinct(), o.optString("url"),
                )
            }.filter { it.xpi.isNotBlank() }
        } finally { c.disconnect() }
    }

    /**
     * A translated AMO field in the phone's language. AMO sends {"en-US": "uBlock Origin", "de-DE": null,
     * "_default": "en-US"}: the phone's language is often there but empty (null, which org.json would turn into
     * the text "null"), and "_default" names the language to fall back to rather than being text itself.
     */
    private fun localized(v: Any?, lang: String): String {
        if (v !is JSONObject) return if (v is String) v.trim() else ""
        fun get(k: String) = v.opt(k).let { if (it is String) it.trim() else "" }
        val keys = v.keys().asSequence().filter { it != "_default" }.toList()
        val base = lang.substringBefore('-')
        return sequence {
            yield(lang)
            yieldAll(keys.filter { it.equals(lang, true) || it.substringBefore('-').equals(base, true) })
            v.opt("_default").let { if (it is String) yield(it) }
            yield("en-US")
            yieldAll(keys)
        }.map(::get).firstOrNull { it.isNotEmpty() }.orEmpty()
    }

    /** What a permission lets an add-on do, in plain words (the ones worth a second look). Null for harmless ones. */
    fun describe(p: String): String? = when {
        p == "<all_urls>" || p == "*://*/*" || p == "http://*/*" || p == "https://*/*" -> "Read and change everything on every website".t
        p.contains("://") -> "Read and change your data on ".t + p.substringAfter("://").substringBefore('/').removePrefix("*.")
        else -> when (p) {
            "tabs", "activeTab" -> "See your open tabs".t
            "history" -> "Read and change your browsing history".t
            "bookmarks" -> "Read and change bookmarks".t
            "downloads", "downloads.open" -> "Download files and open them".t
            "cookies" -> "Read and change cookies".t
            "webRequest", "webRequestBlocking", "declarativeNetRequest", "declarativeNetRequestWithHostAccess" -> "See and block what websites load".t
            "clipboardRead" -> "Read your clipboard".t
            "clipboardWrite" -> "Write to your clipboard".t
            "geolocation" -> "Use your location".t
            "notifications" -> "Show notifications".t
            "nativeMessaging" -> "Talk to other apps".t
            "privacy" -> "Change privacy settings".t
            "proxy" -> "Route your traffic through a proxy".t
            "management" -> "Manage other add-ons".t
            "browsingData" -> "Clear browsing data".t
            "webNavigation" -> "See which pages you visit".t
            else -> null
        }
    }

    fun plain(perms: List<String>, origins: List<String> = emptyList()): List<String> =
        (origins + perms).mapNotNull { describe(it) }.distinct().let { l ->
            if ("Read and change everything on every website".t in l) l.filterNot { it.startsWith("Read and change your data on ".t) } else l
        }
}
