package dev.sexywallet.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.rounded.Contactless
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sexywallet.data.CardNetwork
import dev.sexywallet.data.ItemType
import dev.sexywallet.data.WalletItem
import dev.sexywallet.data.groupDigits

val CardShape = RoundedCornerShape(16.dp)

fun ItemType.icon(): ImageVector = when (this) {
    ItemType.UPI -> Icons.Outlined.QrCode2
    ItemType.CARD -> Icons.Outlined.CreditCard
    ItemType.BANK -> Icons.Outlined.AccountBalance
    ItemType.ID -> Icons.Outlined.Badge
}

fun WalletItem.subtitle(): String = when (type) {
    ItemType.UPI -> this["bank"]
    ItemType.CARD -> listOf(this["bank"], this["kind"]).filter { it.isNotBlank() }.joinToString(" · ")
    ItemType.BANK -> this["bank"]
    ItemType.ID -> ""
}

/**
 * How hidden values look. Names get random-length dots (stable for this launch) so their length
 * doesn't show; numbers keep only their last 4 digits; dates and other values use fixed patterns.
 */
object Masks {
    private val salt = kotlin.random.Random.nextInt()

    fun name(v: String): String {
        if (v.isBlank()) return ""
        val r = kotlin.random.Random(v.hashCode() xor salt)
        return List(r.nextInt(2, 4)) { "•".repeat(r.nextInt(3, 8)) }.joinToString(" ")
    }

    fun date(v: String) = if (v.isBlank()) "" else "••/••/••••"
    fun expiry(v: String) = if (v.isBlank()) "" else "••/••"
    fun tail(v: String): String {
        val c = v.filter(Char::isLetterOrDigit)
        return if (c.isEmpty()) "" else "•••• " + c.takeLast(4)
    }
    fun fixed(v: String) = if (v.isBlank()) "" else "•••••••••"
    fun upi(v: String): String {
        if (v.isBlank()) return ""
        val at = v.indexOf('@')
        return "•••••" + if (at >= 0) v.substring(at) else ""
    }

    /** Mask for a detail field, by its key. */
    fun field(key: String, v: String, type: ItemType): String = when (key) {
        "name", "holder", "localName", "fatherName", "address", "localAddress", "note", "extra", "branch" -> name(v)
        "dob", "issued" -> date(v)
        "expiry" -> if (type == ItemType.CARD) expiry(v) else date(v)
        "number", "account", "phone", "customerId" -> tail(v)
        "upi" -> upi(v)
        "cvv", "pin", "upiPin" -> "•".repeat(4)
        "gender" -> "••••"
        else -> fixed(v)
    }
}

fun networkName(n: String) = when (n) {
    "VISA" -> "Visa"; "AMEX" -> "American Express"; "DISCOVER" -> "Discover"; "mastercard" -> "Mastercard"; else -> n
}

/** The signature: every item is identified by its last four digits (or its UPI handle), set in mono. */
fun WalletItem.signature(): String {
    val raw = when (type) {
        ItemType.UPI -> return this["upi"].substringAfter('@', "").let { if (it.isEmpty()) "" else "@$it" }
        ItemType.CARD -> this["number"]
        ItemType.BANK -> this["account"]
        ItemType.ID -> this["number"]
    }.filter(Char::isLetterOrDigit)
    return if (raw.length < 4) "" else "•• " + raw.takeLast(4)
}

/** A light position in -1..1 on both axes, normally fed by the gyroscope. Read only at draw time. */
typealias Light = () -> Offset

val NoLight: Light = { Offset.Zero }

/**
 * The shell every card is drawn in. The [face] (background, print lines, text) is rendered once into its own
 * offscreen layer, so tilting, scrolling and flipping only move a cached texture. The [sheen] follows the
 * phone's tilt in a thin layer of its own on top: a tilt update re-draws a gradient, never the card.
 */
@Composable
fun CardShell(
    modifier: Modifier,
    shadow: Boolean,
    light: Light,
    face: Modifier,
    sheen: DrawScope.(Offset) -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier.fillMaxWidth().aspectRatio(1.586f)
            .then(if (shadow) Modifier.shadow(18.dp, CardShape, ambientColor = Color.Black, spotColor = Color.Black) else Modifier)
            .clip(CardShape),
    ) {
        Box(Modifier.matchParentSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.then(face), content = content)
        Spacer(Modifier.matchParentSize().graphicsLayer().drawBehind { sheen(light()) })
    }
}

