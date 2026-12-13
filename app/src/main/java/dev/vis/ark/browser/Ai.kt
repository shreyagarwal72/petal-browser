package dev.vis.ark.browser

import dev.vis.ark.t
import dev.vis.ark.data.Prefs
import dev.vis.ark.data.Secrets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * The AI behind Summarize and Browse for me. Free Pollinations by default (no account, no key); or the user's
 * own OpenAI, Gemini, Claude, OpenRouter or any OpenAI-compatible service, with their key kept encrypted on
 * the phone. Pages are only ever sent when the user asks, and never from private tabs.
 */
object Ai {
    data class Provider(val id: String, val name: String, val defaultModel: String, val needsKey: Boolean, val keyHint: String = "")

    val providers get() = listOf(
        Provider("pollinations", "Free (Pollinations)".t, "openai", needsKey = false),
        Provider("openai", "OpenAI", "gpt-5-mini", needsKey = true, keyHint = "sk-…"),
        Provider("gemini", "Google Gemini", "gemini-2.5-flash", needsKey = true, keyHint = "AIza…"),
        Provider("anthropic", "Claude (Anthropic)", "claude-opus-5-5", needsKey = true, keyHint = "sk-ant-…"),
        Provider("openrouter", "OpenRouter", "openrouter/auto", needsKey = true, keyHint = "sk-or-…"),
        Provider("custom", "Other (OpenAI-compatible)".t, "", needsKey = false, keyHint = "Optional".t),
    )

    val provider: Provider get() = providers.firstOrNull { it.id == Prefs.aiProvider } ?: providers[0]
    val model: String get() = Prefs.aiModel.trim().ifBlank { provider.defaultModel }
    val isFree get() = provider.id == "pollinations"

    /** Whether the chosen provider is set up enough to be called. */
    fun ready(): Boolean = when (provider.id) {
        "pollinations" -> true
        "custom" -> Prefs.aiBaseUrl.startsWith("http") && model.isNotBlank()
        else -> Secrets.has(keyName())
    }

    /** Each provider has its own saved key, so one is never sent to another. */
    fun keyName(id: String = provider.id) = "aiKey.$id"

    /** "gpt-5-mini via OpenAI", for the small print under an answer. */
    fun label(model: String) = if (isFree) "%s via Pollinations".t(model) else "%s via %s".t(model, provider.name)

    class Reply(val text: String, val model: String)

    /** Everything one request needs: the saved choice, or one being tried in Settings before it's saved. */
    class Setup(val id: String, val key: String, val base: String, model: String) {
        val provider = providers.firstOrNull { it.id == id } ?: providers[0]
        val model = model.trim().ifBlank { provider.defaultModel }
        val free get() = provider.id == "pollinations"
    }

    private fun saved() = Setup(provider.id, Secrets.get(keyName()), Prefs.aiBaseUrl, Prefs.aiModel)

    /** One request: a system prompt, one user message, the model's text back. Call off the main thread. */
    suspend fun chat(system: String, user: String, maxTokens: Int = 1800): Reply = withContext(Dispatchers.IO) {
        if (!ready()) error("Set up your AI provider in Settings › AI".t)
        // Last line of defence for the free service's size cap: cut the end of the user message rather than fail.
        val msg = if (isFree && system.length + user.length > FREE_PROMPT_CHARS) user.take((FREE_PROMPT_CHARS - system.length).coerceAtLeast(1_000)) else user
        send(saved(), system, msg, maxTokens, exact = false)
    }

    private fun send(s: Setup, system: String, user: String, maxTokens: Int, exact: Boolean): Reply =
        if (s.provider.id == "anthropic") anthropic(s, system, user, maxTokens, exact) else openAiStyle(s, system, user, maxTokens, exact)

    class Check(val ok: Boolean, val message: String)

    /**
     * Tries a setup with one tiny request (a few tokens), so a wrong key, address or model shows up in Settings
     * rather than the first time Summarize is used.
     */
    suspend fun check(s: Setup): Check = withContext(Dispatchers.IO) {
        if (s.provider.id == "custom" && !s.base.trim().startsWith("http")) return@withContext Check(false, "Enter the server's address, starting with https://".t)
        if (s.provider.needsKey && s.key.isBlank()) return@withContext Check(false, "Enter your API key".t)
        if (s.provider.id == "custom" && s.model.isBlank()) return@withContext Check(false, "Enter a model name".t)
        try {
            val r = send(s, "Reply with the single word OK.", "OK?", 32, exact = true)
            Check(true, "Connected · %s answered".t(r.model.ifBlank { s.model }))
        } catch (e: java.io.IOException) {
            Check(false, "Couldn't reach %s: %s".t(s.provider.name, e.message ?: e.javaClass.simpleName))
        } catch (e: Exception) {
            Check(false, e.message ?: "%s didn't answer".t(s.provider.name))
        }
    }

    /** Words in the ids of models that can't chat (embeddings, speech, images, video). */
    private val NOT_CHAT = listOf("embed", "tts", "whisper", "transcribe", "dall-e", "gpt-image", "-image", "imagen", "veo", "sora", "audio", "realtime", "moderation", "davinci", "babbage", "aqa")

