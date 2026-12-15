@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package dev.vis.ark.ui

import dev.vis.ark.t
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.vis.ark.MainActivity
import dev.vis.ark.browser.Browser
import dev.vis.ark.browser.Downloads
import dev.vis.ark.browser.Engine
import dev.vis.ark.browser.Search
import dev.vis.ark.data.HistoryEntry
import dev.vis.ark.data.HistoryStore
import dev.vis.ark.data.Prefs
import dev.vis.ark.net.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.mozilla.geckoview.StorageController
import java.text.DateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

enum class Screen { None, Settings, History, Downloads, Extensions, Saved, Passwords, Ai }

@Composable
fun FullScreen(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 10.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { MIcon(Sym.ArrowBack, "Back".t) }
            Spacer(Modifier.weight(1f))
            actions()
        }
        Text(title, style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(start = 24.dp, top = 8.dp, bottom = 12.dp).semantics { heading() })
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
    }
}

/** A dialog's content as a full page: back arrow, big title, the content, and the buttons at the bottom. */
@Composable
internal fun PageDialog(
    onDismissRequest: () -> Unit, title: @Composable () -> Unit, text: @Composable () -> Unit, confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null, icon: (@Composable () -> Unit)? = null,
) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest,
        androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).statusBarsPadding().navigationBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 10.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismissRequest) { MIcon(Sym.ArrowBack, "Back".t) }
                Spacer(Modifier.weight(1f))
                icon?.invoke()
            }
            Box(Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 12.dp)) {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.material3.LocalTextStyle provides MaterialTheme.typography.displaySmall,
                ) { title() }
            }
            Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp)) { text() }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.End) {
                dismissButton?.invoke(); Spacer(Modifier.width(8.dp)); confirmButton()
            }
        }
    }
}

// ======================================================================= Settings

/** Where Settings was scrolled to, so coming back from AI provider, passwords and the like lands in the same place. */
private object SettingsScroll { var index = 0; var offset = 0; var leaving = false }

