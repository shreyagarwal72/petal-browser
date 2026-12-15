package dev.vis.ark.update

import dev.vis.ark.t
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import dev.vis.ark.BuildConfig
import dev.vis.ark.MainActivity
import dev.vis.ark.data.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class Release(val version: String, val notes: String, val apkUrl: String, val apkSize: Long, val page: String)

enum class UpdateState { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, INSTALLING, ERROR }

/** Checks GitHub releases for a newer version and installs it with the system package installer. */
object Updater {
    private const val API = "https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest"
    private const val RELEASES = "https://github.com/${BuildConfig.UPDATE_REPO}/releases"
    const val LATEST_PAGE = "$RELEASES/latest"
    private val stableTag = Regex("""v[0-9]+\.[0-9]+\.[0-9]+""")
    private const val CHECK_INTERVAL = 24 * 60 * 60 * 1000L
    private const val RETRY_INTERVAL = 15 * 60 * 1000L
    private const val CHANNEL = "updates"
    const val ACTION_SHOW = "dev.vis.ark.SHOW_UPDATE"

    val state = mutableStateOf(UpdateState.IDLE)
    val latest = mutableStateOf<Release?>(null)
    val progress = mutableFloatStateOf(0f)
    val message = mutableStateOf("")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var ctx: Context

    fun init(c: Context) {
        if (::ctx.isInitialized) return
        ctx = c.applicationContext
        val old = File(ctx.cacheDir, "update")
        kotlin.concurrent.thread(name = "ark-update-clean") { runCatching { old.deleteRecursively() } }
    }

    val currentVersion: String get() = BuildConfig.VERSION_NAME

    /** Check daily on launch, with a shorter wait after network failures. */
    fun checkIfDue() {
        if (!Prefs.autoUpdate) return
        val success = Prefs.updateLastCheck.toLongOrNull() ?: 0L
        val failure = Prefs.updateLastFailure.toLongOrNull() ?: 0L
        if (!isDue(System.currentTimeMillis(), success, failure)) return
        check(notify = true)
    }

    internal fun isDue(now: Long, success: Long, failure: Long): Boolean {
        val elapsed = now - maxOf(success, failure)
        val interval = if (failure > success) RETRY_INTERVAL else CHECK_INTERVAL
        return (success == 0L && failure == 0L) || elapsed < 0 || elapsed >= interval
    }

