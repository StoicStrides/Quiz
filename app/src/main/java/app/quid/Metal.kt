package app.quid

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private const val SIDES = 12
private const val STEP = 2 * PI.toFloat() / SIDES

/** The corners of the coin in the icon, one unit from the middle to each. */
private val corners = List(SIDES) { k -> (k + 0.5f) * STEP - PI.toFloat() / 2 }.map { Offset(cos(it), sin(it)) }

private val coin = Path().apply {
    corners.forEachIndexed { k, c -> if (k == 0) moveTo(c.x, c.y) else lineTo(c.x, c.y) }
    close()
}

/** The twelve slopes around the rim, each of which catches the light by itself. */
private val slopes = List(SIDES) { k ->
    val a = corners[k]
    val b = corners[(k + 1) % SIDES]
    Path().apply { moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(b.x * 0.88f, b.y * 0.88f); lineTo(a.x * 0.88f, a.y * 0.88f); close() }
}

/** The tail that turns the coin into a Q. */
private fun tail(from: Float, to: Float, half: Float) = Path().apply {
    val d = 0.7071f
    moveTo((from + half) * d, (from - half) * d); lineTo((to + half) * d, (to - half) * d)
    lineTo((to - half) * d, (to + half) * d); lineTo((from - half) * d, (from + half) * d); close()
}
private val tailInk = tail(0.24f, 1.34f, 0.24f)
private val tailFace = tail(0.33f, 1.25f, 0.15f)

/** Metal lit from [light]: bright where it faces it, dark where it doesn't, and bright again opposite. */
private fun shine(look: Coin, light: Float): Brush {
    val stops = List(13) { k ->
        val a = k * 2 * PI.toFloat() / 12
        val lit = cos(a - light)
        val glint = cos(2 * (a - light))
        lerp(lerp(look.edge, look.face, 0.62f + 0.38f * lit.coerceAtLeast(-0.2f)), Color.White, (0.42f * (glint * 0.5f + 0.5f) * (0.6f + 0.4f * lit)).coerceIn(0f, 0.6f))
    }
    return Brush.sweepGradient(stops, Offset.Zero)
}

/**
 * A coin seen as it turns: [turn] 0 is face on, and a quarter turn is edge on. Its rim is cut into twelve slopes, and
 * the middle is another metal, as on a real one. [letter] adds the tail that makes it the Q of Quid.
 */
fun DrawScope.coin(look: Coin, middle: Offset, radius: Float, turn: Float = 0f, alpha: Float = 1f, outline: Boolean = false, letter: Boolean = false, light: Float = Tilt.light) {
    val face = cos(turn)
    val wide = abs(face).coerceAtLeast(0.06f)
    val small = radius < 17.dp.toPx()
    translate(middle.x, middle.y) {
        if (outline) scale(radius * 1.05f * wide + radius * 0.04f, radius * 1.09f, Offset.Zero) { drawPath(coin, Ink, alpha) }
        if (letter) scale(radius * wide, radius, Offset.Zero) { drawPath(tailInk, Ink, alpha) }
        translate(sin(turn) * radius * 0.12f, 0f) { scale(radius * wide, radius, Offset.Zero) { drawPath(coin, look.edge, alpha) } }
        val towards = light + turn
        scale(radius * wide, radius, Offset.Zero) {
            if (small) {
                // Too small for detail, but it still flashes as it turns.
                val flash = (cos(2 * turn + light) * 0.5f + 0.5f) * 0.45f
                drawPath(coin, lerp(look.face, Color.White, flash), alpha)
                scale(0.62f, 0.62f, Offset.Zero) { drawPath(coin, lerp(look.middle, Color.White, flash), alpha) }
            } else {
                drawPath(coin, look.face, alpha)
                slopes.forEachIndexed { k, slope ->
                    val lit = cos((k + 1f) * STEP - PI.toFloat() / 2 - towards)
                    drawPath(slope, if (lit > 0) lerp(look.face, Color.White, lit * 0.72f) else lerp(look.face, look.edge, -lit * 0.95f), alpha)
                }
                scale(0.88f, 0.88f, Offset.Zero) { drawPath(coin, shine(look, towards), alpha) }
                // The middle is set in a little, so its rim is lit the other way round.
                scale(0.665f, 0.665f, Offset.Zero) { drawPath(coin, Brush.linearGradient(listOf(look.edge, look.face), Offset(cos(light), sin(light)), Offset(-cos(light), -sin(light))), alpha) }
                scale(0.61f, 0.61f, Offset.Zero) {
                    drawPath(coin, shine(Coin(look.middle, lerp(look.middle, Ink, 0.22f)), towards + 0.5f), alpha)
                    // Fine lines from the middle out, like the ones that make real coins hard to copy.
                    for (k in 0 until 72) {
                        val a = k * PI.toFloat() / 36
                        drawLine(Ink.copy(alpha = 0.055f * alpha), Offset(0.45f * cos(a), 0.45f * sin(a)), Offset(0.93f * cos(a), 0.93f * sin(a)), 0.016f)
                    }
                }
            }
            if (letter) drawPath(tailFace, Brush.linearGradient(listOf(lerp(look.face, Color.White, 0.35f), look.face, look.edge), Offset(0.2f, 0.2f), Offset(0.95f, 0.95f)), alpha)
        }
    }
}

