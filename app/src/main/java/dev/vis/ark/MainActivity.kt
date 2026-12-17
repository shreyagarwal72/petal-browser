package dev.vis.ark

import android.app.PictureInPictureParams
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.vis.ark.browser.Browser
import dev.vis.ark.browser.Downloads
import dev.vis.ark.browser.Engine
import dev.vis.ark.browser.Fire
import dev.vis.ark.browser.Host
import dev.vis.ark.browser.Notifier
import dev.vis.ark.data.HistoryStore
import dev.vis.ark.data.Prefs
import dev.vis.ark.data.Profiles
import dev.vis.ark.ui.ArkRoot
import dev.vis.ark.ui.theme.PetalTheme
import dev.vis.ark.ui.Snack
import java.io.File

class MainActivity : ComponentActivity(), Host {
    companion object {
        private val LOCK_DELAYS = longArrayOf(0, 60_000, 300_000, 900_000, 1_800_000)
        const val ACTION_WEB_NOTIFICATION = "dev.vis.ark.WEB_NOTIFICATION"
        var snack by mutableStateOf<Snack?>(null)
        /** Text to pre-fill into a freshly opened search sheet (from share / process text). */
        var pendingSearch by mutableStateOf<String?>(null)
        var inPip by mutableStateOf(false)
        /** Set when the "update available" notification is tapped: Root opens Settings. */
        var pendingUpdate by mutableStateOf(false)
        /** App lock or a locked profile: true while Ark is covered and waiting for a fingerprint, face or screen-lock check. */
        var locked by mutableStateOf(false)
        /** Bumped each time another app hands Ark a link or text to open: Root clears any sheet covering the new tab. */
        var openedFromIntent by mutableStateOf(0)
        /** Ark was started to open a link (not from the launcher), so it shouldn't open into the empty search sheet. */
        var launchedWithLink = false

        private val LINK_ACTIONS = setOf(Intent.ACTION_VIEW, Intent.ACTION_WEB_SEARCH, Intent.ACTION_SEARCH, Intent.ACTION_SEND, Intent.ACTION_PROCESS_TEXT)
    }

    /** A system sheet we opened ourselves (file picker, camera, voice) is up: coming back from it doesn't re-lock. */
    private var ownSheetOpen = false

