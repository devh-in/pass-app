package dev.sexywallet.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

// Small pieces the whole app uses (they started out in the bank screens).

val Positive = Color(0xFF4CC38A)
val Warn = Color(0xFFE5A84B)

/** Shrinks a touch while pressed — every tappable Kotak surface gets this so the UI feels physical. */
fun Modifier.press(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed && enabled) .955f else 1f, spring(.6f, Spring.StiffnessMedium), label = "press")
    val haptic = LocalHapticFeedback.current
    this.graphicsLayer { scaleX = s; scaleY = s }
        .clickable(src, indication = null, enabled = enabled) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() }
}

/** ₹1,23,456.78 in Indian grouping. [paise] keeps sums exact. */
fun rupees(paise: Long, decimals: Boolean = true, sign: Boolean = false): String {
    val f = NumberFormat.getNumberInstance(Locale.forLanguageTag("en-IN")).apply {
        minimumFractionDigits = if (decimals) 2 else 0
        maximumFractionDigits = if (decimals) 2 else 0
    }
    val s = f.format(abs(paise) / 100.0)
    val pre = when {
        sign && paise > 0 -> "+"
        paise < 0 -> "−"
        else -> ""
    }
    return "$pre₹$s"
}

/** A [Page] in a full-screen dialog, for screens opened from inside a card. */
@Composable
fun FullPage(title: String, onBack: () -> Unit, subtitle: String? = null, action: (@Composable () -> Unit)? = null,
             content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onBack, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Page(title, onBack, subtitle = subtitle, action = action, content = content)
    }
}

/** A circle that pops, then a tick (or a cross) that draws itself, with a ring of sparks. */
@Composable
fun Burst(ok: Boolean, colour: Color? = null, diameter: androidx.compose.ui.unit.Dp = 170.dp) {
    val pop = remember { Animatable(0f) }
    val draw = remember { Animatable(0f) }
    val ring = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        pop.animateTo(1f, spring(.45f, Spring.StiffnessLow))
    }
    LaunchedEffect(Unit) { delay(180); draw.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) }
    LaunchedEffect(Unit) { delay(120); ring.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val tone = colour ?: if (ok) Positive else Negative
    val ink = if (tone.luminance() > .6f) Color(0xFF151517) else Color.White
    Canvas(Modifier.size(diameter)) {
        val c = Offset(size.width / 2, size.height / 2)
        val r = size.width * .30f * pop.value
        // sparks
        if (ok) for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0)
            val d0 = size.width * (.30f + .14f * ring.value); val d1 = d0 + size.width * .07f * (1 - ring.value)
            drawLine(tone.copy(alpha = (1 - ring.value).coerceIn(0f, 1f)),
                Offset(c.x + (d0 * kotlin.math.cos(a)).toFloat(), c.y + (d0 * kotlin.math.sin(a)).toFloat()),
                Offset(c.x + (d1 * kotlin.math.cos(a)).toFloat(), c.y + (d1 * kotlin.math.sin(a)).toFloat()),
                4.dp.toPx(), StrokeCap.Round)
        }
        drawCircle(tone.copy(.18f), r * 1.35f, c)
        drawCircle(tone, r, c)
        val p = Path()
        if (ok) { p.moveTo(c.x - r * .42f, c.y + r * .02f); p.lineTo(c.x - r * .1f, c.y + r * .34f); p.lineTo(c.x + r * .46f, c.y - r * .3f) }
        else { p.moveTo(c.x - r * .32f, c.y - r * .32f); p.lineTo(c.x + r * .32f, c.y + r * .32f); p.moveTo(c.x + r * .32f, c.y - r * .32f); p.lineTo(c.x - r * .32f, c.y + r * .32f) }
        val m = PathMeasure(); m.setPath(p, false)
        val seg = Path(); m.getSegment(0f, m.length * draw.value, seg, true)
        drawPath(if (ok) seg else p, ink, alpha = if (ok) 1f else draw.value, style = DrawStroke(r * .16f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
