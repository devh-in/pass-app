package dev.sexywallet.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The line patterns a generic card can be printed with. A card's theme packs both choices. Themes saved before
 * there were more than ten colours are `design * 10 + colour`; anything newer is `1000 + design * 100 + colour`.
 * Both decode the same way forever, so adding designs or colours never changes a saved card.
 */
enum class CardDesign(val title: String, val alpha: Float) {
    WAVES("Waves", .05f),
    PINSTRIPE("Pinstripe", .07f),
    ORBIT("Orbit", .08f),
    CONTOUR("Contour", .08f),
    LATTICE("Lattice", .06f),
    RAYS("Rays", .07f),
    FLOW("Flow", .075f),
    ROSETTE("Rosette", .09f),
    CHEVRON("Chevron", .07f),
    RIPPLE("Ripple", .08f),
    HEX("Honeycomb", .07f),
    DUNES("Dunes", .07f),
    SPIRAL("Spiral", .08f),
    GRID("Blueprint", .06f);

    companion object {
        fun of(theme: Int) = entries[styleIndex(if (theme >= 1000) (theme - 1000) / 100 else theme / 10, entries.size)]
    }
}

fun colourOf(theme: Int) = styleIndex(if (theme >= 1000) (theme - 1000) % 100 else theme % 10, Skins.size)
fun themeOf(design: CardDesign, colour: Int): Int {
    val c = styleIndex(colour, Skins.size)
    return if (design.ordinal < 8 && c < 10) design.ordinal * 10 + c else 1000 + design.ordinal * 100 + c
}

/** Every design in every colour, in the order the style sheet lists them. */
val AllCardStyles: List<CardStyle> = CardDesign.entries.flatMap { d ->
    Skins.mapIndexed { c, s -> CardStyle(themeOf(d, c), "${d.title} · ${s.name}") }
}

