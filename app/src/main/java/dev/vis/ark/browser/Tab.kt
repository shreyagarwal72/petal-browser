package dev.vis.ark.browser

import dev.vis.ark.t
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import dev.vis.ark.data.Prefs
import dev.vis.ark.net.Net
import org.json.JSONObject
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.TranslationsController
import org.mozilla.geckoview.WebExtension

class Tab(
    val id: Long,
    val private: Boolean,
    initialUrl: String,
    val parentId: Long? = null,
    initialTitle: String = "",
) {
    /** The live page. Null while the tab sleeps: a restored tab costs nothing until you switch to it. */
    var session: GeckoSession? = null
        set(value) { field = value; asleep = value == null }

    /** No live page behind this tab right now (restored but not opened yet, or put to sleep). */
    var asleep by mutableStateOf(true)
        private set

    /**
     * Back/forward history, scroll and form state, as Gecko last reported it. For a sleeping tab that isn't
     * private this is null and the state waits on disk instead.
     */
    var state: GeckoSession.SessionState? = null
    /** [state] has changed since it was last written to disk. */
    var stateDirty = false

    var url by mutableStateOf(initialUrl)
    var title by mutableStateOf(initialTitle)
    var progress by mutableIntStateOf(0)
    var loading by mutableStateOf(false)
    var canBack by mutableStateOf(false)
    var canForward by mutableStateOf(false)
    var security by mutableStateOf<GeckoSession.ProgressDelegate.SecurityInformation?>(null)
    /** Bumped when a new preview of this tab has been captured (the picture itself lives in SessionStore). */
    var thumbVersion by mutableIntStateOf(0)
    var themeColor by mutableStateOf<Color?>(null)
    var iconUrl by mutableStateOf<String?>(null)
    var desktop by mutableStateOf(Prefs.desktopDefault)
    var zoom by mutableFloatStateOf(1f)
    var javascript by mutableStateOf(true)
    var trackingProtection by mutableStateOf(true)
    var blockedCount by mutableIntStateOf(0)
    val blockedHosts = mutableStateListOf<String>()
    var translation by mutableStateOf<TranslationsController.SessionTranslation.TranslationState?>(null)
    var translating by mutableStateOf(false)
    var offerTranslate by mutableStateOf(false)
    var fullscreen by mutableStateOf(false)
    var mediaRecording by mutableStateOf(false)
    /** Reading mode is showing over the page. */
    var reader by mutableStateOf(false)
    /** The "tap what to hide" picker is up on the page. */
    var picking by mutableStateOf(false)
    var lastUsed = System.currentTimeMillis()
    /** The page's web app manifest (Menu › Install app), as Gecko processed it. */
    var manifest by mutableStateOf<JSONObject?>(null)
    /** Set for an installed web app's window: addresses outside it open in Ark instead. */
    var appScope: String? = null
    /** For a web app's window: rebuild the page after its process died. */
    var onRecover: (() -> Unit)? = null
    /** The space this tab belongs to (0: none). */
    var space by mutableIntStateOf(0)

    /** Pinned in the tab switcher: first in line, and left alone by Clear and by closing unused tabs. */
    var pinned by mutableStateOf(false)

    /**
     * The page has reported a real address since its session was created. Until then Gecko's own empty first
     * document ("about:blank") must not replace the address the tab is on its way to.
     */
    var located = false
    /** Opened by a page (a link with target=_blank, window.open), not by the user. */
    var openedByPage = false

    /** The address whose load just failed (its error page is showing), and when Ark last retried one by itself. */
    var failedUri: String? = null
    var failedAt = 0L
    /** The data: URI of the retry/error page now standing in for [failedUri]. */
    var errorPage: String? = null
    /** Back already reopened the address bar for this error once; the next Back behaves normally. */
    var editOffered = false
    var autoRetried: String? = null
    var autoRetriedAt = 0L

    /** What add-ons changed about their toolbar button for this tab alone (see [AddonActions]). */
    val actions = androidx.compose.runtime.mutableStateMapOf<String, WebExtension.Action>()

    /** Port to our helper content script in the current page. */
    var port: WebExtension.Port? = null
    private var pending: ((JSONObject) -> Unit)? = null

    val host: String get() = runCatching { Uri.parse(url).host }.getOrNull()?.removePrefix("www.") ?: ""
    val displayTitle: String get() = title.ifBlank { host.ifBlank { url.takeIf { it.isNotBlank() && it != "about:blank" } ?: "New tab".t } }
    val favicon: String? get() = iconUrl ?: host.takeIf { it.isNotBlank() }?.let { Net.faviconFor(it) }
    val isSecure get() = security?.isSecure == true

    fun send(msg: JSONObject) { runCatching { port?.postMessage(msg) } }

    /** Ask the content script for the page's visible text (fallback for page extraction). */
    fun requestText(cb: (JSONObject) -> Unit): Boolean {
        val p = port ?: return false
        pending = cb
        runCatching { p.postMessage(JSONObject().put("type", "extract")) }.onFailure { pending = null; return false }
        return true
    }

    fun onPortMessage(o: JSONObject) {
        when (o.optString("type")) {
            "meta" -> {
                themeColor = parseColor(o.optString("theme"))
                o.optString("icon").takeIf { it.startsWith("http") }?.let { iconUrl = it }
            }
            "text" -> { pending?.invoke(o); pending = null }
            "warm" -> if (!private) Engine.warm(o.optString("url"))
            "login" -> Fire.loginSeen(this, runCatching { Uri.parse(o.optString("url")).host }.getOrNull() ?: host)
            "reader" -> {
                reader = o.optBoolean("on")
                if (!reader) Listen.tabChanged(this)
                if (o.optBoolean("failed")) Browser.host?.snack("There's no article on this page to read".t)
            }
            "readerSize" -> Prefs.readerSize = o.optInt("size", 100).coerceIn(70, 180)
            "picker" -> picking = o.optBoolean("on")
            "hidden" -> Browser.elementHidden(this, o.optString("selector"))
        }
    }

    private val rgb = Regex("""rgba?\((\d+),\s*(\d+),\s*(\d+)(?:,\s*([\d.]+))?\)""")

    /** A CSS colour as the page gave it: "#rgb", "#rrggbb", "#rrggbbaa" or the computed "rgb(…)" form. */
    private fun parseColor(s: String): Color? {
        val t = s.trim()
        if (t.startsWith("#")) {
            val h = t.drop(1)
            val full = when (h.length) { 3, 4 -> h.map { "$it$it" }.joinToString(""); 6, 8 -> h; else -> return null }
            val v = full.toLongOrNull(16) ?: return null
            if (full.length == 8) {
                if ((v and 0xFF) < 128) return null
                return Color(((v shr 24) and 0xFF).toInt(), ((v shr 16) and 0xFF).toInt(), ((v shr 8) and 0xFF).toInt())
            }
            return Color(((v shr 16) and 0xFF).toInt(), ((v shr 8) and 0xFF).toInt(), (v and 0xFF).toInt())
        }
        val m = rgb.find(t) ?: return null
        val (r, g, b) = m.destructured
        val a = m.groupValues[4].toFloatOrNull() ?: 1f
        if (a < 0.5f) return null
        return Color(r.toInt().coerceIn(0, 255), g.toInt().coerceIn(0, 255), b.toInt().coerceIn(0, 255))
    }
}
