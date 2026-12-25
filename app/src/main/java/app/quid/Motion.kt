package app.quid

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/** Off when Android's "Remove animations" is on. Then everything simply appears where it belongs. */
object Motion {
    val reduced: Boolean get() = !ValueAnimator.areAnimatorsEnabled()
    val Swoop = CubicBezierEasing(0.35f, 0f, 0.12f, 1f)
}

/** Gives a little under the finger, and springs back. The same spring as in Sonus. */
class Press(val source: MutableInteractionSource, private val scale: () -> Float) {
    fun shrink() = Modifier.graphicsLayer { val s = scale(); scaleX = s; scaleY = s }
}

@Composable
fun rememberPress(depth: Float = 0.95f): Press {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val s = animateFloatAsState(if (down && !Motion.reduced) depth else 1f, spring(0.55f, 900f), label = "press")
    return remember(source) { Press(source) { s.value } }
}

/** Slides up into place whenever [key] changes. Later [order]s follow a moment behind. */
@Composable
fun Modifier.arrive(key: Any?, order: Int = 0): Modifier {
    val t = remember(key) { Animatable(if (Motion.reduced) 1f else 0f) }
    LaunchedEffect(key) {
        if (t.value == 1f) return@LaunchedEffect
        if (order > 0) delay(order * 40L)
        t.animateTo(1f, spring(0.7f, 420f))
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
        s.animateTo(1f, spring(0.28f, 600f))
    }
    return graphicsLayer { scaleX = s.value; scaleY = s.value }
}

/** Shakes its head when [on] becomes true. */
@Composable
fun Modifier.shake(on: Boolean): Modifier {
    val x = remember { Animatable(0f) }
    LaunchedEffect(on) {
        if (!on || Motion.reduced) return@LaunchedEffect
        for (to in listOf(-1f, 0.8f, -0.55f, 0.3f, 0f)) x.animateTo(to, tween(55))
    }
    return graphicsLayer { translationX = x.value * 13.dp.toPx() }
}

/** Fills the space with [color]. A new one spreads over the old from the bottom corner, where Next was pressed. */
@Composable
fun Modifier.flood(color: Color): Modifier {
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
        drawCircle(above, hypot(size.width, size.height) * 1.02f * reach.value, Offset(size.width * 0.78f, size.height * 0.94f))
    }
}

val Gold = Color(0xFFFFD23F)
private val GoldEdge = Color(0xFFC4931B)
val Ink = Color(0xFF1A1512)
private val Cream = Color(0xFFFBF8F1)

/** The twelve-sided outline of the coin in the icon, one unit from the middle to each corner. */
private val coin = Path().apply {
    for (k in 0 until 12) {
        val a = (15 + 30 * k) * PI.toFloat() / 180f
        if (k == 0) moveTo(sin(a), -cos(a)) else lineTo(sin(a), -cos(a))
    }
    close()
}

/** A coin seen as it turns: [turn] 0 is face on, and a quarter turn is edge on. */
fun DrawScope.coin(middle: Offset, radius: Float, turn: Float = 0f, alpha: Float = 1f, outline: Boolean = false) {
    val face = cos(turn)
    val wide = abs(face).coerceAtLeast(0.06f)
    translate(middle.x, middle.y) {
        if (outline) scale(radius * 1.05f * wide + radius * 0.04f, radius * 1.09f, Offset.Zero) { drawPath(coin, Ink, alpha) }
        translate(sin(turn) * radius * 0.1f, 0f) { scale(radius * wide, radius, Offset.Zero) { drawPath(coin, GoldEdge, alpha) } }
        scale(radius * wide, radius, Offset.Zero) { drawPath(coin, Gold, alpha) }
        scale(radius * 0.62f * wide, radius * 0.62f, Offset.Zero) { drawPath(coin, Cream, alpha) }
    }
}

/** The edge of a coin that's standing [deep] above what it's on. */
fun DrawScope.coinSide(middle: Offset, radius: Float, deep: Float) {
    fun at(y: Float, r: Float, color: Color) = translate(middle.x, middle.y + y) { scale(r, r, Offset.Zero) { drawPath(coin, color) } }
    at(deep, radius * 1.09f, Ink)
    for (step in 8 downTo 0) at(deep * step / 8, radius, GoldEdge)
}

/** A handful of coins to throw. Hold one of these, and call [from] when there's something to celebrate. */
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
    val now = coins.handful
    if (now != null) {
        val t = remember(now) { Animatable(0f) }
        LaunchedEffect(now) { t.animateTo(1f, tween(1_300, easing = LinearEasing)) }
        Canvas(Modifier.fillMaxSize()) {
            val s = t.value * 1.3f
            if (t.value < 1f) for (c in now.coins) coin(
                Offset(now.at.x + c.vx * 330.dp.toPx() * s, now.at.y - c.vy * 780.dp.toPx() * s + 850.dp.toPx() * s * s),
                c.size.dp.toPx(), c.phase + c.spin * s, alpha = ((1f - t.value) * 5f).coerceAtMost(1f), outline = true,
            )
        }
    }
}
