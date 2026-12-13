package dev.vis.ark.browser

import dev.vis.ark.t
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.net.Uri
import androidx.compose.runtime.mutableStateListOf
import dev.vis.ark.data.Prefs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Installed web apps: a site with a web app manifest, on the home screen with its own icon, opening in a window
 * of its own (its colours, a splash while it starts, its own back history). Apps that accept shared text show
 * up in Android's share sheet.
 */
object WebApps {
    data class App(
        val id: String, val name: String, val startUrl: String, val scope: String,
        val theme: Int?, val background: Int?, val share: Share?,
    )
    /** A manifest's share_target, GET only: where shared text goes and under which parameter names. */
    data class Share(val action: String, val title: String?, val text: String?, val url: String?)

    val apps = mutableStateListOf<App>()
    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        val arr = runCatching { JSONArray(Prefs.getString("webapps") ?: "[]") }.getOrDefault(JSONArray())
        for (i in 0 until arr.length()) arr.getJSONObject(i).run {
            val sh = optJSONObject("share")?.let { Share(it.getString("action"), it.optString("title").ifBlank { null }, it.optString("text").ifBlank { null }, it.optString("url").ifBlank { null }) }
            apps += App(getString("id"), getString("name"), getString("start"), getString("scope"), if (has("theme")) getInt("theme") else null, if (has("bg")) getInt("bg") else null, sh)
        }
    }

    private fun save() {
        val arr = JSONArray()
        apps.forEach { a ->
            val o = JSONObject().put("id", a.id).put("name", a.name).put("start", a.startUrl).put("scope", a.scope)
            a.theme?.let { o.put("theme", it) }; a.background?.let { o.put("bg", it) }
            a.share?.let { o.put("share", JSONObject().put("action", it.action).put("title", it.title ?: "").put("text", it.text ?: "").put("url", it.url ?: "")) }
            arr.put(o)
        }
        Prefs.putString("webapps", arr.toString())
    }

    fun get(id: String?): App? { load(); return apps.firstOrNull { it.id == id } }

    /** Whether the page's manifest describes something installable (a name and somewhere to start). */
    fun installable(t: Tab): Boolean {
        val m = t.manifest ?: return false
        return !t.private && (m.optString("name").isNotBlank() || m.optString("short_name").isNotBlank()) && t.url.startsWith("http")
    }

    fun iconFile(ctx: Context, id: String) = File(File(ctx.filesDir, "webapps").apply { mkdirs() }, "$id.png")

    private fun color(s: String?): Int? = s?.trim()?.takeIf { it.isNotBlank() }?.let { runCatching { android.graphics.Color.parseColor(it) }.getOrNull() }

    /** Reads the manifest, fetches the icon, saves the app and asks the launcher to pin it. Call off the main thread. */
    fun install(ctx: Context, t: Tab): App {
        load()
        val m = t.manifest ?: error("This page isn't an app".t)
        fun abs(u: String?) = u?.takeIf { it.isNotBlank() }?.let { runCatching { URL(URL(t.url), it).toString() }.getOrNull() }
        val start = abs(m.optString("start_url")) ?: t.url
        val scope = abs(m.optString("scope")) ?: (start.substringBeforeLast('/') + "/")
        val name = m.optString("short_name").takeIf { it.isNotBlank() && it.length <= 14 } ?: m.optString("name").ifBlank { m.optString("short_name") }
        val id = "app-" + Integer.toHexString((m.optString("id").ifBlank { start }).hashCode())
        val share = m.optJSONObject("share_target")?.takeIf { it.optString("method", "GET").equals("GET", true) && it.optString("action").isNotBlank() }?.let { st ->
            val p = st.optJSONObject("params") ?: JSONObject()
            Share(abs(st.optString("action"))!!, p.optString("title").ifBlank { null }, p.optString("text").ifBlank { null }, p.optString("url").ifBlank { null })
        }
        val app = App(id, name, start, scope, color(m.optString("theme_color")), color(m.optString("background_color")), share)

        // The best icon: a maskable one fills Android's icon shape; otherwise the largest plain one.
        val icons = m.optJSONArray("icons") ?: JSONArray()
        val list = (0 until icons.length()).map { icons.getJSONObject(it) }.filter { it.optString("src").isNotBlank() }
        fun size(o: JSONObject) = o.optString("sizes").split(' ').mapNotNull { it.substringBefore('x').toIntOrNull() }.maxOrNull() ?: if (o.optString("sizes") == "any") 512 else 0
        val maskable = list.filter { it.optString("purpose").contains("maskable") }.maxByOrNull { size(it) }
        val plain = list.filter { it.optString("purpose").isBlank() || it.optString("purpose").contains("any") }.maxByOrNull { size(it) }
        val pick = maskable ?: plain ?: list.maxByOrNull { size(it) }
        val bmp = pick?.let { abs(it.optString("src")) }?.let { fetchBitmap(it) }
            ?: t.favicon?.takeIf { it.startsWith("http") }?.let { fetchBitmap(it) }
        val f = iconFile(ctx, id)
        bmp?.let { b -> f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val adaptive = maskable != null && bmp != null
        Prefs.putString("webapp.adaptive.$id", if (adaptive) "1" else null)

        android.os.Handler(android.os.Looper.getMainLooper()).post {
            apps.removeAll { it.id == id }; apps += app; save()
            pin(ctx, app)
            publishShare(ctx)
        }
        return app
    }

    fun launchIntent(ctx: Context, app: App, url: String? = null) =
        Intent(ctx, dev.vis.ark.PwaActivity::class.java).setAction(Intent.ACTION_VIEW)
            .setData(Uri.parse("ark-app://${app.id}"))
            .putExtra("app", app.id).apply { if (url != null) putExtra("url", url) }

    fun icon(ctx: Context, app: App): Icon {
        val f = iconFile(ctx, app.id)
        val b = if (f.exists()) BitmapFactory.decodeFile(f.path) else null
        return when {
            b == null -> Icon.createWithResource(ctx, dev.vis.ark.R.mipmap.ic_launcher)
            Prefs.getString("webapp.adaptive.${app.id}") == "1" -> Icon.createWithAdaptiveBitmap(b)
            else -> Icon.createWithAdaptiveBitmap(padded(b, app.background ?: android.graphics.Color.WHITE))
        }
    }

    /** A plain icon centred on its background colour, inside Android's adaptive icon safe zone. */
    private fun padded(b: Bitmap, bg: Int): Bitmap {
        val n = 432
        val out = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out)
        c.drawColor(bg)
        val inner = (n * 0.5f).toInt()
        val l = (n - inner) / 2
        c.drawBitmap(b, null, android.graphics.Rect(l, l, l + inner, l + inner), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        return out
    }

    private fun pin(ctx: Context, app: App) {
        val sm = ctx.getSystemService(ShortcutManager::class.java)
        if (sm?.isRequestPinShortcutSupported != true) { Browser.host?.snack("Your launcher doesn't support adding apps".t); return }
        val info = ShortcutInfo.Builder(ctx, app.id).setShortLabel(app.name.take(24)).setLongLabel(app.name)
            .setIcon(icon(ctx, app)).setIntent(launchIntent(ctx, app)).build()
        runCatching { sm.requestPinShortcut(info, null) }
        Browser.host?.snack("Installed %s".t(app.name))
    }

    const val SHARE_CATEGORY = "dev.vis.ark.WEBAPP_SHARE"

    /** Apps that accept shared text become direct-share targets in Android's share sheet. */
    fun publishShare(ctx: Context) {
        load()
        val sm = ctx.getSystemService(ShortcutManager::class.java) ?: return
        val list = apps.filter { it.share != null }.take(4).map { a ->
            ShortcutInfo.Builder(ctx, "share-" + a.id).setShortLabel(a.name.take(24)).setIcon(icon(ctx, a))
                .setCategories(setOf(SHARE_CATEGORY))
                .apply { if (android.os.Build.VERSION.SDK_INT >= 29) setLongLived(true) } // Android 10+ only
                .setIntent(launchIntent(ctx, a)).build()
        }
        runCatching {
            sm.removeAllDynamicShortcuts()
            if (list.isNotEmpty()) sm.addDynamicShortcuts(list)
        }
    }

    /** The address a share opens: the share_target's action with the shared title, text and link filled in. */
    fun shareUrl(app: App, title: String?, text: String?): String {
        val sh = app.share ?: return app.startUrl
        val link = text?.let { Regex("https?://\\S+").find(it)?.value }
        val b = Uri.parse(sh.action).buildUpon()
        sh.title?.let { k -> title?.let { b.appendQueryParameter(k, it) } }
        if (sh.url != null && link != null) {
            b.appendQueryParameter(sh.url, link)
            sh.text?.let { k -> text.replace(link, "").trim().takeIf { it.isNotBlank() }?.let { b.appendQueryParameter(k, it) } }
        } else sh.text?.let { k -> text?.let { b.appendQueryParameter(k, it) } }
        return b.build().toString()
    }

    fun remove(ctx: Context, app: App) {
        apps.remove(app); save()
        iconFile(ctx, app.id).delete()
        runCatching { ctx.getSystemService(ShortcutManager::class.java)?.disableShortcuts(listOf(app.id), "%s was removed from Ark".t(app.name)) }
        publishShare(ctx)
    }

    private fun fetchBitmap(url: String): Bitmap? = runCatching {
        val c = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 8_000; readTimeout = 10_000; setRequestProperty("User-Agent", Engine.userAgent(false)) }
        try { c.inputStream.use { BitmapFactory.decodeStream(it) } } finally { c.disconnect() }
    }.getOrNull()
}
