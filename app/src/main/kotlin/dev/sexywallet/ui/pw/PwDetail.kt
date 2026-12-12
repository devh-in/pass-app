package dev.sexywallet.ui.pw

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Wallet
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke as DStroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sexywallet.pw.PwItem
import dev.sexywallet.pw.PwKind
import dev.sexywallet.pw.PwSession
import dev.sexywallet.pw.Totp
import dev.sexywallet.ui.Brass
import dev.sexywallet.ui.Ink
import dev.sexywallet.ui.Mono
import dev.sexywallet.ui.Negative
import dev.sexywallet.ui.Stroke
import dev.sexywallet.ui.Surface1
import dev.sexywallet.ui.Surface2
import dev.sexywallet.ui.TextHi
import dev.sexywallet.ui.TextLo
import dev.sexywallet.ui.TextMid
import dev.sexywallet.pw.PwClipboard
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Restore
import dev.sexywallet.ui.press
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** Runs a reveal or copy of a secret, after the master-password re-prompt when the item asks for one. */
val LocalReveal = androidx.compose.runtime.staticCompositionLocalOf<(() -> Unit) -> Unit> { { it() } }

/** One entry, read-only: every value one tap from the clipboard. In the trash it can only be restored or deleted. */
@Composable
fun PwDetail(id: String, nav: PwNav) {
    val items by PwSession.items.collectAsState()
    val trash by PwSession.trash.collectAsState()
    val sharedItems by dev.sexywallet.pw.SharedPass.items.collectAsState()
    val item = items.firstOrNull { it.id == id } ?: trash.firstOrNull { it.id == id } ?: sharedItems.firstOrNull { it.id == id }
    val shared = dev.sexywallet.pw.SharedPass.isShared(id)
    val canEdit = !shared || dev.sexywallet.pw.SharedPass.canEdit(id)
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf<String?>(null) }
    var actions by remember { mutableStateOf(false) }
    val guard = rememberGuard()
    BackHandler(onBack = nav.back)
    LaunchedEffect(item == null) { if (item == null) nav.back() }
    item ?: return
    val inTrash = item.trashed

    androidx.compose.runtime.CompositionLocalProvider(LocalReveal provides { b -> guard.run(item, b) }, LocalGuard provides guard) {
    Box(Modifier.fillMaxSize().background(Ink)) {
        val scroll = rememberScrollState()
        // the entry's hue washes the top of the page
        Box(Modifier.fillMaxWidth().height(300.dp).graphicsLayer { alpha = (1f - scroll.value / 400f).coerceIn(0f, 1f) }
            .background(Brush.verticalGradient(listOf(hueOf(item.hosts.firstOrNull() ?: item.title).copy(.10f), Color.Transparent))))
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = nav.back)
                Text(item.title, color = TextHi, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).graphicsLayer { val a = ((scroll.value - 140f) / 80f).coerceIn(0f, 1f); alpha = a; translationY = (1 - a) * 12f })
                if (!inTrash && !shared) {
                    val star by animateFloatAsState(if (item.favorite) 1f else 0f, spring(.4f, Spring.StiffnessMedium), label = "star")
                    Box(Modifier.size(48.dp).clip(CircleShape).press { scope.launch { PwSession.upsert(item.copy(favorite = !item.favorite)) } }, contentAlignment = Alignment.Center) {
                        Icon(if (item.favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, "Favourite", tint = if (item.favorite) Brass else TextHi,
                            modifier = Modifier.size(22.dp).graphicsLayer { scaleX = 1f + star * .15f * (1 - star) * 4; scaleY = scaleX })
                    }
                    val walletNav = LocalWalletNav.current
                    IconBtn(Icons.Outlined.Edit, "Edit") { guard.run(item) { if (item.wallet != null) walletNav("edit:${item.id}") else nav.go("edit:${item.id}") } }
                    MoreBtn { actions = true }
                } else if (shared && canEdit) {
                    IconBtn(Icons.Outlined.Edit, "Edit") { guard.run(item) { nav.go("edit:${item.id}") } }
                }
            }
            Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(8.dp))
                if (inTrash) {
                    val left = (PwSession.TRASH_DAYS - ((System.currentTimeMillis() - item.deletedAt) / 86_400_000L)).coerceAtLeast(0)
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Negative.copy(.12f)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Delete, null, tint = Negative, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("In the trash · deleted for good in $left day${if (left == 1L) "" else "s"}", color = TextHi, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(16.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Monogram(item, 64.dp)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.title.ifBlank { "Untitled" }, color = TextHi, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(item.hosts.firstOrNull() ?: kindName(item.kind), color = TextMid, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false))
                            if (item.folder.isNotBlank()) { Spacer(Modifier.width(8.dp)); Badge(item.folder, hueOf(item.folder)) }
                            if (item.reprompt) { Spacer(Modifier.width(6.dp)); Badge("Protected", Brass) }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
                Body(item)
                Spacer(Modifier.height(28.dp))
                Text(meta(item), color = TextLo, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 4.dp))
                Spacer(Modifier.height(18.dp))
                if (inTrash) {
                    BrassButton("Restore", icon = Icons.Outlined.Restore) { scope.launch { PwSession.restore(item.id) } }
                    Spacer(Modifier.height(8.dp))
                    GhostButton("Delete forever", Modifier.fillMaxWidth(), color = Negative, icon = Icons.Outlined.DeleteForever) { confirm = "purge" }
                } else if (shared && !canEdit) {
                    Text("Shared with you to view, in “${item.folder}”.", color = TextLo, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp))
                } else Row(
                    Modifier.clip(RoundedCornerShape(14.dp)).press { confirm = if (shared) "unshare" else "trash" }.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Delete, null, tint = Negative, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (shared) "Delete from “${item.folder}”" else "Move to trash", color = Negative, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.height(48.dp).navigationBarsPadding())
            }
        }
    }
    }

    when (confirm) {
        "trash" -> ConfirmSheet("Move “${item.title}” to the trash?",
            (if (item.passkeys.isNotEmpty()) "Its passkey stops working for ${item.passkeys.first().rpId} until you restore it. " else "") +
                "You can restore it for ${PwSession.TRASH_DAYS} days.", "Move to trash", danger = true, onDismiss = { confirm = null }) { PwSession.moveToTrash(item.id); nav.back() }
        "unshare" -> ConfirmSheet("Delete “${item.title}” for everyone?",
            "It goes from the shared collection “${item.folder}” for every member. This can't be undone.", "Delete", danger = true,
            onDismiss = { confirm = null }) { runCatching { PwSession.delete(item.id) }; nav.back() }
        "purge" -> ConfirmSheet("Delete “${item.title}” forever?",
            if (item.passkeys.isNotEmpty()) "Its passkey goes with it, and you won't be able to sign in to ${item.passkeys.first().rpId} with it again." else "This can't be undone.",
            "Delete forever", danger = true, onDismiss = { confirm = null }) { PwSession.delete(item.id) }
    }
    if (actions) ItemActionsSheet(item, nav) { actions = false }
}

