package dev.sexywallet.pw

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.autofill.AutofillManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.credentials.CreatePasswordRequest
import androidx.credentials.CreatePasswordResponse
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.GetCredentialResponse
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PasswordCredential
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.CreateCredentialUnknownException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.provider.CallingAppInfo
import androidx.credentials.provider.PendingIntentHandler
import androidx.fragment.app.FragmentActivity
import dev.sexywallet.pw.autofill.PwAccessibilityService
import dev.sexywallet.pw.autofill.PwAutofillService
import dev.sexywallet.ui.Brass
import dev.sexywallet.ui.Ink
import dev.sexywallet.ui.SexyTheme
import dev.sexywallet.ui.Stroke
import dev.sexywallet.ui.Surface1
import dev.sexywallet.ui.TextHi
import dev.sexywallet.ui.TextLo
import dev.sexywallet.ui.TextMid
import dev.sexywallet.ui.pw.BrassButton
import dev.sexywallet.ui.pw.GhostButton
import dev.sexywallet.ui.pw.Monogram
import dev.sexywallet.ui.pw.PwGate
import dev.sexywallet.ui.pw.PwRow
import dev.sexywallet.ui.pw.SearchPill
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Everything other apps ask the vault for lands here: Credential Manager (passkeys and passwords, create and
 * get), autofill (unlock, pick another login, save) and the accessibility picker. It unlocks first if needed,
 * shows a small card when a decision is needed, and finishes with the answer.
 */
