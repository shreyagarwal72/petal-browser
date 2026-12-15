package dev.vis.ark.browser

import dev.vis.ark.t
import android.content.Context
import android.util.Log
import androidx.compose.runtime.mutableStateListOf
import dev.vis.ark.data.Prefs
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

/** Owns the single GeckoRuntime (Firefox engine) for the process. */
object Engine {
    private const val TAG = "ArkEngine"
    lateinit var runtime: GeckoRuntime
        private set
    val isReady get() = ::runtime.isInitialized

    var helper: WebExtension? = null
        private set
    private val waiting = mutableListOf<(WebExtension) -> Unit>()

    /** Installed user extensions (uBlock Origin etc). */
    val extensions = mutableStateListOf<WebExtension>()

    data class Doh(val name: String, val uri: String?)
    val DOH get() = listOf(
        Doh("Off (system DNS)".t, null),
        Doh("Cloudflare", "https://mozilla.cloudflare-dns.com/dns-query"),
        Doh("Quad9", "https://dns.quad9.net/dns-query"),
        Doh("Mullvad (ad-block)".t, "https://base.dns.mullvad.net/dns-query"),
        Doh("AdGuard (ad-block)".t, "https://dns.adguard-dns.com/dns-query"),
        Doh("NextDNS", "https://firefox.dns.nextdns.io/"),
    )
    /** Prefs.doh value meaning "use the resolver in Prefs.dohCustom". */
    val DOH_CUSTOM get() = DOH.size

    /** Whether a typed resolver address looks usable: DNS over HTTPS needs an https:// URL with a host. */
    fun validDoh(url: String): Boolean = runCatching {
        val u = java.net.URI(url.trim())
        u.scheme.equals("https", true) && !u.host.isNullOrBlank()
    }.getOrDefault(false)

    /** The resolver in use (null = system DNS) and its display name. */
    fun dohUri(): String? =
        if (Prefs.doh == DOH_CUSTOM) Prefs.dohCustom.trim().takeIf { validDoh(it) }
        else DOH.getOrElse(Prefs.doh) { DOH[0] }.uri

    fun dohName(): String =
        if (Prefs.doh == DOH_CUSTOM) "Custom · ".t + (runCatching { java.net.URI(Prefs.dohCustom.trim()).host }.getOrNull() ?: Prefs.dohCustom)
        else DOH.getOrElse(Prefs.doh) { DOH[0] }.name

    fun init(ctx: Context) {
        if (isReady) return
        appCtx = ctx.applicationContext
        val doh = dohUri()
        val builder = GeckoRuntimeSettings.Builder()
            .javaScriptEnabled(Prefs.javascript)
            .contentBlocking(contentBlocking())
            .preferredColorScheme(colorScheme())
            .forceUserScalableEnabled(Prefs.forceZoom)
            .remoteDebuggingEnabled(Prefs.remoteDebugging)
            .fontSizeFactor(Prefs.fontScale)
            .consoleOutput(false)
            .aboutConfigEnabled(true)
            .webManifest(true)
            .loginAutofillEnabled(true)
            .translationsOfferPopup(true)
            .globalPrivacyControlEnabled(Prefs.gpc)
            .doubleTapZoomingEnabled(true)
            .inputAutoZoomEnabled(true)
            .extensionsWebAPIEnabled(true)
            .extensionsProcessEnabled(true)
            .allowInsecureConnections(if (Prefs.httpsOnly) GeckoRuntimeSettings.HTTPS_ONLY else GeckoRuntimeSettings.ALLOW_ALL)
        if (doh != null) builder.trustedRecursiveResolverMode(GeckoRuntimeSettings.TRR_MODE_FIRST).trustedRecursiveResolverUri(doh)
        runtime = GeckoRuntime.create(ctx.applicationContext, builder.build())
        // Ark's password manager: GeckoView fills sign-in, address and payment forms from the encrypted vault.
        // The vault is decrypted on its own thread; nothing waits for it until a form actually asks.
        dev.vis.ark.data.Vault.init(ctx)
        runtime.autocompleteStorageDelegate = dev.vis.ark.data.Vault.storage
        Media.init(ctx)
        applyWebPrefs(force = false)
        val ctrl = runtime.webExtensionController
        ctrl.promptDelegate = object : WebExtensionController.PromptDelegate {
            // Ark's own bundled add-ons install straight away; anything else first shows what it will be able to do.
            override fun onInstallPromptRequest(
                extension: WebExtension, permissions: Array<out String>, origins: Array<out String>, dataCollectionPermissions: Array<out String>,
            ): GeckoResult<WebExtension.PermissionPromptResponse> {
                if (extension.id == UBO_ID || extension.id == DARK_ID) return GeckoResult.fromValue(WebExtension.PermissionPromptResponse(true, true, false))
                val r = GeckoResult<WebExtension.PermissionPromptResponse>()
                Browser.push(Req.AddonInstall(extension, permissions.toList(), origins.toList(), r))
                return r
            }

            override fun onUpdatePrompt(
                extension: WebExtension, newPermissions: Array<out String>, newOrigins: Array<out String>, newDataCollectionPermissions: Array<out String>,
            ): GeckoResult<org.mozilla.geckoview.AllowOrDeny> = GeckoResult.allow()

            override fun onOptionalPrompt(
                extension: WebExtension, permissions: Array<out String>, origins: Array<out String>, dataCollectionPermissions: Array<out String>,
            ): GeckoResult<org.mozilla.geckoview.AllowOrDeny> = GeckoResult.allow()
        }
        ctrl.ensureBuiltIn("resource://android/assets/ark/", "ark-helper@vis.dev").accept({ ext ->
            if (ext != null) {
                helper = ext
                ext.setMessageDelegate(Fire.background, "arkbg")
                waiting.forEach { it(ext) }
                waiting.clear()
            }
        }, { e -> Log.e(TAG, "helper extension failed", e) })
        refreshExtensions()
    }

