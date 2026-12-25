package app.quid

import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import app.quid.core.Category
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** The inks that one subject is printed in. */
@Immutable
data class Inks(val deep: Color, val mid: Color, val light: Color, val pop: Color)

private const val PI2 = 2 * PI.toFloat()

/** A subject's picture. It moves with [time], in seconds, and [size] should be square. */
@Composable
fun Emblem(category: Category, inks: Inks, time: FloatState, modifier: Modifier) = Canvas(modifier) { emblem(category, inks, time.floatValue) }

/**
 * The same picture as a watermark in the paper, for words to go over. It's darker than dark paper and lighter than light paper,
 * whatever colours are in it, so it can only make the words easier to read.
 */
fun DrawScope.watermark(category: Category, c: Inks, t: Float, side: Float, dark: Boolean) = drawIntoCanvas { canvas ->
    val w = if (dark) 0f else 255f
    // Strongest where the picture's darkest, so that its lines still show.
    val paint = Paint().apply {
        colorFilter = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(0f, 0f, 0f, 0f, w, 0f, 0f, 0f, 0f, w, 0f, 0f, 0f, 0f, w, -0.09f, -0.18f, -0.03f, 0.42f, 0f)))
    }
    canvas.saveLayer(Rect(-side * 0.2f, -side * 0.2f, side * 1.2f, side * 1.2f), paint)
    emblem(category, c, t, side)
    canvas.restore()
}

/** Each picture is drawn on a square of 200 by 200. */
fun DrawScope.emblem(category: Category, c: Inks, t: Float, side: Float = size.minDimension) = scale(side / 200f, Offset.Zero) {
    when (category) {
        Category.GEOGRAPHY -> globe(c, t)
        Category.HISTORY -> hourglass(c, t)
        Category.SCIENCE -> flask(c, t)
        Category.NATURE -> butterfly(c, t)
        Category.ARTS -> book(c, t)
        Category.MUSIC -> record(c, t)
        Category.SCREEN -> clapper(c, t)
        Category.SPORT -> ball(c, t)
        Category.FOOD -> teacup(c, t)
        Category.GENERAL -> bulb(c, t)
    }
}

private val outline = Stroke(6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
private val fine = Stroke(3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
private val hair = Stroke(1.6f, cap = StrokeCap.Round)

private fun path(build: Path.() -> Unit) = Path().apply(build)
private fun DrawScope.shape(p: Path, fill: Color, line: Color) { drawPath(p, fill); drawPath(p, line, style = outline) }
private fun box(x: Float, y: Float, w: Float, h: Float, r: Float) = path { addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(Offset(x, y), Size(w, h)), CornerRadius(r))) }

/** The shading of an engraving: slanting lines that keep to [inside]. */
private fun DrawScope.hatch(inside: Path, color: Color, from: Float, to: Float, gap: Float = 6f, alpha: Float = 0.35f) = clipPath(inside) {
    var x = from
    while (x < to) { drawLine(color, Offset(x, 0f), Offset(x - 60f, 200f), 1.8f, alpha = alpha); x += gap }
}

// --- Geography: a globe that turns ---

/** Whether each of 1,500 points spread evenly over the Earth is land. Made from Natural Earth's coastlines, which are in the public domain. */
private const val LAND =
    "02421300999f6fefff735bbfd894eee427e73b3979d9cacece7672b3939198a8e464662b21393988ca4c5e4272b295949ca0a46527292819494a4a025650b09295940424a121012828084142428212141080a4851400282045402a080050028a80541420a0250510a808c5404a0a0070108280141440a2850500288801440a222051410a88144040a2051010288084440a20201000800004000000010000000040800000000000800000000000000000000000012029696bcf7efef"
private val land: FloatArray = LAND.flatMapIndexed { i, hex -> (0..3).filter { hex.digitToInt(16) shr (3 - it) and 1 == 1 }.map { i * 4 + it } }
    .flatMap { n -> listOf(1 - 2 * (n + 0.5f) / 1500, ((n * 2.399963229728653) % (2 * PI)).toFloat() - PI.toFloat()) }.toFloatArray()

