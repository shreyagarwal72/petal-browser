@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.vis.ark.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.vis.ark.MainActivity
import dev.vis.ark.browser.Browser
import dev.vis.ark.browser.Tab
import dev.vis.ark.data.Prefs
import dev.vis.ark.data.Saved
import dev.vis.ark.net.Net
import dev.vis.ark.t

/** Menu › Add to…: bookmarks, the reading list, and whichever other ways of keeping a page have no button of their own in the menu. */
@Composable
fun AddToContent(tab: Tab, onHome: () -> Unit, onPdf: () -> Unit, onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val mark = Saved.find(tab.url, false)
    val later = Saved.find(tab.url, true)
    var filing by remember { mutableStateOf(false) }
    val extra = listOf("pin", "home", "pdf").filterNot { MenuLayout.shows(it) }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Text("Add to…".t, style = MaterialTheme.typography.headlineSmall)
        Text(tab.displayTitle, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))

        @Composable
        fun line(icon: String, title: String, sub: String?, at: Int, on: Boolean = false, trailing: @Composable () -> Unit = {}, click: () -> Unit) {
            Surface(onClick = click, shape = segmentShape(at, 2 + extra.size), color = if (on) cs.primaryContainer else cs.surfaceContainerHighest, modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
                Row(Modifier.heightIn(min = 64.dp).padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    MIcon(icon, null, tint = cs.primary)
                    Spacer(Modifier.width(18.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleMedium)
                        if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    trailing()
                    if (on) MIcon(Sym.Check, "Saved".t, Modifier.padding(horizontal = 8.dp), tint = cs.primary)
                }
            }
        }
        line(
            Sym.Bookmark, "Bookmarks".t, mark?.folder?.ifEmpty { null }, 0, on = mark != null,
            trailing = { if (mark != null) TextButton(onClick = { filing = true }) { Text("Folder".t) } },
        ) { Saved.toggle(tab.url, tab.displayTitle, false) }
        line(Sym.Schedule, "Reading list".t, "For later".t, 1, on = later != null) { Saved.toggle(tab.url, tab.displayTitle, true) }
        extra.forEachIndexed { i, id ->
            when (id) {
                "pin" -> line(Sym.PushPin, "Pinned sites".t, "On the home screen and in Search".t, 2 + i, on = Prefs.isPinned(tab.url)) { Prefs.togglePin(tab.url, tab.displayTitle) }
                "home" -> line(Sym.AddToHomeScreen, "Phone's home screen".t, null, 2 + i) { onHome() }
                else -> line(Sym.PictureAsPdf, "PDF file".t, "To read offline".t, 2 + i) { onPdf() }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) { TextButton(onClick = onDone) { Text("Done".t) } }
    }
    if (filing && mark != null) EditBookmarkDialog(mark) { filing = false }
}

