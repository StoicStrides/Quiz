package app.quid

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import app.quid.core.Category
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay

/** Off when Android's "Remove animations" is on, or when it's chosen here. Then everything simply appears where it belongs. */
object Motion {
    var level = Moves.FULL
    val reduced: Boolean get() = level == Moves.OFF || !ValueAnimator.areAnimatorsEnabled()
    val calm: Boolean get() = level != Moves.FULL

    /** A spring that only bounces when Quid is lively. */
    fun <T> spring(damping: Float, stiffness: Float): SpringSpec<T> =
        androidx.compose.animation.core.spring(if (calm) 1f else damping, if (reduced) 100_000f else if (calm) stiffness * 0.7f else stiffness)

    val Swoop = CubicBezierEasing(0.35f, 0f, 0.12f, 1f)
}

/** Gives a little under the finger, and springs back. The same spring as in Sonus. */
class Press(val source: MutableInteractionSource, private val scale: () -> Float) {
    fun shrink() = Modifier.graphicsLayer { val s = scale(); scaleX = s; scaleY = s }

    /** From 0, standing up, to 1 when it's pressed right in or is being held [down]. */
    @Composable
    fun sink(down: Boolean): State<Float> {
        val pressed by source.collectIsPressedAsState()
        return animateFloatAsState(if (down || pressed) 1f else 0f, Motion.spring(0.5f, 1_400f), label = "sink")
    }
}

@Composable
fun rememberPress(depth: Float = 0.95f): Press {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val s = animateFloatAsState(if (down && !Motion.reduced) depth else 1f, Motion.spring(0.55f, 900f), label = "press")
    return remember(source) { Press(source) { s.value } }
}

/** Slides up into place whenever [key] changes. Later [order]s follow a moment behind. */
@Composable
fun Modifier.arrive(key: Any?, order: Int = 0): Modifier {
    val t = remember(key) { Animatable(if (Motion.reduced) 1f else 0f) }
    LaunchedEffect(key) {
        if (t.value == 1f) return@LaunchedEffect
        if (order > 0) delay(order * 40L)
        t.animateTo(1f, Motion.spring(0.7f, 420f))
    }
    return graphicsLayer {
        compositingStrategy = CompositingStrategy.ModulateAlpha
        alpha = t.value.coerceIn(0f, 1f)
        translationY = (1f - t.value) * 26.dp.toPx()
    }
}

/** Swells for a moment when [on] becomes true. */
@Composable
fun Modifier.pop(on: Boolean): Modifier {
    val s = remember { Animatable(1f) }
    LaunchedEffect(on) {
        if (!on || Motion.reduced) return@LaunchedEffect
        s.snapTo(0.94f)
        s.animateTo(1f, Motion.spring(0.28f, 600f))
    }
    return graphicsLayer { scaleX = s.value; scaleY = s.value }
}

/** A streak of light runs across when [on] becomes true. */
@Composable
fun Modifier.glint(on: Boolean): Modifier {
    val t = remember { Animatable(1f) }
    LaunchedEffect(on) {
        if (!on || Motion.reduced) return@LaunchedEffect
        t.snapTo(0f)
        t.animateTo(1f, tween(620, delayMillis = 60, easing = Motion.Swoop))
    }
    return drawWithContent {
        drawContent()
        if (t.value < 1f) {
            val x = size.width * (t.value * 1.7f - 0.35f)
            val wide = size.height * 1.1f
            drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.8f), Color.Transparent), Offset(x - wide / 2, 0f), Offset(x + wide / 2, size.height * 0.5f)))
        }
    }
}

/** Shakes its head when [on] becomes true. */
@Composable
fun Modifier.shake(on: Boolean): Modifier {
    val x = remember { Animatable(0f) }
    LaunchedEffect(on) {
        if (!on || Motion.reduced) return@LaunchedEffect
        if (Motion.calm) return@LaunchedEffect
        for (to in listOf(-1f, 0.8f, -0.55f, 0.3f, 0f)) x.animateTo(to, tween(55))
    }
    return graphicsLayer { translationX = x.value * 13.dp.toPx() }
}

