@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.vis.ark.ui

import dev.vis.ark.t
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.offset
import dev.vis.ark.browser.Browser
import dev.vis.ark.browser.Tab
import androidx.compose.foundation.lazy.items as rowItems
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.combinedClickable
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue
import kotlin.math.roundToInt

@Composable
fun TabSwitcher(onClose: () -> Unit, onNewTab: (Boolean) -> Unit, onSettings: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var privateMode by rememberSaveable { mutableStateOf(Browser.current?.private == true) }
    val screenW = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    // Remembered between visits; until the user picks one, tablets get the grid and phones the cards.
    val view = dev.vis.ark.data.Prefs.tabView.let { if (it in 1..3) it else if (screenW >= 600) 2 else 1 }
    val byList = view == 3
    val grid = view != 1
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val needle = query.trim()
    dev.vis.ark.data.Spaces.load()
    var editing by remember { mutableStateOf<dev.vis.ark.data.Spaces.Space?>(null) }
    var creating by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf<Tab?>(null) }
    var held by remember { mutableStateOf<Tab?>(null) }
    var viewMenu by remember { mutableStateOf(false) }
    val list = Browser.visibleTabs(privateMode).filter { !searching || needle.isEmpty() || it.title.contains(needle, true) || it.url.contains(needle, true) }

    // Tabs / Private, search and spaces: at the top, or (a setting) at the bottom, above the new-tab button.
    val bottom = dev.vis.ark.data.Prefs.switcherBottom
    val controls: @Composable () -> Unit = {
        // Header: Tabs / Private toggle group
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
                val normalCount = Browser.tabs.count { !it.private }
                val privCount = Browser.tabs.count { it.private }
                ToggleButton(checked = !privateMode, onCheckedChange = { privateMode = false }, shapes = androidx.compose.material3.ButtonGroupDefaults.connectedLeadingButtonShapes()) {
                    Text("Tabs · %s".t(normalCount))
                }
                ToggleButton(checked = privateMode, onCheckedChange = { privateMode = true }, shapes = androidx.compose.material3.ButtonGroupDefaults.connectedTrailingButtonShapes()) {
                    Text("Private · %s".t(privCount))
                }
            }
            // Reopen the tab closed last (the full list is in History).
            if (!privateMode && Browser.closed.isNotEmpty()) IconButton(onClick = { Browser.reopenLast(); onClose() }) { MIcon(Sym.History, "Reopen closed tab".t) }
            IconButton(onClick = { searching = !searching; if (!searching) query = "" }) { MIcon(if (searching) Sym.Close else Sym.Search, if (searching) "Stop searching tabs".t else "Search tabs".t) }
            IconButton(onClick = onSettings) { MIcon(Sym.Settings, "Settings".t) }
        }
        if (searching) {
            val focus = remember { androidx.compose.ui.focus.FocusRequester() }
            androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            androidx.compose.material3.OutlinedTextField(
                query, { query = it }, placeholder = { Text("Search open tabs".t) }, singleLine = true, shape = CircleShape,
                leadingIcon = { MIcon(Sym.Search, null) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp).focusRequester(focus),
            )
        }

        if (!privateMode) SpacesRow(onCreate = { creating = true }, onEdit = { editing = it })
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(cs.surface)
            .background(
                Brush.verticalGradient(
                    listOf(
                        if (privateMode) cs.tertiaryContainer else cs.primaryContainer.copy(alpha = 0.55f),
                        cs.surface,
                        if (privateMode) cs.tertiaryContainer.copy(alpha = 0.6f) else cs.secondaryContainer.copy(alpha = 0.5f),
                    )
                )
            )
            .clickable(interactionSource = null, indication = null) {}
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().then(if (bottom && searching) Modifier.imePadding() else Modifier)) {
            if (!bottom) controls()

            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (list.isEmpty()) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.size(140.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(cs.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) { MIcon(Sym.Add, null, Modifier.size(56.dp), tint = cs.onPrimaryContainer) }
                        Spacer(Modifier.height(20.dp))
                        val nothingFound = searching && needle.isNotEmpty()
                        Text(if (nothingFound) "No tab matches".t else if (privateMode) "No private tabs".t else "No open tabs".t, style = MaterialTheme.typography.headlineSmall)
                        Text(if (nothingFound) "Try a word from its title or address".t else "Tap + to start browsing".t, color = cs.onSurfaceVariant)
                    }
                } else if (grid || searching) {
                    // One site's tabs together, each group under its name.
                    val groups = if (dev.vis.ark.data.Prefs.tabGroups) list.groupBy { siteName(it) }.toList().sortedByDescending { it.second.size > 1 } else listOf("" to list)
                    LazyVerticalGrid(
                        if (byList) GridCells.Adaptive(320.dp) else GridCells.Adaptive(160.dp), modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(if (byList) 4.dp else 16.dp),
                    ) {
                        groups.forEach { (site, tabs) ->
                            if (site.isNotEmpty()) item(key = "g$site", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                                Row(Modifier.padding(start = 4.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("$site · ${tabs.size}", style = MaterialTheme.typography.titleSmall, color = cs.primary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                }
                            }
                            items(tabs, key = { it.id }) { t ->
                                val open = { Browser.select(t); onClose() }
                                val flip = { privateMode = !privateMode }
                                if (byList) TabRow(t, open, { Browser.close(t) }, onHold = { held = t }, onFlip = flip)
                                else TabCard(t, compact = true, onOpen = open, onCloseTab = { Browser.close(t) }, onSpace = { moving = t }, onHold = { held = t }, onFlip = flip)
                            }
                        }
                    }
                } else {
                    val start = list.indexOfFirst { it.id == Browser.currentId }.coerceAtLeast(0)
                    val pager = rememberPagerState(initialPage = start) { list.size }
                    HorizontalPager(
                        state = pager,
                        contentPadding = PaddingValues(horizontal = maxOf(64, (screenW - 480) / 2).dp),
                        pageSpacing = 14.dp,
                        modifier = Modifier.fillMaxSize(),
                        key = { list[it].id },
                        // A quick fling travels through many tabs instead of stopping at the next one.
                        flingBehavior = androidx.compose.foundation.pager.PagerDefaults.flingBehavior(
                            pager, pagerSnapDistance = androidx.compose.foundation.pager.PagerSnapDistance.atMost(20),
                        ),
                    ) { page ->
                        val t = list[page]
                        Box(
                            // The swipe position is read in the layer, not in composition: swiping only redraws the
                            // cards instead of recomposing every one of them on every frame.
                            Modifier.fillMaxSize().graphicsLayer {
                                val offset = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)
                                val s = 1f - 0.08f * offset
                                scaleX = s; scaleY = s; alpha = 1f - 0.35f * offset
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            TabCard(t, compact = false, onOpen = { Browser.select(t); onClose() }, onCloseTab = { Browser.close(t) }, onSpace = { moving = t }, onHold = { held = t })
                        }
                    }
                }
            }

            if (bottom) controls()

            // Bottom bar: view mode · new tab · clear all (Arc's switcher layout)
            Row(
                Modifier.fillMaxWidth().height(84.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    IconButton(onClick = { viewMenu = true }, modifier = Modifier.size(56.dp)) {
                        MIcon(when (view) { 1 -> Sym.ViewCarousel; 2 -> Sym.GridView; else -> Sym.ViewList }, "How tabs are shown".t, Modifier.size(28.dp))
                    }
                    androidx.compose.material3.DropdownMenu(viewMenu, { viewMenu = false }, shape = RoundedCornerShape(rd(20.dp))) {
                        listOf(Triple(1, Sym.ViewCarousel, "Cards".t), Triple(2, Sym.GridView, "Grid".t), Triple(3, Sym.ViewList, "List".t)).forEach { (id, icon, name) ->
                            androidx.compose.material3.DropdownMenuItem(
                                { Text(name) }, { dev.vis.ark.data.Prefs.tabView = id; viewMenu = false }, leadingIcon = { MIcon(icon, null) },
                                trailingIcon = if (view == id) ({ MIcon(Sym.Check, "Selected".t) }) else null,
                            )
                        }
                        val together = dev.vis.ark.data.Prefs.tabGroups
                        androidx.compose.material3.DropdownMenuItem(
                            { Text("Group by site".t) },
                            {
                                dev.vis.ark.data.Prefs.tabGroups = !together
                                // Cards are one long row, with no place for groups.
                                if (!together && !grid) dev.vis.ark.data.Prefs.tabView = 2
                                viewMenu = false
                            },
                            leadingIcon = { MIcon(Sym.Public, null) }, trailingIcon = if (together && grid) ({ MIcon(Sym.Check, "Selected".t) }) else null,
                        )
                    }
                }
                Surface(onClick = { onNewTab(privateMode) }, shape = CircleShape, color = cs.surfaceContainerHighest, modifier = Modifier.width(118.dp).height(58.dp)) {
                    Box(contentAlignment = Alignment.Center) { MIcon(Sym.Add, "New tab".t, Modifier.size(30.dp)) }
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    androidx.compose.material3.TextButton(
                        // What's on screen, and nothing else: not the tabs of other spaces, and not the pinned ones.
                        enabled = list.any { !it.pinned },
                        onClick = { Browser.closeMany(list.filter { !it.pinned }) },
                    ) { Text("Clear".t, style = MaterialTheme.typography.titleMedium) }
                }
            }
        }
    }
    if (creating) SpaceDialog(null) { creating = false }
    editing?.let { sp -> SpaceDialog(sp) { editing = null } }
    moving?.let { t -> MoveToSpaceDialog(t) { moving = null } }
    held?.let { t -> TabActions(t, list, onMove = { moving = t }) { held = null } }
}