@Composable
fun WalletCard(
    item: WalletItem,
    modifier: Modifier = Modifier,
    revealed: Boolean = false,
    back: Boolean = false,
    light: Light = NoLight,
    shadow: Boolean = true,
) {
    SpecialCards.forItem(item)?.let {
        it.Draw(item, modifier, revealed, light, shadow)
        return
    }
    val s = Skins[colourOf(item.theme)]
    val lightInk = s.ink == Color(0xFF1A1A1C)
    CardShell(
        modifier, shadow, light,
        face = Modifier
            .background(Brush.linearGradient(listOf(s.light, s.dark), start = Offset.Zero, end = Offset.Infinite))
            .drawWithCache {
                // fine security-print lines, in the card's chosen design
                val design = CardDesign.of(item.theme)
                val waves = cardPattern(design, size)
                val waveColor = (if (lightInk) Color.Black else Color.White).copy(alpha = design.alpha * (if (lightInk) 1.3f else 1f))
                val stroke = DrawStroke(0.7.dp.toPx())
                val wash = Brush.verticalGradient(listOf(Color.White.copy(alpha = .10f), Color.Transparent), endY = size.height * .55f)
                onDrawBehind {
                    drawPath(waves, waveColor, style = stroke)
                    drawRect(wash)
                }
            }
            .border(1.dp, Brush.linearGradient(listOf(s.ink.copy(alpha = .22f), s.ink.copy(alpha = .05f))), CardShape),
        sheen = { l ->
            // moving specular highlight, follows the tilt of the phone
            drawRect(
                Brush.radialGradient(
                    listOf(Color.White.copy(alpha = if (lightInk) .35f else .20f), Color.Transparent),
                    center = Offset(size.width * (0.5f - l.x * 0.9f), size.height * (0.2f + l.y * 0.9f)), radius = size.width * .75f,
                ),
            )
        },
    ) {
        if (back && item.type == ItemType.CARD) CardBack(item, revealed, s) else CardFront(item, revealed, s)
    }
}

/** Small holographic foil. Static, so it lives in the card's cached layer; the sheen sliding over it does the shimmer. */
@Composable
private fun Hologram() {
    Canvas(Modifier.width(36.dp).height(26.dp).clip(RoundedCornerShape(5.dp))) {
        val l = Offset(.2f, -.1f)
        val angle = l.x * 140f + l.y * 90f
        val colors = listOf(
            Color(0xFFFF9AA2), Color(0xFFFFDAC1), Color(0xFFE2F0CB), Color(0xFFB5EAD7),
            Color(0xFFC7CEEA), Color(0xFFF3C4FB), Color(0xFFFF9AA2),
        )
        rotate(angle) {
            drawRect(Brush.sweepGradient(colors, center), topLeft = Offset(-size.width, -size.height),
                size = Size(size.width * 3, size.height * 3))
        }
        // embossed rings on the foil
        for (r in 1..4) drawCircle(Color.White.copy(alpha = .35f), radius = size.height * .14f * r, style = DrawStroke(0.8.dp.toPx()))
        drawRect(Brush.linearGradient(listOf(Color.White.copy(.45f), Color.Transparent, Color.White.copy(.3f)),
            start = Offset(size.width * (l.x + .5f), 0f), end = Offset(size.width * (l.x + 1f), size.height)))
    }
}

private fun emboss(s: Skin) = TextStyle(
    color = s.ink,
    shadow = Shadow(if (s.ink == Color(0xFF1A1A1C)) Color.White.copy(.45f) else Color.Black.copy(.35f), Offset(0f, 1.5f), 1f),
)

