@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.vis.ark.ui

import dev.vis.ark.t
import kotlin.math.roundToInt
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import android.content.ClipData
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.rememberCoroutineScope
import dev.vis.ark.browser.Browser
import dev.vis.ark.browser.Tab
import dev.vis.ark.data.Prefs
import kotlinx.coroutines.launch

enum class MenuAction { EditUrl, Summarize, Find, Translate, SiteSettings, History, Downloads, Extensions, Settings, PrivateTab, HomeScreen, Pdf, Print, Reader, Hide, Duplicate, Reopen, AddTo, Saved, LockTab, ExitClear }

@Composable
fun MenuSheetContent(tab: Tab?, onAction: (MenuAction) -> Unit, onDismiss: () -> Unit) {
    MenuSheetBody(tab, onAction, onDismiss)
}

@Composable
private fun MenuSheetBody(tab: Tab?, onAction: (MenuAction) -> Unit, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    // The sheet ends at the "More" handle; History, Downloads and the other tools sit below the fold.
    var fold by remember { mutableIntStateOf(0) }
    Column(
        Modifier
            .then(if (fold > 0) Modifier.heightIn(max = with(density) { fold.toDp() }) else Modifier)
            .verticalScroll(scroll)
    ) {
        // ---- URL pill: back · forward · domain · copy link · reload
        Surface(shape = CircleShape, color = cs.surfaceContainerHighest, modifier = Modifier.fillMaxWidth().height(76.dp)) {
            Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { tab?.session?.goBack(); onDismiss() }, enabled = tab?.canBack == true) {
                    MIcon(Sym.ArrowBack, "Back".t, Modifier.size(28.dp))
                }
                IconButton(onClick = { tab?.session?.goForward(); onDismiss() }, enabled = tab?.canForward == true) {
                    MIcon(Sym.ArrowForward, "Forward".t, Modifier.size(28.dp))
                }
                Row(
                    Modifier.weight(1f).height(56.dp).clickable { onAction(MenuAction.EditUrl) },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
                ) {
                    if (tab?.isSecure == true) MIcon(Sym.Lock, null, Modifier.size(15.dp), tint = cs.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                    // Shrinks (down to 14sp) before it has to cut the domain short.
                    androidx.compose.foundation.text.BasicText(
                        if (tab == null) "Search".t else tab.host.removePrefix("www.").ifBlank { tab.url },
                        style = MaterialTheme.typography.titleLarge.copy(color = cs.onSurface, textAlign = TextAlign.Center),
                        maxLines = 1, overflow = if (tab == null) TextOverflow.Ellipsis else TextOverflow.StartEllipsis,
                        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = MaterialTheme.typography.titleLarge.fontSize),
                    )
                }
                // Tap copies the address; hold copies it without the tracking tags (utm_…, fbclid, gclid and the like).
                HoldButton(
                    enabled = tab != null,
                    onClick = {
                        tab?.let { t ->
                            scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("URL", t.url))) }
                            Browser.host?.snack("Link copied".t)
                        }
                    },
                    onHold = {
                        tab?.let { t ->
                            scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("URL", dev.vis.ark.browser.Search.cleanLink(t.url)))) }
                            Browser.host?.snack("Clean link copied".t)
                        }
                    },
                ) { MIcon(Sym.Link, "Copy link (hold for a clean link)".t, Modifier.size(28.dp)) }
                // Tap reloads (or stops); hold reloads from the site, ignoring everything cached.
                HoldButton(
                    enabled = tab != null,
                    onClick = { tab?.let { t -> if (t.loading) t.session?.stop() else Browser.ensureSession(t).reload() }; onDismiss() },
                    onHold = { tab?.let { Browser.hardReload(it); Browser.host?.snack("Reloading without the cache".t) }; onDismiss() },
                ) { MIcon(if (tab?.loading == true) Sym.Close else Sym.Refresh, "Reload (hold to reload without the cache)".t, Modifier.size(28.dp)) }
            }
        }

        Spacer(Modifier.height(14.dp))

        // ---- Quick tiles: four by default; hold one to swap it for another tool, or to use two rows of four.
        val tools = menuTools(tab, onAction)
        val quick = quickToolIds(tools.keys)
        var editing by remember { mutableIntStateOf(-1) }
        quick.chunked(4).forEachIndexed { r, ids ->
            if (r > 0) Spacer(Modifier.height(2.dp))
            ConnectedRow(
                ids.map { id -> tools.getValue(id).let { Triple(it.icon, it.label, it.run) } },
                selected = { tools.getValue(ids[it]).on == true }, height = 84.dp, iconSize = 26.dp,
                topRow = r == 0, bottomRow = r == quick.size / 4 - 1,
                onLongClick = { editing = r * 4 + it },
            )
        }
        if (editing >= 0) QuickToolDialog(tools, quick, editing, onDismiss = { editing = -1 })

        Spacer(Modifier.height(6.dp))

        // ---- List rows (a tool that is one of the tiles above isn't repeated)
        MenuLayout.rows.filter { it in tools && it !in quick }.forEach { id ->
            val tool = tools.getValue(id)
            if (id == ZOOM) MenuRow(tool.icon, tool.title, tool.sub, onClick = null) {
                IconButton(onClick = { tab?.let { Browser.setZoom(it, it.zoom + 0.1f) } }, enabled = tab != null) { MIcon(Sym.Add, "Zoom in".t, Modifier.size(26.dp)) }
                Spacer(Modifier.width(4.dp))
                IconButton(onClick = { tab?.let { Browser.setZoom(it, it.zoom - 0.1f) } }, enabled = tab != null) { MIcon(Sym.Remove, "Zoom out".t, Modifier.size(26.dp)) }
            } else MenuRow(
                tool.icon, tool.title, tool.sub, onClick = tool.run, checked = tool.on, enabled = tool.enabled,
                trailing = tool.on?.let { on -> { Checkbox(checked = on, onCheckedChange = null, enabled = tool.enabled) } },
            )
        }

        // ---- "More" handle: tap (or just scroll) to reach the extra tools, tap again to go back up.
        val opened = if (scroll.maxValue > 0) scroll.value.toFloat() / scroll.maxValue else 0f
        Row(
            Modifier
                .fillMaxWidth()
                .onPlaced { fold = (it.positionInParent().y + it.size.height).roundToInt() }
                .height(48.dp)
                .clip(CircleShape)
                .clickable { scope.launch { scroll.animateScrollTo(if (opened > 0.5f) 0 else scroll.maxValue) } },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            Text(if (opened > 0.5f) "Less".t else "More".t, style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
            Spacer(Modifier.width(4.dp))
            MIcon(Sym.KeyboardArrowDown, null, Modifier.size(20.dp).rotate(180f * opened), tint = cs.onSurfaceVariant)
        }

        Spacer(Modifier.height(6.dp))

        // ---- Extra tools: one connected grid (outer corners round, the rows meet tight)
        val grid = MenuLayout.even(MenuLayout.grid.filter { it in tools && it != ZOOM && it !in quick && it !in MenuLayout.rows })
        grid.forEachIndexed { r, ids ->
            if (r > 0) Spacer(Modifier.height(2.dp))
            ConnectedRow(
                ids.map { id -> tools.getValue(id).let { Triple(it.icon, it.label, it.run) } },
                selected = { tools.getValue(ids[it]).on == true }, height = 70.dp, iconSize = 24.dp, container = cs.surfaceContainerHigh,
                topRow = r == 0, bottomRow = r == grid.lastIndex,
            )
        }
        // ---- Add-on buttons: uBlock Origin's panel and whatever else the installed add-ons offer
        AddonButtons(tab, onRun = onDismiss)
        Spacer(Modifier.height(8.dp))
    }
}

