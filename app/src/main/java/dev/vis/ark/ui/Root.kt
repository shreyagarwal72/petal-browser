@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package dev.vis.ark.ui

import dev.vis.ark.t
import android.graphics.Bitmap
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import dev.vis.ark.MainActivity
import dev.vis.ark.browser.Browser
import dev.vis.ark.browser.Downloads
import dev.vis.ark.browser.Req
import dev.vis.ark.data.Prefs
import org.mozilla.geckoview.GeckoView

sealed interface Sheet {
    data class Search(val prefill: String = "", val private: Boolean = false, val newTab: Boolean = true) : Sheet
    data object Menu : Sheet
    data object AddTo : Sheet
    data object Summary : Sheet
    data object Translate : Sheet
    data object Site : Sheet
    data class Browse(val query: String) : Sheet
}

@Composable
fun ArkRoot(activity: MainActivity) {
    val cs = MaterialTheme.colorScheme
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var lastSheet by remember { mutableStateOf<Sheet?>(null) }
    var screen by remember { mutableStateOf(Screen.None) }
    var switcher by remember { mutableStateOf(false) }
    var finding by remember { mutableStateOf(false) }
    var gecko by remember { mutableStateOf<GeckoView?>(null) }
    val tab = Browser.current
    val dark = isAppDark()
    val ime = WindowInsets.isImeVisible
    val snackHost = remember { SnackbarHostState() }
    if (sheet != null) lastSheet = sheet

    // Intents asking for the search sheet (launcher shortcut, assist, …)
    LaunchedEffect(MainActivity.pendingSearch) {
        MainActivity.pendingSearch?.let {
            sheet = if (it == "\u0000private") Sheet.Search(private = true) else Sheet.Search(it)
            MainActivity.pendingSearch = null
        }
    }
    // "Update available" notification → Settings, where the update card lives.
    LaunchedEffect(MainActivity.pendingUpdate) {
        if (MainActivity.pendingUpdate) { sheet = null; switcher = false; screen = Screen.Settings; MainActivity.pendingUpdate = false }
    }
    // Fix a mistyped address: the search sheet with the failed address in it, loading in the same tab.
    fun editFailed(t: dev.vis.ark.browser.Tab) {
        t.editOffered = true
        switcher = false; screen = Screen.None; finding = false
        sheet = Sheet.Search(t.failedUri ?: t.url, t.private, newTab = false)
    }
    // "Edit address" on an error page.
    LaunchedEffect(Browser.editRequest) {
        val id = Browser.editRequest ?: return@LaunchedEffect
        Browser.editRequest = null
        if (Browser.handover) return@LaunchedEffect
        Browser.tabs.firstOrNull { it.id == id }?.takeIf { it.id == Browser.currentId }?.let { editFailed(it) }
    }
    // New tab: Arc's search sheet, or the homepage when one is set (Settings › Home › Homepage).
    fun openNew(private: Boolean) {
        val home = homepageUrl()
        if (home != null) { sheet = null; Browser.newTab(home, private) } else sheet = Sheet.Search(private = private)
    }
    // Fresh install / no tabs: open straight into search like Arc (or load the homepage).
    // Not when another app started Ark to open a link: that link's tab is about to appear.
    LaunchedEffect(Unit) {
        if (Prefs.autoKeyboard && Browser.tabs.isEmpty() && sheet == null && homepageUrl() == null && !MainActivity.launchedWithLink) sheet = Sheet.Search()
        MainActivity.launchedWithLink = false
    }
    // A link from another app opened a tab: show it, not whatever sheet or screen was on top.
    LaunchedEffect(MainActivity.openedFromIntent) {
        if (MainActivity.openedFromIntent > 0) { sheet = null; switcher = false; screen = Screen.None; finding = false }
    }
    // With a homepage set there's no empty home screen: show the page whenever no tab is open.
    LaunchedEffect(Browser.current == null, switcher, Prefs.homeMode, Prefs.homeUrl) {
        val home = homepageUrl()
        if (Browser.current == null && !switcher && home != null) Browser.newTab(home)
    }

    LaunchedEffect(MainActivity.snack) {
        val s = MainActivity.snack ?: return@LaunchedEffect
        snackHost.currentSnackbarData?.dismiss()
        // Material's short duration (4 s) for every note, with or without a button: the long one (10 s) lingers
        // too much for "Closed tab". Going through SnackbarDuration also applies the system's accessibility
        // timeout, for people who need longer to reach the button.
        val res = snackHost.showSnackbar(s.message, s.action, withDismissAction = false, duration = SnackbarDuration.Short)
        if (res == SnackbarResult.ActionPerformed) s.onAction?.invoke()
        if (MainActivity.snack?.id == s.id) MainActivity.snack = null
    }
    LaunchedEffect(Downloads.active.size) { if (Downloads.active.isNotEmpty()) activity.askNotificationsOnce() }

    val statusColor = if (tab != null && screen == Screen.None && !switcher && !tab.reader) tab.themeColor ?: cs.surfaceContainer else cs.surface
    SideEffect {
        val c = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        c.isAppearanceLightStatusBars = if (switcher || screen != Screen.None || tab == null) !dark else statusColor.luminance() > 0.5f
        c.isAppearanceLightNavigationBars = !dark
    }

    val swipeTarget = remember { arrayOfNulls<Long>(1) }
    fun captureThen(next: () -> Unit) {
        val gv = gecko; val t = Browser.current
        if (gv == null || t == null || gv.session == null) { next(); return }
        // The tap that asked for the picture always goes through: once, and after 160 ms at the latest. A page
        // that can't be captured (still blank, crashed, its compositor paused) never answers, and waiting on
        // it is what made the tabs button and the tab swipe do nothing at all.
        var done = false
        fun go() { if (!done) { done = true; next() } }
        gv.postDelayed({ go() }, 160)
        runCatching {
            gv.capturePixels().accept({ bmp: Bitmap? ->
                // Shrunk and written out off the main thread; only a few previews stay in memory.
                if (bmp != null) dev.vis.ark.data.SessionStore.storeThumb(t.id, bmp, persist = !t.private && !Prefs.forget) { t.thumbVersion++ }
                go()
            }, { go() })
        }.onFailure { go() }
    }

    fun openSwitcher() { dev.vis.ark.Perf.mark("switcherTap"); captureThen { switcher = true; dev.vis.ark.Perf.mark("switcherOpen") } }

    fun menuAction(a: MenuAction) {
        val t = Browser.current
        when (a) {
            MenuAction.EditUrl -> sheet = Sheet.Search(t?.let { dev.vis.ark.browser.Search.queryOf(it.url) ?: it.url } ?: "", t?.private == true, newTab = t == null)
            MenuAction.Summarize -> sheet = if (t != null) Sheet.Summary else null
            MenuAction.Find -> { sheet = null; finding = t != null }
            MenuAction.Translate -> sheet = if (t != null) Sheet.Translate else null
            MenuAction.SiteSettings -> sheet = if (t != null) Sheet.Site else null
            MenuAction.History -> { sheet = null; screen = Screen.History }
            MenuAction.Downloads -> { sheet = null; screen = Screen.Downloads }
            MenuAction.Extensions -> { sheet = null; screen = Screen.Extensions }
            MenuAction.Settings -> { sheet = null; screen = Screen.Settings }
            MenuAction.PrivateTab -> sheet = Sheet.Search(private = true)
            MenuAction.HomeScreen -> {
                sheet = null
                t?.let { tt ->
                    // A site with a web app manifest installs as an app of its own; any other page gets a shortcut.
                    if (dev.vis.ark.browser.WebApps.installable(tt)) kotlin.concurrent.thread {
                        runCatching { dev.vis.ark.browser.WebApps.install(activity, tt) }.onFailure { Browser.host?.snack("Couldn't install: %s".t(it.message)) }
                    } else activity.addToHomeScreen(tt.url, tt.displayTitle)
                }
            }
            MenuAction.Pdf -> {
                sheet = null
                t?.session?.saveAsPdf()?.accept({ stream ->
                    if (stream != null) Downloads.saveStream(activity, stream, (t.displayTitle.take(60).replace(Regex("[\\\\/:*?\"<>|]"), "_")) + ".pdf", "application/pdf", -1, t.url, t.private)
                }, { e -> Browser.host?.snack("Couldn't save PDF: %s".t(e?.message)) })
            }
            MenuAction.Print -> { sheet = null; runCatching { t?.session?.printPageContent() }.onFailure { Browser.host?.snack("Printing isn't available".t) } }
            MenuAction.Reader -> { sheet = null; t?.let { Browser.toggleReader(it, cs.surface.toArgb(), cs.onSurface.toArgb(), cs.primary.toArgb()) } }
            MenuAction.Hide -> { sheet = null; t?.let { Browser.pickElement(it, cs.inverseSurface.toArgb(), cs.inverseOnSurface.toArgb(), cs.primary.toArgb(), cs.onPrimary.toArgb()) } }
            MenuAction.Duplicate -> { sheet = null; t?.let { Browser.duplicate(it) } }
            MenuAction.Reopen -> { sheet = null; Browser.reopenLast() }
            MenuAction.AddTo -> sheet = if (t != null) Sheet.AddTo else null
            MenuAction.Saved -> { sheet = null; screen = Screen.Saved }
            MenuAction.LockTab -> {
                sheet = null
                if (t == null) Unit
                else if (!activity.canAuthenticate()) Browser.host?.snack("Set up a screen lock or fingerprint in Android settings first".t)
                else Browser.push(Req.Confirm(
                    "Lock to this tab?".t,
                    "Only this page can be used until you unlock Ark with your fingerprint, face or screen lock: no other tabs, history, settings or saved passwords. Handy when you hand someone your phone.".t,
                    "Lock tab".t,
                ) { Prefs.handover = true; Browser.closeLoginOffer() })
            }
            MenuAction.ExitClear -> {
                sheet = null
                val n = Prefs.fireproof.size
                Browser.push(Req.Confirm(
                    "Clear everything and close Ark?".t,
                    "This closes all your tabs and erases history, cookies, site data and sign-ins right now. It can't be undone.".t +
                        if (n == 1) " Your fireproofed site stays signed in.".t else if (n > 0) " Your %s fireproofed sites stay signed in.".t(n) else "",
                    "Exit & clear".t,
                ) { dev.vis.ark.browser.Fire.burn { activity.finishAndRemoveTask() } })
            }
        }
    }

    // Settings › Menu & gestures: what a swipe along the bar or holding one of its buttons does.
    fun flick(dir: Int) {
        // Several steps can fire before the (async) thumbnail capture finishes, so step from
        // the tab we're already heading to rather than the one still on screen.
        val cur = Browser.current
        val list = Browser.visibleTabs(cur?.private == true)
        val i = list.indexOfFirst { it.id == (swipeTarget[0] ?: Browser.currentId) }
        list.getOrNull(i + dir)?.let { target ->
            swipeTarget[0] = target.id
            captureThen { Browser.select(target); if (swipeTarget[0] == target.id) swipeTarget[0] = null }
        }
    }
    fun gesture(action: String) {
        val t = Browser.current
        when (action) {
            "next" -> flick(1)
            "previous" -> flick(-1)
            "menu" -> sheet = Sheet.Menu
            "tabs" -> openSwitcher()
            "new" -> openNew(t?.private == true)
            "private" -> sheet = Sheet.Search(private = true)
            "close" -> t?.let { Browser.close(it) }
            "reopen" -> Browser.reopenLast()
            "back" -> if (t?.canBack == true) t.session?.goBack()
            "forward" -> if (t?.canForward == true) t.session?.goForward()
            "reload" -> t?.let { Browser.ensureSession(it).reload() }
            "find" -> menuAction(MenuAction.Find)
            "share" -> t?.let { Browser.host?.share(it.title, it.url) }
            "add" -> menuAction(MenuAction.AddTo)
            "saved" -> menuAction(MenuAction.Saved)
            "history" -> menuAction(MenuAction.History)
            "downloads" -> menuAction(MenuAction.Downloads)
        }
    }

    // Locked to one tab: whatever else was open goes away, and nothing but the page answers.
    val handover = Browser.handover
    LaunchedEffect(handover) { if (handover) { sheet = null; switcher = false; screen = Screen.None; finding = false } }

    BackHandler {
        val t = Browser.current
        when {
            handover -> when {
                Browser.fullscreen -> t?.session?.exitFullScreen()
                t?.canBack == true -> t.session?.goBack()
            }
            sheet != null -> sheet = null
            screen != Screen.None -> screen = Screen.None
            switcher -> switcher = false
            finding -> finding = false
            Browser.fullscreen -> t?.session?.exitFullScreen()
            t != null && t.picking -> Browser.pickElement(t)
            t != null && t.reader -> Browser.toggleReader(t, cs.surface.toArgb(), cs.onSurface.toArgb(), cs.primary.toArgb())
            // A page that failed to load with nowhere to go back to: Back returns to the address bar to fix it.
            t != null && t.failedUri != null && !t.canBack && !t.editOffered -> editFailed(t)
            t != null && t.canBack -> t.session?.goBack()
            t != null && t.parentId != null && Browser.tabs.any { it.id == t.parentId } -> Browser.close(t, undoable = false)
            else -> activity.moveTaskToBack(true)
        }
    }

    // Settings › Appearance › "Hide bar while scrolling": the page runs underneath the bottom bar (GeckoView's
    // dynamic toolbar), and the bar slides away as you scroll down and comes back when you scroll up.
    val barShown = !handover && !Browser.fullscreen && !MainActivity.inPip && !(ime && sheet == null && !finding && tab != null)
    val collapsible = Prefs.autoHideBar && barShown
    val barPx = remember { mutableIntStateOf(0) }
    val hide = animateFloatAsState(
        if (collapsible && tab != null && Browser.barHidden && sheet == null && !finding && !switcher && screen == Screen.None) 1f else 0f,
        MaterialTheme.motionScheme.defaultEffectsSpec(), label = "barHide",
    )
    LaunchedEffect(gecko, collapsible, barPx.intValue) {
        val gv = gecko ?: return@LaunchedEffect
        gv.setDynamicToolbarMaxHeight(if (collapsible) barPx.intValue else 0)
        if (!collapsible) { gv.setVerticalClipping(0); return@LaunchedEffect }
        snapshotFlow { (barPx.intValue * hide.value.coerceIn(0f, 1f)).roundToInt() }.collect { gv.setVerticalClipping(-it) }
    }

    androidx.compose.material3.Surface(color = cs.surface, contentColor = cs.onSurface, modifier = Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().imePadding()) {
            if (!Browser.fullscreen && !MainActivity.inPip) Box(Modifier.fillMaxWidth().background(statusColor).windowInsetsTopHeight(WindowInsets.statusBars))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val epoch = Browser.viewEpoch
                // An add-on's panel is a page of its own: only one page is ever on screen at a time.
                val coverUp = switcher || screen != Screen.None || dev.vis.ark.browser.AddonActions.panel != null
                val coverColor = cs.surface.toArgb()
                val density = androidx.compose.ui.platform.LocalDensity.current
                val pullTrigger = with(density) { 72.dp.toPx() }
                var pull by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
                var refreshing by remember { mutableStateOf(false) }
                AndroidView(
                    factory = { ctx ->
                        PullGeckoView(ctx).also {
                            it.coverUntilFirstPaint(coverColor)
                            it.onPull = { d -> pull = d }
                            it.onRelease = { d ->
                                pull = 0f
                                val t = Browser.current
                                if (d >= pullTrigger && t?.session != null) { refreshing = true; t.session?.reload() }
                            }
                            // Android autofill: password managers (Google, Bitwarden, 1Password…) can fill pages.
                            it.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
                            gecko = it
                        }
                    },
                    update = { v ->
                        @Suppress("UNUSED_EXPRESSION") epoch
                        if (v.autofillEnabled != Prefs.systemAutofill) v.autofillEnabled = Prefs.systemAutofill
                        val s = Browser.current?.session
                        if (s != null && s.isOpen && !coverUp) {
                            if (v.session !== s) { if (v.session != null) v.releaseSession(); v.setSession(s) }
                            v.visibility = View.VISIBLE
                        } else {
                            if (v.session != null && (s == null || !s.isOpen || v.session !== s)) v.releaseSession()
                            v.visibility = View.INVISIBLE
                        }
                    },
                    // While the bar can hide, GeckoView keeps one constant size reaching under the bar (no reflow
                    // per animation frame); the part the bar covers is reported through vertical clipping.
                    modifier = Modifier.fillMaxSize().layout { m, c ->
                        val extra = if (collapsible) (barPx.intValue * (1f - hide.value.coerceIn(0f, 1f))).roundToInt() else 0
                        val h = c.maxHeight + extra
                        val p = m.measure(c.copy(minHeight = h, maxHeight = h))
                        layout(c.maxWidth, c.maxHeight) { p.place(0, 0) }
                    },
                )
                // Pull-to-refresh indicator: follows the finger, spins while the page reloads.
                val loading = tab?.loading == true
                LaunchedEffect(refreshing, loading) {
                    if (refreshing) { kotlinx.coroutines.delay(450); if (!loading) refreshing = false }
                }
                LaunchedEffect(loading) { if (!loading) { kotlinx.coroutines.delay(250); refreshing = false } }
                val shownPull = animateFloatAsState(if (refreshing) pullTrigger else pull, if (pull > 0f) androidx.compose.animation.core.snap() else MaterialTheme.motionScheme.fastEffectsSpec(), label = "pull")
                if (tab != null && (shownPull.value > 1f || refreshing)) {
                    val progress = (shownPull.value / pullTrigger).coerceIn(0f, 1f)
                    Box(
                        Modifier.align(Alignment.TopCenter).graphicsLayer {
                            translationY = (kotlin.math.min(shownPull.value, pullTrigger * 1.6f) * 0.8f) - 24.dp.toPx()
                            alpha = if (refreshing) 1f else progress
                            scaleX = 0.6f + 0.4f * progress; scaleY = scaleX
                        }.size(44.dp).clip(CircleShape).background(cs.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (refreshing) androidx.compose.material3.CircularProgressIndicator(Modifier.size(24.dp), color = cs.onPrimaryContainer, strokeWidth = 3.dp)
                        else MIcon(Sym.Refresh, "Refresh".t, Modifier.graphicsLayer { rotationZ = progress * 270f }, tint = if (progress >= 1f) cs.primary else cs.onPrimaryContainer)
                    }
                }
                if (tab == null) {
                    if (Prefs.homeMode == 1) BlankHome(spin = Prefs.blankLogo == 1, onSearch = { sheet = Sheet.Search() })
                    else HomeScreen(activity, onSearch = { sheet = Sheet.Search() })
                }
                if (finding && tab != null) FindBar(tab, onClose = { finding = false }, modifier = Modifier.align(Alignment.BottomCenter))
                // Reading mode: read the article aloud.
                if (tab != null && tab.reader && !finding && sheet == null) ListenPill(activity, tab, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp))
                // Saved logins for the focused sign-in field (Ark's password manager), above the keyboard.
                val offer = Browser.loginOffer
                if (offer != null && !handover && offer.tabId == tab?.id && !finding && !switcher && screen == Screen.None && sheet == null) {
                    LoginBar(offer, Modifier.align(Alignment.BottomCenter))
                }
            }
            if (barShown) {
                BottomBar(
                    hidden = { hide.value },
                    onBarHeight = { barPx.intValue = it },
                    tab = tab,
                    tabCount = Browser.visibleTabs(tab?.private == true).size,
                    onTabs = { openSwitcher() },
                    onNew = { openNew(tab?.private == true) },
                    onMenu = { sheet = Sheet.Menu },
                    onSwipe = { dir -> flick(dir) },
                    onGesture = { gesture(it) },
                )
            }
            if (handover && !Browser.fullscreen && !MainActivity.inPip && !ime) LockedBar(onUnlock = {
                activity.authenticate("Unlock Ark".t) { ok -> if (ok) Prefs.handover = false }
            })
        }

        // ---- Tab switcher
        AnimatedVisibility(
            switcher,
            enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) + scaleIn(MaterialTheme.motionScheme.defaultSpatialSpec(), initialScale = 1.08f),
            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) + scaleOut(MaterialTheme.motionScheme.fastSpatialSpec(), targetScale = 1.08f),
        ) {
            TabSwitcher(
                onClose = { switcher = false },
                onNewTab = { priv -> switcher = false; openNew(priv) },
                onSettings = { switcher = false; screen = Screen.Settings },
            )
        }

        // ---- Sheets (Arc-style)
        // Summarize is a page of its own: the summary, then a chat for follow-up questions.
        if (sheet == Sheet.Summary && Browser.current != null) PageDialog(
            onDismissRequest = { sheet = null },
            title = { androidx.compose.material3.Text("Summarize".t) },
            text = { SummaryContent(Browser.current!!) },
            confirmButton = { androidx.compose.material3.TextButton({ sheet = null }) { androidx.compose.material3.Text("Done".t) } },
        )
        ArcSheet(sheet != null && sheet != Sheet.Summary, onDismiss = { sheet = null }) {
            val t = Browser.current
            when (val s = sheet ?: lastSheet) {
                is Sheet.Search -> SearchSheetContent(activity, s.prefill, s.private, s.newTab, onDone = { sheet = null }, onBrowse = { q -> sheet = Sheet.Browse(q) })
                is Sheet.Browse -> BrowseContent(s.query, onDone = { sheet = null })
                Sheet.Menu -> MenuSheetContent(t, ::menuAction, onDismiss = { sheet = null })
                Sheet.AddTo -> if (t != null) AddToContent(t, onHome = { menuAction(MenuAction.HomeScreen) }, onPdf = { menuAction(MenuAction.Pdf) }, onDone = { sheet = null })
                Sheet.Summary -> Unit
                Sheet.Translate -> if (t != null) TranslateContent(t, onDone = { sheet = null })
                Sheet.Site -> if (t != null) SiteSettingsContent(t, onDone = { sheet = null })
                null -> Unit
            }
        }

        // ---- Long-press context menu
        val ctxReq = Browser.prompts.firstOrNull() as? Req.Context
        var lastCtx by remember { mutableStateOf<Req.Context?>(null) }
        if (ctxReq != null) lastCtx = ctxReq
        LaunchedEffect(ctxReq, handover) { if (handover && ctxReq != null) Browser.pop(ctxReq) }
        ArcSheet(ctxReq != null && !handover, onDismiss = { ctxReq?.let { Browser.pop(it) } }) {
            lastCtx?.let { r -> ContextMenuContent(r.tab, r.el, onDone = { Browser.pop(r) }) }
        }

        // ---- Full-screen pages
        val motion = MaterialTheme.motionScheme
        AnimatedContent(
            screen,
            transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
            label = "screen",
        ) { sc ->
            when (sc) {
                Screen.None -> Box(Modifier)
                Screen.Settings -> SettingsScreen(activity, onBack = { screen = Screen.None }, onOpen = { screen = it })
                Screen.History -> HistoryScreen(onBack = { screen = Screen.None })
                Screen.Downloads -> DownloadsScreen(activity, onBack = { screen = Screen.None })
                Screen.Extensions -> ExtensionsScreen(onBack = { screen = Screen.None })
                Screen.Saved -> SavedScreen(activity, onBack = { screen = Screen.None })
                Screen.Passwords -> PasswordsScreen(activity, onBack = { screen = Screen.Settings })
                Screen.Ai -> AiProviderScreen(onBack = { screen = Screen.Settings })
            }
        }

        // ---- An add-on's panel (uBlock Origin's, for one). It has the screen to itself, as in Firefox for Android.
        dev.vis.ark.browser.AddonActions.panel?.let { p -> androidx.compose.runtime.key(p) { AddonPanelScreen(p) } }

        PromptHost()

        // Swipe a snackbar sideways (or tap its text) to get rid of it straight away.
        SnackbarHost(snackHost, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 96.dp)) { data ->
            val swipe = androidx.compose.material3.rememberSwipeToDismissBoxState()
            androidx.compose.material3.SwipeToDismissBox(
                swipe, backgroundContent = {},
                onDismiss = { data.dismiss() },
            ) {
                androidx.compose.material3.Snackbar(data, Modifier.pointerInputTap { data.dismiss() })
            }
        }
    }
}
}