fun kindName(k: PwKind) = when (k) {
    PwKind.LOGIN -> "Login"; PwKind.NOTE -> "Secure note"; PwKind.CARD -> "Card"; PwKind.IDENTITY -> "Identity"; PwKind.SSH -> "SSH key"
    PwKind.UPI -> "UPI ID"; PwKind.BANK -> "Bank account"; PwKind.ID -> "ID"
}

private fun meta(i: PwItem): String {
    val f = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    return buildList {
        add("Edited ${f.format(Date(i.updated))}")
        add("Created ${f.format(Date(i.created))}")
        if (i.passwordChanged > 0) add("Password changed ${f.format(Date(i.passwordChanged))}")
        if (i.lastUsed > 0) add("Last filled ${f.format(Date(i.lastUsed))}")
    }.joinToString("\n")
}

@Composable
private fun Body(item: PwItem) {
    val ctx = LocalContext.current
    item.wallet?.let { w ->
        val walletNav = LocalWalletNav.current
        val specs = dev.sexywallet.data.Specs.of(w.type)
        Group {
            specs.filter { it.key != "note" && w[it.key].isNotBlank() }.forEach { f ->
                if (f.sensitive) SecretField(f.label, w[f.key]) else Field(f.label, w[f.key], mono = f.kind == dev.sexywallet.data.InputKind.NUMBER || f.kind == dev.sexywallet.data.InputKind.UPPER)
            }
        }
        if (!item.trashed) {
            BrassButton("Show in wallet", icon = Icons.Outlined.Wallet) { walletNav(w.id) }
            Spacer(Modifier.height(16.dp))
        }
        if (w["note"].isNotBlank()) Group("Notes") { Field(null, w["note"], multiline = true) }
        return
    }
    when (item.kind) {
        PwKind.LOGIN -> {
            Group {
                if (item.username.isNotBlank()) Field("Username", item.username)
                if (item.password.isNotEmpty()) SecretField("Password", item.password)
                if (item.totp.isNotBlank()) TotpField(item.totp, item.reprompt)
            }
            if (item.uris.isNotEmpty()) Group("Websites & apps") {
                item.uris.forEach { u ->
                    val app = u.startsWith("androidapp://")
                    val rule = item.uriMatch[u]?.takeIf { it != dev.sexywallet.pw.UriMatch.DEFAULT }
                    Field(if (app) "App" else if (rule != null) "Website · ${rule.label.lowercase()}" else "Website", if (app) u.removePrefix("androidapp://") else u, trailingIcon = if (app) null else Icons.AutoMirrored.Rounded.OpenInNew) {
                        if (!app) runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(if (u.contains("://")) u else "https://$u")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }
                }
            }
        }
        PwKind.CARD -> Group {
            CardFace(item)
            item.card["holder"]?.takeIf { it.isNotBlank() }?.let { Field("Cardholder", it) }
            item.card["number"]?.takeIf { it.isNotBlank() }?.let {
                if (item.reprompt) SecretField("Number", it) else Field("Number", it.chunked(4).joinToString(" "), copyValue = it, mono = true)
            }
            val exp = listOfNotNull(item.card["expMonth"]?.takeIf { it.isNotBlank() }?.padStart(2, '0'), item.card["expYear"]?.takeIf { it.isNotBlank() }?.takeLast(2)).joinToString("/")
            if (exp.isNotBlank()) Field("Expires", exp, mono = true)
            item.card["code"]?.takeIf { it.isNotBlank() }?.let { SecretField("Security code", it) }
        }
        else -> {}
    }
    if (item.kind != PwKind.LOGIN && item.username.isNotBlank()) Group { Field("Username", item.username) }
    if (item.fields.isNotEmpty()) Group(if (item.kind == PwKind.LOGIN || item.kind == PwKind.NOTE) "Fields" else null) {
        item.fields.forEach { f -> if (f.hidden) SecretField(f.name, f.value) else Field(f.name, f.value, multiline = f.value.length > 60 || f.value.contains('\n')) }
    }
    var removing by remember { mutableStateOf<dev.sexywallet.pw.PwPasskey?>(null) }
    removing?.let { p ->
        ConfirmSheet("Remove this passkey?", "You won't be able to sign in to ${p.rpId} as ${p.userName.ifBlank { "this account" }} with it. Make sure the site has another way in.",
            "Remove passkey", danger = true, onDismiss = { removing = null }) {
            PwSession.upsert(item.copy(passkeys = item.passkeys.filter { it.credentialId != p.credentialId }, updated = System.currentTimeMillis()))
        }
    }
    if (item.passkeys.isNotEmpty()) Group("Passkeys") {
        item.passkeys.forEach { p ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(Brass.copy(.14f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Key, null, tint = Brass, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.userName.ifBlank { p.userDisplayName.ifBlank { "Passkey" } }, color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    val f = DateFormat.getDateInstance(DateFormat.MEDIUM)
                    Text("${p.rpId} · made ${f.format(Date(p.created))}" + (if (p.lastUsed > 0) " · used ${f.format(Date(p.lastUsed))}" else ""),
                        color = TextMid, fontSize = 12.sp)
                }
                if (!item.trashed) Icon(Icons.Outlined.Delete, "Remove passkey", tint = TextLo,
                    modifier = Modifier.size(36.dp).clip(CircleShape).press { removing = p }.padding(8.dp))
            }
        }
    }
    if (item.notes.isNotBlank()) Group("Notes") {
        if (item.reprompt && item.kind == PwKind.NOTE) SecretField("Note", item.notes) else Field(null, item.notes, multiline = true)
    }
    if (item.history.isNotEmpty()) {
        var open by remember { mutableStateOf(false) }
        Group {
            Row(Modifier.fillMaxWidth().press { open = !open }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Password history", color = TextHi, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Text("${item.history.size}", color = TextLo, fontSize = 14.sp)
            }
            AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Column {
                    val f = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                    item.history.forEach { h -> SecretField("Until ${f.format(Date(h.changed))}", h.password) }
                }
            }
        }
    }
}

