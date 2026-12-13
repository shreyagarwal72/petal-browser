package dev.vis.ark.browser

import dev.vis.ark.t
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import dev.vis.ark.MainActivity
import dev.vis.ark.R
import dev.vis.ark.data.Prefs
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import org.mozilla.geckoview.WebResponse
import org.mozilla.geckoview.WebNotification
import org.mozilla.geckoview.WebNotificationDelegate
import java.io.File
import java.net.URLDecoder
import kotlin.concurrent.thread

object Downloads {
    data class Item(val id: Long, val name: String, val uri: String, val mime: String, val size: Long, val time: Long, val source: String)

    enum class State { Running, Paused, Failed }

    /**
     * A download that hasn't finished. Saved (unless private) so it survives Android closing Ark: it comes back
     * paused, and Resume carries on from the bytes already written.
     */
    class Active(
        val id: Long, val name: String, val url: String, val mime: String, val private: Boolean, val referrer: String?,
        total: Long, written: Long, uri: String?, state: State,
    ) {
        var total by mutableLongStateOf(total)
        var written by mutableLongStateOf(written)
        var uri: String? = uri
        var state by mutableStateOf(state)
        /** Bytes a second, smoothed over the last few seconds; 0 until there's enough to measure, and while not running. */
        var rate by mutableLongStateOf(0L)
        @Volatile var cancel = false
        val progress: Float get() = if (total > 0) (written.toFloat() / total).coerceIn(0f, 1f) else -1f
        /** Seconds until done at the current speed, or null when the size or the speed isn't known. */
        val secondsLeft: Long? get() = if (total > 0 && rate > 0 && written < total) (total - written + rate - 1) / rate else null
        /** Only an http(s) address can be fetched again; a PDF of a page or a blob can't. */
        val resumable get() = url.startsWith("http") && profile == 0
        /** The browser profile it was started in; only Personal's cookies reach the engine's own fetcher. */
        var profile = dev.vis.ark.data.Prefs.profile
    }

    val items = mutableStateListOf<Item>()
    val active = mutableStateMapOf<Long, Active>()
    private val main = Handler(Looper.getMainLooper())
    private var loaded = false