/** "All" plus each space, and + while there's room for another. Hold a space to edit it. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SpacesRow(onCreate: () -> Unit, onEdit: (dev.vis.ark.data.Spaces.Space) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val spaces = dev.vis.ark.data.Spaces.list
    androidx.compose.foundation.lazy.LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
    ) {
        if (spaces.isNotEmpty()) item {
            val sel = dev.vis.ark.data.Prefs.space == 0
            Surface(onClick = { dev.vis.ark.data.Prefs.space = 0 }, shape = CircleShape, color = if (sel) cs.inverseSurface else cs.surfaceContainerHigh) {
                Text("All".t, color = if (sel) cs.inverseOnSurface else cs.onSurface, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            }
        }
        rowItems(spaces, key = { it.id }) { sp ->
            val sel = dev.vis.ark.data.Prefs.space == sp.id
            val c = androidx.compose.ui.graphics.Color(sp.color)
            val on = if (c.luminance() > 0.5f) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White
            Row(
                Modifier.clip(CircleShape).background(if (sel) c else c.copy(alpha = 0.22f))
                    .combinedClickable(onClick = { dev.vis.ark.data.Prefs.space = sp.id }, onLongClick = { onEdit(sp) }, onLongClickLabel = "Edit space".t)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (sp.emoji.isNotBlank()) { Text(sp.emoji); Spacer(Modifier.width(6.dp)) }
                Text(sp.name, color = if (sel) on else cs.onSurface, style = MaterialTheme.typography.labelLarge)
            }
        }
        if (spaces.size < dev.vis.ark.data.Spaces.MAX) item {
            Surface(onClick = onCreate, shape = CircleShape, color = cs.surfaceContainerHigh) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    MIcon(Sym.Add, null, Modifier.size(18.dp))
                    if (spaces.isEmpty()) { Spacer(Modifier.width(6.dp)); Text("New space".t, style = MaterialTheme.typography.labelLarge) }
                }
            }
        }
    }
}

private val SPACE_COLORS = listOf(0xFF8E3F63, 0xFF3F6FD8, 0xFF00897B, 0xFF43A047, 0xFFF9A825, 0xFFEF6C00, 0xFFE53935, 0xFF8E24AA).map { it.toInt() }

/** New space ([sp] null) or edit one: a name, an emoji from the phone's own keyboard, a colour. */
@Composable
private fun SpaceDialog(sp: dev.vis.ark.data.Spaces.Space?, onDone: () -> Unit) {
    var name by remember { mutableStateOf(sp?.name ?: "") }
    var emoji by remember { mutableStateOf(sp?.emoji ?: "") }
    var color by remember { mutableStateOf(sp?.color ?: SPACE_COLORS[(dev.vis.ark.data.Spaces.list.size + 1) % SPACE_COLORS.size]) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDone,
        title = { Text(if (sp == null) "New space".t else "Edit space".t) },
        text = {
            Column {
                androidx.compose.material3.OutlinedTextField(name, { name = it.take(24) }, singleLine = true, shape = RoundedCornerShape(16.dp), label = { Text("Name".t) }, placeholder = { Text("Work, Shopping, Trip…".t) }, modifier = Modifier.fillMaxWidth())
                androidx.compose.material3.OutlinedTextField(
                    emoji, { v -> emoji = v.trim().let { t -> java.text.BreakIterator.getCharacterInstance().let { b -> b.setText(t); val end = b.next(); if (end > 0) t.substring(0, end) else "" } } },
                    singleLine = true, shape = RoundedCornerShape(16.dp), label = { Text("Emoji (optional)".t) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 14.dp)) {
                    rowItems(SPACE_COLORS) { c ->
                        Box(
                            Modifier.size(36.dp).clip(if (c == color) MaterialShapes.Cookie9Sided.toShape() else CircleShape).background(androidx.compose.ui.graphics.Color(c))
                                .clickable { color = c },
                            contentAlignment = Alignment.Center,
                        ) { if (c == color) MIcon(Sym.Check, "Selected".t, Modifier.size(18.dp), tint = androidx.compose.ui.graphics.Color.White) }
                    }
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(enabled = name.isNotBlank(), onClick = {
                if (sp == null) dev.vis.ark.data.Spaces.add(name, color, emoji)?.let { dev.vis.ark.data.Prefs.space = it.id }
                else dev.vis.ark.data.Spaces.update(sp.copy(name = name.trim(), color = color, emoji = emoji))
                onDone()
            }) { Text(if (sp == null) "Create".t else "Save".t) }
        },
        dismissButton = {
            if (sp != null) androidx.compose.material3.TextButton(onClick = { dev.vis.ark.data.Spaces.delete(sp.id); onDone() }) { Text("Delete".t, color = MaterialTheme.colorScheme.error) }
            else androidx.compose.material3.TextButton(onClick = onDone) { Text("Cancel".t) }
        },
    )
}

@Composable
private fun MoveToSpaceDialog(t: Tab, onDone: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Move to space".t) },
        text = {
            Column {
                (listOf<dev.vis.ark.data.Spaces.Space?>(null) + dev.vis.ark.data.Spaces.list).forEach { sp ->
                    Row(
                        Modifier.fillMaxWidth().clip(CircleShape).clickable { t.space = sp?.id ?: 0; Browser.save(); onDone() }.padding(horizontal = 8.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(14.dp).clip(CircleShape).background(sp?.let { androidx.compose.ui.graphics.Color(it.color) } ?: MaterialTheme.colorScheme.outlineVariant))
                        Spacer(Modifier.width(12.dp))
                        Text((sp?.emoji?.let { "$it " } ?: "") + (sp?.name ?: "No space".t), Modifier.weight(1f))
                        if ((sp?.id ?: 0) == t.space) MIcon(Sym.Check, "Current".t)
                    }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDone) { Text("Cancel".t) } },
    )
}

@Composable
private fun TabCard(t: Tab, compact: Boolean, onOpen: () -> Unit, onCloseTab: () -> Unit, onSpace: () -> Unit = {}, onHold: () -> Unit = {}, onFlip: () -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    val drag = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val motion = MaterialTheme.motionScheme
    Column(
        Modifier
            // Cards are swiped up to close; in the grid, which scrolls up and down, tabs are swiped sideways instead.
            .offset { if (compact) IntOffset(drag.value.roundToInt(), 0) else IntOffset(0, drag.value.roundToInt()) }
            .graphicsLayer { alpha = 1f - ((if (compact) drag.value.absoluteValue else -drag.value) / 900f).coerceIn(0f, 0.8f) }
            .pointerInput(t.id, compact) {
                if (compact) detectHorizontalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (drag.value.absoluteValue > 200f && dev.vis.ark.data.Prefs.tabSwipe == 1) { onFlip(); drag.animateTo(0f, motion.defaultSpatialSpec()) }
                            else if (drag.value.absoluteValue > 200f) { drag.animateTo(2200f * kotlin.math.sign(drag.value), motion.fastSpatialSpec()); onCloseTab() }
                            else drag.animateTo(0f, motion.defaultSpatialSpec())
                        }
                    },
                ) { change, dx -> change.consume(); scope.launch { drag.snapTo(drag.value + dx) } }
                else detectVerticalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (drag.value < -260f) { drag.animateTo(-2200f, motion.fastSpatialSpec()); onCloseTab() }
                            else drag.animateTo(0f, motion.defaultSpatialSpec())
                        }
                    },
                ) { change, dy -> change.consume(); scope.launch { drag.snapTo((drag.value + dy).coerceAtMost(40f)) } }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().padding(bottom = if (compact) 0.dp else 12.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Favicon(t.favicon, t.host, if (compact) 22.dp else 30.dp, container = cs.surfaceContainerHigh)
            Spacer(Modifier.width(10.dp))
            Text(
                t.displayTitle, style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleLarge,
                color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            if (t.pinned) MIcon(Sym.PushPin, "Pinned".t, Modifier.padding(horizontal = 4.dp).size(if (compact) 15.dp else 18.dp), tint = cs.primary)
            // Its space (tap to move it); only once there are spaces, never on private tabs.
            if (!t.private && dev.vis.ark.data.Spaces.list.isNotEmpty()) {
                val sp = dev.vis.ark.data.Spaces.byId(t.space)
                Box(
                    Modifier.size(if (compact) 32.dp else 40.dp).clip(CircleShape).clickable(onClickLabel = "Move to space".t, onClick = onSpace),
                    contentAlignment = Alignment.Center,
                ) {
                    if (sp == null) MIcon(Sym.Workspaces, "No space".t, Modifier.size(if (compact) 16.dp else 20.dp), tint = cs.onSurfaceVariant)
                    else if (sp.emoji.isNotBlank()) Text(sp.emoji)
                    else Box(Modifier.size(12.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color(sp.color)))
                }
            }
            // A sleeping tab: its page isn't loaded, it comes back when you open it.
            if (t.asleep) MIcon(Sym.Bedtime, "Asleep".t, Modifier.padding(horizontal = 4.dp).size(if (compact) 15.dp else 18.dp), tint = cs.onSurfaceVariant)
            if (compact) IconButton(onClick = onCloseTab, modifier = Modifier.size(48.dp)) { MIcon(Sym.Close, "Close tab".t, Modifier.size(20.dp), tint = cs.onSurfaceVariant) }
        }
        val shape = RoundedCornerShape(rd(if (compact) 24.dp else 40.dp))
        Surface(
            shape = shape, color = cs.surfaceContainerHigh,
            border = if (t.id == Browser.currentId) androidx.compose.foundation.BorderStroke(3.dp, cs.primary) else null,
            modifier = Modifier.fillMaxWidth().aspectRatio(if (compact) 0.72f else 0.6f).clip(shape).holdable(onOpen, onHold).semantics {
                contentDescription = "Open ".t + t.displayTitle
                customActions = listOf(androidx.compose.ui.semantics.CustomAccessibilityAction("Close tab".t) { onCloseTab(); true })
            },
        ) {
            // Previews live on disk and are read in when a card comes into view; only a handful stay decoded.
            val version = t.thumbVersion
            var thumb by remember(t.id) { mutableStateOf(dev.vis.ark.data.SessionStore.cachedThumb(t.id)) }
            androidx.compose.runtime.LaunchedEffect(t.id, version) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { dev.vis.ark.data.SessionStore.loadThumb(t.id) }?.let { thumb = it }
            }
            val shown = thumb
            if (shown != null) Image(shown, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
            else Box(contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Favicon(t.favicon, t.host, if (compact) 56.dp else 88.dp, shape = MaterialShapes.Cookie9Sided.toShape(), container = cs.primaryContainer)
                    Spacer(Modifier.height(14.dp))
                    Text(t.host, color = cs.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/** The name tabs are grouped under: the site they're on. */
private fun siteName(t: Tab): String = dev.vis.ark.browser.Fire.siteOf(t.url).ifBlank { t.displayTitle }

@Composable
private fun Modifier.holdable(onClick: () -> Unit, onHold: () -> Unit): Modifier {
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    return combinedClickable(
        onClick = onClick, onLongClickLabel = "Tab options".t,
        onLongClick = { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); onHold() },
    )
}

/** A tab as one line: the list view, for many tabs at a glance. */
@Composable
private fun TabRow(t: Tab, onOpen: () -> Unit, onCloseTab: () -> Unit, onHold: () -> Unit, onFlip: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val drag = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val motion = MaterialTheme.motionScheme
    val shape = RoundedCornerShape(rd(20.dp))
    val here = t.id == Browser.currentId
    Row(
        Modifier
            .offset { IntOffset(drag.value.roundToInt(), 0) }
            .graphicsLayer { alpha = 1f - (drag.value.absoluteValue / 900f).coerceIn(0f, 0.8f) }
            .pointerInput(t.id) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            val far = drag.value.absoluteValue > 200f
                            if (far && dev.vis.ark.data.Prefs.tabSwipe == 1) { onFlip(); drag.animateTo(0f, motion.defaultSpatialSpec()) }
                            else if (far) { drag.animateTo(2200f * kotlin.math.sign(drag.value), motion.fastSpatialSpec()); onCloseTab() }
                            else drag.animateTo(0f, motion.defaultSpatialSpec())
                        }
                    },
                ) { change, dx -> change.consume(); scope.launch { drag.snapTo(drag.value + dx) } }
            }
            .fillMaxWidth().clip(shape).background(if (here) cs.primaryContainer else cs.surfaceContainerHigh)
            .holdable(onOpen, onHold).heightIn(min = 64.dp).padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Favicon(t.favicon, t.host, 34.dp, container = cs.surfaceContainerHighest)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(t.displayTitle, style = MaterialTheme.typography.titleSmall, color = if (here) cs.onPrimaryContainer else cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.host, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (t.pinned) MIcon(Sym.PushPin, "Pinned".t, Modifier.padding(start = 6.dp).size(16.dp), tint = cs.primary)
        dev.vis.ark.data.Spaces.byId(t.space)?.takeIf { !t.private }?.let { sp ->
            if (sp.emoji.isNotBlank()) Text(sp.emoji, Modifier.padding(start = 6.dp))
            else Box(Modifier.padding(start = 6.dp).size(12.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color(sp.color)))
        }
        if (t.asleep) MIcon(Sym.Bedtime, "Asleep".t, Modifier.padding(start = 6.dp).size(16.dp), tint = cs.onSurfaceVariant)
        IconButton(onClick = onCloseTab) { MIcon(Sym.Close, "Close tab".t, Modifier.size(20.dp), tint = cs.onSurfaceVariant) }
    }
}