    /** The models a provider offers this key, for picking one from a list. Empty for the free service. */
    suspend fun models(s: Setup): List<String> = withContext(Dispatchers.IO) {
        val bearer = if (s.key.isNotBlank()) mapOf("Authorization" to "Bearer ${s.key}") else emptyMap()
        val (url, headers) = when (s.provider.id) {
            "openai" -> "https://api.openai.com/v1/models" to bearer
            "gemini" -> "https://generativelanguage.googleapis.com/v1beta/openai/models" to bearer
            "anthropic" -> "https://api.anthropic.com/v1/models?limit=1000" to mapOf("x-api-key" to s.key, "anthropic-version" to ANTHROPIC_VERSION)
            "openrouter" -> "https://openrouter.ai/api/v1/models" to bearer
            "custom" -> s.base.trim().trimEnd('/').removeSuffix("/chat/completions") + "/models" to bearer
            else -> return@withContext emptyList()
        }
        val arr = request(s, url, null, headers).optJSONArray("data") ?: JSONArray()
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("id")?.removePrefix("models/")?.takeIf { id -> id.isNotBlank() } }
            .filterNot { id -> NOT_CHAT.any { id.contains(it, ignoreCase = true) } }
            .distinct().sorted()
    }

    /**
     * How much text one request may carry, system prompt included. Pollinations' free API rejects anything
     * over 16,000 characters (HTTP 413, counting the whole request), so stay well under it; your own provider
     * gets more room.
     */
    const val FREE_PROMPT_CHARS = 13_500
    val promptChars: Int get() = if (isFree) FREE_PROMPT_CHARS else 30_000

    private const val ANTHROPIC_VERSION = "2026-10-21"

    private fun base(s: Setup): String = when (s.provider.id) {
        "pollinations" -> "https://text.pollinations.ai/openai"
        "openai" -> "https://api.openai.com/v1/chat/completions"
        "gemini" -> "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"
        "openrouter" -> "https://openrouter.ai/api/v1/chat/completions"
        else -> s.base.trim().trimEnd('/').let { if (it.endsWith("/chat/completions")) it else "$it/chat/completions" }
    }

    private fun openAiStyle(s: Setup, system: String, user: String, maxTokens: Int, exact: Boolean): Reply {
        val body = JSONObject()
            .put("model", s.model)
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", system))
                .put(JSONObject().put("role", "user").put("content", user)))
        // Reasoning models count their thinking against the limit, so leave room for it.
        val tokens = if (exact) maxTokens else maxTokens.coerceAtLeast(8000)
        when {
            s.free -> body.put("referrer", "ark-browser").put("private", true)
            s.provider.id == "openai" -> body.put("max_completion_tokens", tokens)
            else -> body.put("max_tokens", tokens)
        }
        val headers = buildMap {
            if (s.key.isNotBlank() && !s.free) put("Authorization", "Bearer ${s.key}")
            if (s.provider.id == "openrouter") { put("HTTP-Referer", "https://github.com/visiuun/ark-browser"); put("X-Title", "Ark") }
        }
        val json = request(s, base(s), body, headers)
        val msg = json.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
        return Reply(msg.optString("content"), json.optString("model", s.model).ifBlank { s.model })
    }

    private fun anthropic(s: Setup, system: String, user: String, maxTokens: Int, exact: Boolean): Reply {
        val body = JSONObject()
            .put("model", s.model)
            .put("max_tokens", if (exact) maxTokens else maxTokens.coerceAtLeast(4000))
            .put("system", system)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", user)))
            .put("fallbacks", "default")
        val json = request(
            s, "https://api.anthropic.com/v1/messages", body,
            mapOf(
                "x-api-key" to s.key,
                "anthropic-version" to ANTHROPIC_VERSION,
                "anthropic-beta" to "server-side-fallback-2026-07-01",
            ),
        )
        if (json.optString("stop_reason") == "refusal") error("The AI declined to answer this one".t)
        val content = json.optJSONArray("content") ?: JSONArray()
        val text = (0 until content.length()).map { content.getJSONObject(it) }
            .filter { it.optString("type") == "text" }.joinToString("") { it.optString("text") }
        return Reply(text, json.optString("model", s.model))
    }

    /** POSTs [body] as JSON, or GETs when it's null; the answer as JSON, or an error in plain words. */
    private fun request(s: Setup, url: String, body: JSONObject?, headers: Map<String, String>): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            if (body != null) { requestMethod = "POST"; doOutput = true; setRequestProperty("Content-Type", "application/json") }
            connectTimeout = 15_000; readTimeout = if (body != null) 90_000 else 20_000
            setRequestProperty("User-Agent", "Ark/${dev.vis.ark.BuildConfig.VERSION_NAME}")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            if (body != null) conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = conn.responseCode
            if (code == 429) error(if (s.free) "The free AI service is busy. Try again in a few seconds".t else "Rate limited by %s. Try again shortly".t(s.provider.name))
            if (code == 401 || code == 403) error("%s didn't accept your API key".t(s.provider.name))
            if (code !in 200..299) {
                val detail = runCatching { conn.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull()
                    ?.let { runCatching { JSONObject(it).optJSONObject("error")?.optString("message") }.getOrNull() }
                error("AI service error (HTTP %s)".t(code) + (detail?.takeIf { it.isNotBlank() }?.let { ": ${it.take(120)}" } ?: ""))
            }
            return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }
}