/** The edge of a coin that's standing [deep] above what it's on. */
fun DrawScope.coinSide(look: Coin, middle: Offset, radius: Float, deep: Float) {
    fun at(y: Float, r: Float, color: Color) = translate(middle.x, middle.y + y) { scale(r, r, Offset.Zero) { drawPath(coin, color) } }
    at(deep, radius * 1.09f, Ink)
    for (step in 8 downTo 0) at(deep * step / 8, radius, lerp(look.edge, Ink, 0.12f * (step % 2)))
}

/** A coin lying flat in a pile, seen from the side. [y] is the bottom of it. */
fun DrawScope.flatCoin(look: Coin, x: Float, y: Float, half: Float, tall: Float) {
    val oval = half * 0.34f
    drawOval(Ink, Offset(x - half - 2.dp.toPx(), y - tall - oval - 2.dp.toPx()), Size(half * 2 + 4.dp.toPx(), oval * 2 + 4.dp.toPx()))
    drawRect(Ink, Offset(x - half - 2.dp.toPx(), y - tall), Size(half * 2 + 4.dp.toPx(), tall))
    drawOval(Ink, Offset(x - half - 2.dp.toPx(), y - oval - 2.dp.toPx()), Size(half * 2 + 4.dp.toPx(), oval * 2 + 4.dp.toPx()))
    val side = Brush.horizontalGradient(listOf(look.edge, look.face, lerp(look.face, Color.White, 0.4f), look.face, look.edge), x - half, x + half)
    drawOval(side, Offset(x - half, y - oval), Size(half * 2, oval * 2))
    drawRect(side, Offset(x - half, y - tall), Size(half * 2, tall))
    // The milled edge.
    for (k in -4..4) {
        val at = sin(k * 0.34f)
        val drop = oval * cos(k * 0.34f)
        drawLine(look.edge, Offset(x + half * at, y - tall + drop), Offset(x + half * at, y + drop), 1.3.dp.toPx())
    }
    drawOval(lerp(look.face, Color.White, 0.25f), Offset(x - half, y - tall - oval), Size(half * 2, oval * 2))
    drawOval(look.edge, Offset(x - half * 0.66f, y - tall - oval * 0.66f), Size(half * 1.32f, oval * 1.32f), style = Stroke(1.3.dp.toPx()))
    drawOval(look.middle, Offset(x - half * 0.6f, y - tall - oval * 0.6f), Size(half * 1.2f, oval * 1.2f))
}
