package dev.vis.ark

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vis.ark.update.Updater
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UpdaterTest {
    private val releases = "https://github.com/visiuun/ark-browser/releases"
    private val page = "$releases/tag/v1.12.2"

    @Test fun apiDnsFailureUsesTheTaggedApkForEachDevice() {
        val builds = listOf(
            arrayOf("arm64-v8a", "armeabi-v7a") to "Ark.apk",
            arrayOf("armeabi-v7a") to "Ark-armeabi-v7a.apk",
            arrayOf("x86_64", "arm64-v8a") to "Ark-x86_64.apk",
        )
        for ((abis, name) in builds) {
            val release = Updater.fetchLatest(
                api = { throw UnknownHostException("api.github.com") },
                web = { Updater.releaseFromRedirect(page, abis) },
            )
            assertEquals(page, release.page)
            assertEquals("$releases/download/v1.12.2/$name", release.apkUrl)
            assertTrue(Updater.isNewer(release.version, "1.11.0"))
            assertFalse(Updater.isNewer(release.version, "1.12.2"))
        }
    }

    @Test fun apiSuccessKeepsMetadataAndSkipsTheWebsite() {
        val release = Updater.releaseFromRedirect(page, arrayOf("arm64-v8a")).copy(apkSize = 1234)
        assertEquals(release, Updater.fetchLatest(api = { release }, web = { error("Unexpected fallback") }))
    }

    @Test(expected = UnknownHostException::class)
    fun failureOfBothSourcesIsNotAnUpToDateResult() {
        Updater.fetchLatest(api = { error("HTTP 403") }, web = { throw UnknownHostException("github.com") })
    }

    @Test fun rejectsUnrelatedOrUnstableRedirects() {
        for (location in listOf(page.replace("github.com", "example.org"), page.replace("visiuun", "other"),
                page.replace("https:", "http:"), "$page-beta", "$page/extra", "$releases/latest")) {
            assertTrue(location, runCatching { Updater.releaseFromRedirect(location, arrayOf("arm64-v8a")) }.isFailure)
        }
    }

    @Test fun failedCheckCanRetryOnLaunchAfterFifteenMinutes() {
        val minute = 60_000L
        val day = 1440 * minute
        assertTrue(Updater.isDue(day, 0, 0))
        assertFalse(Updater.isDue(day + 14 * minute, 0, day))
        assertTrue(Updater.isDue(day + 15 * minute, 0, day))
        assertFalse(Updater.isDue(day + 30 * minute, day + minute, day))
        assertTrue(Updater.isDue(day * 2, day, 0))
    }
}
