package dev.vis.ark.data

import dev.vis.ark.t
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject

/**
 * Browser profiles: up to five, each with its own open tabs, history, cookies, site storage and website
 * permissions, so being signed in somewhere in one profile doesn't sign you in in another. "Personal" (id 0)
 * is the profile every Ark install already had. Private tabs stay private in every profile.
 */
object Profiles {
    /**
     * What a profile shows as its picture: a photo ([photo] is when it was last set, 0 = none), otherwise its
     * [symbol] (one emoji or character) on its colour, otherwise the first letter of its name. A [locked]
     * profile asks for the phone's fingerprint, face or screen lock before it opens, and again after Ark was left.
     */
    data class Profile(val id: Int, val name: String, val color: Int, val photo: Long = 0, val locked: Boolean = false, val symbol: String = "")

    const val MAX = 5
    val list = mutableStateListOf<Profile>()
    private var loaded = false

    fun load() {
        if (loaded) return
        loaded = true
        val arr = runCatching { JSONArray(Prefs.getString("profiles") ?: "[]") }.getOrDefault(JSONArray())
        for (i in 0 until arr.length()) arr.getJSONObject(i).run { list += Profile(getInt("id"), optString("name"), optInt("color"), optLong("photo"), optBoolean("locked"), optString("symbol")) }
        if (list.none { it.id == 0 }) list.add(0, Profile(0, "Personal", 0xFF8E3F63.toInt()))
        if (list.none { it.id == Prefs.profile }) Prefs.profile = 0
    }

    private fun save() {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("color", it.color).put("photo", it.photo).put("locked", it.locked).put("symbol", it.symbol)) }
        Prefs.putString("profiles", arr.toString())
    }

    val current: Profile get() { load(); return list.firstOrNull { it.id == Prefs.profile } ?: list.first() }

    /** GeckoView's storage container for a profile: cookies, storage and permissions are kept apart per container. */
    fun contextId(id: Int = Prefs.profile): String? = if (id == 0) null else "ark-profile-$id"

    fun sessionDir(id: Int) = if (id == 0) "session" else "session-p$id"
    fun historyDb(id: Int) = if (id == 0) "history.db" else "history-p$id.db"

    fun add(name: String, color: Int): Profile? {
        load()
        if (list.size >= MAX) return null
        val p = Profile((list.maxOfOrNull { it.id } ?: 0) + 1, name.trim().ifBlank { "Profile".t }, color)
        list += p; save()
        return p
    }

    fun update(p: Profile) { val i = list.indexOfFirst { it.id == p.id }; if (i >= 0) { list[i] = p; save() } }

    /** Removes a profile that isn't in use, with its tabs, history, cookies and site data. */
    fun delete(ctx: android.content.Context, id: Int) {
        if (id == 0 || id == Prefs.profile) return
        list.removeAll { it.id == id }; save()
        contextId(id)?.let { c -> runCatching { dev.vis.ark.browser.Engine.runtime.storageController.clearDataForSessionContext(c) } }
        kotlin.concurrent.thread {
            java.io.File(ctx.filesDir, sessionDir(id)).deleteRecursively()
            java.io.File(ctx.cacheDir, "thumbs-p$id").deleteRecursively()
            ctx.deleteDatabase(historyDb(id))
            photoFile(ctx, id).delete()
        }
    }

    // ------------------------------------------------------------------ pictures

    /** A profile's picture: a small square JPEG in Ark's own storage, so it stays when the original is deleted. */
    fun photoFile(ctx: android.content.Context, id: Int) = java.io.File(ctx.filesDir, "avatars/$id.jpg")

    private const val PHOTO_PX = 256

    /**
     * Copies a picked image in as the profile's picture: turned upright, cut to the middle square and scaled to
     * 256 px. Call off the main thread. Returns the time to store in [Profile.photo], or null if it can't be read.
     */
    fun importPhoto(ctx: android.content.Context, id: Int, uri: android.net.Uri): Long? = runCatching {
        val src = decode(ctx, uri) ?: return null
        val side = minOf(src.width, src.height)
        val square = android.graphics.Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
        val out = if (side > PHOTO_PX) android.graphics.Bitmap.createScaledBitmap(square, PHOTO_PX, PHOTO_PX, true) else square
        val f = photoFile(ctx, id).apply { parentFile?.mkdirs() }
        val tmp = java.io.File(f.path + ".tmp")
        tmp.outputStream().use { out.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
        if (!tmp.renameTo(f)) { tmp.delete(); return null }
        System.currentTimeMillis()
    }.getOrNull()

    /** Decodes no bigger than needed. Android 9+ also applies the photo's rotation. */
    private fun decode(ctx: android.content.Context, uri: android.net.Uri): android.graphics.Bitmap? {
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            val source = android.graphics.ImageDecoder.createSource(ctx.contentResolver, uri)
            return android.graphics.ImageDecoder.decodeBitmap(source) { d, info, _ ->
                val side = minOf(info.size.width, info.size.height)
                if (side > PHOTO_PX * 2) {
                    val k = side / (PHOTO_PX * 2)
                    d.setTargetSize(info.size.width / k, info.size.height / k)
                }
                d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= PHOTO_PX * 2) sample *= 2
        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        return ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) }
    }

    fun removePhoto(ctx: android.content.Context, id: Int) { photoFile(ctx, id).delete() }
}
