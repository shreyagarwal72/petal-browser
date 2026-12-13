package dev.vis.ark.data

import dev.vis.ark.t
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject

/**
 * Spaces: up to five named, coloured groups of tabs (Work, Shopping, a trip…), each with its own pins.
 * They live on this phone only and never apply to private tabs.
 */
object Spaces {
    data class Space(val id: Int, val name: String, val color: Int, val emoji: String)

    const val MAX = 5
    val list = mutableStateListOf<Space>()
    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        val arr = runCatching { JSONArray(Prefs.getString("spaces") ?: "[]") }.getOrDefault(JSONArray())
        for (i in 0 until arr.length()) arr.getJSONObject(i).run { list += Space(getInt("id"), optString("name"), optInt("color"), optString("emoji")) }
        if (list.none { it.id == Prefs.space }) Prefs.space = 0
    }

    private fun save() {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("color", it.color).put("emoji", it.emoji)) }
        Prefs.putString("spaces", arr.toString())
    }

    /** The space new tabs and pins go into; 0 when "All" is showing. */
    val current: Int get() { load(); return Prefs.space }
    fun byId(id: Int): Space? { load(); return list.firstOrNull { it.id == id } }

    fun add(name: String, color: Int, emoji: String): Space? {
        load()
        if (list.size >= MAX) return null
        val s = Space((list.maxOfOrNull { it.id } ?: 0) + 1, name.trim().ifBlank { "Space".t }, color, emoji.trim())
        list += s; save()
        return s
    }

    fun update(s: Space) { val i = list.indexOfFirst { it.id == s.id }; if (i >= 0) { list[i] = s; save() } }

    fun delete(id: Int) {
        list.removeAll { it.id == id }; save()
        if (Prefs.space == id) Prefs.space = 0
        dev.vis.ark.browser.Browser.tabs.filter { it.space == id }.forEach { it.space = 0 }
        Prefs.movePinsOutOf(id)
        dev.vis.ark.browser.Browser.save()
    }
}
