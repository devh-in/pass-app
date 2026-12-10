package dev.sexywallet.ui.pw

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.SaveAlt
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.provider.OpenableColumns
import androidx.compose.ui.text.style.TextOverflow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import dev.sexywallet.pw.PwBiometric
import dev.sexywallet.pw.PwSession
import dev.sexywallet.pw.PwState
import dev.sexywallet.pw.WrongPassword
import dev.sexywallet.ui.Brass
import dev.sexywallet.ui.Ease
import dev.sexywallet.ui.Ink
import dev.sexywallet.ui.Negative
import dev.sexywallet.ui.OnBrass
import dev.sexywallet.ui.Stroke
import dev.sexywallet.ui.Surface1
import dev.sexywallet.ui.TextHi
import dev.sexywallet.ui.TextLo
import dev.sexywallet.ui.TextMid
import dev.sexywallet.ui.press
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Shows setup or unlock until the vault is open, then [content]. */
@Composable
fun PwGate(reason: String? = null, autoBiometric: Boolean = true, sheet: Boolean = false, content: @Composable () -> Unit) {
    val state by PwSession.state.collectAsState()
    AnimatedContent(
        state,
        transitionSpec = {
            (fadeIn(tween(420, 120, Ease)) + slideInVertically(tween(520, 80, Ease)) { it / 14 }) togetherWith fadeOut(tween(200))
        },
        label = "gate",
    ) { s ->
        when (s) {
            PwState.NONE -> SetupPane()
            PwState.LOCKED -> UnlockPane(reason, autoBiometric, sheet)
            PwState.UNLOCKED -> content()
        }
    }
}

/** The unlock as a card over whatever app asked: springs up from the bottom, the app stays visible behind. */
@Composable
private fun GateSheet(content: @Composable ColumnScope.() -> Unit) {
    val y = remember { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(Unit) { y.animateTo(0f, spring(.82f, Spring.StiffnessMediumLow)) }
    Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier.fillMaxWidth().graphicsLayer { translationY = y.value * size.height }
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(Surface1)
                .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}
                .imePadding().navigationBarsPadding().padding(start = 24.dp, end = 24.dp, top = 10.dp, bottom = 20.dp),
            content = {
                Box(Modifier.fillMaxWidth().padding(bottom = 14.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Stroke))
                }
                content()
            },
        )
    }
}

@Composable
private fun GateShell(content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Ink)
            .background(Brush.radialGradient(listOf(Brass.copy(.10f), Color.Transparent), radius = 1100f,
                center = androidx.compose.ui.geometry.Offset(540f, 280f))),
    ) {
        Column(
            Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp).navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally, content = content,
        )
    }
}

