package dev.vis.ark.net

import dev.vis.ark.t
import android.graphics.BitmapFactory
import android.text.Html
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate

/**
 * All data comes from free, keyless, open APIs:
 *  - DuckDuckGo autocomplete (suggestions)
 *  - Open-Meteo (weather + geocoding, CC BY 4.0)
 *  - OpenStreetMap Nominatim (reverse geocoding, ODbL)
 *  - Wikipedia REST feed (CC BY-SA)
 *  - Hacker News Firebase API
 */
object Net {
    private const val UA = "ArkBrowser/1.0 (Android; open-source personal browser)"

    suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 10000
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept", "application/json")
        try {
            if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
            c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    // ---------- Suggestions ----------
    suspend fun suggestions(q: String): List<String> = runCatching {
        val arr = JSONArray(get("https://duckduckgo.com/ac/?type=list&q=${enc(q)}"))
        val list = arr.getJSONArray(1)
        (0 until list.length()).map { list.getString(it) }.take(6)
    }.getOrDefault(emptyList())

    // ---------- Weather ----------
    data class Hour(val time: String, val temp: Double, val code: Int)
    data class Day(val date: LocalDate, val max: Double, val min: Double, val code: Int, val rainChance: Int)
    data class Weather(
        val place: String, val temp: Double, val feels: Double, val code: Int, val isDay: Boolean,
        val humidity: Int, val wind: Double, val precip: Double, val uv: Double,
        val sunrise: String, val sunset: String, val hours: List<Hour>, val days: List<Day>, val unit: String,
    )

    const val WEATHER_AGE = 20L * 60_000
    const val WIKI_AGE = 3L * 3600_000
    const val NEWS_AGE = 10L * 60_000
    private const val PLACE_AGE = 30L * 24 * 3600_000

    suspend fun geocode(city: String): Triple<Double, Double, String>? = runCatching {
        val o = JSONObject(getCached("https://geocoding-api.open-meteo.com/v1/search?count=1&name=${enc(city)}", PLACE_AGE))
        val r = o.getJSONArray("results").getJSONObject(0)
        Triple(r.getDouble("latitude"), r.getDouble("longitude"), r.getString("name"))
    }.getOrNull()

    suspend fun placeName(lat: Double, lon: Double): String? = runCatching {
        val o = JSONObject(getCached("https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=10&lat=${"%.2f".format(java.util.Locale.US, lat)}&lon=${"%.2f".format(java.util.Locale.US, lon)}", PLACE_AGE))
        val a = o.getJSONObject("address")
        listOf("city", "town", "village", "municipality", "county", "state").firstNotNullOfOrNull { k -> a.optString(k).takeIf { it.isNotBlank() } }
    }.getOrNull()

    suspend fun weather(lat: Double, lon: Double, place: String, fahrenheit: Boolean): Weather {
        val unit = if (fahrenheit) "&temperature_unit=fahrenheit&wind_speed_unit=mph" else ""
        val o = JSONObject(
            getCached(
                // Rounded to about a kilometre, so standing still asks for (and reuses) the same forecast.
                "https://api.open-meteo.com/v1/forecast?latitude=${"%.2f".format(java.util.Locale.US, lat)}&longitude=${"%.2f".format(java.util.Locale.US, lon)}$unit&timezone=auto&forecast_days=6" +
                    "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,is_day,wind_speed_10m,precipitation" +
                    "&hourly=temperature_2m,weather_code&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,uv_index_max,precipitation_probability_max",
                WEATHER_AGE,
            )
        )
        val cur = o.getJSONObject("current")
        val hourly = o.getJSONObject("hourly")
        val ht = hourly.getJSONArray("time"); val htemp = hourly.getJSONArray("temperature_2m"); val hcode = hourly.getJSONArray("weather_code")
        val now = cur.getString("time").take(13)
        var start = (0 until ht.length()).firstOrNull { ht.getString(it).take(13) >= now } ?: 0
        val hours = (start until minOf(start + 12, ht.length())).map { Hour(ht.getString(it).substring(11, 16), htemp.getDouble(it), hcode.getInt(it)) }
        val d = o.getJSONObject("daily")
        val dt = d.getJSONArray("time")
        val days = (0 until dt.length()).map {
            Day(
                LocalDate.parse(dt.getString(it)), d.getJSONArray("temperature_2m_max").getDouble(it),
                d.getJSONArray("temperature_2m_min").getDouble(it), d.getJSONArray("weather_code").getInt(it),
                d.getJSONArray("precipitation_probability_max").optInt(it, 0)
            )
        }
        return Weather(
            place = place,
            temp = cur.getDouble("temperature_2m"), feels = cur.getDouble("apparent_temperature"),
            code = cur.getInt("weather_code"), isDay = cur.optInt("is_day", 1) == 1,
            humidity = cur.optInt("relative_humidity_2m"), wind = cur.optDouble("wind_speed_10m"),
            precip = cur.optDouble("precipitation", 0.0), uv = d.getJSONArray("uv_index_max").optDouble(0, 0.0),
            sunrise = d.getJSONArray("sunrise").getString(0).takeLast(5), sunset = d.getJSONArray("sunset").getString(0).takeLast(5),
            hours = hours, days = days, unit = if (fahrenheit) "°F" else "°C",
        )
    }

    fun weatherText(code: Int): String = when (code) {
        0 -> "Clear sky".t; 1 -> "Mostly clear".t; 2 -> "Partly cloudy".t; 3 -> "Overcast".t
        45, 48 -> "Fog".t; 51, 53, 55 -> "Drizzle".t; 56, 57 -> "Freezing drizzle".t
        61 -> "Light rain".t; 63 -> "Rain".t; 65 -> "Heavy rain".t; 66, 67 -> "Freezing rain".t
        71 -> "Light snow".t; 73 -> "Snow".t; 75 -> "Heavy snow".t; 77 -> "Snow grains".t
        80, 81 -> "Rain showers".t; 82 -> "Violent showers".t; 85, 86 -> "Snow showers".t
        95 -> "Thunderstorm".t; 96, 99 -> "Thunderstorm with hail".t; else -> "—"
    }

    // ---------- Wikipedia ----------
    data class WikiArticle(val title: String, val extract: String, val image: String?, val url: String)
    data class WikiFeed(val featured: WikiArticle?, val news: List<Pair<String, String>>, val onThisDay: List<Pair<Int, Pair<String, String>>>, val mostRead: List<WikiArticle>)

    private fun article(o: JSONObject): WikiArticle = WikiArticle(
        title = o.optJSONObject("titles")?.optString("normalized") ?: o.optString("title"),
        extract = o.optString("extract"),
        image = o.optJSONObject("thumbnail")?.optString("source"),
        url = o.optJSONObject("content_urls")?.optJSONObject("mobile")?.optString("page") ?: "",
    )

    suspend fun wikipedia(lang: String): WikiFeed {
        val d = LocalDate.now()
        val path = "%04d/%02d/%02d".format(d.year, d.monthValue, d.dayOfMonth)
        val o = runCatching { JSONObject(getCached("https://$lang.wikipedia.org/api/rest_v1/feed/featured/$path", WIKI_AGE)) }
            .getOrElse { JSONObject(getCached("https://en.wikipedia.org/api/rest_v1/feed/featured/$path", WIKI_AGE)) }
        val featured = o.optJSONObject("tfa")?.let(::article)
        val news = o.optJSONArray("news")?.let { arr ->
            (0 until minOf(arr.length(), 4)).map {
                val n = arr.getJSONObject(it)
                val text = Html.fromHtml(n.optString("story"), Html.FROM_HTML_MODE_COMPACT).toString().trim()
                val link = n.optJSONArray("links")?.optJSONObject(0)?.let(::article)?.url ?: ""
                text to link
            }
        } ?: emptyList()
        val otd = o.optJSONArray("onthisday")?.let { arr ->
            (0 until minOf(arr.length(), 4)).map {
                val e = arr.getJSONObject(it)
                val link = e.optJSONArray("pages")?.optJSONObject(0)?.let(::article)?.url ?: ""
                e.optInt("year") to (e.optString("text") to link)
            }
        } ?: emptyList()
        val mostRead = o.optJSONObject("mostread")?.optJSONArray("articles")?.let { arr ->
            (0 until minOf(arr.length(), 5)).map { article(arr.getJSONObject(it)) }
        } ?: emptyList()
        return WikiFeed(featured, news, otd, mostRead)
    }

    // ---------- Hacker News ----------
    data class Story(val title: String, val url: String, val score: Int, val comments: Int, val by: String, val id: Long)

    suspend fun hackerNews(n: Int = 8): List<Story> = coroutineScope {
        val ids = JSONArray(getCached("https://hacker-news.firebaseio.com/v0/topstories.json", NEWS_AGE))
        (0 until minOf(n, ids.length())).map { i ->
            async {
                runCatching {
                    val id = ids.getLong(i)
                    val o = JSONObject(getCached("https://hacker-news.firebaseio.com/v0/item/$id.json", NEWS_AGE))
                    Story(
                        o.optString("title"), o.optString("url").ifBlank { "https://news.ycombinator.com/item?id=$id" },
                        o.optInt("score"), o.optInt("descendants"), o.optString("by"), id
                    )
                }.getOrNull()
            }
        }.awaitAll().filterNotNull()
    }

    // ---------- Images (favicons, thumbnails) ----------
    //
    // Three layers: decoded bitmaps in memory (bounded by their size in bytes, not their number), the files as
    // they were downloaded in the app's cache folder, and the network. An icon is fetched once and then read
    // from disk on later launches, where it used to be downloaded again from the site each time Ark started.
    // Several views asking for the same picture at once share one download.

    private val images = object : LruCache<String, ImageBitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = (value.width * value.height * 4).coerceAtLeast(1)
    }
    private val failed = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val inFlight = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Deferred<ImageBitmap?>>()
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    private var dir: java.io.File? = null
    /** Sites only seen in private tabs: their icons are never written to disk. */
    private val offDisk: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    private const val ICON_AGE = 14L * 24 * 3600_000      // an icon on disk is trusted for two weeks
    private const val MISS_AGE = 6L * 3600_000            // "this site has no icon" is remembered for six hours
    private const val DISK_MAX = 40L * 1024 * 1024