@Composable
fun SettingsScreen(activity: MainActivity, onBack: () -> Unit, onOpen: (Screen) -> Unit) {
    var engineDialog by remember { mutableStateOf(false) }
    var langDialog by remember { mutableStateOf(false) }
    var dohDialog by remember { mutableStateOf(false) }
    var fireOnDialog by remember { mutableStateOf(false) }
    var fireproofDialog by remember { mutableStateOf(false) }
    var burnDialog by remember { mutableStateOf(false) }
    var profilesDialog by remember { mutableStateOf(false) }
    var backupDialog by remember { mutableStateOf(false) }
    var appsDialog by remember { mutableStateOf(false) }
    var menuDialog by remember { mutableStateOf(false) }
    var gestureDialog by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    fun apply() = Engine.applySettings()
    LaunchedEffect(Unit) { Engine.refreshExtensions() }

    val listState = androidx.compose.foundation.lazy.rememberLazyListState(SettingsScroll.index, SettingsScroll.offset)
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { if (SettingsScroll.leaving) { SettingsScroll.index = 0; SettingsScroll.offset = 0; SettingsScroll.leaving = false } else { SettingsScroll.index = listState.firstVisibleItemIndex; SettingsScroll.offset = listState.firstVisibleItemScrollOffset } } }
    FullScreen("Settings".t, { SettingsScroll.leaving = true; onBack() }) {
        LazyColumn(state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 48.dp), modifier = Modifier.navigationBarsPadding()) {
            if (updatePending()) {
                item { UpdateCard(onOpenPage = { Browser.open(it, inNewTab = true); onBack() }) }
                item { Spacer(Modifier.height(12.dp)) }
            }
            item {
                dev.vis.ark.data.Profiles.load()
                val p = dev.vis.ark.data.Profiles.current
                Surface(onClick = { profilesDialog = true }, shape = RoundedCornerShape(rd(32.dp)), color = cs.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        ProfileAvatar(p, 44.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (dev.vis.ark.data.Profiles.list.size > 1) "Profile · tap to switch".t else "Add profiles to keep work, home and more apart".t,
                                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                            )
                        }
                        MIcon(Sym.KeyboardArrowDown, null, tint = cs.onSurfaceVariant)
                    }
                }
            }
            if (activity.isDefaultBrowser) item {
                Surface(onClick = { activity.openDefaultBrowserSettings() }, shape = RoundedCornerShape(32.dp), color = cs.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        MIcon(Sym.Check, null, tint = cs.primary)
                        Spacer(Modifier.width(14.dp))
                        Text("Ark is your default browser".t, style = MaterialTheme.typography.titleMedium)
                    }
                }
            } else item {
                Surface(onClick = { activity.openDefaultBrowserSettings() }, shape = RoundedCornerShape(32.dp), color = cs.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        // The real app icon: its background colour plus the adaptive foreground (72dp visible of 108dp).
                        Box(
                            Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(androidx.compose.ui.res.colorResource(dev.vis.ark.R.color.ic_bg)),
                            contentAlignment = Alignment.Center,
                        ) {
                            androidx.compose.foundation.Image(
                                androidx.compose.ui.res.painterResource(dev.vis.ark.R.drawable.ic_launcher_fg), null,
                                Modifier.requiredSize(78.dp),
                            )
                        }
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text("Make Ark your default browser".t, style = MaterialTheme.typography.titleMedium, color = cs.onPrimaryContainer)
                            Text("Open links from every app in Ark".t, style = MaterialTheme.typography.bodySmall, color = cs.onPrimaryContainer)
                        }
                    }
                }
            }

            item { SectionLabel("Appearance".t) }
            item {
                ChoiceGroup("Theme".t, listOf("System".t, "Light".t, "Dark".t), Prefs.themeMode, index = 0, count = 7) {
                    Prefs.themeMode = it; apply()
                }
            }
            item { ToggleRow("OLED black".t, Prefs.oled, 1, 7, "Pure black in dark mode — saves battery on OLED screens".t) { Prefs.oled = it; apply() } }
            item { AccentPicker(2, 7) }
            item { ChoiceGroup("Websites".t, listOf("Auto".t, "Light".t, "Dark".t), Prefs.webTheme, index = 3, count = 7) { Prefs.webTheme = it; apply() } }
            item {
                ToggleRow("Darken every site".t, Prefs.darkenSites, 4, 7, "Sites without a dark mode turn dark too while websites are dark. Uses Dark Reader, built in.".t) {
                    Prefs.darkenSites = it; Engine.applyDarkReader()
                }
            }
            item { ToggleRow("Hide bar while scrolling".t, Prefs.autoHideBar, 5, 7, "Slides away as you scroll down a page, back when you scroll up".t) { Prefs.autoHideBar = it } }
            // Ark's own language: the phone's when Ark has it, or one picked here.
            item { ClickRow("Language".t, dev.vis.ark.Lang.NAMES[Prefs.language] ?: "System".t, 6, 7) { langDialog = true } }
            item {
                InterfaceSizeSlider(
                    title = { "Interface size · %s%%".t(it) }, value = Prefs.uiScale, index = 0,
                    description = "Ark's bars, menus, settings and tabs, without changing your other apps. Websites keep their own zoom.".t,
                ) { Prefs.uiScale = it }
            }
            item {
                InterfaceSizeSlider(
                    title = { "Interface text size · %s%%".t(it) }, value = Prefs.uiTextScale, index = 1,
                ) { Prefs.uiTextScale = it }
            }
            item {
                SettingBlock("Website text size · %s%%".t((Prefs.fontScale * 100).toInt()), 2, 4) {
                    Slider(value = Prefs.fontScale, onValueChange = { Prefs.fontScale = (Math.round(it * 20) / 20f) }, onValueChangeFinished = { apply() }, valueRange = 0.7f..1.8f)
                }
            }
            item {
                SettingBlock("Corners · %s%%".t((Prefs.roundness * 100).toInt()), 3, 4) {
                    Slider(value = Prefs.roundness, onValueChange = { Prefs.roundness = (Math.round(it * 10) / 10f) }, valueRange = 0.4f..1.6f)
                }
            }

            item { SectionLabel("Menu & gestures".t) }
            item { ClickRow("Customise menu".t, "Move or remove anything in the menu".t, 0, 4) { menuDialog = true } }
            item { ClickRow("Gestures".t, "What swiping the bottom bar and holding its buttons does".t, 1, 4) { gestureDialog = true } }
            item { ChoiceGroup("Swipe a tab sideways in the tab switcher".t, listOf("Close it".t, "Tabs / Private".t), Prefs.tabSwipe, index = 2, count = 4) { Prefs.tabSwipe = it } }
            item { ToggleRow("Tab switcher controls at the bottom".t, Prefs.switcherBottom, 3, 4, "Tabs, Private, spaces and search within reach of your thumb".t) { Prefs.switcherBottom = it } }

            item { SectionLabel("Search".t) }
            item { ClickRow("Search engine".t, Search.engine.name, 0, 2) { engineDialog = true } }
            item { ToggleRow("Search suggestions".t, Prefs.suggestions, 1, 2, "From DuckDuckGo autocomplete; never in private tabs".t) { Prefs.suggestions = it } }

            item { SectionLabel("Home".t) }
            item {
                ChoiceGroup("Homepage".t, listOf("Ark home".t, "Blank".t, "A page".t), Prefs.homeMode, index = 0, count = if (Prefs.homeMode == 2) 2 else 1) { Prefs.homeMode = it }
            }
            if (Prefs.homeMode == 2) item {
                TextRow("Homepage address".t, Prefs.homeUrl, "e.g. duckduckgo.com".t, 1, 2) { Prefs.homeUrl = it }
            }
            if (Prefs.homeMode == 1) item {
                ChoiceGroup("Logo".t, listOf("Ark Fling".t, "Ark Spin".t), Prefs.blankLogo, index = 0, count = 1) { Prefs.blankLogo = it }
            }
            item {
                Text(
                    when (Prefs.homeMode) {
                        1 -> "New tabs show just the Ark logo, like Arc. Tap it to search.".t
                        2 -> "New tabs open this page. Long-press + for a private search.".t
                        else -> "Clock, weather, pinned sites, Wikipedia and Hacker News. Customise it below.".t
                    },
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 14.dp),
                )
            }
            if (Prefs.homeMode == 0) {
                item { ChoiceGroup("Clock".t, listOf("System".t, "12-hour".t, "24-hour".t), Prefs.clock, index = 0, count = 8) { Prefs.clock = it } }
                item { ToggleRow("Weather".t, Prefs.homeWeather, 1, 8, "Open-Meteo, no account needed".t) { Prefs.homeWeather = it } }
                item { TextRow("Weather city".t, Prefs.weatherCity, "Leave empty to use your location".t, 2, 8) { Prefs.weatherCity = it } }
                item { ToggleRow("Fahrenheit".t, Prefs.fahrenheit, 3, 8) { Prefs.fahrenheit = it } }
                item { ToggleRow("Wikipedia".t, Prefs.homeWiki, 4, 8, "Featured article, news, on this day".t) { Prefs.homeWiki = it } }
                item { ToggleRow("Hacker News".t, Prefs.homeHN, 5, 8) { Prefs.homeHN = it } }
                item { ToggleRow("Recently visited".t, Prefs.homeRecent, 6, 8) { Prefs.homeRecent = it } }
                item { ToggleRow("Pinned sites and search at the bottom".t, Prefs.homeBottom, 7, 8, "Within reach of your thumb, just above the bar".t) { Prefs.homeBottom = it } }
            }
            item { ToggleRow("Auto-open keyboard".t, Prefs.autoKeyboard, 0, 1, "Open Search and the keyboard when Ark starts. Off: just open the app and tap + to search.".t) { Prefs.autoKeyboard = it } }

            item { SectionLabel("Ad blocker".t) }
            val adsOn = Prefs.adBlock && Engine.adBlocker?.metaData?.enabled != false
            item {
                val ubo = Engine.adBlocker
                ToggleRow(
                    "Block ads".t, Prefs.adBlock && ubo?.metaData?.enabled != false, 0, if (adsOn) 3 else 1,
                    when {
                        Engine.adBlockInstalling.value -> "Setting up uBlock Origin…".t
                        ubo != null -> "uBlock Origin %s · ads, trackers, malware & annoyances".t(ubo.metaData.version)
                        else -> "uBlock Origin — open-source, built in".t
                    },
                ) { Engine.setAdBlock(activity, it) }
            }
            if (adsOn) item {
                ClickRow("Filters & allowed sites".t, "Choose filter lists, allow ads on sites you support".t, 1, 3) {
                    val url = Engine.adBlocker?.metaData?.optionsPageUrl
                    if (url != null) { Browser.newTab(url); onBack() } else Browser.host?.snack("Turn on the ad blocker first".t)
                }
            }

            if (adsOn) item {
                ClickRow("Block cookie banners".t, "Opens uBlock Origin's cookie notice list. Tap Subscribe there once to turn it on.".t, 2, 3) {
                    val url = Engine.cookieListPage()
                    if (url != null) { Browser.newTab(url); onBack() } else Browser.host?.snack("Turn on the ad blocker first".t)
                }
            }

            item { SectionLabel("AI".t) }
            val aiOn = !Prefs.aiHidden && Prefs.aiSummary == 1
            val aiRows = if (Prefs.aiHidden) 1 else if (aiOn) 4 else 2
            item { ToggleRow("Show AI features".t, !Prefs.aiHidden, 0, aiRows, "Off: Summarize and Browse for me are gone from Ark altogether".t) { Prefs.aiHidden = !it } }
            if (!Prefs.aiHidden) item {
                ToggleRow(
                    "AI answers & summaries".t, Prefs.aiSummary == 1, 1, aiRows,
                    "Sends a page's text to your AI provider when you tap Summarize or Browse for me. Off: summaries are made on your device. Never used in private tabs.".t,
                ) { Prefs.aiSummary = if (it) 1 else 2 }
            }
            if (aiOn) item {
                val p = dev.vis.ark.browser.Ai.provider
                ClickRow("AI provider".t, if (p.id == "pollinations") "Free, no account · Pollinations".t else "${p.name} · ${dev.vis.ark.browser.Ai.model}" + if (!dev.vis.ark.browser.Ai.ready()) " · needs setup".t else "", 2, aiRows) { onOpen(Screen.Ai) }
            }
            if (aiOn) item { ToggleRow("Browse for me".t, Prefs.browseForMe, 3, aiRows, "A button in search that reads the top results and answers with sources".t) { Prefs.browseForMe = it } }

            item { SectionLabel("Privacy & security".t) }
            item { ChoiceGroup("Tracking protection".t, listOf("Off".t, "Standard".t, "Strict".t), Prefs.etp, index = 0, count = 6) { Prefs.etp = it; apply() } }
            item { ToggleRow("HTTPS-only mode".t, Prefs.httpsOnly, 1, 6, "Upgrade every connection to HTTPS".t) { Prefs.httpsOnly = it; apply() } }
            item { ToggleRow("Global Privacy Control".t, Prefs.gpc, 2, 6, "Tell sites not to sell or share your data".t) { Prefs.gpc = it; apply() } }
            item { ToggleRow("Safe Browsing".t, Prefs.safeBrowsing, 3, 6, "Warn about phishing and malware".t) { Prefs.safeBrowsing = it; apply() } }
            item { ClickRow("Secure DNS (DNS over HTTPS)".t, Engine.dohName(), 4, 6) { dohDialog = true } }
            item { ToggleRow("Screenshot restriction".t, Prefs.noScreenshots, 5, 6, "Blocks screenshots and screen recording, and shows a blank screen when sharing".t) { Prefs.noScreenshots = it; activity.applyRecentsPrivacy() } }

            item { SectionLabel("Forget & lock".t) }
            val fireRows = if (Prefs.forget) 5 else 2
            val lockRows = if (Prefs.appLock) 1 else 0
            item {
                ToggleRow(
                    "Forget everything when closed".t, Prefs.forget, 0, fireRows,
                    "Every start is a blank slate, like DuckDuckGo: tabs, history, cookies and sign-ins are erased. Fireproofed sites stay signed in.".t,
                ) { on -> if (on) fireOnDialog = true else Prefs.forget = false }
            }
            if (Prefs.forget) {
                item { ToggleRow("Ask to fireproof after signing in".t, Prefs.fireAsk, 1, fireRows, "Offers to keep a site signed in right after you sign in to it".t) { Prefs.fireAsk = it } }
                item {
                    val n = Prefs.fireproof.size
                    ClickRow("Fireproofed sites".t, if (n == 0) "None yet: every site is forgotten".t else if (n == 1) "1 site stays signed in".t else "%s sites stay signed in".t(n), 2, fireRows) { fireproofDialog = true }
                }
                item { ClickRow("Forget now".t, "Erase this session and start fresh".t, 3, fireRows) { burnDialog = true } }
            }
            item {
                ToggleRow(
                    "App lock".t, Prefs.appLock, fireRows - 1, fireRows + lockRows,
                    "Fingerprint, face or your screen lock to open Ark. Hides Ark's preview in Recents on Android 13+.".t,
                ) { on ->
                    if (!on) {
                        // Turning the lock off asks first, so someone holding an unlocked phone can't.
                        if (!activity.canAuthenticate()) { Prefs.appLock = false; activity.applyRecentsPrivacy() }
                        else activity.authenticate("Turn off app lock".t, "Confirm it's you".t) { ok -> if (ok) { Prefs.appLock = false; activity.applyRecentsPrivacy() } }
                    } else if (!activity.canAuthenticate()) {
                        Browser.host?.snack("Set up a screen lock or fingerprint in Android settings first".t, "Settings".t) {
                            runCatching { activity.startActivity(android.content.Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS)) }
                        }
                    } else activity.authenticate("Turn on app lock".t, "Confirm it's you".t) { ok ->
                        if (ok) { Prefs.appLock = true; activity.applyRecentsPrivacy() }
                    }
                }
            }

            if (Prefs.appLock) item {
                ChoiceGroup("Lock after leaving Ark".t, listOf("Right away".t, "1 min".t, "5 min".t, "15 min".t, "30 min".t), Prefs.lockAfter, index = fireRows, count = fireRows + 1) { Prefs.lockAfter = it }
            }

            item { SectionLabel("Tabs & speed".t) }
            item {
                ChoiceGroup("Put idle tabs to sleep".t, listOf("5 min".t, "30 min".t, "2 hours".t, "Never".t), Prefs.sleepAfter, index = 0, count = 4) { Prefs.sleepAfter = it; Browser.sleepCheck() }
            }
            item {
                SettingBlock("How sleeping works".t, 1, 4) {
                    Text(
                        "A sleeping tab keeps its place, history and scroll position but uses no memory or battery, and reloads when you open it. ".t +
                            "Tabs playing audio or video, on a call, private tabs and sites you keep awake never sleep. Ark also sleeps tabs when the phone runs short of memory.".t,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                ChoiceGroup("Close tabs you haven't used for".t, listOf("Never".t, "A day".t, "A week".t, "A month".t), Prefs.closeAfter, index = 2, count = 4) { Prefs.closeAfter = it; Browser.sleepCheck() }
            }
            item {
                ToggleRow(
                    "Connect ahead while typing".t, Prefs.preconnect, 3, 4,
                    "Opens the connection to your search engine, and to a site whose address Ark recognises, before you press Go. Never in private tabs.".t,
                ) { Prefs.preconnect = it }
            }

            item { SectionLabel("Sites".t) }
            item { ToggleRow("JavaScript".t, Prefs.javascript, 0, 5) { Prefs.javascript = it; apply() } }
            item { ToggleRow("Always allow zoom".t, Prefs.forceZoom, 1, 5, "Pinch-zoom even when a site blocks it".t) { Prefs.forceZoom = it; apply() } }
            item { ChoiceGroup("Autoplay".t, listOf("Allow".t, "No sound".t, "Block".t), Prefs.autoplay, index = 2, count = 5) { Prefs.autoplay = it } }
            item { ToggleRow("Desktop site by default".t, Prefs.desktopDefault, 3, 5) { Prefs.desktopDefault = it } }
            item {
                ToggleRow(
                    "Restore tabs on launch".t, Prefs.restoreTabs && !Prefs.forget, 4, 5,
                    if (Prefs.forget) "Off while Forget everything when closed is on".t else null, enabled = !Prefs.forget,
                ) { Prefs.restoreTabs = it }
            }

            item { SectionLabel("Your stuff".t) }
            item {
                dev.vis.ark.data.Saved.load()
                ClickRow("Bookmarks & reading list".t, "%s saved".t(dev.vis.ark.data.Saved.list.size), 0, 6) { onOpen(Screen.Saved) }
            }
            item {
                val n = dev.vis.ark.data.Vault.logins.size
                ClickRow("Passwords, passkeys & autofill".t, if (n == 0) "Save passwords, cards and addresses · passkeys".t else if (n == 1) "1 saved password · passkeys · cards · addresses".t else "%s saved passwords · passkeys · cards · addresses".t(n), 1, 6) { onOpen(Screen.Passwords) }
            }
            item {
                // Counted off the main thread: a long history made opening Settings stutter.
                var pages by remember { mutableStateOf<Int?>(null) }
                val hv = HistoryStore.version.intValue
                LaunchedEffect(hv) { pages = withContext(Dispatchers.IO) { runCatching { HistoryStore.count() }.getOrDefault(0) } }
                ClickRow("History".t, pages?.let { "%s pages".t(it) } ?: "Pages you've visited".t, 2, 6) { onOpen(Screen.History) }
            }
            item { ClickRow("Downloads".t, "%s files".t(Downloads.all().size), 3, 6) { onOpen(Screen.Downloads) } }
            item { ClickRow("Add-ons".t, "%s installed · uBlock Origin, Dark Reader…".t(Engine.extensions.size), 4, 6) { onOpen(Screen.Extensions) } }
            item {
                dev.vis.ark.browser.WebApps.load()
                val n = dev.vis.ark.browser.WebApps.apps.size
                ClickRow("Installed web apps".t, if (n == 0) "Install a site from the menu when it offers an app".t else "%s installed".t(n), 5, 6) { appsDialog = true }
            }

            item { SectionLabel("Backup".t) }
            item { ClickRow("Encrypted backup".t, "Save or restore settings, profiles, tabs, history and passwords in one password-protected file".t, 0, 1) { backupDialog = true } }

            item { SectionLabel("Advanced".t) }
            item {
                ToggleRow(
                    "Experimental web features".t, Prefs.experimentalWeb, 0, 4,
                    "WebGPU, CSS masonry, cross-page view transitions and Web MIDI before Firefox ships them on Android. Restart Ark after changing.".t,
                ) { Prefs.experimentalWeb = it; apply() }
            }
            item {
                ToggleRow("Show Ark in user agent".t, Prefs.uaArk, 1, 4, "Websites see “Ark/%s” after Firefox. Turn off if a site misbehaves.".t(dev.vis.ark.BuildConfig.VERSION_NAME)) {
                    Prefs.uaArk = it; Browser.applyUserAgent()
                }
            }
            item { ToggleRow("Remote debugging".t, Prefs.remoteDebugging, 2, 4, "Debug pages from desktop Firefox via USB".t) { Prefs.remoteDebugging = it; apply() } }
            item { ClickRow("about:config", "Every Gecko preference, for experts".t, 3, 4) { Browser.newTab("about:config"); onBack() } }

            item { SectionLabel("Updates".t) }
            item { UpdateSection(onOpenPage = { Browser.open(it, inNewTab = true); onBack() }) }

            item { SectionLabel("About".t) }
            item {
                SettingBlock("Ark %s".t(dev.vis.ark.BuildConfig.VERSION_NAME), 0, 1) {
                    Text(
                        "By visiuun · github.com/visiuun/ark-browser\n".t +
                            "Free for noncommercial use: PolyForm Noncommercial 1.0.0 + Ark terms, credit required\n\n".t +
                            "Engine: Mozilla GeckoView %s (Firefox)\n".t(org.mozilla.geckoview.BuildConfig.MOZ_APP_VERSION) +
                            "UI: Material 3 Expressive\n".t +
                            "Data: Open-Meteo, OpenStreetMap Nominatim, Wikipedia, Hacker News, DuckDuckGo suggestions — all free, no accounts.".t,
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (langDialog) AlertDialog(
        onDismissRequest = { langDialog = false },
        title = { Text("Language".t) },
        text = {
            // Each language under its own name, so it can be found from any other one.
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                (listOf("" to "System".t) + dev.vis.ark.Lang.NAMES.toList()).forEach { (code, name) ->
                    Row(Modifier.fillMaxWidth().clip(CircleShape).selectable(selected = Prefs.language == code, role = androidx.compose.ui.semantics.Role.RadioButton) { Prefs.language = code; dev.vis.ark.Lang.apply(activity); langDialog = false }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(Prefs.language == code, null); Spacer(Modifier.width(10.dp)); Text(name)
                    }
                }
            }
        },
        confirmButton = { TextButton({ langDialog = false }) { Text("Done".t) } },
    )

    if (engineDialog) PageDialog(
        onDismissRequest = { engineDialog = false },
        title = { Text("Search engine".t) },
        text = {
            var custom by remember { mutableStateOf(Prefs.customEngine) }
            val customOk = custom.startsWith("http") && "%s" in custom
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Search.engines.forEach { e ->
                    val host = android.net.Uri.parse(e.template).host ?: ""
                    Row(Modifier.fillMaxWidth().clip(CircleShape).selectable(selected = Prefs.searchEngine == e.id, role = androidx.compose.ui.semantics.Role.RadioButton) { Prefs.searchEngine = e.id }.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(Prefs.searchEngine == e.id, null); Spacer(Modifier.width(10.dp))
                        Favicon(dev.vis.ark.net.Net.faviconFor(host), host, 36.dp, shape = CircleShape)
                        Spacer(Modifier.width(14.dp)); Text(e.name, style = MaterialTheme.typography.titleMedium)
                    }
                }
                Row(Modifier.fillMaxWidth().clip(CircleShape).selectable(selected = Prefs.searchEngine == "custom", enabled = customOk, role = androidx.compose.ui.semantics.Role.RadioButton) { Prefs.searchEngine = "custom" }.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(Prefs.searchEngine == "custom", null, enabled = customOk); Spacer(Modifier.width(10.dp))
                    Box(Modifier.size(36.dp).clip(CircleShape).background(cs.secondaryContainer), contentAlignment = Alignment.Center) { MIcon(Sym.Add, null, Modifier.size(20.dp), tint = cs.onSecondaryContainer) }
                    Spacer(Modifier.width(14.dp)); Text("Custom search engine".t, style = MaterialTheme.typography.titleMedium)
                }
                androidx.compose.material3.OutlinedTextField(
                    custom, { custom = it.trim(); Prefs.customEngine = custom },
                    label = { Text("Search address".t) }, placeholder = { Text("https://example.com/search?q=%s") }, singleLine = true,
                    supportingText = { Text("Put %s where your search words go".t) }, isError = custom.isNotEmpty() && !customOk,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp, start = 4.dp, end = 4.dp),
                )
            }
        },
        confirmButton = { TextButton({ engineDialog = false }) { Text("Done".t) } },
    )

    if (dohDialog) PageDialog(
        onDismissRequest = { dohDialog = false },
        title = { Text("Secure DNS".t) },
        text = {
            var custom by remember { mutableStateOf(Prefs.dohCustom.ifBlank { "https://" }) }
            var editing by remember { mutableStateOf(Prefs.doh == Engine.DOH_CUSTOM) }
            val ok = Engine.validDoh(custom)
            val showError = !ok && custom.length > 8
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Engine.DOH.forEachIndexed { i, d ->
                    Row(Modifier.fillMaxWidth().clip(CircleShape).selectable(selected = Prefs.doh == i && !editing, role = androidx.compose.ui.semantics.Role.RadioButton) { Prefs.doh = i; Engine.applySettings(); dohDialog = false }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(Prefs.doh == i && !editing, null); Spacer(Modifier.width(10.dp)); Text(d.name)
                    }
                }
                Row(Modifier.fillMaxWidth().clip(CircleShape).selectable(selected = editing, role = androidx.compose.ui.semantics.Role.RadioButton) { editing = true }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(editing, null); Spacer(Modifier.width(10.dp)); Text("Custom".t)
                }
                if (editing) {
                    OutlinedTextField(
                        custom, { custom = it.trim() }, singleLine = true, shape = RoundedCornerShape(16.dp),
                        label = { Text("Resolver URL".t) }, isError = showError,
                        supportingText = { Text(if (showError) "Needs a full https:// address".t else "e.g. https://dns.example.com/dns-query".t) },
                        keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri, imeAction = ImeAction.Done),
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                    TextButton(
                        onClick = { Prefs.dohCustom = custom; Prefs.doh = Engine.DOH_CUSTOM; Engine.applySettings(); dohDialog = false },
                        enabled = ok, modifier = Modifier.align(Alignment.End),
                    ) { Text("Use this resolver".t) }
                }
            }
        },
        confirmButton = { TextButton({ dohDialog = false }) { Text("Done".t) } },
    )

    if (menuDialog) PageDialog(
        onDismissRequest = { menuDialog = false },
        title = { Text("Customise menu".t) },
        text = { MenuEditor() },
        confirmButton = { TextButton({ menuDialog = false }) { Text("Done".t) } },
        dismissButton = { TextButton({ Prefs.menuRows = ""; Prefs.menuGrid = ""; Prefs.quickTools = "" }) { Text("Reset".t) } },
    )
    if (gestureDialog) PageDialog(
        onDismissRequest = { gestureDialog = false },
        title = { Text("Gestures".t) },
        text = {
            val slots = dev.vis.ark.data.Gestures.Slot.entries
            var picking by remember { mutableStateOf<dev.vis.ark.data.Gestures.Slot?>(null) }
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                slots.forEachIndexed { i, s ->
                    ClickRow(s.label(), dev.vis.ark.data.Gestures.label(dev.vis.ark.data.Gestures.of(s)), i, slots.size) { picking = s }
                }
            }
            picking?.let { s ->
                AlertDialog(
                    onDismissRequest = { picking = null },
                    title = { Text(s.label()) },
                    text = {
                        Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                            dev.vis.ark.data.Gestures.actions.forEach { a ->
                                val on = dev.vis.ark.data.Gestures.of(s) == a
                                Row(Modifier.fillMaxWidth().clip(CircleShape).selectable(selected = on, role = androidx.compose.ui.semantics.Role.RadioButton) { dev.vis.ark.data.Gestures.set(s, a); picking = null }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(on, null); Spacer(Modifier.width(10.dp)); Text(dev.vis.ark.data.Gestures.label(a))
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton({ picking = null }) { Text("Cancel".t) } },
                )
            }
        },
        confirmButton = { TextButton({ gestureDialog = false }) { Text("Done".t) } },
        dismissButton = { TextButton({ dev.vis.ark.data.Gestures.reset() }) { Text("Reset".t) } },
    )
    if (backupDialog) BackupDialog(activity) { backupDialog = false }
    if (appsDialog) AlertDialog(
        onDismissRequest = { appsDialog = false },
        title = { Text("Installed web apps".t) },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                if (dev.vis.ark.browser.WebApps.apps.isEmpty()) Text("None yet. When a site can be installed, the menu shows Install instead of Home.".t)
                dev.vis.ark.browser.WebApps.apps.toList().forEach { a ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(a.name, Modifier.weight(1f).clip(CircleShape).clickable { activity.startActivity(dev.vis.ark.browser.WebApps.launchIntent(activity, a).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }.padding(vertical = 12.dp), style = MaterialTheme.typography.titleMedium)
                        IconButton({ dev.vis.ark.browser.WebApps.remove(activity, a) }) { MIcon(Sym.Delete, "Remove %s".t(a.name)) }
                    }
                }
            }
        },
        confirmButton = { TextButton({ appsDialog = false }) { Text("Done".t) } },
    )
    if (profilesDialog) ProfilesDialog(activity, onSwitched = onBack) { profilesDialog = false }
    if (fireOnDialog) FireOnDialog { fireOnDialog = false }
    if (fireproofDialog) FireproofDialog { fireproofDialog = false }
    if (burnDialog) AlertDialog(
        onDismissRequest = { burnDialog = false },
        icon = { MIcon("*" + Sym.Fire, null, tint = cs.error) },
        title = { Text("Forget everything now?".t) },
        text = {
            val n = Prefs.fireproof.size
            Text(
                "This closes all your tabs and erases history, cookies, site data and sign-ins right now. It can't be undone.".t +
                    if (n == 1) " Your fireproofed site stays signed in.".t else if (n > 0) " Your %s fireproofed sites stay signed in.".t(n) else "",
            )
        },
        confirmButton = {
            TextButton({ burnDialog = false; onBack(); dev.vis.ark.browser.Fire.burn { Browser.host?.snack("Everything was erased".t) } }) { Text("Forget everything".t, color = cs.error) }
        },
        dismissButton = { TextButton({ burnDialog = false }) { Text("Cancel".t) } },
    )
}