/** A round icon button that also answers to a long press. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun HoldButton(enabled: Boolean, onClick: () -> Unit, onHold: () -> Unit, content: @Composable () -> Unit) {
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    Box(
        Modifier.size(48.dp).clip(CircleShape).combinedClickable(
            enabled = enabled,
            onClick = onClick,
            onLongClick = { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); onHold() },
        ),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
        ) { content() }
    }
}

@Composable
private fun MenuRow(
    icon: String, title: String, subtitle: String?, onClick: (() -> Unit)?, checked: Boolean? = null, enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(
                when {
                    onClick == null -> Modifier
                    checked != null -> Modifier.toggleable(checked, enabled = enabled, role = androidx.compose.ui.semantics.Role.Checkbox) { onClick() }
                    else -> Modifier.clickable(enabled = enabled, onClick = onClick)
                }
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MIcon(icon, null, Modifier.size(26.dp))
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) Box { Row(verticalAlignment = Alignment.CenterVertically) { trailing() } }
    }
}

/**
 * One thing the menu can do. [on] is null for plain actions, otherwise whether it is switched on; [title] and [sub]
 * are used where it is a whole row rather than a tile.
 */
internal class QuickTool(
    val icon: String, val label: String, val on: Boolean? = null, val title: String = label, val sub: String? = null, val enabled: Boolean = true, val run: () -> Unit,
)

