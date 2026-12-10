package dev.sexywallet.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.sexywallet.R

// ---- Graphite ramp ----
val Deep = Color(0xFF0F0F10)
val Ink = Color(0xFF141415)
val Surface1 = Color(0xFF19191B)
val Surface2 = Color(0xFF232325)
val Stroke = Color(0x14EDEDED)       // primary text at 8%
val StrokeHi = Color(0x29EDEDED)     // primary text at 16%, for selection hairlines
val TextHi = Color(0xFFEDEDED)
val TextMid = Color(0xFFA1A1A6)
val TextLo = Color(0xFF85858B)

// ---- One accent: brass hardware of a leather wallet ----
val Brass = Color(0xFFD4A55A)
val OnBrass = Color(0xFF17130C)
val Negative = Color(0xFFE5484D)

val Ease = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * Card finishes. Each stays inside one hue, like real plastic or metal stock.
 * Order is kept stable because saved items reference skins by index.
 */
data class Skin(val name: String, val light: Color, val dark: Color, val ink: Color)

private val White = Color(0xF2FFFFFF)
private val Dark = Color(0xFF1A1A1C)

val Skins = listOf(
    Skin("Graphite", Color(0xFF3A3A3F), Color(0xFF1C1C1F), White),
    Skin("Oxblood", Color(0xFF5E222B), Color(0xFF2E1015), White),
    Skin("Navy", Color(0xFF233B60), Color(0xFF101D34), White),
    Skin("Forest", Color(0xFF22503F), Color(0xFF0F271E), White),
    Skin("Brass", Color(0xFFB89252), Color(0xFF6E5226), White),
    Skin("Obsidian", Color(0xFF242428), Color(0xFF0B0B0D), White),
    Skin("Pearl", Color(0xFFEDE9E2), Color(0xFFC9C3B8), Dark),
    Skin("Teal", Color(0xFF1E5157), Color(0xFF0D2A2E), White),
    Skin("Plum", Color(0xFF412A4B), Color(0xFF1F1324), White),
    Skin("Silver", Color(0xFFCDD0D5), Color(0xFF8E939A), Dark),
    Skin("Ember", Color(0xFFB4532A), Color(0xFF5A2210), White),
    Skin("Ocean", Color(0xFF1F6FA8), Color(0xFF0B2F52), White),
    Skin("Rose", Color(0xFFD8A3A6), Color(0xFF9E6268), Dark),
    Skin("Sage", Color(0xFFA9B89B), Color(0xFF6B7A5E), Dark),
    Skin("Indigo", Color(0xFF3B3A8C), Color(0xFF18173F), White),
    Skin("Sand", Color(0xFFE7D8BE), Color(0xFFBFA77F), Dark),
)

fun skin(i: Int) = Skins[((i % Skins.size) + Skins.size) % Skins.size]

@OptIn(ExperimentalTextApi::class)
private fun variable(res: Int, w: Int) =
    Font(res, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))

val Geist = FontFamily(variable(R.font.geist, 400), variable(R.font.geist, 500), variable(R.font.geist, 600))
val GeistMono = FontFamily(variable(R.font.geist_mono, 400), variable(R.font.geist_mono, 500))

val Mono = TextStyle(fontFamily = GeistMono, fontWeight = FontWeight.Normal, fontFeatureSettings = "tnum")

@Composable
fun SexyTheme(content: @Composable () -> Unit) {
    val base = Typography()
    fun TextStyle.g() = copy(fontFamily = Geist)
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Brass,
            onPrimary = OnBrass,
            secondary = TextMid,
            background = Ink,
            surface = Surface1,
            surfaceVariant = Surface2,
            surfaceContainer = Surface1,
            surfaceContainerLow = Surface1,
            surfaceContainerHigh = Surface2,
            surfaceContainerHighest = Surface2,
            onBackground = TextHi,
            onSurface = TextHi,
            onSurfaceVariant = TextMid,
            outline = StrokeHi,
            outlineVariant = Stroke,
            error = Negative,
        ),
        typography = Typography(
            displayLarge = base.displayLarge.g(), displayMedium = base.displayMedium.g(), displaySmall = base.displaySmall.g(),
            headlineLarge = base.headlineLarge.g(), headlineMedium = base.headlineMedium.g(), headlineSmall = base.headlineSmall.g(),
            titleLarge = base.titleLarge.g(), titleMedium = base.titleMedium.g(), titleSmall = base.titleSmall.g(),
            bodyLarge = base.bodyLarge.g(), bodyMedium = base.bodyMedium.g(), bodySmall = base.bodySmall.g(),
            labelLarge = base.labelLarge.g(), labelMedium = base.labelMedium.g(), labelSmall = base.labelSmall.g(),
        ),
        content = content,
    )
}
