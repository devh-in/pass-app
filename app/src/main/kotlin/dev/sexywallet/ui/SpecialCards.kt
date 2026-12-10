package dev.sexywallet.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import dev.sexywallet.data.WalletItem
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * A document with its own card designs instead of the generic finishes (Aadhaar, PAN, ...).
 * [styles] are the names shown in the style sheet; an item's theme is an index into them.
 */
interface SpecialCard {
    val styles: List<String>
    fun matches(item: WalletItem): Boolean

    @Composable
    fun Draw(item: WalletItem, modifier: Modifier, revealed: Boolean, light: Light, shadow: Boolean)
}

object SpecialCards {
    private val all: List<SpecialCard> = dev.sexywallet.Extras.designs + listOf(AadhaarDesign, PanDesign)

    fun forItem(item: WalletItem): SpecialCard? = all.firstOrNull { it.matches(item) }
}

/** Index into a list of [size] styles, tolerating out-of-range themes. */
internal fun styleIndex(theme: Int, size: Int) = ((theme % size) + size) % size

/** A guilloche rosette, the interlaced security pattern printed on ID documents, centred on the origin. */
internal fun rosette(radius: Float, loops: Int = 18): Path {
    val p = Path()
    val steps = 720
    for (ring in 0 until 3) {
        val r0 = radius * (1f - ring * 0.18f)
        for (i in 0..steps) {
            val t = i / steps.toFloat() * 2f * PI.toFloat()
            val r = r0 * (0.78f + 0.22f * cos(loops * t + ring))
            val x = r * cos(t)
            val y = r * sin(t)
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
    }
    return p
}

internal inline fun DrawScope.translateBy(o: Offset, block: DrawScope.() -> Unit) {
    drawContext.transform.translate(o.x, o.y)
    block()
    drawContext.transform.translate(-o.x, -o.y)
}
