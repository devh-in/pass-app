package dev.sexywallet.ui.pw

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.StickyNote2
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.Stroke as DStroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sexywallet.pw.PwItem
import dev.sexywallet.pw.PwKind
import dev.sexywallet.pw.hostOf
import dev.sexywallet.ui.Brass
import dev.sexywallet.ui.Geist
import dev.sexywallet.ui.Mono
import dev.sexywallet.ui.Negative
import dev.sexywallet.ui.OnBrass
import dev.sexywallet.ui.Stroke
import dev.sexywallet.ui.StrokeHi
import dev.sexywallet.ui.Surface1
import dev.sexywallet.ui.Surface2
import dev.sexywallet.ui.TextHi
import dev.sexywallet.ui.TextLo
import dev.sexywallet.ui.TextMid
import dev.sexywallet.ui.press
import kotlin.math.abs

val BrassGrad = Brush.linearGradient(listOf(Color(0xFFE6BC74), Color(0xFFC08F45)))
val Sky = Color(0xFF7CB7FF)

/** The brass pill: the one primary action on a pane. */
@Composable
fun BrassButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, busy: Boolean = false, icon: ImageVector? = null, onClick: () -> Unit) {
    val on = enabled && !busy
    Box(
        modifier.fillMaxWidth().height(54.dp)
            .drawBehind {
                if (on) {
                    val c = Offset(size.width / 2, size.height * .85f)
                    val r = size.width * .42f
                    scale(1f, .18f, pivot = c) {
                        drawCircle(Brush.radialGradient(listOf(Brass.copy(.45f), Brass.copy(.12f), Color.Transparent), center = c, radius = r), r, c)
                    }
                }
            }
            .clip(RoundedCornerShape(17.dp))
            .background(if (enabled) BrassGrad else SolidColor(Surface2))
            .press(on, onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (busy) { CircularProgressIndicator(Modifier.size(18.dp), color = OnBrass, strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)) }
            else icon?.let { Icon(it, null, tint = if (enabled) OnBrass else TextLo, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
            Text(label, color = if (enabled) OnBrass else TextLo, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun GhostButton(label: String, modifier: Modifier = Modifier, color: Color = TextMid, icon: ImageVector? = null, onClick: () -> Unit) {
    Row(modifier.clip(RoundedCornerShape(14.dp)).press(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        icon?.let { Icon(it, null, tint = color, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(label, color = color, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** A text field in the app's style. [secret] gets an eye toggle and a mono face when shown. */
@Composable
fun PwInput(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
    secret: Boolean = false, mono: Boolean = false, multiline: Boolean = false, error: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text, ime: ImeAction = ImeAction.Next, onIme: (() -> Unit)? = null,
    focus: FocusRequester? = null, trailing: (@Composable () -> Unit)? = null,
) {
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) },
        singleLine = !multiline, minLines = if (multiline) 3 else 1, isError = error,
        visualTransformation = if (secret && !shown) PasswordVisualTransformation('•') else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else keyboard, autoCorrectEnabled = !secret && !mono && keyboard == KeyboardType.Text, imeAction = ime),
        keyboardActions = KeyboardActions(onAny = { onIme?.invoke() }),
        textStyle = if (mono || (secret && shown)) Mono.copy(fontSize = 16.sp, color = TextHi) else TextStyle(fontFamily = Geist, fontSize = 16.sp, color = TextHi),
        trailingIcon = when {
            // a secret always keeps its eye, next to any extra button (generate, …)
            secret -> ({
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = if (trailing != null) 4.dp else 0.dp)) {
                    Icon(if (shown) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (shown) "Hide" else "Show", tint = TextLo,
                        modifier = Modifier.size(40.dp).clip(CircleShape).press { shown = !shown }.padding(10.dp))
                    trailing?.invoke()
                }
            })
            else -> trailing
        },
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Brass, unfocusedBorderColor = Stroke, errorBorderColor = Negative,
            focusedContainerColor = Surface1, unfocusedContainerColor = Surface1, errorContainerColor = Surface1,
            focusedLabelColor = Brass, unfocusedLabelColor = TextLo, cursorColor = Brass,
        ),
        modifier = modifier.fillMaxWidth().let { if (focus != null) it.focusRequester(focus) else it },
    )
}

/** The search pill at the top of the vault. */
@Composable
fun SearchPill(query: String, onQuery: (String) -> Unit, hint: String, modifier: Modifier = Modifier, focus: FocusRequester? = null) {
    val active = query.isNotEmpty()
    Row(
        modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(25.dp)).background(Surface1)
            .border(1.dp, if (active) Brass.copy(.45f) else Stroke, RoundedCornerShape(25.dp)).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = if (active) Brass else TextLo, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text(hint, color = TextLo, fontSize = 15.sp, maxLines = 1)
            BasicTextField(
                query, onQuery, singleLine = true, cursorBrush = SolidColor(Brass),
                textStyle = TextStyle(fontFamily = Geist, fontSize = 15.sp, color = TextHi),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth().let { if (focus != null) it.focusRequester(focus) else it },
            )
        }
        AnimatedVisibility(active, enter = fadeIn(), exit = fadeOut()) {
            Icon(Icons.Rounded.Close, "Clear", tint = TextMid, modifier = Modifier.size(32.dp).clip(CircleShape).press { onQuery("") }.padding(6.dp))
        }
    }
}

private val HUES = listOf(Color(0xFFFF6B6B), Color(0xFFFFA94D), Color(0xFFFFD43B), Color(0xFF69DB7C), Color(0xFF38D9A9),
    Color(0xFF4DABF7), Color(0xFF748FFC), Color(0xFFDA77F2), Color(0xFFF783AC), Brass)

fun hueOf(key: String) = HUES[abs(key.lowercase().hashCode()) % HUES.size]

fun kindIcon(k: PwKind): ImageVector = when (k) {
    PwKind.LOGIN -> Icons.Outlined.Key
    PwKind.NOTE -> Icons.Outlined.StickyNote2
    PwKind.CARD -> Icons.Outlined.CreditCard
    PwKind.IDENTITY -> Icons.Outlined.Badge
    PwKind.SSH -> Icons.Outlined.Terminal
    PwKind.UPI -> Icons.Outlined.QrCode2
    PwKind.BANK -> Icons.Outlined.AccountBalance
    PwKind.ID -> Icons.Outlined.Badge
}

/** The tile an entry is known by: the site's icon, the app's icon, or its initial on the site's hue, or the kind's icon. */
@Composable
fun Monogram(item: PwItem, size: Dp = 44.dp) {
    val key = item.hosts.firstOrNull() ?: item.title
    val c = hueOf(key)
    val shape = RoundedCornerShape(size * .3f)
    val web = if (item.kind == PwKind.LOGIN) item.uris.firstOrNull { !it.startsWith("androidapp://") && hostOf(it)?.contains('.') == true }?.let { hostOf(it) } else null
    val app = if (item.kind == PwKind.LOGIN && web == null) item.uris.firstOrNull { it.startsWith("androidapp://") }?.let { hostOf(it) } else null
    val fav = rememberFavicon(web)
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val appIcon = remember(app) { app?.let { Apps.icon(ctx, it) } }
    val img = fav ?: appIcon
    androidx.compose.animation.Crossfade(img, animationSpec = androidx.compose.animation.core.tween(220), label = "ico") { bmp ->
        if (bmp != null) Box(
            Modifier.size(size).clip(shape).background(Color.White.copy(.94f)).border(1.dp, Color.White.copy(.1f), shape),
            contentAlignment = Alignment.Center,
        ) { androidx.compose.foundation.Image(bmp, null, Modifier.size(size * if (bmp == appIcon) .86f else .58f).clip(RoundedCornerShape(size * .12f))) }
        else Box(
            Modifier.size(size).clip(shape).background(Brush.linearGradient(listOf(c.copy(.30f), c.copy(.10f))))
                .border(1.dp, c.copy(.22f), shape),
            contentAlignment = Alignment.Center,
        ) {
            if (item.kind == PwKind.LOGIN && item.title.isNotBlank()) {
                val letter = (item.hosts.firstOrNull()?.let { dev.sexywallet.pw.baseDomain(it) } ?: item.title).trim().take(1).uppercase()
                Text(letter, color = c, fontSize = (size.value * .42f).sp, fontWeight = FontWeight.SemiBold)
            } else Icon(kindIcon(item.kind), null, tint = c, modifier = Modifier.size(size * .46f))
        }
    }
}

/** Text with the search hits picked out in brass. */
fun highlight(text: String, spans: List<IntRange>): AnnotatedString = buildAnnotatedString {
    append(text)
    spans.forEach { r ->
        val s = r.first.coerceIn(0, text.length); val e = (r.last + 1).coerceIn(0, text.length)
        if (e > s) addStyle(SpanStyle(color = Brass, fontWeight = FontWeight.SemiBold), s, e)
    }
}

/** One vault entry in a list. */
@Composable
fun PwRow(item: PwItem, modifier: Modifier = Modifier, titleSpans: List<IntRange> = emptyList(), subSpans: List<IntRange> = emptyList(),
          trailing: (@Composable () -> Unit)? = null, onMore: (() -> Unit)? = null, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).press(onClick = onClick).padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Monogram(item)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(highlight(item.title.ifBlank { "Untitled" }, titleSpans), color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (item.favorite) { Spacer(Modifier.width(6.dp)); Icon(Icons.Rounded.Star, null, tint = Brass, modifier = Modifier.size(13.dp)) }
                if (item.reprompt) { Spacer(Modifier.width(5.dp)); Icon(Icons.Rounded.Lock, "Protected", tint = TextLo, modifier = Modifier.size(12.dp)) }
            }
            val sub = item.subtitle
            if (sub.isNotBlank()) Text(highlight(sub, subSpans), color = TextMid, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (item.passkeys.isNotEmpty()) Badge("Passkey")
        if (item.totp.isNotBlank()) { Spacer(Modifier.width(6.dp)); Badge("2FA") }
        if (trailing != null) { Spacer(Modifier.width(6.dp)); trailing() }
        if (onMore != null) MoreBtn(onMore)
    }
}

@Composable
fun Badge(text: String, tint: Color = TextMid) {
    Text(text, color = tint, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = .3.sp,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(tint.copy(.10f)).padding(horizontal = 6.dp, vertical = 2.dp))
}

/** Strength bar for a password: four segments that fill and tint as it gets harder to guess. */
@Composable
fun StrengthBar(password: String, modifier: Modifier = Modifier) {
    val s = dev.sexywallet.pw.PwGenerator.strength(password)
    val colors = listOf(Negative, Color(0xFFFFA94D), Color(0xFFFFD43B), Color(0xFF69DB7C), Color(0xFF38D9A9))
    val words = listOf("Very weak", "Weak", "Fair", "Strong", "Excellent")
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(4) { i ->
                val on = password.isNotEmpty() && i < s.coerceAtLeast(1)
                val a by animateFloatAsState(if (on) 1f else 0f, tween(260), label = "seg")
                Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(Surface2).drawBehind {
                    drawRect(colors[s], size = size.copy(width = size.width * a))
                })
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(if (password.isEmpty()) "" else words[s], color = if (password.isEmpty()) TextLo else colors[s], fontSize = 12.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.width(70.dp))
    }
}