@Composable
private fun CardFront(item: WalletItem, revealed: Boolean, s: Skin) {
    val ink = s.ink
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        // header: also what shows in the stacked list
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(item.type.icon(), null, tint = ink.copy(.72f), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.title.ifBlank { item.type.label }, color = ink, fontWeight = FontWeight.Medium, fontSize = 16.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val sig = item.signature()
                    if (sig.isNotEmpty()) Text(sig, style = Mono, color = ink.copy(.72f), fontSize = 12.sp, maxLines = 1)
                    val sub = item.subtitle()
                    if (sub.isNotBlank()) Text((if (sig.isNotEmpty()) "  ·  " else "") + sub, color = ink.copy(.6f),
                        fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Badge(item, ink)
        }

        Spacer(Modifier.weight(1f))

        when (item.type) {
            ItemType.CARD -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Chip()
                    Spacer(Modifier.width(12.dp))
                    Icon(Icons.Rounded.Contactless, null, tint = ink.copy(.6f), modifier = Modifier.size(22.dp))
                    Spacer(Modifier.weight(1f))
                    Hologram()
                }
                Spacer(Modifier.height(12.dp))
                Text(if (revealed && item["number"].isNotEmpty()) groupDigits(item["number"]) else maskedCard(item["number"]),
                    style = Mono.merge(emboss(s)), fontSize = 19.sp, letterSpacing = 1.sp, maxLines = 1)
                Spacer(Modifier.height(12.dp))
                Row {
                    Labeled("Name", if (revealed) item["holder"].uppercase() else Masks.name(item["holder"]), ink, Modifier.weight(1f))
                    Labeled("Expires", if (revealed) item["expiry"] else Masks.expiry(item["expiry"]), ink, mono = true)
                }
            }
            ItemType.UPI -> {
                Text("UPI ID", color = ink.copy(.6f), fontSize = 11.sp)
                Spacer(Modifier.height(2.dp))
                Text(if (revealed) item["upi"] else Masks.upi(item["upi"]), color = ink, fontSize = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(12.dp))
                Row {
                    Labeled("Name", if (revealed) item["name"] else Masks.name(item["name"]), ink, Modifier.weight(1f))
                    if (item["phone"].isNotBlank()) Labeled("Mobile", if (revealed) item["phone"] else "•• " + item["phone"].takeLast(4), ink, mono = true)
                }
            }
            ItemType.BANK -> {
                Text("Account number", color = ink.copy(.6f), fontSize = 11.sp)
                Spacer(Modifier.height(2.dp))
                Text(if (revealed) groupDigits(item["account"]) else masked(item["account"]),
                    style = Mono.merge(emboss(s)), fontSize = 19.sp, letterSpacing = 1.sp, maxLines = 1)
                Spacer(Modifier.height(12.dp))
                Row {
                    Labeled("Holder", if (revealed) item["holder"] else Masks.name(item["holder"]), ink, Modifier.weight(1f))
                    Labeled("IFSC", if (revealed) item["ifsc"] else Masks.fixed(item["ifsc"]), ink, mono = true)
                }
            }
            ItemType.ID -> Row(verticalAlignment = Alignment.Bottom) { Column(Modifier.weight(1f)) {
                Text(item["docType"].ifBlank { "Document" }, color = ink.copy(.6f), fontSize = 11.sp)
                Spacer(Modifier.height(2.dp))
                Text(if (revealed) idFormat(item) else masked(item["number"]),
                    style = Mono.merge(emboss(s)), fontSize = 19.sp, letterSpacing = 1.sp, maxLines = 1)
                Spacer(Modifier.height(12.dp))
                Row {
                    Labeled("Name", if (revealed) item["name"] else Masks.name(item["name"]), ink, Modifier.weight(1f))
                    if (item["dob"].isNotBlank()) Labeled("Born", if (revealed) item["dob"] else Masks.date(item["dob"]), ink, mono = true)
                    else if (item["expiry"].isNotBlank()) Labeled("Valid till", if (revealed) item["expiry"] else Masks.date(item["expiry"]), ink, mono = true)
                }
            }
                if (item["photo"].isNotBlank()) {
                    Spacer(Modifier.width(16.dp))
                    CardPhoto(item["photo"], revealed, ink.copy(alpha = .12f), ink, Modifier.width(58.dp).height(72.dp))
                }
            }
        }
    }
}