    fun check(notify: Boolean = false) {
        if (state.value == UpdateState.CHECKING || state.value == UpdateState.DOWNLOADING || state.value == UpdateState.INSTALLING) return
        state.value = UpdateState.CHECKING
        message.value = ""
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { fetchLatest() } }
            r.onSuccess { rel ->
                Prefs.updateLastCheck = System.currentTimeMillis().toString()
                Prefs.updateLastFailure = "0"
                latest.value = rel
                if (isNewer(rel.version, currentVersion)) {
                    state.value = UpdateState.AVAILABLE
                    if (notify) notifyAvailable(rel)
                } else state.value = UpdateState.UP_TO_DATE
            }.onFailure {
                Prefs.updateLastFailure = System.currentTimeMillis().toString()
                message.value = "Couldn't reach GitHub. Check your connection.".t
                state.value = UpdateState.ERROR
            }
        }
    }

    internal fun fetchLatest(
        api: () -> Release = ::fetchFromApi,
        web: () -> Release = ::fetchFromWeb,
    ): Release = try {
        api()
    } catch (_: Exception) {
        web()
    }

    private fun connection(url: String) =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 10_000
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", "Ark/$currentVersion")
        }

    private fun fetchFromApi(): Release {
        val conn = connection(API)
        try {
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val tag = json.getString("tag_name")
            require(stableTag.matches(tag))
            val assets = json.getJSONArray("assets")
            val apks = (0 until assets.length()).map { assets.getJSONObject(it) }
                .filter { it.getString("name").endsWith(".apk") }
            val asset = pickAsset(apks) ?: error("No compatible APK")
            return Release(
                version = tag.removePrefix("v"),
                notes = json.optString("body", ""),
                apkUrl = asset.getString("browser_download_url"),
                apkSize = asset.optLong("size", 0L),
                page = json.optString("html_url", ""),
            )
        } finally {
            conn.disconnect()
        }
    }

    // The public site redirects directly to the stable tag, even when api.github.com is unavailable.
    private fun fetchFromWeb(): Release {
        val conn = connection(LATEST_PAGE)
        val release = try {
            conn.requestMethod = "HEAD"
            check(conn.responseCode in setOf(301, 302, 303, 307, 308))
            releaseFromRedirect(checkNotNull(conn.getHeaderField("Location")), Build.SUPPORTED_ABIS)
        } finally {
            conn.disconnect()
        }
        if (!isNewer(release.version, currentVersion)) return release

        // A tag can exist before all APKs have been uploaded. Don't offer a missing build.
        val asset = connection(release.apkUrl)
        try {
            asset.requestMethod = "HEAD"
            check(asset.responseCode in setOf(200, 302, 303, 307, 308))
            return release
        } finally {
            asset.disconnect()
        }
    }

    internal fun releaseFromRedirect(location: String, abis: Array<String>): Release {
        val page = URL(URL(LATEST_PAGE), location).toExternalForm()
        val tag = page.removePrefix("$RELEASES/tag/")
        require(stableTag.matches(tag))
        val name = abis.firstNotNullOfOrNull(::apkName) ?: error("No compatible APK")
        // Pin the download to the version shown, even if another release ships before installation.
        return Release(tag.removePrefix("v"), "", "$RELEASES/download/$tag/$name", 0L, page)
    }

    private fun apkName(abi: String): String? = when (abi) {
        "arm64-v8a" -> "Ark.apk"
        "armeabi-v7a", "x86_64" -> "Ark-$abi.apk"
        else -> null
    }

    /**
     * The APK built for this device's CPU. Releases ship Ark.apk (arm64), Ark-armeabi-v7a.apk (32-bit ARM) and Ark-x86_64.apk;
     * Ark-<abi>.apk is also recognised in case more builds are added later.
     */
    private fun pickAsset(apks: List<JSONObject>): JSONObject? {
        fun named(n: String) = apks.firstOrNull { it.getString("name") == n }
        for (abi in Build.SUPPORTED_ABIS) {
            named(apkName(abi) ?: "Ark-$abi.apk")?.let { return it }
            if (abi == "arm64-v8a") named("Ark-$abi.apk")?.let { return it }
        }
        return null
    }

    internal fun isNewer(remote: String, local: String): Boolean {
        fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val a = parts(remote); val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** Downloads the release APK and hands it to the system installer. */
    fun install(activity: Context) {
        val rel = latest.value ?: return
        if (state.value == UpdateState.DOWNLOADING || state.value == UpdateState.INSTALLING) return
        if (!activity.packageManager.canRequestPackageInstalls()) {
            message.value = "Allow Ark to install apps, then tap Update again.".t
            activity.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }
        message.value = ""
        state.value = UpdateState.DOWNLOADING
        progress.floatValue = 0f
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val apk = download(rel)
                    verify(apk)
                    commit(apk)
                }
            }
            result.onSuccess { state.value = UpdateState.INSTALLING }
                .onFailure { fail("Update failed: %s".t(it.message ?: it.javaClass.simpleName)) }
        }
    }

    private fun download(rel: Release): File {
        val dir = File(ctx.cacheDir, "update").apply { mkdirs() }
        val out = File(dir, "update.apk")
        val whole = runCatching { downloadInParts(rel, out) }.isSuccess
        if (!whole) { progress.floatValue = 0f; downloadWhole(rel, out) }
        if (rel.apkSize > 0 && out.length() != rel.apkSize) error("download incomplete".t)
        return out
    }

    private const val CONNECTIONS = 8
    private const val PART = 4L * 1024 * 1024

    /** Opens bytes [from]..[to] of [url], following GitHub's redirect to its CDN. The caller disconnects it. */
    private fun openRange(url: String, from: Long, to: Long): HttpURLConnection {
        var at = URL(url)
        repeat(6) {
            val conn = (at.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 8_000; readTimeout = 8_000
                setRequestProperty("User-Agent", "Ark/$currentVersion")
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("Range", "bytes=$from-$to")
                // A slow connection must not be picked up again for the next part.
                setRequestProperty("Connection", "close")
            }
            try {
                val code = conn.responseCode
                if (code == 206) return conn
                if (code !in 300..399) error("HTTP $code")
                at = URL(at, conn.getHeaderField("Location") ?: error("HTTP $code"))
            } catch (e: Exception) {
                conn.disconnect()
                throw e
            }
            conn.disconnect()
        }
        error("too many redirects")
    }

    /**
     * GitHub's CDN limits each connection, often to a crawl, so the APK comes in parts over several at once. A part
     * whose connection stalls, or is far slower than the others, carries on from the same byte over a new one.
     */
    private fun downloadInParts(rel: Release, out: File) {
        val probe = openRange(rel.apkUrl, 0, 0)
        val cdn = probe.url.toString()
        val total = try { probe.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull() } finally { probe.disconnect() }
        if (total == null || total <= 0) error("unknown size")

        val next = java.util.concurrent.atomic.AtomicLong(0)
        val done = java.util.concurrent.atomic.AtomicLong(0)
        val posted = java.util.concurrent.atomic.AtomicInteger(-1)
        val failure = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        val started = System.nanoTime()

        fun part(file: java.io.RandomAccessFile, from: Long, to: Long) {
            val buf = ByteArray(64 * 1024)
            var at = from
            var failures = 0
            while (at <= to && failure.get() == null) {
                val before = at
                try {
                    // After trouble, go back to GitHub's own address: the CDN link it gave out may have expired.
                    val conn = openRange(if (failures == 0) cdn else rel.apkUrl, at, to)
                    try {
                        file.seek(at)
                        var since = System.nanoTime()
                        var got = 0L
                        conn.inputStream.use { input ->
                            while (at <= to && failure.get() == null) {
                                val n = input.read(buf, 0, minOf(buf.size.toLong(), to - at + 1).toInt())
                                if (n < 0) break
                                file.write(buf, 0, n)
                                at += n; got += n
                                val all = done.addAndGet(n.toLong())
                                val pct = (all * 100 / total).toInt()
                                if (posted.getAndSet(pct) != pct) scope.launch { progress.floatValue = maxOf(progress.floatValue, all.toFloat() / total) }
                                val now = System.nanoTime()
                                if (now - since > 5_000_000_000L) {
                                    val mine = got.toDouble() / (now - since)
                                    val usual = all.toDouble() / (now - started) / CONNECTIONS
                                    if (mine < usual / 3) break
                                    since = now; got = 0
                                }
                            }
                        }
                    } finally {
                        conn.disconnect()
                    }
                } catch (e: Exception) {
                    if (at > before) failures = 1 else failures++
                    if (failures >= 6) throw e
                    Thread.sleep(400L * failures)
                }
            }
        }

        java.io.RandomAccessFile(out, "rw").use { it.setLength(total) }
        val workers = List(CONNECTIONS) {
            kotlin.concurrent.thread(name = "ark-update-$it") {
                try {
                    java.io.RandomAccessFile(out, "rw").use { file ->
                        while (failure.get() == null) {
                            val from = next.getAndAdd(PART)
                            if (from >= total) break
                            part(file, from, minOf(from + PART, total) - 1)
                        }
                    }
                } catch (e: Throwable) {
                    failure.compareAndSet(null, e)
                }
            }
        }
        workers.forEach { it.join() }
        failure.get()?.let { throw it }
        if (done.get() != total) error("download incomplete")
    }

    /** The plain way, over one connection, for when the parts don't work out. */
    private fun downloadWhole(rel: Release, out: File) {
        var url = URL(rel.apkUrl)
        var conn: HttpURLConnection
        // GitHub redirects release downloads to its CDN
        while (true) {
            conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000; readTimeout = 30_000
                setRequestProperty("User-Agent", "Ark/$currentVersion")
            }
            val code = conn.responseCode
            if (code in 300..399) { url = URL(url, conn.getHeaderField("Location")); conn.disconnect(); continue }
            if (code != 200) error("HTTP $code")
            break
        }
        try {
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: rel.apkSize
            var lastPosted = -1
            conn.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(128 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt()
                            if (pct != lastPosted) { lastPosted = pct; val p = done.toFloat() / total; scope.launch { progress.floatValue = p } }
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    /** Refuses an APK that isn't signed with Ark's own key (a tampered download, or someone else's build). */
    private fun verify(apk: File) {
        val pm = ctx.packageManager
        @Suppress("DEPRECATION")
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val info = if (Build.VERSION.SDK_INT >= 33) pm.getPackageArchiveInfo(apk.path, android.content.pm.PackageManager.PackageInfoFlags.of(flags.toLong()))
            else @Suppress("DEPRECATION") pm.getPackageArchiveInfo(apk.path, flags)
        @Suppress("DEPRECATION")
        val signers = if (Build.VERSION.SDK_INT >= 28) info?.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
            else info?.signatures
        if (info == null) { apk.delete(); error("the download is damaged".t) }
        val want = BuildConfig.UPDATE_CERT_SHA256.lowercase()
        val ok = signers?.any { s -> java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } == want } == true
        if (!ok) { apk.delete(); error("the download isn't signed by Ark".t) }
    }

    private fun commit(apk: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out, 256 * 1024) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pending = PendingIntent.getBroadcast(ctx, id, Intent(ctx, UpdateReceiver::class.java).setPackage(ctx.packageName), flags)
            session.commit(pending.intentSender)
        }
    }

    internal fun fail(msg: String) {
        message.value = msg
        state.value = if (latest.value != null) UpdateState.AVAILABLE else UpdateState.ERROR
    }

    private fun notifyAvailable(rel: Release) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "App updates".t, NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, MainActivity::class.java).setAction(ACTION_SHOW).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = android.app.Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Ark %s is available".t(rel.version))
            .setContentText("Tap to update".t)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        nm.notify(0x41524B, n)
    }
}

class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { context.startActivity(it) }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.fail("Update cancelled.".t)
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                Updater.fail("This install was signed with a different key. Uninstall it and install the APK from GitHub once.".t)
            else -> Updater.fail("Update failed (%s)".t(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: status))
        }
    }
}
