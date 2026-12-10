package dev.sexywallet.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Pull-down-to-close for an open card page.
 *
 * [offset] is how far the page has been pulled down. It follows the finger while dragging the card, or
 * while dragging the details once they are scrolled to the top ([connection]). On release the page
 * either closes or springs fully back open, never stays halfway.
 */
class PullToClose internal constructor(
    private val scope: CoroutineScope,
    private val closeDistance: Float,
    private val closeVelocity: Float,
    private val onClose: () -> Unit,
) {
    private val state = mutableFloatStateOf(0f)
    private var settling: Job? = null

    val offset: Float get() = state.floatValue

    /** Follow the finger. Pulling up past the resting point is resisted. */
    fun dragBy(dy: Float) {
        settling?.cancel()
        val next = state.floatValue + dy
        state.floatValue = if (next < 0f) state.floatValue + dy * 0.25f else next
    }

    /** Finger lifted with [velocity] px/s (positive is downwards). */
    fun release(velocity: Float) {
        val pulled = state.floatValue
        if (pulled > closeDistance || (pulled > 0f && velocity > closeVelocity)) onClose()
        else springBack(velocity)
    }

    fun reset() {
        settling?.cancel()
        state.floatValue = 0f
    }

    private fun springBack(velocity: Float) {
        settling?.cancel()
        settling = scope.launch {
            animate(state.floatValue, 0f, velocity, spring(dampingRatio = 0.78f, stiffness = 420f)) { v, _ -> state.floatValue = v }
        }
    }

    /** Lets the details scroll normally, and turns a pull past their top into pulling the whole page. */
    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            // moving back up while the page is pulled down: undo the pull before scrolling content
            if (available.y < 0f && state.floatValue > 0f) {
                val used = maxOf(available.y, -state.floatValue)
                dragBy(used)
                return Offset(0f, used)
            }
            return Offset.Zero
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            // content is at its top and the finger keeps going down: pull the page
            if (available.y > 0f && source == NestedScrollSource.UserInput) {
                dragBy(available.y)
                return Offset(0f, available.y)
            }
            return Offset.Zero
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (state.floatValue == 0f) return Velocity.Zero
            release(available.y)
            return available
        }
    }
}

@Composable
fun rememberPullToClose(onClose: () -> Unit): PullToClose {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val close by rememberUpdatedState(onClose)
    return remember {
        with(density) { PullToClose(scope, 140.dp.toPx(), 1100.dp.toPx()) { close() } }
    }
}