@Composable
private fun ListenPill(activity: MainActivity, t: dev.vis.ark.browser.Tab, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val L = dev.vis.ark.browser.Listen
    val mine = L.tab === t
    androidx.compose.material3.Surface(shape = CircleShape, color = cs.primaryContainer, shadowElevation = 6.dp, modifier = modifier) {
        androidx.compose.foundation.layout.Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!mine) {
                androidx.compose.material3.TextButton(onClick = { L.start(activity, t) }) {
                    MIcon(Sym.Headphones, null, tint = cs.onPrimaryContainer)
                    androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
                    androidx.compose.material3.Text("Listen".t, color = cs.onPrimaryContainer)
                }
            } else {
                androidx.compose.material3.IconButton(onClick = { L.previous() }) { MIcon(Sym.SkipPrevious, "Previous sentence".t, tint = cs.onPrimaryContainer) }
                androidx.compose.material3.IconButton(onClick = { L.toggle() }) { MIcon(if (L.playing) Sym.Pause else Sym.PlayArrow, if (L.playing) "Pause".t else "Play".t, tint = cs.onPrimaryContainer) }
                androidx.compose.material3.IconButton(onClick = { L.next() }) { MIcon(Sym.SkipNext, "Next sentence".t, tint = cs.onPrimaryContainer) }
                androidx.compose.material3.Text("${L.index + 1}/${L.count}", style = MaterialTheme.typography.labelMedium, color = cs.onPrimaryContainer)
                androidx.compose.material3.IconButton(onClick = { L.stop() }) { MIcon(Sym.Close, "Stop".t, tint = cs.onPrimaryContainer) }
            }
        }
    }
}

/** Takes the bottom bar's place while Ark is locked to one tab. */
@Composable
private fun LockedBar(onUnlock: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().background(cs.surfaceContainer).navigationBarsPadding().padding(start = 24.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MIcon(Sym.Lock, null, Modifier.size(20.dp), tint = cs.onSurfaceVariant)
        androidx.compose.material3.Text("Locked to this tab".t, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 12.dp).weight(1f))
        androidx.compose.material3.TextButton(onClick = onUnlock) { androidx.compose.material3.Text("Unlock".t) }
    }
}