    // ---------------------------------------------------------------- connection warm-up

    private val webExecutor by lazy { org.mozilla.geckoview.GeckoWebExecutor(runtime) }
    private var warmed = ""
    private var warmedAt = 0L

    /**
     * Starts the DNS lookup, TCP and TLS handshakes for [url]'s site before Ark navigates there: while an address is
     * typed, when the search sheet opens, and when a finger lands on a link. Only the connection is made; nothing is
     * requested. Never used for private tabs (it shares the normal connection pool); off with Settings > Tabs & speed.
     */
    fun warm(url: String) {
        if (!isReady || !Prefs.preconnect) return
        val u = runCatching { android.net.Uri.parse(url) }.getOrNull() ?: return
        var scheme = u.scheme?.lowercase() ?: return
        val host = u.host?.takeIf { it.isNotBlank() } ?: return
        if (scheme != "http" && scheme != "https") return
        if (scheme == "http" && Prefs.httpsOnly) scheme = "https"
        val origin = "$scheme://$host" + (if (u.port > 0) ":${u.port}" else "") + "/"
        val now = android.os.SystemClock.uptimeMillis()
        if (origin == warmed && now - warmedAt < 10_000) return
        warmed = origin; warmedAt = now
        runCatching { webExecutor.speculativeConnect(origin) }
    }

    // ---------------------------------------------------------------- ad blocker (bundled uBlock Origin)

    /**
     * The user agent websites see: Firefox's own (mobile, or desktop for "Desktop site"),
     * with "Ark/<version>" appended — the same way Edge adds "Edg/".
     */
    fun userAgent(desktop: Boolean): String {
        val v = org.mozilla.geckoview.BuildConfig.MOZ_APP_VERSION.substringBefore('.') + ".0"
        val base = if (desktop) "Mozilla/5.0 (X11; Linux x86_64; rv:$v) Gecko/20100101 Firefox/$v"
            else GeckoSession.getDefaultUserAgent()
        return if (Prefs.uaArk) "$base Ark/${dev.vis.ark.BuildConfig.VERSION_NAME}" else base
    }

    const val UBO_ID = "uBlock0@raymondhill.net"
    private const val UBO_AMO = "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi"
    val adBlocker: WebExtension? get() = extensions.firstOrNull { it.id == UBO_ID }
    var adBlockInstalling = androidx.compose.runtime.mutableStateOf(false)

