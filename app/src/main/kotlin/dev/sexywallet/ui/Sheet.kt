package dev.sexywallet.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

/** Closes a [Sheet] with its slide-out, then calls its onDismiss. */
fun interface SheetCloser { fun close() }

/**
 * A bottom sheet that follows the finger and only ever moves by translation, so it never re-lays itself out mid-drag
 * (the cause of Material's jumping). Scrolling content inside scrolls first; once it's at the top, pulling down drags
 * the sheet, and a flick or a pull past a quarter of its height closes it.
 */
@Composable
fun Sheet(onDismiss: () -> Unit, content: @Composable ColumnScope.(SheetCloser) -> Unit) {
    val dismiss by rememberUpdatedState(onDismiss)
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnBackPress = false),
    ) {
        // no platform dim: the scrim below fades with the drag instead
        (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.setDimAmount(0f)
        val scope = rememberCoroutineScope()
        val offset = remember { Animatable(Float.MAX_VALUE) }
        val height = remember { floatArrayOf(0f) }
        val density = LocalDensity.current
        val fling = with(density) { 1400.dp.toPx() }

        fun close() = scope.launch {
            offset.animateTo(height[0].coerceAtLeast(1f), tween(220))
            dismiss()
        }
        val closer = remember { SheetCloser { close() } }

        fun settle(velocity: Float) = scope.launch {
            if (offset.value > height[0] * .25f || velocity > fling) close()
            else offset.animateTo(0f, spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow), velocity)
        }

        val nested = remember {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    // pushing up while the sheet is pulled down: lift the sheet before the content scrolls
                    if (available.y < 0 && offset.value > 0f) {
                        val used = maxOf(available.y, -offset.value)
                        scope.launch { offset.snapTo(offset.value + used) }
                        return Offset(0f, used)
                    }
                    return Offset.Zero
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    // content is at its top and the finger keeps pulling down: drag the sheet
                    if (available.y > 0 && source == NestedScrollSource.UserInput) {
                        scope.launch { offset.snapTo(offset.value + available.y) }
                        return Offset(0f, available.y)
                    }
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (offset.value > 0f) { settle(available.y); return available }
                    return Velocity.Zero
                }
            }
        }

        BackHandler { close() }

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val max = constraints.maxHeight.toFloat()
            LaunchedEffect(Unit) {
                offset.snapTo(max)
                offset.animateTo(0f, spring(dampingRatio = .86f, stiffness = Spring.StiffnessMediumLow))
            }
            val shown = if (offset.value == Float.MAX_VALUE) 0f else 1f - (offset.value / max).coerceIn(0f, 1f)
            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = shown }.background(Color.Black.copy(.55f))
                    .clickable(remember { MutableInteractionSource() }, indication = null) { close() },
            )
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().statusBarsPadding().padding(top = 24.dp)
                    .onSizeChanged { height[0] = it.height.toFloat() }
                    .graphicsLayer { translationY = if (offset.value == Float.MAX_VALUE) max else offset.value.coerceAtLeast(0f) }
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(Surface1)
                    .clickable(remember { MutableInteractionSource() }, indication = null) {}
                    .nestedScroll(nested)
                    .draggable(
                        rememberDraggableState { d -> scope.launch { offset.snapTo((offset.value + d).coerceAtLeast(0f)) } },
                        Orientation.Vertical,
                        onDragStopped = { v -> settle(v) },
                    ),
            ) {
                Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(StrokeHi))
                }
                content(closer)
            }
        }
    }
}
