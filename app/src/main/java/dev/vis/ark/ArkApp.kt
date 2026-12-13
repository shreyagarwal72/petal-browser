package dev.vis.ark

import android.app.Application
import android.content.ComponentCallbacks2
import android.os.Build
import android.os.StrictMode
import dev.vis.ark.browser.Browser
import dev.vis.ark.browser.Engine
import dev.vis.ark.data.HistoryStore
import dev.vis.ark.data.Prefs
import dev.vis.ark.data.SessionStore
import dev.vis.ark.net.Net

class ArkApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Debug builds log any disk or network access on the main thread, the usual cause of dropped frames.
        if (BuildConfig.DEBUG) StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().detectNetwork().detectCustomSlowCalls().penaltyLog().build(),
        )
        // GeckoView runs pages, the GPU and extensions in processes of their own, and each of them creates this
        // class too. Only the app's own process starts the engine.
        if (!isMainProcess()) return
        // Start the engine here, before Android has even created the activity: Gecko loads its libraries on
        // its own thread while the window is being set up, instead of after it.
        Prefs.init(this)
        Lang.apply(this)
        HistoryStore.init(this)
        Net.init(this)
        runCatching { Engine.init(this) }
    }

    private fun isMainProcess(): Boolean =
        if (Build.VERSION.SDK_INT >= 28) getProcessName() == packageName else !isGeckoChild()

    /** Android 8.x: GeckoView's child processes are named "<package>:<name>". */
    private fun isGeckoChild(): Boolean = runCatching {
        java.io.File("/proc/self/cmdline").readText().trimEnd('\u0000').contains(':')
    }.getOrDefault(false)

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (!Engine.isReady) return
        // Tab previews and decoded pictures come back from disk; let them go as soon as Ark isn't on screen.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) { SessionStore.trimMemory(); Net.trimMemory() }
        // The phone is short of memory: every page that can be brought back later goes to sleep now, which is
        // far cheaper than Android killing Ark and starting it from nothing next time.
        val short = level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
        if (short) Browser.sleepCheck(2)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (!Engine.isReady) return
        SessionStore.trimMemory(); Net.trimMemory()
        Browser.sleepCheck(2)
    }
}