private fun DrawScope.globe(c: Inks, t: Float) {
    val r = 70f
    // The stand.
    drawLine(c.deep, Offset(100f, 172f), Offset(100f, 190f), 12f)
    drawLine(c.deep, Offset(66f, 190f), Offset(134f, 190f), 13f, StrokeCap.Round)
    drawLine(c.pop, Offset(68f, 190f), Offset(132f, 190f), 6f, StrokeCap.Round)
    rotate(23f, Offset(100f, 92f)) {
        drawArc(c.deep, -82f, 164f, false, Offset(16f, 8f), Size(168f, 168f), style = Stroke(13f, cap = StrokeCap.Round))
        drawArc(c.pop, -82f, 164f, false, Offset(16f, 8f), Size(168f, 168f), style = Stroke(6f, cap = StrokeCap.Round))
        val middle = Offset(100f, 92f)
        drawCircle(c.light, r, middle)
        for (k in 0 until 6) {
            val x = r * sin(PI2 * k / 12 + t * 0.35f)
            drawOval(c.mid, Offset(100f - abs(x), 92f - r), Size(abs(x) * 2, r * 2), alpha = 0.6f, style = hair)
        }
        for (k in -2..2) {
            val y = r * k / 3f
            val half = sqrt(r * r - y * y)
            drawLine(c.mid, Offset(100f - half, 92f + y), Offset(100f + half, 92f + y), 1.6f, alpha = 0.6f)
        }
        for (i in land.indices step 2) {
            val up = land[i]
            val around = land[i + 1] + t * 0.35f
            val out = sqrt(1 - up * up)
            val front = out * cos(around)
            if (front > 0.02f) drawCircle(c.deep, 1.7f + 2.6f * front, Offset(100f + r * out * sin(around), 92f - r * up))
        }
        drawCircle(c.deep, r, middle, style = outline)
    }
    drawArc(Color.White, 200f, 50f, false, Offset(43f, 35f), Size(114f, 114f), 0.6f, Stroke(6f, cap = StrokeCap.Round))
}

// --- History: an hourglass that turns over ---

private val glass = path {
    moveTo(56f, 34f); cubicTo(56f, 74f, 94f, 82f, 94f, 100f); cubicTo(94f, 118f, 56f, 126f, 56f, 166f)
    lineTo(144f, 166f); cubicTo(144f, 126f, 106f, 118f, 106f, 100f); cubicTo(106f, 82f, 144f, 74f, 144f, 34f); close()
}

private fun DrawScope.hourglass(c: Inks, t: Float) {
    val round = t / 11f
    val p = ((round - floor(round)) / 0.92f).coerceAtMost(1f)
    val over = ((round - floor(round) - 0.92f) / 0.08f).coerceIn(0f, 1f)
    rotate(180f * over * over * (3 - 2 * over), Offset(100f, 100f)) {
        drawPath(glass, Color.White, 0.55f)
        clipPath(glass) {
            val top = 50f + 48f * p.pow(1.4f)
            drawPath(path { moveTo(40f, top); quadraticTo(100f, top + 16f * (1 - p), 160f, top); lineTo(160f, 100f); lineTo(40f, 100f); close() }, c.pop)
            val pile = 166f - 58f * p.pow(0.7f)
            if (over == 0f) drawLine(c.pop, Offset(100f, 96f), Offset(100f, 166f), 4f)
            drawPath(path { moveTo(40f, 176f); lineTo(40f, 166f - 22f * p); quadraticTo(84f, pile + 4f, 100f, pile); quadraticTo(116f, pile + 4f, 160f, 166f - 22f * p); lineTo(160f, 176f); close() }, c.pop)
        }
        hatch(glass, c.deep, 130f, 200f)
        drawPath(glass, c.deep, style = outline)
        for (x in listOf(42f, 158f)) { drawLine(c.deep, Offset(x, 30f), Offset(x, 170f), 13f); drawLine(c.light, Offset(x, 30f), Offset(x, 170f), 5f) }
        for (y in listOf(16f, 164f)) { val plate = box(26f, y, 148f, 20f, 7f); shape(plate, c.light, c.deep); hatch(plate, c.deep, 100f, 260f) }
    }
    drawArc(Color.White, 150f, 60f, false, Offset(64f, 40f), Size(44f, 40f), 0.8f, fine)
}

// --- Science: a flask that's bubbling ---

