package dev.sexywallet.ui.pw

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.autofill.AutofillManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Accessibility
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Pin
import androidx.compose.material.icons.outlined.SaveAs
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.rounded.Close
import dev.sexywallet.pw.ImportError
import dev.sexywallet.pw.NeedsPassword
import dev.sexywallet.pw.PwBiometric
import dev.sexywallet.pw.PwImport
import dev.sexywallet.pw.PwSession
import dev.sexywallet.pw.WrongPassword
import dev.sexywallet.pw.autofill.PwAccessibilityService
import dev.sexywallet.pw.PwCredentialService
import dev.sexywallet.ui.Brass
import dev.sexywallet.ui.Negative
import dev.sexywallet.ui.OnBrass
import dev.sexywallet.ui.Page
import dev.sexywallet.ui.Surface2
import dev.sexywallet.ui.TextHi
import dev.sexywallet.ui.TextLo
import dev.sexywallet.ui.TextMid
import dev.sexywallet.ui.press
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PwSettingsPage(onBack: () -> Unit, nav: PwNav) {
    val ctx = LocalContext.current
    val act = ctx as? FragmentActivity
    val scope = rememberCoroutineScope()
    val pkg = ctx.packageName

    // refreshed whenever we come back from system settings
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
    }
    val autofillOn = remember(tick) { runCatching { ctx.getSystemService(AutofillManager::class.java).hasEnabledAutofillServices() }.getOrDefault(false) }
    val credsOn = remember(tick) {
        Build.VERSION.SDK_INT >= 34 && runCatching {
            ctx.getSystemService(android.credentials.CredentialManager::class.java)
                .isEnabledCredentialProviderService(ComponentName(ctx, PwCredentialService::class.java))
        }.getOrDefault(false)
    }
    val a11yOn = remember(tick) { PwAccessibilityService.enabled }
    var a11yWanted by remember { mutableStateOf(PwSession.accessibility) }
    var quick by remember { mutableStateOf(PwSession.quickPasskeys) }
    var bio by remember(tick) { mutableStateOf(PwBiometric.enabled(ctx)) }
    var lockAfter by remember { mutableIntStateOf(PwSession.lockAfter) }
    var pinOn by remember { mutableStateOf(PwSession.pinSet) }
    var clip by remember { mutableIntStateOf(PwSession.clipboardClear) }
    var icons by remember { mutableStateOf(PwSession.showIcons) }
    var match by remember { mutableStateOf(PwSession.defaultMatch) }
    var askSave by remember { mutableStateOf(PwSession.askToSave) }
    var copyTotp by remember { mutableStateOf(PwSession.copyTotp) }
    var sheet by remember { mutableStateOf<String?>(null) }
    val importer = rememberImporter()

    val exportJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching {
                ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(PwImport.toBitwardenJson(PwSession.items.value).toByteArray()) }
            }.isSuccess }
            Toast.makeText(ctx, if (ok) "Exported ${PwSession.items.value.size} items" else "Couldn't write the file", Toast.LENGTH_SHORT).show()
        }
    }
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(PwSession.rawVault()) } }.isSuccess }
            Toast.makeText(ctx, if (ok) "Encrypted backup saved" else "Couldn't write the file", Toast.LENGTH_SHORT).show()
        }
    }
    val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching {
                ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(PwImport.toBitwardenCsv(PwSession.items.value).toByteArray()) }
            }.isSuccess }
            Toast.makeText(ctx, if (ok) "Exported ${PwSession.items.value.count { it.kind == dev.sexywallet.pw.PwKind.LOGIN || it.kind == dev.sexywallet.pw.PwKind.NOTE }} logins and notes" else "Couldn't write the file", Toast.LENGTH_SHORT).show()
        }
    }
    val stamp = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }

    Page("Vault & unlock", onBack) {
        Group("Sync") { PassSyncRow(nav) }
        Group("Fill in other apps") {
            SettingRow(Icons.Outlined.Keyboard, "Autofill", if (autofillOn) "On — logins appear above the keyboard" else "Suggest logins in apps and browsers", on = autofillOn) {
                PwSession.keepThroughNextLeave()
                runCatching { ctx.startActivity(Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).setData(Uri.parse("package:$pkg"))) }
                    .onFailure { ctx.startActivity(Intent(Settings.ACTION_SETTINGS)) }
            }
            if (Build.VERSION.SDK_INT >= 34) SettingRow(Icons.Outlined.TouchApp, "Passkeys while locked",
                when { !quick -> "Off — unlock ${dev.sexywallet.Extras.APP_NAME} first, then pick the passkey"; bio -> "One touch in the sign-in sheet; it sees site and account names"
                    else -> "Listed while locked; turn on Fingerprint for one-touch" }, on = quick) {
                quick = !quick; PwSession.quickPasskeys = quick
            }
            if (Build.VERSION.SDK_INT >= 34) SettingRow(Icons.Outlined.Key, "Passkeys & passwords",
                if (credsOn) "On — sign in with passkeys from the vault" else "Make and use passkeys in Chrome and apps", on = credsOn) {
                PwSession.keepThroughNextLeave()
                runCatching { ctx.startActivity(Intent("android.settings.CREDENTIAL_PROVIDER").setData(Uri.parse("package:$pkg"))) }
                    .onFailure { ctx.startActivity(Intent(Settings.ACTION_SETTINGS)) }
            }
            SettingRow(Icons.Outlined.Accessibility, "Fill with accessibility",
                when { a11yWanted && a11yOn -> "On — a fill button shows by password boxes"; a11yWanted -> "Turn on ${dev.sexywallet.Extras.APP_NAME} in Accessibility to finish"; else -> "For apps and browsers that ignore autofill" },
                on = a11yWanted && a11yOn) {
                a11yWanted = !a11yWanted; PwSession.accessibility = a11yWanted
                if (a11yWanted && !a11yOn) { PwSession.keepThroughNextLeave(); ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            }
            SettingRow(Icons.Outlined.SaveAs, "Ask to save logins", if (askSave) "Offers to save new sign-ins it sees" else "Off — add logins yourself", on = askSave) {
                askSave = !askSave; PwSession.askToSave = askSave
            }
            SettingRow(Icons.Outlined.Timer, "Copy code after filling", if (copyTotp) "The one-time code waits on the clipboard" else "Off", on = copyTotp) {
                copyTotp = !copyTotp; PwSession.copyTotp = copyTotp
            }
            SettingRow(Icons.Outlined.Link, "Default match detection", match.label + " — " + match.hint) { sheet = "match" }
            SettingRow(Icons.Outlined.Block, "Blocked sites and apps", PwSession.blocked.size.let { if (it == 0) "Autofill is offered everywhere" else "$it where autofill stays quiet" }) { sheet = "blocked" }
        }

        Group("Unlock") {
            if (PwBiometric.available(ctx)) SettingRow(Icons.Outlined.Fingerprint, "Fingerprint", if (bio) "Your master password is sealed by your fingerprint" else "Off — type the master password each time", on = bio) {
                if (bio) { PwBiometric.disable(ctx); bio = false } else sheet = "bio"
            }
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Timer, null, tint = TextMid, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(14.dp))
                    Text("Lock after leaving the app", color = TextHi, fontSize = 15.sp)
                }
                Row(Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "Right away", 60 to "1 min", 300 to "5 min", 900 to "15 min", 3600 to "1 hour", -1 to "Never").forEach { (s, l) ->
                        Chip(l, lockAfter == s) { lockAfter = s; PwSession.lockAfter = s }
                    }
                }
            }
            SettingRow(Icons.Outlined.Pin, "Unlock with PIN",
                when { !pinOn -> "A short PIN instead of the master password"; PwSession.pinPersists -> "On — five wrong tries and it switches off"; else -> "On — master password once after each restart" },
                on = pinOn) { if (pinOn) { PwSession.clearPin(); pinOn = false } else sheet = "pin" }
            SettingRow(Icons.Outlined.Password, "Change master password", "Re-seals the vault key; items stay as they are") { sheet = "master" }
        }

        Group("Move your passwords") {
            SettingRow(Icons.Outlined.Download, "Import", "Bitwarden, 1Password, CSVs, or a backup from this app", onClick = importer)
            SettingRow(Icons.Outlined.Upload, "Export for Bitwarden", "A plain .json any Bitwarden can import, passkeys included") { sheet = "export" }
            SettingRow(Icons.Outlined.TableChart, "Export as CSV", "Logins and notes in Bitwarden's CSV layout, for browsers and others") { sheet = "csv" }
            SettingRow(Icons.Outlined.Backup, "Encrypted backup", "The vault file as is; only your master password opens it") { PwSession.keepThroughNextLeave(); backup.launch("sexywallet-vault-$stamp.vault") }
        }

        Group("Vault") {
            SettingRow(Icons.Outlined.Folder, "Folders", "${PwSession.folders().size} — make, rename and delete") { nav.go("folders") }
            SettingRow(Icons.Outlined.Delete, "Trash", "${PwSession.trash.value.size} item${if (PwSession.trash.value.size == 1) "" else "s"} · emptied after ${PwSession.TRASH_DAYS} days") { nav.go("trash") }
            SettingRow(Icons.Outlined.HealthAndSafety, "Vault health", "Weak, reused and breached passwords") { nav.go("health") }
            SettingRow(Icons.Outlined.AutoAwesome, "Generator", "Passwords, passphrases and usernames, with history") { nav.go("generator") }
        }

        Group("Privacy") {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.ContentPaste, null, tint = TextMid, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(14.dp))
                    Text("Clear copied secrets", color = TextHi, fontSize = 15.sp)
                }
                Row(Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(10 to "10 s", 20 to "20 s", 30 to "30 s", 60 to "1 min", 120 to "2 min", 300 to "5 min", 0 to "Never").forEach { (s, l) ->
                        Chip(l, clip == s) { clip = s; PwSession.clipboardClear = s }
                    }
                }
            }
            SettingRow(Icons.Outlined.Image, "Website icons", if (icons) "Fetched once per site from Bitwarden's icon service" else "Off — initials only, nothing is fetched", on = icons) {
                icons = !icons; PwSession.showIcons = icons; if (!icons) Favicons.clear(ctx)
            }
        }

        Group {
            SettingRow(Icons.Outlined.DeleteForever, "Delete vault", "Erases every item on this phone", tint = Negative) { sheet = "wipe" }
        }
        Text("Items are encrypted one by one with AES-256-GCM under a vault key, which is sealed by a key derived from your master password with Argon2id. Nothing leaves this phone.",
            color = TextLo, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 6.dp))
    }

    when (sheet) {
        "bio" -> MasterSheet("Unlock with fingerprint", "Type your master password once to seal it with your fingerprint.", "Continue", { sheet = null }) { m ->
            if (act == null) false else { val ok = PwBiometric.enable(act, m); bio = ok; ok }
        }
        "export" -> MasterSheet("Export unencrypted", "The file holds every password in plain text. Confirm with your master password.", "Choose where to save", { sheet = null }) { _ ->
            PwSession.keepThroughNextLeave(); exportJson.launch("sexywallet-export-$stamp.json"); true
        }
        "master" -> ChangeMasterSheet { sheet = null }
        "csv" -> MasterSheet("Export unencrypted", "The CSV holds every password in plain text. Confirm with your master password.", "Choose where to save", { sheet = null }) { _ ->
            PwSession.keepThroughNextLeave(); exportCsv.launch("sexywallet-export-$stamp.csv"); true
        }
        "pin" -> PinSheet(onDismiss = { sheet = null }) { pinOn = true }
        "match" -> MatchSheet(match, onDismiss = { sheet = null }) { m -> if (m != dev.sexywallet.pw.UriMatch.DEFAULT) { match = m; PwSession.defaultMatch = m } }
        "blocked" -> BlockedSheet { sheet = null }
        "wipe" -> MasterSheet("Delete the vault?", "Every card, bank, ID, login, passkey and note on this phone goes. Export first if you want a copy.", "Delete everything", { sheet = null }, danger = true) { _ ->
            PwSession.wipe(); onBack(); true
        }
    }
}