/** Encrypted backup: save one with a password, or restore one. */
@Composable
private fun BackupDialog(activity: MainActivity, onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var restoring by remember { mutableStateOf<ByteArray?>(null) }
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val saving = restoring == null
    val ok = if (saving) password.length >= 8 && password == again else password.isNotEmpty()
    PageDialog(
        onDismissRequest = { if (!busy) onDone() },
        icon = { MIcon(Sym.Backup, null) },
        title = { Text(if (saving) "Encrypted backup".t else "Restore backup".t) },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Text(
                    if (saving) "Settings, profiles, spaces, pins, open tabs, history, and saved passwords, cards and addresses, in one file locked with a password. ".t +
                        "Website sign-ins aren't included. If you forget the password, the backup can't be opened.".t
                    else "Settings are replaced; passwords, history and tabs are added to what's here. Ark restarts afterwards.".t,
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    password, { password = it; error = null }, singleLine = true, shape = RoundedCornerShape(16.dp), label = { Text("Backup password".t) },
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    supportingText = if (saving) ({ Text("At least 8 characters".t) }) else null,
                )
                if (saving) OutlinedTextField(
                    again, { again = it }, singleLine = true, shape = RoundedCornerShape(16.dp), label = { Text("Same password again".t) },
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                    isError = again.isNotEmpty() && again != password,
                )
                error?.let { Text(it, color = cs.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
                if (busy) LinearWavyProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
                if (saving) TextButton(onClick = {
                    activity.openBackup { bytes -> if (bytes == null) error = "Couldn't read that file".t else { restoring = bytes; password = ""; again = "" } }
                }, enabled = !busy, modifier = Modifier.padding(top = 8.dp)) { MIcon(Sym.Upload, null); Spacer(Modifier.width(8.dp)); Text("Restore a backup instead".t) }
            }
        },
        confirmButton = {
            TextButton(enabled = ok && !busy, onClick = {
                val pw = password
                val data = restoring
                if (data == null) {
                    val export = {
                        busy = true
                        Browser.saveNow(sync = true)
                        scope.launch(Dispatchers.Default) {
                            val r = runCatching { dev.vis.ark.data.Backup.export(activity, pw) }
                            withContext(Dispatchers.Main) {
                                busy = false
                                r.onSuccess { activity.saveBackup(it); onDone() }.onFailure { error = "Couldn't make the backup: %s".t(it.message) }
                            }
                        }
                    }
                    // A backup holds every profile's tabs and history, so locked profiles are confirmed first.
                    if (dev.vis.ark.data.Profiles.list.any { it.locked } && activity.canAuthenticate()) {
                        activity.authenticate("Back up locked profiles".t, "Confirm it's you".t) { ok -> if (ok) export() }
                    } else export()
                } else {
                    busy = true
                    Browser.saveNow(sync = true)
                    Browser.frozen = true
                    scope.launch(Dispatchers.Default) {
                        val r = runCatching { dev.vis.ark.data.Backup.restore(activity, data, pw) }
                        withContext(Dispatchers.Main) {
                            busy = false
                            r.onSuccess { what ->
                                Browser.host?.snack("Restored %s. Restarting…".t(what))
                                kotlinx.coroutines.delay(1_200)
                                activity.restartArk()
                            }.onFailure { Browser.frozen = false; error = it.message ?: "Couldn't restore".t }
                        }
                    }
                }
            }) { Text(if (saving) "Save backup".t else "Restore".t) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDone) { Text("Cancel".t) } },
    )
}

