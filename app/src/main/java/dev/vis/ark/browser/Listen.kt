package dev.vis.ark.browser

import dev.vis.ark.t
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Reading mode › Listen: the article read aloud with Android's own text-to-speech voice, one sentence at a
 * time. It has the usual media controls (notification, lock screen, headset buttons, watches), pauses for
 * calls and other audio, and stops when the reader closes or the tab goes somewhere else.
 */
object Listen {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var ctx: Context
    private var tts: TextToSpeech? = null
    private var ready = false
    private var session: android.media.session.MediaSession? = null
    private var focus: AudioFocusRequest? = null
    private var pausedForFocus = false
    private var sentences: List<String> = emptyList()

    /** The tab being read; null when nothing is. */
    var tab by mutableStateOf<Tab?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    var index by mutableIntStateOf(0)
        private set
    val count get() = sentences.size
    val active get() = tab != null

    fun start(c: Context, t: Tab) {
        ctx = c.applicationContext
        if (tab === t) { if (!playing) play(); return }
        stop()
        if (!t.requestText { o ->
                main.post {
                    val text = o.optString("text")
                    val list = split(text)
                    if (list.isEmpty()) { Browser.host?.snack("There's nothing here to read aloud".t); return@post }
                    sentences = list; index = 0; tab = t
                    engine { ok -> if (ok) play() else { Browser.host?.snack("No text-to-speech voice is installed".t); stop() } }
                }
            }) Browser.host?.snack("Can't read this page aloud".t)
    }

    private fun split(text: String): List<String> =
        text.split(Regex("\\n+")).flatMap { Regex("(?<=[.!?…])\\s+").split(it.trim()) }
            .map { it.trim() }.filter { it.length > 1 }
            .flatMap { s -> if (s.length <= 3_000) listOf(s) else s.chunked(3_000) }

