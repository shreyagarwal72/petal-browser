@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.vis.ark.ui

import dev.vis.ark.t
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import dev.vis.ark.MainActivity
import dev.vis.ark.browser.Browser
import dev.vis.ark.browser.Req
import dev.vis.ark.data.Prefs
import dev.vis.ark.data.Vault
import dev.vis.ark.net.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.Autocomplete

// ======================================================================= prompts from web pages

/** Dialogs for saved passwords, cards, addresses, passkeys and "Sign in with…". Returns false if [req] isn't one. */
@Composable
fun CredentialPrompt(req: Req, done: () -> Unit): Boolean {
    when (req) {
        is Req.LoginSave -> {
            val opt = req.p.options.first()
            val l = opt.value
            AlertDialog(
                onDismissRequest = { req.r.complete(req.p.dismiss()); done() },
                icon = { MIcon(Sym.Password, null) },
                title = { Text(if (req.update) "Update password for %s?".t(req.host) else "Save password for %s?".t(req.host)) },
                text = {
                    Column {
                        if (!l.username.isNullOrBlank()) Text(l.username!!, style = MaterialTheme.typography.titleMedium)
                        Text("•".repeat((l.password?.length ?: 8).coerceIn(6, 16)), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.size(8.dp))
                        Text("Saved passwords are encrypted on this phone and filled in for you next time.".t, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                confirmButton = {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                        Button({ req.r.complete(req.p.confirm(opt)); done(); Browser.host?.snack(if (req.update) "Password updated".t else "Password saved".t) }, Modifier.fillMaxWidth()) {
                            Text(if (req.update) "Update".t else "Save".t)
                        }
                        TextButton({ req.r.complete(req.p.dismiss()); done() }, Modifier.fillMaxWidth()) { Text("Not now".t) }
                        if (!req.update) TextButton({ Prefs.setNeverSave(req.host, true); req.r.complete(req.p.dismiss()); done() }, Modifier.fillMaxWidth()) {
                            Text("Never for this site".t)
                        }
                    }
                },
                properties = DialogProperties(dismissOnClickOutside = false),
            )
        }

        is Req.LoginSelect -> PickList(
            title = "Sign in to %s".t(req.host),
            icon = Sym.Password,
            items = req.p.options.toList(),
            label = { o ->
                if (o.hint and Autocomplete.SelectOption.Hint.GENERATED != 0) "Use a strong password".t to (o.value.password ?: "")
                else (o.value.username?.takeIf { it.isNotBlank() } ?: "(no username)".t) to Vault.hostOf(o.value.origin)
            },
            onPick = { o -> req.r.complete(req.p.confirm(o)); done() },
            onCancel = { req.r.complete(req.p.dismiss()); done() },
        )

        is Req.CardSave -> {
            val opt = req.p.options.first()
            val c = opt.value
            AlertDialog(
                onDismissRequest = { req.r.complete(req.p.dismiss()); done() },
                icon = { MIcon(Sym.Lock, null) },
                title = { Text("Save this card?".t) },
                text = { Text("%s •••• %s".t(Vault.brandOf(c.number.orEmpty()), c.number.orEmpty().filter { it.isDigit() }.takeLast(4)) + expiry(c.expirationMonth, c.expirationYear) + "\n\nStored encrypted on this phone. Ark asks for your fingerprint or screen lock before filling it in.".t) },
                confirmButton = { TextButton({ req.r.complete(req.p.confirm(opt)); done() }) { Text("Save".t) } },
                dismissButton = { TextButton({ req.r.complete(req.p.dismiss()); done() }) { Text("Not now".t) } },
            )
        }

        is Req.CardSelect -> PickList(
            title = "Fill a payment card".t,
            icon = Sym.Lock,
            items = req.p.options.toList(),
            label = { o -> "%s •••• %s".t(Vault.brandOf(o.value.number.orEmpty()), o.value.number.orEmpty().filter { it.isDigit() }.takeLast(4)) to (o.value.name.orEmpty() + expiry(o.value.expirationMonth, o.value.expirationYear)) },
            onPick = { o ->
                done()
                val host = Browser.host
                if (host == null) req.r.complete(req.p.dismiss())
                else host.verifyUser("Fill your card".t) { ok -> req.r.complete(if (ok) req.p.confirm(o) else req.p.dismiss()) }
            },
            onCancel = { req.r.complete(req.p.dismiss()); done() },
        )

        is Req.AddressSave -> {
            val opt = req.p.options.first()
            val a = Vault.Address("", Vault.addressFields(opt.value))
            AlertDialog(
                onDismissRequest = { req.r.complete(req.p.dismiss()); done() },
                icon = { MIcon(Sym.LocationOn, null) },
                title = { Text("Save this address?".t) },
                text = { Text(a.label + "\n\nArk can fill it in on forms next time.".t) },
                confirmButton = { TextButton({ req.r.complete(req.p.confirm(opt)); done() }) { Text("Save".t) } },
                dismissButton = { TextButton({ req.r.complete(req.p.dismiss()); done() }) { Text("Not now".t) } },
            )
        }

        is Req.AddressSelect -> PickList(
            title = "Fill an address".t,
            icon = Sym.LocationOn,
            items = req.p.options.toList(),
            label = { o -> Vault.Address("", Vault.addressFields(o.value)).let { it.label to it["email"] } },
            onPick = { o -> req.r.complete(req.p.confirm(o)); done() },
            onCancel = { req.r.complete(req.p.dismiss()); done() },
        )

        is Req.RelatedOrigin -> AlertDialog(
            onDismissRequest = { req.r.complete(req.p.confirm(AllowOrDeny.DENY)); done() },
            icon = { MIcon(Sym.Fingerprint, null) },
            title = { Text(if (req.p.isCreate) "Create a passkey for %s?".t(req.p.rpId) else "Use your %s passkey?".t(req.p.rpId)) },
            text = { Text("%s says it belongs to %s and wants to use the same passkey.".t(Vault.hostOf(req.p.origin), req.p.rpId)) },
            confirmButton = { TextButton({ req.r.complete(req.p.confirm(AllowOrDeny.ALLOW)); done() }) { Text("Continue".t) } },
            dismissButton = { TextButton({ req.r.complete(req.p.confirm(AllowOrDeny.DENY)); done() }) { Text("Cancel".t) } },
        )

        is Req.IdpProvider -> PickList(
            title = "Sign in with".t,
            icon = Sym.Public,
            items = req.p.providers.toList(),
            label = { it.name to it.domain },
            onPick = { req.r.complete(req.p.confirm(it.id)); done() },
            onCancel = { req.r.complete(req.p.dismiss()); done() },
        )

        is Req.IdpAccount -> PickList(
            title = "Sign in with %s".t(req.p.provider.name),
            icon = Sym.Public,
            items = req.p.accounts.toList(),
            label = { it.name to it.email },
            onPick = { req.r.complete(req.p.confirm(it.id)); done() },
            onCancel = { req.r.complete(req.p.dismiss()); done() },
        )

        is Req.IdpPolicy -> AlertDialog(
            onDismissRequest = { req.r.complete(req.p.confirm(false)); done() },
            icon = { MIcon(Sym.Public, null) },
            title = { Text("Sign in to %s with %s?".t(req.p.host, req.p.providerDomain)) },
            text = {
                Column {
                    Text("%s will share your name, email address and profile picture with %s.".t(req.p.providerDomain, req.p.host))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        req.p.privacyPolicyUrl?.let { u -> TextButton({ Browser.open(u, inNewTab = true) }) { Text("Privacy policy".t) } }
                        req.p.termsOfServiceUrl?.let { u -> TextButton({ Browser.open(u, inNewTab = true) }) { Text("Terms".t) } }
                    }
                }
            },
            confirmButton = { TextButton({ req.r.complete(req.p.confirm(true)); done() }) { Text("Continue".t) } },
            dismissButton = { TextButton({ req.r.complete(req.p.confirm(false)); done() }) { Text("Cancel".t) } },
        )

        else -> return false
    }
    return true
}

private fun expiry(m: String?, y: String?) = if (!m.isNullOrBlank() && !y.isNullOrBlank()) " · ${m.padStart(2, '0')}/${y.takeLast(2)}" else ""

@Composable
private fun <T> PickList(title: String, icon: String, items: List<T>, label: (T) -> Pair<String, String>, onPick: (T) -> Unit, onCancel: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onCancel,
        icon = { MIcon(icon, null) },
        title = { Text(title) },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                items.forEachIndexed { i, it ->
                    val (a, b) = label(it)
                    Surface(onClick = { onPick(it) }, shape = segmentShape(i, items.size), color = cs.surfaceContainerHighest, modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
                        Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                            Text(a, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (b.isNotBlank()) Text(b, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onCancel) { Text("Cancel".t) } },
    )
}

/**
 * Saved logins for the focused sign-in field, as a bar above the keyboard (like Chrome's keyboard accessory).
 * Unlike a dialog it never takes the field's focus, so typing keeps working; × hides it for the rest of the page.
 */
@Composable
fun LoginBar(req: Req.LoginSelect, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(28.dp), color = cs.surfaceContainerHigh, shadowElevation = 6.dp,
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)) {
            MIcon(Sym.Password, null, tint = cs.primary)
            Spacer(Modifier.width(10.dp))
            LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(req.p.options.toList()) { o ->
                    val generated = o.hint and Autocomplete.SelectOption.Hint.GENERATED != 0
                    Surface(onClick = { Browser.pickLogin(o) }, shape = CircleShape, color = cs.secondaryContainer, contentColor = cs.onSecondaryContainer) {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Text(
                                if (generated) "Use a strong password".t else o.value.username?.takeIf { it.isNotBlank() } ?: "(no username)".t,
                                style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            if (!generated) Text(Vault.hostOf(o.value.origin), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
            }
            IconButton(onClick = { Browser.closeLoginOffer() }) { MIcon(Sym.Close, "Don't suggest on this page".t, tint = cs.onSurfaceVariant) }
        }
    }
}

// ======================================================================= Settings › Passwords

private enum class VaultTab { Passwords, Cards, Addresses }

fun copySecret(ctx: android.content.Context, label: String, text: String, sensitive: Boolean) {
    val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText(label, text)
    if (sensitive && Build.VERSION.SDK_INT >= 24) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
        }
    }
    cm.setPrimaryClip(clip)
    if (Build.VERSION.SDK_INT < 33) Browser.host?.snack("%s copied".t(label))
}