/** Decoded profile pictures, by file and the time it was set, so lists don't decode them again. */
private val avatarCache = HashMap<String, androidx.compose.ui.graphics.ImageBitmap>()
/** Where a picture just picked waits until the profile is saved. */
private const val PENDING_PHOTO = -1

/** The profile's picture if it has one, otherwise its symbol or its initial on its colour. [fileId] picks another picture file (a pending one). */
@Composable
internal fun ProfileAvatar(p: dev.vis.ark.data.Profiles.Profile, size: androidx.compose.ui.unit.Dp, fileId: Int = p.id) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val cacheKey = "$fileId@${p.photo}"
    // Keyed on the picture, so a changed or removed one never leaves the old image on screen.
    val img = if (p.photo == 0L) null else {
        val loaded = remember(cacheKey) { mutableStateOf(avatarCache[cacheKey]) }
        LaunchedEffect(cacheKey) {
            if (loaded.value == null) loaded.value = withContext(Dispatchers.IO) {
                val f = dev.vis.ark.data.Profiles.photoFile(ctx, fileId)
                if (f.exists()) android.graphics.BitmapFactory.decodeFile(f.path)?.asImageBitmap() else null
            }?.also { avatarCache[cacheKey] = it }
        }
        loaded.value
    }
    img?.let {
        androidx.compose.foundation.Image(it, null, Modifier.size(size).clip(MaterialShapes.Cookie9Sided.toShape()), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        return
    }
    val c = androidx.compose.ui.graphics.Color(p.color)
    val onColor = if (c.luminance() > 0.5f) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White
    Box(Modifier.size(size).clip(MaterialShapes.Cookie9Sided.toShape()).background(c), contentAlignment = Alignment.Center) {
        if (p.symbol.isBlank()) Text(p.name.firstOrNull()?.uppercase() ?: "?", color = onColor, style = MaterialTheme.typography.titleMedium)
        // A symbol (usually an emoji) fills about half of the shape, whatever size the avatar is drawn at.
        else Text(p.symbol, color = onColor, maxLines = 1, softWrap = false, fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { (size * 0.5f).toSp() })
    }
}

/** The last whole character of what was typed: one emoji (however many code points it takes) or one letter. */
private fun lastGrapheme(text: String): String {
    val t = text.trim()
    val b = java.text.BreakIterator.getCharacterInstance().apply { setText(t) }
    val end = b.last()
    val start = b.previous()
    return if (start == java.text.BreakIterator.DONE) "" else t.substring(start, end)
}

private val PROFILE_SYMBOLS = listOf("💼", "🏠", "🎓", "🎮", "🛒", "✈️", "🎵", "❤️", "⭐", "🌙")

private val PROFILE_COLORS = listOf(0xFF8E3F63, 0xFF3F6FD8, 0xFF00897B, 0xFF43A047, 0xFFEF6C00, 0xFF8E24AA).map { it.toInt() }