/** Fills the space with [color]. A new one spreads over the old from the corner where Next was pressed, or from the [middle] where the buzzer is. */
@Composable
fun Modifier.flood(color: Color, middle: Boolean = false): Modifier {
    var below by remember { mutableStateOf(color) }
    var above by remember { mutableStateOf(color) }
    val reach = remember { Animatable(1f) }
    LaunchedEffect(color) {
        if (color == above) return@LaunchedEffect
        below = above
        reach.snapTo(0f)
        above = color
        reach.animateTo(1f, tween(560, easing = Motion.Swoop))
        below = color
    }
    return drawBehind {
        drawRect(below)
        drawCircle(above, hypot(size.width, size.height) * 1.02f * reach.value, Offset(size.width * if (middle) 0.5f else 0.78f, size.height * if (middle) 0.86f else 0.94f))
    }
}

private val star = Path().apply {
    for (k in 0 until 10) {
        val a = k * PI.toFloat() / 5f
        val r = if (k % 2 == 0) 1f else 0.46f
        if (k == 0) moveTo(r * sin(a), -r * cos(a)) else lineTo(r * sin(a), -r * cos(a))
    }
    close()
}

/** A handful of coins, or whatever this phone throws. Hold one of these, and call [from] when there's something to celebrate. */
class Coins {
    class One(val vx: Float, val vy: Float, val size: Float, val spin: Float, val phase: Float)
    class Handful(val at: Offset, val coins: List<One>)

    var handful by mutableStateOf<Handful?>(null)
        private set

    fun from(at: Offset, count: Int = 16) {
        if (Motion.reduced || count <= 0) return
        handful = Handful(at, List(count) {
            One(Random.nextFloat() * 2 - 1, 0.55f + Random.nextFloat() * 0.45f, 8f + Random.nextFloat() * 8f, 7f + Random.nextFloat() * 9f, Random.nextFloat() * 6f)
        })
    }
}

/** Draws the coins over [content] as they fly up, turn and fall. */
@Composable
fun CoinShower(coins: Coins, content: @Composable () -> Unit) = Box {
    content()
    val tone = LocalTone.current
    val look = tone.coin()
    val now = coins.handful
    if (now != null && tone.style.shower != Shower.NONE) {
        val t = remember(now) { Animatable(0f) }
        LaunchedEffect(now) { t.animateTo(1f, tween(1_300, easing = LinearEasing)) }
        Canvas(Modifier.fillMaxSize()) {
            val s = t.value * 1.3f
            if (t.value < 1f) now.coins.forEachIndexed { i, c ->
                val at = Offset(now.at.x + c.vx * 330.dp.toPx() * s, now.at.y - c.vy * 780.dp.toPx() * s + 850.dp.toPx() * s * s)
                val turn = c.phase + c.spin * s
                val fade = ((1f - t.value) * 5f).coerceAtMost(1f)
                val size = c.size.dp.toPx()
                when (tone.style.shower) {
                    Shower.CONFETTI -> translate(at.x, at.y) {
                        rotate(turn * 57f, Offset.Zero) {
                            val flat = size * 0.9f * abs(cos(turn * 1.7f)).coerceAtLeast(0.15f)
                            drawRect(tone.color(Category.entries[i % 10]), Offset(-size, -flat / 2), Size(size * 2, flat), fade)
                        }
                    }
                    Shower.STARS -> translate(at.x, at.y) {
                        rotate(turn * 40f, Offset.Zero) {
                            scale(size * 1.35f, size * 1.35f, Offset.Zero) { drawPath(star, Ink, fade) }
                            scale(size * 1.1f, size * 1.1f, Offset.Zero) { drawPath(star, look.face, fade) }
                        }
                    }
                    else -> coin(look, at, size, turn, fade, outline = true)
                }
            }
        }
    }
}