    /** A picker opened from Ark's own screens (a profile's picture) is up, or has just closed. */
    fun ownSheet(open: Boolean) { ownSheetOpen = open }
    private var authInFlight = false
    private var authCb: ((Boolean) -> Unit)? = null
    private val credLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val cb = authCb; authCb = null; authInFlight = false
        cb?.invoke(res.resultCode == RESULT_OK)
    }

    private var permCb: ((Boolean) -> Unit)? = null
    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val cb = permCb; permCb = null
        cb?.invoke(res.isNotEmpty() && res.values.all { it })
    }

    private var fileCb: ((Array<Uri>?) -> Unit)? = null
    private var cameraUri: Uri? = null
    private val fileLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        ownSheetOpen = false
        val cb = fileCb; fileCb = null
        val data = res.data
        val uris: Array<Uri>? = when {
            res.resultCode != RESULT_OK -> null
            data?.clipData != null -> Array(data.clipData!!.itemCount) { data.clipData!!.getItemAt(it).uri }
            data?.data != null -> arrayOf(data.data!!)
            cameraUri != null -> arrayOf(cameraUri!!)
            else -> null
        }
        cameraUri = null
        cb?.invoke(uris)
    }

    // GeckoView launching system UI for a page: passkey and security-key sheets (Google's FIDO service
    // on Android 13 and older, or when the Credential Manager hands over to it), and similar.
    private var pendingGecko: org.mozilla.geckoview.GeckoResult<Intent>? = null
    private val geckoLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        ownSheetOpen = false
        val r = pendingGecko; pendingGecko = null
        if (res.resultCode == RESULT_OK) r?.complete(res.data ?: Intent()) else r?.completeExceptionally(Exception("Cancelled"))
    }

    // Passwords export: Android's "save as" picker.
    private var exportText: String? = null
    private val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        ownSheetOpen = false
        val text = exportText; exportText = null
        if (uri == null || text == null) return@registerForActivityResult
        runCatching { contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } }
            .onSuccess { snack("Passwords exported. Keep that file somewhere safe: anyone who opens it can read them.".t) }
            .onFailure { snack("Couldn't save the file".t) }
    }

    fun exportPasswords(csv: String) {
        exportText = csv
        ownSheetOpen = true
        runCatching { exportLauncher.launch("Ark passwords.csv") }.onFailure { ownSheetOpen = false; exportText = null }
    }

    // Encrypted backup: Android's "save as" and "open" pickers.
    private var backupBytes: ByteArray? = null
    private val backupSaveLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        ownSheetOpen = false
        val bytes = backupBytes; backupBytes = null
        if (uri == null || bytes == null) return@registerForActivityResult
        runCatching { contentResolver.openOutputStream(uri)?.use { it.write(bytes) } }
            .onSuccess { snack("Backup saved. Keep the password safe: it can't be recovered.".t) }
            .onFailure { snack("Couldn't save the backup".t) }
    }
    /** Saves a text file where the user picks (the bookmarks export). */
    fun saveTextFile(name: String, mime: String, text: String, done: String) {
        textToSave = text to done
        ownSheetOpen = true
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE, name)
        runCatching { textSaveLauncher.launch(i) }.onFailure { ownSheetOpen = false; textToSave = null }
    }
    private var textToSave: Pair<String, String>? = null
    private val textSaveLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        ownSheetOpen = false
        val (text, done) = textToSave ?: return@registerForActivityResult
        textToSave = null
        val uri = res.data?.data?.takeIf { res.resultCode == RESULT_OK } ?: return@registerForActivityResult
        runCatching { contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) } }
            .onSuccess { snack(done) }.onFailure { snack("Couldn't save the file".t) }
    }

    private var backupOpenCb: ((ByteArray?) -> Unit)? = null
    private val backupOpenLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        ownSheetOpen = false
        val cb = backupOpenCb; backupOpenCb = null
        cb?.invoke(uri?.let { u -> runCatching { contentResolver.openInputStream(u)?.use { it.readBytes() } }.getOrNull() })
    }

    fun saveBackup(bytes: ByteArray) {
        backupBytes = bytes
        ownSheetOpen = true
        val date = java.time.LocalDate.now().toString()
        runCatching { backupSaveLauncher.launch("Ark backup $date.arkbackup") }.onFailure { ownSheetOpen = false; backupBytes = null }
    }

    fun openBackup(cb: (ByteArray?) -> Unit) {
        backupOpenCb = cb
        ownSheetOpen = true
        runCatching { backupOpenLauncher.launch(arrayOf("*/*")) }.onFailure { ownSheetOpen = false; backupOpenCb = null; cb(null) }
    }

    /** Starts Ark again from scratch (after a restore, so everything reads the restored data). */
    fun restartArk() {
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: return
        startActivity(Intent.makeRestartActivityTask(launch.component))
        Runtime.getRuntime().exit(0)
    }

    private var voiceCb: ((String) -> Unit)? = null
    private val voiceLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        ownSheetOpen = false
        val text = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (text != null) voiceCb?.invoke(text)
        voiceCb = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Perf.mark("onCreate")
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // All four are already up when the process was started normally (ArkApp); these are no-ops then.
        Prefs.init(this)
        HistoryStore.init(this)
        dev.vis.ark.net.Net.init(this)
        Engine.init(this)
        Perf.mark("engine")
        Notifier.ensureChannels(this)
        Engine.runtime.webNotificationDelegate = Notifier
        Engine.runtime.activityDelegate = org.mozilla.geckoview.GeckoRuntime.ActivityDelegate { pi ->
            val r = org.mozilla.geckoview.GeckoResult<Intent>()
            runOnUiThread {
                pendingGecko?.completeExceptionally(Exception("Replaced"))
                pendingGecko = r
                ownSheetOpen = true
                runCatching { geckoLauncher.launch(androidx.activity.result.IntentSenderRequest.Builder(pi).build()) }
                    .onFailure { ownSheetOpen = false; pendingGecko = null; r.completeExceptionally(it) }
            }
            r
        }
        Engine.runtime.orientationController.delegate = object : org.mozilla.geckoview.OrientationController.OrientationDelegate {
            override fun onOrientationLock(aOrientation: Int): org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.AllowOrDeny> {
                lockOrientation(aOrientation); return org.mozilla.geckoview.GeckoResult.allow()
            }

            override fun onOrientationUnlock() = lockOrientation(null)
        }
        Engine.runtime.serviceWorkerDelegate = org.mozilla.geckoview.GeckoRuntime.ServiceWorkerDelegate { url ->
            val t = Browser.newTab(null)
            org.mozilla.geckoview.GeckoResult.fromValue(Browser.ensureSession(t).also { it.loadUri(url) })
        }
        Browser.host = this
        Browser.init(this)
        Engine.ensureAdBlocker(this)
        if (Prefs.darkenSites) window.decorView.postDelayed({ Engine.applyDarkReader() }, 1_500)
        if (wantsLock() || Prefs.handover) locked = true
        applyRecentsPrivacy()
        // Fire mode: a fresh start (not a re-creation of a running Ark) erases everything that isn't fireproofed.
        if (Prefs.forget && savedInstanceState == null) Fire.burn()
        // Opened with a link: don't flash the search sheet (which also offers the clipboard) while fire mode
        // finishes clearing and the link's tab is created.
        launchedWithLink = savedInstanceState == null && intent?.action in LINK_ACTIONS
        if (savedInstanceState == null) Fire.whenReady { handleIntent(intent) }
        Perf.mark("browser")
        if (Perf.on) window.decorView.post { Perf.mark("firstFrame") }
        setContent {
            PetalTheme {
                // Locked: nothing of the browser is composed at all, so no page, sheet or dialog can show through.
                if (!locked) ArkRoot(this)
                androidx.compose.animation.AnimatedVisibility(
                    Fire.burning,
                    enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(150)),
                    exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(450)),
                ) { dev.vis.ark.ui.BurnScreen() }
                if (locked) dev.vis.ark.ui.LockScreen(
                    // Only the profile is locked (not all of Ark): say which, and offer the others.
                    profile = Profiles.current.takeIf { !Prefs.appLock && it.locked },
                    onUnlock = { unlock() }, onLeave = { moveTaskToBack(true) }, onOther = { openProfile(it) },
                )
            }
        }
    }

    override fun onDestroy() {
        // Leaving Ark for good (swiped away, or closed by the system for the user) burns right away
        // instead of waiting for the next start.
        if (isFinishing && !isChangingConfigurations && Prefs.forget) Fire.burn()
        super.onDestroy()
    }

    override fun onStart() {
        super.onStart()
        Browser.onForeground()
        // The app lock can wait a while after Ark is left before it asks again.
        if (!locked && leftAt > 0 && Prefs.appLock && !Profiles.current.locked &&
            android.os.SystemClock.elapsedRealtime() - leftAt >= LOCK_DELAYS[Prefs.lockAfter.coerceIn(0, 4)]) locked = true
        leftAt = 0
        if (locked && !authInFlight) window.decorView.post { if (locked && !isFinishing) unlock() }
    }

    override fun onStop() {
        super.onStop()
        // Ark is off screen: the page in front stops drawing and running timers, tabs are saved, and the save
        // is on disk before Android may freeze or kill the process. A system sheet the page asked for (file
        // picker, passkey, print) leaves the page as it is.
        if (!isChangingConfigurations) {
            Browser.onBackground(keepActive = ownSheetOpen || authInFlight || inPip)
            dev.vis.ark.data.SessionStore.flush()
        }
        if (wantsLock() && !authInFlight && !ownSheetOpen && !isChangingConfigurations) {
            val wait = Prefs.appLock && !Profiles.current.locked && Prefs.lockAfter in 1..4
            if (wait) leftAt = android.os.SystemClock.elapsedRealtime() else locked = true
        }
    }

    private var leftAt = 0L

    /** Leaving Ark covers it: the app lock is on, or the profile in use has its own lock. */
    private fun wantsLock() = Prefs.appLock || Profiles.current.locked

    /** With the app lock on, or in a locked profile, Android 13+ shows a blank card for Ark in Recents. */
    fun applyRecentsPrivacy() {
        // The screenshot restriction also blanks recordings, screen sharing and the Recents card.
        if (Prefs.noScreenshots) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!wantsLock())
    }

    /**
     * Switches to another profile; a locked one asks for a fingerprint, face or screen lock first (unless the
     * phone no longer has a screen lock to check against). [done] runs once the profile is open.
     */
    fun openProfile(p: Profiles.Profile, done: () -> Unit = {}) {
        val go = {
            Browser.switchProfile(p.id)
            locked = false
            applyRecentsPrivacy()
            done()
        }
        if (!p.locked || !canAuthenticate()) go() else authenticate("Unlock %s".t(p.name)) { ok -> if (ok) go() }
    }

    fun canAuthenticate(): Boolean = getSystemService(android.app.KeyguardManager::class.java)?.isDeviceSecure == true

    /** Fingerprint, face or the phone's PIN / pattern / password. */
    fun authenticate(title: String, subtitle: String? = null, cb: (Boolean) -> Unit) {
        if (authInFlight) return
        val km = getSystemService(android.app.KeyguardManager::class.java)
        if (km == null || !km.isDeviceSecure) { cb(false); return }
        authInFlight = true
        if (Build.VERSION.SDK_INT >= 30) {
            val b = android.hardware.biometrics.BiometricPrompt.Builder(this)
                .setTitle(title)
                .setAllowedAuthenticators(
                    android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK or
                        android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL,
                )
            if (subtitle != null) b.setSubtitle(subtitle)
            b.build().authenticate(android.os.CancellationSignal(), mainExecutor, object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) {
                    authInFlight = false; cb(true)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                    authInFlight = false; cb(false)
                }
            })
        } else {
            @Suppress("DEPRECATION")
            val i = km.createConfirmDeviceCredentialIntent(title, subtitle)
            if (i == null) { authInFlight = false; cb(true); return }
            authCb = cb
            runCatching { credLauncher.launch(i) }.onFailure { authInFlight = false; authCb = null; cb(false) }
        }
    }

    private fun unlock() {
        if (!wantsLock() && !Prefs.handover) { locked = false; return }
        // The phone's screen lock was removed, so there's nothing to check against: let the user in.
        if (!canAuthenticate()) { locked = false; Prefs.handover = false; snack(if (Prefs.appLock) "App lock is paused: your phone has no screen lock".t else "Profile lock is paused: your phone has no screen lock".t); return }
        // One check opens both: the app lock and the lock of the profile in use.
        authenticate(if (Prefs.appLock || !Profiles.current.locked) "Unlock Ark".t else "Unlock %s".t(Profiles.current.name)) { ok -> if (ok) { if (Prefs.handover) snack = null; locked = false; Prefs.handover = false } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Fire.whenReady { handleIntent(intent) }
    }

    private fun handleIntent(i: Intent?) {
        i ?: return
        // Locked to one tab: links and shortcuts from outside wait for the owner.
        if (Browser.handover) { snack("Ark is locked to this tab".t); return }
        if (i.action in LINK_ACTIONS) openedFromIntent++
        when (i.action) {
            Intent.ACTION_VIEW -> i.dataString?.let { Browser.newTab(it) }
            Intent.ACTION_WEB_SEARCH, Intent.ACTION_SEARCH -> i.getStringExtra("query")?.let { Browser.open(it, inNewTab = true) }
            Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT)?.let { txt ->
                val url = Regex("https?://\\S+").find(txt)?.value
                if (url != null) Browser.newTab(url) else Browser.open(txt, inNewTab = true)
            }
            Intent.ACTION_PROCESS_TEXT -> i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.let { Browser.open(it, inNewTab = true) }
            Intent.ACTION_ASSIST -> pendingSearch = ""
            ACTION_WEB_NOTIFICATION -> Notifier.click(i.getStringExtra("tag"))
            dev.vis.ark.update.Updater.ACTION_SHOW -> pendingUpdate = true
            "dev.vis.ark.NEW_TAB" -> pendingSearch = ""
            "dev.vis.ark.NEW_PRIVATE" -> pendingSearch = "\u0000private"
        }
    }

    override fun onPause() {
        super.onPause()
        Browser.saveNow()
    }

    /** Whether Ark currently handles web links. Refreshed every time the app comes back to the foreground. */
    var isDefaultBrowser by mutableStateOf(false)
        private set

    override fun onResume() {
        super.onResume()
        // An installed web app's window may have been answering for the browser; this one is in front again.
        Browser.host = this
        // Asking the package manager who the default browser is costs a few milliseconds of the first frame;
        // only Settings shows the answer, so it's looked up after the frame is out.
        window.decorView.post { isDefaultBrowser = checkDefaultBrowser() }
        dev.vis.ark.update.Updater.init(this)
        dev.vis.ark.update.Updater.checkIfDue()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 7) isDefaultBrowser = checkDefaultBrowser()
    }

    private fun checkDefaultBrowser(): Boolean {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = getSystemService(android.app.role.RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(android.app.role.RoleManager.ROLE_BROWSER) && rm.isRoleHeld(android.app.role.RoleManager.ROLE_BROWSER)) return true
        }
        // Some OEM settings apps change the default without going through RoleManager, so also ask the resolver.
        val probe = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE)
        val info = if (Build.VERSION.SDK_INT >= 33)
            packageManager.resolveActivity(probe, android.content.pm.PackageManager.ResolveInfoFlags.of(android.content.pm.PackageManager.MATCH_DEFAULT_ONLY.toLong()))
        else @Suppress("DEPRECATION") packageManager.resolveActivity(probe, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
        return info?.activityInfo?.packageName == packageName
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        Lang.apply(this, newConfig.locales[0])
        if (Engine.isReady) { Engine.runtime.configurationChanged(newConfig); Engine.applyDarkReader() }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Browser.fullscreen && Build.VERSION.SDK_INT >= 26 && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            runCatching { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()) }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
    }

    // ------------------------------------------------------------ Host

    override fun requestAndroidPermissions(perms: Array<String>, cb: (Boolean) -> Unit) {
        val missing = perms.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) { cb(true); return }
        permCb?.invoke(false)
        permCb = cb
        permLauncher.launch(missing.toTypedArray())
    }

    override fun pickFiles(mimeTypes: Array<String>, multiple: Boolean, capture: Boolean, cb: (Array<Uri>?) -> Unit) {
        fileCb?.invoke(null)
        fileCb = cb
        val get = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (mimeTypes.size == 1) mimeTypes[0] else "*/*"
            if (mimeTypes.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
        }
        val extras = mutableListOf<Intent>()
        val wantsImage = mimeTypes.any { it.startsWith("image") || it == "*/*" }
        if (wantsImage && packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
            val f = File(cacheDir, "capture_${System.currentTimeMillis()}.jpg")
            cameraUri = FileProvider.getUriForFile(this, "$packageName.files", f)
            extras += Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).putExtra(android.provider.MediaStore.EXTRA_OUTPUT, cameraUri)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        val launch = if (capture && extras.isNotEmpty()) extras[0] else Intent.createChooser(get, "Choose file".t).apply {
            if (extras.isNotEmpty()) putExtra(Intent.EXTRA_INITIAL_INTENTS, extras.toTypedArray())
        }
        val needCam = extras.isNotEmpty() && ContextCompat.checkSelfPermission(this, android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
        val go = { ownSheetOpen = true; runCatching { fileLauncher.launch(launch) }.onFailure { ownSheetOpen = false; fileCb = null; cb(null) } }
        if (needCam) requestAndroidPermissions(arrayOf(android.Manifest.permission.CAMERA)) { go() } else go()
    }

    override fun openExternal(uri: String): Boolean {
        val intent = runCatching {
            if (uri.startsWith("intent:")) Intent.parseUri(uri, Intent.URI_INTENT_SCHEME).apply { selector = null; component = null }
            else Intent(Intent.ACTION_VIEW, Uri.parse(uri))
        }.getOrNull() ?: return false
        intent.addCategory(Intent.CATEGORY_BROWSABLE)
        return try { startActivity(intent); true } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }
    }

    override fun setFullscreen(on: Boolean) {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            c.show(WindowInsetsCompat.Type.systemBars())
            lockOrientation(null)
        }
    }

    override fun lockOrientation(orientation: Int?) {
        requestedOrientation = when (orientation) {
            null -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else -> if (orientation in 0..14) orientation else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    override fun share(text: String?, url: String?) {
        val body = listOfNotNull(text?.takeIf { it.isNotBlank() && it != url }, url).joinToString("\n")
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body)
        if (text != null) i.putExtra(Intent.EXTRA_SUBJECT, text)
        runCatching { startActivity(Intent.createChooser(i, null)) }
    }

    override fun snack(message: String, action: String?, onAction: (() -> Unit)?) {
        runOnUiThread { snack = Snack(message, action, onAction) }
    }

    override fun verifyUser(title: String, cb: (Boolean) -> Unit) {
        if (!canAuthenticate()) { cb(true); return }
        ownSheetOpen = true
        authenticate(title) { ok -> ownSheetOpen = false; cb(ok) }
    }

    /** Android's print dialog (printers, or "Save as PDF") for a PDF that GeckoView rendered. */
    override fun printPdf(pdf: java.io.InputStream, title: String, done: (Boolean) -> Unit) {
        val pm = getSystemService(android.print.PrintManager::class.java)
        if (pm == null) { runCatching { pdf.close() }; done(false); snack("Printing isn't available".t); return }
        val file = File(cacheDir, "print.pdf")
        Thread {
            val ok = runCatching { pdf.use { i -> file.outputStream().use { i.copyTo(it) } } }.isSuccess
            runOnUiThread {
                if (!ok) { done(false); snack("Couldn't print this page".t); return@runOnUiThread }
                var finished = false
                val adapter = object : android.print.PrintDocumentAdapter() {
                    override fun onLayout(
                        old: android.print.PrintAttributes?, new: android.print.PrintAttributes?, signal: android.os.CancellationSignal?,
                        cb: LayoutResultCallback, extras: Bundle?,
                    ) {
                        if (signal?.isCanceled == true) { cb.onLayoutCancelled(); return }
                        val info = android.print.PrintDocumentInfo.Builder(title.take(60).ifBlank { "Page".t } + ".pdf")
                            .setContentType(android.print.PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build()
                        cb.onLayoutFinished(info, old != new)
                    }

                    override fun onWrite(
                        pages: Array<out android.print.PageRange>?, dest: android.os.ParcelFileDescriptor, signal: android.os.CancellationSignal?, cb: WriteResultCallback,
                    ) {
                        runCatching {
                            file.inputStream().use { i -> java.io.FileOutputStream(dest.fileDescriptor).use { i.copyTo(it) } }
                            cb.onWriteFinished(arrayOf(android.print.PageRange.ALL_PAGES))
                            finished = true
                        }.onFailure { cb.onWriteFailed(it.message) }
                    }

                    override fun onFinish() { done(finished) }
                }
                runCatching { pm.print(title.ifBlank { "Ark" }, adapter, null) }.onFailure { done(false); snack("Printing isn't available".t) }
            }
        }.start()
    }

    fun voice(cb: (String) -> Unit) {
        voiceCb = cb
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Search or say a website".t)
        ownSheetOpen = true
        runCatching { voiceLauncher.launch(i) }.onFailure { ownSheetOpen = false; snack("Voice input isn't available on this device".t) }
    }

    fun askNotificationsOnce() {
        if (Build.VERSION.SDK_INT >= 33 && !Prefs.askedNotifications) {
            Prefs.askedNotifications = true
            requestAndroidPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS)) {}
        }
    }

    fun addToHomeScreen(url: String, title: String) {
        val sm = getSystemService(android.content.pm.ShortcutManager::class.java)
        if (sm?.isRequestPinShortcutSupported != true) { snack("Your launcher doesn't support shortcuts".t); return }
        val info = android.content.pm.ShortcutInfo.Builder(this, "site-" + url.hashCode())
            .setShortLabel(title.ifBlank { url }.take(24))
            .setIcon(android.graphics.drawable.Icon.createWithResource(this, R.mipmap.ic_launcher))
            .setIntent(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse(url)))
            .build()
        sm.requestPinShortcut(info, null)
    }

    fun openDownloadsFolder() {
        val i = Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(i) }.onFailure { snack("Couldn't open the Downloads app".t) }
    }

    fun openDefaultBrowserSettings() {
        val i = if (Build.VERSION.SDK_INT >= 29) {
            val rm = getSystemService(android.app.role.RoleManager::class.java)
            if (rm.isRoleAvailable(android.app.role.RoleManager.ROLE_BROWSER) && !rm.isRoleHeld(android.app.role.RoleManager.ROLE_BROWSER)) {
                runCatching { startActivityForResult(rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_BROWSER), 7) }.onSuccess { return }
            }
            Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
        } else Intent(android.provider.Settings.ACTION_SETTINGS)
        runCatching { startActivity(i) }
    }

    fun downloadsDeps() = Downloads
}