/** Switch, add, rename and delete profiles. */
@Composable
private fun ProfilesDialog(activity: MainActivity, onSwitched: () -> Unit, onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val P = dev.vis.ark.data.Profiles
    var editing by remember { mutableStateOf<dev.vis.ark.data.Profiles.Profile?>(null) }
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<dev.vis.ark.data.Profiles.Profile?>(null) }
    PageDialog(
        onDismissRequest = onDone,
        title = { Text("Profiles".t) },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Text(
                    "Each profile has its own tabs, history, cookies and sign-ins, and can have its own lock. Settings, passwords, pins and spaces are shared.".t,
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(bottom = 10.dp),
                )
                P.list.forEach { p ->
                    val cur = p.id == Prefs.profile
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable {
                            if (!cur) activity.openProfile(p) { Browser.host?.snack("Switched to %s".t(p.name)); onDone(); onSwitched() }
                        }.padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ProfileAvatar(p, 36.dp)
                        Spacer(Modifier.width(12.dp))
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Text(p.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (p.locked) MIcon(Sym.Lock, "Locked".t, Modifier.padding(start = 6.dp).size(16.dp), tint = cs.onSurfaceVariant)
                        }
                        if (cur) MIcon(Sym.Check, "In use".t, tint = cs.primary)
                        IconButton({ editing = p }) { MIcon(Sym.Edit, "Edit %s".t(p.name), tint = cs.onSurfaceVariant) }
                    }
                }
                if (P.list.size < P.MAX) TextButton(onClick = { adding = true }) { MIcon(Sym.Add, null); Spacer(Modifier.width(6.dp)); Text("Add profile".t) }
            }
        },
        confirmButton = { TextButton(onDone) { Text("Done".t) } },
    )
    if (adding || editing != null) {
        val p = editing
        var name by remember { mutableStateOf(p?.name ?: "") }
        var color by remember { mutableStateOf(p?.color ?: PROFILE_COLORS[P.list.size % PROFILE_COLORS.size]) }
        // The picture as it will be saved: [photo] is its time (0 = none); [pending] means a new one waits in PENDING_PHOTO.
        var photo by remember { mutableStateOf(p?.photo ?: 0L) }
        var pending by remember { mutableStateOf(false) }
        var loadingPhoto by remember { mutableStateOf(false) }
        // What the profile shows: 0 the first letter of its name, 1 a symbol, 2 a picture.
        var symbol by remember { mutableStateOf(p?.symbol ?: "") }
        var kind by remember { mutableStateOf(if (photo != 0L) 2 else if (symbol.isNotBlank()) 1 else 0) }
        // The lock as it will be saved. Turning it on or off is confirmed with the phone's own lock straight away.
        var lock by remember { mutableStateOf(p?.locked ?: false) }
        val canLock = activity.canAuthenticate()
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { uri ->
            activity.ownSheet(false)
            if (uri == null) return@rememberLauncherForActivityResult
            loadingPhoto = true
            scope.launch {
                val t = withContext(Dispatchers.IO) { P.importPhoto(activity, PENDING_PHOTO, uri) }
                loadingPhoto = false
                if (t != null) { photo = t; pending = true } else Browser.host?.snack("Couldn't open that picture".t)
            }
        }
        val close = { if (pending) P.removePhoto(activity, PENDING_PHOTO); adding = false; editing = null }
        AlertDialog(
            onDismissRequest = close,
            title = { Text(if (p == null) "New profile".t else "Edit profile".t) },
            text = {
                Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 14.dp)) {
                        val shown = (p ?: dev.vis.ark.data.Profiles.Profile(PENDING_PHOTO, "", color))
                            .copy(name = name, color = color, photo = if (kind == 2) photo else 0L, symbol = if (kind == 1) symbol else "")
                        Box(contentAlignment = Alignment.Center) {
                            ProfileAvatar(shown, 64.dp, fileId = if (pending) PENDING_PHOTO else shown.id)
                            if (loadingPhoto) androidx.compose.material3.LoadingIndicator(Modifier.size(40.dp))
                        }
                        Spacer(Modifier.width(14.dp))
                        OutlinedTextField(name, { name = it.take(24) }, singleLine = true, shape = RoundedCornerShape(16.dp), label = { Text("Name".t) }, placeholder = { Text("Work, School, Kids…".t) }, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween), modifier = Modifier.fillMaxWidth()) {
                        val kinds = listOf("Letter".t, "Symbol".t, "Picture".t)
                        kinds.forEachIndexed { i, label ->
                            ToggleButton(
                                checked = i == kind, onCheckedChange = { kind = i },
                                shapes = when (i) {
                                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                    kinds.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                modifier = Modifier.weight(1f),
                            ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                    when (kind) {
                        0 -> Text("Shows the first letter of the name.".t, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                        1 -> {
                            OutlinedTextField(
                                symbol, { symbol = lastGrapheme(it) }, singleLine = true, shape = RoundedCornerShape(16.dp),
                                label = { Text("Emoji or symbol".t) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                supportingText = { Text("One emoji, letter or sign from your keyboard".t) },
                            )
                            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                                items(PROFILE_SYMBOLS) { s ->
                                    Box(
                                        Modifier.size(40.dp).clip(CircleShape).background(if (s == symbol) cs.secondaryContainer else cs.surfaceContainerHighest)
                                            .selectable(s == symbol, role = androidx.compose.ui.semantics.Role.RadioButton) { symbol = s },
                                        contentAlignment = Alignment.Center,
                                    ) { Text(s, fontSize = androidx.compose.ui.unit.TextUnit(18f, androidx.compose.ui.unit.TextUnitType.Sp)) }
                                }
                            }
                        }
                        else -> TextButton(enabled = !loadingPhoto, modifier = Modifier.padding(top = 4.dp), onClick = {
                            activity.ownSheet(true)
                            runCatching { pick.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                                .onFailure { activity.ownSheet(false) }
                        }) { MIcon(Sym.Image, null); Spacer(Modifier.width(6.dp)); Text(if (photo == 0L) "Choose a picture".t else "Choose another picture".t) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 14.dp)) {
                        PROFILE_COLORS.forEach { c ->
                            Box(
                                Modifier.size(34.dp).clip(if (c == color) MaterialShapes.Cookie9Sided.toShape() else CircleShape).background(androidx.compose.ui.graphics.Color(c)).clickable { color = c },
                                contentAlignment = Alignment.Center,
                            ) { if (c == color) MIcon(Sym.Check, "Selected".t, Modifier.size(18.dp), tint = androidx.compose.ui.graphics.Color.White) }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(16.dp))
                            .toggleable(lock, enabled = canLock || lock, role = androidx.compose.ui.semantics.Role.Switch) { on ->
                                if (!canLock) lock = false
                                else activity.authenticate(if (on) "Lock this profile".t else "Remove this profile's lock".t, "Confirm it's you".t) { ok -> if (ok) lock = on }
                            }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("Lock this profile".t, style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (canLock || lock) "Fingerprint, face or your screen lock to open it. It locks again when you leave Ark or switch profile.".t
                                else "Set up a screen lock or fingerprint in Android settings first.".t,
                                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                            )
                        }
                        Switch(lock, null, enabled = canLock || lock)
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank() && !loadingPhoto, onClick = {
                    val saved = p?.copy(name = name.trim(), color = color) ?: P.add(name, color)
                    if (saved != null) {
                        val pendingFile = P.photoFile(activity, PENDING_PHOTO)
                        val stamp = when {
                            // Letter or symbol chosen, or no picture picked: any picture it had goes.
                            kind != 2 || photo == 0L -> { P.removePhoto(activity, saved.id); 0L }
                            pending && pendingFile.renameTo(P.photoFile(activity, saved.id).also { it.delete() }) -> photo
                            pending -> 0L
                            else -> photo
                        }
                        if (pending) P.removePhoto(activity, PENDING_PHOTO)
                        P.update(saved.copy(photo = stamp, symbol = if (kind == 1) symbol else "", locked = lock))
                        // The profile in use may have just gained or lost its lock: Recents follows.
                        activity.applyRecentsPrivacy()
                    }
                    pending = false
                    adding = false; editing = null
                }) { Text(if (p == null) "Create".t else "Save".t) }
            },
            dismissButton = {
                if (p != null && p.id != 0 && p.id != Prefs.profile) TextButton({ close(); deleting = p }) { Text("Delete".t, color = cs.error) }
                else TextButton(close) { Text("Cancel".t) }
            },
        )
    }
    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete %s?".t(p.name)) },
            text = { Text("Its tabs, history, cookies and sign-ins are erased. This can't be undone.".t) },
            confirmButton = {
                TextButton({
                    val delete = { P.delete(activity, p.id); deleting = null }
                    // A locked profile can't be erased by whoever happens to hold the phone.
                    if (p.locked && activity.canAuthenticate()) activity.authenticate("Delete %s".t(p.name), "Confirm it's you".t) { ok -> if (ok) delete() } else delete()
                }) { Text("Delete".t, color = cs.error) }
            },
            dismissButton = { TextButton({ deleting = null }) { Text("Cancel".t) } },
        )
    }
}