    /** Installs the bundled, Mozilla-signed uBlock Origin on first run (offline) and keeps it updated. */
    fun ensureAdBlocker(ctx: Context) {
        if (!Prefs.adBlock || adBlockInstalling.value) return
        val ctrl = runtime.webExtensionController
        ctrl.list().accept { list ->
            val ext = list?.firstOrNull { it.id == UBO_ID }
            if (ext == null) { installBundledUbo(ctx); return@accept }
            if (!ext.metaData.enabled) ctrl.enable(ext, WebExtensionController.EnableSource.USER).accept({ refreshExtensions() }, { })
            if (!ext.metaData.allowedInPrivateBrowsing) ctrl.setAllowedInPrivateBrowsing(ext, true)
            val now = System.currentTimeMillis()
            if (now - (Prefs.adBlockChecked.toLongOrNull() ?: 0L) > 24 * 3600_000L) {
                ctrl.update(ext).accept({
                    Prefs.adBlockChecked = now.toString()
                    // An update reloads the add-on; read its state again once it has settled.
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ refreshExtensions() }, 5_000)
                }, { })
            }
        }
    }

    private fun installBundledUbo(ctx: Context) {
        adBlockInstalling.value = true
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        kotlin.concurrent.thread {
            val f = java.io.File(ctx.filesDir, "ublock_origin.xpi")
            runCatching { ctx.assets.open("ublock_origin.xpi").use { i -> f.outputStream().use { i.copyTo(it) } } }
            main.post {
                val ctrl = runtime.webExtensionController
                val done = { ext: WebExtension? ->
                    adBlockInstalling.value = false
                    if (ext != null) ctrl.setAllowedInPrivateBrowsing(ext, true)
                    Prefs.adBlockChecked = System.currentTimeMillis().toString()
                    refreshExtensions()
                }
                ctrl.install("file://" + f.absolutePath, WebExtensionController.INSTALLATION_METHOD_FROM_FILE).accept({ done(it) }, { e ->
                    Log.w(TAG, "bundled uBO install failed, trying AMO", e)
                    ctrl.install(UBO_AMO).accept({ done(it) }, { e2 -> adBlockInstalling.value = false; Log.e(TAG, "uBO install failed", e2) })
                })
            }
        }
    }

    // ---------------------------------------------------------------- darkening sites (bundled Dark Reader)

    const val DARK_ID = "addon@darkreader.org"
    val darkReader: WebExtension? get() = extensions.firstOrNull { it.id == DARK_ID }
    private var darkInstalling = false
    private lateinit var appCtx: Context

    /** Whether pages are being shown dark right now (Websites: Dark, or Auto while Ark / the phone is dark). */
    fun webIsDark(): Boolean = when (Prefs.webTheme) {
        1 -> false
        2 -> true
        else -> when (Prefs.themeMode) {
            1 -> false; 2 -> true
            else -> ::appCtx.isInitialized && (appCtx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
    }

    /**
     * Settings › Appearance › "Darken every site": Dark Reader (bundled, signed by Mozilla) runs while pages are
     * shown dark and is switched off while they're light. Installed the first time it's needed.
     */
    fun applyDarkReader() {
        if (!isReady) return
        val want = Prefs.darkenSites && webIsDark()
        val ctrl = runtime.webExtensionController
        ctrl.list().accept { list ->
            val ext = list?.firstOrNull { it.id == DARK_ID }
            when {
                ext == null && want && !darkInstalling -> {
                    darkInstalling = true
                    installBundled("darkreader.xpi") { e -> darkInstalling = false; if (e != null) { Prefs.darkOwned = true; ctrl.setAllowedInPrivateBrowsing(e, true); refreshExtensions() } }
                }
                // A Dark Reader the user added themselves (Ark 1.7 recommended it) is theirs to manage: only
                // switched on when they ask Ark to darken sites, never switched off by Ark.
                ext != null && !Prefs.darkOwned -> if (want && !ext.metaData.enabled) ctrl.enable(ext, WebExtensionController.EnableSource.USER).accept({ refreshExtensions() }, { })
                ext != null && ext.metaData.enabled != want ->
                    (if (want) ctrl.enable(ext, WebExtensionController.EnableSource.USER) else ctrl.disable(ext, WebExtensionController.EnableSource.USER)).accept({ refreshExtensions() }, { })
            }
        }
    }

    /** Installs a Mozilla-signed add-on shipped in the APK's assets (works offline). */
    private fun installBundled(asset: String, done: (WebExtension?) -> Unit) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        kotlin.concurrent.thread {
            val f = java.io.File(appCtx.filesDir, asset)
            runCatching { appCtx.assets.open(asset).use { i -> f.outputStream().use { i.copyTo(it) } } }
            main.post {
                runtime.webExtensionController.install("file://" + f.absolutePath, WebExtensionController.INSTALLATION_METHOD_FROM_FILE)
                    .accept({ done(it) }, { e -> Log.w(TAG, "bundled $asset install failed", e); done(null) })
            }
        }
    }

    /**
     * uBlock Origin's own page for adding its cookie notice list (uBO offers it, but leaves it off). Only the user can
     * turn a list on, so this is one tap on its Subscribe button. Null while the ad blocker isn't running.
     */
    fun cookieListPage(): String? {
        val base = adBlocker?.takeIf { it.metaData.enabled }?.metaData?.optionsPageUrl?.takeIf { it.startsWith("moz-extension://") } ?: return null
        val list = java.net.URLEncoder.encode("https://ublockorigin.github.io/uAssets/thirdparties/easylist-cookies.txt", "UTF-8")
        return "moz-extension://" + base.substringAfter("://").substringBefore('/') + "/asset-viewer.html?url=$list&title=EasyList%20%E2%80%93%20Cookie%20Notices&subscribe=1"
    }

    fun setAdBlock(ctx: Context, on: Boolean) {
        Prefs.adBlock = on
        val ext = adBlocker
        val ctrl = runtime.webExtensionController
        when {
            ext == null && on -> ensureAdBlocker(ctx)
            ext != null -> (if (on) ctrl.enable(ext, WebExtensionController.EnableSource.USER) else ctrl.disable(ext, WebExtensionController.EnableSource.USER))
                .accept { refreshExtensions() }
        }
    }

    fun withHelper(cb: (WebExtension) -> Unit) {
        val h = helper
        if (h != null) cb(h) else waiting += cb
    }

    fun refreshExtensions() {
        runtime.webExtensionController.list().accept { list ->
            extensions.clear()
            list?.filter { !it.isBuiltIn }?.let { extensions.addAll(it) }
            AddonActions.sync()
        }
    }

    fun install(url: String, onDone: (Throwable?) -> Unit) {
        runtime.webExtensionController.install(url).accept({ refreshExtensions(); onDone(null) }, { e -> onDone(e ?: Exception("Install failed".t)) })
    }

    private fun colorScheme() = when (Prefs.webTheme) {
        1 -> GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
        2 -> GeckoRuntimeSettings.COLOR_SCHEME_DARK
        else -> when (Prefs.themeMode) {
            1 -> GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
            2 -> GeckoRuntimeSettings.COLOR_SCHEME_DARK
            else -> GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM
        }
    }

    private fun contentBlocking(): ContentBlocking.Settings {
        val b = ContentBlocking.Settings.Builder()
        applyCb(
            set = { at, lvl, cookie, social, strip, sb ->
                b.antiTracking(at).enhancedTrackingProtectionLevel(lvl).cookieBehavior(cookie)
                    .cookieBehaviorPrivateMode(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
                    .strictSocialTrackingProtection(social).queryParameterStrippingEnabled(strip)
                    .queryParameterStrippingPrivateBrowsingEnabled(true).safeBrowsing(sb)
            }
        )
        return b.build()
    }

    private inline fun applyCb(set: (Int, Int, Int, Boolean, Boolean, Int) -> Unit) {
        val sb = if (Prefs.safeBrowsing) ContentBlocking.SafeBrowsing.DEFAULT else ContentBlocking.SafeBrowsing.NONE
        when (Prefs.etp) {
            0 -> set(ContentBlocking.AntiTracking.NONE, ContentBlocking.EtpLevel.NONE, ContentBlocking.CookieBehavior.ACCEPT_ALL, false, false, sb)
            2 -> set(ContentBlocking.AntiTracking.STRICT, ContentBlocking.EtpLevel.STRICT, ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS, true, true, sb)
            else -> set(ContentBlocking.AntiTracking.DEFAULT, ContentBlocking.EtpLevel.DEFAULT, ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS, false, false, sb)
        }
    }

    /** Fingerprint of the preferences this run wants; saved once Gecko has had time to write them to the profile. */
    private var prefsWanted: String? = null

    /** Called when Ark leaves the screen, which is also when Gecko flushes its preferences file. */
    fun commitPrefs() {
        val w = prefsWanted ?: return
        prefsWanted = null
        if (Prefs.geckoPrefsApplied != w) Prefs.geckoPrefsApplied = w
    }

    /**
     * Engine preferences Ark sets on top of GeckoView's defaults. They live in the user branch, which Gecko
     * keeps in its profile, so they only need writing when one of them (or the engine, or Ark) has changed:
     * a normal launch sends nothing, where it used to send some forty messages before the first page.
     */
    fun applyWebPrefs(force: Boolean = true) {
        val list = ArrayList<Pair<String, Any>>(48)
        fun set(name: String, v: Any) { list += name to v }

        // Extensions (uBlock Origin compiling its filter lists on first run) must never be killed by the
        // slow-script watchdog; on slower phones that would leave the ad blocker half-started.
        set("dom.max_ext_content_script_run_time", 0)
        set("dom.max_chrome_script_run_time", 0)
        // DNS: on Android GeckoView also asks the system resolver for each site's HTTPS record and waits up to
        // 20 s for it. Many routers, carriers and Private DNS servers silently drop those queries, which made
        // every new site (search results included) hang, and sometimes fail as "unknown host". Ark doesn't
        // need them, so skip them; if anything turns them back on, give up after 2 s instead of 20.
        // With Secure DNS on, a lookup the DoH server can't answer falls back to the system resolver.
        set("network.dns.native_https_query", false)
        set("network.dns.native_https_timeout_android", 2000)
        set("network.trr.strict_native_fallback", false)
        // HTTP/3 (QUIC) where sites offer it, and TLS early data (0-RTT) on repeat visits: fewer round trips.
        set("network.http.http3.enable", true)
        set("network.http.http3.enable_0rtt", true)
        set("security.tls.enable_0rtt_data", true)

        // Passwords: remember sign-ins, suggest strong passwords on sign-up forms. All off when another app
        // (Bitwarden, 1Password, Proton Pass…) is the password manager, so the two never compete for a field.
        val ark = Prefs.arkPasswords
        // Sign-in detection stays on either way: fire mode uses it to offer fireproofing (saving is skipped in onLoginSave).
        set("signon.rememberSignons", true)
        set("signon.autofillForms", ark && Prefs.fillLogins)
        set("signon.generation.enabled", ark && Prefs.suggestPasswords)
        set("signon.generation.available", ark && Prefs.suggestPasswords)
        set("signon.firefoxRelay.feature", "disabled")
        // Addresses and payment cards.
        set("extensions.formautofill.addresses.enabled", Prefs.autofillAddresses)
        set("extensions.formautofill.addresses.capture.enabled", Prefs.autofillAddresses)
        set("extensions.formautofill.addresses.supported", "on")
        set("extensions.formautofill.creditCards.enabled", Prefs.autofillCards)
        set("extensions.formautofill.creditCards.supported", "on")
        // Passkeys and security keys go through Android's Credential Manager (see the manifest permissions).
        set("security.webauthn.enable_android_fido2", true)
        set("security.webauthn.enable_android_fido2.residentkey", true)
        set("security.webauthn.enable_json_serialization_methods", true)
        // No passkey requests in the background ("conditional mediation"). Sites like Google ask for one as soon as
        // the sign-in page loads, expecting a quiet suggestion in the username field; on Android that became
        // Android's full-screen sign-in sheet popping up by itself on every login page. Sites now show their
        // "Sign in with a passkey" button instead, which opens the same system sheet when you tap it.
        set("security.webauthn.enable_conditional_mediation", false)
        // "Sign in with Google / Apple / …" through the browser (FedCM), now that Ark shows its account picker.
        set("dom.security.credentialmanagement.identity.enabled", true)
        // Web Share, clipboard read after a tap (with Firefox's paste confirmation), persistent storage,
        // and the Media Session API that drives Ark's lock-screen media controls.
        set("dom.webshare.enabled", true)
        set("dom.events.asyncClipboard.readText", true)
        set("dom.events.asyncClipboard.clipboardItem", true)
        set("dom.storageManager.enabled", true)
        set("dom.media.mediasession.enabled", true)
        // Video compatibility, matching Firefox for Android: protected (Widevine) playback through Android's
        // MediaDrm, and Media Source streaming (YouTube, Twitch, Netflix-style adaptive players).
        set("media.eme.enabled", true)
        set("media.mediadrm-widevinecdm.visible", true)
        set("media.mediasource.enabled", true)
        set("media.mediasource.webm.enabled", true)
        // Experimental: the newest graphics and layout features Firefox hasn't shipped on Android yet.
        val x = Prefs.experimentalWeb
        set("dom.webgpu.enabled", x)
        set("gfx.webgpu.ignore-blocklist", x)
        set("dom.webgpu.service-workers.enabled", x)
        set("layout.css.grid-template-masonry-value.enabled", x)
        set("dom.viewTransitions.cross-document.enabled", x)
        set("dom.webmidi.enabled", x)

        val print = "${org.mozilla.geckoview.BuildConfig.MOZ_APP_BUILDID}|${dev.vis.ark.BuildConfig.VERSION_CODE}|${list.hashCode()}|${list.size}"
        if (!force && print == Prefs.geckoPrefsApplied) return
        prefsWanted = print

        val user = org.mozilla.geckoview.GeckoPreferenceController.PREF_BRANCH_USER
        fun one(name: String, v: Any) {
            runCatching {
                when (v) {
                    is Boolean -> org.mozilla.geckoview.GeckoPreferenceController.setGeckoPref(name, v, user)
                    is Int -> org.mozilla.geckoview.GeckoPreferenceController.setGeckoPref(name, v, user)
                    is String -> org.mozilla.geckoview.GeckoPreferenceController.setGeckoPref(name, v, user)
                    else -> null
                }
            }.onFailure { Log.w(TAG, "pref $name", it) }
        }
        // One message for all of them; one at a time only if the batch is refused.
        runCatching {
            val batch = list.map { (name, v) ->
                when (v) {
                    is Boolean -> org.mozilla.geckoview.GeckoPreferenceController.SetGeckoPreference.setBoolPref(name, v, user)
                    is Int -> org.mozilla.geckoview.GeckoPreferenceController.SetGeckoPreference.setIntPref(name, v, user)
                    else -> org.mozilla.geckoview.GeckoPreferenceController.SetGeckoPreference.setStringPref(name, v.toString(), user)
                }
            }
            org.mozilla.geckoview.GeckoPreferenceController.setGeckoPrefs(batch).accept({ res ->
                res?.forEach { (name, ok) -> if (!ok) list.firstOrNull { it.first == name }?.let { one(it.first, it.second) } }
            }, { e -> Log.w(TAG, "pref batch failed", e); prefsWanted = null; list.forEach { one(it.first, it.second) } })
        }.onFailure { prefsWanted = null; list.forEach { one(it.first, it.second) } }
    }

    // ---------------------------------------------------------------- hidden elements

    /** Hands the per-site lists of hidden elements to the helper extension, which injects them before a page draws. */
    fun pushCurtain() {
        val rules = org.json.JSONObject()
        val all = HashMap<String, List<String>>(dev.vis.ark.data.SiteFocus.rules())
        Prefs.hiddenAll().forEach { (host, list) -> all[host] = all[host].orEmpty() + list }
        all.forEach { (host, list) -> if (list.isNotEmpty()) rules.put(host, org.json.JSONArray(list)) }
        Fire.post(org.json.JSONObject().put("type", "curtain").put("rules", rules))
    }

    /** Push changed preferences into the live runtime. */
    fun applySettings() {
        if (!isReady) return
        applyWebPrefs(force = true)
        val s = runtime.settings
        s.setJavaScriptEnabled(Prefs.javascript)
        s.setPreferredColorScheme(colorScheme())
        applyDarkReader()
        s.setForceUserScalableEnabled(Prefs.forceZoom)
        s.setRemoteDebuggingEnabled(Prefs.remoteDebugging)
        s.setFontSizeFactor(Prefs.fontScale)
        s.setGlobalPrivacyControl(Prefs.gpc)
        s.setAllowInsecureConnections(if (Prefs.httpsOnly) GeckoRuntimeSettings.HTTPS_ONLY else GeckoRuntimeSettings.ALLOW_ALL)
        val doh = dohUri()
        if (doh != null) {
            s.setTrustedRecursiveResolverUri(doh)
            s.setTrustedRecursiveResolverMode(GeckoRuntimeSettings.TRR_MODE_FIRST)
        } else s.setTrustedRecursiveResolverMode(GeckoRuntimeSettings.TRR_MODE_OFF)
        val cb = s.contentBlocking
        applyCb(set = { at, lvl, cookie, social, strip, sb ->
            cb.setAntiTracking(at); cb.setEnhancedTrackingProtectionLevel(lvl); cb.setCookieBehavior(cookie)
            cb.setStrictSocialTrackingProtection(social); cb.setQueryParameterStrippingEnabled(strip); cb.setSafeBrowsing(sb)
        })
    }
}