@Composable
fun PasswordsScreen(activity: MainActivity, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var unlocked by remember { mutableStateOf(!activity.canAuthenticate()) }
    var tab by remember { mutableStateOf(VaultTab.Passwords) }
    var query by remember { mutableStateOf("") }
    var openLogin by remember { mutableStateOf<Vault.Login?>(null) }
    var addLogin by remember { mutableStateOf(false) }
    var addCard by remember { mutableStateOf(false) }
    var addAddress by remember { mutableStateOf<Vault.Address?>(null) }
    var neverDialog by remember { mutableStateOf(false) }
    var passkeyHelp by remember { mutableStateOf(false) }
    val v = Vault.version.intValue

    LaunchedEffect(Unit) { if (!unlocked) activity.verifyUser("Show saved passwords".t) { unlocked = it } }

    FullScreen("Passwords".t, onBack, actions = {
        if (unlocked) IconButton(onClick = {
            when (tab) {
                VaultTab.Passwords -> addLogin = true
                VaultTab.Cards -> addCard = true
                VaultTab.Addresses -> addAddress = Vault.Address("", emptyMap())
            }
        }) { MIcon(Sym.Add, "Add".t) }
    }) {
        if (!unlocked) {
            Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                MIcon(Sym.Lock, null, Modifier.size(48.dp), tint = cs.primary)
                Spacer(Modifier.size(16.dp))
                Text("Your passwords are locked".t, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.size(16.dp))
                Button({ activity.verifyUser("Show saved passwords".t) { unlocked = it } }) { Text("Unlock".t) }
            }
            return@FullScreen
        }
        @Suppress("UNUSED_EXPRESSION") v
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 48.dp), modifier = Modifier.navigationBarsPadding()) {
            item {
                ChoiceGroup("Show".t, listOf("Passwords".t, "Cards".t, "Addresses".t), tab.ordinal, index = 0, count = 1) { tab = VaultTab.entries[it] }
            }
            when (tab) {
                VaultTab.Passwords -> {
                    item { SectionLabel("Ark password manager".t) }
                    item {
                        ToggleRow(
                            "Use Ark's password manager".t, Prefs.arkPasswords, 0, 5,
                            if (Prefs.arkPasswords) "Turn off to use another app (Bitwarden, 1Password, Proton Pass…) instead".t
                            else "Off: your autofill app fills sign-in forms. Passwords saved in Ark stay here".t,
                        ) { on ->
                            Prefs.arkPasswords = on
                            // Another password manager reaches pages through Android autofill, so make sure that's on.
                            if (!on && !Prefs.systemAutofill) { Prefs.systemAutofill = true; Browser.viewEpoch++ }
                            dev.vis.ark.browser.Engine.applySettings()
                        }
                    }
                    val ark = Prefs.arkPasswords
                    item { ToggleRow("Offer to save passwords".t, Prefs.savePasswords, 1, 5, "After you sign in to a site".t, enabled = ark) { Prefs.savePasswords = it } }
                    item { ToggleRow("Fill in saved passwords".t, Prefs.fillLogins, 2, 5, "Pick an account when you tap a sign-in field".t, enabled = ark) { Prefs.fillLogins = it; dev.vis.ark.browser.Engine.applySettings() } }
                    item { ToggleRow("Suggest strong passwords".t, Prefs.suggestPasswords, 3, 5, "On sign-up and change-password forms".t, enabled = ark) { Prefs.suggestPasswords = it; dev.vis.ark.browser.Engine.applySettings() } }
                    item {
                        val n = Prefs.neverSave.size
                        ClickRow("Never saved".t, if (n == 0) "No sites".t else "$n ${if (n == 1) "site" else "sites"}", 4, 5) { neverDialog = true }
                    }

                    item { SectionLabel("Passkeys & other password managers".t) }
                    item {
                        ToggleRow(
                            "Android autofill in pages".t, Prefs.systemAutofill, 0, 5,
                            "Let your autofill service (Google, Bitwarden, 1Password, Proton Pass, Samsung Pass…) fill sign-in forms".t,
                        ) { Prefs.systemAutofill = it; Browser.viewEpoch++ }
                    }
                    item {
                        ClickRow("Autofill service".t, "Choose which password manager fills apps and pages".t, 1, 5) {
                            val i = Intent(android.provider.Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).setData(android.net.Uri.parse("package:${activity.packageName}"))
                            runCatching { activity.startActivity(i) }.onFailure { runCatching { activity.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) } }
                        }
                    }
                    item {
                        ClickRow(
                            "Passkeys".t,
                            if (Build.VERSION.SDK_INT >= 34) "Sites use the passkey providers you pick in Android: Google Password Manager, Bitwarden, 1Password…".t
                            else "Passkeys come from Google Password Manager on this Android version".t,
                            2, 5,
                        ) {
                            val i = if (Build.VERSION.SDK_INT >= 34) Intent("android.settings.CREDENTIAL_PROVIDER").setData(android.net.Uri.parse("package:${activity.packageName}"))
                            else Intent(android.provider.Settings.ACTION_SETTINGS)
                            runCatching { activity.startActivity(i) }.onFailure { runCatching { activity.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) } }
                        }
                    }
                    item {
                        ClickRow("Passkey not working?".t, "\"Browser signature does not match\" in Bitwarden and similar errors".t, 3, 5) { passkeyHelp = true }
                    }
                    item {
                        ClickRow("Import or export".t, "CSV from Chrome, Firefox, Bitwarden, 1Password, Proton Pass…".t, 4, 5) {
                            activity.pickFiles(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "application/csv", "application/vnd.ms-excel", "*/*"), false, false) { uris ->
                                val u = uris?.firstOrNull() ?: return@pickFiles
                                Thread {
                                    val text = runCatching { activity.contentResolver.openInputStream(u)?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
                                    activity.runOnUiThread {
                                        val n = text?.let { Vault.importCsv(it) } ?: 0
                                        Browser.host?.snack(if (n == 1) "Imported 1 password".t else if (n > 0) "Imported %s passwords".t(n) else "No passwords found in that file".t, if (Vault.logins.isNotEmpty()) "Export".t else null) {
                                            activity.verifyUser("Export passwords".t) { ok -> if (ok) activity.exportPasswords(Vault.exportCsv()) }
                                        }
                                    }
                                }.start()
                            }
                        }
                    }

                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SectionLabel("Saved (%s)".t(Vault.logins.size), Modifier.weight(1f))
                            if (Vault.logins.isNotEmpty()) TextButton({ activity.verifyUser("Export passwords".t) { ok -> if (ok) activity.exportPasswords(Vault.exportCsv()) } }, Modifier.padding(top = 12.dp)) {
                                Text("Export".t)
                            }
                        }
                    }
                    if (Vault.logins.size > 6) item {
                        OutlinedTextField(
                            query, { query = it }, placeholder = { Text("Search passwords".t) }, singleLine = true, shape = CircleShape,
                            leadingIcon = { MIcon(Sym.Search, null) }, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        )
                    }
                    val list = Vault.logins.filter { query.isBlank() || it.host.contains(query, true) || it.username.contains(query, true) }
                        .sortedWith(compareBy({ it.host }, { it.username }))
                    itemsIndexed(list, key = { _, l -> l.guid }) { i, l ->
                        Surface(onClick = { openLogin = l }, shape = segmentShape(i, list.size), color = cs.surfaceContainerLow, modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
                            Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Favicon(Net.faviconFor(l.host), l.host, 40.dp)
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(l.host, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(l.username.ifBlank { "(no username)".t }, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                IconButton(onClick = { copySecret(activity, "Password".t, l.password, true) }) { MIcon(Sym.ContentCopy, "Copy password".t, tint = cs.onSurfaceVariant) }
                            }
                        }
                    }
                    if (Vault.logins.isEmpty()) item {
                        Text("When you sign in to a site, Ark offers to save the password here. You can also import them from another browser or password manager.".t, color = cs.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                    }
                }

                VaultTab.Cards -> {
                    item { SectionLabel("Payment methods".t) }
                    item { ToggleRow("Save and fill payment cards".t, Prefs.autofillCards, 0, 1, "Ark asks for your fingerprint or screen lock before filling a card".t) { Prefs.autofillCards = it; dev.vis.ark.browser.Engine.applySettings() } }
                    item { SectionLabel("Cards (%s)".t(Vault.cards.size)) }
                    itemsIndexed(Vault.cards, key = { _, c -> c.guid }) { i, c ->
                        Surface(shape = segmentShape(i, Vault.cards.size), color = cs.surfaceContainerLow, modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
                            Row(Modifier.padding(start = 18.dp, end = 4.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("${c.brand} •••• ${c.last4}", style = MaterialTheme.typography.titleSmall)
                                    Text(c.name + expiry(c.expMonth, c.expYear), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                                }
                                IconButton(onClick = { Vault.deleteCard(c.guid) }) { MIcon(Sym.Delete, "Delete".t, tint = cs.onSurfaceVariant) }
                            }
                        }
                    }
                    if (Vault.cards.isEmpty()) item { Text("Cards you enter on checkout pages can be saved here.".t, color = cs.onSurfaceVariant, modifier = Modifier.padding(16.dp)) }
                }

                VaultTab.Addresses -> {
                    item { SectionLabel("Addresses".t) }
                    item { ToggleRow("Save and fill addresses".t, Prefs.autofillAddresses, 0, 1, "Shipping, billing, phone and email".t) { Prefs.autofillAddresses = it; dev.vis.ark.browser.Engine.applySettings() } }
                    item { SectionLabel("Saved (%s)".t(Vault.addresses.size)) }
                    itemsIndexed(Vault.addresses, key = { _, a -> a.guid }) { i, a ->
                        Surface(onClick = { addAddress = a }, shape = segmentShape(i, Vault.addresses.size), color = cs.surfaceContainerLow, modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
                            Row(Modifier.padding(start = 18.dp, end = 4.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(a.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(listOf(a["email"], a["tel"]).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                                }
                                IconButton(onClick = { Vault.deleteAddress(a.guid) }) { MIcon(Sym.Delete, "Delete".t, tint = cs.onSurfaceVariant) }
                            }
                        }
                    }
                    if (Vault.addresses.isEmpty()) item { Text("Addresses you fill in on forms can be saved here.".t, color = cs.onSurfaceVariant, modifier = Modifier.padding(16.dp)) }
                }
            }
        }
    }

    openLogin?.let { l -> LoginDialog(l, onDismiss = { openLogin = null }, onOpenSite = { Browser.open(l.origin, inNewTab = true); onBack() }) }
    if (addLogin) LoginDialog(null, onDismiss = { addLogin = false }, onOpenSite = {})
    if (addCard) CardDialog(onDismiss = { addCard = false })
    addAddress?.let { a -> AddressDialog(a, onDismiss = { addAddress = null }) }
    if (passkeyHelp) {
        val check = remember { signingCheck(activity) }
        AlertDialog(
            onDismissRequest = { passkeyHelp = false },
            icon = { MIcon(Sym.Password, null) },
            title = { Text("Passkeys in other apps".t) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when {
                        check == null -> Text("Couldn't read Ark's signature on this phone.".t)
                        check.rotated -> {
                            Text("This phone still remembers the signing key Ark used before version 1.6.0.".t)
                            Text(
                                "Bitwarden and other password apps check a browser against its oldest key, so they will refuse ".t +
                                    "passkeys from Ark until Ark is installed fresh: export your passwords (Import or export), ".t +
                                    "uninstall Ark, install the latest version from GitHub, then import them again.".t,
                            )
                        }
                        else -> {
                            Text("Ark's signature on this phone is fine.".t)
                            Text(
                                "If Bitwarden says the browser signature doesn't match, it remembers Ark from an older version. ".t +
                                    "In Bitwarden, open Settings › Autofill › Passkey management › Privileged apps, remove Ark from ".t +
                                    "\"Trusted by You\", then use the passkey again and trust Ark when Bitwarden asks.".t,
                            )
                        }
                    }
                    if (check != null) Text(
                        "Ark's SHA-256 fingerprint:\n%s".t(check.current),
                        style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = cs.onSurfaceVariant,
                    )
                }
            },
            confirmButton = { TextButton({ passkeyHelp = false }) { Text("OK") } },
            dismissButton = check?.let { c -> { TextButton({ copySecret(activity, "Fingerprint".t, c.current, sensitive = false) }) { Text("Copy fingerprint".t) } } },
        )
    }

    if (neverDialog) AlertDialog(
        onDismissRequest = { neverDialog = false },
        title = { Text("Never saved".t) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                if (Prefs.neverSave.isEmpty()) Text("Sites where you tap “Never for this site” show up here.".t)
                Prefs.neverSave.toList().forEach { site ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(site, Modifier.weight(1f))
                        IconButton(onClick = { Prefs.setNeverSave(site, false) }) { MIcon(Sym.Close, "Remove".t) }
                    }
                }
            }
        },
        confirmButton = { TextButton({ neverDialog = false }) { Text("Done".t) } },
    )
}