    fun init(ctx: android.content.Context) {
        if (dir != null) return
        val d = java.io.File(ctx.cacheDir, "net").apply { mkdirs() }
        dir = d
        // Keep the folder bounded: oldest files go first. (And drop the HTTP cache folder Ark 1.6.7 used for this.)
        scope.launch {
            runCatching { java.io.File(ctx.cacheDir, "http").deleteRecursively() }
            runCatching {
                val files = d.listFiles()?.sortedBy { it.lastModified() } ?: return@runCatching
                var total = files.sumOf { it.length() }
                for (f in files) { if (total <= DISK_MAX) break; total -= f.length(); f.delete() }
            }
        }
    }

    fun keepOffDisk(host: String) { if (host.isNotBlank()) offDisk += host.removePrefix("www.") }

    /** Everything Ark fetched for itself: icons, article pictures, the home feeds (fire mode, Clear browsing data). */
    fun clearDisk() {
        images.evictAll(); failed.clear(); feeds.clear()
        val d = dir ?: return
        scope.launch { runCatching { d.listFiles()?.forEach { it.delete() } } }
    }

    fun trimMemory() = images.evictAll()

    private fun key(s: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-1").digest(s.toByteArray())
        return md.joinToString("") { "%02x".format(it) }
    }

    private fun diskFile(url: String, ext: String): java.io.File? = dir?.let { java.io.File(it, key(url) + ext) }

