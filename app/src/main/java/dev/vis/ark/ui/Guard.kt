package dev.vis.ark.ui

import dev.vis.ark.t
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.vis.ark.data.Profiles

/**
 * Covers the whole app while the app lock is engaged, or while the profile in use is locked. For a locked
 * [profile] (with the app lock off) it names the profile and offers the other profiles through [onOther].
 */
@Composable
fun LockScreen(profile: Profiles.Profile?, onUnlock: () -> Unit, onLeave: () -> Unit, onOther: (Profiles.Profile) -> Unit) {
    val cs = MaterialTheme.colorScheme
    BackHandler(onBack = onLeave)
    Surface(Modifier.fillMaxSize(), color = cs.surface) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).systemBarsPadding().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Surface(onClick = onUnlock, shape = CircleShape, color = cs.primaryContainer, modifier = Modifier.size(112.dp)) {
                Box(contentAlignment = Alignment.Center) { MIcon(Sym.Fingerprint, "Unlock".t, Modifier.size(60.dp), tint = cs.onPrimaryContainer) }
            }
            Spacer(Modifier.height(28.dp))
            Text(
                if (profile == null) "Ark is locked".t else "%s is locked".t(profile.name),
                style = MaterialTheme.typography.headlineMedium, color = cs.onSurface, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                if (profile == null) "Use your fingerprint, face or screen lock to open your tabs.".t
                else "Use your fingerprint, face or screen lock to open this profile.".t,
                style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(28.dp))
            Button(onClick = onUnlock) { Text("Unlock".t) }
            val others = if (profile == null) emptyList() else Profiles.list.filter { it.id != profile.id }
            if (others.isNotEmpty()) {
                Spacer(Modifier.height(40.dp))
                Text("Or open another profile".t, style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                others.forEach { o ->
                    Surface(
                        onClick = { onOther(o) }, shape = CircleShape, color = cs.surfaceContainerHigh,
                        modifier = Modifier.padding(vertical = 4.dp).widthIn(max = 320.dp).fillMaxWidth(),
                    ) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            ProfileAvatar(o, 32.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(o.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (o.locked) MIcon(Sym.Lock, "Locked".t, Modifier.padding(end = 4.dp).size(20.dp), tint = cs.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

/** Shown for the moment fire mode spends erasing the last session. */
@Composable
fun BurnScreen() {
    val cs = MaterialTheme.colorScheme
    val t = rememberInfiniteTransition(label = "burn")
    val flicker by t.animateFloat(0.88f, 1.08f, infiniteRepeatable(tween(520), RepeatMode.Reverse), label = "flicker")
    BackHandler {}
    Surface(Modifier.fillMaxSize(), color = cs.surface) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(
                Modifier.size(112.dp).graphicsLayer { scaleX = flicker; scaleY = flicker }.clip(CircleShape).background(cs.tertiaryContainer),
                contentAlignment = Alignment.Center,
            ) { MIcon("*" + Sym.Fire, null, Modifier.size(60.dp), tint = cs.onTertiaryContainer) }
            Spacer(Modifier.height(28.dp))
            Text("Starting fresh".t, style = MaterialTheme.typography.headlineMedium, color = cs.onSurface)
            Spacer(Modifier.height(8.dp))
            Text("Erasing your last session".t, style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant)
        }
    }
}