@Composable
private fun LoginDialog(login: Vault.Login?, onDismiss: () -> Unit, onOpenSite: () -> Unit) {
    val ctx = LocalContext.current
    var site by remember { mutableStateOf(login?.origin ?: "https://") }
    var user by remember { mutableStateOf(login?.username ?: "") }
    var pass by remember { mutableStateOf(login?.password ?: "") }
    var show by remember { mutableStateOf(login == null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val origin = runCatching {
        val u = android.net.Uri.parse(if ("://" in site) site.trim() else "https://${site.trim()}")
        if (u.host.isNullOrBlank()) null else "${u.scheme}://${u.authority}"
    }.getOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(login?.host ?: "Add password".t) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (login == null) OutlinedTextField(site, { site = it }, label = { Text("Website".t) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                OutlinedTextField(
                    user, { user = it }, label = { Text("Username".t) }, singleLine = true,
                    trailingIcon = { if (user.isNotEmpty()) IconButton(onClick = { copySecret(ctx, "Username".t, user, false) }) { MIcon(Sym.ContentCopy, "Copy username".t) } },
                )
                OutlinedTextField(
                    pass, { pass = it }, label = { Text("Password".t) }, singleLine = true,
                    visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        Row {
                            IconButton(onClick = { show = !show }) { MIcon(if (show) Sym.VisibilityOff else Sym.Password, if (show) "Hide".t else "Show".t) }
                            IconButton(onClick = { copySecret(ctx, "Password".t, pass, true) }) { MIcon(Sym.ContentCopy, "Copy password".t) }
                        }
                    },
                )
                if (login != null) Row {
                    TextButton(onOpenSite) { Text("Open site".t) }
                    Spacer(Modifier.weight(1f))
                    TextButton({ confirmDelete = true }) { Text("Delete".t, color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = origin != null && pass.isNotEmpty(), onClick = {
                Vault.upsertLogin(origin ?: return@TextButton, user, pass, login?.formActionOrigin, login?.httpRealm, login?.guid)
                onDismiss()
            }) { Text("Save".t) }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel".t) } },
    )
    if (confirmDelete && login != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete this password?".t) },
        text = { Text("%s on %s".t(login.username.ifBlank { "(no username)".t }, login.host)) },
        confirmButton = { TextButton({ Vault.deleteLogin(login.guid); confirmDelete = false; onDismiss() }) { Text("Delete".t) } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel".t) } },
    )
}

@Composable
private fun CardDialog(onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var number by remember { mutableStateOf("") }
    var month by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("") }
    val digits = number.filter { it.isDigit() }
    val ok = digits.length in 12..19 && month.toIntOrNull() in 1..12 && (year.toIntOrNull() ?: 0) > 0
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add card".t) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(number, { number = it }, label = { Text("Card number".t) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(name, { name = it }, label = { Text("Name on card".t) }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(month, { month = it.take(2) }, label = { Text("MM") }, singleLine = true, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(year, { year = it.take(4) }, label = { Text("YYYY".t) }, singleLine = true, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
            }
        },
        confirmButton = {
            TextButton(enabled = ok, onClick = {
                val y = if (year.length == 2) "20$year" else year
                Vault.upsertCard(name.trim(), digits, month.toInt().toString(), y); onDismiss()
            }) { Text("Save".t) }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel".t) } },
    )
}

private val ADDRESS_LABELS get() = mapOf(
    "name" to "Full name".t, "organization" to "Organization".t, "streetAddress" to "Street address".t, "addressLevel2" to "City".t,
    "addressLevel1" to "State / province".t, "postalCode" to "Postal code".t, "country" to "Country (e.g. US, IT)".t, "tel" to "Phone".t, "email" to "Email".t,
)

@Composable
private fun AddressDialog(a: Vault.Address, onDismiss: () -> Unit) {
    val values = remember { mutableStateOf(ADDRESS_LABELS.keys.associateWith { a[it] }) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (a.guid.isBlank()) "Add address".t else "Edit address".t) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ADDRESS_LABELS.forEach { (k, label) ->
                    OutlinedTextField(
                        values.value[k].orEmpty(), { values.value = values.value + (k to it) }, label = { Text(label) },
                        singleLine = k != "streetAddress",
                        keyboardOptions = KeyboardOptions(keyboardType = when (k) { "tel" -> KeyboardType.Phone; "email" -> KeyboardType.Email; else -> KeyboardType.Text }),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = values.value.values.any { it.isNotBlank() }, onClick = {
                Vault.upsertAddress(a.fields + values.value, a.guid.ifBlank { null }); onDismiss()
            }) { Text("Save".t) }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel".t) } },
    )
}

/**
 * Ark's signing identity as password apps see it. androidx CallingAppInfo (used by Bitwarden and others to
 * check browsers) compares the OLDEST key in the signing history, while the browser is trusted by its CURRENT
 * key, so a phone that still keeps the 1.6.0 key rotation can never pass that check.
 */
private class SigningCheck(val current: String, val rotated: Boolean)

private fun signingCheck(ctx: android.content.Context): SigningCheck? = runCatching {
    if (Build.VERSION.SDK_INT < 28) return@runCatching null
    val info = ctx.packageManager.getPackageInfo(ctx.packageName, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
        ?: return@runCatching null
    fun fp(sig: android.content.pm.Signature) = java.security.MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
        .joinToString(":") { "%02X".format(it) }
    val current = fp(info.apkContentsSigners.first())
    val oldest = if (info.hasMultipleSigners()) current else info.signingCertificateHistory?.firstOrNull()?.let { fp(it) } ?: current
    SigningCheck(current, oldest != current)
}.getOrNull()