/** A rounded group of rows with hairlines between them. */
@Composable
fun Group(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    if (title != null) Text(title.uppercase(), color = TextLo, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp,
        modifier = Modifier.padding(start = 6.dp, top = 6.dp, bottom = 8.dp))
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Surface1).border(1.dp, Stroke, RoundedCornerShape(20.dp)),
        content = content,
    )
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun CopyTick(at: Long, modifier: Modifier = Modifier) {
    AnimatedContent(at > 0 && System.currentTimeMillis() - at < 1400, transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(150)) }, label = "tick", modifier = modifier) { done ->
        if (done) Icon(Icons.Rounded.Check, "Copied", tint = Brass, modifier = Modifier.size(18.dp))
        else Icon(Icons.Rounded.ContentCopy, "Copy", tint = TextLo, modifier = Modifier.size(17.dp))
    }
}

/** A label/value row; a tap copies (or [onClick] for links). */
@Composable
fun Field(
    label: String?, value: String, copyValue: String = value, mono: Boolean = false, multiline: Boolean = false,
    trailingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: (() -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var copied by remember { mutableLongStateOf(0L) }
    LaunchedEffect(copied) { if (copied > 0) { delay(1500); copied = 0 } }
    Row(
        Modifier.fillMaxWidth().press {
            PwClipboard.copy(ctx, label ?: "Text", copyValue, sensitive = false); copied = System.currentTimeMillis()
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }.padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            if (label != null) Text(label, color = TextLo, fontSize = 12.sp)
            Text(value, color = TextHi, fontSize = 15.sp, lineHeight = 21.sp, style = if (mono) Mono else androidx.compose.ui.text.TextStyle.Default,
                maxLines = if (multiline) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
        }
        if (trailingIcon != null && onClick != null) {
            Icon(trailingIcon, null, tint = TextLo, modifier = Modifier.size(36.dp).clip(CircleShape).press(onClick = onClick).padding(9.dp))
        }
        Spacer(Modifier.width(6.dp))
        CopyTick(copied)
    }
}

/** A hidden value: dots until the eye is tapped, then drawn in colour. Copies as sensitive. */
@Composable
fun SecretField(label: String, value: String) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val reveal = LocalReveal.current
    var shown by remember { mutableStateOf(false) }
    var copied by remember { mutableLongStateOf(0L) }
    LaunchedEffect(copied) { if (copied > 0) { delay(1500); copied = 0 } }
    LaunchedEffect(shown) { if (shown) { delay(30_000); shown = false } }
    Row(
        Modifier.fillMaxWidth().press {
            reveal {
                PwClipboard.copy(ctx, label, value, sensitive = true); copied = System.currentTimeMillis()
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        }.padding(start = 16.dp, end = 16.dp, top = 13.dp, bottom = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = TextLo, fontSize = 12.sp)
            AnimatedContent(shown, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "sec") { s ->
                if (s) Text(colored(value), style = Mono.copy(fontSize = 15.sp, lineHeight = 22.sp))
                else Text("•".repeat(value.length.coerceIn(8, 16)), color = TextHi, fontSize = 15.sp, letterSpacing = 1.sp, maxLines = 1)
            }
        }
        Icon(if (shown) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (shown) "Hide" else "Show", tint = TextLo,
            modifier = Modifier.size(36.dp).clip(CircleShape).press { if (shown) shown = false else reveal { shown = true } }.padding(9.dp))
        Spacer(Modifier.width(6.dp))
        CopyTick(copied)
    }
}

