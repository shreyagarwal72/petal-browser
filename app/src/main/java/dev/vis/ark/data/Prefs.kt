package dev.vis.ark.data

import dev.vis.ark.t
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** A pinned site; [space] 0 means it shows in every space. */
data class Pin(val url: String, val title: String, val space: Int = 0)

/** App settings, backed by SharedPreferences and exposed as Compose state. */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(ctx: Context) {
        if (::sp.isInitialized) return
        sp = ctx.applicationContext.getSharedPreferences("ark", Context.MODE_PRIVATE)
        // Older versions used one scale for both layout and text. Split it once on upgrade.
        if (!sp.contains("uiTextScale")) {
            sp.edit { putFloat("uiTextScale", sp.getFloat("uiScale", 1f)) }
        }
        appCtx = ctx.applicationContext
        loadPins()
        loadZoom()
        fireproof.addAll(loadSet("fireproof"))
        fireNever.addAll(loadSet("fireNever"))
        neverSave.addAll(loadSet("neverSave"))
        awake.addAll(loadSet("awake"))
        loadHidden()
    }

    private class Pref<T>(val key: String, val def: T) : ReadWriteProperty<Any?, T> {
        private val state by lazy {
            @Suppress("UNCHECKED_CAST")
            val v: T = when (def) {
                is Boolean -> sp.getBoolean(key, def) as T
                is Int -> sp.getInt(key, def) as T
                is Float -> sp.getFloat(key, def) as T
                is String -> (sp.getString(key, def) ?: def) as T
                else -> def
            }
            mutableStateOf(v)
        }

        override fun getValue(thisRef: Any?, property: KProperty<*>): T = state.value
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
            state.value = value
            sp.edit {
                when (value) {
                    is Boolean -> putBoolean(key, value)
                    is Int -> putInt(key, value)
                    is Float -> putFloat(key, value)
                    is String -> putString(key, value)
                }
            }
        }
    }

    // Appearance
    var themeMode by Pref("themeMode", 0)          // 0 system, 1 light, 2 dark
    var quickTools by Pref("quickTools", "")       // ids of the menu's top tiles (4 or 8), "" = the default four
    var menuRows by Pref("menuRows", "")           // ids of the menu's list rows, "" = the default ones, "-" = none
    var menuGrid by Pref("menuGrid", "")           // ids of the tools under More, likewise
    var tabView by Pref("tabView", 0)              // tab switcher: 0 grid on wide screens and cards on phones, 1 cards, 2 grid, 3 list
    var tabGroups by Pref("tabGroups", false)      // tab switcher: tabs of one site together (grid and list)
    var tabSwipe by Pref("tabSwipe", 0)            // swiping a tab sideways in the grid or list: 0 closes it, 1 switches Tabs / Private
    var switcherBottom by Pref("switcherBottom", false) // tab switcher: Tabs / Private, spaces and search at the bottom, in thumb reach
    var autoKeyboard by Pref("autoKeyboard", true) // open Search and the keyboard when Ark starts with no tab
    var lockAfter by Pref("lockAfter", 0)          // app lock delay: 0 right away, 1 one minute, 2 five, 3 fifteen, 4 thirty
    var noScreenshots by Pref("noScreenshots", false) // FLAG_SECURE: no screenshots, recordings or screen sharing
    var menuHidden by Pref("menuHidden", "")       // ids of add-ons kept out of the menu, comma separated
    var customEngine by Pref("customEngine", "")   // address of the user's own search engine, with %s for the query
    var language by Pref("language", "")           // "" follows the phone; otherwise a code from Lang.NAMES
    var oled by Pref("oled", true)
    var dynamicColor by Pref("dynamicColor", true)
    var webTheme by Pref("webTheme", 0)            // 0 follow app, 1 light, 2 dark
    var darkOwned by Pref("darkOwned", false)      // the installed Dark Reader is the one Ark bundled (so Ark may switch it off)
    var darkenSites by Pref("darkenSites", false)  // Dark Reader on sites without a dark mode, while websites are shown dark
    var accent by Pref("accent", 0)                // 0: Ark's own colours (or the wallpaper's with dynamicColor); else an ARGB seed
    var roundness by Pref("roundness", 1f)         // corner roundness, 0.4..1.6

    // Search
    var searchEngine by Pref("searchEngine", "duckduckgo")
    var suggestions by Pref("suggestions", true)

    // Home
    var blankLogo by Pref("blankLogo", 0)          // the blank page's logo: 0 Ark Fling, 1 Ark Spin
    var homeMode by Pref("homeMode", 0)            // 0 Ark home, 1 blank (logo), 2 a page
    var homeUrl by Pref("homeUrl", "")
    var homeBottom by Pref("homeBottom", false)    // pinned sites and the search field at the bottom of the home screen
    var homeWeather by Pref("homeWeather", true)
    var homeWiki by Pref("homeWiki", true)
    var homeHN by Pref("homeHN", true)
    var homeRecent by Pref("homeRecent", true)
    var fahrenheit by Pref("fahrenheit", false)
    var clock by Pref("clock", 0)                  // 0 follow system, 1 12-hour, 2 24-hour
    var weatherCity by Pref("weatherCity", "")
    var wikiLang by Pref("wikiLang", "en")

    // Privacy & security
    var etp by Pref("etp", 1)                      // 0 off, 1 standard, 2 strict
    var httpsOnly by Pref("httpsOnly", false)
    var gpc by Pref("gpc", true)
    var doh by Pref("doh", 0)                      // index into Engine.DOH; Engine.DOH_CUSTOM uses dohCustom
    var dohCustom by Pref("dohCustom", "")         // user's own DNS-over-HTTPS resolver URL
    var safeBrowsing by Pref("safeBrowsing", true)
    var adBlock by Pref("adBlock", true)
    var adBlockChecked by Pref("adBlockChecked", "0")
    var forget by Pref("forget", false)            // fire mode: erase everything (but fireproofed sites) whenever Ark closes
    var fireAsk by Pref("fireAsk", true)           // offer to fireproof a site after signing in to it
    var appLock by Pref("appLock", false)          // fingerprint / face / screen lock to open Ark

    var handover by Pref("handover", false)        // Menu > Lock tab: only the tab in front can be used until the owner unlocks Ark

    // Passwords & autofill
    var arkPasswords by Pref("arkPasswords", true)     // false: Ark's own password manager is off, another app (Bitwarden…) fills through Android autofill
    var savePasswords by Pref("savePasswords", true)   // offer to save passwords after signing in
    var fillLogins by Pref("fillLogins", true)         // offer saved passwords on sign-in forms
    var suggestPasswords by Pref("suggestPasswords", true) // suggest strong passwords on sign-up forms
    var autofillAddresses by Pref("autofillAddresses", true)
    var autofillCards by Pref("autofillCards", true)
    var systemAutofill by Pref("systemAutofill", true) // let Android autofill services (Bitwarden, Google, 1Password…) fill pages

    // Web platform
    var experimentalWeb by Pref("experimentalWeb", true)  // WebGPU and other features Firefox hasn't shipped on Android yet

    // Sites
    var javascript by Pref("javascript", true)
    var forceZoom by Pref("forceZoom", true)
    var autoplay by Pref("autoplay", 0)            // 0 allow all, 1 block audible, 2 block all
    var desktopDefault by Pref("desktopDefault", false)
    var fontScale by Pref("fontScale", 1f)
    /** Size of Ark's own interface (bars, menus, settings, tab cards), independent of the system's display size. Web pages are not affected. */
    var uiScale by Pref("uiScale", 1f)
    var uiTextScale by Pref("uiTextScale", 1f)
    var remoteDebugging by Pref("remoteDebugging", false)
    var uaArk by Pref("uaArk", true)                // append "Ark/<version>" to the user agent
    var autoHideBar by Pref("autoHideBar", false)  // slide the bottom bar away while scrolling down a page
    var aiSummary by Pref("aiSummary", 0)          // 0 ask, 1 use AI, 2 on-device only
    var aiProvider by Pref("aiProvider", "pollinations") // see Ai.providers
    var aiModel by Pref("aiModel", "")              // blank: the provider's default model
    var aiBaseUrl by Pref("aiBaseUrl", "")          // "Other (OpenAI-compatible)" endpoint
    var aiHidden by Pref("aiHidden", false)         // no AI anywhere: the Summarize and Browse for me buttons are gone
    var siteFocus by Pref("siteFocus", "")          // parts of sites switched off in Site Settings (see SiteFocus)
    var browseForMe by Pref("browseForMe", true)    // "Browse for me" button in the search sheet

    // Tabs
    var sleepAfter by Pref("sleepAfter", 1)        // put idle tabs to sleep after: 0 five minutes, 1 half an hour, 2 two hours, 3 never
    var closeAfter by Pref("closeAfter", 0)        // close tabs not used for: 0 never, 1 a day, 2 a week, 3 a month
    var preconnect by Pref("preconnect", true)     // open the connection to a site while its address is still being typed
    var readerSize by Pref("readerSize", 100)      // reading mode text size, in percent
    var geckoPrefsApplied by Pref("geckoPrefsApplied", "") // fingerprint of the engine preferences last written to the profile
    var profile by Pref("profile", 0)              // the browser profile in use (see Profiles)
    var space by Pref("space", 0)                  // the space showing in the tab switcher (0: all)
    var restoreTabs by Pref("restoreTabs", true)
    var askedNotifications by Pref("askedNotifications", false)
    var autoUpdate by Pref("autoUpdate", true)
    var updateLastCheck by Pref("updateLastCheck", "0")
    var updateLastFailure by Pref("updateLastFailure", "0")

    /** Every setting with its type, for the encrypted backup. Secrets and bookkeeping stay on this phone. */
    fun exportAll(): JSONObject {
        val o = JSONObject()
        val skip = setOf("geckoPrefsApplied", "updateLastCheck", "updateLastFailure", "adBlockChecked", "downloadsActive", "downloads", "askedNotifications", "tabs", "handover")
        sp.all.forEach { (k, v) ->
            if (k in skip || k.startsWith("secret.")) return@forEach
            val t = when (v) { is Boolean -> "b"; is Int -> "i"; is Long -> "l"; is Float -> "f"; is String -> "s"; else -> return@forEach }
            o.put(k, JSONObject().put("t", t).put("v", v))
        }
        return o
    }

    /** Writes settings from a backup (Ark restarts afterwards, so every screen reads them fresh). */
    fun importAll(o: JSONObject) {
        sp.edit(commit = true) {
            if (!o.has("uiTextScale")) {
                o.optJSONObject("uiScale")?.let { putFloat("uiTextScale", it.optDouble("v", 1.0).toFloat()) }
            }
            o.keys().forEach { k ->
                val e = o.optJSONObject(k) ?: return@forEach
                when (e.optString("t")) {
                    "b" -> putBoolean(k, e.optBoolean("v")); "i" -> putInt(k, e.optInt("v")); "l" -> putLong(k, e.optLong("v"))
                    "f" -> putFloat(k, e.optDouble("v").toFloat()); "s" -> putString(k, e.optString("v"))
                }
            }
        }
    }

    // Raw storage helpers
    fun getString(key: String): String? = sp.getString(key, null)
    fun putString(key: String, value: String?) = sp.edit { putString(key, value) }

    // Pins
    val pins = mutableStateListOf<Pin>()

    private fun loadPins() {
        pins.clear()
        val arr = runCatching { JSONArray(sp.getString("pins", "[]")) }.getOrDefault(JSONArray())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            pins += Pin(o.getString("url"), o.optString("title"), o.optInt("space"))
        }
        if (!sp.contains("pins")) {
            pins += listOf(
                Pin("https://en.wikipedia.org/", "Wikipedia"),
                Pin("https://www.openstreetmap.org/", "OpenStreetMap"),
                Pin("https://news.ycombinator.com/", "Hacker News"),
                Pin("https://github.com/", "GitHub"),
            )
            savePins()
        }
    }

    private lateinit var appCtx: Context

    private fun savePins() {
        val arr = JSONArray()
        pins.forEach { arr.put(JSONObject().put("url", it.url).put("title", it.title).put("space", it.space)) }
        sp.edit { putString("pins", arr.toString()) }
        if (::appCtx.isInitialized) dev.vis.ark.widget.PinsWidget.refresh(appCtx)
    }

    /** The pins as saved, for the home-screen widget (which may run before the app's UI does). */
    fun pinsSnapshot(ctx: Context): List<Pin> { init(ctx); return pins.toList() }

    /** Pins showing in the current space: its own plus the ones that show everywhere. */
    fun visiblePins(): List<Pin> { val sp = Spaces.current; return pins.filter { it.space == 0 || it.space == sp } }
    fun isPinned(url: String) = visiblePins().any { sameUrl(it.url, url) }
    fun togglePin(url: String, title: String): Boolean {
        val existing = visiblePins().firstOrNull { sameUrl(it.url, url) }
        return if (existing != null) {
            pins.remove(existing); savePins(); false
        } else {
            pins.add(Pin(url, title.ifBlank { url }, Spaces.current)); savePins(); true
        }
    }

    /** A pin typed in by hand (the + next to the pinned sites). */
    fun addPin(url: String, title: String) { if (!isPinned(url)) { pins.add(Pin(url, title, Spaces.current)); savePins() } }

    fun movePinsOutOf(space: Int) {
        for (i in pins.indices) if (pins[i].space == space) pins[i] = pins[i].copy(space = 0)
        savePins()
    }

    fun removePin(pin: Pin) { pins.remove(pin); savePins() }

    private fun sameUrl(a: String, b: String) = a.trimEnd('/') == b.trimEnd('/')

    // Fire mode: sites that keep their cookies and logins, sites never to ask about, and every site
    // that may have stored something since the last burn.
    val fireproof = mutableStateListOf<String>()
    val fireNever = mutableStateListOf<String>()

    private fun loadSet(key: String): List<String> {
        val arr = runCatching { JSONArray(sp.getString(key, "[]")) }.getOrDefault(JSONArray())
        return (0 until arr.length()).map { arr.getString(it) }.distinct()
    }

    private fun saveSet(key: String, items: Collection<String>) = sp.edit { putString(key, JSONArray(items.distinct()).toString()) }

    fun setFireproof(domain: String, on: Boolean) {
        if (on) { if (domain !in fireproof) fireproof.add(domain); fireNever.remove(domain); saveSet("fireNever", fireNever) }
        else fireproof.remove(domain)
        saveSet("fireproof", fireproof)
    }

    fun neverFireproof(domain: String) { if (domain !in fireNever) { fireNever.add(domain); saveSet("fireNever", fireNever) } }

    // Sites the user never wants to save a password for.
    val neverSave = mutableStateListOf<String>()
    fun setNeverSave(domain: String, on: Boolean) {
        if (on) { if (domain !in neverSave) neverSave.add(domain) } else neverSave.remove(domain)
        saveSet("neverSave", neverSave)
    }

    // Sites whose tabs are never put to sleep (Site settings › Keep this site awake).
    val awake = mutableStateListOf<String>()
    fun isAwake(site: String) = site.isNotBlank() && site in awake
    fun setAwake(site: String, on: Boolean) {
        if (site.isBlank()) return
        if (on) { if (site !in awake) awake.add(site) } else awake.remove(site)
        saveSet("awake", awake)
    }

    // Elements hidden for good, per site: host -> CSS selectors (Menu › Hide).
    private val hiddenMap = HashMap<String, MutableList<String>>()
    /** Bumped when the hidden list changes, so screens showing it refresh. */
    val hiddenVersion = androidx.compose.runtime.mutableIntStateOf(0)

    private fun loadHidden() {
        val o = runCatching { JSONObject(sp.getString("hidden", "{}")!!) }.getOrDefault(JSONObject())
        o.keys().forEach { h ->
            val arr = o.optJSONArray(h) ?: return@forEach
            hiddenMap[h] = (0 until arr.length()).map { arr.getString(it) }.toMutableList()
        }
    }

    private fun saveHidden() {
        val o = JSONObject()
        hiddenMap.forEach { (h, list) -> if (list.isNotEmpty()) o.put(h, JSONArray(list)) }
        sp.edit { putString("hidden", o.toString()) }
        hiddenVersion.intValue++
    }

    fun hiddenFor(host: String): List<String> = hiddenMap[host].orEmpty()
    fun hiddenAll(): Map<String, List<String>> = hiddenMap
    fun addHidden(host: String, selector: String) {
        val list = hiddenMap.getOrPut(host) { mutableListOf() }
        if (selector !in list) { list += selector; saveHidden() }
    }
    fun removeHidden(host: String, selector: String) { if (hiddenMap[host]?.remove(selector) == true) saveHidden() }
    fun clearHidden(host: String) { if (hiddenMap.remove(host) != null) saveHidden() }
    fun forgetHidden(keep: (String) -> Boolean) { if (hiddenMap.keys.removeAll { !keep(it) }) saveHidden() }

    private val touched by lazy { loadSet("fireTouched").toMutableSet() }
    fun touch(domain: String) { if (domain.isNotBlank() && touched.add(domain)) saveSet("fireTouched", touched) }
    fun touchedSites(): Set<String> = touched.toSet()
    fun clearTouched() { touched.clear(); saveSet("fireTouched", touched) }

    // Per-site zoom
    private val zoom = mutableMapOf<String, Float>()
    private fun loadZoom() {
        val o = runCatching { JSONObject(sp.getString("zoom", "{}")!!) }.getOrDefault(JSONObject())
        o.keys().forEach { zoom[it] = o.getDouble(it).toFloat() }
    }

    fun zoomFor(host: String) = zoom[host] ?: 1f
    fun zoomHosts(): Set<String> = zoom.keys.toSet()
    fun forgetZoom(keep: (String) -> Boolean) {
        zoom.keys.removeAll { !keep(it) }
        val o = JSONObject(); zoom.forEach { (k, v) -> o.put(k, v.toDouble()) }
        sp.edit { putString("zoom", o.toString()) }
    }
    fun setZoom(host: String, z: Float) {
        if (z == 1f) zoom.remove(host) else zoom[host] = z
        val o = JSONObject(); zoom.forEach { (k, v) -> o.put(k, v.toDouble()) }
        sp.edit { putString("zoom", o.toString()) }
    }
}