/** The pattern for [design] over a card of [size], as one path to stroke. */
fun cardPattern(design: CardDesign, size: Size): Path {
    val w = size.width
    val h = size.height
    val p = Path()
    when (design) {
        CardDesign.WAVES -> {
            val step = w / 120f
            for (k in 0 until 18) {
                val base = h * (0.15f + k * 0.045f)
                val amp = h * 0.06f
                val phase = k * 0.55f
                p.moveTo(0f, base)
                var x = 0f
                while (x <= w) {
                    val t = x / w * 6.283f * 2.2f
                    p.lineTo(x, base + amp * sin(t + phase) * cos(t * .37f - phase))
                    x += step
                }
            }
        }
        CardDesign.PINSTRIPE -> {
            val gap = w / 46f
            val slope = h * 0.55f // lines lean right as they go up
            var x = -slope
            while (x < w + gap) {
                p.moveTo(x, h); p.lineTo(x + slope, 0f)
                x += gap
            }
        }
        CardDesign.ORBIT -> {
            val c = Offset(w * 1.02f, h * -0.12f)
            val far = hypot(w * 1.1f, h * 1.2f)
            var r = w * 0.06f
            while (r < far) {
                p.addOval(Rect(c, r))
                r += w / 44f
            }
        }
        CardDesign.CONTOUR -> {
            // topographic rings round two peaks, each ring wobbling a little differently
            listOf(Offset(w * .78f, h * .3f) to 13, Offset(w * .12f, h * .95f) to 9).forEach { (c, n) ->
                for (i in 1..n) {
                    val r0 = w * 0.045f * i
                    val steps = 160
                    for (s in 0..steps) {
                        val t = s / steps.toFloat() * 2f * PI.toFloat()
                        val r = r0 * (1f + .14f * sin(3 * t + i * .5f) + .07f * cos(5 * t - i * .3f))
                        val x = c.x + r * cos(t) * 1.25f
                        val y = c.y + r * sin(t)
                        if (s == 0) p.moveTo(x, y) else p.lineTo(x, y)
                    }
                }
            }
        }
        CardDesign.LATTICE -> {
            val gap = w / 22f
            var x = -h
            while (x < w + h) {
                p.moveTo(x, 0f); p.lineTo(x + h, h)
                p.moveTo(x, h); p.lineTo(x + h, 0f)
                x += gap
            }
        }
        CardDesign.RAYS -> {
            val c = Offset(w * -0.05f, h * 1.08f)
            val len = hypot(w, h) * 1.2f
            val n = 64
            for (i in 0..n) {
                val a = -(PI / 2) * i / n
                p.moveTo(c.x + w * .1f * cos(a).toFloat(), c.y + w * .1f * sin(a).toFloat())
                p.lineTo(c.x + len * cos(a).toFloat(), c.y + len * sin(a).toFloat())
            }
            for (k in 1..3) p.addOval(Rect(c, w * .1f * k))
        }
        CardDesign.FLOW -> {
            // horizontal lines bent over a soft bump, like a grid draped over a sphere
            val bump = Offset(w * .68f, h * .45f)
            val step = w / 100f
            val n = 26
            for (k in 0..n) {
                val base = h * (k / n.toFloat()) * 1.1f - h * .05f
                var x = 0f
                p.moveTo(0f, base)
                while (x <= w) {
                    val dx = (x - bump.x) / (w * .22f)
                    val dy = (base - bump.y) / (h * .45f)
                    val push = exp(-(dx * dx + dy * dy)) * h * .14f
                    p.lineTo(x, base + push * (if (base < bump.y) -1f else 1f))
                    x += step
                }
            }
        }
        CardDesign.ROSETTE -> {
            val big = rosette(h * .72f, 24)
            big.translate(Offset(w * .8f, h * .5f))
            p.addPath(big)
            val small = rosette(h * .3f, 14)
            small.translate(Offset(w * .1f, h * .1f))
            p.addPath(small)
        }
        CardDesign.CHEVRON -> {
            val gap = h / 9f
            val run = w / 8f
            var y = -h * .2f
            while (y < h * 1.2f) {
                p.moveTo(0f, y)
                var x = 0f; var up = true
                while (x < w) { x += run; p.lineTo(x, y + if (up) -gap * .7f else 0f); up = !up }
                y += gap * .55f
            }
        }
        CardDesign.RIPPLE -> {
            // two drops landing: interfering ring sets
            listOf(Offset(w * .2f, h * .25f), Offset(w * .85f, h * .9f)).forEach { c ->
                var r = w * .03f
                while (r < w * .9f) { p.addOval(Rect(c, r)); r += w / 34f }
            }
        }
        CardDesign.HEX -> {
            val r = w / 18f
            val dx = r * 1.732f
            var row = 0
            var y = -r
            while (y < h + r) {
                var x = if (row % 2 == 0) 0f else dx / 2
                x -= dx
                while (x < w + dx) {
                    for (k in 0..6) {
                        val a = (PI / 3 * k + PI / 6).toFloat()
                        val px = x + r * cos(a); val py = y + r * sin(a)
                        if (k == 0) p.moveTo(px, py) else p.lineTo(px, py)
                    }
                    x += dx
                }
                y += r * 1.5f; row++
            }
        }
        CardDesign.DUNES -> {
            val step = w / 90f
            for (k in 0 until 22) {
                val base = h * (k / 18f) - h * .1f
                var x = 0f
                p.moveTo(0f, base)
                while (x <= w) {
                    val t = x / w
                    p.lineTo(x, base + h * .09f * sin(t * 5.2f + k * .35f) + h * .04f * sin(t * 11f - k * .2f))
                    x += step
                }
            }
        }
        CardDesign.SPIRAL -> {
            val c = Offset(w * .78f, h * .42f)
            val turns = 14
            val steps = turns * 90
            for (i in 0..steps) {
                val t = i / steps.toFloat() * turns * 2f * PI.toFloat()
                val r = w * .012f * t
                val x = c.x + r * cos(t); val y = c.y + r * sin(t) * .8f
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
        }
        CardDesign.GRID -> {
            val g = w / 26f
            var x = 0f
            while (x <= w) { p.moveTo(x, 0f); p.lineTo(x, h); x += g }
            var y = 0f
            while (y <= h) { p.moveTo(0f, y); p.lineTo(w, y); y += g }
            p.addOval(Rect(Offset(w * .8f, h * .3f), h * .32f))
            p.addOval(Rect(Offset(w * .8f, h * .3f), h * .18f))
        }
    }
    return p
}
