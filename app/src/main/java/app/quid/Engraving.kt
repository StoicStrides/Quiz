package app.quid

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.quid.core.Category
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private const val TAU = 2 * PI.toFloat()

/** The moment that everything is drawn at when nothing is allowed to keep moving. */
const val STILL = 1.3f

/** Seconds that go by for the things that never stop, such as the globe. They stand still unless Quid is lively. */
@Composable
fun rememberDrift(on: Boolean = true): FloatState {
    val time = remember { mutableFloatStateOf(STILL) }
    val moving = on && !Motion.calm && !Motion.reduced
    LaunchedEffect(moving) {
        var last = 0L
        while (moving) withInfiniteAnimationFrameNanos {
            // Sixty times a second is smooth enough, even on a screen that can do more.
            if (it - last < 15_000_000) return@withInfiniteAnimationFrameNanos
            if (last != 0L) time.floatValue += ((it - last) / 1e9f).coerceAtMost(0.1f)
            last = it
        }
    }
    return time
}

/**
 * Which way the phone is leaning, from -1 to 1 each way, so that metal can catch the light. It comes from the
 * gravity sensor, which needs no permission, and goes no further than the drawing.
 */
object Tilt {
    var x by mutableFloatStateOf(0f)
        internal set
    var y by mutableFloatStateOf(0f)
        internal set

    /** Where the light comes from. */
    val light: Float get() = -2.2f + x * 1.5f + y * 0.5f

    @Composable
    fun Watch(on: Boolean) {
        val context = LocalContext.current
        if (on) DisposableEffect(Unit) {
            val sensors = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            val gravity = sensors?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    val (toX, toY) = event.values[0] / 9.81f to event.values[1] / 9.81f - 0.7f
                    // Shaky hands shouldn't make it redraw.
                    if (hypot(toX - x, toY - y) < 0.012f) return
                    x += (toX.coerceIn(-1f, 1f) - x) * 0.18f
                    y += (toY.coerceIn(-1f, 1f) - y) * 0.18f
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            }
            if (gravity != null) sensors.registerListener(listener, gravity, SensorManager.SENSOR_DELAY_UI)
            onDispose { sensors?.unregisterListener(listener); x = 0f; y = 0f }
        }
    }
}

/** The numbers behind one subject's pattern: how many petals, how many lines, how deep they swing, and how they twist. */
private class Plate(val petals: Int, val lines: Int, val swing: Float, val twist: Int, val inner: Int)

// No two are alike, as on real notes.
private val plates = listOf(
    Plate(8, 12, 0.20f, 1, 16), Plate(6, 14, 0.26f, 1, 12), Plate(5, 16, 0.24f, 2, 15), Plate(9, 10, 0.22f, 1, 18), Plate(7, 14, 0.28f, 1, 14),
    Plate(12, 9, 0.16f, 1, 24), Plate(4, 18, 0.24f, 1, 12), Plate(10, 10, 0.19f, 3, 20), Plate(11, 9, 0.21f, 1, 11), Plate(3, 20, 0.27f, 1, 9),
)