private const val ZOOM = "zoom"

/** Everything the menu offers, by id. Settings › Customise menu shows the same list (without a [tab]). */
internal fun menuTools(tab: Tab?, onAction: (MenuAction) -> Unit): LinkedHashMap<String, QuickTool> {
    val pinned = tab != null && Prefs.isPinned(tab.url)
    val tr = tab?.translation
    val translateSub = when {
        tab?.translating == true -> "Translating…".t
        tr?.requestedTranslationPair != null -> "Translated to %s".t(tr.requestedTranslationPair!!.toLanguage)
        tr?.detectedLanguages?.docLangTag != null -> "Page language: %s".t(tr.detectedLanguages!!.docLangTag)
        tab?.offerTranslate == true -> "Available for this page".t
        else -> null
    }
    val dark = Prefs.darkenSites && dev.vis.ark.browser.Engine.webIsDark()
    val saved = tab != null && (dev.vis.ark.data.Saved.find(tab.url, false) != null || dev.vis.ark.data.Saved.find(tab.url, true) != null)
    return linkedMapOf<String, QuickTool>().apply {
        if (!Prefs.aiHidden) put("summarize", QuickTool(Sym.FormatListBulleted, "Summarize".t) { onAction(MenuAction.Summarize) })
        put("pin", QuickTool(Sym.PushPin, if (pinned) "Unpin".t else "Pin".t, pinned) {
            tab?.let { t ->
                val now = Prefs.togglePin(t.url, t.displayTitle)
                Browser.host?.snack(if (now) "Pinned %s".t(t.host) else "Unpinned %s".t(t.host))
            }
        })
        put("find", QuickTool(Sym.FindInPage, "Find".t, title = "Find in page".t) { onAction(MenuAction.Find) })
        put("share", QuickTool(Sym.Share, "Share".t) { tab?.let { Browser.host?.share(it.title, it.url) } })
        put("translate", QuickTool(Sym.Translate, "Translate".t, sub = translateSub) { onAction(MenuAction.Translate) })
        put(ZOOM, QuickTool(Sym.ZoomOutMap, "Zoom".t, sub = "${((tab?.zoom ?: 1f) * 100).roundToInt()}%") { })
        put("desktop", QuickTool(Sym.DesktopWindows, "Desktop".t, tab?.desktop == true, title = "Desktop Site".t, enabled = tab != null) { tab?.let { Browser.setDesktop(it, !it.desktop) } })
        put("site", QuickTool(Sym.Settings, "Site Settings".t, sub = tab?.let { t ->
            (if (t.isSecure) "Secure".t else "Not secure".t) + (if (t.blockedCount > 0) " · %s trackers blocked".t(t.blockedCount) else "")
        }) { onAction(MenuAction.SiteSettings) })
        put("history", QuickTool(Sym.History, "History".t) { onAction(MenuAction.History) })
        put("downloads", QuickTool(Sym.Download, "Downloads".t) { onAction(MenuAction.Downloads) })
        put("addons", QuickTool(Sym.Extension, "Add-ons".t) { onAction(MenuAction.Extensions) })
        put("settings", QuickTool(Sym.Settings, "Settings".t) { onAction(MenuAction.Settings) })
        put("private", QuickTool(Sym.VisibilityOff, "Private".t, title = "New private tab".t) { onAction(MenuAction.PrivateTab) })
        put("home", if (tab != null && dev.vis.ark.browser.WebApps.installable(tab)) QuickTool(Sym.InstallMobile, "Install".t) { onAction(MenuAction.HomeScreen) }
            else QuickTool(Sym.AddToHomeScreen, "Home".t, title = "Add to home screen".t) { onAction(MenuAction.HomeScreen) })
        put("pdf", QuickTool(Sym.PictureAsPdf, "PDF", title = "Save as PDF".t) { onAction(MenuAction.Pdf) })
        put("print", QuickTool(Sym.Print, "Print".t) { onAction(MenuAction.Print) })
        put("reader", QuickTool(Sym.Description, "Reader".t, tab?.reader == true) { onAction(MenuAction.Reader) })
        put("hide", QuickTool(Sym.Block, "Hide".t, title = "Hide part of the page".t) { onAction(MenuAction.Hide) })
        put("duplicate", QuickTool(Sym.ContentCopy, "Duplicate".t) { onAction(MenuAction.Duplicate) })
        put("reopen", QuickTool(Sym.History, "Reopen".t, title = "Reopen closed tab".t) { onAction(MenuAction.Reopen) })
        put("add", QuickTool(Sym.Bookmark, if (saved) "Saved".t else "Add to…".t, saved) { onAction(MenuAction.AddTo) })
        put("saved", QuickTool(Sym.FolderOpen, "Bookmarks".t) { onAction(MenuAction.Saved) })
        put("dark", QuickTool(Sym.DarkMode, "Darken".t, dark, title = "Darken every site".t) { darken(!dark) })
        put("lock", QuickTool(Sym.Lock, "Lock tab".t, title = "Lock to this tab".t) { onAction(MenuAction.LockTab) })
        put("exit", QuickTool(Sym.Logout, "Exit & clear".t) { onAction(MenuAction.ExitClear) })
    }
}

