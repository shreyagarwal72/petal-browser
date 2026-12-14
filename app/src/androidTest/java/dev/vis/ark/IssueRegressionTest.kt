package dev.vis.ark

import androidx.compose.ui.geometry.Offset
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vis.ark.browser.PickedFiles
import dev.vis.ark.ui.spinDelta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class IssueRegressionTest {
    @Test fun pickerKeepsBothFilesWithTheSameName() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(ctx.cacheDir, UUID.randomUUID().toString())
        try {
            val uris = Array(2) { i ->
                val source = File(dir, "$i/backup.txt")
                source.parentFile!!.mkdirs()
                source.writeText("backup $i")
                FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", source)
            }
            val copies = PickedFiles.copySelection(ctx, uris, File(dir, "out"))
            assertEquals(2, copies.size)
            copies.forEachIndexed { i, uri ->
                assertEquals("file", uri.scheme)
                val file = File(uri.path!!)
                assertEquals("backup.txt", file.name)
                assertEquals("backup $i", file.readText())
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun spinnerTracksTheRimAndIgnoresSwipesThroughTheHub() {
        val right = Offset(80f, 0f)
        val bottom = Offset(0f, 80f)
        assertEquals(90f, spinDelta(right, bottom, 10f), 0.01f)
        assertEquals(-90f, spinDelta(bottom, right, 10f), 0.01f)
        assertEquals(0f, spinDelta(right, -right, 10f), 0f)
        assertEquals(0f, spinDelta(Offset.Zero, right, 10f), 0f)
        assertTrue(spinDelta(Offset(-80f, 1f), Offset(-80f, -1f), 10f) in 1f..2f)
    }
}
