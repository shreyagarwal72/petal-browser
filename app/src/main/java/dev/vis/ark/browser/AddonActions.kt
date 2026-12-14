package dev.vis.ark.browser

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.WebExtension

/**
 * Add-on buttons: what an add-on puts in a desktop browser's toolbar (a "browser action") or address bar (a
 * "page action"). Ark lists them in the menu. Tapping one runs it, which for most add-ons opens their panel:
 * uBlock Origin's, with its power switch, element picker and zapper, is the one people look for.
 *
 * This is also where add-ons get to open, switch and close tabs, which their panels rely on ("open the dashboard").
 */
object AddonActions {
    /** One button for the tab in front. [page]: it's a page action, there only on the pages the add-on chose. */
    class Button(val ext: WebExtension, val action: WebExtension.Action, val page: Boolean) {
        /** What tapping it does: the add-on's click, which opens its panel if it has one. */
        fun run() { Browser.markFront(); action.click() }

        val label: String get() = (if (page) action.title else null)?.takeIf { it.isNotBlank() } ?: ext.metaData.name ?: action.title ?: ext.id
        val badge: String? get() = action.badgeText?.takeIf { it.isNotBlank() }
    }

    /** An add-on's panel while it is open. */
    class Panel(val ext: WebExtension, val session: GeckoSession)

    var panel by mutableStateOf<Panel?>(null)
        private set
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** Each add-on's button as it is on every tab, by "b:" or "p:" and the add-on's id. Tabs keep their own changes. */
    private val defaults = mutableStateMapOf<String, WebExtension.Action>()

    /** The buttons to offer for [t] (or with no tab open): enabled add-ons only, browser actions first. */
    fun buttons(t: Tab?): List<Button> {
        val out = ArrayList<Button>()
        for (ext in Engine.extensions) {
            if (!ext.metaData.enabled) continue
            if (t?.private == true && !ext.metaData.allowedInPrivateBrowsing) continue
            merged(t, "b:" + ext.id)?.let { out += Button(ext, it, page = false) }
            // A page action is hidden until the add-on shows it for this page.
            merged(t, "p:" + ext.id)?.takeIf { it.enabled == true }?.let { out += Button(ext, it, page = true) }
        }
        return out
    }

    private fun merged(t: Tab?, key: String): WebExtension.Action? {
        val base = defaults[key]
        val own = t?.actions?.get(key) ?: return base
        return if (base != null) own.withDefault(base) else own
    }

    /** The first button of [ext], for "Open" on the add-ons screen. */
    fun buttonOf(ext: WebExtension, t: Tab?): Button? = buttons(t).firstOrNull { it.ext.id == ext.id }

    private fun delegate(t: Tab?) = object : WebExtension.ActionDelegate {
        override fun onBrowserAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
            (t?.actions ?: defaults)["b:" + extension.id] = action
        }

        override fun onPageAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
            (t?.actions ?: defaults)["p:" + extension.id] = action
        }

        override fun onTogglePopup(extension: WebExtension, action: WebExtension.Action): GeckoResult<GeckoSession>? = open(extension, toggle = true)
        override fun onOpenPopup(extension: WebExtension, action: WebExtension.Action): GeckoResult<GeckoSession>? = open(extension, toggle = false)
    }

    /** Called whenever the list of installed add-ons was read again. */
    fun sync() {
        val live = Engine.extensions.map { it.id }.toSet()
        defaults.keys.filter { it.substring(2) !in live }.forEach { defaults.remove(it) }
        panel?.let { if (it.ext.id !in live) closePanel() }
        for (ext in Engine.extensions) {
            ext.setActionDelegate(delegate(null))
            ext.tabDelegate = object : WebExtension.TabDelegate {
                override fun onNewTab(source: WebExtension, createDetails: WebExtension.CreateTabDetails): GeckoResult<GeckoSession>? {
                    val front = createDetails.active != false
                    if (front) closePanel()
                    return GeckoResult.fromValue(Browser.adopt(createDetails.url ?: "", select = front))
                }

                override fun onOpenOptionsPage(source: WebExtension) {
                    closePanel()
                    source.metaData.optionsPageUrl?.let { Browser.newTab(it) }
                }
            }
        }
        Browser.tabs.forEach { t -> t.session?.let { attach(t, it) } }
    }

    /** A tab's own handlers: its version of each button, and add-ons switching to it or closing it. */
    fun attach(t: Tab, s: GeckoSession) {
        for (ext in Engine.extensions) {
            s.webExtensionController.setActionDelegate(ext, delegate(t))
            s.webExtensionController.setTabDelegate(ext, object : WebExtension.SessionTabDelegate {
                override fun onCloseTab(source: WebExtension?, session: GeckoSession): GeckoResult<AllowOrDeny> {
                    Browser.tabOf(session)?.let { Browser.close(it, undoable = false) }
                    return GeckoResult.allow()
                }

                override fun onUpdateTab(extension: WebExtension, session: GeckoSession, details: WebExtension.UpdateTabDetails): GeckoResult<AllowOrDeny> {
                    // Gecko loads a new address itself; bringing the tab to the front is Ark's part.
                    if (details.active == true) Browser.tabOf(session)?.let { closePanel(); Browser.select(it) }
                    return GeckoResult.allow()
                }
            })
        }
    }

    /**
     * The page for [ext]'s panel. Gecko loads the panel into the session returned here. With [toggle], asking
     * for the panel that's already open closes it instead.
     */
    private fun open(ext: WebExtension, toggle: Boolean): GeckoResult<GeckoSession>? {
        val old = panel
        closePanel()
        if (toggle && old?.ext?.id == ext.id) return null
        val s = GeckoSession(GeckoSessionSettings.Builder().build())
        s.contentDelegate = object : GeckoSession.ContentDelegate {
            // Panels close themselves once you pick something (uBlock Origin's does when you start the element picker).
            override fun onCloseRequest(session: GeckoSession) { main.post { if (panel?.session === session) closePanel() } }
        }
        s.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                main.post { if (panel?.session === session) closePanel() }
                return GeckoResult.fromValue(Browser.adopt(uri))
            }
        }
        s.promptDelegate = Browser.panelPrompts()
        s.open(Engine.runtime)
        panel = Panel(ext, s)
        return GeckoResult.fromValue(s)
    }

    fun closePanel() {
        val p = panel ?: return
        panel = null
        runCatching { p.session.closeWithFiles() }
    }
}
