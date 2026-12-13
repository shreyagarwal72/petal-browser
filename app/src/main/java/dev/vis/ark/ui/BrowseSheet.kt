@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.vis.ark.ui

import dev.vis.ark.t
import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.vis.ark.browser.Ai
import dev.vis.ark.browser.Browser
import dev.vis.ark.browser.BrowseForMe
import dev.vis.ark.data.Prefs
import dev.vis.ark.net.Net
import kotlinx.coroutines.launch

/** The "Browse for me" sheet: which pages are being read, then one answer with numbered sources. */
@Composable
fun BrowseContent(query: String, onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val job = remember(query) { BrowseForMe(query) }
    var run by remember { mutableIntStateOf(0) }
    var running by remember { androidx.compose.runtime.mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val consented = Prefs.aiSummary == 1

    LaunchedEffect(job, run, consented) {
        if (!consented) return@LaunchedEffect
        running = true
        job.run()
        running = false
    }
    fun open(url: String) { Browser.newTab(url); onDone() }

    Column(Modifier.heightIn(max = 640.dp).verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MIcon(Sym.Bolt, null, Modifier.size(22.dp), tint = cs.primary)
            Spacer(Modifier.width(10.dp))
            Text(query, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(16.dp))

        if (!consented) {
            Surface(shape = RoundedCornerShape(28.dp), color = cs.tertiaryContainer) {
                Column(Modifier.padding(18.dp)) {
                    Text("Let Ark browse for you?".t, style = MaterialTheme.typography.titleMedium, color = cs.onTertiaryContainer)
                    Text(
                        "Ark searches the web (DuckDuckGo, or Startpage when DuckDuckGo is busy), reads the top pages, and sends their text to ".t +
                            (if (Ai.isFree) "Pollinations, a free AI service,".t else Ai.provider.name) +
                            " to write one answer with sources. Only when you tap it, never in private tabs.".t,
                        style = MaterialTheme.typography.bodyMedium, color = cs.onTertiaryContainer, modifier = Modifier.padding(top = 6.dp),
                    )
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { Prefs.aiSummary = 1 }) { Text("Use AI".t) }
                        TextButton(onClick = { Browser.open(query, inNewTab = true); onDone() }) { Text("Just search".t, color = cs.onTertiaryContainer) }
                    }
                }
            }
            return@Column
        }

        val answer = job.answer.value
        val err = job.error.value
        when {
            err != null -> Surface(shape = RoundedCornerShape(20.dp), color = cs.errorContainer, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(err, style = MaterialTheme.typography.bodyMedium, color = cs.onErrorContainer, modifier = Modifier.weight(1f))
                    TextButton(onClick = { run++ }) { Text("Retry".t) }
                }
            }
            answer == null -> Column {
                Text(job.step.value, color = cs.onSurfaceVariant, modifier = Modifier.padding(bottom = 10.dp))
                LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            }
            else -> Surface(shape = RoundedCornerShape(28.dp), color = cs.surfaceContainerHighest) {
                val text = remember(answer, cs.primary) {
                    buildAnnotatedString {
                        var last = 0
                        Regex("""\[(\d{1,2})]""").findAll(answer).forEach { m ->
                            append(answer.substring(last, m.range.first))
                            val n = m.groupValues[1].toInt()
                            val src = job.sources.firstOrNull { it.n == n }
                            if (src != null) withLink(
                                LinkAnnotation.Clickable("s$n", TextLinkStyles(SpanStyle(color = cs.primary, fontWeight = FontWeight.Bold, fontSize = 12.sp, baselineShift = BaselineShift(0.3f)))) { open(src.url) },
                            ) { append(n.toString()) } else append(m.value)
                            last = m.range.last + 1
                        }
                        append(answer.substring(last))
                    }
                }
                Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(18.dp))
            }
        }

        if (job.sources.isNotEmpty()) {
            Text("Sources".t, style = MaterialTheme.typography.titleSmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
            job.sources.forEachIndexed { i, s ->
                Surface(onClick = { open(s.url) }, shape = segmentShape(i, job.sources.size), color = cs.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = CircleShape, color = cs.primaryContainer, modifier = Modifier.size(26.dp)) {
                            Text("${s.n}", style = MaterialTheme.typography.labelMedium, color = cs.onPrimaryContainer, modifier = Modifier.padding(top = 4.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                        Spacer(Modifier.width(12.dp))
                        Favicon(Net.faviconFor(s.host), s.host, 28.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.title.ifBlank { s.host }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(s.host, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1)
                        }
                        when (s.status.value) {
                            BrowseForMe.Status.Reading, BrowseForMe.Status.Waiting -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            BrowseForMe.Status.Read -> MIcon(Sym.Check, "Read".t, Modifier.size(20.dp), tint = cs.primary)
                            BrowseForMe.Status.Failed -> MIcon(Sym.Close, "Couldn't read".t, Modifier.size(20.dp), tint = cs.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (running) FilledTonalButton(onClick = onDone) { Text("Cancel".t) }
            else {
                if (answer != null) FilledTonalButton(onClick = {
                    val body = query + "\n\n" + answer + "\n\n" + job.sources.joinToString("\n") { "[${it.n}] ${it.url}" }
                    scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Answer", body))) }
                    Browser.host?.snack("Answer copied".t)
                }) { MIcon(Sym.ContentCopy, null); Spacer(Modifier.width(8.dp)); Text("Copy".t) }
                FilledTonalButton(onClick = { run++ }) { MIcon(Sym.Refresh, null); Spacer(Modifier.width(8.dp)); Text("Retry".t) }
            }
            TextButton(onClick = { Browser.open(query, inNewTab = true); onDone() }) { Text("Search instead".t) }
        }
        Text(
            if (answer != null) "Written by AI (%s) from the pages above. It can make mistakes, so check the sources.".t(job.model.value)
            else "Pages are read without your cookies or sign-ins.".t,
            style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp),
        )
    }
}