/** Name and folder of a bookmark (a reading list entry only has a name). */
@Composable
private fun EditBookmarkDialog(item: Saved.Item, onDone: () -> Unit) {
    var title by remember { mutableStateOf(item.title) }
    var folder by remember { mutableStateOf(item.folder) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Edit".t) },
        text = {
            Column {
                OutlinedTextField(title, { title = it }, label = { Text("Name".t) }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                if (!item.reading) {
                    OutlinedTextField(folder, { folder = it }, label = { Text("Folder".t) }, placeholder = { Text("No folder".t) }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    Column(Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState()).padding(top = 6.dp)) {
                        Saved.folders().forEach { f ->
                            Row(Modifier.fillMaxWidth().clip(CircleShape).clickable { folder = f }.heightIn(min = 48.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                MIcon(Sym.FolderOpen, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Text(f, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (f == folder) MIcon(Sym.Check, "Selected".t)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { Saved.update(item, item.copy(title = title.trim().ifBlank { item.url }, folder = folder.trim())); onDone() }) { Text("Save".t) } },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel".t) } },
    )
}

/** Bookmarks (by folder) and the reading list (unread first), with import and export of a bookmarks file. */
@Composable
fun SavedScreen(activity: MainActivity, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var reading by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<Saved.Item?>(null) }
    Saved.load()
    val shown = Saved.list.filter { it.reading == reading && (query.isBlank() || it.title.contains(query.trim(), true) || it.url.contains(query.trim(), true) || it.folder.contains(query.trim(), true)) }
    FullScreen("Saved".t, onBack, actions = {
        TextButton(onClick = {
            activity.openBackup { bytes ->
                if (bytes == null) return@openBackup
                val found = Saved.parse(String(bytes, Charsets.UTF_8))
                if (found.isEmpty()) Browser.host?.snack("There are no bookmarks in that file".t)
                else Browser.host?.snack("%s bookmarks added".t(Saved.import(found)))
            }
        }) { Text("Import".t) }
        TextButton(enabled = Saved.list.any { !it.reading }, onClick = {
            activity.saveTextFile("Ark bookmarks.html", "text/html", Saved.html(Saved.list.filter { !it.reading }), "Bookmarks exported".t)
        }) { Text("Export".t) }
    }) {
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp), modifier = Modifier.navigationBarsPadding()) {
            item(key = "kind") {
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                    ToggleButton(!reading, { reading = false }, shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(), modifier = Modifier.weight(1f)) { Text("Bookmarks".t, maxLines = 1) }
                    ToggleButton(reading, { reading = true }, shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(), modifier = Modifier.weight(1f)) { Text("Reading list".t, maxLines = 1) }
                }
            }
            item(key = "search") {
                OutlinedTextField(
                    query, { query = it }, placeholder = { Text("Search".t) }, singleLine = true, shape = CircleShape,
                    leadingIcon = { MIcon(Sym.Search, null) }, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
            }
            val groups = if (reading) shown.groupBy { if (it.read) "Read".t else "Unread".t }.toList().sortedBy { it.second.first().read }
                else shown.groupBy { it.folder }.toList().sortedBy { it.first.lowercase() }
            groups.forEach { (name, list) ->
                if (name.isNotEmpty()) item(key = "g$name") { SectionLabel(name) }
                itemsIndexed(list, key = { i, s -> "$name|$i|${s.url}" }) { i, s ->
                    val host = android.net.Uri.parse(s.url).host?.removePrefix("www.") ?: ""
                    Surface(
                        onClick = { if (s.reading && !s.read) Saved.update(s, s.copy(read = true)); Browser.newTab(s.url); onBack() },
                        shape = segmentShape(i, list.size), color = cs.surfaceContainerLow, modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                    ) {
                        Row(Modifier.heightIn(min = 72.dp).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Favicon(Net.faviconFor(host), host, 40.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(s.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(host, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (s.reading) IconButton(onClick = { Saved.update(s, s.copy(read = !s.read)) }) { MIcon(if (s.read) Sym.Refresh else Sym.Check, if (s.read) "Mark as unread".t else "Mark as read".t, tint = cs.onSurfaceVariant) }
                            else IconButton(onClick = { editing = s }) { MIcon(Sym.Edit, "Edit".t, tint = cs.onSurfaceVariant) }
                            IconButton(onClick = { Saved.remove(s); Browser.host?.snack("Removed %s".t(s.title.take(32)), "Undo".t) { Saved.restore(s) } }) { MIcon(Sym.Delete, "Delete".t, tint = cs.onSurfaceVariant) }
                        }
                    }
                }
            }
            if (shown.isEmpty()) item(key = "none") {
                Text(
                    if (query.isNotBlank()) "Nothing found.".t else if (reading) "Pages you add to your reading list show up here.".t else "Pages you bookmark show up here. Use Add to… in the menu, or import a bookmarks file from another browser.".t,
                    color = cs.onSurfaceVariant, modifier = Modifier.padding(16.dp),
                )
            }
            item(key = "end") { Spacer(Modifier.height(8.dp)) }
        }
    }
    editing?.let { s -> EditBookmarkDialog(s) { editing = null } }
}
