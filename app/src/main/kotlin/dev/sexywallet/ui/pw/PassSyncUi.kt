package dev.sexywallet.ui.pw

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sexywallet.pw.PassSync
import dev.sexywallet.pw.PwItem
import dev.sexywallet.pw.WrongPassword
import dev.sexywallet.ui.Brass
import dev.sexywallet.ui.Negative
import dev.sexywallet.ui.Page
import dev.sexywallet.ui.Stroke
import dev.sexywallet.ui.Surface1
import dev.sexywallet.ui.Surface2
import dev.sexywallet.ui.TextHi
import dev.sexywallet.ui.TextLo
import dev.sexywallet.ui.TextMid
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private fun kb(n: Long) = if (n < 1 shl 20) "${maxOf(1, n / 1024)} KB" else "%.1f MB".format(n / 1048576.0)

private fun ago(t: Long): String {
    if (t == 0L) return "never"
    val s = (System.currentTimeMillis() - t) / 1000
    return when { s < 60 -> "just now"; s < 3600 -> "${s / 60} min ago"; s < 86400 -> "${s / 3600} h ago"; else -> DateFormat.getDateInstance().format(Date(t)) }
}

/** The settings row for sync, showing where it stands. */
@Composable
fun PassSyncRow(nav: PwNav) {
    val ui by PassSync.ui.collectAsState()
    val sub = when {
        !ui.signedIn -> "Off — sync this vault to other phones and the web"
        ui.merge != null -> "Waiting for you: pass.devh.in has another vault"
        ui.conflicts.isNotEmpty() -> "${ui.conflicts.size} item${if (ui.conflicts.size == 1) "" else "s"} changed in two places"
        ui.error != null -> ui.error!!
        ui.busy -> "Syncing…"
        else -> "${ui.emails.firstOrNull().orEmpty()} · synced ${ago(ui.lastSync)}"
    }
    SettingRow(if (ui.signedIn) Icons.Outlined.CloudSync else Icons.Outlined.CloudOff, "Sync with pass.devh.in", sub,
        tint = if (ui.signedIn && (ui.conflicts.isNotEmpty() || ui.merge != null)) Brass else TextHi) { nav.go("sync") }
}

/** A banner for the vault's front page when sync needs the person. */
@Composable
fun PassSyncBanner(nav: PwNav) {
    val ui by PassSync.ui.collectAsState()
    val text = when {
        ui.merge != null -> "pass.devh.in has another vault. Choose how to combine them."
        ui.conflicts.isNotEmpty() -> "${ui.conflicts.size} item${if (ui.conflicts.size == 1) " was" else "s were"} changed here and on another device. Pick which to keep."
        ui.masterChanged -> "Your master password was changed on another device. Use the new one from now on."
        else -> return
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp).clip(RoundedCornerShape(18.dp)).background(Brass.copy(.12f))
            .border(1.dp, Brass.copy(.35f), RoundedCornerShape(18.dp)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.AutoMirrored.Outlined.MergeType, null, tint = Brass, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, color = TextHi, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f))
        GhostButton(if (ui.masterChanged && ui.merge == null && ui.conflicts.isEmpty()) "OK" else "Open", color = Brass) {
            if (ui.masterChanged && ui.merge == null && ui.conflicts.isEmpty()) PassSync.dismissError() else nav.go("sync")
        }
    }
}