    private fun load() {
        if (loaded) return
        loaded = true
        val arr = runCatching { JSONArray(Prefs.getString("downloads") ?: "[]") }.getOrDefault(JSONArray())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            items += Item(o.getLong("id"), o.getString("name"), o.getString("uri"), o.optString("mime"), o.optLong("size"), o.optLong("time"), o.optString("source"))
        }
        // Downloads that were still going when Ark was closed come back paused (or, if every byte had already
        // arrived, as finished files).
        val pend = runCatching { JSONArray(Prefs.getString("downloadsActive") ?: "[]") }.getOrDefault(JSONArray())
        for (i in 0 until pend.length()) {
            val o = pend.getJSONObject(i)
            val d = Active(o.getLong("id"), o.getString("name"), o.getString("url"), o.optString("mime"), false, o.optString("referrer").ifBlank { null },
                o.optLong("total", -1), o.optLong("written"), o.optString("uri").ifBlank { null }, if (o.optString("state") == "Failed") State.Failed else State.Paused)
            if (d.total > 0 && d.written >= d.total && d.uri != null) finish(Browser.app, d, notify = false)
            else active[d.id] = d
        }
    }

    fun all(): List<Item> { load(); return items }
    fun pending(): List<Active> { load(); return active.values.sortedByDescending { it.id } }

    private fun persist() {
        val arr = JSONArray()
        items.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("uri", it.uri).put("mime", it.mime).put("size", it.size).put("time", it.time).put("source", it.source)) }
        Prefs.putString("downloads", arr.toString())
    }

    private fun persistActive() {
        val arr = JSONArray()
        active.values.filter { !it.private && it.resumable && it.uri != null }.forEach {
            arr.put(JSONObject().put("id", it.id).put("name", it.name).put("url", it.url).put("mime", it.mime).put("referrer", it.referrer ?: "")
                .put("total", it.total).put("written", it.written).put("uri", it.uri).put("state", it.state.name))
        }
        Prefs.putString("downloadsActive", arr.toString())
    }

    private fun header(r: WebResponse, name: String) = r.headers.entries.firstOrNull { it.key.equals(name, true) }?.value

    private fun fileName(r: WebResponse, mime: String): String {
        val cd = header(r, "content-disposition")
        if (cd != null) {
            Regex("""filename\*\s*=\s*(?:UTF-8|utf-8)''([^;]+)""").find(cd)?.let { return URLDecoder.decode(it.groupValues[1], "UTF-8").trim('"') }
            Regex("""filename\s*=\s*"?([^";]+)"?""").find(cd)?.let { return it.groupValues[1].trim() }
        }
        var n = if (r.uri.startsWith("http")) URLUtil.guessFileName(r.uri, cd, mime) else "download"
        if (!n.contains('.')) MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)?.let { n += ".$it" }
        return n.replace(Regex("""[\\/:*?"<>|]"""), "_")
    }

    /** Download a URL through Gecko's network stack (keeps cookies), e.g. from a long-press menu. */
    fun fetch(ctx: Context, url: String, referrer: String?, private: Boolean) {
        Browser.host?.snack("Downloading…".t)
        request(url, referrer, private, 0).accept({ r -> if (r != null) save(ctx, r, private, referrer) }, { e -> Browser.host?.snack("Download failed: %s".t(e?.message)) })
    }

    private fun request(url: String, referrer: String?, private: Boolean, from: Long): org.mozilla.geckoview.GeckoResult<WebResponse> {
        val req = WebRequest.Builder(url).apply {
            if (referrer != null && referrer.startsWith("http")) referrer(referrer)
            if (from > 0) header("Range", "bytes=$from-")
        }.build()
        return GeckoWebExecutor(Engine.runtime).fetch(req, if (private) GeckoWebExecutor.FETCH_FLAGS_PRIVATE else GeckoWebExecutor.FETCH_FLAGS_NONE)
    }

    fun save(ctx: Context, r: WebResponse, private: Boolean, referrer: String? = null) {
        load()
        val body = r.body ?: run { Browser.host?.snack("Nothing to download".t); return }
        val mime = header(r, "content-type")?.substringBefore(';')?.trim()?.takeIf { it.isNotBlank() } ?: "application/octet-stream"
        val name = fileName(r, mime)
        val total = header(r, "content-length")?.toLongOrNull() ?: -1L
        start(ctx, Active(System.currentTimeMillis(), name, r.uri, mime, private, referrer, total, 0, null, State.Running), body, append = false)
    }

    fun saveStream(ctx: Context, body: java.io.InputStream, name: String, mime: String, total: Long, source: String, private: Boolean) {
        load()
        start(ctx, Active(System.currentTimeMillis(), name, source, mime, private, null, total, 0, null, State.Running), body, append = false)
    }

    /** Creates the (pending) file in Downloads the first time; later runs append to it. */
    private fun target(ctx: Context, d: Active): Uri {
        d.uri?.let { return Uri.parse(it) }
        val resolver = ctx.contentResolver
        val uri = if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, d.name)
                put(MediaStore.Downloads.MIME_TYPE, d.mime)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw Exception("Storage unavailable".t)
        } else {
            val dir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)!!.apply { mkdirs() }
            var f = File(dir, d.name); var i = 1
            while (f.exists()) f = File(dir, d.name.substringBeforeLast('.') + " ($i)." + d.name.substringAfterLast('.', "bin")).also { i++ }
            FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        }
        d.uri = uri.toString()
        return uri
    }

    private fun start(ctx: Context, d: Active, body: java.io.InputStream, append: Boolean) {
        main.post {
            d.state = State.Running
            if (active[d.id] == null) { active[d.id] = d; Browser.host?.snack("Downloading %s".t(d.name)) }
            persistActive()
        }
        Notifier.ensureChannels(ctx)
        thread(name = "download-${d.id}") {
            try {
                val out = target(ctx, d)
                main.post { persistActive() }
                ctx.contentResolver.openOutputStream(out, if (append) "wa" else "wt")!!.use { o ->
                    body.use { input ->
                        val buf = ByteArray(64 * 1024)
                        var last = 0L
                        // Speed: bytes over each second or so, smoothed so one slow or fast moment doesn't make it jump.
                        var sampleAt = System.nanoTime()
                        var sampleBytes = d.written
                        var smooth = 0.0
                        d.rate = 0
                        while (!d.cancel) {
                            val n = input.read(buf); if (n < 0) break
                            o.write(buf, 0, n)
                            val w = d.written + n
                            d.written = w
                            val t = System.nanoTime()
                            if (t - sampleAt >= 1_000_000_000L) {
                                val now = (w - sampleBytes) * 1e9 / (t - sampleAt)
                                smooth = if (smooth == 0.0) now else smooth * 0.7 + now * 0.3
                                d.rate = smooth.toLong()
                                sampleAt = t; sampleBytes = w
                            }
                            val now = System.currentTimeMillis()
                            if (now - last > 400) {
                                last = now
                                Notifier.progress(ctx, d.id, d.name, d.progress, speedText(ctx, d))
                                main.post { persistActive() }
                            }
                        }
                        d.rate = 0
                    }
                }
                if (d.cancel) {
                    main.post { if (active[d.id] === d) { d.state = State.Paused; persistActive() } }
                    Notifier.cancel(ctx, d.id)
                    return@thread
                }
                main.post { finish(ctx, d, notify = true) }
            } catch (e: Exception) {
                main.post {
                    if (active[d.id] !== d) return@post
                    if (d.resumable && !d.private && d.uri != null) {
                        d.state = State.Failed; persistActive()
                        Browser.host?.snack("Download stopped: %s".t(d.name), "Retry".t) { resume(ctx, d) }
                    } else {
                        discard(ctx, d)
                        Browser.host?.snack("Download failed: %s".t(e.message ?: d.name))
                    }
                }
                Notifier.cancel(ctx, d.id)
            }
        }
    }

    /** Every byte is in: the file becomes visible in Downloads and joins the list. */
    private fun finish(ctx: Context, d: Active, notify: Boolean) {
        val uri = Uri.parse(d.uri ?: return)
        if (Build.VERSION.SDK_INT >= 29) runCatching { ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null) }
        val item = Item(d.id, d.name, uri.toString(), d.mime, d.written, System.currentTimeMillis(), d.url.take(500))
        active.remove(d.id); persistActive()
        if (!d.private) { items.add(0, item); persist() }
        if (notify) {
            Browser.host?.snack("Downloaded %s".t(d.name), "Open".t) { open(ctx, item) }
            Notifier.done(ctx, d.id, item)
        }
    }

    fun pause(d: Active) { d.cancel = true }

    /** "1.5 MB/s · 3 min left", or "" until the speed is known. */
    fun speedText(ctx: Context, d: Active): String {
        if (d.rate <= 0) return ""
        val speed = android.text.format.Formatter.formatShortFileSize(ctx, d.rate) + "/s"
        val left = d.secondsLeft ?: return speed
        val time = when {
            left < 60 -> "%s s left".t(left.coerceAtLeast(1))
            left < 3_600 -> "%s min left".t((left + 30) / 60)
            left < 86_400 -> "%s h %s min left".t(left / 3_600, (left % 3_600) / 60)
            else -> "%s d %s h left".t(left / 86_400, (left % 86_400) / 3_600)
        }
        return "$speed · $time"
    }

    /**
     * Carries on from the bytes already saved, asking the site for the rest (HTTP Range). A site that sends the
     * whole file again starts it over cleanly.
     */
    fun resume(ctx: Context, d: Active) {
        if (!d.resumable || d.state == State.Running) return
        d.state = State.Running
        d.cancel = false
        val from = if (d.uri != null) d.written else 0L
        request(d.url, d.referrer, d.private, from).accept({ r ->
            val body = r?.body ?: run { main.post { d.state = State.Failed; persistActive() }; return@accept }
            // Removed or paused while the site was answering: leave it as it is.
            if (active[d.id] !== d || d.cancel) {
                runCatching { body.close() }
                main.post { if (active[d.id] === d) { d.state = State.Paused; persistActive() } }
                return@accept
            }
            val code = r.statusCode
            if (code == 416 && d.total > 0 && d.written >= d.total) { runCatching { body.close() }; main.post { finish(ctx, d, notify = true) }; return@accept }
            // Anything but the rest of the file (206) or the whole file again (200) is an error page: keep what's saved.
            if (code != 206 && code != 200) {
                runCatching { body.close() }
                main.post { d.state = State.Failed; persistActive(); Browser.host?.snack("Couldn't resume %s (the site answered %s)".t(d.name, code)) }
                return@accept
            }
            val partial = code == 206 && from > 0
            if (!partial) {
                d.written = 0
                (r.headers.entries.firstOrNull { it.key.equals("content-length", true) }?.value?.toLongOrNull())?.let { d.total = it }
            } else if (d.total <= 0) {
                r.headers.entries.firstOrNull { it.key.equals("content-range", true) }?.value?.substringAfter('/')?.toLongOrNull()?.let { d.total = it }
            }
            start(ctx, d, body, append = partial)
        }, { e -> main.post { d.state = State.Failed; persistActive(); Browser.host?.snack("Couldn't resume: %s".t(e?.message ?: d.name)) } })
    }

    /** Stops a download and deletes what it had saved so far. */
    fun discard(ctx: Context, d: Active) {
        d.cancel = true
        active.remove(d.id); persistActive()
        Notifier.cancel(ctx, d.id)
        d.uri?.let { u -> thread { runCatching { ctx.contentResolver.delete(Uri.parse(u), null, null) } } }
    }

    fun openIntent(item: Item) = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(Uri.parse(item.uri), item.mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun open(ctx: Context, item: Item) {
        runCatching { ctx.startActivity(Intent.createChooser(openIntent(item), item.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Browser.host?.snack("No app can open this file".t) }
    }

    fun remove(ctx: Context, item: Item, deleteFile: Boolean) {
        items.remove(item); persist()
        if (deleteFile) runCatching { ctx.contentResolver.delete(Uri.parse(item.uri), null, null) }
    }

    fun clear() { items.clear(); persist() }
}

/** Android notifications for downloads and for websites (Web Notifications API). */
object Notifier : WebNotificationDelegate {
    private const val DL = "downloads"
    private const val WEB = "web"
    private val web = HashMap<String, Pair<Int, WebNotification>>()
    private var nextWebId = 50_000
    private lateinit var ctx: Context

    fun ensureChannels(c: Context) {
        ctx = c.applicationContext
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(DL) == null) nm.createNotificationChannel(NotificationChannel(DL, "Downloads".t, NotificationManager.IMPORTANCE_LOW))
        if (nm.getNotificationChannel(WEB) == null) nm.createNotificationChannel(NotificationChannel(WEB, "Website notifications".t, NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun allowed() = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun nm() = ctx.getSystemService(NotificationManager::class.java)

    fun progress(c: Context, id: Long, name: String, p: Float, detail: String = "") {
        ensureChannels(c); if (!allowed()) return
        val n = NotificationCompat.Builder(ctx, DL).setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(name).setOnlyAlertOnce(true).setOngoing(true)
            .apply { if (detail.isNotEmpty()) setContentText(detail) }
            .setProgress(100, (p * 100).toInt().coerceAtLeast(0), p < 0).build()
        nm().notify(id.toInt(), n)
    }

    fun done(c: Context, id: Long, item: Downloads.Item) {
        ensureChannels(c); if (!allowed()) return
        val pi = PendingIntent.getActivity(ctx, id.toInt(), Downloads.openIntent(item), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, DL).setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(item.name).setContentText("Download complete".t).setContentIntent(pi).setAutoCancel(true).build()
        nm().notify(id.toInt(), n)
    }

    fun cancel(c: Context, id: Long) { ensureChannels(c); nm().cancel(id.toInt()) }

    override fun onShowNotification(notification: WebNotification) {
        if (!::ctx.isInitialized || !allowed()) return
        ensureChannels(ctx)
        val key = notification.tag.ifBlank { "n${nextWebId}" }
        val id = web[key]?.first ?: nextWebId++
        web[key] = id to notification
        val open = Intent(ctx, MainActivity::class.java).setAction(MainActivity.ACTION_WEB_NOTIFICATION).putExtra("tag", key)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi = PendingIntent.getActivity(ctx, id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, WEB).setSmallIcon(R.drawable.ic_stat_ark)
            .setContentTitle(notification.title ?: notification.origin)
            .setContentText(notification.text).setSubText(notification.origin?.let { Uri.parse(it).host })
            .setStyle(NotificationCompat.BigTextStyle().bigText(notification.text))
            .setSilent(notification.silent).setContentIntent(pi).setAutoCancel(true).build()
        nm().notify(id, n)
    }

    override fun onCloseNotification(notification: WebNotification) {
        val key = notification.tag
        web.remove(key)?.let { nm().cancel(it.first) }
    }

    fun click(tag: String?) {
        val n = web.remove(tag ?: return) ?: return
        runCatching { n.second.click() }
    }
}