/** The menu's switch for "Darken every site": turning it on also shows websites dark, which it needs to do anything. */
private fun darken(on: Boolean) {
    Prefs.darkenSites = on
    if (on && !dev.vis.ark.browser.Engine.webIsDark()) Prefs.webTheme = 2
    dev.vis.ark.browser.Engine.applySettings()
}

/** Where the menu's tools are: the rows under the tiles and the grid under More. Both can be changed in Settings. */
internal object MenuLayout {
    val ROWS = listOf("translate", ZOOM, "desktop", "site")
    val GRID = listOf(
        "history", "downloads", "addons", "settings", "private", "home", "pdf", "print",
        "reader", "hide", "duplicate", "reopen", "add", "saved", "lock", "exit",
    )
    private fun read(raw: String, default: List<String>) = when (raw) { "" -> default; "-" -> emptyList(); else -> raw.split(',').distinct() }
    var rows: List<String>
        get() = read(Prefs.menuRows, ROWS)
        set(v) { Prefs.menuRows = if (v == ROWS) "" else v.joinToString(",").ifEmpty { "-" } }
    var grid: List<String>
        get() = read(Prefs.menuGrid, GRID)
        set(v) { Prefs.menuGrid = if (v == GRID) "" else v.joinToString(",").ifEmpty { "-" } }

    /** Whether tool [id] has its own button somewhere in the menu, so other places needn't offer it again. */
    fun shows(id: String) = id in quickToolIds(menuTools(null) {}.keys) || id in rows || id in grid

    /** [items] in rows of at most [per], as even as they go (13 is 4·3·3·3), so no tile ends up alone and stretched. */
    fun <T> even(items: List<T>, per: Int = 4): List<List<T>> {
        if (items.isEmpty()) return emptyList()
        val n = (items.size + per - 1) / per
        var at = 0
        return (0 until n).map { r -> val size = items.size / n + (if (r < items.size % n) 1 else 0); items.subList(at, at + size).also { at += size } }
    }
}

