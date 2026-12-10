package dev.sexywallet.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Cards stacked like a deck, the next two peeking out below. Swipe left and the top card flies off to the back;
 * swipe right and the previous one slides back in on top. Every card is sized to the tallest.
 */
@Composable
fun CardDeck(count: Int, modifier: Modifier = Modifier, card: @Composable (index: Int, modifier: Modifier) -> Unit) {
    if (count <= 0) return
    if (count == 1) { card(0, modifier.fillMaxWidth()); return }
    var front by remember { mutableIntStateOf(0) }
    var width by remember { mutableFloatStateOf(1f) }
    val drag = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val peek = with(LocalDensity.current) { 12.dp.toPx() }
    val flick = with(LocalDensity.current) { 900.dp.toPx() }
    if (front >= count) front = 0

    Column(modifier) {
        Box(
            Modifier.fillMaxWidth().height(IntrinsicSize.Max).padding(bottom = 26.dp)
                .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
                .draggable(
                    rememberDraggableState { d -> scope.launch { drag.snapTo(drag.value + d) } },
                    Orientation.Horizontal,
                    onDragStopped = { v ->
                        when {
                            drag.value < -width * .22f || (v < -flick && drag.value < 0) -> {
                                drag.animateTo(-width * 1.15f, tween(240), v)
                                front = (front + 1) % count
                                drag.snapTo(0f)
                            }
                            drag.value > width * .22f || (v > flick && drag.value > 0) -> {
                                drag.animateTo(width, tween(260), v)
                                front = (front - 1 + count) % count
                                drag.snapTo(0f)
                            }
                            else -> drag.animateTo(0f, spring(dampingRatio = .65f, stiffness = 500f), v)
                        }
                    },
                ),
        ) {
            val p = (drag.value / width).coerceIn(-1f, 1f)
            val incoming = if (p > 0f) (front - 1 + count) % count else -1
            val depths = minOf(count, 3)
            for (d in depths - 1 downTo 0) {
                val i = (front + d) % count
                if (i == incoming) continue
                // how far back this card sits, easing forward as the top card leaves or back as one comes in
                val eff = if (p <= 0f) (d - abs(p)).coerceAtLeast(0f) else d + p
                key(i) {
                    card(i, Modifier.fillMaxWidth().fillMaxHeight().zIndex(-d.toFloat()).graphicsLayer {
                        transformOrigin = TransformOrigin(.5f, 1f)
                        if (d == 0 && p < 0f) {
                            translationX = drag.value
                            rotationZ = p * 9f
                            alpha = 1f - abs(p) * .35f
                        } else {
                            val s = 1f - .055f * eff
                            scaleX = s; scaleY = s
                            translationY = peek * eff
                            alpha = (1f - (eff - 2f).coerceAtLeast(0f)).coerceIn(0f, 1f) * (1f - .18f * eff).coerceAtLeast(.3f)
                        }
                    })
                }
            }
            if (incoming >= 0) key(incoming) {
                card(incoming, Modifier.fillMaxWidth().fillMaxHeight().zIndex(1f).graphicsLayer {
                    transformOrigin = TransformOrigin(.5f, 1f)
                    translationX = drag.value - width
                    rotationZ = (p - 1f) * 9f
                })
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            repeat(count) { i ->
                val on = i == front
                val w by animateDpAsState(if (on) 18.dp else 6.dp, label = "dot")
                val c by animateColorAsState(if (on) TextHi else StrokeHi, label = "dotColor")
                Box(Modifier.padding(horizontal = 3.dp).width(w).height(6.dp).clip(CircleShape).background(c))
            }
        }
    }
}
