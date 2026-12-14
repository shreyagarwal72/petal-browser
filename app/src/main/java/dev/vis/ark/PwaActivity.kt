package dev.vis.ark

import android.app.ActivityManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.vis.ark.browser.Browser
import dev.vis.ark.browser.Engine
import dev.vis.ark.browser.Host
import dev.vis.ark.browser.Req
import dev.vis.ark.browser.Tab
import dev.vis.ark.browser.WebApps
import dev.vis.ark.browser.closeWithFiles
import dev.vis.ark.data.HistoryStore
import dev.vis.ark.data.Prefs
import dev.vis.ark.ui.ArcSheet
import dev.vis.ark.ui.ArkTheme
import dev.vis.ark.ui.ContextMenuContent
import dev.vis.ark.ui.MIcon
import dev.vis.ark.ui.PromptHost
import dev.vis.ark.ui.Sym
import org.mozilla.geckoview.GeckoView

/**
 * An installed web app's own window: the site's colours, a splash while it starts, its own back history, and
 * a button to open the page in Ark. Each app is its own entry in Recents.
 */
class PwaActivity : ComponentActivity(), Host {
    private var tab: Tab? = null
    private var app: WebApps.App? = null
    private var view: GeckoView? = null
    /** Ark's app lock covers web app windows too. */
    private var locked by mutableStateOf(false)
    private var ownSheet = false
    private var authBusy = false
    private var credCb: ((Boolean) -> Unit)? = null
    private val credLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val cb = credCb; credCb = null; authBusy = false; ownSheet = false
        cb?.invoke(res.resultCode == RESULT_OK)
    }

    private var permCb: ((Boolean) -> Unit)? = null
    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val cb = permCb; permCb = null
        cb?.invoke(res.isNotEmpty() && res.values.all { it })
    }
    private var fileCb: ((Array<Uri>?) -> Unit)? = null
    private val fileLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        ownSheet = false
        val cb = fileCb; fileCb = null
        val d = res.data
        cb?.invoke(
            when {
                res.resultCode != RESULT_OK -> null
                d?.clipData != null -> Array(d.clipData!!.itemCount) { d.clipData!!.getItemAt(it).uri }
                d?.data != null -> arrayOf(d.data!!)
                else -> null
            },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Prefs.init(this); HistoryStore.init(this); dev.vis.ark.net.Net.init(this); Engine.init(this)
        Browser.init(this)
        val a = WebApps.get(intent.getStringExtra("app") ?: intent.data?.host)
        if (a == null) { finish(); return }
        app = a
        Browser.host = this
        val bmp = WebApps.iconFile(this, a.id).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
        runCatching {
            @Suppress("DEPRECATION")
            setTaskDescription(ActivityManager.TaskDescription(a.name, bmp, a.theme ?: 0))
        }
        val t = Tab(System.currentTimeMillis(), false, intent.getStringExtra("url") ?: a.startUrl, initialTitle = a.name)
        t.appScope = a.scope
        // Its page's process died: start it again in the same window.
        t.onRecover = {
            view?.let { v -> if (v.session != null) v.releaseSession() }
            val s = Browser.openStandalone(t, t.url)
            view?.setSession(s)
        }
        tab = t
        Browser.openStandalone(t, t.url)
        locked = Prefs.appLock

        setContent {
            ArkTheme {
                val theme = a.theme?.let { Color(it) } ?: androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainer
                val onTheme = if (theme.luminance() > 0.5f) Color.Black else Color.White
                var splash by remember { mutableStateOf(true) }
                LaunchedEffect(t.progress, t.loading) { if (t.progress >= 70 || (!t.loading && t.progress >= 100)) splash = false }
                LaunchedEffect(Unit) { kotlinx.coroutines.delay(5_000); splash = false }
                val ctl = WindowCompat.getInsetsController(window, window.decorView)
                ctl.isAppearanceLightStatusBars = theme.luminance() > 0.5f

                BackHandler {
                    when {
                        Browser.prompts.isNotEmpty() -> Browser.prompts.firstOrNull()?.let { Browser.pop(it) }
                        t.canBack -> t.session?.goBack()
                        else -> finish()
                    }
                }
                Box(Modifier.fillMaxSize().background(theme)) {
                    Column(Modifier.fillMaxSize().imePadding()) {
                        if (!t.fullscreen) {
                            Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars))
                            Row(Modifier.fillMaxWidth().height(44.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                // A page outside the app (a sign-in, say) shows which site it is.
                                val away = !t.url.startsWith(a.scope) && t.url.startsWith("http")
                                Text(if (away) t.host else t.displayTitle, color = onTheme, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f), style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
                                IconButton(onClick = { Browser.newTab(t.url); openArk() }) { MIcon(Sym.OpenInBrowser, "Open in Ark".t, tint = onTheme) }
                            }
                            if (t.loading && !splash) LinearProgressIndicator(progress = { t.progress / 100f }, modifier = Modifier.fillMaxWidth().height(2.dp), color = onTheme, trackColor = theme)
                        }
                        AndroidView(
                            factory = { ctx -> GeckoView(ctx).also { v -> view = v; t.session?.let { v.setSession(it) } } },
                            modifier = Modifier.weight(1f).fillMaxWidth().navigationBarsPadding(),
                        )
                    }
                    // Splash: the app's icon on its own background, until the first page is mostly there.
                    AnimatedVisibility(splash, exit = fadeOut()) {
                        Box(Modifier.fillMaxSize().background(a.background?.let { Color(it) } ?: theme), contentAlignment = Alignment.Center) {
                            if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.size(112.dp).clip(RoundedCornerShape(28.dp)))
                            else Text(a.name, color = onTheme, style = androidx.compose.material3.MaterialTheme.typography.headlineMedium)
                        }
                    }
                    val ctxReq = Browser.prompts.firstOrNull() as? Req.Context
                    ArcSheet(ctxReq != null, onDismiss = { ctxReq?.let { Browser.pop(it) } }) {
                        ctxReq?.let { r -> ContextMenuContent(r.tab, r.el, onDone = { Browser.pop(r) }) }
                    }
                    PromptHost()
                    if (locked) Box(Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
                        androidx.compose.material3.FilledTonalButton(onClick = { unlock() }) { MIcon(Sym.Fingerprint, null); Spacer(Modifier.size(8.dp)); Text("Unlock".t) }
                    }
                }
            }
        }
    }

    override fun onResume() { super.onResume(); Browser.host = this; tab?.session?.setActive(true) }

    override fun onStart() {
        super.onStart()
        if (locked && !authBusy) window.decorView.post { if (locked) unlock() }
    }

    override fun onStop() {
        super.onStop()
        if (Prefs.appLock && !ownSheet && !authBusy && !isChangingConfigurations) locked = true
    }

    private fun unlock() = authenticate("Unlock %s".t(app?.name ?: "Ark")) { ok -> if (ok) locked = false }

    /** Fingerprint, face or the phone's screen lock; straight through when the phone has no lock. */
    private fun authenticate(title: String, cb: (Boolean) -> Unit) {
        val km = getSystemService(android.app.KeyguardManager::class.java)
        if (km == null || !km.isDeviceSecure) { cb(true); return }
        if (authBusy) return
        authBusy = true
        if (Build.VERSION.SDK_INT >= 30) {
            android.hardware.biometrics.BiometricPrompt.Builder(this).setTitle(title)
                .setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK or android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                .build().authenticate(android.os.CancellationSignal(), mainExecutor, object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) { authBusy = false; cb(true) }
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) { authBusy = false; cb(false) }
                })
        } else {
            @Suppress("DEPRECATION")
            val i = km.createConfirmDeviceCredentialIntent(title, null)
            if (i == null) { authBusy = false; cb(true); return }
            credCb = cb; ownSheet = true
            runCatching { credLauncher.launch(i) }.onFailure { authBusy = false; ownSheet = false; credCb = null; cb(false) }
        }
    }
    override fun onPause() { super.onPause(); tab?.session?.setActive(false) }

    override fun onDestroy() {
        tab?.session?.closeWithFiles()
        if (Browser.host === this) Browser.host = null
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra("url")?.let { u -> tab?.session?.loadUri(u) }
    }

    // ------------------------------------------------------------ Host

    override fun openArk() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }

    override fun requestAndroidPermissions(perms: Array<String>, cb: (Boolean) -> Unit) {
        val missing = perms.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) { cb(true); return }
        permCb?.invoke(false); permCb = cb
        permLauncher.launch(missing.toTypedArray())
    }

    override fun pickFiles(mimeTypes: Array<String>, multiple: Boolean, capture: Boolean, cb: (Array<Uri>?) -> Unit) {
        fileCb?.invoke(null); fileCb = cb
        val get = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(if (mimeTypes.size == 1) mimeTypes[0] else "*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
        if (mimeTypes.size > 1) get.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
        ownSheet = true
        runCatching { fileLauncher.launch(Intent.createChooser(get, "Choose file".t)) }.onFailure { ownSheet = false; fileCb = null; cb(null) }
    }

    override fun openExternal(uri: String): Boolean {
        val i = runCatching {
            if (uri.startsWith("intent:")) Intent.parseUri(uri, Intent.URI_INTENT_SCHEME).apply { selector = null; component = null }
            else Intent(Intent.ACTION_VIEW, Uri.parse(uri))
        }.getOrNull() ?: return false
        i.addCategory(Intent.CATEGORY_BROWSABLE)
        return runCatching { startActivity(i); true }.getOrDefault(false)
    }

    override fun setFullscreen(on: Boolean) {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (on) { c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; c.hide(WindowInsetsCompat.Type.systemBars()) }
        else c.show(WindowInsetsCompat.Type.systemBars())
    }

    override fun lockOrientation(orientation: Int?) {
        requestedOrientation = orientation ?: android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    override fun share(text: String?, url: String?) {
        val body = listOfNotNull(text?.takeIf { it.isNotBlank() && it != url }, url).joinToString("\n")
        runCatching { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body), null)) }
    }

    override fun snack(message: String, action: String?, onAction: (() -> Unit)?) {
        runOnUiThread { android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show() }
    }

    override fun printPdf(pdf: java.io.InputStream, title: String, done: (Boolean) -> Unit) { runCatching { pdf.close() }; done(false) }

    override fun verifyUser(title: String, cb: (Boolean) -> Unit) = authenticate(title, cb)
}

/** Android's share sheet → a web app that accepts shared text (its manifest's share_target). */
class PwaShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        val id = (if (Build.VERSION.SDK_INT >= 29) intent.getStringExtra(Intent.EXTRA_SHORTCUT_ID) else null)?.removePrefix("share-")
        val app = WebApps.get(id) ?: WebApps.apps.firstOrNull { it.share != null }
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        val title = intent.getStringExtra(Intent.EXTRA_SUBJECT)
        if (app != null) startActivity(WebApps.launchIntent(this, app, WebApps.shareUrl(app, title, text)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        else startActivity(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}
