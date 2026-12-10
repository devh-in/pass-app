package dev.sexywallet.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

/**
 * Rises into place the first time it's shown: [index] staggers siblings so a screen assembles top to bottom
 * instead of popping in all at once.
 */
fun Modifier.enter(index: Int = 0, step: Long = 55): Modifier = composed {
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(index * step); p.animateTo(1f, spring(.72f, Spring.StiffnessLow)) }
    graphicsLayer {
        alpha = p.value.coerceIn(0f, 1f)
        translationY = (1f - p.value) * 46.dp.toPx()
        val s = .94f + .06f * p.value
        scaleX = s; scaleY = s
    }
}

/** An amount that counts up to [paise] when it first appears (and glides when it changes). */
@Composable
fun CountUp(paise: Long, style: TextStyle, color: Color, fontSize: TextUnit, decimals: Boolean = true, prefix: String = "",
            modifier: Modifier = Modifier) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(paise) { a.animateTo(paise.toFloat(), tween(900, easing = Ease)) }
    Text(prefix + rupees(a.value.toLong(), decimals = decimals), style = style, color = color, fontSize = fontSize, modifier = modifier, maxLines = 1)
}

/** A slowly drifting glow of [colors], for hero cards: alive without being busy. */
fun Modifier.meshGlow(colors: List<Color>, strength: Float = .55f): Modifier = composed {
    val t = rememberInfiniteTransition(label = "mesh").animateFloat(0f, (2 * Math.PI).toFloat(),
        infiniteRepeatable(tween(14_000, easing = LinearEasing)), label = "meshT")
    drawBehind {
        val w = size.width; val h = size.height
        colors.forEachIndexed { i, c ->
            val ph = t.value + i * 2.1f
            val center = Offset(w * (.5f + .38f * cos(ph * (1 + i * .3f))), h * (.5f + .42f * sin(ph * (1.2f - i * .2f))))
            val r = w * (.55f + .1f * i)
            drawCircle(Brush.radialGradient(listOf(c.copy(alpha = strength), Color.Transparent), center = center, radius = r), r, center)
        }
    }
}

/** Expanding rings that pulse out from behind [content], for the one action you want the eye on. */
@Composable
fun PulseRing(color: Color, size: Dp, content: @Composable () -> Unit) {
    val t = rememberInfiniteTransition(label = "pulse").animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "pulseT")
    Box(contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size * 1.5f)) {
            for (k in 0..1) {
                val p = (t.value + k * .5f) % 1f
                drawCircle(color.copy(alpha = (1 - p) * .45f), radius = this.size.minDimension / 2 * (.62f + .38f * p), style = DrawStroke(2.dp.toPx()))
            }
        }
        content()
    }
}

/** A light sweep across a surface every few seconds, like a card catching the light. */
fun Modifier.shine(period: Int = 3800, color: Color = Color.White.copy(.10f)): Modifier = composed {
    val t = rememberInfiniteTransition(label = "shine").animateFloat(-1f, 2.5f,
        infiniteRepeatable(tween(period, easing = LinearEasing), RepeatMode.Restart), label = "shineT")
    drawBehind {
        val w = size.width
        val x = w * t.value
        drawRect(Brush.linearGradient(listOf(Color.Transparent, color, Color.Transparent), start = Offset(x - w * .35f, 0f), end = Offset(x, size.height)))
    }
}
