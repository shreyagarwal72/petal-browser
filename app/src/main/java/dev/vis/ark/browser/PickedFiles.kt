package dev.vis.ark.browser

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import org.mozilla.geckoview.GeckoSession
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

/** GeckoView's file prompt needs readable paths. A picker grant only permits reading through
 * ContentResolver, even when the provider happens to expose a filesystem path. */
internal object PickedFiles {
    private val io = Executors.newSingleThreadExecutor()
    private val sessions = mutableMapOf<GeckoSession, File>()

    private fun root(context: Context) = File(context.cacheDir, "picked-files")

    // Queued before the first selection. No file inputs survive a process restart.
    fun cleanOnStart(context: Context) {
        io.execute { root(context).deleteRecursively() }
    }

    fun release(session: GeckoSession) {
        val dir = sessions.remove(session) ?: return
        io.execute { dir.deleteRecursively() }
    }

    fun prepare(context: Context, session: GeckoSession, uris: Array<Uri>, done: (Array<Uri>?) -> Unit) {
        val dir = sessions.getOrPut(session) { File(root(context), UUID.randomUUID().toString()) }
        io.execute {
            val batch = File(dir, UUID.randomUUID().toString())
            val files = runCatching { copySelection(context, uris, batch) }.getOrNull()
            android.os.Handler(context.mainLooper).post {
                if (sessions[session] === dir && session.isOpen && files != null) {
                    done(files)
                } else {
                    io.execute { batch.deleteRecursively() }
                    done(null)
                }
            }
        }
    }

    internal fun copySelection(context: Context, uris: Array<Uri>, batch: File): Array<Uri> {
        val resolver = context.contentResolver
        return Array(uris.size) { index ->
            val uri = uris[index]
            require(uri.scheme == "content")
            if (DocumentsContract.isTreeUri(uri)) return@Array uri
            val name = runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull()?.substringAfterLast('/')?.substringAfterLast('\\')
                ?.takeIf { it.isNotBlank() && it != "." && it != ".." && '\u0000' !in it }
            val filename = name ?: MimeTypeMap.getSingleton().getExtensionFromMimeType(resolver.getType(uri))
                ?.let { "upload.$it" } ?: "upload"
            // Keep the original extension and allow two documents with the same display name.
            val folder = File(batch, index.toString())
            check(folder.mkdirs())
            val file = File(folder, filename)
            checkNotNull(resolver.openInputStream(uri)).use { input ->
                file.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
            }
            Uri.fromFile(file)
        }
    }
}

internal fun GeckoSession.closeWithFiles() {
    PickedFiles.release(this)
    close()
}
