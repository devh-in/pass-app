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
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sexywallet.data.ItemType
import dev.sexywallet.data.WalletItem

fun WalletItem.isPan() = type == ItemType.ID && this["docType"] == "PAN"

object PanDesign : SpecialCard {
    override val styles = PanStyle.entries.map { it.title }
    override fun matches(item: WalletItem) = item.isPan()

    @Composable
    override fun Draw(item: WalletItem, modifier: Modifier, revealed: Boolean, light: Light, shadow: Boolean) =
        PanCard(item, modifier, revealed, light, shadow)
}

/** The looks a PAN card can take. Stored as the item's theme index, in this order. */
enum class PanStyle(
    val title: String,
    val paper: List<Color>,
    val ink: Color,
    val muted: Color,
    val accent: Color,
    val photoBg: Color,
    val pattern: Color,
) {
    CLASSIC(
        "Classic", listOf(Color(0xFFE3F2FC), Color(0xFFA9D2EF)),
        Color(0xFF0F2547), Color(0xFF3F5878), Color(0xFF0F2547), Color(0xFFCFE6F7), Color(0xFF1E5AA8),
    ),
    EPAN(
        "e-PAN", listOf(Color(0xFFFFFFFF), Color(0xFFEFF2F6)),
        Color(0xFF14161A), Color(0xFF5E6672), Color(0xFF1E5AA8), Color(0xFFE6EBF1), Color(0xFF1E5AA8),
    ),
    HOLOGRAM(
        "Hologram", listOf(Color(0xFFF7F8FB), Color(0xFFDDE3EC)),
        Color(0xFF15181E), Color(0xFF5C6370), Color(0xFF3D4EB8), Color(0xFFE4E8EF), Color(0xFF6A5ACD),
    ),
    SLATE(
        "Slate", listOf(Color(0xFF2A3647), Color(0xFF111821)),
        Color(0xFFE8EDF3), Color(0xFF93A1B3), Color(0xFFB8C6DB), Color(0xFF364558), Color(0xFFB8C6DB),
    ),
    MIDNIGHT(
        "Midnight", listOf(Color(0xFF232327), Color(0xFF0C0C0E)),
        Color(0xFFF1EEE8), Color(0xFF9B978F), Color(0xFFD4A55A), Color(0xFF34343A), Color(0xFFD4A55A),
    );

    companion object {
        fun of(theme: Int): PanStyle = entries[styleIndex(theme, entries.size)]
    }
}

/**
 * A PAN card laid out like the printed one: the holder's name, father's name and date of birth beside the
 * photo, and the ten-character number set large. Hidden values are masked; the photo is blurred until revealed.
 */
@Composable
fun PanCard(
    item: WalletItem,
    modifier: Modifier = Modifier,
    revealed: Boolean = false,
    light: Light = NoLight,
    shadow: Boolean = true,
) {
    val st = PanStyle.of(item.theme)
    CardShell(
        modifier, shadow, light,
        face = Modifier
            .background(Brush.linearGradient(st.paper, start = Offset.Zero, end = Offset.Infinite))
            .drawWithCache {
                val rosette = rosette(size.minDimension * 0.46f, loops = 24)
                onDrawBehind { paintSurface(st, rosette) }
            }
            .border(1.dp, st.ink.copy(alpha = .10f), CardShape),
        sheen = { l ->
            if (st == PanStyle.HOLOGRAM) foil(l)
            // soft specular highlight that follows the tilt of the phone
            drawRect(
                Brush.radialGradient(
                    listOf(Color.White.copy(alpha = if (st.ink.luminance() > .5f) .10f else .30f), Color.Transparent),
                    center = Offset(size.width * (0.5f - l.x * 0.9f), size.height * (0.15f + l.y * 0.9f)),
                    radius = size.width * .7f,
                ),
            )
        },
    ) {
        PanContent(item, revealed, st)
    }
}

private fun Color.luminance() = 0.2126f * red + 0.7152f * green + 0.0722f * blue

/** The holographic band, sliding across as the phone tilts. */
private fun DrawScope.foil(l: Offset) {
    val x = size.width * (0.05f - l.x * 0.8f)
    drawRect(
        Brush.linearGradient(
            0f to Color.Transparent, .3f to Color(0x30A0E0FF), .42f to Color(0x30C8A0FF),
            .54f to Color(0x30FFB0D0), .66f to Color(0x30FFE6A0), 1f to Color.Transparent,
            start = Offset(x, 0f), end = Offset(x + size.width * .9f, size.height),
        ),
    )
}

private fun DrawScope.paintSurface(st: PanStyle, rosette: Path) {
    val w = size.width
    val h = size.height
    when (st) {
        PanStyle.CLASSIC -> {
            // the printed card's soft wash, lighter at the top
            drawRect(Brush.verticalGradient(listOf(Color.White.copy(.45f), Color.Transparent), endY = h * .5f))
        }
        PanStyle.EPAN -> {
            drawRect(st.accent, size = Size(w, 4.dp.toPx()))
            drawRect(st.accent.copy(alpha = .08f), topLeft = Offset(0f, h * .78f), size = Size(w, h * .22f))
        }
        PanStyle.HOLOGRAM -> {}
        PanStyle.SLATE, PanStyle.MIDNIGHT -> {
            drawRect(st.accent, topLeft = Offset(0f, h - 2.dp.toPx()), size = Size(w, 2.dp.toPx()))
        }
    }
    translateBy(Offset(w * .80f, h * .45f)) {
        val alpha = if (st.ink.luminance() > .5f) .10f else .08f
        drawPath(rosette, st.pattern.copy(alpha = alpha), style = Stroke(0.8.dp.toPx()))
    }
}

@Composable
private fun PanContent(item: WalletItem, revealed: Boolean, st: PanStyle) {
    Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 16.dp)) {
        // header, also what shows in the stacked deck
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("PAN", color = st.accent, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Spacer(Modifier.width(10.dp))
                    Text("Permanent Account Number", color = st.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 3.dp))
                }
                val sig = item.signature()
                if (sig.isNotEmpty()) Text(sig, style = Mono, color = st.muted, fontSize = 12.sp)
            }
        }

        Spacer(Modifier.weight(1f))

        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Field("Name", item["name"].let { if (revealed) it else Masks.name(it) }, st)
                Field("Father's name", item["fatherName"].let { if (revealed) it else Masks.name(it) }, st)
                Field("Date of birth", item["dob"].let { if (revealed) it else Masks.date(it) }, st, mono = true)
            }
            Spacer(Modifier.width(16.dp))
            CardPhoto(item["photo"], revealed, st.photoBg, st.ink, Modifier.width(64.dp).height(80.dp))
        }

        Spacer(Modifier.height(12.dp))
        val pan = item["number"]
        Text(
            if (revealed) pan else "XXXXXX" + pan.takeLast(4),
            style = Mono, color = st.ink, fontSize = 22.sp, fontWeight = FontWeight.Medium, letterSpacing = 4.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun Field(label: String, value: String, st: PanStyle, mono: Boolean = false) {
    if (value.isBlank()) return
    Column {
        Text(label, color = st.muted, fontSize = 10.sp)
        Text(
            value, color = st.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            overflow = TextOverflow.Ellipsis, style = if (mono) Mono else androidx.compose.ui.text.TextStyle.Default,
        )
    }
}