/** The live one-time code with a ring counting down to the next. */
@Composable
private fun TotpField(raw: String, protected: Boolean = false) {
    val guardOk = LocalGuard.current.ok
    val ctx = LocalContext.current
    val reveal = LocalReveal.current
    val t = remember(raw) { Totp.parse(raw) }
    if (t == null) { Field("Authenticator key", raw, mono = true); return }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(t) { while (true) { now = System.currentTimeMillis(); delay(250) } }
    val code = t.code(now)
    val left = t.remaining(now)
    val frac = ((t.period * 1000 - (now % (t.period * 1000L))) / (t.period * 1000f))
    val urgent = left <= 5
    val ring by animateColorAsState(if (urgent) Negative else Brass, tween(300), label = "ring")
    var copied by remember { mutableLongStateOf(0L) }
    LaunchedEffect(copied) { if (copied > 0) { delay(1500); copied = 0 } }
    Row(
        Modifier.fillMaxWidth().press { reveal { PwClipboard.copy(ctx, "One-time code", code, sensitive = true); copied = System.currentTimeMillis() } }
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("One-time code", color = TextLo, fontSize = 12.sp)
            AnimatedContent(code, transitionSpec = {
                (fadeIn(tween(220)) + androidx.compose.animation.slideInVertically(tween(260)) { it / 2 }) togetherWith
                    (fadeOut(tween(160)) + androidx.compose.animation.slideOutVertically(tween(200)) { -it / 2 })
            }, label = "code") { c ->
                val spaced = if (c.length == 6) c.substring(0, 3) + " " + c.substring(3) else c
                Text(AnnotatedString(if (protected && !guardOk) "••• •••" else spaced), style = Mono.copy(fontSize = 22.sp, color = if (urgent) Negative else TextHi, letterSpacing = 1.5.sp))
            }
        }
        Box(Modifier.size(34.dp).drawBehind {
            val s = 3.dp.toPx()
            drawCircle(Surface2, radius = size.minDimension / 2 - s / 2, style = DStroke(s))
            drawArc(ring, -90f, 360f * frac, false, topLeft = Offset(s / 2, s / 2),
                size = size.copy(size.width - s, size.height - s), style = DStroke(s, cap = StrokeCap.Round))
        }, contentAlignment = Alignment.Center) {
            Text("$left", color = if (urgent) Negative else TextMid, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.width(10.dp))
        CopyTick(copied)
    }
}

