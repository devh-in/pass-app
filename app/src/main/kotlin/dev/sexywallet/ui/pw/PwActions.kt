package dev.sexywallet.ui.pw

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileCopy
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Pin
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Wallet
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import dev.sexywallet.pw.PwBiometric
import dev.sexywallet.pw.PwClipboard
import dev.sexywallet.pw.PwItem
import dev.sexywallet.pw.PwKind
import dev.sexywallet.pw.PwSession
import dev.sexywallet.pw.Totp
import dev.sexywallet.pw.UriMatch
import dev.sexywallet.ui.Brass
import dev.sexywallet.ui.Negative
import dev.sexywallet.ui.Stroke
import dev.sexywallet.ui.Surface1
import dev.sexywallet.ui.Surface2
import dev.sexywallet.ui.TextHi
import dev.sexywallet.ui.TextLo
import dev.sexywallet.ui.TextMid
import dev.sexywallet.ui.press
import kotlinx.coroutines.launch

// ---------------------------------------------------------------- master password reprompt

/**
 * Bitwarden's "master password re-prompt": a protected item's secrets (password, code, card number, hidden fields)
 * stay closed until the master password (or fingerprint) is given again. Once per visit to a screen.
 */
class Guard {
    internal var pending by mutableStateOf<(() -> Unit)?>(null)
    var ok by mutableStateOf(false)
    fun run(item: PwItem?, block: () -> Unit) { if (item?.reprompt != true || ok) block() else pending = block }
}

val LocalGuard = staticCompositionLocalOf { Guard().apply { ok = true } }

/** Hands a wallet entry back to the wallet: "<id>" shows it on the stack, "edit:<id>" opens its editor, "tab:<KIND>" a home tab. */
val LocalWalletNav = staticCompositionLocalOf<(String) -> Unit> { {} }

@Composable
fun rememberGuard(): Guard {
    val g = remember { Guard() }
    g.pending?.let { p -> RepromptSheet(onDismiss = { g.pending = null }) { g.ok = true; g.pending = null; p() } }
    return g
}