private val vessel = path {
    moveTo(80f, 26f); lineTo(80f, 78f); lineTo(33f, 160f); quadraticTo(24f, 182f, 48f, 182f)
    lineTo(152f, 182f); quadraticTo(176f, 182f, 167f, 160f); lineTo(120f, 78f); lineTo(120f, 26f); close()
}

private fun DrawScope.flask(c: Inks, t: Float) {
    drawPath(vessel, Color.White, 0.55f)
    clipPath(vessel) {
        drawPath(path {
            moveTo(0f, 200f)
            for (x in 0..200 step 8) lineTo(x.toFloat(), 112f + 4f * sin(x * 0.07f + t * 2.6f))
            lineTo(200f, 200f); close()
        }, c.pop)
        for (k in 0 until 9) {
            val life = (t * (0.22f + 0.05f * (k % 4)) + k * 0.37f) % 1f
            val x = 60f + (k * 37f) % 84f + 5f * sin(t * 2 + k)
            drawCircle(Color.White, 4f + (k * 5) % 7, Offset(x, 184f - 72f * life), 0.75f * (1 - life * 0.4f))
        }
        for (k in 0 until 4) drawLine(c.deep, Offset(200f, 118f + k * 15f), Offset(141f + k * 8f, 118f + k * 15f), 3f)
    }
    hatch(vessel, c.deep, 158f, 250f)
    drawPath(vessel, c.deep, style = outline)
    shape(box(70f, 14f, 60f, 16f, 7f), c.light, c.deep)
    for (k in 0 until 3) {
        val life = (t * 0.33f + k / 3f) % 1f
        drawCircle(c.pop, 5f + k * 2f, Offset(100f + 13f * sin(life * 6 + k * 2), 12f - 0f + (1 - life) * 60f - 44f), alpha = (1 - life) * (if (life < 0.1f) life * 10 else 1f))
    }
    drawLine(Color.White, Offset(52f, 150f), Offset(72f, 114f), 6f, StrokeCap.Round, alpha = 0.7f)
}

// --- Nature: a butterfly that flutters now and then ---

private val upper = path { moveTo(4f, 0f); cubicTo(20f, -58f, 62f, -84f, 84f, -66f); cubicTo(98f, -52f, 86f, -8f, 54f, 6f); cubicTo(34f, 14f, 12f, 12f, 4f, 0f); close() }
private val lower = path { moveTo(4f, 6f); cubicTo(26f, 8f, 60f, 10f, 66f, 34f); cubicTo(70f, 60f, 44f, 78f, 30f, 62f); cubicTo(18f, 48f, 8f, 28f, 4f, 6f); close() }

private fun DrawScope.butterfly(c: Inks, t: Float) {
    val spell = (t % 4.2f)
    val open = if (spell < 1.6f) 0.62f + 0.38f * cos(spell * 15.7f) else 0.94f + 0.06f * cos((spell - 1.6f) * 2.4f)
    translate(100f, 108f + 3f * sin(t * 1.7f)) {
        rotate(8f + 3f * sin(t * 0.9f), Offset.Zero) {
            for (side in listOf(-1f, 1f)) scale(side * open.coerceAtLeast(0.12f), 1f, Offset.Zero) {
                shape(lower, c.pop, c.deep)
                hatch(lower, c.deep, 0f, 160f, 7f, 0.25f)
                shape(upper, c.light, c.deep)
                clipPath(upper) {
                    for (k in 0..5) { val a = -1.35f + k * 0.26f; drawLine(c.mid, Offset(4f, 0f), Offset(110f * cos(a), 110f * sin(a)), 3f) }
                    drawPath(upper, c.deep, style = Stroke(22f), alpha = 0.9f)
                    for (k in 0..4) { val a = -1.18f + k * 0.27f; drawCircle(c.light, 3.6f, Offset(93f * cos(a), 93f * sin(a) + 4f)) }
                }
                drawCircle(c.deep, 13f, Offset(50f, -32f)); drawCircle(c.pop, 8.5f, Offset(50f, -32f)); drawCircle(Color.White, 3f, Offset(47f, -35f))
                drawCircle(c.deep, 8f, Offset(42f, 42f)); drawCircle(c.light, 4.5f, Offset(42f, 42f))
            }
            for (side in listOf(-1f, 1f)) drawPath(path { moveTo(0f, -26f); quadraticTo(side * 6f, -62f, side * 24f, -76f) }, c.deep, style = fine)
            drawLine(c.deep, Offset(0f, -22f), Offset(0f, 46f), 13f, StrokeCap.Round)
            drawCircle(c.deep, 8.5f, Offset(0f, -27f))
            for (k in 0..3) drawLine(c.light, Offset(-4f, 6f + k * 9f), Offset(4f, 6f + k * 9f), 2.4f)
        }
    }
}

