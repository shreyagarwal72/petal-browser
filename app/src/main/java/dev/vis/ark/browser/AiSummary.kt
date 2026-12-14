package dev.vis.ark.browser

import dev.vis.ark.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * AI page summaries through [Ai] (free Pollinations by default, or the user's own provider).
 * Only used when the user turns it on, and never for private tabs.
 */
object AiSummary {
    data class Result(val tldr: String, val points: List<String>, val topics: List<String>, val model: String)

    private const val MAX_CHARS = 14_000

    private val SYSTEM = """
        You summarize web pages for a mobile browser. Read the page and explain what it is actually about and why it matters.
        Rules:
        - Focus on the main point of the page, not on navigation, ads, cookie notices, comments or related links.
        - Be specific: keep the key names, numbers, dates and conclusions.
        - Write in the same language as the page.
        - Reply with JSON only, no code fences, in exactly this shape:
          {"tldr": "one or two sentences with the core point", "points": ["3 to 6 short key points"], "topics": ["2 to 5 short topics"]}
    """.trimIndent()

    suspend fun summarize(title: String, url: String, text: String): Result {
        // Within what the AI service accepts in one request (the free one stops at 16,000 characters in all).
        val room = minOf(MAX_CHARS, Ai.promptChars - SYSTEM.length - title.length - url.length - 20).coerceAtLeast(1_000)
        val page = text.replace(Regex("\n{3,}"), "\n\n").trim().take(room)
        val r = Ai.chat(SYSTEM, "Title: $title\nURL: $url\n\n$page")
        return parse(r.text, Ai.label(r.model))
    }

    private val ASK = """
        You answer follow-up questions about one web page for a mobile browser. Use the page text below; if the answer
        isn't in it, say so instead of guessing. Be concise, reply in the language of the question, and use plain text
        without markdown headings.
    """.trimIndent()

    /** One follow-up question; [history] is the chat so far (true = the user's message). */
    suspend fun ask(title: String, url: String, text: String, history: List<Pair<Boolean, String>>, question: String): String {
        val chat = history.joinToString("\n") { (mine, t) -> (if (mine) "User: " else "Assistant: ") + t }
        val room = minOf(MAX_CHARS, Ai.promptChars - ASK.length - title.length - url.length - chat.length - question.length - 120).coerceAtLeast(1_000)
        val page = text.replace(Regex("\n{3,}"), "\n\n").trim().take(room)
        val prompt = "Title: $title\nURL: $url\n\nPage:\n$page\n\n" + (if (chat.isNotBlank()) "Conversation so far:\n$chat\n\n" else "") + "User: $question"
        return Ai.chat(ASK, prompt, 1200).text.trim()
    }

    /** Reads the model's JSON; falls back to treating "-" lines as points if it didn't follow the format. */
    internal fun parse(content: String, model: String): Result {
        val raw = content.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val start = raw.indexOf('{'); val end = raw.lastIndexOf('}')
        if (start >= 0 && end > start) runCatching {
            val o = JSONObject(raw.substring(start, end + 1))
            fun list(k: String) = o.optJSONArray(k)?.let { a ->
                (0 until a.length()).map { a.optString(it).trim().replace(Regex("^(\\d+[.)]|[-•*])\\s*"), "") }.filter { it.isNotBlank() }
            } ?: emptyList()
            val r = Result(o.optString("tldr").trim(), list("points"), list("topics").take(5), model)
            if (r.tldr.isNotBlank() || r.points.isNotEmpty()) return r
        }
        val lines = raw.lines().map { it.trim() }.filter { it.isNotBlank() }
        val points = lines.filter { it.startsWith("-") || it.startsWith("•") || it.startsWith("*") }.map { it.trimStart('-', '•', '*', ' ') }
        val tldr = lines.firstOrNull { !(it.startsWith("-") || it.startsWith("•") || it.startsWith("*")) } ?: ""
        if (tldr.isBlank() && points.isEmpty()) error("The AI didn't return a summary".t)
        return Result(tldr, points, emptyList(), model)
    }
}