@Composable
fun RepromptSheet(onDismiss: () -> Unit, onOk: () -> Unit) {
    val ctx = LocalContext.current
    val act = ctx as? FragmentActivity
    val scope = rememberCoroutineScope()
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val bio = remember { act != null && PwBiometric.enabled(ctx) }
    PwSheet(onDismiss) { closer ->
        fun check(m: CharArray) {
            busy = true; err = null
            scope.launch {
                try { if (PwSession.verify(m)) { closer.close(); onOk() } else { err = "That's not the master password"; pw = "" } }
                finally { m.fill(' '); busy = false }
            }
        }
        fun withBio() { if (act != null) scope.launch { runCatching { PwBiometric.unseal(act) }.getOrNull()?.let { check(it) } } }
        LaunchedEffect(Unit) { if (bio) withBio() }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Brass.copy(.14f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Lock, null, tint = Brass, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Text("Protected item", color = TextHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text("Confirm it's you to see or copy this", color = TextMid, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(18.dp))
        PwInput("Master password", pw, { pw = it; err = null }, secret = true, error = err != null, ime = ImeAction.Done,
            onIme = { if (pw.isNotEmpty()) check(pw.toCharArray()) })
        AnimatedVisibility(err != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Text(err.orEmpty(), color = Negative, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
        }
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (bio) {
                Box(Modifier.size(54.dp).clip(RoundedCornerShape(17.dp)).background(Brass.copy(.14f)).press { withBio() }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Fingerprint, "Use fingerprint", tint = Brass, modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.width(10.dp))
            }
            Box(Modifier.weight(1f)) { BrassButton("Continue", enabled = pw.isNotEmpty(), busy = busy) { check(pw.toCharArray()) } }
        }
    }
}

// ---------------------------------------------------------------- quick actions on a row

/** Everything you'd do with an entry without opening it, Bitwarden's row menu. */
@Composable
fun ItemActionsSheet(item: PwItem, nav: PwNav, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val walletNav = LocalWalletNav.current
    val scope = rememberCoroutineScope()
    val guard = rememberGuard()
    var moving by remember { mutableStateOf(false) }
    var trashing by remember { mutableStateOf(false) }
    PwSheet(onDismiss) { closer ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 10.dp)) {
            Monogram(item, 46.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(item.title.ifBlank { "Untitled" }, color = TextHi, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(item.subtitle.ifBlank { kindName(item.kind) }, color = TextMid, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
            fun copy(label: String, v: String, secret: Boolean) {
                val go = { PwClipboard.copy(ctx, label, v, secret); closer.close() }
                if (secret) guard.run(item, go) else go()
            }
            Group {
                when (item.kind) {
                    PwKind.LOGIN -> {
                        if (item.username.isNotBlank()) ActionRow(Icons.Outlined.Person, "Copy username") { copy("Username", item.username, false) }
                        if (item.password.isNotEmpty()) ActionRow(Icons.Outlined.Key, "Copy password") { copy("Password", item.password, true) }
                        Totp.parse(item.totp)?.let { t -> ActionRow(Icons.Outlined.Timer, "Copy one-time code") { copy("One-time code", t.code(), true) } }
                        item.uris.firstOrNull { !it.startsWith("androidapp://") }?.let { u ->
                            ActionRow(Icons.AutoMirrored.Rounded.OpenInNew, "Open ${dev.sexywallet.pw.hostOf(u) ?: "website"}") {
                                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(if ("://" in u) u else "https://$u")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                closer.close()
                            }
                        }
                    }
                    PwKind.CARD -> {
                        item.card["number"]?.takeIf { it.isNotBlank() }?.let { ActionRow(Icons.Outlined.ContentCopy, "Copy number") { copy("Card number", it, true) } }
                        item.card["code"]?.takeIf { it.isNotBlank() }?.let { ActionRow(Icons.Outlined.Pin, "Copy security code") { copy("Security code", it, true) } }
                    }
                    PwKind.NOTE -> if (item.notes.isNotBlank()) ActionRow(Icons.Outlined.ContentCopy, "Copy note") { copy("Note", item.notes, item.reprompt) }
                    PwKind.IDENTITY -> item.fields.firstOrNull { it.name.equals("Email", true) }?.let { f -> ActionRow(Icons.Outlined.ContentCopy, "Copy email") { copy("Email", f.value, false) } }
                    PwKind.SSH -> item.fields.firstOrNull { it.name == "Public key" }?.let { f -> ActionRow(Icons.Outlined.ContentCopy, "Copy public key") { copy("Public key", f.value, false) } }
                    PwKind.UPI, PwKind.BANK, PwKind.ID -> {}
                }
                item.wallet?.let { w ->
                    val key = dev.sexywallet.data.Specs.primaryKey(w.type)
                    if (w[key].isNotBlank()) ActionRow(Icons.Outlined.ContentCopy, "Copy " + (dev.sexywallet.data.Specs.of(w.type).firstOrNull { it.key == key }?.label?.lowercase() ?: "number")) {
                        copy(key, w[key].replace(" ", ""), dev.sexywallet.data.Specs.of(w.type).any { it.key == key && it.sensitive })
                    }
                    ActionRow(Icons.Outlined.Wallet, "Show in wallet") { closer.close(); walletNav(w.id) }
                }
                ActionRow(Icons.Outlined.Visibility, "View") { closer.close(); nav.go("item:${item.id}") }
            }
            Group {
                ActionRow(Icons.Outlined.Edit, "Edit") { guard.run(item) { closer.close(); if (item.wallet != null) walletNav("edit:${item.id}") else nav.go("edit:${item.id}") } }
                ActionRow(if (item.favorite) Icons.Outlined.Star else Icons.Outlined.StarBorder, if (item.favorite) "Remove from favourites" else "Add to favourites") {
                    scope.launch { PwSession.upsert(item.copy(favorite = !item.favorite)) }; closer.close()
                }
                ActionRow(Icons.Outlined.DriveFileMove, "Move to folder", item.folder.ifBlank { null }) { moving = true }
                if (item.wallet == null) ActionRow(Icons.Outlined.FileCopy, "Clone") {
                    guard.run(item) { scope.launch { val c = PwSession.clone(item); closer.close(); nav.go("edit:${c.id}") } }
                }
            }
            Group { ActionRow(Icons.Outlined.Delete, "Move to trash", tint = Negative) { trashing = true } }
        }
        if (moving) FolderPickerSheet(item.folder, onDismiss = { moving = false }) { f ->
            scope.launch { PwSession.moveToFolder(listOf(item.id), f) }
            Toast.makeText(ctx, if (f.isBlank()) "Moved out of its folder" else "Moved to $f", Toast.LENGTH_SHORT).show()
            closer.close()
        }
        if (trashing) ConfirmSheet("Move “${item.title}” to the trash?",
            "It stops filling and leaves your lists. You can restore it for ${PwSession.TRASH_DAYS} days.", "Move to trash", danger = true,
            onDismiss = { trashing = false }) {
            PwSession.moveToTrash(item.id); closer.close()
        }
    }
}

@Composable
fun ActionRow(icon: ImageVector, label: String, value: String? = null, tint: Color = TextHi, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().press(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (tint == TextHi) TextMid else tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, color = tint, fontSize = 15.sp, modifier = Modifier.weight(1f))
        if (value != null) Text(value, color = TextLo, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp))
    }
}

// ---------------------------------------------------------------- small sheets

/** A yes/no, red when [danger]. [onConfirm] runs, then the sheet closes. */
@Composable
fun ConfirmSheet(title: String, body: String, button: String, danger: Boolean = false, onDismiss: () -> Unit, onConfirm: suspend () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    PwSheet(onDismiss) { closer ->
        Text(title, color = TextHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(body, color = TextMid, fontSize = 14.sp, lineHeight = 20.sp)
        Spacer(Modifier.height(22.dp))
        val go = { if (!busy) { busy = true; scope.launch { try { onConfirm(); closer.close() } finally { busy = false } } } }
        if (danger) Box(
            Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(16.dp)).background(Negative).press { go() },
            contentAlignment = Alignment.Center,
        ) { Text(button, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
        else BrassButton(button, busy = busy) { go() }
        Spacer(Modifier.height(8.dp))
        GhostButton("Cancel", Modifier.fillMaxWidth()) { closer.close() }
    }
}

/** Name a folder (new or rename). */
@Composable
fun FolderNameSheet(title: String, initial: String, onDismiss: () -> Unit, onSave: suspend (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initial) }
    val taken = remember { PwSession.folders() }
    val clash = name.isNotBlank() && !name.trim().equals(initial, true) && taken.any { it.equals(name.trim(), true) }
    PwSheet(onDismiss) { closer ->
        Text(title, color = TextHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(16.dp))
        val save = { if (name.isNotBlank() && !clash) scope.launch { onSave(name.trim()); closer.close() } }
        PwInput("Folder name", name, { name = it.take(60) }, error = clash, ime = ImeAction.Done, onIme = { save() },
            focus = remember { androidx.compose.ui.focus.FocusRequester() }.also { f -> LaunchedEffect(Unit) { kotlinx.coroutines.delay(200); runCatching { f.requestFocus() } } })
        if (clash) Text("There's already a folder called that", color = Negative, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
        Spacer(Modifier.height(18.dp))
        BrassButton("Save", enabled = name.isNotBlank() && !clash) { save() }
    }
}

/** Pick a folder for an item, or make one. "" is no folder. */
@Composable
fun FolderPickerSheet(current: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val items by PwSession.items.collectAsState()
    val meta by PwSession.meta.collectAsState()
    val folders = remember(items, meta) { PwSession.folders(items, meta) }
    var creating by remember { mutableStateOf(false) }
    PwSheet(onDismiss) { closer ->
        Text("Move to folder", color = TextHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(14.dp))
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
            Group {
                PickRow(Icons.Outlined.FolderOff, "No folder", current.isBlank()) { onPick(""); closer.close() }
                folders.forEach { f -> PickRow(Icons.Outlined.Folder, f, f.equals(current, true), hueOf(f)) { onPick(f); closer.close() } }
                PickRow(Icons.Outlined.CreateNewFolder, "New folder…", false, Brass) { creating = true }
            }
        }
        if (creating) FolderNameSheet("New folder", "", onDismiss = { creating = false }) { n -> PwSession.addFolder(n); onPick(n); closer.close() }
    }
}

@Composable
fun PickRow(icon: ImageVector?, label: String, selected: Boolean, tint: Color = TextMid, sub: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().press(onClick = onClick).padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f)) {
            Text(label, color = if (selected) Brass else TextHi, fontSize = 15.sp, fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal)
            if (sub != null) Text(sub, color = TextLo, fontSize = 12.sp, lineHeight = 16.sp)
        }
        if (selected) Icon(Icons.Rounded.Check, null, tint = Brass, modifier = Modifier.size(20.dp))
    }
}

/** URI match detection for one website. */
@Composable
fun MatchSheet(current: UriMatch, onDismiss: () -> Unit, onPick: (UriMatch) -> Unit) {
    PwSheet(onDismiss) { closer ->
        Text("Match detection", color = TextHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text("When this website's login is offered", color = TextMid, fontSize = 13.sp)
        Spacer(Modifier.height(14.dp))
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
            Group {
                UriMatch.entries.forEach { m ->
                    val sub = if (m == UriMatch.DEFAULT) "Now: ${PwSession.defaultMatch.label}" else m.hint
                    PickRow(null, m.label, m == current, sub = sub) { onPick(m); closer.close() }
                }
            }
        }
    }
}

/** A thin card with a stroke, for summary blocks inside pages. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Surface1).border(1.dp, Stroke, RoundedCornerShape(20.dp)).padding(16.dp)) { content() }
}

