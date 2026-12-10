package dev.sexywallet.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sexywallet.data.ItemType
import dev.sexywallet.data.WalletItem
import dev.sexywallet.data.groupDigits

fun WalletItem.isAadhaar() = type == ItemType.ID && this["docType"] == "Aadhaar"

object AadhaarDesign : SpecialCard {
    override val styles = AadhaarStyle.entries.map { it.title }
    override fun matches(item: WalletItem) = item.isAadhaar()

    @Composable
    override fun Draw(item: WalletItem, modifier: Modifier, revealed: Boolean, light: Light, shadow: Boolean) =
        AadhaarCard(item, modifier, revealed, light, shadow)
}

private val Saffron = Color(0xFFF2952E)
private val IndiaGreen = Color(0xFF2E8B3A)
private val UidaiRed = Color(0xFFC62828)

/** The looks an Aadhaar card can take. Stored as the item's theme index, in this order. */
enum class AadhaarStyle(
    val title: String,
    val paper: List<Color>,
    val ink: Color,
    val muted: Color,
    val accent: Color,
    val photoBg: Color,
    val pattern: Color,
) {
    CLASSIC(
        "Classic", listOf(Color(0xFFFCF8EF), Color(0xFFF1E7D4)),
        Color(0xFF1C1B19), Color(0xFF6F6A60), UidaiRed, Color(0xFFE6DCC8), Color(0xFF8A6A3A),
    ),
    PVC(
        "PVC", listOf(Color(0xFFFFFFFF), Color(0xFFE6ECF2)),
        Color(0xFF16181C), Color(0xFF6A717C), UidaiRed, Color(0xFFE2E8EF), Color(0xFF4F6B8A),
    ),
    MIDNIGHT(
        "Midnight", listOf(Color(0xFF232327), Color(0xFF0C0C0E)),
        Color(0xFFF1EEE8), Color(0xFF9B978F), Color(0xFFD4A55A), Color(0xFF34343A), Color(0xFFD4A55A),
    ),
    BAAL(
        "Baal", listOf(Color(0xFFEDF5FF), Color(0xFFC8DDF7)),
        Color(0xFF12284A), Color(0xFF4F6687), Color(0xFF1565C0), Color(0xFFD5E5F8), Color(0xFF1565C0),
    ),
    TIRANGA(
        "Tiranga", listOf(Color(0xFFFFF6EC), Color(0xFFF2F8F0)),
        Color(0xFF15193D), Color(0xFF5A5F7E), Color(0xFF1A237E), Color(0xFFF1ECE2), Color(0xFF1A237E),
    );

    companion object {
        fun of(theme: Int): AadhaarStyle = entries[styleIndex(theme, entries.size)]
    }
}

/**
 * An Aadhaar card laid out like the printed one: wordmark, photo with name, date of birth and gender,
 * and the number set large and underlined. Hidden values are masked; the photo is blurred until revealed.
 */
@Composable
fun AadhaarCard(
    item: WalletItem,
    modifier: Modifier = Modifier,
    revealed: Boolean = false,
    light: Light = NoLight,
    shadow: Boolean = true,
) {
    val st = AadhaarStyle.of(item.theme)
    CardShell(
        modifier, shadow, light,
        face = Modifier
            .background(Brush.linearGradient(st.paper, start = Offset.Zero, end = Offset.Infinite))
            .drawWithCache {
                val rosette = rosette(size.minDimension * 0.42f)
                onDrawBehind { paintSurface(st, rosette) }
            }
            .border(1.dp, st.ink.copy(alpha = .10f), CardShape),
        sheen = { l ->
            if (st == AadhaarStyle.PVC) foil(l)
            // soft specular highlight that follows the tilt of the phone
            drawRect(
                Brush.radialGradient(
                    listOf(Color.White.copy(alpha = if (st == AadhaarStyle.MIDNIGHT) .10f else .30f), Color.Transparent),
                    center = Offset(size.width * (0.5f - l.x * 0.9f), size.height * (0.15f + l.y * 0.9f)),
                    radius = size.width * .7f,
                ),
            )
        },
    ) {
        AadhaarContent(item, revealed, st)
    }
}

/** The iridescent band on the PVC card, sliding across the plastic as the phone tilts. */
private fun DrawScope.foil(l: Offset) {
    val x = size.width * (0.1f - l.x * 0.8f)
    drawRect(
        Brush.linearGradient(
            0f to Color.Transparent, .35f to Color(0x22FF9AA2), .45f to Color(0x22FFE29A),
            .55f to Color(0x229AE6FF), .65f to Color(0x22C9A7FF), 1f to Color.Transparent,
            start = Offset(x, 0f), end = Offset(x + size.width * .9f, size.height),
        ),
    )
}