/** Colour: the wallpaper's (Android 12+), Ark's own, a preset, or any hue. */
@Composable
private fun AccentPicker(index: Int, count: Int) {
    val cs = MaterialTheme.colorScheme
    val wallpaper = Build.VERSION.SDK_INT >= 31
    val custom = Prefs.accent != 0 && Prefs.accent !in ACCENTS
    SettingBlock("Colour".t, index, count) {
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
            if (wallpaper) item { Swatch(cs.primary.takeIf { Prefs.dynamicColor && Prefs.accent == 0 } ?: androidx.compose.ui.graphics.Color(0xFF6D8BA8), "Wallpaper".t, Prefs.dynamicColor && Prefs.accent == 0, label = "W") { Prefs.accent = 0; Prefs.dynamicColor = true } }
            item { Swatch(androidx.compose.ui.graphics.Color(0xFF8E3F63), "Ark pink".t, Prefs.accent == 0 && (!Prefs.dynamicColor || !wallpaper)) { Prefs.accent = 0; Prefs.dynamicColor = false } }
            items(ACCENTS) { c -> Swatch(androidx.compose.ui.graphics.Color(c), "Colour".t, Prefs.accent == c) { Prefs.accent = c } }
        }
        var hue by remember { mutableStateOf(if (custom) FloatArray(3).also { androidx.core.graphics.ColorUtils.colorToHSL(Prefs.accent, it) }[0] else 200f) }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
            Text("Any colour".t, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            Slider(
                value = hue, valueRange = 0f..359f,
                onValueChange = { hue = it; Prefs.accent = androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(it, 0.65f, 0.5f)) },
                modifier = Modifier.weight(1f),
                // The slider shows its hue only once a custom colour is in use; otherwise it's in the theme's colours.
                colors = if (custom) androidx.compose.material3.SliderDefaults.colors(
                    thumbColor = androidx.compose.ui.graphics.Color(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(hue, 0.65f, 0.5f))),
                    activeTrackColor = androidx.compose.ui.graphics.Color(androidx.core.graphics.ColorUtils.HSLToColor(floatArrayOf(hue, 0.65f, 0.5f))),
                ) else androidx.compose.material3.SliderDefaults.colors(),
            )
        }
    }
}

@Composable
private fun Swatch(color: androidx.compose.ui.graphics.Color, name: String, selected: Boolean, label: String? = null, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.size(44.dp).clip(if (selected) MaterialShapes.Cookie9Sided.toShape() else CircleShape).background(color)
            .selectable(selected, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) MIcon(Sym.Check, null, Modifier.size(20.dp), tint = androidx.compose.ui.graphics.Color.White)
        else if (label != null) Text(label, color = androidx.compose.ui.graphics.Color.White, style = MaterialTheme.typography.labelLarge)
    }
}

