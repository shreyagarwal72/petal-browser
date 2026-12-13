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

enum class MenuAction { EditUrl, Summarize, Find, Translate, SiteSettings, History, Downloads, Extensions, Settings, PrivateTab, HomeScreen, Pdf, Print, Reader, Hide, Duplicate, Reopen }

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
        val pinned = tab != null && Prefs.isPinned(tab.url)
        val tools = linkedMapOf(
            "summarize" to QuickTool(Sym.FormatListBulleted, "Summarize".t) { onAction(MenuAction.Summarize) },
            "pin" to QuickTool(if (pinned) "*" + Sym.PushPin else Sym.PushPin, if (pinned) "Unpin".t else "Pin".t, pinned) {
                tab?.let { t ->
                    val now = Prefs.togglePin(t.url, t.displayTitle)
                    Browser.host?.snack(if (now) "Pinned %s".t(t.host) else "Unpinned %s".t(t.host))
                }
            },
            "find" to QuickTool(Sym.FindInPage, "Find".t) { onAction(MenuAction.Find) },
            "share" to QuickTool(Sym.Share, "Share".t) { tab?.let { Browser.host?.share(it.title, it.url) } },
            "translate" to QuickTool(Sym.Translate, "Translate".t) { onAction(MenuAction.Translate) },
            "desktop" to QuickTool(if (tab?.desktop == true) "*" + Sym.DesktopWindows else Sym.DesktopWindows, "Desktop".t, tab?.desktop == true) { tab?.let { Browser.setDesktop(it, !it.desktop) } },
            "reader" to QuickTool(if (tab?.reader == true) "*" + Sym.Description else Sym.Description, "Reader".t, tab?.reader == true) { onAction(MenuAction.Reader) },
            "history" to QuickTool(Sym.History, "History".t) { onAction(MenuAction.History) },
            "downloads" to QuickTool(Sym.Download, "Downloads".t) { onAction(MenuAction.Downloads) },
            "addons" to QuickTool(Sym.Extension, "Add-ons".t) { onAction(MenuAction.Extensions) },
            "settings" to QuickTool(Sym.Settings, "Settings".t) { onAction(MenuAction.Settings) },
            "site" to QuickTool(Sym.Settings, "Site Settings".t) { onAction(MenuAction.SiteSettings) },
            "private" to QuickTool(Sym.VisibilityOff, "Private".t) { onAction(MenuAction.PrivateTab) },
            "home" to QuickTool(Sym.AddToHomeScreen, "Home".t) { onAction(MenuAction.HomeScreen) },
            "pdf" to QuickTool(Sym.PictureAsPdf, "PDF") { onAction(MenuAction.Pdf) },
            "print" to QuickTool(Sym.Print, "Print".t) { onAction(MenuAction.Print) },
            "hide" to QuickTool(Sym.Block, "Hide".t) { onAction(MenuAction.Hide) },
            "duplicate" to QuickTool(Sym.ContentCopy, "Duplicate".t) { onAction(MenuAction.Duplicate) },
            "reopen" to QuickTool(Sym.History, "Reopen".t) { onAction(MenuAction.Reopen) },
        )
        val quick = quickToolIds(tools.keys)
        var editing by remember { mutableIntStateOf(-1) }
        quick.chunked(4).forEachIndexed { r, ids ->
            if (r > 0) Spacer(Modifier.height(2.dp))
            ConnectedRow(
                ids.map { id -> tools.getValue(id).let { Triple(it.icon, it.label, it.run) } },
                selected = { tools.getValue(ids[it]).on }, height = 84.dp, iconSize = 26.dp,
                topRow = r == 0, bottomRow = r == quick.size / 4 - 1,
                onLongClick = { editing = r * 4 + it },
            )
        }
        if (editing >= 0) QuickToolDialog(tools, quick, editing, onDismiss = { editing = -1 })

        Spacer(Modifier.height(6.dp))

        // ---- List rows
        val tr = tab?.translation
        val translateSub = when {
            tab?.translating == true -> "Translating…".t
            tr?.requestedTranslationPair != null -> "Translated to %s".t(tr.requestedTranslationPair!!.toLanguage)
            tr?.detectedLanguages?.docLangTag != null -> "Page language: %s".t(tr.detectedLanguages!!.docLangTag)
            tab?.offerTranslate == true -> "Available for this page".t
            else -> null
        }
        MenuRow(Sym.Translate, "Translate".t, translateSub, onClick = { onAction(MenuAction.Translate) })
        MenuRow(Sym.ZoomOutMap, "Zoom".t, "${((tab?.zoom ?: 1f) * 100).toInt()}%", onClick = null) {
            IconButton(onClick = { tab?.let { Browser.setZoom(it, it.zoom + 0.1f) } }, enabled = tab != null) { MIcon(Sym.Add, "Zoom in".t, Modifier.size(26.dp)) }
            Spacer(Modifier.width(4.dp))
            IconButton(onClick = { tab?.let { Browser.setZoom(it, it.zoom - 0.1f) } }, enabled = tab != null) { MIcon(Sym.Remove, "Zoom out".t, Modifier.size(26.dp)) }
        }
        MenuRow(Sym.DesktopWindows, "Desktop Site".t, null, onClick = { tab?.let { Browser.setDesktop(it, !it.desktop) } }, checked = tab?.desktop == true, enabled = tab != null) {
            Checkbox(checked = tab?.desktop == true, onCheckedChange = null, enabled = tab != null)
        }
        MenuRow(Sym.Settings, "Site Settings".t, tab?.let { t ->
            buildString {
                append(if (t.isSecure) "Secure".t else "Not secure".t)
                if (t.blockedCount > 0) append(" · %s trackers blocked".t(t.blockedCount))
            }
        }, onClick = { onAction(MenuAction.SiteSettings) })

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

        // ---- Extra tools: one 2x4 connected grid (outer corners round, the rows meet tight)
        ConnectedRow(
            listOf(
                Triple(Sym.History, "History".t) { onAction(MenuAction.History) },
                Triple(Sym.Download, "Downloads".t) { onAction(MenuAction.Downloads) },
                Triple(Sym.Extension, "Add-ons".t) { onAction(MenuAction.Extensions) },
                Triple(Sym.Settings, "Settings".t) { onAction(MenuAction.Settings) },
            ), height = 70.dp, iconSize = 24.dp, container = cs.surfaceContainerHigh, bottomRow = false,
        )
        Spacer(Modifier.height(2.dp))
        ConnectedRow(
            listOf(
                Triple(Sym.VisibilityOff, "Private".t) { onAction(MenuAction.PrivateTab) },
                if (tab != null && dev.vis.ark.browser.WebApps.installable(tab)) Triple(Sym.InstallMobile, "Install".t) { onAction(MenuAction.HomeScreen) }
                else Triple(Sym.AddToHomeScreen, "Home".t) { onAction(MenuAction.HomeScreen) },
                Triple(Sym.PictureAsPdf, "PDF") { onAction(MenuAction.Pdf) },
                Triple(Sym.Print, "Print".t) { onAction(MenuAction.Print) },
            ), height = 70.dp, iconSize = 24.dp, container = cs.surfaceContainerHigh, topRow = false, bottomRow = false,
        )
        Spacer(Modifier.height(2.dp))
        ConnectedRow(
            listOf(
                Triple(if (tab?.reader == true) "*" + Sym.Description else Sym.Description, "Reader".t) { onAction(MenuAction.Reader) },
                Triple(Sym.Block, "Hide".t) { onAction(MenuAction.Hide) },
                Triple(Sym.ContentCopy, "Duplicate".t) { onAction(MenuAction.Duplicate) },
                Triple(Sym.History, "Reopen".t) { onAction(MenuAction.Reopen) },
            ),
            selected = { it == 0 && tab?.reader == true }, height = 70.dp, iconSize = 24.dp, container = cs.surfaceContainerHigh, topRow = false,
        )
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

private class QuickTool(val icon: String, val label: String, val on: Boolean = false, val run: () -> Unit)

private val DEFAULT_QUICK = listOf("summarize", "pin", "find", "share")
private val DEFAULT_EXTRA = listOf("translate", "desktop", "reader", "history")

private fun quickToolIds(known: Set<String>): List<String> {
    val ids = Prefs.quickTools.split(',').filter { it in known }.distinct()
    return if (ids.size == 4 || ids.size == 8) ids else DEFAULT_QUICK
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
                tools.forEach { (id, tool) ->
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
                        save(if (two) quick + DEFAULT_EXTRA.filter { it !in quick }.plus(tools.keys.filter { it !in quick && it !in DEFAULT_EXTRA }).take(4) else quick.take(4))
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