@Composable
private fun CardBack(item: WalletItem, revealed: Boolean, s: Skin) {
    val ink = s.ink
    Column(Modifier.fillMaxSize().padding(vertical = 20.dp)) {
        Box(Modifier.fillMaxWidth().height(40.dp).background(Color(0xFF0E0E10)))
        Spacer(Modifier.height(16.dp))
        // captions in one row, then the signature strip and CVV box in another: they can't drift apart
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.Bottom) {
            Text("AUTHORISED SIGNATURE", color = ink.copy(.5f), fontSize = 8.sp, letterSpacing = 1.sp, maxLines = 1,
                modifier = Modifier.weight(1f))
            Text("CVV", color = ink.copy(.6f), fontSize = 8.sp, letterSpacing = 1.sp, maxLines = 1,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.width(64.dp))
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.padding(horizontal = 20.dp).height(36.dp)) {
            Box(
                Modifier.weight(1f).fillMaxHeight()
                    .clip(RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp))
                    .background(Brush.horizontalGradient(listOf(Color(0xFFEDEBE6), Color(0xFFDCD9D2))))
                    .drawWithCache {
                        val c = Color(0x14000000)
                        val gap = 6.dp.toPx()
                        onDrawBehind {
                            var x = -size.height
                            while (x < size.width) {
                                drawLine(c, Offset(x, size.height), Offset(x + size.height, 0f), 1f)
                                x += gap
                            }
                        }
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(item["holder"].ifBlank { "Signature" }, color = Color(0xFF6B6863), fontSize = 12.sp,
                    modifier = Modifier.padding(start = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(
                Modifier.width(64.dp).fillMaxHeight()
                    .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)).background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                val cvv = item["cvv"]
                Text(if (revealed || cvv.isEmpty()) cvv.ifEmpty { "—" } else "•".repeat(cvv.length),
                    color = Color(0xFF1A1A1C), style = Mono, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                    letterSpacing = 2.sp, maxLines = 1)
            }
        }
        Spacer(Modifier.weight(1f))
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.Bottom) {
            Spacer(Modifier.weight(1f))
            NetworkMark(CardNetwork.detect(item["number"]), ink)
        }
    }
}

@Composable
private fun Badge(item: WalletItem, ink: Color) {
    if (item.type == ItemType.CARD) {
        NetworkMark(CardNetwork.detect(item["number"]), ink)
        return
    }
    val label = when (item.type) {
        ItemType.UPI -> "UPI"
        ItemType.BANK -> item["accType"]
        else -> shortDoc(item["docType"])
    }
    if (label.isNotBlank()) Text(label, color = ink.copy(.6f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
}

@Composable
fun NetworkMark(network: String, ink: Color) {
    when (network) {
        "" -> {}
        "mastercard" -> Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(Color(0xFFEB001B)))
            Box(Modifier.size(22.dp).clip(CircleShape).background(Color(0xD9F79E1B)))
        }
        else -> Text(network, color = ink, fontSize = if (network == "VISA") 18.sp else 15.sp, fontWeight = FontWeight.SemiBold,
            letterSpacing = if (network == "VISA") 1.sp else 0.sp)
    }
}

@Composable
private fun Chip() {
    Canvas(
        Modifier.width(40.dp).height(30.dp).clip(RoundedCornerShape(6.dp))
            .background(Brush.linearGradient(listOf(Color(0xFFE9D08E), Color(0xFFC49A45), Color(0xFFE2C175))))
    ) {
        val c = Color(0x59704A10)
        val w = 1.dp.toPx()
        drawLine(c, Offset(0f, size.height * .35f), Offset(size.width, size.height * .35f), w)
        drawLine(c, Offset(0f, size.height * .65f), Offset(size.width, size.height * .65f), w)
        drawLine(c, Offset(size.width * .38f, 0f), Offset(size.width * .38f, size.height), w)
        drawLine(c, Offset(size.width * .62f, 0f), Offset(size.width * .62f, size.height), w)
        drawRoundRect(c, topLeft = Offset(size.width * .3f, size.height * .25f), size = Size(size.width * .4f, size.height * .5f),
            cornerRadius = CornerRadius(4.dp.toPx()), style = DrawStroke(w))
    }
}

@Composable
private fun Labeled(label: String, value: String, ink: Color, modifier: Modifier = Modifier, mono: Boolean = false) {
    Column(modifier) {
        Text(label, color = ink.copy(.6f), fontSize = 11.sp)
        Text(value.ifBlank { "—" }, color = ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1,
            overflow = TextOverflow.Ellipsis, style = if (mono) Mono else TextStyle.Default)
    }
}

private fun maskedCard(num: String): String {
    val d = num.filter(Char::isDigit)
    return "•••• •••• •••• " + (if (d.length >= 4) d.takeLast(4) else "••••")
}

private fun masked(raw: String): String {
    val c = raw.filter(Char::isLetterOrDigit)
    return if (c.length <= 4) c.ifEmpty { "—" } else "•••• " + c.takeLast(4)
}

private fun shortDoc(doc: String) = when (doc) {
    "Driving Licence" -> "DL"
    else -> doc
}

fun idFormat(item: WalletItem): String {
    val n = item["number"]
    return if (item["docType"] == "Aadhaar") groupDigits(n) else n
}