// --- Arts and books: a book that turns its own pages ---

private fun leaf(side: Float, lift: Float, wide: Float) = path {
    moveTo(100f, 62f); cubicTo(100f + side * 26f * wide, 40f - lift, 100f + side * 58f * wide, 42f - lift, 100f + side * 84f * wide, 54f - lift * 1.4f)
    lineTo(100f + side * 84f * wide, 154f - lift * 1.4f); cubicTo(100f + side * 58f * wide, 142f - lift, 100f + side * 26f * wide, 140f - lift, 100f, 162f); close()
}

private fun DrawScope.words(side: Float, lift: Float, wide: Float, c: Inks) {
    for (k in 0..5) {
        val y = 72f + k * 12f
        val to = if (k == 5) 44f else 70f
        drawPath(path {
            moveTo(100f + side * 12f * wide, y - 8f - lift * 0.5f)
            quadraticTo(100f + side * 40f * wide, y - 21f - lift, 100f + side * to * wide, y - 14f - lift * 1.2f)
        }, c.mid, style = Stroke(3.4f, cap = StrokeCap.Round))
    }
}

private fun DrawScope.book(c: Inks, t: Float) {
    val cover = path { moveTo(100f, 70f); lineTo(188f, 58f); lineTo(188f, 172f); lineTo(100f, 178f); lineTo(12f, 172f); lineTo(12f, 58f); close() }
    shape(cover, c.pop, c.deep)
    hatch(cover, c.deep, 0f, 270f, 7f, 0.25f)
    for (side in listOf(-1f, 1f)) { shape(leaf(side, 0f, 1f), Color.White, c.deep); words(side, 0f, 1f, c) }
    // A picture on the left-hand page.
    drawRoundRect(c.light, Offset(28f, 66f), Size(44f, 34f), CornerRadius(4f)); drawCircle(c.pop, 7f, Offset(60f, 77f))
    drawPath(path { moveTo(28f, 100f); lineTo(42f, 80f); lineTo(53f, 92f); lineTo(60f, 86f); lineTo(72f, 100f); close() }, c.deep, 0.7f)
    val p = ((t % 4f) / 1.3f)
    if (p < 1f) {
        val a = p * PI.toFloat()
        val side = if (cos(a) >= 0) 1f else -1f
        val page = leaf(side, 30f * sin(a), abs(cos(a)).coerceAtLeast(0.03f))
        shape(page, lerp(Color.White, c.light, 0.5f * sin(a)), c.deep)
        words(side, 30f * sin(a), abs(cos(a)), c)
    }
    drawLine(c.deep, Offset(100f, 62f), Offset(100f, 164f), 6f, StrokeCap.Round)
    drawPath(path { moveTo(112f, 158f); lineTo(112f, 194f); lineTo(119f, 186f); lineTo(126f, 194f); lineTo(126f, 156f); close() }, c.deep)
}

// --- Music: a record that plays ---