@Composable
fun UnlockPane(reason: String? = null, autoBiometric: Boolean = true, sheet: Boolean = false) {
    val ctx = LocalContext.current
    val act = ctx as? FragmentActivity
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val kb = LocalSoftwareKeyboardController.current
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var errKey by remember { mutableIntStateOf(0) }
    var open by remember { mutableStateOf(false) }
    val bio = remember { act != null && PwBiometric.enabled(ctx) }
    val focus = remember { FocusRequester() }
    var forgot by remember { mutableStateOf(false) }
    var usePin by remember { mutableStateOf(PwSession.pinSet) }

    suspend fun tryUnlock(chars: CharArray) {
        busy = true; error = null
        try {
            PwSession.unlock(chars)
            open = true
            haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        } catch (e: WrongPassword) {
            error = e.message; errKey++; pw = ""
            haptic.performHapticFeedback(HapticFeedbackType.Reject)
        } catch (e: Exception) {
            error = e.message ?: "Couldn't open the vault"
        } finally { chars.fill(' '); busy = false }
    }

    fun withBio() {
        if (act == null || busy) return
        scope.launch {
            try {
                val m = PwBiometric.unseal(act) ?: run { runCatching { focus.requestFocus() }; return@launch }
                tryUnlock(m)
            } catch (e: PwBiometric.Invalidated) { error = e.message }
        }
    }


    suspend fun tryPin(pin: String) {
        busy = true; error = null
        try {
            PwSession.unlockWithPin(pin)
            open = true
            haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        } catch (e: PwSession.WrongPin) {
            error = e.message; errKey++; pw = ""
            if (e.left == 0) usePin = false
            haptic.performHapticFeedback(HapticFeedbackType.Reject)
        } catch (e: Exception) {
            error = e.message ?: "Couldn't open the vault"
        } finally { busy = false }
    }
    fun submit() { if (pw.isEmpty() || busy) return; kb?.hide(); val v = pw; scope.launch { if (usePin) tryPin(v) else tryUnlock(v.toCharArray()) } }
    val fieldLabel = if (usePin) "PIN" else "Master password"

    LaunchedEffect(Unit) {
        if (bio && autoBiometric) { delay(250); withBio() } else { delay(350); runCatching { focus.requestFocus() } }
    }

    if (sheet) GateSheet {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            KeyMedallion(busy = busy, open = open, error = errKey > 0 && error != null, size = 40.dp)
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(dev.sexywallet.Extras.APP_NAME, color = TextHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
                Text(reason ?: "Locked with your master password", color = TextMid, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(14.dp))
        PwInput(fieldLabel, pw, { v -> pw = if (usePin) v.filter { it.isDigit() }.take(8) else v; error = null }, secret = true, error = error != null, focus = focus,
            keyboard = if (usePin) androidx.compose.ui.text.input.KeyboardType.NumberPassword else androidx.compose.ui.text.input.KeyboardType.Text,
            ime = ImeAction.Done, onIme = ::submit)
        AnimatedVisibility(error != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Text(error.orEmpty(), color = Negative, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp))
        }
        if (PwSession.pinSet) GhostButton(if (usePin) "Use master password" else "Use PIN", color = TextLo) { usePin = !usePin; pw = ""; error = null }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (bio) {
                Box(Modifier.size(54.dp).clip(RoundedCornerShape(17.dp)).background(Brass.copy(.14f)).press { withBio() },
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Fingerprint, "Use fingerprint", tint = Brass, modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.width(10.dp))
            }
            Box(Modifier.weight(1f)) {
                BrassButton(if (busy) "Unlocking" else "Unlock", enabled = pw.isNotEmpty(), busy = busy, icon = Icons.Rounded.LockOpen) { submit() }
            }
        }
    } else GateShell {
        Spacer(Modifier.height(96.dp))
        KeyMedallion(busy = busy, open = open, error = errKey > 0 && error != null)
        Spacer(Modifier.height(8.dp))
        Text(dev.sexywallet.Extras.APP_NAME, color = TextHi, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp)
        Spacer(Modifier.height(6.dp))
        Text(reason ?: if (usePin) "Locked · enter your PIN" else "Locked with your master password", color = TextMid, fontSize = 14.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(32.dp))
        PwInput(fieldLabel, pw, { v -> pw = if (usePin) v.filter { it.isDigit() }.take(8) else v; error = null }, secret = true, error = error != null, focus = focus,
            keyboard = if (usePin) androidx.compose.ui.text.input.KeyboardType.NumberPassword else androidx.compose.ui.text.input.KeyboardType.Text,
            ime = ImeAction.Done, onIme = ::submit)
        AnimatedVisibility(error != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Text(error.orEmpty(), color = Negative, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp))
        }
        Spacer(Modifier.height(18.dp))
        BrassButton(if (busy) "Unlocking" else "Unlock", enabled = pw.isNotEmpty(), busy = busy, icon = Icons.Rounded.LockOpen) { submit() }
        if (PwSession.pinSet) {
            Spacer(Modifier.height(6.dp))
            GhostButton(if (usePin) "Use master password" else "Use PIN", color = TextMid) { usePin = !usePin; pw = ""; error = null; runCatching { focus.requestFocus() } }
        }
        if (bio) {
            Spacer(Modifier.height(10.dp))
            GhostButton("Use fingerprint", icon = Icons.Rounded.Fingerprint, color = Brass) { withBio() }
        }
        Spacer(Modifier.height(if (bio) 2.dp else 10.dp))
        GhostButton("Forgot password?", color = TextLo) { kb?.hide(); forgot = true }
        Spacer(Modifier.height(40.dp))
    }
    if (forgot) ForgotSheet { forgot = false }
}