/** Pick the AI behind Summarize and Browse for me: free by default, or your own key, checked before it's saved. */
@Composable
fun AiProviderScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val Ai = dev.vis.ark.browser.Ai
    var id by remember { mutableStateOf(Prefs.aiProvider) }
    val p = Ai.providers.first { it.id == id }
    var key by remember(id) { mutableStateOf(dev.vis.ark.data.Secrets.get(Ai.keyName(id))) }
    var model by remember(id) { mutableStateOf(if (id == Prefs.aiProvider) Prefs.aiModel else "") }
    var base by remember { mutableStateOf(Prefs.aiBaseUrl) }
    var showKey by remember { mutableStateOf(false) }
    // The result of the last check, and the model list, belong to what was typed when they ran.
    var check by remember(id, key, base, model) { mutableStateOf<dev.vis.ark.browser.Ai.Check?>(null) }
    var checking by remember(id, key, base, model) { mutableStateOf(false) }
    var models by remember(id, key, base) { mutableStateOf<List<String>?>(null) }
    var loadingModels by remember(id, key, base) { mutableStateOf(false) }
    var modelsError by remember(id, key, base) { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val setup = dev.vis.ark.browser.Ai.Setup(id, key, base, model)
    val ok = when (id) {
        "pollinations" -> true
        "custom" -> base.trim().startsWith("http") && model.isNotBlank()
        else -> key.isNotBlank()
    }
    val save = {
        Prefs.aiProvider = id; Prefs.aiModel = model; Prefs.aiBaseUrl = base
        if (id != "pollinations") dev.vis.ark.data.Secrets.put(Ai.keyName(id), key)
        Browser.host?.snack("AI provider saved".t)
        onBack()
    }
    FullScreen("AI provider".t, onBack, actions = { TextButton(enabled = ok, onClick = save) { Text("Save".t) } }) {
        Column(
            Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState())
                .padding(horizontal = 16.dp).imePadding().navigationBarsPadding().padding(bottom = 32.dp),
        ) {
            Text(
                "Summarize and Browse for me use this. Pages are only sent when you ask, and never from private tabs.".t,
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp),
            )
            SectionLabel("Service".t)
            Ai.providers.forEachIndexed { i, o ->
                Surface(shape = segmentShape(i, Ai.providers.size), color = cs.surfaceContainerHighest, modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = id == o.id, role = androidx.compose.ui.semantics.Role.RadioButton) { id = o.id; showKey = false }
                            .heightIn(min = 56.dp).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(id == o.id, null); Spacer(Modifier.width(12.dp))
                        Column {
                            Text(o.name, style = MaterialTheme.typography.titleMedium)
                            if (o.id == "pollinations") Text("No account or key · can be slow when busy".t, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                        }
                    }
                }
            }
            if (id != "pollinations") {
                SectionLabel(if (id == "custom") "Server".t else "Your %s account".t(p.name))
                if (id == "custom") OutlinedTextField(
                    base, { base = it.trim() }, singleLine = true, shape = RoundedCornerShape(16.dp), label = { Text("Server address".t) },
                    placeholder = { Text("https://my-server/v1") }, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri, imeAction = ImeAction.Next),
                )
                OutlinedTextField(
                    key, { key = it.trim() }, singleLine = true, shape = RoundedCornerShape(16.dp), label = { Text("API key".t) },
                    placeholder = { Text(p.keyHint) }, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = if (showKey) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Next),
                    trailingIcon = {
                        if (key.isNotEmpty()) IconButton({ showKey = !showKey }) { MIcon(if (showKey) Sym.VisibilityHidden else Sym.Visibility, if (showKey) "Hide key".t else "Show key".t) }
                    },
                    supportingText = { Text("Stays on this phone, encrypted. Only sent to %s.".t(if (id == "custom") "this server".t else p.name)) },
                )
                Box {
                    OutlinedTextField(
                        model, { model = it.trim(); menu = true }, singleLine = true, shape = RoundedCornerShape(16.dp), label = { Text("Model".t) },
                        placeholder = { Text(p.defaultModel.ifBlank { "model name".t }) },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        trailingIcon = {
                            if (!models.isNullOrEmpty()) IconButton({ menu = !menu }) { MIcon(if (menu) Sym.KeyboardArrowUp else Sym.KeyboardArrowDown, if (menu) "Hide models".t else "Show models".t) }
                        },
                        supportingText = {
                            Text(
                                when {
                                    modelsError != null -> modelsError!!
                                    models != null -> "%s models · type to filter".t(models!!.size)
                                    p.defaultModel.isNotBlank() -> "Leave empty for %s".t(p.defaultModel)
                                    else -> "The model's name on your server".t
                                },
                                color = if (modelsError != null) cs.error else cs.onSurfaceVariant,
                            )
                        },
                    )
                    val shown = models.orEmpty().let { all -> if (model.isBlank() || all.any { it == model }) all else all.filter { it.contains(model, ignoreCase = true) } }.take(200)
                    // Not focusable, so the keyboard stays up and typing keeps filtering the list.
                    androidx.compose.material3.DropdownMenu(
                        expanded = menu && shown.isNotEmpty(), onDismissRequest = { menu = false },
                        properties = androidx.compose.ui.window.PopupProperties(focusable = false),
                        modifier = Modifier.heightIn(max = 320.dp),
                    ) {
                        shown.forEach { m ->
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text(m, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                onClick = { model = m; menu = false },
                                trailingIcon = if (m == model) ({ MIcon(Sym.Check, null, tint = cs.primary) }) else null,
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    FilledTonalButton(
                        enabled = !loadingModels && (if (id == "custom") base.trim().startsWith("http") else key.isNotBlank() || id == "openrouter"),
                        onClick = {
                            loadingModels = true; modelsError = null
                            scope.launch {
                                val r = runCatching { Ai.models(setup) }
                                loadingModels = false
                                r.onSuccess { models = it; if (it.isEmpty()) modelsError = "No models found".t else menu = true }
                                    .onFailure { modelsError = "Couldn't load models: %s".t(it.message ?: it.javaClass.simpleName) }
                            }
                        },
                    ) { MIcon(Sym.FormatListBulleted, null); Spacer(Modifier.width(8.dp)); Text(if (loadingModels) "Loading…".t else "Find models".t) }
                }
            }
            SectionLabel("Check".t)
            Surface(shape = RoundedCornerShape(rd(28.dp)), color = cs.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    val c = check
                    when {
                        checking -> androidx.compose.material3.LoadingIndicator(Modifier.size(32.dp))
                        c != null -> MIcon(if (c.ok) Sym.Check else Sym.Close, null, tint = if (c.ok) cs.primary else cs.error)
                        else -> MIcon(Sym.Bolt, null, tint = cs.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(
                        when {
                            checking -> "Asking %s…".t(p.name)
                            c != null -> c.message
                            else -> if (id == "pollinations") "Send one tiny request to make sure the service works.".t else "Send one tiny request to make sure the key and model work.".t
                        },
                        style = MaterialTheme.typography.bodyMedium, color = if (c != null && !c.ok && !checking) cs.error else cs.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(enabled = !checking, onClick = {
                        checking = true
                        scope.launch { val r = Ai.check(setup); check = r; checking = false }
                    }) { Text("Check".t) }
                }
            }
            androidx.compose.material3.Button(enabled = ok, onClick = save, modifier = Modifier.fillMaxWidth().padding(top = 24.dp).heightIn(min = 52.dp)) { Text("Save".t) }
        }
    }
}

/** Turning fire mode on: say plainly what will be lost, and let the user keep the sites they're signed in to. */
@Composable
private fun FireOnDialog(onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val open = remember {
        Browser.tabs.filter { !it.private }.map { dev.vis.ark.browser.Fire.siteOf(it.url) }
            .filter { it.isNotBlank() && it !in Prefs.fireproof }.distinct()
    }
    val keep = remember { mutableStateListOf<String>() }
    AlertDialog(
        onDismissRequest = onDone,
        icon = { MIcon("*" + Sym.Fire, null, tint = cs.error) },
        title = { Text("Forget everything when closed?".t) },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Text(
                    "Every time Ark closes and starts again, it erases your tabs, history, cookies, site data and ".t +
                        "permissions. You'll be signed out of every site that isn't fireproofed.".t,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "That includes everything you have open and saved right now, the next time Ark closes. It can't be undone.".t,
                    color = cs.error, style = MaterialTheme.typography.bodyMedium,
                )
                if (open.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Text("Keep signed in to:".t, style = MaterialTheme.typography.titleSmall)
                    open.forEach { site ->
                        Row(
                            Modifier.fillMaxWidth().clip(CircleShape).toggleable(site in keep, role = androidx.compose.ui.semantics.Role.Checkbox) { if (it) keep.add(site) else keep.remove(site) }.heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) { Checkbox(site in keep, null); Spacer(Modifier.width(8.dp)); Text(site) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton({
                keep.forEach { Prefs.setFireproof(it, true) }
                Prefs.forget = true
                Browser.saveNow()
                Browser.host?.snack("Ark will forget everything when it closes".t)
                onDone()
            }) { Text("Turn on".t, color = cs.error) }
        },
        dismissButton = { TextButton(onDone) { Text("Cancel".t) } },
    )
}

/** The fireproofed sites, each removable (with a warning that it'll be signed out). */
@Composable
private fun FireproofDialog(onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var removing by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDone,
        icon = { MIcon("*" + Sym.Fire, null, tint = cs.primary) },
        title = { Text("Fireproofed sites".t) },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Text(
                    "These keep their cookies and sign-ins when Ark forgets everything else. Fireproof a site from its site info (the icon left of the address), or when Ark asks after you sign in.".t,
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                if (Prefs.fireproof.isEmpty()) Text("No sites yet.".t)
                Prefs.fireproof.toList().forEach { site ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(site, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        IconButton({ removing = site }) { MIcon(Sym.Close, "Remove %s".t(site)) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDone) { Text("Done".t) } },
    )
    removing?.let { site ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Stop fireproofing %s?".t(site)) },
            text = { Text("You'll be signed out of %s, and its data erased, the next time Ark closes.".t(site)) },
            confirmButton = { TextButton({ Prefs.setFireproof(site, false); removing = null }) { Text("Remove".t, color = cs.error) } },
            dismissButton = { TextButton({ removing = null }) { Text("Keep".t) } },
        )
    }
}

@Composable
private fun ClearDataDialog(onDone: () -> Unit) {
    val labels = listOf("Browsing history".t, "Cookies & site data".t, "Cached images and files".t, "Site permissions".t, "Download list".t, "Open tabs".t)
    val checked = remember { mutableStateListOf(true, true, true, false, false, false) }
    PageDialog(
        onDismissRequest = onDone,
        title = { Text("Clear browsing data".t) },
        text = {
            Column {
                labels.forEachIndexed { i, l ->
                    Row(Modifier.fillMaxWidth().clip(CircleShape).toggleable(checked[i], role = androidx.compose.ui.semantics.Role.Checkbox) { checked[i] = it }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked[i], null); Spacer(Modifier.width(8.dp)); Text(l)
                    }
                }
            }
        },
        confirmButton = {
            TextButton({
                if (checked[0]) { HistoryStore.clear(); Browser.forgetClosed() }
                if (checked[2]) dev.vis.ark.net.Net.clearDisk()
                var flags = 0L
                if (checked[1]) flags = flags or StorageController.ClearFlags.COOKIES or StorageController.ClearFlags.DOM_STORAGES or StorageController.ClearFlags.AUTH_SESSIONS
                if (checked[2]) flags = flags or StorageController.ClearFlags.ALL_CACHES
                if (checked[3]) flags = flags or StorageController.ClearFlags.PERMISSIONS
                if (flags != 0L) Engine.runtime.storageController.clearData(flags)
                if (checked[4]) Downloads.clear()
                if (checked[5]) { Browser.closeAll(false, undoable = false); Browser.closeAll(true, undoable = false); Browser.forgetClosed() }
                Browser.host?.snack("Browsing data cleared".t)
                onDone()
            }) { Text("Clear".t) }
        },
        dismissButton = { TextButton(onDone) { Text("Cancel".t) } },
    )
}

@Composable
private fun InterfaceSizeSlider(
    title: (Int) -> String, value: Float, index: Int, description: String? = null, onCommit: (Float) -> Unit,
) {
    // Commit on release so the slider stays under the finger throughout the gesture.
    var size by remember(value) { mutableFloatStateOf(value) }
    val label = title(Math.round(size * 100))
    SettingBlock(label, index, 4) {
        if (description != null) {
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Slider(
                value = size,
                onValueChange = { size = Math.round(it * 20) / 20f },
                onValueChangeFinished = { onCommit(size) },
                valueRange = UI_SCALE_MIN..UI_SCALE_MAX, steps = 9,
                modifier = Modifier.weight(1f).semantics { contentDescription = label },
            )
            if (value != 1f) TextButton(onClick = { onCommit(1f) }) { Text("Reset".t) }
        }
    }
}

@Composable
internal fun SettingBlock(title: String, index: Int, count: Int, content: @Composable () -> Unit) {
    Surface(shape = segmentShape(index, count), color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            content()
        }
    }
}

@Composable
internal fun ChoiceGroup(title: String, options: List<String>, selected: Int, enabled: Boolean = true, index: Int, count: Int, onSelect: (Int) -> Unit) {
    SettingBlock(title, index, count) {
        Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
            options.forEachIndexed { i, o ->
                ToggleButton(
                    checked = i == selected, onCheckedChange = { onSelect(i) }, enabled = enabled,
                    shapes = when (i) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(o, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

@Composable
internal fun ClickRow(title: String, subtitle: String?, index: Int, count: Int, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = segmentShape(index, count), color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TextRow(title: String, value: String, hint: String, index: Int, count: Int, onChange: (String) -> Unit) {
    var v by remember { mutableStateOf(value) }
    SettingBlock(title, index, count) {
        OutlinedTextField(
            v, { v = it }, placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) }, singleLine = true, shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onChange(v.trim()) }),
            trailingIcon = { if (v.trim() != value) TextButton({ onChange(v.trim()) }) { Text("Save".t) } },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ======================================================================= History

@Composable
fun HistoryScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<HistoryEntry>>(emptyList()) }
    val v = HistoryStore.version.intValue
    LaunchedEffect(query, v) {
        items = withContext(Dispatchers.IO) { if (query.isBlank()) HistoryStore.recent(500) else HistoryStore.search(query, 300) }
    }
    var confirm by remember { mutableStateOf(false) }
    var clearData by remember { mutableStateOf(false) }
    if (clearData) ClearDataDialog { clearData = false }
    FullScreen("History".t, onBack, actions = {
        TextButton(onClick = { clearData = true }) { Text("Clear browsing data".t) }
        IconButton(onClick = { confirm = true }) { MIcon(Sym.DeleteSweep, "Clear history".t) }
    }) {
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp), modifier = Modifier.navigationBarsPadding()) {
            item {
                OutlinedTextField(
                    query, { query = it }, placeholder = { Text("Search history".t) }, singleLine = true, shape = CircleShape,
                    leadingIcon = { MIcon(Sym.Search, null) }, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
            }
            // Tabs you closed, newest first: tap one and it comes back with its back/forward history.
            if (query.isBlank() && Browser.closed.isNotEmpty()) {
                val shut = Browser.closed.take(8)
                item(key = "closed") { SectionLabel("Recently closed tabs".t) }
                itemsIndexed(shut, key = { _, c -> "c${c.id}" }) { i, c ->
                    val host = android.net.Uri.parse(c.url).host?.removePrefix("www.") ?: ""
                    Surface(onClick = { Browser.reopen(c); onBack() }, shape = segmentShape(i, shut.size), color = cs.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
                        Row(Modifier.heightIn(min = 72.dp).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Favicon(Net.faviconFor(host), host, 40.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(c.title.ifBlank { host }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(c.url, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            MIcon(Sym.History, "Reopen".t, tint = cs.onSurfaceVariant)
                        }
                    }
                }
            }
            val groups = items.groupBy { Instant.ofEpochMilli(it.lastVisit).atZone(ZoneId.systemDefault()).toLocalDate() }
            groups.forEach { (day, list) ->
                item(key = "d$day") {
                    SectionLabel(
                        when (day) {
                            LocalDate.now() -> "Today".t; LocalDate.now().minusDays(1) -> "Yesterday".t
                            else -> DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date.from(day.atStartOfDay(ZoneId.systemDefault()).toInstant()))
                        }
                    )
                }
                itemsIndexed(list, key = { _, h -> h.url }) { i, h ->
                    val host = android.net.Uri.parse(h.url).host?.removePrefix("www.") ?: ""
                    Surface(onClick = { Browser.newTab(h.url); onBack() }, shape = segmentShape(i, list.size), color = cs.surfaceContainerLow, modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
                        Row(Modifier.heightIn(min = 72.dp).padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Favicon(Net.faviconFor(host), host, 40.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(h.title.ifBlank { host }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(h.url, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { HistoryStore.delete(h.url) }) { MIcon(Sym.Delete, "Delete".t, tint = cs.onSurfaceVariant) }
                        }
                    }
                }
            }
            if (items.isEmpty()) item { Text("Nothing here yet.".t, color = cs.onSurfaceVariant, modifier = Modifier.padding(16.dp)) }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Clear all history?".t) },
        confirmButton = { TextButton({ HistoryStore.clear(); confirm = false }) { Text("Clear".t) } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel".t) } },
    )
}

// ======================================================================= Downloads

@Composable
fun DownloadsScreen(activity: MainActivity, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val list = Downloads.all()
    FullScreen("Downloads".t, onBack, actions = { IconButton(onClick = { activity.openDownloadsFolder() }) { MIcon(Sym.FolderOpen, "Open folder".t) } }) {
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp), modifier = Modifier.navigationBarsPadding()) {
            val active = Downloads.pending()
            if (active.isNotEmpty()) {
                item { SectionLabel("In progress".t) }
                items(active, key = { "a" + it.id }) { d ->
                    Surface(shape = RoundedCornerShape(rd(28.dp)), color = cs.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                        Column(Modifier.padding(start = 18.dp, end = 6.dp, top = 12.dp, bottom = 14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(d.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val size = android.text.format.Formatter.formatShortFileSize(activity, d.written) +
                                        (if (d.total > 0) " of " + android.text.format.Formatter.formatShortFileSize(activity, d.total) else "")
                                    Text(
                                        when (d.state) { Downloads.State.Running -> Downloads.speedText(activity, d).let { if (it.isEmpty()) size else "$size · $it" }; Downloads.State.Paused -> "Paused · %s".t(size); Downloads.State.Failed -> "Stopped · %s".t(size) },
                                        style = MaterialTheme.typography.bodySmall, color = if (d.state == Downloads.State.Failed) cs.error else cs.onSurfaceVariant,
                                    )
                                }
                                if (d.state == Downloads.State.Running) {
                                    if (d.resumable) IconButton(onClick = { Downloads.pause(d) }) { MIcon(Sym.Pause, "Pause".t) }
                                } else IconButton(onClick = { Downloads.resume(activity, d) }, enabled = d.resumable) { MIcon(if (d.state == Downloads.State.Failed) Sym.Refresh else Sym.PlayArrow, if (d.state == Downloads.State.Failed) "Retry".t else "Resume".t) }
                                IconButton(onClick = { Downloads.discard(activity, d) }) { MIcon(Sym.Close, "Cancel and delete".t) }
                            }
                            Spacer(Modifier.height(8.dp))
                            if (d.state == Downloads.State.Running && d.progress < 0) LinearWavyProgressIndicator(Modifier.fillMaxWidth().padding(end = 12.dp))
                            else androidx.compose.material3.LinearProgressIndicator(progress = { d.progress.coerceAtLeast(0f) }, modifier = Modifier.fillMaxWidth().padding(end = 12.dp))
                        }
                    }
                }
            }
            if (list.isNotEmpty()) item { SectionLabel("Files".t) }
            itemsIndexed(list, key = { _, d -> d.id }) { i, d ->
                Surface(onClick = { Downloads.open(activity, d) }, shape = segmentShape(i, list.size), color = cs.surfaceContainerLow, modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
                    Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(44.dp).clip(MaterialShapes.Cookie6Sided.toShape()).background(cs.secondaryContainer), contentAlignment = Alignment.Center) {
                            MIcon(Sym.Description, null, tint = cs.onSecondaryContainer)
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(d.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${android.text.format.Formatter.formatShortFileSize(activity, d.size)} · ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(d.time))}",
                                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { Downloads.remove(activity, d, deleteFile = true) }) { MIcon(Sym.Delete, "Delete".t, tint = cs.onSurfaceVariant) }
                    }
                }
            }
            if (list.isEmpty() && active.isEmpty()) item {
                Text("Downloads you start in Ark show up here. Files are saved to your phone's Downloads folder.".t, color = cs.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            }
        }
    }
}

// ======================================================================= Add-ons

@Composable
fun ExtensionsScreen(onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var busy by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<dev.vis.ark.browser.Addons.Found>?>(null) }
    var searchError by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf<org.mozilla.geckoview.WebExtension?>(null) }
    LaunchedEffect(Unit) { Engine.refreshExtensions() }
    LaunchedEffect(query) {
        kotlinx.coroutines.delay(if (query.isBlank()) 0 else 400)
        searchError = false
        found = runCatching { dev.vis.ark.browser.Addons.search(query) }.onFailure { searchError = true }.getOrNull()
    }
    fun install(name: String, xpi: String) {
        busy = name
        Engine.install(xpi) { err ->
            busy = null
            val cancelled = (err as? org.mozilla.geckoview.WebExtension.InstallException)?.code == org.mozilla.geckoview.WebExtension.InstallException.ErrorCodes.ERROR_USER_CANCELED
            if (err == null) Browser.host?.snack("%s added".t(name)) else if (!cancelled) Browser.host?.snack("Couldn't add %s: %s".t(name, err.message))
        }
    }
    FullScreen("Add-ons".t, onBack) {
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp), modifier = Modifier.navigationBarsPadding()) {
            if (Engine.extensions.isNotEmpty()) {
                item { SectionLabel("Installed".t) }
                itemsIndexed(Engine.extensions, key = { _, e -> e.id }) { i, e ->
                    val md = e.metaData
                    Surface(onClick = { details = e }, shape = segmentShape(i, Engine.extensions.size), color = cs.surfaceContainerHighest, modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
                        Row(Modifier.padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            AddonIcon(md.icon, 28.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(md.name ?: e.id, style = MaterialTheme.typography.titleMedium)
                                Text("v${md.version}" + if (md.allowedInPrivateBrowsing) " · runs in private tabs".t else "", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                            }
                            Switch(checked = md.enabled, onCheckedChange = { on ->
                                val ctrl = Engine.runtime.webExtensionController
                                (if (on) ctrl.enable(e, org.mozilla.geckoview.WebExtensionController.EnableSource.USER) else ctrl.disable(e, org.mozilla.geckoview.WebExtensionController.EnableSource.USER))
                                    .accept { Engine.refreshExtensions() }
                            })
                        }
                    }
                }
            }
            item { SectionLabel("Get add-ons".t) }
            item {
                OutlinedTextField(
                    query, { query = it }, placeholder = { Text("Search addons.mozilla.org".t) }, singleLine = true, shape = CircleShape,
                    leadingIcon = { MIcon(Sym.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { MIcon(Sym.Close, "Clear".t) } },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
            }
            // Userscripts run through an add-on, as in desktop Firefox.
            if (query.isBlank() && Engine.extensions.none { it.metaData.name.orEmpty().contains("monkey", true) }) item {
                TextButton(onClick = { query = "Violentmonkey" }) { Text("Run userscripts with Violentmonkey".t) }
            }
            val list = found
            when {
                searchError -> item { Text("Couldn't reach addons.mozilla.org. Check your connection.".t, color = cs.onSurfaceVariant, modifier = Modifier.padding(12.dp)) }
                list == null -> item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { androidx.compose.material3.LoadingIndicator() } }
                list.isEmpty() -> item { Text("Nothing found.".t, color = cs.onSurfaceVariant, modifier = Modifier.padding(12.dp)) }
                else -> itemsIndexed(list, key = { _, f -> "f" + f.guid }) { i, f ->
                    val installed = Engine.extensions.any { it.id == f.guid }
                    Surface(shape = segmentShape(i, list.size), color = cs.surfaceContainerLow, modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (f.icon != null) NetImage(f.icon, Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)))
                            else MIcon(Sym.Extension, null, tint = cs.primary)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(f.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(f.summary, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Text(
                                    (if (f.rating > 0) "★ %.1f · ".format(f.rating) else "") + "%,d users".t.format(f.users),
                                    style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            FilledTonalButton(enabled = !installed && busy == null, onClick = { install(f.name, f.xpi) }) {
                                Text(if (installed) "Added".t else if (busy == f.name) "…" else "Add".t)
                            }
                        }
                    }
                }
            }
            item {
                TextButton(onClick = { Browser.newTab("https://addons.mozilla.org/android/"); onBack() }, modifier = Modifier.padding(top = 8.dp)) {
                    Text("Open addons.mozilla.org".t)
                }
            }
        }
    }

    details?.let { e ->
        val md = e.metaData
        val ctrl = Engine.runtime.webExtensionController
        AlertDialog(
            onDismissRequest = { details = null },
            icon = { AddonIcon(md.icon, 32.dp) },
            title = { Text(md.name ?: e.id) },
            text = {
                Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    md.description?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    Text("Version %s".t(md.version) + (md.creatorName?.let { " · by %s".t(it) } ?: ""), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                    val plain = dev.vis.ark.browser.Addons.plain(md.requiredPermissions.toList(), md.requiredOrigins.toList())
                    if (plain.isNotEmpty()) {
                        Text("It can:".t, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                        plain.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp)) }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 12.dp).clip(CircleShape).toggleable(md.allowedInPrivateBrowsing, role = androidx.compose.ui.semantics.Role.Switch) { on ->
                            ctrl.setAllowedInPrivateBrowsing(e, on).accept { Engine.refreshExtensions(); details = null }
                        }.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) { Text("Run in private tabs".t, Modifier.weight(1f)); Switch(md.allowedInPrivateBrowsing, null) }
                    val shown = e.id !in Prefs.menuHidden.split(',')
                    Row(
                        Modifier.fillMaxWidth().clip(CircleShape).toggleable(shown, role = androidx.compose.ui.semantics.Role.Switch) { on ->
                            val ids = Prefs.menuHidden.split(',').filter { it.isNotBlank() && it != e.id }
                            Prefs.menuHidden = (if (on) ids else ids + e.id).joinToString(",")
                        }.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) { Text("Show in menu".t, Modifier.weight(1f)); Switch(shown, null) }
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 8.dp)) {
                        // The add-on's own panel: what its toolbar button opens in a desktop browser.
                        dev.vis.ark.browser.AddonActions.buttonOf(e, Browser.current)?.takeIf { it.action.enabled != false }?.let { b ->
                            FilledTonalButton({ details = null; onBack(); b.run() }) { Text("Open".t) }
                        }
                        if (md.optionsPageUrl != null) FilledTonalButton({ Browser.newTab(md.optionsPageUrl); details = null; onBack() }) { Text("Settings".t) }
                        FilledTonalButton({
                            ctrl.update(e).accept({ u -> Engine.refreshExtensions(); Browser.host?.snack(if (u == null) "%s is up to date".t(md.name) else "%s updated".t(md.name)) }, { Browser.host?.snack("Couldn't check for updates".t) })
                            details = null
                        }) { Text("Update".t) }
                    }
                }
            },
            confirmButton = { TextButton({ details = null }) { Text("Done".t) } },
            dismissButton = {
                TextButton({ ctrl.uninstall(e).accept { Engine.refreshExtensions() }; details = null }) { Text("Remove".t, color = cs.error) }
            },
        )
    }
}