@Composable
fun SettingRow(icon: ImageVector, title: String, sub: String, on: Boolean? = null, tint: Color = TextHi, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().press(onClick = onClick).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (tint == TextHi) TextMid else tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = tint, fontSize = 15.sp)
            Text(sub, color = TextMid, fontSize = 12.sp, lineHeight = 17.sp)
        }
        if (on != null) {
            Spacer(Modifier.width(10.dp))
            Toggle(on)
        }
    }
}

@Composable
fun Toggle(on: Boolean) {
    val x by androidx.compose.animation.core.animateDpAsState(if (on) 18.dp else 2.dp, androidx.compose.animation.core.spring(.7f, 600f), label = "t")
    val bg by androidx.compose.animation.animateColorAsState(if (on) Brass else Surface2, label = "bg")
    Box(Modifier.width(42.dp).height(26.dp).clip(CircleShape).background(bg)) {
        Box(Modifier.padding(start = x, top = 3.dp).size(20.dp).clip(CircleShape).background(if (on) OnBrass else TextLo))
    }
}

/** Asks for the master password, checks it, then runs [action]. */
@Composable
fun MasterSheet(title: String, body: String, button: String, onDismiss: () -> Unit, danger: Boolean = false, action: suspend (CharArray) -> Boolean) {
    val scope = rememberCoroutineScope()
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    PwSheet(onDismiss) { closer ->
        Text(title, color = TextHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(body, color = TextMid, fontSize = 14.sp, lineHeight = 20.sp)
        Spacer(Modifier.height(18.dp))
        fun go() {
            if (pw.isEmpty() || busy) return
            busy = true; err = null
            scope.launch {
                val m = pw.toCharArray()
                try {
                    if (!PwSession.verify(m)) { err = "That's not the master password"; return@launch }
                    if (action(m)) closer.close()
                } catch (e: Exception) { err = e.message ?: "That didn't work" } finally { m.fill(' '); busy = false }
            }
        }
        PwInput("Master password", pw, { pw = it; err = null }, secret = true, error = err != null, ime = ImeAction.Done, onIme = ::go)
        AnimatedVisibility(err != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Text(err.orEmpty(), color = Negative, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
        }
        Spacer(Modifier.height(18.dp))
        if (danger) Box(
            Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(16.dp)).background(if (pw.isNotEmpty()) Negative else Surface2).press(enabled = pw.isNotEmpty()) { go() },
            contentAlignment = Alignment.Center,
        ) { Text(if (busy) "Checking…" else button, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
        else BrassButton(button, enabled = pw.isNotEmpty(), busy = busy) { go() }
    }
}

@Composable
private fun ChangeMasterSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val act = ctx as? FragmentActivity
    val scope = rememberCoroutineScope()
    var old by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val ok = old.isNotEmpty() && new.length >= 8 && dev.sexywallet.pw.PwGenerator.strength(new) >= 2 && new == again
    PwSheet(onDismiss) { closer ->
        Text("Change master password", color = TextHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(16.dp))
        PwInput("Current", old, { old = it; err = null }, secret = true, error = err != null)
        Spacer(Modifier.height(10.dp))
        PwInput("New", new, { new = it }, secret = true)
        Spacer(Modifier.height(8.dp))
        StrengthBar(new, Modifier.padding(horizontal = 4.dp))
        Spacer(Modifier.height(10.dp))
        PwInput("New, again", again, { again = it }, secret = true, error = again.isNotEmpty() && again != new, ime = ImeAction.Done)
        if (err != null) Text(err.orEmpty(), color = Negative, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
        Spacer(Modifier.height(18.dp))
        BrassButton("Change", enabled = ok, busy = busy) {
            busy = true
            scope.launch {
                val o = old.toCharArray(); val n = new.toCharArray()
                try {
                    PwSession.changeMaster(o, n)
                    if (PwBiometric.enabled(ctx) && act != null) { PwBiometric.disable(ctx); runCatching { PwBiometric.enable(act, n) } }
                    Toast.makeText(ctx, "Master password changed", Toast.LENGTH_SHORT).show()
                    closer.close()
                } catch (e: WrongPassword) { err = "The current password isn't right" }
                catch (e: Exception) { err = e.message } finally { o.fill(' '); n.fill(' '); busy = false }
            }
        }
    }
}

/**
 * The import flow: pick a file, ask for its password if it has one, fold new items into the vault and say how
 * many came in. Returns the function that starts it; its sheets render where this is called.
 */
@Composable
fun rememberImporter(): () -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var bytes by remember { mutableStateOf<ByteArray?>(null) }
    var askPw by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    suspend fun run(b: ByteArray, password: String?): String? {
        busy = true
        try {
            val r = withContext(Dispatchers.Default) { PwImport.parse(b, password) }
            val fresh = PwImport.dedupe(PwSession.items.value, r.items)
            PwSession.upsertAll(fresh)
            val pk = fresh.sumOf { it.passkeys.size }
            val dup = r.items.size - fresh.size
            result = buildString {
                append("${fresh.size} item${if (fresh.size == 1) "" else "s"} from ${r.source}")
                if (pk > 0) append(", $pk passkey${if (pk == 1) "" else "s"}")
                if (dup > 0) append(". $dup already here")
                if (r.skipped > 0) append(". ${r.skipped} skipped")
            }
            bytes = null; askPw = null
            return null
        } catch (e: NeedsPassword) {
            askPw = e.kind; return null
        } catch (e: WrongPassword) {
            return "That password doesn't open this file"
        } catch (e: ImportError) {
            result = null; bytes = null; Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show(); return e.message
        } catch (e: Exception) {
            bytes = null; Toast.makeText(ctx, "Couldn't read that file: ${e.message}", Toast.LENGTH_LONG).show(); return e.message
        } finally { busy = false }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val b = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }.getOrNull() }
            if (b == null) { Toast.makeText(ctx, "Couldn't open that file", Toast.LENGTH_SHORT).show(); return@launch }
            bytes = b; run(b, null)
        }
    }

    askPw?.let { kind ->
        var pw by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        PwSheet({ askPw = null; bytes = null }) { closer ->
            val ours = kind == "SexyWallet"
            Text(if (ours) "Backup's master password" else "$kind export password", color = TextHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(if (ours) "The master password this vault had when it was saved. Its items join the ones here." else "The password you set when exporting from $kind, not your account password.",
                color = TextMid, fontSize = 14.sp, lineHeight = 20.sp)
            Spacer(Modifier.height(18.dp))
            fun go() { val b = bytes ?: return; scope.launch { err = run(b, pw); if (err == null && askPw == null) closer.close() } }
            PwInput("File password", pw, { pw = it; err = null }, secret = true, error = err != null, ime = ImeAction.Done, onIme = ::go)
            if (err != null) Text(err.orEmpty(), color = Negative, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
            Spacer(Modifier.height(18.dp))
            BrassButton("Import", enabled = pw.isNotEmpty(), busy = busy) { go() }
        }
    }
    result?.let { msg ->
        PwSheet({ result = null }) { closer ->
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(Brass.copy(.16f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Restore, null, tint = Brass, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.height(14.dp))
            Text("Imported", color = TextHi, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(msg, color = TextMid, fontSize = 14.sp, lineHeight = 20.sp)
            Spacer(Modifier.height(20.dp))
            BrassButton("Done") { closer.close() }
        }
    }
    return { PwSession.keepThroughNextLeave(); picker.launch(arrayOf("*/*")) }
}


/** Set a PIN: four to eight digits, twice. Optionally only until the app restarts, as Bitwarden offers. */
@Composable
private fun PinSheet(onDismiss: () -> Unit, onSet: () -> Unit) {
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var persist by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    val ok = pin.length in 4..8 && pin == again
    PwSheet(onDismiss) { closer ->
        Text("Unlock with PIN", color = TextHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text("Four to eight digits. The vault key is sealed under it; five wrong tries and the PIN is wiped.", color = TextMid, fontSize = 14.sp, lineHeight = 20.sp)
        Spacer(Modifier.height(16.dp))
        PwInput("PIN", pin, { v -> pin = v.filter { it.isDigit() }.take(8) }, secret = true, keyboard = androidx.compose.ui.text.input.KeyboardType.NumberPassword)
        Spacer(Modifier.height(10.dp))
        PwInput("PIN again", again, { v -> again = v.filter { it.isDigit() }.take(8) }, secret = true, error = again.isNotEmpty() && again != pin,
            keyboard = androidx.compose.ui.text.input.KeyboardType.NumberPassword, ime = ImeAction.Done)
        Spacer(Modifier.height(8.dp))
        SettingRow(Icons.Outlined.Restore, "Keep after restart", if (persist) "The PIN works until you turn it off" else "Master password once after each app restart", on = persist) { persist = !persist }
        Spacer(Modifier.height(14.dp))
        BrassButton("Set PIN", enabled = ok, busy = busy) {
            busy = true
            scope.launch { try { PwSession.setPin(pin, persist); onSet(); closer.close() } finally { busy = false } }
        }
    }
}

/** Hosts and app packages autofill leaves alone. */
@Composable
private fun BlockedSheet(onDismiss: () -> Unit) {
    var list by remember { mutableStateOf(PwSession.blocked.sorted()) }
    var add by remember { mutableStateOf("") }
    fun save(l: List<String>) { list = l.distinct().sorted(); PwSession.blocked = list.toSet() }
    PwSheet(onDismiss) { _ ->
        Text("Blocked sites and apps", color = TextHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text("Autofill won't offer anything on these", color = TextMid, fontSize = 13.sp)
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                PwInput("example.com or com.app.name", add, { add = it }, keyboard = androidx.compose.ui.text.input.KeyboardType.Uri, ime = ImeAction.Done,
                    onIme = { dev.sexywallet.pw.hostOf(add)?.let { save(list + it) }; add = "" })
            }
            Spacer(Modifier.width(8.dp))
            GhostButton("Add", color = Brass) { dev.sexywallet.pw.hostOf(add)?.let { save(list + it) }; add = "" }
        }
        Spacer(Modifier.height(12.dp))
        if (list.isEmpty()) Text("Nothing blocked", color = TextLo, fontSize = 13.sp, modifier = Modifier.padding(4.dp))
        else Group {
            list.forEach { h ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(h, color = TextHi, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    IconBtn(Icons.Rounded.Close, "Remove", tint = TextLo) { save(list - h) }
                }
            }
        }
    }
}