private fun DrawScope.record(c: Inks, t: Float) {
    val at = Offset(92f, 106f)
    drawCircle(c.deep, 84f, at)
    for (k in 0..8) drawCircle(c.light, 78f - k * 5.4f, at, 0.13f + 0.1f * (k % 3), hair)
    // The light stays where it is while the record goes round.
    for (a in listOf(-65f, 115f)) drawArc(Brush.sweepGradient(listOf(Color.Transparent, Color.White, Color.Transparent), at), a - 14f + 2f * sin(t * 5f), 28f, true, Offset(at.x - 80f, at.y - 80f), Size(160f, 160f), 0.22f)
    rotate(t * 105f, at) {
        drawCircle(c.pop, 31f, at)
        drawCircle(c.light, 31f, at, style = fine)
        drawArc(c.deep, 20f, 110f, false, Offset(at.x - 21f, at.y - 21f), Size(42f, 42f), style = Stroke(5f, cap = StrokeCap.Round))
        drawArc(c.light, 200f, 70f, false, Offset(at.x - 21f, at.y - 21f), Size(42f, 42f), style = Stroke(5f, cap = StrokeCap.Round))
    }
    drawCircle(c.deep, 5f, at)
    // The arm rides the grooves.
    rotate(1.4f * sin(t * 3.5f), Offset(176f, 26f)) {
        val arm = path { moveTo(176f, 26f); lineTo(180f, 92f); lineTo(146f, 128f) }
        drawPath(arm, c.deep, style = Stroke(14f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(arm, c.light, style = Stroke(6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        rotate(45f, Offset(142f, 132f)) { shape(box(131f, 121f, 22f, 26f, 5f), c.pop, c.deep) }
    }
    drawCircle(c.deep, 17f, Offset(176f, 26f)); drawCircle(c.light, 10f, Offset(176f, 26f)); drawCircle(c.deep, 3.5f, Offset(176f, 26f))
    for (k in 0..1) {
        val life = (t * 0.28f + k * 0.5f) % 1f
        val x = 26f + k * 22f + 9f * sin(life * 7 + k)
        val y = 40f - life * 44f
        val fade = (1 - life) * (life * 6).coerceAtMost(1f)
        drawOval(c.deep, Offset(x - 9f, y - 6f), Size(17f, 12f), fade)
        drawLine(c.deep, Offset(x + 6.5f, y), Offset(x + 6.5f, y - 30f), 4f, StrokeCap.Round, alpha = fade)
        drawLine(c.deep, Offset(x + 6.5f, y - 30f), Offset(x + 19f, y - 22f), 6f, StrokeCap.Round, alpha = fade)
    }
}

// --- Film and TV: a clapperboard ---

private fun DrawScope.stripes(bar: Path, y: Float, slant: Float, c: Inks) {
    drawPath(bar, c.light)
    clipPath(bar) { for (k in -1..6) drawPath(path { moveTo(12f + k * 32f, y); lineTo(28f + k * 32f, y); lineTo(28f + k * 32f + slant, y + 28f); lineTo(12f + k * 32f + slant, y + 28f); close() }, c.deep) }
    drawPath(bar, c.deep, style = outline)
}

private fun DrawScope.clapper(c: Inks, t: Float) {
    val slate = box(18f, 84f, 164f, 100f, 10f)
    shape(slate, c.deep, c.deep)
    hatch(slate, c.light, 20f, 260f, 9f, 0.10f)
    for ((y, w) in listOf(112f to 60f, 112f to -44f, 136f to 96f, 160f to 74f)) {
        val x = if (w < 0) 116f else 34f
        drawLine(c.light, Offset(x, y), Offset(x + abs(w), y), 5f, StrokeCap.Round, alpha = 0.85f)
    }
    drawPath(path { moveTo(142f, 134f); lineTo(168f, 149f); lineTo(142f, 164f); close() }, c.pop)
    stripes(box(18f, 66f, 164f, 24f, 5f), 64f, -14f, c)
    // Up, a pause, and snap.
    val beat = t % 3.6f
    val open = when { beat < 0.9f -> beat / 0.9f; beat < 2.4f -> 1f; beat < 2.52f -> 1f - (beat - 2.4f) / 0.12f; else -> 0.10f * sin((beat - 2.52f) * 22f).coerceAtLeast(0f) * (1 - (beat - 2.52f)) }
    rotate(-25f * open, Offset(28f, 64f)) { stripes(box(18f, 40f, 164f, 24f, 5f), 38f, 14f, c) }
    drawCircle(c.pop, 7f, Offset(30f, 66f)); drawCircle(c.deep, 7f, Offset(30f, 66f), style = fine)
    if (beat in 2.5f..2.9f) for (k in -2..2) {
        val a = -PI.toFloat() / 2 + k * 0.42f
        val from = 26f + (beat - 2.5f) * 60f
        drawLine(c.pop, Offset(150f + from * cos(a), 48f + from * sin(a)), Offset(150f + (from + 14f) * cos(a), 48f + (from + 14f) * sin(a)), 5f, StrokeCap.Round, alpha = 1 - (beat - 2.5f) / 0.4f)
    }
}

// --- Sport: a football, worked out in three dimensions ---

private class P3(val x: Float, val y: Float, val z: Float) {
    fun unit() = sqrt(x * x + y * y + z * z).let { P3(x / it, y / it, z / it) }
    fun mix(o: P3, by: Float) = P3(x + (o.x - x) * by, y + (o.y - y) * by, z + (o.z - z) * by)
    infix fun dot(o: P3) = x * o.x + y * o.y + z * o.z
}

private val points: List<P3> = run {
    val g = (1 + sqrt(5f)) / 2
    listOf(-1f, 1f).flatMap { a -> listOf(-g, g).flatMap { b -> listOf(P3(0f, a, b), P3(a, b, 0f), P3(b, 0f, a)) } }.map { it.unit() }
}
private fun near(i: Int) = points.indices.filter { it != i && points[i] dot points[it] > 0.4f }

/** The twelve black patches, each with its corners in order. */
private val patches: List<List<P3>> = points.indices.map { i ->
    val up = points[i]
    val first = points[near(i)[0]]
    val u = P3(first.x - up.x * (first dot up), first.y - up.y * (first dot up), first.z - up.z * (first dot up)).unit()
    val v = P3(up.y * u.z - up.z * u.y, up.z * u.x - up.x * u.z, up.x * u.y - up.y * u.x)
    near(i).sortedBy { kotlin.math.atan2(points[it] dot v, points[it] dot u) }.map { up.mix(points[it], 1 / 3f).unit() }
}
private val seams: List<Pair<P3, P3>> = points.indices.flatMap { i -> near(i).filter { it > i }.map { points[i].mix(points[it], 1 / 3f).unit() to points[i].mix(points[it], 2 / 3f).unit() } }

private fun DrawScope.ball(c: Inks, t: Float) {
    val hop = abs(sin(t * 1.9f))
    val r = 72f
    val cy = 112f - 22f * hop
    drawOval(c.deep, Offset(100f - 58f + 14f * hop, 184f), Size(116f - 28f * hop, 13f), 0.32f)
    val (sa, ca) = sin(t * 1.1f) to cos(t * 1.1f)
    fun turn(p: P3): P3 { val x = p.x * ca + p.z * sa; val z = -p.x * sa + p.z * ca; return P3(x * 0.94f - p.y * 0.342f, x * 0.342f + p.y * 0.94f, z) }
    fun at(p: P3): Offset { val k = if (p.z < 0) 1 / sqrt(p.x * p.x + p.y * p.y) else 1f; return Offset(100f + r * p.x * k, cy + r * p.y * k) }
    drawCircle(Color.White, r, Offset(100f, cy))
    drawCircle(Brush.radialGradient(listOf(Color.Transparent, Color.Transparent, c.mid), Offset(78f, cy - 26f), r * 1.75f), r, Offset(100f, cy))
    for ((from, to) in seams) {
        val a = turn(from); val b = turn(to)
        if (a.z > -0.05f || b.z > -0.05f) { val m = turn(from.mix(to, 0.5f).unit()); drawPath(path { val s = at(a); val e = at(b); val q = at(m); moveTo(s.x, s.y); quadraticTo(2 * q.x - (s.x + e.x) / 2, 2 * q.y - (s.y + e.y) / 2, e.x, e.y) }, c.deep, style = Stroke(3.6f, cap = StrokeCap.Round)) }
    }
    patches.forEachIndexed { i, patch ->
        if (turn(points[i]).z > -0.28f) drawPath(path { patch.forEachIndexed { k, p -> val q = at(turn(p)); if (k == 0) moveTo(q.x, q.y) else lineTo(q.x, q.y) }; close() }, if (i % 3 == 0) c.pop else c.deep)
    }
    drawCircle(c.deep, r, Offset(100f, cy), style = outline)
    drawArc(Color.White, 200f, 55f, false, Offset(100f - r + 12f, cy - r + 12f), Size(2 * r - 24f, 2 * r - 24f), 0.7f, Stroke(6f, cap = StrokeCap.Round))
}

// --- Food and drink: a cup of tea ---

private val cup = path { moveTo(34f, 82f); cubicTo(34f, 140f, 56f, 164f, 92f, 164f); cubicTo(128f, 164f, 150f, 140f, 150f, 82f); close() }

private fun DrawScope.teacup(c: Inks, t: Float) {
    drawOval(c.deep, Offset(8f, 150f), Size(168f, 40f)); drawOval(c.light, Offset(14f, 153f), Size(156f, 30f)); drawOval(c.mid, Offset(44f, 158f), Size(96f, 17f))
    drawArc(c.deep, -125f, 250f, false, Offset(124f, 88f), Size(50f, 50f), style = Stroke(20f)); drawArc(c.light, -125f, 250f, false, Offset(124f, 88f), Size(50f, 50f), style = Stroke(9f))
    shape(cup, Color.White, c.deep)
    clipPath(cup) {
        drawPath(path { moveTo(0f, 118f); for (x in 0..200 step 10) lineTo(x.toFloat(), 114f + 6f * sin(x * 0.157f)); lineTo(200f, 140f); for (x in 200 downTo 0 step 10) lineTo(x.toFloat(), 134f + 6f * sin(x * 0.157f)); close() }, c.pop)
        for (k in 0..6) drawCircle(c.deep, 3f, Offset(20f + k * 24f, 101f))
    }
    hatch(cup, c.deep, 128f, 220f)
    drawPath(cup, c.deep, style = outline)
    drawOval(Color.White, Offset(34f, 68f), Size(116f, 28f)); drawOval(Color(0xFF9A5B2C), Offset(43f, 73f), Size(98f, 19f))
    drawArc(Color(0xFFD79A5E), 190f, 70f, false, Offset(50f, 76f), Size(84f, 13f), style = fine)
    drawOval(c.deep, Offset(34f, 68f), Size(116f, 28f), style = outline)
    for (k in 0..2) {
        val rise = (t * 0.3f + k / 3f) % 1f
        drawPath(path {
            for (s in 0..14) {
                val y = 66f - s * 3.6f - rise * 14f
                val x = 66f + k * 26f + (3f + s * 0.45f) * sin(s * 0.5f - t * 2.4f + k * 2)
                if (s == 0) moveTo(x, y) else lineTo(x, y)
            }
        }, c.deep, alpha = 0.55f * sin(rise * PI.toFloat()), style = Stroke(6.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

// --- General: a bright idea ---

private val glow = path { moveTo(78f, 142f); cubicTo(78f, 120f, 48f, 110f, 48f, 74f); cubicTo(48f, 8f, 152f, 8f, 152f, 74f); cubicTo(152f, 110f, 122f, 120f, 122f, 142f); close() }

private fun DrawScope.bulb(c: Inks, t: Float) {
    val lit = 0.72f + 0.28f * sin(t * 2.3f)
    for (k in 0 until 9) {
        val a = -PI.toFloat() + k * PI.toFloat() / 8
        val long = if (k % 2 == 0) 15f else 9f
        drawLine(c.pop, Offset(100f + 68f * cos(a), 74f + 68f * sin(a)), Offset(100f + (68f + long * lit) * cos(a), 74f + (68f + long * lit) * sin(a)), 6f, StrokeCap.Round, alpha = lit)
    }
    drawPath(glow, lerp(Color.White, c.light, 0.4f))
    drawPath(glow, Brush.radialGradient(listOf(c.pop, Color.Transparent), Offset(100f, 72f), 62f), 0.75f * lit)
    hatch(glow, c.deep, 146f, 220f)
    // The filament is a question mark.
    val mark = path { moveTo(80f, 62f); cubicTo(80f, 34f, 122f, 36f, 120f, 62f); cubicTo(118f, 80f, 100f, 80f, 100f, 100f) }
    drawPath(mark, c.deep, style = Stroke(12f, cap = StrokeCap.Round)); drawCircle(c.deep, 7.5f, Offset(100f, 121f))
    drawPath(mark, lerp(c.pop, Color.White, 0.55f * lit), style = Stroke(5f, cap = StrokeCap.Round)); drawCircle(lerp(c.pop, Color.White, 0.55f * lit), 3.6f, Offset(100f, 121f))
    drawPath(glow, c.deep, style = outline)
    for (k in 0..2) shape(box(74f + k * 3f, 142f + k * 14f, 52f - k * 6f, 14f, 5f), if (k == 1) c.mid else c.light, c.deep)
    drawArc(c.deep, 0f, 180f, true, Offset(88f, 178f), Size(24f, 16f))
    drawArc(Color.White, 185f, 60f, false, Offset(60f, 34f), Size(80f, 80f), 0.85f, Stroke(6f, cap = StrokeCap.Round))
}