class PwProviderActivity : FragmentActivity() {
    private var wasUnlocked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        PwSession.init(this)
        wasUnlocked = PwSession.unlocked
        val action = intent.action.orEmpty()
        if (action == "noop") { finish(); return }
        // the fingerprint already passed in the system sheet: no gate, no confirm, just sign
        val quick = action == GET_PASSKEY && runCatching {
            PendingIntentHandler.retrieveProviderGetCredentialRequest(intent)?.biometricPromptResult?.isSuccessful == true
        }.getOrDefault(false)
        setContent { SexyTheme { if (quick) QuickPasskey(action) else Root(action) } }
    }

    private fun reason(action: String) = when (action) {
        CREATE_PASSKEY -> "Unlock to save a passkey"
        GET_PASSKEY -> "Unlock to sign in with your passkey"
        CREATE_PASSWORD, AUTOFILL_SAVE -> "Unlock to save this password"
        else -> "Unlock to fill"
    }

    /** Opens the vault with the cipher the sheet's fingerprint authorised, then signs. Falls back to the gate. */
    @Composable
    private fun QuickPasskey(action: String) {
        var fallback by remember { mutableStateOf(false) }
        if (fallback) { Root(action); return }
        LaunchedEffect(Unit) {
            if (!PwSession.unlocked) {
                val c = PasskeyIndex.pendingCiphers.remove(intent.getStringExtra("token").orEmpty())
                val m = c?.let { PwBiometric.unsealWith(this@PwProviderActivity, it) }
                if (m == null || runCatching { PwSession.unlock(m) }.also { m.fill(' ') }.isFailure) { fallback = true; return@LaunchedEffect }
            }
            getPasskey(confirmed = true)
        }
    }

    /** An item marked "ask for the master password" waits on [Reprompt] before it's used. */
    private var repromptFor by mutableStateOf<Pair<PwItem, (PwItem) -> Unit>?>(null)

    private fun checked(item: PwItem, then: (PwItem) -> Unit) {
        if (item.reprompt && wasUnlocked) repromptFor = item to then else then(item)
    }

    /** "This item is protected": the master password (or fingerprint) once more, then [onOk]. */
    @Composable
    private fun Reprompt(item: PwItem, onCancel: () -> Unit, onOk: () -> Unit) {
        val scope = rememberCoroutineScope()
        var pw by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        var busy by remember { mutableStateOf(false) }
        val bio = remember { PwBiometric.enabled(this) }
        fun go(m: CharArray) {
            busy = true
            scope.launch {
                try { if (PwSession.verify(m)) onOk() else { err = "That's not the master password"; pw = "" } } finally { m.fill(' '); busy = false }
            }
        }
        LaunchedEffect(Unit) {
            if (bio) PwBiometric.unseal(this@PwProviderActivity)?.let { go(it) }
        }
        BackHandler(onBack = onCancel)
        Card {
            Text("Protected item", color = TextHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text("“${item.title}” asks for your master password before it's filled.", color = TextMid, fontSize = 14.sp, lineHeight = 20.sp)
            Spacer(Modifier.height(16.dp))
            dev.sexywallet.ui.pw.PwInput("Master password", pw, { pw = it; err = null }, secret = true, error = err != null,
                ime = androidx.compose.ui.text.input.ImeAction.Done, onIme = { if (pw.isNotEmpty()) go(pw.toCharArray()) })
            if (err != null) Text(err.orEmpty(), color = dev.sexywallet.ui.Negative, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
            Spacer(Modifier.height(16.dp))
            dev.sexywallet.ui.pw.BrassButton("Fill", enabled = pw.isNotEmpty(), busy = busy) { go(pw.toCharArray()) }
        }
    }

    @Composable
    private fun Root(action: String) {
        val state by PwSession.state.collectAsState()
        val unlocked = state == PwState.UNLOCKED
        BackHandler { cancel() }
        Box(Modifier.fillMaxSize()) {
            // the scrim: tapping it backs out
            Box(Modifier.fillMaxSize().background(Color.Black.copy(if (state == PwState.NONE) 1f else .55f))
                .clickable(remember { MutableInteractionSource() }, null) { cancel() })
            repromptFor?.let { (item, then) ->
                Reprompt(item, onCancel = { repromptFor = null }) { repromptFor = null; then(item) }
            }
            if (repromptFor == null) PwGate(reason(action), sheet = true) {
                when (action) {
                    UNLOCK_ENTRIES -> Busy { unlockEntries() }
                    GET_PASSWORD -> Busy { getPassword() }
                    GET_PASSKEY -> Busy { getPasskey() }
                    CREATE_PASSKEY -> CreatePasskey()
                    CREATE_PASSWORD -> CreatePassword()
                    AUTOFILL_UNLOCK -> {
                        // one obvious login fills straight away; otherwise pick from the vault, this site's first
                        val matches = remember { PwSearch.forTarget(PwSession.fillable(), intent.getStringExtra("domain"), intent.getStringExtra("pkg")) }
                        // the master password was just typed (or a fingerprint given) to get here, so no second ask
                        if (matches.size == 1) Busy { autofillPick(matches[0]) }
                        else Picker(intent.getStringExtra("domain"), intent.getStringExtra("pkg")) { checked(it) { autofillPick(it) } }
                    }
                    AUTOFILL_PICK -> Picker(intent.getStringExtra("domain"), intent.getStringExtra("pkg")) { checked(it) { autofillPick(it) } }
                    AUTOFILL_REPROMPT -> {
                        val item = remember { PwSession.get(intent.getStringExtra("item").orEmpty()) }
                        if (item == null) LaunchedEffect(Unit) { cancel() }
                        else if (!wasUnlocked) Busy { autofillPick(item) }
                        else Reprompt(item, onCancel = { cancel() }) { autofillPick(item) }
                    }
                    AUTOFILL_SAVE -> SaveCard()
                    A11Y_PICK -> Picker(intent.getStringExtra("domain"), intent.getStringExtra("pkg")) { picked ->
                        checked(picked) { item ->
                            PwAccessibilityService.fillWhenBack(intent.getStringExtra("pkg").orEmpty(), item)
                            kotlinx.coroutines.MainScope().launch { PwSession.used(item.id) }
                            setResult(RESULT_OK); finish()
                        }
                    }
                    else -> LaunchedEffect(Unit) { finish() }
                }
            }
        }
    }

    // ---------------------------------------------------------------- shared bits

    /** The bottom card everything decides on. Springs up from below. */
    @Composable
    private fun Card(content: @Composable ColumnScope.() -> Unit) {
        val y = remember { Animatable(1f) }
        LaunchedEffect(Unit) { y.animateTo(0f, spring(.82f, Spring.StiffnessMediumLow)) }
        Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.BottomCenter) {
            Column(
                Modifier.fillMaxWidth().graphicsLayer { translationY = y.value * size.height }
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(Surface1)
                    .clickable(remember { MutableInteractionSource() }, null) {}
                    .imePadding().navigationBarsPadding().padding(start = 24.dp, end = 24.dp, top = 10.dp, bottom = 20.dp),
            ) {
                Box(Modifier.fillMaxWidth().padding(bottom = 12.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Stroke))
                }
                content()
            }
        }
    }

    /** Work with no decision to make: a spinner while [work] runs. */
    @Composable
    private fun Busy(work: suspend () -> Unit) {
        LaunchedEffect(Unit) { work() }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Brass, strokeWidth = 2.5.dp, modifier = Modifier.size(36.dp))
        }
    }

    private fun cancel() {
        if (isFinishing) return
        val r = Intent()
        when (intent.action) {
            GET_PASSKEY, GET_PASSWORD -> PendingIntentHandler.setGetCredentialException(r, GetCredentialCancellationException("Cancelled"))
            CREATE_PASSKEY, CREATE_PASSWORD -> PendingIntentHandler.setCreateCredentialException(r, CreateCredentialCancellationException("Cancelled"))
        }
        setResult(RESULT_CANCELED, r); finish()
    }

    /** A fresh fingerprint (or screen lock) before a passkey signs, when the vault was already open. */
    private suspend fun confirmUser(title: String, sub: String): Boolean = suspendCancellableCoroutine { c ->
        val allowed = if (Build.VERSION.SDK_INT >= 30) BIOMETRIC_STRONG or DEVICE_CREDENTIAL else BIOMETRIC_STRONG
        val p = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { if (c.isActive) c.resume(true) }
            override fun onAuthenticationError(code: Int, msg: CharSequence) { if (c.isActive) c.resume(false) }
        })
        val info = BiometricPrompt.PromptInfo.Builder().setTitle(title).setSubtitle(sub).setAllowedAuthenticators(allowed)
            .apply { if (Build.VERSION.SDK_INT < 30) setNegativeButtonText("Cancel") }.build()
        if (androidx.biometric.BiometricManager.from(this).canAuthenticate(allowed) != androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS) c.resume(true)
        else p.authenticate(info)
    }

    private fun originOf(app: CallingAppInfo): Pair<String, String?>? {
        val o = PwCredentialService.origin(this, app) ?: return null
        return o to (if (o.startsWith("android:")) app.packageName else null)
    }

    // ---------------------------------------------------------------- Credential Manager: get

    private fun unlockEntries() {
        val req = PendingIntentHandler.retrieveBeginGetCredentialRequest(intent) ?: return cancel()
        val r = Intent()
        PendingIntentHandler.setBeginGetCredentialResponse(r, PwCredentialService.entries(this, req))
        setResult(RESULT_OK, r); finish()
    }

    private suspend fun getPassword() {
        val item = PwSession.get(intent.getStringExtra("item").orEmpty()) ?: return cancel()
        if (wasUnlocked && !confirmUser("Sign in as ${item.username.ifBlank { item.title }}", item.title)) return cancel()
        val r = Intent()
        PendingIntentHandler.setGetCredentialResponse(r, GetCredentialResponse(PasswordCredential(item.username.ifBlank { item.title }, item.password)))
        PwSession.used(item.id)
        setResult(RESULT_OK, r); finish()
    }

    private suspend fun getPasskey(confirmed: Boolean = false) {
        val r = Intent()
        fun fail(msg: String) { PendingIntentHandler.setGetCredentialException(r, GetCredentialUnknownException(msg)); setResult(RESULT_OK, r); finish() }
        val req = PendingIntentHandler.retrieveProviderGetCredentialRequest(intent) ?: return fail("No request")
        val item = PwSession.get(intent.getStringExtra("item").orEmpty()) ?: return fail("That passkey is gone")
        val pk = item.passkeys.firstOrNull { it.credentialId == intent.getStringExtra("cred") } ?: return fail("That passkey is gone")
        val opt = req.credentialOptions.filterIsInstance<GetPublicKeyCredentialOption>().firstOrNull() ?: return fail("Not a passkey request")
        val (origin, pkg) = originOf(req.callingAppInfo) ?: return fail("Couldn't tell who's asking")
        val get = runCatching { Passkeys.parseGet(opt.requestJson) }.getOrElse { return fail("Bad request") }
        if (!PwCredentialService.rpAllowed(origin, get.rpId)) return fail("${get.rpId} can't ask from $origin")
        if (!confirmed && wasUnlocked && !confirmUser("Sign in to ${get.rpId}", pk.userName.ifBlank { item.title })) return cancel()
        val counter = Passkeys.nextCounter(pk)
        val json = runCatching { Passkeys.assert(pk, get, origin, pkg, opt.clientDataHash, counter) }.getOrElse { return fail(it.message ?: "Signing failed") }
        PendingIntentHandler.setGetCredentialResponse(r, GetCredentialResponse(PublicKeyCredential(json)))
        val now = System.currentTimeMillis()
        PwSession.upsert(item.copy(lastUsed = now, passkeys = item.passkeys.map { if (it === pk) it.copy(lastUsed = now, counter = counter) else it }))
        setResult(RESULT_OK, r); finish()
    }

    // ---------------------------------------------------------------- Credential Manager: create

    @Composable
    private fun CreatePasskey() {
        val scope = rememberCoroutineScope()
        val req = remember { PendingIntentHandler.retrieveProviderCreateCredentialRequest(intent) }
        val call = req?.callingRequest as? CreatePublicKeyCredentialRequest
        val parsed = remember { call?.let { runCatching { Passkeys.parseCreate(it.requestJson) }.getOrNull() } }
        val who = remember { req?.let { originOf(it.callingAppInfo) } }
        if (req == null || call == null || parsed == null || who == null) { LaunchedEffect(Unit) { failCreate("Couldn't read the request") }; return }
        val (origin, pkg) = who
        val items by PwSession.items.collectAsState()
        val existing = remember(items) {
            parsed.exclude.isNotEmpty() && items.any { i -> i.passkeys.any { p -> parsed.exclude.any { e -> runCatching { PwCrypto.b64ud(e).contentEquals(PwCrypto.b64ud(p.credentialId)) }.getOrDefault(false) } } }
        }
        // the login this passkey joins: same site, same user
        val host = parsed.rpId
        val home = remember(items) {
            PwSearch.forTarget(items, host, null).firstOrNull { it.username.equals(parsed.userName, true) }
                ?: PwSearch.forTarget(items, host, null).firstOrNull { it.passkeys.isEmpty() && it.username.isBlank() }
        }
        var busy by remember { mutableStateOf(false) }
        val allowed = PwCredentialService.rpAllowed(origin, parsed.rpId)

        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(15.dp)).background(Brass.copy(.16f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Key, null, tint = Brass, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (existing) "You already have a passkey here" else "Save a passkey", color = TextHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Text(parsed.rpName.ifBlank { parsed.rpId }, color = TextMid, fontSize = 14.sp)
                }
            }
            Spacer(Modifier.height(18.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink).padding(16.dp)) {
                Text(parsed.userName.ifBlank { parsed.displayName.ifBlank { "Account" } }, color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(parsed.rpId, color = TextMid, fontSize = 13.sp)
                if (home != null) Text("Saved with your “${home.title}” login", color = Brass, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            }
            if (!allowed) Text("$origin isn't allowed to make passkeys for ${parsed.rpId}", color = dev.sexywallet.ui.Negative, fontSize = 13.sp,
                modifier = Modifier.padding(top = 10.dp))
            Spacer(Modifier.height(20.dp))
            BrassButton(if (existing) "Make another" else "Save passkey", enabled = allowed, busy = busy) {
                busy = true
                scope.launch {
                    val c = runCatching { Passkeys.create(parsed, origin, pkg, call.clientDataHash) }.getOrElse { failCreate(it.message ?: "Couldn't make the key"); return@launch }
                    val item = home?.copy(passkeys = home.passkeys + c.passkey, updated = System.currentTimeMillis(),
                        username = home.username.ifBlank { parsed.userName })
                        ?: PwItem(title = parsed.rpName.ifBlank { parsed.rpId }, username = parsed.userName,
                            uris = listOf("https://${parsed.rpId}"), passkeys = listOf(c.passkey))
                    PwSession.upsert(item)
                    val r = Intent()
                    PendingIntentHandler.setCreateCredentialResponse(r, CreatePublicKeyCredentialResponse(c.responseJson))
                    setResult(RESULT_OK, r); finish()
                }
            }
            Spacer(Modifier.height(6.dp))
            GhostButton("Not now", Modifier.fillMaxWidth()) { cancel() }
        }
    }

    private fun failCreate(msg: String) {
        val r = Intent(); PendingIntentHandler.setCreateCredentialException(r, CreateCredentialUnknownException(msg))
        setResult(RESULT_OK, r); finish()
    }

    @Composable
    private fun CreatePassword() {
        val req = remember { PendingIntentHandler.retrieveProviderCreateCredentialRequest(intent) }
        val call = req?.callingRequest as? CreatePasswordRequest
        if (req == null || call == null) { LaunchedEffect(Unit) { failCreate("Couldn't read the request") }; return }
        val web = remember { runCatching { req.callingAppInfo.getOrigin(assets.open("privileged_browsers.json").bufferedReader().readText()) }.getOrNull() }
        val domain = web?.let { hostOf(it) }
        SavePrompt(call.id, call.password, domain, req.callingAppInfo.packageName) {
            val r = Intent(); PendingIntentHandler.setCreateCredentialResponse(r, CreatePasswordResponse())
            setResult(RESULT_OK, r); finish()
        }
    }

    // ---------------------------------------------------------------- autofill

    private fun autofillPick(item: PwItem) {
        val screen = PwAutofillService.screenFrom(intent)
        kotlinx.coroutines.MainScope().launch {
            // remember where it was used so it comes up first next time
            val target = screen.webDomain?.let { "https://$it" } ?: screen.pkg.takeIf { it.isNotBlank() }?.let { "androidapp://$it" }
            val known = PwSearch.forTarget(listOf(item), screen.webDomain, screen.pkg).isNotEmpty()
            PwSession.upsert(item.copy(lastUsed = System.currentTimeMillis(), uris = if (!known && target != null) item.uris + target else item.uris))
            if (PwSession.copyTotp) Totp.parse(item.totp)?.let { t -> PwClipboard.copy(applicationContext, "One-time code", t.code(), sensitive = true, toast = true) }
        }
        setResult(RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, PwAutofillService.dataset(this, screen, item, null, checked = true)))
        finish()
    }

    @Composable
    private fun SaveCard() {
        SavePrompt(intent.getStringExtra("username").orEmpty(), intent.getStringExtra("password").orEmpty(),
            intent.getStringExtra("domain"), intent.getStringExtra("pkg")) { setResult(RESULT_OK); finish() }
    }

    /** "Save this password?", or "Update" when the login is already in the vault. */
    @Composable
    private fun SavePrompt(user: String, pass: String, domain: String?, pkg: String?, onSaved: () -> Unit) {
        val scope = rememberCoroutineScope()
        val items by PwSession.items.collectAsState()
        val ownPkg = pkg?.takeIf { domain == null && it.isNotBlank() }
        val matches = remember(items) { PwSearch.forTarget(items, domain, ownPkg) }
        val same = matches.firstOrNull { it.username.equals(user, true) } ?: matches.firstOrNull { user.isBlank() || it.username.isBlank() }
        val unchanged = same != null && same.password == pass
        LaunchedEffect(unchanged) { if (unchanged) onSaved() }
        val where = domain ?: appLabel(pkg)
        var busy by remember { mutableStateOf(false) }
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (same != null) Monogram(same, 48.dp)
                else Box(Modifier.size(48.dp).clip(RoundedCornerShape(15.dp)).background(Brass.copy(.16f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Key, null, tint = Brass, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (same != null) "Update password?" else "Save password?", color = TextHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Text(where, color = TextMid, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(18.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink).padding(16.dp)) {
                if (user.isNotBlank()) Text(user, color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text("•".repeat(pass.length.coerceIn(8, 16)), color = TextMid, fontSize = 15.sp, letterSpacing = 1.sp)
            }
            Spacer(Modifier.height(20.dp))
            BrassButton(if (same != null) "Update" else "Save", busy = busy) {
                busy = true
                scope.launch {
                    val uri = domain?.let { "https://$it" } ?: pkg?.takeIf { it.isNotBlank() }?.let { "androidapp://$it" }
                    val item = same?.copy(password = pass, username = same.username.ifBlank { user }, updated = System.currentTimeMillis())
                        ?: PwItem(title = domain?.let { baseDomain(it) } ?: appLabel(pkg), username = user, password = pass, uris = listOfNotNull(uri))
                    PwSession.upsert(item)
                    onSaved()
                }
            }
            Spacer(Modifier.height(6.dp))
            GhostButton("Not now", Modifier.fillMaxWidth()) { cancel() }
        }
    }

    private fun appLabel(pkg: String?): String {
        if (pkg.isNullOrBlank()) return "this app"
        return runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
    }

    /** The whole vault, searchable, with this site's or app's logins on top. */
    @Composable
    private fun Picker(domain: String?, pkg: String?, onPick: (PwItem) -> Unit) {
        val own by PwSession.items.collectAsState()
        val shared by SharedPass.items.collectAsState()
        val items = remember(own, shared) { own + shared }
        var q by remember { mutableStateOf("") }
        val ownPkg = pkg?.takeIf { domain == null }
        val top = remember(items) { PwSearch.forTarget(items, domain, ownPkg) }
        val list = remember(items, q) {
            if (q.isBlank()) top + items.filter { it.kind == PwKind.LOGIN && it !in top }.sortedBy { it.title.lowercase() }
            else PwSearch.search(items.filter { it.kind == PwKind.LOGIN }, q).map { it.item }
        }
        Card {
            Text("Fill from vault", color = TextHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(domain ?: appLabel(pkg), color = TextMid, fontSize = 14.sp)
            Spacer(Modifier.height(14.dp))
            SearchPill(q, { q = it }, "Search logins")
            Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                if (q.isBlank() && top.isNotEmpty()) item { Small("For ${domain ?: appLabel(pkg)}") }
                items(list, key = { it.id }) { item ->
                    if (q.isBlank() && top.isNotEmpty() && item == list.getOrNull(top.size)) Small("Everything else")
                    PwRow(item) { onPick(item) }
                }
                if (list.isEmpty()) item {
                    Text("No logins match", color = TextLo, fontSize = 14.sp, modifier = Modifier.padding(vertical = 24.dp).fillMaxWidth())
                }
            }
        }
    }

    @Composable
    private fun Small(t: String) {
        Text(t.uppercase(), color = TextLo, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp,
            modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp))
    }

    companion object {
        const val CREATE_PASSKEY = "dev.sexywallet.pw.CREATE_PASSKEY"
        const val CREATE_PASSWORD = "dev.sexywallet.pw.CREATE_PASSWORD"
        const val GET_PASSKEY = "dev.sexywallet.pw.GET_PASSKEY"
        const val GET_PASSWORD = "dev.sexywallet.pw.GET_PASSWORD"
        const val UNLOCK_ENTRIES = "dev.sexywallet.pw.UNLOCK_ENTRIES"
        const val AUTOFILL_UNLOCK = "dev.sexywallet.pw.AUTOFILL_UNLOCK"
        const val AUTOFILL_PICK = "dev.sexywallet.pw.AUTOFILL_PICK"
        const val AUTOFILL_SAVE = "dev.sexywallet.pw.AUTOFILL_SAVE"
        const val A11Y_PICK = "dev.sexywallet.pw.A11Y_PICK"
        const val AUTOFILL_REPROMPT = "dev.sexywallet.pw.AUTOFILL_REPROMPT"
    }
}
