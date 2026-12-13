package dev.vis.ark.browser

import dev.vis.ark.t
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * "Browse for me": looks a question up on DuckDuckGo, reads the top few results, and has the AI write one
 * answer that cites them as [1], [2]… Only when the user taps it, never from private tabs.
 */
class BrowseForMe(val query: String) {
    enum class Status { Waiting, Reading, Read, Failed }
    class Source(val n: Int, val url: String, val title: String) {
        val status = mutableStateOf(Status.Waiting)
        var text = ""
        val host: String get() = runCatching { android.net.Uri.parse(url).host?.removePrefix("www.") }.getOrNull() ?: url
    }

    val sources = mutableStateListOf<Source>()
    val step = mutableStateOf("Searching the web…".t)
    val answer = mutableStateOf<String?>(null)
    val model = mutableStateOf("")
    val error = mutableStateOf<String?>(null)

    suspend fun run() {
        sources.clear(); answer.value = null; error.value = null; step.value = "Searching the web…".t
        try {
            val results = search(query).take(MAX_PAGES)
            if (results.isEmpty()) error("Nothing came up for that search".t)
            results.forEachIndexed { i, (u, t) -> sources += Source(i + 1, u, t) }
            step.value = "Reading %s pages…".t(sources.size)
            coroutineScope {
                sources.map { s ->
                    async(Dispatchers.IO) {
                        s.status.value = Status.Reading
                        val text = withTimeoutOrNull(12_000) { runCatching { pageText(s.url) }.getOrNull() }
                        if (text != null && text.length > 200) { s.text = text; s.status.value = Status.Read } else s.status.value = Status.Failed
                    }
                }.awaitAll()
            }
            val read = sources.filter { it.status.value == Status.Read }
            if (read.isEmpty()) error("None of the pages could be read".t)
            kotlin.coroutines.coroutineContext.ensureActive()
            step.value = "Writing the answer…".t
            // Split what the AI service accepts between the pages, after the instructions and each page's
            // "[n] title (url)" line.
            val overhead = SYSTEM.length + query.length + 20 + read.sumOf { it.title.length + it.url.length + 12 }
            val per = ((Ai.promptChars - overhead) / read.size).coerceIn(500, 6_000)
            val prompt = buildString {
                append("Question: ").append(query).append("\n\n")
                read.forEach { s -> append("[").append(s.n).append("] ").append(s.title).append(" (").append(s.url).append(")\n").append(s.text.take(per)).append("\n\n") }
            }
            val r = Ai.chat(SYSTEM, prompt, maxTokens = 2000)
            model.value = Ai.label(r.model)
            answer.value = r.text.trim().ifBlank { error("The AI didn't return an answer".t) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            error.value = e.message ?: "Something went wrong".t
        }
    }

    companion object {
        private const val MAX_PAGES = 5
        private const val UA = "Mozilla/5.0 (Android 14; Mobile; rv:140.0) Gecko/140.0 Firefox/140.0"

        private val SYSTEM = """
            You answer questions for a mobile browser using only the numbered web pages given to you.
            - Start with the direct answer in one or two sentences, then add the details that matter.
            - Cite every fact with the page number in square brackets, like [1] or [2][3].
            - If the pages disagree, say so. If they don't answer the question, say that plainly.
            - Keep it short: under 200 words. Plain text with short paragraphs or "- " bullets; no headings, no tables.
            - Answer in the language of the question.
        """.trimIndent()

        /**
         * The top results as (url, title) pairs. DuckDuckGo's plain HTML page first, fetched through Gecko
         * ([GeckoFetch]): quick, but DuckDuckGo often answers automated requests with a bot check instead. Then
         * the results page of Startpage (Google's results) and of DuckDuckGo itself, each loaded in a hidden tab
         * ([HiddenSerp]), where the engine's "are you a browser?" check passes the way it does for any tab.
         * (Bing was tried too: it answers anything but a full browser with results for one word of the query.)
         */
        internal suspend fun search(q: String): List<Pair<String, String>> {
            val enc = URLEncoder.encode(q, "UTF-8")
            val ddg = "https://html.duckduckgo.com/html/?q=$enc"
            GeckoFetch.get(ddg, timeoutMs = 8_000)?.let { p -> ddgResults(p.text).takeIf { it.isNotEmpty() }?.let { return it } }
            HiddenSerp.links("https://www.startpage.com/do/search?q=$enc", timeoutMs = 10_000).takeIf { it.isNotEmpty() }?.let { return it }
            HiddenSerp.links("https://duckduckgo.com/?q=$enc", timeoutMs = 8_000).takeIf { it.isNotEmpty() }?.let { return it }
            return withContext(Dispatchers.IO) { runCatching { ddgResults(get(ddg)) }.getOrDefault(emptyList()) }
        }

        /** DuckDuckGo's plain HTML results, ads skipped. */
        private fun ddgResults(html: String): List<Pair<String, String>> {
            val link = Regex("""<a[^>]+class="result__a"[^>]+href="([^"]+)"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
            return link.findAll(html).mapNotNull { m ->
                var href = m.groupValues[1].replace("&amp;", "&")
                if (href.contains("uddg=")) href = URLDecoder.decode(href.substringAfter("uddg=").substringBefore('&'), "UTF-8")
                if (href.startsWith("//")) href = "https:$href"
                if (!href.startsWith("http") || href.contains("duckduckgo.com/y.js")) return@mapNotNull null
                href to strip(m.groupValues[2])
            }.distinctBy { runCatching { android.net.Uri.parse(it.first).host }.getOrNull() }.toList()
        }

        /** The readable text of a page: paragraphs, headings and list items, scripts and navigation removed. */
        internal suspend fun pageText(url: String): String {
            var html = GeckoFetch.get(url, timeoutMs = 10_000)?.takeIf { it.status in 200..299 }?.text
                ?: withContext(Dispatchers.IO) { get(url) }
            html = html.replace(Regex("""<(script|style|noscript|svg|nav|header|footer|aside|form)\b.*?</\1>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), " ")
            val parts = Regex("""<(p|h[1-4]|li|blockquote|td)\b[^>]*>(.*?)</\1>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                .findAll(html).map { strip(it.groupValues[2]) }.filter { it.length > 30 }.toList()
            return parts.joinToString("\n").take(20_000)
        }

        private fun strip(s: String): String =
            android.text.Html.fromHtml(s.replace(Regex("<[^>]+>"), " "), android.text.Html.FROM_HTML_MODE_LEGACY).toString()
                .replace(Regex("\\s+"), " ").trim()

        private fun get(url: String, hops: Int = 0): String {
            val c = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000; readTimeout = 10_000; instanceFollowRedirects = false
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Accept", "text/html,application/xhtml+xml")
                setRequestProperty("Accept-Language", java.util.Locale.getDefault().toLanguageTag() + ",en;q=0.5")
            }
            try {
                val code = c.responseCode
                if (code in 300..399 && hops < 5) c.getHeaderField("Location")?.let { return get(URL(URL(url), it).toString(), hops + 1) }
                if (code !in 200..299) error("HTTP $code")
                val type = c.contentType.orEmpty()
                if (type.isNotBlank() && !type.contains("html") && !type.contains("text")) error("not a web page")
                // At most 1.5 MB of any page.
                val bytes = c.inputStream.use { i -> val b = java.io.ByteArrayOutputStream(); val buf = ByteArray(16 * 1024); var n = 0
                    while (n < 1_500_000) { val r = i.read(buf); if (r < 0) break; b.write(buf, 0, r); n += r }; b.toByteArray() }
                val cs = Regex("charset=([\\w-]+)").find(type)?.groupValues?.get(1)
                return String(bytes, runCatching { charset(cs ?: "UTF-8") }.getOrDefault(Charsets.UTF_8))
            } finally { c.disconnect() }
        }
    }
}