/** A ring woven out of closed waves, the way a banknote's rosettes are. */
private fun ring(middle: Offset, radius: Float, petals: Int, lines: Int, swing: Float, twist: Int): Path = Path().apply {
    val steps = petals * 24
    for (line in 0 until lines) {
        val shift = TAU * line / lines
        for (step in 0..steps) {
            val a = TAU * step / steps
            val r = radius * (1f + swing * sin(petals * a + shift) + swing * 0.35f * cos(petals * 2 * a * twist - shift))
            val x = middle.x + r * cos(a)
            val y = middle.y + r * sin(a)
            if (step == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
}

/** A band of waves that close up and open out again, right across [size]. */
private fun waves(size: Size, y: Float, tall: Float, lines: Int, bends: Float, phase: Float): Path = Path().apply {
    val step = size.width / 48
    for (line in 0 until lines) {
        val part = line / (lines - 1f) * 2 - 1
        var x = -step
        while (x <= size.width + step) {
            val a = x / size.width * TAU * bends + phase
            val at = y + tall * (part * (0.62f + 0.38f * sin(a * 0.5f)) + 0.42f * sin(a + part * 1.7f))
            if (x < 0) moveTo(x, at) else lineTo(x, at)
            x += step
        }
    }
}

/** What's printed behind everything: fine lines in two inks, turning so slowly that you may not notice. */
@Composable
fun BoxScope.Engraving(category: Category, ground: Color, inks: Inks, drift: FloatState, at: () -> Offset) {
    val tone = LocalTone.current
    val plate = plates[category.ordinal]
    val near = lerp(ground, if (tone.dark) inks.light else inks.deep, if (tone.dark) 0.30f else 0.26f)
    val far = lerp(ground, inks.pop, if (tone.dark) 0.34f else 0.42f)
    when (tone.style.backdrop) {
        Backdrop.PLAIN -> {}
        Backdrop.ENGRAVED -> {
            Spacer(Modifier.matchParentSize().drawWithCache {
                val pen = Stroke(0.9.dp.toPx())
                val low = waves(size, size.height * 0.93f, size.height * 0.10f, 22, 1.5f, plate.petals * 0.7f)
                val high = waves(size, size.height * 0.05f, size.height * 0.06f, 14, 1.2f, plate.petals * 1.3f)
                val ink = Brush.horizontalGradient(listOf(near, far, near))
                onDrawBehind { drawPath(low, ink, 0.75f, pen); drawPath(high, ink, 0.6f, pen) }
            })
            for (outer in listOf(true, false)) Spacer(
                Modifier.matchParentSize().graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                    val spot = at()
                    translationX = spot.x - size.width / 2 + Tilt.x * (if (outer) 9f else -7f).dp.toPx()
                    translationY = spot.y - size.height / 2 - Tilt.y * (if (outer) 9f else -7f).dp.toPx()
                    rotationZ = drift.floatValue * if (outer) 1.6f else -2.4f
                }.drawWithCache {
                    val pen = Stroke(1.dp.toPx())
                    val r = minOf(size.width, size.height * 1.15f, 420.dp.toPx())
                    val path = if (outer) ring(Offset(size.width / 2, size.height / 2), r * 0.52f, plate.petals * 2, plate.lines, plate.swing * 0.55f, plate.twist)
                    else ring(Offset(size.width / 2, size.height / 2), r * 0.33f, plate.inner, plate.lines, plate.swing, plate.twist)
                    val ink = Brush.linearGradient(if (outer) listOf(near, far) else listOf(far, near))
                    onDrawBehind { drawPath(path, ink, style = pen) }
                },
            )
        }
        Backdrop.RAYS -> {
            val ray = lerp(ground, if (tone.dark) inks.light else Color.White, if (tone.dark) 0.09f else 0.30f)
            Canvas(Modifier.matchParentSize()) {
                val spot = at()
                val reach = hypot(size.width, size.height)
                val path = Path()
                for (k in 0 until 14) {
                    val a = TAU * k / 14 + drift.floatValue * 0.05f
                    path.moveTo(spot.x, spot.y)
                    path.lineTo(spot.x + reach * cos(a), spot.y + reach * sin(a))
                    path.lineTo(spot.x + reach * cos(a + TAU / 28), spot.y + reach * sin(a + TAU / 28))
                    path.close()
                }
                drawPath(path, ray)
            }
        }
        Backdrop.DOTS -> Canvas(Modifier.matchParentSize()) {
            val gap = 17.dp.toPx()
            val spot = at()
            var row = 0
            var y = 0f
            while (y < size.height + gap) {
                var x = if (row % 2 == 0) 0f else gap / 2
                while (x < size.width + gap) {
                    val d = hypot(x - spot.x, y - spot.y) / size.width
                    val r = gap * 0.34f * (0.35f + 0.65f * sin(d * 7f - drift.floatValue * 0.9f)).coerceIn(0f, 1f)
                    if (r > 0.6f) drawCircle(near, r, Offset(x, y), alpha = 0.8f)
                    x += gap
                }
                y += gap * 0.866f
                row++
            }
        }
    }
}

/** The paper that the other screens are printed on. */
@Composable
fun Paper(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val tone = LocalTone.current
    val coin = tone.coin()
    Box(modifier.fillMaxSize().drawBehind { drawRect(tone.back) }) {
        if (tone.style.backdrop != Backdrop.PLAIN) Spacer(Modifier.matchParentSize().drawWithCache {
            val pen = Stroke(0.9.dp.toPx())
            val thin = if (tone.dark) 0.20f else 0.24f
            val ink = Brush.linearGradient(
                listOf(tone.color(Category.GEOGRAPHY), coin.edge, tone.color(Category.MUSIC)).map { lerp(tone.back, if (tone.dark) it else lerp(it, Ink, 0.25f), thin) },
            )
            val top = ring(Offset(size.width * 0.93f, 70.dp.toPx()), 150.dp.toPx(), 13, 12, 0.2f, 1)
            val foot = waves(size, size.height * 0.95f, 90.dp.toPx(), 22, 1.4f, 2f)
            onDrawBehind { drawPath(top, ink, style = pen); drawPath(foot, ink, style = pen) }
        })
        content()
    }
}
