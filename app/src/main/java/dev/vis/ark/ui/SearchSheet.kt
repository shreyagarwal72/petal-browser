@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)

package dev.vis.ark.ui

import dev.vis.ark.t
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.Build
import android.view.textclassifier.TextClassifier
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.vis.ark.MainActivity
import dev.vis.ark.browser.Browser
import dev.vis.ark.browser.Search
import dev.vis.ark.data.HistoryEntry
import dev.vis.ark.data.HistoryStore
import dev.vis.ark.data.Prefs
import dev.vis.ark.net.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SearchSheetContent(
    activity: MainActivity,
    prefill: String,
    startPrivate: Boolean,
    newTab: Boolean,
    onDone: () -> Unit,
    onBrowse: (String) -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    var value by remember { mutableStateOf(TextFieldValue(prefill, TextRange(0, prefill.length))) }
    var private by remember { mutableStateOf(startPrivate) }
    val focus = remember { FocusRequester() }
    var remote by remember { mutableStateOf(listOf<String>()) }
    var local by remember { mutableStateOf(listOf<HistoryEntry>()) }
    var clip by remember { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    // The tail of the field is a completion Ark added (selected, so the next key replaces it), not typed text.
    var completing by remember { mutableStateOf(false) }
    val typed = if (completing) value.text.substring(0, value.selection.min.coerceIn(0, value.text.length)) else value.text
    val q = typed.trim()
    val pinHosts = remember { Prefs.visiblePins().mapNotNull { runCatching { android.net.Uri.parse(it.url).host?.removePrefix("www.") }.getOrNull() } }

    suspend fun readClip(): String? = runCatching { clipboard.getClipEntry()?.clipData?.getItemAt(0)?.text?.toString() }.getOrNull()
        ?.trim()?.takeIf { it.length < 2000 && Search.isUrlLike(it) }

    LaunchedEffect(Unit) {
        HistoryStore.warmSites()
        delay(60); runCatching { focus.requestFocus() }
        // Android 12+ shows "Ark pasted from your clipboard" whenever the clipboard is read, so only look at
        // the clip's description (Android's own "this is a link" classification) and read the text on tap.
        clip = if (Build.VERSION.SDK_INT >= 31) {
            val d = runCatching { activity.getSystemService(ClipboardManager::class.java)?.primaryClipDescription }.getOrNull()
            val isLink = d != null && d.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) &&
                d.classificationStatus == ClipDescription.CLASSIFICATION_COMPLETE &&
                runCatching { d.getConfidenceScore(TextClassifier.TYPE_URL) }.getOrDefault(0f) >= 0.5f
            if (isLink) "" else null
        } else readClip()
    }
    LaunchedEffect(q) {
        if (q.isEmpty()) { remote = emptyList(); local = emptyList(); return@LaunchedEffect }
        local = withContext(Dispatchers.IO) { runCatching { HistoryStore.search(q, 4) }.getOrDefault(emptyList()) }
        if (Prefs.suggestions && !private) { delay(140); remote = Net.suggestions(q) }
    }

    // Connect to the search engine as soon as the sheet opens, and to a typed address once typing pauses,
    // so the page starts loading the moment Go is pressed.
    LaunchedEffect(q, private, completing) {
        if (private) return@LaunchedEffect
        if (q.isEmpty()) { dev.vis.ark.browser.Engine.warm(Search.searchUrl("")); return@LaunchedEffect }
        // An address Ark finished from history is where this is going: no need to wait for a pause.
        if (completing) { dev.vis.ark.browser.Engine.warm(Search.resolve(value.text)); return@LaunchedEffect }
        delay(250)
        dev.vis.ark.browser.Engine.warm(Search.resolve(q))
    }

    // "Browse for me" next to searches: not for addresses, not in private mode, and only when turned on.
    val canBrowse = !private && !Prefs.aiHidden && Prefs.browseForMe && Prefs.aiSummary != 2
    fun go(text: String) {
        if (text.isBlank()) return
        Browser.open(text, inNewTab = newTab, private = private)
        onDone()
    }

    // ---- Search pill: field · mic · private toggle
    Surface(shape = CircleShape, color = if (private) cs.tertiaryContainer else cs.surfaceContainerHighest, modifier = Modifier.fillMaxWidth().height(76.dp)) {
        Row(Modifier.padding(start = 28.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (value.text.isEmpty()) Text(
                    if (private) "Search privately…".t else "Search…".t,
                    style = MaterialTheme.typography.headlineSmall, color = cs.onSurfaceVariant,
                )
                BasicTextField(
                    value = value,
                    onValueChange = { nv ->
                        // Finish the address from history as it's typed, the way a desktop browser does: the added
                        // part is selected, so typing on replaces it and Backspace removes it. Only when text was
                        // just added at the end, and never while the keyboard is still composing a word.
                        val before = typed
                        val grew = nv.text.length > before.length && nv.text.startsWith(before) && nv.selection.collapsed && nv.selection.end == nv.text.length
                        completing = false
                        value = nv
                        if (grew && nv.composition == null) HistoryStore.complete(nv.text, pinHosts)?.let { full ->
                            value = TextFieldValue(full, TextRange(nv.text.length, full.length))
                            completing = true
                        }
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.headlineSmall.copy(color = cs.onSurface),
                    cursorBrush = SolidColor(cs.primary),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Search, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions(onSearch = { go(value.text) }, onGo = { go(value.text) }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Search or type an address".t },
                )
            }
            if (value.text.isNotEmpty()) IconButton(onClick = { completing = false; value = TextFieldValue("") }) { MIcon(Sym.Close, "Clear".t) }
            IconButton(onClick = { activity.voice { go(it) } }) { MIcon(Sym.Mic, "Voice search".t, Modifier.size(28.dp), tint = cs.onSurfaceVariant) }
            androidx.compose.material3.IconToggleButton(checked = private, onCheckedChange = { private = it }) {
                MIcon(Sym.VisibilityOff, "Private".t, Modifier.size(26.dp), tint = if (private) cs.onTertiaryContainer else cs.onSurfaceVariant)
            }
        }
    }

    if (q.isEmpty()) {
        if (clip != null) {
            Spacer(Modifier.height(12.dp))
            // On Android 12+ the link itself is only read (with the system's paste notice) once it's tapped.
            SuggestionRow(Sym.ContentPaste, "Open copied link".t, clip?.takeIf { it.isNotEmpty() }, onClick = {
                val known = clip.orEmpty()
                if (known.isNotEmpty()) go(known) else scope.launch { readClip()?.let { go(it) } ?: run { clip = null } }
            })
        }
        Text("Pinned".t, style = MaterialTheme.typography.titleMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp, top = 26.dp, bottom = 14.dp))
        if (Prefs.visiblePins().isEmpty()) {
            Text("Pin sites from the menu to see them here.".t, color = cs.onSurfaceVariant, modifier = Modifier.padding(6.dp))
        } else LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(end = 8.dp)) {
            items(Prefs.visiblePins(), key = { it.url }) { pin ->
                val host = android.net.Uri.parse(pin.url).host?.removePrefix("www.") ?: pin.url
                Surface(
                    shape = RoundedCornerShape(20.dp), color = cs.surfaceContainerHighest,
                    modifier = Modifier.size(width = 136.dp, height = 84.dp).combinedClickable(
                        onClick = { go(pin.url) },
                        onLongClick = { Prefs.removePin(pin); Browser.host?.snack("Unpinned %s".t(pin.title)) },
                    ),
                ) {
                    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.SpaceBetween) {
                        Favicon(Net.faviconFor(host), host, 28.dp, container = cs.surfaceContainerLow)
                        Text(pin.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
    } else {
        Spacer(Modifier.height(10.dp))
        val openTabs = Browser.tabs.filter { (it.title.contains(q, true) || it.url.contains(q, true)) && it.id != Browser.currentId && it.private == private }.take(3)
        val marks = remember(q) { dev.vis.ark.data.Saved.search(q, 3) }
        LazyColumn(Modifier.heightIn(max = 380.dp)) {
            if (completing) item {
                SuggestionRow(Sym.Public, Search.resolve(value.text), "Go to site".t, onClick = { go(value.text) })
            } else if (Search.isUrlLike(q)) item {
                SuggestionRow(Sym.Public, Search.resolve(q), "Go to site".t, onClick = { go(q) })
            }
            // Also while a word is being finished to a site from history ("weather" → weather.com): the
            // typed part may well be a question, and hiding the button then made it vanish most of the time.
            if (canBrowse && !Search.isUrlLike(q)) item(key = "browse") {
                SuggestionRow(Sym.Bolt, "Browse for me".t, "Reads the top results and answers “%s”".t(q), onClick = { onBrowse(q) })
            }
            items(openTabs, key = { "t" + it.id }) { t ->
                SuggestionRow(Sym.Tab, t.displayTitle, "Switch to tab · %s".t(t.host), onClick = { Browser.select(t); onDone() })
            }
            items(marks, key = { "b" + it.url }) { b ->
                SuggestionRow(Sym.Bookmark, b.title, b.url, onClick = { go(b.url) })
            }
            items(local.filter { h -> marks.none { it.url == h.url } }, key = { "h" + it.url }) { h ->
                SuggestionRow(Sym.History, h.title.ifBlank { h.url }, h.url, onClick = { go(h.url) })
            }
            items(remote, key = { "s$it" }) { s ->
                SuggestionRow(Sym.Search, s, null, onClick = { go(s) }, onFill = { completing = false; value = TextFieldValue("$s ", TextRange(s.length + 1)) },
                    onBrowse = if (canBrowse) ({ onBrowse(s) }) else null)
            }
            if (remote.isEmpty() && !Search.isUrlLike(q)) item {
                SuggestionRow(Sym.Search, q, "Search with %s".t(Search.engine.name), onClick = { go(q) })
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SuggestionRow(icon: String, title: String, subtitle: String?, onClick: () -> Unit, onFill: (() -> Unit)? = null, onBrowse: (() -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip24().clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).background(cs.surfaceContainerHigh, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            MIcon(icon, null, tint = cs.onSurfaceVariant)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onBrowse != null) Surface(onClick = onBrowse, shape = CircleShape, color = cs.primaryContainer, modifier = Modifier.padding(start = 6.dp)) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                MIcon(Sym.Bolt, null, Modifier.size(16.dp), tint = cs.onPrimaryContainer)
                Spacer(Modifier.width(4.dp))
                Text("Browse".t, style = MaterialTheme.typography.labelLarge, color = cs.onPrimaryContainer)
            }
        }
        if (onFill != null) IconButton(onClick = onFill) { MIcon(Sym.NorthWest, "Fill".t, tint = cs.onSurfaceVariant) }
        else MIcon(Sym.ArrowForward, null, Modifier.padding(end = 10.dp).size(20.dp), tint = cs.onSurfaceVariant)
    }
}

private fun Modifier.clip24() = this.then(Modifier.clip(RoundedCornerShape(28.dp)))