/** A password drawn character by character: digits in brass, symbols in sky blue, letters plain. */
fun colored(p: String): AnnotatedString = buildAnnotatedString {
    p.forEach { c ->
        val color = when { c.isDigit() -> Brass; !c.isLetterOrDigit() -> Sky; else -> TextHi }
        pushStyle(SpanStyle(color = color)); append(c); pop()
    }
}

/** The brass key medallion on the lock screen. Spins a ring while [busy], pops when [open]. */
@Composable
fun KeyMedallion(busy: Boolean, open: Boolean, error: Boolean, size: Dp = 96.dp) {
    val t = rememberInfiniteTransition(label = "med")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "spin")
    val breathe by t.animateFloat(.94f, 1.06f, infiniteRepeatable(tween(1800), androidx.compose.animation.core.RepeatMode.Reverse), label = "br")
    val pop by animateFloatAsState(if (open) 1.12f else 1f, spring(.45f, Spring.StiffnessLow), label = "pop")
    val shake = remember { Animatable(0f) }
    LaunchedEffect(error) {
        if (error) for (x in listOf(14f, -12f, 9f, -6f, 3f, 0f)) shake.animateTo(x, tween(55))
    }
    Box(Modifier.size(size * 1.9f).graphicsLayer { translationX = shake.value * density }, contentAlignment = Alignment.Center) {
        // glow
        Box(Modifier.size(size * 1.9f).scale(breathe).drawBehind {
            drawCircle(Brush.radialGradient(listOf((if (error) Negative else Brass).copy(.22f), Color.Transparent)))
        })
        Box(
            Modifier.size(size).scale(pop).clip(CircleShape)
                .background(Brush.linearGradient(listOf(Color(0xFF2D2618), Color(0xFF16130D))))
                .border(1.dp, Brush.linearGradient(listOf(Brass.copy(.7f), Brass.copy(.15f))), CircleShape)
                .drawBehind {
                    if (busy) rotate(spin) {
                        drawArc(Brush.sweepGradient(listOf(Color.Transparent, Brass)), 0f, 300f, false,
                            style = DStroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
                            topLeft = Offset(3.dp.toPx(), 3.dp.toPx()), size = drawContext.size.let { s -> s.copy(s.width - 6.dp.toPx(), s.height - 6.dp.toPx()) })
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.Key, null,
                tint = if (error) Negative else Brass, modifier = Modifier.size(size * .42f).graphicsLayer { rotationZ = if (open) -45f else 0f })
        }
    }
}

/** Short-lived "Copied" pulse. Call [show] after copying. */
class CopyFlash { var at by mutableStateOf(0L); fun show() { at = System.currentTimeMillis() } }

/** [dev.sexywallet.ui.Sheet] with the vault's padding. */
@Composable
fun PwSheet(onDismiss: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.(dev.sexywallet.ui.SheetCloser) -> Unit) {
    dev.sexywallet.ui.Sheet(onDismiss) { closer ->
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 20.dp)) { content(closer) }
    }
}
