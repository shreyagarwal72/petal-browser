package dev.vis.ark.data

import dev.vis.ark.t

/**
 * Parts of a site that can be switched off in Site Settings (Shorts, recommendations…). Each one is a list of CSS
 * selectors, hidden the same way as elements picked with Menu › Hide: before the page draws.
 */
object SiteFocus {
    class Option(val id: String, val label: () -> String, val selectors: List<String>)

    private val sites = mapOf(
        "youtube.com" to listOf(
            Option("youtube.shorts", { "Hide Shorts".t }, listOf(
                "ytm-reel-shelf-renderer", "ytm-shorts-lockup-view-model", "ytm-shorts-lockup-view-model-v2", "grid-shelf-view-model:has(a[href^=\"/shorts/\"])",
                "ytm-rich-section-renderer:has(a[href^=\"/shorts/\"])", "ytm-pivot-bar-item-renderer:has(.pivot-shorts)",
                "ytm-video-with-context-renderer:has(a[href^=\"/shorts/\"])",
                "ytd-reel-shelf-renderer", "ytd-rich-section-renderer:has(a[href^=\"/shorts/\"])", "ytd-guide-entry-renderer:has(a[title=\"Shorts\"])",
                "ytd-mini-guide-entry-renderer[aria-label=\"Shorts\"]", "ytd-video-renderer:has(a[href^=\"/shorts/\"])",
            )),
            Option("youtube.related", { "Hide recommendations".t }, listOf(
                "ytm-item-section-renderer[section-identifier=\"related-items\"]", "ytm-browse:has(ytm-rich-grid-renderer) ytm-rich-grid-renderer",
                "ytd-browse[page-subtype=\"home\"] ytd-rich-grid-renderer", "#related", ".ytp-ce-element", ".ytp-endscreen-content", ".videowall-endscreen",
            )),
            Option("youtube.comments", { "Hide comments".t }, listOf(
                "ytm-comments-entry-point-header-renderer", "ytm-item-section-renderer[section-identifier=\"comments-entry-point\"]", "ytm-comment-section-renderer", "#comments",
            )),
            Option("youtube.thumbs", { "Hide thumbnails".t }, listOf(
                ".media-item-thumbnail-container", ".video-thumbnail-container-large", "ytd-thumbnail", "yt-thumbnail-view-model",
            )),
        ),
    )

    fun optionsFor(site: String): List<Option> = sites[site].orEmpty()
    private fun on(): List<String> = Prefs.siteFocus.split(',').filter { it.isNotBlank() }
    fun isOn(o: Option) = o.id in on()
    fun set(o: Option, want: Boolean) { Prefs.siteFocus = (on() - o.id).let { if (want) it + o.id else it }.joinToString(",") }

    /** Site → selectors for everything switched on. */
    fun rules(): Map<String, List<String>> {
        val ids = on()
        return sites.mapValues { (_, l) -> l.filter { it.id in ids }.flatMap { it.selectors } }.filterValues { it.isNotEmpty() }
    }
}