@Composable
private fun CardFace(item: PwItem) {
    val n = item.card["number"].orEmpty()
    val brand = item.card["brand"].orEmpty().ifBlank { brandOf(n) }
    val c = hueOf(brand.ifBlank { item.title })
    Column(
        Modifier.fillMaxWidth().padding(12.dp).height(170.dp).clip(RoundedCornerShape(18.dp))
            .background(Brush.linearGradient(listOf(c.copy(.55f), Color(0xFF15151A)), start = Offset(0f, 0f), end = Offset(900f, 600f)))
            .border(1.dp, Color.White.copy(.12f), RoundedCornerShape(18.dp)).padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(brand.ifBlank { item.title }, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(if (n.length >= 4) "••••  ••••  ••••  " + n.takeLast(4) else "", color = Color.White, style = Mono.copy(fontSize = 18.sp, letterSpacing = 1.sp))
        Row(Modifier.fillMaxWidth()) {
            Text(item.card["holder"].orEmpty().uppercase(), color = Color.White.copy(.8f), fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1)
            val m = item.card["expMonth"].orEmpty(); val y = item.card["expYear"].orEmpty()
            if (m.isNotBlank() || y.isNotBlank()) Text("${m.padStart(2, '0')}/${y.takeLast(2)}", color = Color.White.copy(.8f), style = Mono.copy(fontSize = 12.sp))
        }
    }
}

fun brandOf(n: String): String {
    val d = n.filter { it.isDigit() }
    return when {
        d.startsWith("4") -> "Visa"
        d.length >= 2 && d.take(2).toInt() in 51..55 -> "Mastercard"
        d.length >= 4 && d.take(4).toInt() in 2221..2720 -> "Mastercard"
        d.startsWith("34") || d.startsWith("37") -> "Amex"
        d.startsWith("60") || d.startsWith("65") || d.startsWith("81") || d.startsWith("82") || d.startsWith("508") -> "RuPay"
        d.startsWith("36") || d.startsWith("30") || d.startsWith("38") -> "Diners"
        d.startsWith("35") -> "JCB"
        d.startsWith("62") -> "UnionPay"
        else -> ""
    }
}
