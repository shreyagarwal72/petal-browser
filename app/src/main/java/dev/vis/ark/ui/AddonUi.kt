package dev.vis.ark.ui

import dev.vis.ark.t
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.vis.ark.browser.AddonActions
import dev.vis.ark.browser.Tab
import org.mozilla.geckoview.GeckoView

/** An add-on's own icon, or the puzzle piece until it has loaded (and for add-ons without one). */
@Composable
fun AddonIcon(image: org.mozilla.geckoview.Image?, size: Dp, modifier: Modifier = Modifier) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    // Not keyed on the image: an add-on that redraws its icon keeps the old one on screen until the new one is in.
    var bitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(image, px) {
        if (image == null) bitmap = null
        else runCatching { image.getBitmap(px).accept({ b -> if (b != null) bitmap = b.asImageBitmap() }, { }) }
    }
    val b = bitmap
    if (b != null) Image(b, null, modifier.size(size))
    else MIcon(Sym.Extension, null, modifier.size(size), tint = MaterialTheme.colorScheme.primary)
}

/**
 * The menu's row of add-on buttons for [tab]. Tapping one runs the add-on's button, which opens its panel if it
 * has one. [onRun] closes the menu first.
 */
@Composable
fun AddonButtons(tab: Tab?, onRun: () -> Unit) {
    val hidden = dev.vis.ark.data.Prefs.menuHidden.split(',')
    val buttons = AddonActions.buttons(tab).filter { it.ext.id !in hidden }
    if (buttons.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        buttons.forEach { b ->
            key(b.ext.id, b.page) {
                val on = b.action.enabled != false
                Surface(
                    onClick = { onRun(); b.run() }, enabled = on, shape = CircleShape, color = cs.surfaceContainerHigh,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Row(Modifier.padding(start = 12.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        AddonIcon(b.action.icon ?: b.ext.metaData.icon, 24.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            b.label, Modifier.widthIn(max = 200.dp), style = MaterialTheme.typography.labelLarge,
                            color = if (on) cs.onSurface else cs.onSurface.copy(alpha = 0.38f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        // What the add-on writes on its button: uBlock Origin's count of what it blocked on this page.
                        b.badge?.let { badge ->
                            Spacer(Modifier.width(8.dp))
                            Text(
                                badge, Modifier.clip(CircleShape).background(cs.secondaryContainer).padding(horizontal = 7.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall, color = cs.onSecondaryContainer, maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * An add-on's panel, full screen: its name on top, the panel itself (a small web page of the add-on's) below.
 * The tab's page is taken off screen meanwhile (see ArkRoot) and comes back when the panel closes.
 */
@Composable
fun AddonPanelScreen(p: AddonActions.Panel) {
    val cs = MaterialTheme.colorScheme
    val cover = cs.surface.toArgb()
    BackHandler { AddonActions.closePanel() }
    Column(Modifier.fillMaxSize().background(cs.surface).pointerInput(Unit) {}.statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { AddonActions.closePanel() }) { MIcon(Sym.ArrowBack, "Back".t) }
            Spacer(Modifier.width(8.dp))
            AddonIcon(p.ext.metaData.icon, 28.dp)
            Spacer(Modifier.width(12.dp))
            Text(p.ext.metaData.name ?: p.ext.id, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        AndroidView(
            factory = { ctx -> GeckoView(ctx).apply { coverUntilFirstPaint(cover); setSession(p.session) } },
            onRelease = { v -> if (v.session != null) v.releaseSession() },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
    }
}