/**
 * Nobody can reset the master password, so forgetting it means starting over. The old vault is first saved, still
 * locked, wherever the user likes; if the password comes back later, importing that file merges it into the new vault.
 */
@Composable
private fun ForgotSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var savedTo by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val stamp = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(PwSession.rawVault()) } }.isSuccess }
            if (ok) {
                savedTo = runCatching {
                    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                }.getOrNull() ?: "Where you picked"
                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
            } else Toast.makeText(ctx, "Couldn't write the file", Toast.LENGTH_SHORT).show()
        }
    }

    PwSheet(onDismiss) { closer ->
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(Brass.copy(.16f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Key, null, tint = Brass, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text("Forgot your master password?", color = TextHi, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
        Spacer(Modifier.height(6.dp))
        Text("It's never stored, so it can't be reset. Keep the locked vault as a file and start over. If the password comes back to you, import that file in Vault settings and everything returns.",
            color = TextMid, fontSize = 14.sp, lineHeight = 20.sp)
        Spacer(Modifier.height(22.dp))

        AnimatedContent(savedTo, transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(160)) }, label = "saved") { to ->
            if (to == null) BrassButton("Save the locked vault", icon = Icons.Rounded.SaveAlt) { save.launch("sexywallet-locked-$stamp.vault") }
            else Row(
                Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(17.dp)).background(Surface1).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(24.dp).clip(RoundedCornerShape(8.dp)).background(Brass), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Check, null, tint = OnBrass, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Locked copy saved", color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text(to, color = TextMid, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        val armed = savedTo != null || confirm
        Box(
            Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(17.dp))
                .background(if (armed) Negative else Negative.copy(.14f))
                .press {
                    if (!armed) { confirm = true; haptic.performHapticFeedback(HapticFeedbackType.Reject) }
                    else { PwSession.wipe(); closer.close() }
                },
            contentAlignment = Alignment.Center,
        ) {
            val label = when { savedTo != null -> "Start fresh"; confirm -> "Erase without a copy"; else -> "Start fresh without a copy" }
            AnimatedContent(label, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(140)) }, label = "erase") { t ->
                Text(t,
                    color = if (armed) Color.White else Negative, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        AnimatedVisibility(confirm && savedTo == null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Text("Every card, bank, ID, login, passkey and note here is gone for good. Tap again to erase.", color = TextLo, fontSize = 12.sp,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
        }
    }
}

@Composable
fun SetupPane() {
    val ctx = LocalContext.current
    remember { dev.sexywallet.pw.PassSync.init(ctx) }
    val sync by dev.sexywallet.pw.PassSync.ui.collectAsState()
    var restoring by remember { mutableStateOf(sync.signedIn) }
    // back from signing in: carry on restoring
    LaunchedEffect(sync.signedIn) { if (sync.signedIn) restoring = true }
    if (restoring) return RestorePane(sync.signedIn, sync.emails.firstOrNull().orEmpty()) { restoring = false }
    val act = ctx as? FragmentActivity
    val scope = rememberCoroutineScope()
    var pw by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var bio by remember { mutableStateOf(PwBiometric.available(ctx)) }
    var busy by remember { mutableStateOf(false) }
    val strong = dev.sexywallet.pw.PwGenerator.strength(pw) >= 2 && pw.length >= 8
    val match = pw == again
    val f2 = remember { FocusRequester() }

    GateShell {
        Spacer(Modifier.height(80.dp))
        KeyMedallion(busy = busy, open = false, error = false, size = 84.dp)
        Text("Your wallet, sealed", color = TextHi, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text("Pick a master password. Cards, banks, IDs, passwords and codes are all encrypted with it, on this phone only. Nobody can reset it, so make it one you'll remember.",
            color = TextMid, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(28.dp))
        PwInput("Master password", pw, { pw = it }, secret = true, onIme = { runCatching { f2.requestFocus() } })
        Spacer(Modifier.height(10.dp))
        StrengthBar(pw, Modifier.padding(horizontal = 4.dp))
        Spacer(Modifier.height(14.dp))
        PwInput("Type it again", again, { again = it }, secret = true, error = again.isNotEmpty() && !match, focus = f2, ime = ImeAction.Done)
        if (PwBiometric.available(ctx)) {
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface1).press { bio = !bio }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Fingerprint, null, tint = if (bio) Brass else TextLo, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Unlock with fingerprint", color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text("Your master password is sealed by your fingerprint", color = TextMid, fontSize = 12.sp)
                }
                Box(Modifier.size(24.dp).clip(RoundedCornerShape(8.dp)).background(if (bio) Brass else Stroke), contentAlignment = Alignment.Center) {
                    if (bio) Icon(Icons.Rounded.Check, null, tint = OnBrass, modifier = Modifier.size(16.dp))
                }
            }
        }
        Spacer(Modifier.height(22.dp))
        BrassButton("Create vault", enabled = strong && match, busy = busy) {
            scope.launch {
                busy = true
                val chars = pw.toCharArray()
                if (bio && act != null) runCatching { PwBiometric.enable(act, chars) }
                PwSession.create(chars)
                chars.fill(' ')
                busy = false
            }
        }
        if (pw.isNotEmpty() && !strong) Text("Use at least 8 characters with a mix of letters, numbers or symbols", color = TextLo, fontSize = 12.sp,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp))
        Spacer(Modifier.height(14.dp))
        GhostButton("Restore from pass.devh.in", Modifier.fillMaxWidth()) { restoring = true }
        Spacer(Modifier.height(40.dp))
    }
}