    private fun engine(cb: (Boolean) -> Unit) {
        if (tts != null && ready) { cb(true); return }
        tts = TextToSpeech(ctx) { status ->
            main.post {
                ready = status == TextToSpeech.SUCCESS
                if (!ready) { runCatching { tts?.shutdown() }; tts = null }
                if (ready) {
                    tts?.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String?) {}
                        override fun onDone(id: String?) { main.post { if (playing && id == "s$index") next(auto = true) } }
                        @Deprecated("Deprecated in Java") override fun onError(id: String?) { main.post { if (playing) next(auto = true) } }
                    })
                }
                cb(ready)
            }
        }
    }

    fun play() {
        if (tab == null || sentences.isEmpty()) return
        if (!requestFocus()) return
        playing = true
        speak()
        update()
    }

    private fun speak() {
        val s = sentences.getOrNull(index) ?: run { stop(); return }
        tts?.speak(s, TextToSpeech.QUEUE_FLUSH, Bundle(), "s$index")
    }

    fun pause() {
        playing = false
        tts?.stop()
        update()
        // Paused: the notification stays, but Ark no longer needs to run in the foreground.
        if (serviceUp) runCatching { ctx.startService(Intent(ctx, MediaService::class.java).setAction("l_refresh")) }
    }

    fun toggle() = if (playing) pause() else play()

    fun next(auto: Boolean = false) {
        if (index >= sentences.size - 1) { if (auto) stop() else return; return }
        index++
        if (playing) speak()
        update()
    }

    fun previous() {
        index = (index - 1).coerceAtLeast(0)
        if (playing) speak()
        update()
    }

    fun stop() {
        playing = false
        tab = null
        sentences = emptyList(); index = 0
        runCatching { tts?.stop() }
        abandonFocus()
        session?.run { isActive = false; release() }
        session = null
        if (::ctx.isInitialized) {
            if (!Media.isPlaying) runCatching { ctx.stopService(Intent(ctx, MediaService::class.java)) }
            runCatching { ctx.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID) }
            serviceUp = false
        }
    }

    /** The tab went somewhere else, closed, or left reading mode. */
    fun tabChanged(t: Tab) { if (tab === t) stop() }

    // ---------------------------------------------------------------- audio focus

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        main.post {
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS -> { pausedForFocus = false; if (playing) pause(); abandonFocus() }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> if (playing) { pausedForFocus = true; pause() }
                AudioManager.AUDIOFOCUS_GAIN -> if (pausedForFocus) { pausedForFocus = false; play() }
            }
        }
    }

    private fun requestFocus(): Boolean {
        if (focus != null) return true
        val am = ctx.getSystemService(AudioManager::class.java) ?: return true
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener(focusListener).build()
        val ok = runCatching { am.requestAudioFocus(req) }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (ok) focus = req
        return ok
    }

    private fun abandonFocus() {
        val f = focus ?: return
        focus = null
        runCatching { ctx.getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(f) }
    }

    // ---------------------------------------------------------------- media controls

    const val NOTIFICATION_ID = 7_008

    private fun mediaSession(): android.media.session.MediaSession {
        session?.let { return it }
        val s = android.media.session.MediaSession(ctx, "Ark Listen")
        s.setCallback(object : android.media.session.MediaSession.Callback() {
            override fun onPlay() = play()
            override fun onPause() = pause()
            override fun onStop() = stop()
            override fun onSkipToNext() = next()
            override fun onSkipToPrevious() = previous()
        })
        val open = Intent(ctx, dev.vis.ark.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        s.setSessionActivity(PendingIntent.getActivity(ctx, 2, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        session = s
        return s
    }

    private var serviceUp = false

    private fun update() {
        val t = tab ?: return
        val s = mediaSession()
        s.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f).build(),
        )
        s.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, t.displayTitle).putString(MediaMetadata.METADATA_KEY_ARTIST, t.host).build())
        s.isActive = true
        if (playing && !serviceUp) runCatching { ctx.startForegroundService(Intent(ctx, MediaService::class.java).setAction("listen")) }.onSuccess { serviceUp = true }
        else runCatching { ctx.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification()) }
    }

    private fun action(icon: Int, label: String, code: String): Notification.Action {
        val pi = PendingIntent.getService(ctx, code.hashCode(), Intent(ctx, MediaService::class.java).setAction(code), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(ctx, icon), label, pi).build()
    }

    fun notification(): Notification {
        val s = mediaSession()
        val t = tab
        val b = Notification.Builder(ctx, Media.CHANNEL)
            .setSmallIcon(dev.vis.ark.R.drawable.ic_stat_ark)
            .setContentTitle(t?.displayTitle ?: "Listening".t)
            .setContentText("Reading aloud · %s".t(t?.host.orEmpty()))
            .setOngoing(playing)
            .setContentIntent(s.controller.sessionActivity)
            .setDeleteIntent(PendingIntent.getService(ctx, 19, Intent(ctx, MediaService::class.java).setAction("l_stop"), PendingIntent.FLAG_IMMUTABLE))
            .setStyle(Notification.MediaStyle().setMediaSession(s.sessionToken).setShowActionsInCompactView(0, 1, 2))
        b.addAction(action(android.R.drawable.ic_media_previous, "Previous sentence".t, "l_prev"))
        b.addAction(if (playing) action(android.R.drawable.ic_media_pause, "Pause".t, "l_pause") else action(android.R.drawable.ic_media_play, "Play".t, "l_play"))
        b.addAction(action(android.R.drawable.ic_media_next, "Next sentence".t, "l_next"))
        return b.build()
    }

    /** A notification button, through MediaService. Returns whether Listen still needs the foreground. */
    fun handle(action: String?): Boolean {
        when (action) {
            "l_play" -> play()
            "l_pause" -> pause()
            "l_next" -> next()
            "l_prev" -> previous()
            "l_stop" -> stop()
        }
        if (!playing) serviceUp = false
        return playing
    }
}