    private fun persistable(url: String): Boolean {
        val host = (if (url.startsWith("fav:")) url.removePrefix("fav:") else runCatching { android.net.Uri.parse(url).host }.getOrNull().orEmpty()).removePrefix("www.")
        return host !in offDisk
    }

    /** Decodes at no more than [max] px on the long side: a 512 px touch icon shown at 40 dp doesn't keep 1 MB. */
    private fun decode(bytes: ByteArray, max: Int): ImageBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= max || bounds.outHeight / (sample * 2) >= max) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
    }

    fun cachedImage(url: String): ImageBitmap? = images.get(url)

    suspend fun image(url: String): ImageBitmap? {
        images.get(url)?.let { return it }
        failed[url]?.let { if (System.currentTimeMillis() - it < MISS_AGE) return null else failed.remove(url) }
        val job = inFlight[url] ?: scope.async { load(url) }.also { d ->
            val prev = inFlight.putIfAbsent(url, d)
            if (prev != null) { d.cancel(); return prev.await() }
            d.invokeOnCompletion { inFlight.remove(url, d) }
        }
        return job.await()
    }

    private suspend fun load(url: String): ImageBitmap? {
        val now = System.currentTimeMillis()
        val isIcon = url.startsWith("fav:")
        val max = if (isIcon) 192 else 1080
        val file = diskFile(url, ".img")
        val miss = diskFile(url, ".miss")
        if (file != null && file.exists() && (!isIcon || now - file.lastModified() < ICON_AGE)) {
            runCatching { decode(file.readBytes(), max) }.getOrNull()?.let { images.put(url, it); return it }
        }
        if (miss != null && miss.exists()) {
            if (now - miss.lastModified() < MISS_AGE) { failed[url] = miss.lastModified(); return null }
            miss.delete()
        }
        val bytes = if (isIcon) {
            val host = url.removePrefix("fav:")
            val root = host.split('.').takeLast(2).joinToString(".")
            listOf("https://$host/apple-touch-icon.png", "https://$host/favicon.ico", "https://www.$root/apple-touch-icon.png", "https://$root/favicon.ico")
                .distinct().firstNotNullOfOrNull { c -> fetch(c)?.takeIf { b -> (decode(b, max)?.width ?: 0) >= 16 } }
        } else fetch(url)
        val img = bytes?.let { runCatching { decode(it, max) }.getOrNull() }
        val keep = persistable(url)
        if (img == null) {
            failed[url] = now
            if (keep) runCatching { miss?.writeBytes(ByteArray(0)) }
            // A stale icon beats a letter in a box when the site can't be reached right now.
            if (file != null && file.exists()) runCatching { decode(file.readBytes(), max) }.getOrNull()?.let { images.put(url, it); return it }
            return null
        }
        images.put(url, img)
        if (keep && bytes.size < 2 * 1024 * 1024) runCatching { file?.writeBytes(bytes) }
        return img
    }

    private fun fetch(url: String): ByteArray? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 6000; c.readTimeout = 8000
        c.setRequestProperty("User-Agent", UA)
        c.instanceFollowRedirects = true
        try {
            if (c.responseCode !in 200..299) return@runCatching null
            c.inputStream.use { it.readBytes() }.takeIf { it.isNotEmpty() }
        } finally { c.disconnect() }
    }.getOrNull()

    /** Favicons come straight from the site itself (no third-party icon service). */
    fun faviconFor(host: String) = "fav:$host"

    // ---------- Home feeds ----------
    //
    // The home screen's cards (weather, Wikipedia, Hacker News) keep their last answer: in memory, so going
    // back to an empty tab shows them at once instead of three spinners, and on disk, so a cold start does
    // too. A copy older than its [maxAge] is still shown while a fresh one is fetched.

    private val feeds = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Any>>()

    /** The last value loaded under [key], however old, or null. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> peek(key: String): T? = feeds[key]?.second as? T

    fun fresh(key: String, maxAge: Long): Boolean = feeds[key]?.let { System.currentTimeMillis() - it.first < maxAge } == true

    fun <T : Any> remember(key: String, value: T): T { feeds[key] = System.currentTimeMillis() to value; return value }

    /**
     * GET with a disk copy: returns the copy when it's younger than [maxAge], otherwise fetches, and falls
     * back to the copy (whatever its age) when the network fails.
     */
    suspend fun getCached(url: String, maxAge: Long): String = withContext(Dispatchers.IO) {
        val f = diskFile(url, ".json")
        if (f != null && f.exists() && System.currentTimeMillis() - f.lastModified() < maxAge) {
            runCatching { f.readText() }.getOrNull()?.takeIf { it.isNotBlank() }?.let { return@withContext it }
        }
        try {
            get(url).also { body -> runCatching { f?.writeText(body) } }
        } catch (e: Exception) {
            (if (f != null && f.exists()) runCatching { f.readText() }.getOrNull() else null)?.takeIf { it.isNotBlank() } ?: throw e
        }
    }

    /** The disk copy of [url] if there is one, without touching the network. */
    suspend fun getStale(url: String): String? = withContext(Dispatchers.IO) {
        diskFile(url, ".json")?.takeIf { it.exists() }?.let { f -> runCatching { f.readText() }.getOrNull() }?.takeIf { it.isNotBlank() }
    }
}