/** A phone without a vault takes the one kept on pass.devh.in: sign in, then that vault's master password. */
@Composable
private fun RestorePane(signedIn: Boolean, email: String, onCreate: () -> Unit) {
    val ctx = LocalContext.current
    val act = ctx as? FragmentActivity
    val scope = rememberCoroutineScope()
    var pw by remember { mutableStateOf("") }
    var bio by remember { mutableStateOf(PwBiometric.available(ctx)) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    GateShell {
        Spacer(Modifier.height(80.dp))
        KeyMedallion(busy = busy, open = false, error = error != null, size = 84.dp)
        Text("Restore your vault", color = TextHi, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        if (!signedIn) {
            Text("Sign in to pass.devh.in, then type the master password of the vault you keep there. Everything comes back: cards, banks, passkeys, passwords and settings.",
                color = TextMid, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(28.dp))
            BrassButton("Sign in to pass.devh.in") { dev.sexywallet.pw.PassSync.signIn(ctx) }
        } else {
            Text(buildString { append("Signed in"); if (email.isNotEmpty()) append(" as $email"); append(". Type this vault's master password.") },
                color = TextMid, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(28.dp))
            PwInput("Master password", pw, { pw = it; error = null }, secret = true, error = error != null, ime = ImeAction.Done)
            error?.let { Text(it, color = TextLo, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) }
            if (PwBiometric.available(ctx)) {
                Spacer(Modifier.height(14.dp))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface1).press { bio = !bio }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Fingerprint, null, tint = if (bio) Brass else TextLo, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Text("Unlock with fingerprint", color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Box(Modifier.size(24.dp).clip(RoundedCornerShape(8.dp)).background(if (bio) Brass else Stroke), contentAlignment = Alignment.Center) {
                        if (bio) Icon(Icons.Rounded.Check, null, tint = OnBrass, modifier = Modifier.size(16.dp))
                    }
                }
            }
            Spacer(Modifier.height(22.dp))
            BrassButton("Restore", enabled = pw.isNotEmpty(), busy = busy) {
                scope.launch {
                    busy = true
                    val chars = pw.toCharArray()
                    try {
                        dev.sexywallet.pw.PassSync.restore(chars)
                        if (bio && act != null) runCatching { PwBiometric.enable(act, chars) }
                    } catch (e: dev.sexywallet.pw.WrongPassword) {
                        error = "That's not this vault's master password"
                    } catch (e: Exception) {
                        error = e.message ?: "Couldn't restore"
                    } finally {
                        chars.fill(' ')
                        busy = false
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            GhostButton("Use another account", Modifier.fillMaxWidth()) { dev.sexywallet.pw.PassSync.signOut() }
        }
        Spacer(Modifier.height(8.dp))
        GhostButton("Create a new vault instead", Modifier.fillMaxWidth(), onClick = onCreate)
        Spacer(Modifier.height(40.dp))
    }
}