/** Settings › Customise menu: what is in the menu under the tiles, in what order, and what isn't there at all. */
@Composable
internal fun MenuEditor() {
    val cs = MaterialTheme.colorScheme
    val tools = menuTools(null) {}
    val rows = MenuLayout.rows.filter { it in tools }
    val grid = MenuLayout.grid.filter { it in tools && it !in rows }
    val rest = tools.keys.filter { it !in rows && it !in grid }
    @Composable
    fun line(id: String, at: Int, count: Int, buttons: @Composable () -> Unit) {
        val tool = tools.getValue(id)
        Surface(shape = segmentShape(at, count), color = cs.surfaceContainerHighest, modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
            Row(Modifier.heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                MIcon(tool.icon, null, Modifier.size(22.dp), tint = cs.primary)
                Spacer(Modifier.width(14.dp))
                Text(tool.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                buttons()
            }
        }
    }
    @Composable
    fun list(ids: List<String>, save: (List<String>) -> Unit) {
        ids.forEachIndexed { i, id ->
            fun swap(j: Int) = save(ids.toMutableList().also { it[i] = ids[j]; it[j] = id })
            line(id, i, ids.size) {
                IconButton(onClick = { swap(i - 1) }, enabled = i > 0) { MIcon(Sym.KeyboardArrowUp, "Move up".t) }
                IconButton(onClick = { swap(i + 1) }, enabled = i < ids.lastIndex) { MIcon(Sym.KeyboardArrowDown, "Move down".t) }
                IconButton(onClick = { save(ids - id) }) { MIcon(Sym.Remove, "Take out of the menu".t) }
            }
        }
        if (ids.isEmpty()) Text("Nothing here".t, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Text(
            "The four tiles at the top are changed in the menu itself: hold one. A tool that is a tile up there isn't shown again below.".t,
            style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
        )
        SectionLabel("List".t)
        list(rows) { MenuLayout.rows = it }
        SectionLabel("Under More".t)
        list(grid) { MenuLayout.grid = it }
        if (rest.isNotEmpty()) SectionLabel("Not in the menu".t)
        rest.forEachIndexed { i, id ->
            line(id, i, rest.size) {
                androidx.compose.material3.TextButton(onClick = { MenuLayout.rows = rows + id; MenuLayout.grid = grid }) { Text("List".t) }
                if (id != ZOOM) androidx.compose.material3.TextButton(onClick = { MenuLayout.grid = grid + id; MenuLayout.rows = rows }) { Text("More".t) }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

private val DEFAULT_QUICK = listOf("summarize", "pin", "find", "share")
private val DEFAULT_EXTRA = listOf("translate", "desktop", "reader", "history")

private fun quickToolIds(known: Set<String>): List<String> {
    val ids = (if (Prefs.quickTools.isBlank()) DEFAULT_QUICK else Prefs.quickTools.split(',')).filter { it in known }.distinct()
    val size = if (ids.size > 4) 8 else 4
    // A tool that went away (Summarize with AI off) leaves a gap that the next default fills.
    return (ids + (DEFAULT_QUICK + "reader" + DEFAULT_EXTRA + known).filter { it in known && it != ZOOM }).distinct().take(size)
}

/** Picks the tool for one quick tile; a tool already elsewhere in the row trades places with it. */
@Composable
private fun QuickToolDialog(tools: Map<String, QuickTool>, quick: List<String>, slot: Int, onDismiss: () -> Unit) {
    val current = quick[slot]
    fun save(ids: List<String>) { Prefs.quickTools = ids.joinToString(",") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quick tile".t) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                tools.filterKeys { it != ZOOM }.forEach { (id, tool) ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(14.dp)).clickable {
                            val ids = quick.toMutableList()
                            val at = ids.indexOf(id)
                            if (at >= 0) ids[at] = current
                            ids[slot] = id
                            save(ids); onDismiss()
                        }.padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.RadioButton(selected = id == current, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        MIcon(tool.icon.removePrefix("*"), null, Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(tool.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        if (id in quick && id != current) Text("In use".t, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(14.dp)).toggleable(quick.size == 8) { two ->
                        save(if (two) quick + DEFAULT_EXTRA.filter { it !in quick }.plus(tools.keys.filter { it !in quick && it !in DEFAULT_EXTRA && it != ZOOM }).take(4) else quick.take(4))
                        onDismiss()
                    }.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Two rows of tiles".t, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    androidx.compose.material3.Switch(checked = quick.size == 8, onCheckedChange = null)
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Close".t) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { Prefs.quickTools = ""; onDismiss() }) { Text("Reset".t) } },
    )
}