@Composable
fun PassSyncPage(nav: PwNav) {
    val ctx = LocalContext.current
    val ui by PassSync.ui.collectAsState()
    val scope = rememberCoroutineScope()

    Page("pass.devh.in", nav.back) {
        if (!ui.signedIn) {
            Group {
                Column(Modifier.padding(18.dp)) {
                    Icon(Icons.Outlined.CloudSync, null, tint = Brass, modifier = Modifier.size(30.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("Your vault on every device", color = TextHi, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text("Passwords, codes, passkeys, cards, UPI, banks and IDs sync with your other phones and open on pass.devh.in in any browser. " +
                        "Items are compressed and encrypted here before they leave; only your master password opens them. " +
                        (if (dev.sexywallet.Extras.BANKS) "Kotak and slice show what this phone last read; Aadhaar's biometric features stay on phones." else ""),
                        color = TextMid, fontSize = 14.sp, lineHeight = 20.sp)
                    Spacer(Modifier.height(18.dp))
                    BrassButton("Sign in with your email") { PassSync.signIn(ctx) }
                    Spacer(Modifier.height(8.dp))
                    Text("Any address works. Already syncing from another phone? Sign in with the same address and the two vaults merge.",
                        color = TextLo, fontSize = 12.sp, lineHeight = 17.sp)
                }
            }
            return@Page
        }

        ui.merge?.let { MergeCard(it.items) }

        if (ui.conflicts.isNotEmpty()) {
            Text("CHANGED IN TWO PLACES", color = TextLo, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp,
                modifier = Modifier.padding(start = 6.dp, top = 6.dp, bottom = 8.dp))
            ui.conflicts.forEach { c -> ConflictCard(c) }
            Spacer(Modifier.height(8.dp))
        }

        if (ui.error != null) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Negative.copy(.12f)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.WarningAmber, null, tint = Negative, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(ui.error!!, color = TextHi, fontSize = 13.sp, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(16.dp))
        }

        Group("Account") {
            ui.emails.forEach { e -> Field(null, e) }
            SettingRow(Icons.Outlined.AlternateEmail, "Add an address", "Sign in with any of them; one vault") { PassSync.addAddress(ctx) }
        }

        Group("Sync") {
            SettingRow(Icons.Outlined.Sync, if (ui.busy) "Syncing…" else "Sync now", "Last synced ${ago(ui.lastSync)}") { scope.launch { PassSync.syncNow() } }
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.CloudDone, null, tint = TextMid, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(14.dp))
                    Text(
                        if (ui.quota == null) "${kb(ui.size)} in your devh Drive · no limit" else "${kb(ui.size)} of ${kb(ui.quota!!)}",
                        color = TextHi, fontSize = 15.sp,
                    )
                }
                ui.quota?.let { q ->
                    val f = (ui.size.toFloat() / q).coerceIn(0f, 1f)
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Surface2)) {
                        Box(Modifier.fillMaxWidth(f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(if (f > .8f) Negative else Brass))
                    }
                    if (f > .8f) Text("Nearly full. Add a devh.in address for unlimited storage in your devh Drive.", color = TextLo, fontSize = 12.sp,
                        modifier = Modifier.padding(top = 8.dp))
                }
            }
            SettingRow(Icons.Outlined.Language, "Open pass.devh.in", "The same vault in a browser") {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PassSync.BASE)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }

        Group {
            SettingRow(Icons.AutoMirrored.Outlined.Logout, "Sign out of pass.devh.in", "This phone stops syncing; its vault stays", tint = Negative) { PassSync.signOut() }
        }
        Text("The server keeps each item compressed and encrypted, plus the master-password-sealed vault key. It never sees the password or anything inside.",
            color = TextLo, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 6.dp))
    }
}