private fun DrawScope.paintSurface(st: AadhaarStyle, rosette: Path) {
    val w = size.width
    val h = size.height
    when (st) {
        AadhaarStyle.CLASSIC -> {
            drawRect(Brush.verticalGradient(listOf(Saffron.copy(.20f), Color.Transparent), endY = h * .32f))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, IndiaGreen.copy(.16f)), startY = h * .74f))
        }
        AadhaarStyle.PVC -> {
            drawRect(UidaiRed, size = androidx.compose.ui.geometry.Size(w, 3.dp.toPx()))
            drawRect(Color(0xFF1E5AA8), topLeft = Offset(0f, h - 3.dp.toPx()), size = androidx.compose.ui.geometry.Size(w, 3.dp.toPx()))
        }
        AadhaarStyle.MIDNIGHT -> {
            val line = 1.5.dp.toPx()
            drawRect(Saffron, size = androidx.compose.ui.geometry.Size(w, line))
            drawRect(IndiaGreen, topLeft = Offset(0f, h - line), size = androidx.compose.ui.geometry.Size(w, line))
        }
        AadhaarStyle.BAAL -> {
            drawRect(Brush.radialGradient(listOf(Color.White.copy(.55f), Color.Transparent), center = Offset(w * .15f, h * .1f), radius = w * .6f))
        }
        AadhaarStyle.TIRANGA -> {
            drawRect(Brush.verticalGradient(listOf(Saffron.copy(.38f), Color.Transparent), endY = h * .40f))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, IndiaGreen.copy(.34f)), startY = h * .60f))
        }
    }
    // the rosette sits behind the photo side, right of centre
    translateBy(Offset(w * .78f, h * .52f)) {
        drawPath(rosette, st.pattern.copy(alpha = if (st == AadhaarStyle.MIDNIGHT) .10f else .07f), style = Stroke(0.8.dp.toPx()))
    }
}

@Composable
private fun AadhaarContent(item: WalletItem, revealed: Boolean, st: AadhaarStyle) {
    Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 14.dp)) {
        // header, also what shows in the stacked deck
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("आधार", color = st.accent, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(8.dp))
                    Text("Aadhaar", color = st.ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 2.dp))
                }
                val sig = item.signature()
                if (sig.isNotEmpty()) Text(sig, style = Mono, color = st.muted, fontSize = 12.sp)
            }
            Icon(Icons.Outlined.Fingerprint, null, tint = st.muted, modifier = Modifier.size(22.dp))
        }

        Spacer(Modifier.weight(1f))

        Row(verticalAlignment = Alignment.CenterVertically) {
            CardPhoto(item["photo"], revealed, st.photoBg, st.ink, Modifier.width(62.dp).height(78.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    if (revealed) item["name"] else Masks.name(item["name"]),
                    color = st.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                val local = item["localName"]
                if (local.isNotBlank()) Text(
                    if (revealed) local else Masks.name(local),
                    color = st.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Detail("DOB", item["dob"].let { if (revealed) it else Masks.date(it) }, st)
                Detail("Gender", item["gender"].let { if (revealed || it.isBlank()) it else "••••" }, st)
            }
        }

        Spacer(Modifier.weight(1f))

        val digits = item["number"].filter(Char::isDigit)
        Text(
            // the Secure QR carries only the last 4 digits, so a scanned card may not know the rest
            if (revealed && digits.length >= 12) groupDigits(digits) else "XXXX XXXX " + digits.takeLast(4),
            style = Mono, color = st.ink, fontSize = 21.sp, fontWeight = FontWeight.Medium, letterSpacing = 3.sp,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(4.dp))
        Box(Modifier.align(Alignment.CenterHorizontally).fillMaxWidth(.5f).height(2.dp).background(st.accent))
        Spacer(Modifier.height(4.dp))
        Text(
            "मेरा आधार, मेरी पहचान", color = st.muted, fontSize = 10.sp,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun Detail(label: String, value: String, st: AadhaarStyle) {
    if (value.isBlank()) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = st.muted, fontSize = 12.sp, modifier = Modifier.width(52.dp))
        Text(value, style = Mono, color = st.ink, fontSize = 12.sp)
    }
}
