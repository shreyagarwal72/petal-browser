package dev.vis.ark.data

import dev.vis.ark.t
import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Settings › Backup: one file, locked with a password, holding settings, profiles, spaces and pins, the
 * addresses of open tabs, history, and saved passwords, cards and addresses. Website cookies and sign-ins
 * aren't in it. The password never leaves the phone and can't be recovered: without it the file is noise.
 *
 * File: "ARKB" 1 · salt (16) · iv (12) · AES-256-GCM(gzip(JSON)), the key derived with PBKDF2-SHA256.
 */
object Backup {
    private val MAGIC = byteArrayOf('A'.code.toByte(), 'R'.code.toByte(), 'K'.code.toByte(), 'B'.code.toByte(), 1)
    private const val ROUNDS = 210_000

    private fun <T> onMain(f: () -> T): T? {
        var r: T? = null
        val done = java.util.concurrent.CountDownLatch(1)
        android.os.Handler(android.os.Looper.getMainLooper()).post { r = runCatching(f).getOrNull(); done.countDown() }
        done.await(10, java.util.concurrent.TimeUnit.SECONDS)
        return r
    }

    class WrongPassword : Exception("That password doesn't open this backup".t)

    private fun key(password: CharArray, salt: ByteArray): SecretKeySpec {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return SecretKeySpec(f.generateSecret(PBEKeySpec(password, salt, ROUNDS, 256)).encoded, "AES")
    }

    private fun tabsFile(ctx: Context, profile: Int) = AtomicFile(File(File(ctx.filesDir, Profiles.sessionDir(profile)), "tabs.json"))

    /** Builds the encrypted file. Blocking: call off the main thread (after Browser.saveNow). */
    fun export(ctx: Context, password: String): ByteArray {
        Profiles.load(); Spaces.load()
        val profiles = JSONArray()
        Profiles.list.forEach { p ->
            val tabs = JSONArray()
            runCatching { JSONObject(String(tabsFile(ctx, p.id).readFully())).getJSONArray("tabs") }.getOrNull()?.let { a ->
                for (i in 0 until a.length()) a.getJSONObject(i).let { t -> tabs.put(JSONObject().put("url", t.optString("url")).put("title", t.optString("title")).put("space", t.optInt("space"))) }
            }
            profiles.put(JSONObject().put("id", p.id).put("name", p.name).put("color", p.color).put("symbol", p.symbol).put("locked", p.locked).put("tabs", tabs).put("history", HistoryStore.dump(ctx, p.id)))
        }
        val o = JSONObject()
            .put("ark", dev.vis.ark.BuildConfig.VERSION_NAME)
            .put("created", System.currentTimeMillis())
            .put("prefs", Prefs.exportAll())
            .put("vault", Vault.toJson())
            .put("profiles", profiles)
        val plain = ByteArrayOutputStream().also { b -> GZIPOutputStream(b).use { it.write(o.toString().toByteArray(Charsets.UTF_8)) } }.toByteArray()
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(password.toCharArray(), salt), GCMParameterSpec(128, iv))
        return MAGIC + salt + iv + c.doFinal(plain)
    }

    /**
     * Restores a backup: settings are replaced, passwords and history are merged, and the backed-up tabs are
     * added to each profile's tabs. Blocking; Ark restarts afterwards. Returns a short summary.
     */
    fun restore(ctx: Context, data: ByteArray, password: String): String {
        if (data.size < MAGIC.size + 28 || !data.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) error("This isn't an Ark backup file".t)
        var at = MAGIC.size
        val salt = data.copyOfRange(at, at + 16); at += 16
        val iv = data.copyOfRange(at, at + 12); at += 12
        val plain = runCatching {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(password.toCharArray(), salt), GCMParameterSpec(128, iv))
            c.doFinal(data, at, data.size - at)
        }.getOrElse { throw WrongPassword() }
        val o = JSONObject(GZIPInputStream(ByteArrayInputStream(plain)).use { String(it.readBytes(), Charsets.UTF_8) })

        // This phone's profiles stay as they are; the backup's are matched to them by name (or added).
        o.optJSONObject("prefs")?.let { p -> p.remove("profiles"); p.remove("profile"); Prefs.importAll(p) }
        Profiles.load()
        // Saved passwords are read on the main thread while pages autofill; change them there too.
        var saved = 0
        val vault = o.optJSONObject("vault")
        if (vault != null) {
            val done = java.util.concurrent.CountDownLatch(1)
            android.os.Handler(android.os.Looper.getMainLooper()).post { saved = runCatching { Vault.importJson(vault) }.getOrDefault(0); done.countDown() }
            done.await(30, java.util.concurrent.TimeUnit.SECONDS)
        }
        var tabCount = 0
        val profiles = o.optJSONArray("profiles") ?: JSONArray()
        for (i in 0 until profiles.length()) {
            val p = profiles.getJSONObject(i)
            val name = p.optString("name").ifBlank { if (p.optInt("id") == 0) "Personal" else "Restored" }
            val id = Profiles.list.firstOrNull { it.name.equals(name, true) }?.id
                ?: (if (p.optInt("id") == 0) 0 else null)
                // A profile the backup brings along keeps its symbol and its lock.
                ?: onMain {
                    Profiles.add(name, p.optInt("color", 0xFF3F6FD8.toInt()))
                        ?.also { Profiles.update(it.copy(symbol = p.optString("symbol"), locked = p.optBoolean("locked"))) }?.id
                } ?: 0
            p.optJSONArray("history")?.let { HistoryStore.merge(ctx, id, it) }
            val tabs = p.optJSONArray("tabs") ?: continue
            if (tabs.length() == 0) continue
            // Added after the tabs this profile already has on this phone.
            File(ctx.filesDir, Profiles.sessionDir(id)).mkdirs()
            val f = tabsFile(ctx, id)
            val index = runCatching { JSONObject(String(f.readFully())) }.getOrNull() ?: JSONObject().put("tabs", JSONArray()).put("current", -1)
            val list = index.getJSONArray("tabs")
            var next = System.currentTimeMillis() + 1_000
            for (j in 0 until tabs.length()) {
                val t = tabs.getJSONObject(j)
                if (t.optString("url").isBlank()) continue
                list.put(JSONObject().put("id", next++).put("url", t.optString("url")).put("title", t.optString("title")).put("desktop", false).put("space", t.optInt("space")))
                tabCount++
            }
            val out = f.startWrite()
            runCatching { out.write(index.toString().toByteArray()); f.finishWrite(out) }.onFailure { f.failWrite(out) }
        }
        return listOfNotNull(
            "settings",
            if (saved > 0) "%s saved passwords, cards and addresses".t(saved) else null,
            if (tabCount > 0) "%s tabs".t(tabCount) else null,
            "history",
        ).joinToString(", ")
    }
}