/** Holding a tab: pin it, save it, move it, or close several at once. [shown] is what the switcher is showing. */
@Composable
private fun TabActions(t: Tab, shown: List<Tab>, onMove: () -> Unit, onDone: () -> Unit) {
    val site = siteName(t)
    val same = shown.filter { siteName(it) == site }
    val others = shown.filter { it !== t && !it.pinned }
    val web = t.url.startsWith("http")
    val rows = buildList<Triple<String, String, () -> Unit>> {
        add(Triple(Sym.PushPin, if (t.pinned) "Unpin tab".t else "Pin tab".t) { t.pinned = !t.pinned; Browser.save() })
        if (web) {
            val marked = dev.vis.ark.data.Saved.find(t.url, false) != null
            val listed = dev.vis.ark.data.Saved.find(t.url, true) != null
            add(Triple(Sym.Bookmark, if (marked) "Remove bookmark".t else "Add to bookmarks".t) { dev.vis.ark.data.Saved.toggle(t.url, t.displayTitle, false) })
            add(Triple(Sym.Schedule, if (listed) "Remove from reading list".t else "Add to reading list".t) { dev.vis.ark.data.Saved.toggle(t.url, t.displayTitle, true) })
        }
        if (!t.private && dev.vis.ark.data.Spaces.list.isNotEmpty()) add(Triple(Sym.Workspaces, "Move to space".t) { onMove() })
        add(Triple(Sym.ContentCopy, "Duplicate".t) { Browser.duplicate(t) })
        if (same.size > 1) add(Triple(Sym.Close, "Close %s tabs from %s".t(same.size, site)) { Browser.closeMany(same) })
        if (others.isNotEmpty()) add(Triple(Sym.DeleteSweep, "Close other tabs".t) { Browser.closeMany(others) })
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDone,
        title = { Text(t.displayTitle, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column {
                rows.forEach { (icon, label, run) ->
                    Row(Modifier.fillMaxWidth().clip(CircleShape).clickable { run(); onDone() }.heightIn(min = 52.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        MIcon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(16.dp))
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDone) { Text("Cancel".t) } },
    )
}
