package dev.vis.ark.data

import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject

/**
 * Bookmarks and the reading list. They live on this phone with the settings (so the encrypted backup carries
 * them), are shared by all profiles like pins are, and stay when Ark forgets a session: saving a page is a
 * deliberate act, not a trace of browsing.
 */
object Saved {
    /** [reading]: on the reading list rather than a bookmark; only those can be [read]. [folder] is "" for none. */
    data class Item(
        val url: String, val title: String, val folder: String = "", val at: Long = System.currentTimeMillis(),
        val reading: Boolean = false, val read: Boolean = false,
    )

    /** Newest first. */
    val list = mutableStateListOf<Item>()
    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        val arr = runCatching { JSONArray(Prefs.getString("saved") ?: "[]") }.getOrDefault(JSONArray())
        val all = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            Item(o.optString("url").ifBlank { return@mapNotNull null }, o.optString("title"), o.optString("folder"), o.optLong("at"), o.optBoolean("reading"), o.optBoolean("read"))
        }
        list.addAll(all)
    }

    private fun save() {
        val arr = JSONArray()
        list.forEach { i ->
            val o = JSONObject().put("url", i.url).put("title", i.title).put("at", i.at)
            if (i.folder.isNotEmpty()) o.put("folder", i.folder)
            if (i.reading) o.put("reading", true)
            if (i.read) o.put("read", true)
            arr.put(o)
        }
        Prefs.putString("saved", arr.toString())
    }

    fun find(url: String, reading: Boolean): Item? { load(); return list.firstOrNull { it.reading == reading && same(it.url, url) } }

    /** Saves the page, or takes it off again. Returns whether it is saved now. */
    fun toggle(url: String, title: String, reading: Boolean): Boolean {
        val old = find(url, reading)
        if (old != null) { remove(old); return false }
        list.add(0, Item(url, title.ifBlank { url }, reading = reading)); save()
        return true
    }

    fun remove(i: Item) { if (list.remove(i)) save() }
    fun restore(i: Item) { if (find(i.url, i.reading) == null) { list.add(list.indexOfFirst { it.at < i.at }.let { if (it < 0) list.size else it }, i); save() } }
    fun update(old: Item, new: Item) { val at = list.indexOf(old); if (at >= 0 && old != new) { list[at] = new; save() } }

    fun folders(): List<String> { load(); return list.filter { !it.reading }.map { it.folder }.filter { it.isNotEmpty() }.distinct().sortedBy { it.lowercase() } }

    /** Bookmarks matching what's being typed in Search. */
    fun search(q: String, limit: Int): List<Item> {
        load()
        return list.asSequence().filter { it.title.contains(q, true) || it.url.contains(q, true) }.distinctBy { it.url }.take(limit).toList()
    }

    /** Adds imported bookmarks that aren't there yet; returns how many were new. */
    fun import(items: List<Item>): Int {
        load()
        val have = list.filter { !it.reading }.mapTo(HashSet()) { it.url.trimEnd('/') }
        val fresh = items.filter { have.add(it.url.trimEnd('/')) }
        if (fresh.isNotEmpty()) { list.addAll(fresh); save() }
        return fresh.size
    }

    private fun same(a: String, b: String) = a.trimEnd('/') == b.trimEnd('/')

    // ---------------------------------------------------------------- the bookmarks file every browser reads and writes

    private val token = Regex("""<h3[^>]*>(.*?)</h3>|<a\s[^>]*?href\s*=\s*"([^"]*)"[^>]*>(.*?)</a>|<dl\b|</dl>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    /** Reads a bookmarks.html exported by Chrome, Firefox, Safari, Edge… Nested folders become "Outer / Inner". */
    fun parse(html: String): List<Item> {
        val out = ArrayList<Item>()
        val path = ArrayList<String?>()
        var pending: String? = null
        val now = System.currentTimeMillis()
        token.findAll(html).forEach { m ->
            val t = m.value
            when {
                t.startsWith("<h3", true) -> pending = plain(m.groupValues[1])
                t.startsWith("<dl", true) -> { path += pending; pending = null }
                t.startsWith("</dl", true) -> path.removeLastOrNull()
                else -> {
                    val url = plain(m.groupValues[2])
                    if (url.startsWith("http://", true) || url.startsWith("https://", true))
                        out += Item(url, plain(m.groupValues[3]).ifBlank { url }, path.filterNot { it.isNullOrBlank() }.joinToString(" / "), now)
                }
            }
        }
        return out
    }

    fun html(items: List<Item>): String = buildString {
        append("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n<TITLE>Bookmarks</TITLE>\n<H1>Bookmarks</H1>\n<DL><p>\n")
        fun line(i: Item) = append("<DT><A HREF=\"${esc(i.url)}\" ADD_DATE=\"${i.at / 1000}\">${esc(i.title)}</A>\n")
        val groups = items.groupBy { it.folder }
        groups.keys.filter { it.isNotEmpty() }.sorted().forEach { f ->
            append("<DT><H3>${esc(f)}</H3>\n<DL><p>\n")
            groups.getValue(f).forEach { line(it) }
            append("</DL><p>\n")
        }
        groups[""]?.forEach { line(it) }
        append("</DL><p>\n")
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private val number = Regex("&#(x?[0-9a-fA-F]+);")
    private fun plain(s: String) = s.replace(Regex("<[^>]+>"), "").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace(number) { m -> m.groupValues[1].let { if (it.startsWith("x")) it.drop(1).toIntOrNull(16) else it.toIntOrNull() }?.takeIf { it in 1..0x10FFFF }?.let { String(Character.toChars(it)) } ?: m.value }
        .replace("&amp;", "&").trim()
}