@Composable
private fun MergeCard(count: Int) {
    val scope = rememberCoroutineScope()
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var confirmReplace by remember { mutableStateOf(false) }
    fun go(mode: PassSync.MergeMode) {
        if (busy) return
        busy = true; err = null
        scope.launch {
            try { PassSync.settleVault(mode, if (mode == PassSync.MergeMode.TAKE_PHONE) null else pw.toCharArray()) }
            catch (e: WrongPassword) { err = "That's not the master password of the pass.devh.in vault" }
            catch (e: Exception) { err = e.message ?: "That didn't work" }
            finally { busy = false }
        }
    }
    Group("Another vault") {
        Column(Modifier.padding(16.dp)) {
            Text("pass.devh.in already has a vault with $count items", color = TextHi, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text("It was made on another device. Merge it with this phone's: everything from both, with items that clash shown as cards to pick from. " +
                "Its master password becomes the one here too (fingerprint and PIN unlock need turning on again).",
                color = TextMid, fontSize = 13.sp, lineHeight = 19.sp)
            Spacer(Modifier.height(14.dp))
            PwInput("Its master password", pw, { pw = it; err = null }, secret = true, error = err != null, ime = ImeAction.Done, onIme = { if (pw.isNotEmpty()) go(PassSync.MergeMode.MERGE) })
            err?.let { Text(it, color = Negative, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
            Spacer(Modifier.height(14.dp))
            BrassButton("Merge both", enabled = pw.isNotEmpty(), busy = busy) { go(PassSync.MergeMode.MERGE) }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                GhostButton("Use only pass.devh.in's") { if (pw.isEmpty()) err = "Type its master password first" else go(PassSync.MergeMode.TAKE_SERVER) }
                GhostButton(if (confirmReplace) "Tap again: replace it" else "Replace with this phone's", color = Negative) {
                    if (confirmReplace) go(PassSync.MergeMode.TAKE_PHONE) else confirmReplace = true
                }
            }
        }
    }
}

private fun summary(i: PwItem?, deleted: Boolean): List<Pair<String, String>> {
    if (i == null) return listOf("" to if (deleted) "Deleted" else "Can't be opened")
    val out = mutableListOf<Pair<String, String>>()
    if (i.username.isNotBlank()) out += "Username" to i.username
    if (i.password.isNotBlank()) out += "Password" to "•".repeat(minOf(i.password.length, 12)) + " (${i.password.length})"
    if (i.uris.isNotEmpty()) out += "Sites" to i.uris.joinToString(", ") { dev.sexywallet.pw.hostOf(it) ?: it }
    if (i.totp.isNotBlank()) out += "2FA" to "set"
    if (i.passkeys.isNotEmpty()) out += "Passkeys" to i.passkeys.size.toString()
    if (i.notes.isNotBlank()) out += "Notes" to i.notes.take(60)
    i.wallet?.fields?.filterKeys { !it.startsWith("_") && !it.endsWith("Data") && !it.startsWith("kotak") && !it.startsWith("slice") && it != "photo" }
        ?.entries?.take(4)?.forEach { (k, v) -> out += k to v.take(40) }
    if (i.trashed) out += "" to "In the trash"
    out += "Changed" to DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(i.updated))
    return out
}

@Composable
private fun ConflictCard(c: PassSync.ConflictView) {
    val scope = rememberCoroutineScope()
    var rename by remember { mutableStateOf((c.mine?.title ?: c.theirs?.title ?: "Item") + " (this phone)") }
    var both by remember { mutableStateOf(false) }
    fun pick(ch: PassSync.Choice) = scope.launch { PassSync.resolve(c.id, ch, rename) }
    Column(
        Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(20.dp)).background(Surface1)
            .border(1.dp, Stroke, RoundedCornerShape(20.dp)).padding(16.dp),
    ) {
        Text(c.mine?.title ?: c.theirs?.title ?: "Item", color = TextHi, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Side("This phone", summary(c.mine, false), Modifier.weight(1f))
            Side("pass.devh.in", summary(c.theirs, c.theirsDeleted), Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        if (both) {
            PwInput("Name for this phone's copy", rename, { rename = it }, ime = ImeAction.Done, onIme = { pick(PassSync.Choice.BOTH) })
            Spacer(Modifier.height(10.dp))
            BrassButton("Keep both") { pick(PassSync.Choice.BOTH) }
            GhostButton("Back") { both = false }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                GhostButton("Keep this phone's", color = Brass) { pick(PassSync.Choice.MINE) }
                GhostButton("Keep pass.devh.in's", color = Brass) { pick(PassSync.Choice.THEIRS) }
            }
            if (c.mine != null && c.theirs != null) GhostButton("Rename and keep both", Modifier.fillMaxWidth()) { both = true }
        }
    }
}

@Composable
private fun Side(title: String, rows: List<Pair<String, String>>, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Surface2).padding(12.dp)) {
        Text(title, color = Brass, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        rows.forEach { (k, v) ->
            if (k.isNotEmpty()) Text(k, color = TextLo, fontSize = 11.sp)
            Text(v, color = if (k.isEmpty()) Color(0xFFE5484D) else TextHi, fontSize = 13.sp, maxLines = 2, modifier = Modifier.padding(bottom = 4.dp))
        }
    }
}
