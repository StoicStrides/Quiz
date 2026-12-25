package app.quid

import android.os.SystemClock
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.Path
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.quid.core.Bonus
import app.quid.core.Category
import app.quid.core.Mini
import app.quid.core.Reply
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Each mini-game borrows the colours and the engraving of a subject. */
private val Mini.like: Category get() = when (this) {
    Mini.SAFE -> Category.SCIENCE; Mini.CLOCK -> Category.HISTORY; Mini.GRAB -> Category.NATURE; Mini.TUNE -> Category.MUSIC; Mini.COUNT -> Category.GEOGRAPHY; Mini.FIRST -> Category.ARTS
}

/** A banknote with nothing printed on it yet. */
@Composable
private fun Note(mini: Mini, content: @Composable ColumnScope.() -> Unit) {
    val tone = LocalTone.current
    val color = tone.color(mini.like)
    val ground = tone.ground(color)
    val view = LocalView.current
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    val window = LocalWindowInfo.current.containerSize
    val middle = Offset(window.width * 0.5f, window.height * 0.45f)
    Box(Modifier.fillMaxSize().flood(ground)) {
        Engraving(mini.like, ground, tone.inks(mini.like, color), rememberDrift()) { middle }
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp, vertical = 12.dp), content = content)
    }
}

/** How to play, then the game, then waiting for everyone else once this player's mark has been [sent]. */
@Composable
fun MiniScreen(bonus: Bonus, sent: Int?, waiting: String?, skipIntro: Boolean = false, onMark: (Int) -> Unit) {
    var count by remember(bonus) { mutableIntStateOf(if (skipIntro) 0 else 4) }
    val send by rememberUpdatedState(onMark)
    LaunchedEffect(bonus) {
        if (skipIntro) return@LaunchedEffect
        Feel.begin()
        delay(Mini.INTRO_MS - 3_000)
        for (n in 3 downTo 1) { count = n; Feel.countdown(n); delay(1_000) }
        count = 0
        Feel.sweep()
    }
    Note(bonus.mini) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text(bonus.mini.title, Modifier.weight(1f).semantics { heading() }, fontSize = 20.sp, fontWeight = FontWeight.W900)
            Text("Bonus round", softWrap = false, fontWeight = FontWeight.W700)
        }
        when {
            sent != null -> Done(bonus, sent, waiting)
            count > 0 -> Intro(bonus.mini, count.takeIf { it < 4 })
            else -> Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                when (bonus.mini) {
                    Mini.SAFE -> Safe(bonus, send)
                    Mini.CLOCK -> Clock(bonus, send)
                    Mini.GRAB -> Grab(bonus, send)
                    Mini.TUNE -> Tune(bonus, send)
                    Mini.COUNT -> Count(bonus, send)
                    Mini.FIRST -> First(bonus, send)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Intro(mini: Mini, count: Int?) {
    val look = LocalTone.current.coin()
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), Arrangement.Center) {
        Text(mini.title, Modifier.arrive(mini).clearAndSetSemantics { }, fontSize = 50.sp, lineHeight = 52.sp, fontWeight = FontWeight.W900, letterSpacing = (-1).sp)
        Text(mini.how, Modifier.padding(top = 14.dp).arrive(mini, 1), fontSize = 22.sp, lineHeight = 29.sp, fontWeight = FontWeight.W700)
        if (mini == Mini.GRAB) Row(Modifier.fillMaxWidth().padding(top = 24.dp).arrive(mini, 1), Arrangement.spacedBy(28.dp), Alignment.CenterVertically) {
            for (real in listOf(true, false)) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(58.dp)) { counterfeit(if (real) look else fake(look), center, size.width * 0.46f, crack = !real) }
                Text(if (real) "Real" else "Fake", fontSize = 20.sp, fontWeight = FontWeight.W800)
            }
        }
        Box(Modifier.fillMaxWidth().padding(top = 34.dp).arrive(mini, 2), Alignment.Center) {
            val turn = remember { Animatable(0f) }
            LaunchedEffect(count) { if (count != null && !Motion.reduced) { turn.snapTo(2 * PI.toFloat()); turn.animateTo(0f, Motion.spring(0.7f, 60f)) } }
            Canvas(Modifier.size(150.dp)) { coin(look, center, size.width * 0.44f, turn.value, outline = true) }
            Text(count?.toString() ?: "Ready?", Modifier.semantics { liveRegion = LiveRegionMode.Assertive }, color = Ink, fontSize = if (count == null) 25.sp else 58.sp, fontWeight = FontWeight.W900)
        }
    }
}

@Composable
private fun ColumnScope.Done(bonus: Bonus, mark: Int, waiting: String?) {
    val look = LocalTone.current.coin()
    Column(Modifier.weight(1f).fillMaxWidth(), Arrangement.Center, Alignment.CenterHorizontally) {
        Box(Modifier.arrive(mark), Alignment.Center) { Canvas(Modifier.size(120.dp)) { coin(look, center, size.width * 0.44f, outline = true, letter = true) } }
        Text(bonus.say(mark), Modifier.padding(top = 18.dp).arrive(mark, 1).semantics { liveRegion = LiveRegionMode.Polite }, fontSize = 38.sp, lineHeight = 42.sp, fontWeight = FontWeight.W900, textAlign = TextAlign.Center)
        if (waiting != null) Text(waiting, Modifier.padding(top = 10.dp), fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.W700, textAlign = TextAlign.Center)
    }
}

/** How long it's been, in milliseconds, for as long as this is on the screen. Calls [onOver] once, after [limit]. */
@Composable
private fun rememberTime(key: Any, limit: Int, onOver: () -> Unit): () -> Int {
    var now by remember(key) { mutableIntStateOf(0) }
    val over by rememberUpdatedState(onOver)
    LaunchedEffect(key) {
        // The screen's clock, which is the same one that touches are timed by.
        val from = withFrameMillis { it }
        while (isActive && now < limit) now = withFrameMillis { (it - from).toInt() }
        over()
    }
    return { now }
}

// --- Safe cracker ---

@Composable
private fun ColumnScope.Safe(bonus: Bonus, onMark: (Int) -> Unit) {
    val tone = LocalTone.current
    val look = tone.coin()
    val ink = tone.ink
    val numbers = remember(bonus) { bonus.numbers }
    var at by remember(bonus) { mutableFloatStateOf(0f) }
    var found by remember(bonus) { mutableIntStateOf(0) }
    val jolt = remember { Animatable(0f) }
    val limit = bonus.mini.seconds * 1000
    val time = rememberTime(bonus, limit) { if (found < 3) onMark(found) }
    val number = Math.floorMod(at.roundToInt(), Bonus.DIAL)
    LaunchedEffect(number, found) {
        if (found > 2) return@LaunchedEffect
        if (number != numbers[found]) { if (at != 0f) Feel.dial(); return@LaunchedEffect }
        Feel.clunk()
        // Barely there, but something for anyone who can't feel it.
        jolt.snapTo(1f); jolt.animateTo(0f, tween(160))
        delay(450)
        found++
        if (found < 3) Feel.right(found)
    }
    // By itself, because finding the last one starts the one above again.
    LaunchedEffect(found == 3) { if (found == 3) { Feel.unlock(); val took = time(); delay(900); onMark(Mini.CRACKED - took) } }
    Row(Modifier.padding(top = 18.dp).clearAndSetSemantics { contentDescription = "$found of 3 numbers found" }, Arrangement.spacedBy(14.dp)) {
        for (k in 0..2) {
            val lit by animateFloatAsState(if (k < found) 1f else 0f, Motion.spring(0.5f, 200f), label = "lamp")
            Box(contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(62.dp)) { if (lit < 0.5f) drawCircle(ink.copy(alpha = 0.35f), size.width * 0.4f, style = Stroke(3.dp.toPx())) else coin(look, center, size.width * 0.44f * lit, (1 - lit) * 6f, outline = true) }
                if (k < found) Text("${numbers[k]}", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.W900)
            }
        }
    }
    Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
        Canvas(
            Modifier.widthIn(max = 420.dp).fillMaxWidth().aspectRatio(1f).pointerInput(bonus) {
                awaitEachGesture {
                    val first = awaitFirstDown()
                    val middle = Offset(size.width / 2f, size.height / 2f)
                    fun angle(p: Offset) = atan2(p.y - middle.y, p.x - middle.x)
                    var last = angle(first.position)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == first.id } ?: break
                        if (!change.pressed) break
                        val now = angle(change.position)
                        var by = now - last
                        if (by > PI) by -= 2 * PI.toFloat() else if (by < -PI) by += 2 * PI.toFloat()
                        last = now
                        // Slower than your finger, so that single numbers can be felt.
                        at -= by / (2 * PI.toFloat()) * Bonus.DIAL * 0.7f
                        change.consume()
                    }
                }
            }.semantics { contentDescription = "The dial, at $number" },
        ) {
            val r = size.minDimension / 2 * 0.96f
            drawCircle(ink, r)
            drawCircle(Brush.radialGradient(listOf(lerp(look.face, Color.White, 0.55f), look.face, look.edge), center - Offset(r * 0.3f, r * 0.4f), r * 1.7f), r * 0.97f)
            drawCircle(ink, r * 0.90f)
            rotate(-at / Bonus.DIAL * 360f + jolt.value * 2.4f) {
                for (k in 0 until Bonus.DIAL) {
                    val a = k * 2 * PI.toFloat() / Bonus.DIAL - PI.toFloat() / 2
                    val long = if (k % 5 == 0) 0.12f else 0.06f
                    drawLine(if (k == 0) look.face else tone.back, center + Offset(cos(a), sin(a)) * (r * 0.86f), center + Offset(cos(a), sin(a)) * (r * (0.86f - long)), if (k % 5 == 0) 4.dp.toPx() else 2.dp.toPx(), StrokeCap.Round)
                }
                coin(look, center, r * 0.6f, outline = true)
                for (k in 0..2) { val a = k * 2 * PI.toFloat() / 3 - PI.toFloat() / 2; drawLine(ink, center, center + Offset(cos(a), sin(a)) * (r * 0.42f), 15.dp.toPx(), StrokeCap.Round); drawLine(look.face, center, center + Offset(cos(a), sin(a)) * (r * 0.42f), 9.dp.toPx(), StrokeCap.Round) }
            }
            val tip = Offset(center.x, center.y - r * 0.78f)
            drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(tip.x, tip.y); lineTo(tip.x - 11.dp.toPx(), tip.y - r * 0.17f); lineTo(tip.x + 11.dp.toPx(), tip.y - r * 0.17f); close() }, Color(0xFFE8452C))
        }
    }
    Text("$number", Modifier.clearAndSetSemantics { }, fontSize = 44.sp, fontWeight = FontWeight.W900)
    TimeLeft((limit - time()).toLong().coerceAtLeast(0), limit.toLong(), ink, bonus)
}

// --- Stop the clock ---

@Composable
private fun ColumnScope.Clock(bonus: Bonus, onMark: (Int) -> Unit) {
    val look = LocalTone.current.coin()
    var stopped by remember(bonus) { mutableStateOf<Int?>(null) }
    val time = rememberTime(bonus, bonus.target + 9_000) { if (stopped == null) onMark(Mini.NONE) }
    val from = remember(bonus) { mutableLongStateOf(0L) }
    LaunchedEffect(bonus) { withFrameMillis { from.longValue = it } }
    LaunchedEffect(stopped) { stopped?.let { delay(1_300); onMark(-abs(it - bonus.target)) } }
    val shown = stopped ?: time()
    val fade = if (stopped != null) 1f else ((2_600 - shown) / 700f).coerceIn(0f, 1f)
    Text("Stop at ${bonus.target / 1000} seconds", Modifier.padding(top = 26.dp), fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.W900, textAlign = TextAlign.Center)
    Box(Modifier.weight(1f), Alignment.Center) {
        Text("%.2f".format(shown / 1000f), Modifier.graphicsLayer { alpha = fade }.clearAndSetSemantics { }, fontSize = 96.sp, fontWeight = FontWeight.W900, letterSpacing = (-3).sp, softWrap = false)
        if (fade < 1f) Text("?", Modifier.graphicsLayer { alpha = 1 - fade }, fontSize = 120.sp, fontWeight = FontWeight.W900)
    }
    Push(look, "Stop", stopped != null) { at -> if (stopped == null && from.longValue > 0) { Feel.press(); stopped = (at - from.longValue).toInt() } }
}

/** A big coin to press. It counts from when it's touched, not from when the finger lifts. */
@Composable
private fun Push(look: Coin, text: String, down: Boolean, onPush: (Long) -> Unit) {
    val push by rememberUpdatedState(onPush)
    val sink by animateFloatAsState(if (down) 1f else 0f, Motion.spring(0.5f, 1_600f), label = "sink")
    Box(
        Modifier.padding(bottom = 26.dp).size(200.dp).pointerInput(Unit) { awaitEachGesture { awaitFirstDown().let { it.consume(); push(it.uptimeMillis) } } }
            .semantics { role = Role.Button; contentDescription = text; onClick { push(SystemClock.uptimeMillis()); true } },
        Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.width * 0.44f
            val deep = 13.dp.toPx()
            val top = Offset(center.x, center.y - deep / 2 + deep * sink)
            coin(look, top, r, outline = true); coinSide(look, top, r, deep * (1 - sink)); coin(look, top, r)
        }
        Text(text, Modifier.graphicsLayer { translationY = (-6.5f + 13f * sink).dp.toPx() }.clearAndSetSemantics { }, color = Ink, fontSize = 34.sp, fontWeight = FontWeight.W900)
    }
}

// --- Coin grab ---

/** For no medal. */
private val Dull = Coin(Color(0xFFB9B4AC), Color(0xFF6E6962), Color(0xFF8F8A82))

/** The wrong way round: gold in the middle and silver on the outside. */
private fun fake(look: Coin) = Coin(lerp(look.middle, Color(0xFF9A9A94), 0.25f), lerp(look.middle, Color.Black, 0.5f), look.face)

@Composable
private fun ColumnScope.Grab(bonus: Bonus, onMark: (Int) -> Unit) {
    val tone = LocalTone.current
    val look = tone.coin()
    val fake = remember(look) { fake(look) }
    val pops = remember(bonus) { bonus.pops }
    val taken = remember(bonus) { mutableStateListOf<Int>() }
    val when_ = remember(bonus) { HashMap<Int, Int>() }
    var score by remember(bonus) { mutableIntStateOf(0) }
    val limit = pops.last().at + pops.last().stays
    val time = rememberTime(bonus, limit) { onMark(score.coerceAtLeast(0)) }
    Text("$score", Modifier.padding(top = 8.dp).pop(taken.size % 2 == 1), fontSize = 64.sp, lineHeight = 68.sp, fontWeight = FontWeight.W900)
    Canvas(
        Modifier.weight(1f).fillMaxWidth().padding(vertical = 10.dp).pointerInput(bonus) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val x = (down.position.x / size.width * ACROSS).toInt().coerceIn(0, ACROSS - 1)
                val y = (down.position.y / size.height * (Bonus.CELLS / ACROSS)).toInt().coerceIn(0, Bonus.CELLS / ACROSS - 1)
                val now = time()
                val hit = pops.indices.firstOrNull { i -> pops[i].cell == y * ACROSS + x && now in pops[i].at..pops[i].at + pops[i].stays && i !in taken } ?: return@awaitEachGesture
                taken += hit
                when_[hit] = now
                if (pops[hit].real(now)) { score++; Feel.clink() } else { score -= 2; Feel.fake() }
            }
        }.semantics { contentDescription = "Coins popping up" },
    ) {
        val now = time()
        val cell = Size(size.width / ACROSS, size.height / (Bonus.CELLS / ACROSS))
        val r = minOf(cell.width, cell.height) * 0.44f
        for (c in 0 until Bonus.CELLS) {
            val middle = Offset((c % ACROSS + 0.5f) * cell.width, (c / ACROSS + 0.5f) * cell.height)
            drawOval(tone.ink.copy(alpha = 0.16f), middle - Offset(r * 0.8f, -r * 0.55f), Size(r * 1.6f, r * 0.45f))
        }
        for ((i, p) in pops.withIndex()) {
            if (now < p.at) break
            val got = when_[i]
            if (now > p.at + p.stays + (if (got != null) 400 else 0)) continue
            val middle = Offset((p.cell % ACROSS + 0.5f) * cell.width, (p.cell / ACROSS + 0.5f) * cell.height)
            if (got != null) {
                val t = (now - got) / 400f
                val real = p.real(got)
                if (t < 1f) coin(if (real) look else fake, middle - Offset(0f, t * r * if (real) 2.4f else -0.8f), r * (1 - t * 0.6f), t * 9f, 1 - t, outline = true)
            } else {
                val up = ((now - p.at) / 130f).coerceIn(0f, 1f)
                val away = ((p.at + p.stays - now) / 130f).coerceIn(0f, 1f)
                val s = minOf(up, away)
                // It spins as it turns, so that it can be seen happening.
                val turned = p.turns?.let { ((now - p.at - it) / 160f).coerceIn(-1f, 1f) } ?: 1f
                val spin = if (p.turns != null && turned > -1f && turned < 1f) (turned + 1) * PI.toFloat() / 2 else 0f
                val at = middle + Offset(0f, (1 - s) * r * 0.6f)
                counterfeit(if (p.real(now)) look else fake, at, r * (0.3f + 0.7f * s), (1 - up) * 3f + spin, s, crack = !p.real(now) && turned >= 1f && s > 0.6f)
            }
        }
    }
    TimeLeft((limit - time()).toLong().coerceAtLeast(0), limit.toLong(), tone.ink, bonus)
}

private const val ACROSS = 4

/** A coin, with a [crack] in it if it's a fake, so that it isn't only a matter of colour. */
private fun DrawScope.counterfeit(look: Coin, at: Offset, r: Float, turn: Float = 0f, alpha: Float = 1f, crack: Boolean) {
    coin(look, at, r, turn, alpha, outline = true)
    if (!crack) return
    val path = Path().apply { moveTo(at.x - r * 0.1f, at.y - r * 0.8f); lineTo(at.x + r * 0.12f, at.y - r * 0.3f); lineTo(at.x - r * 0.14f, at.y + r * 0.1f); lineTo(at.x + r * 0.05f, at.y + r * 0.5f) }
    drawPath(path, Ink, style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round))
}

// --- Copy the tune ---

@Composable
private fun ColumnScope.Tune(bonus: Bonus, onMark: (Int) -> Unit) {
    val tune = remember(bonus) { bonus.tune }
    var length by remember(bonus) { mutableIntStateOf(3) }
    var lit by remember(bonus) { mutableStateOf<Int?>(null) }
    var typed by remember(bonus) { mutableIntStateOf(-1) }
    var best by remember(bonus) { mutableIntStateOf(0) }
    var over by remember(bonus) { mutableStateOf(false) }
    var taps by remember(bonus) { mutableIntStateOf(0) }
    val limit = bonus.mini.seconds * 1000
    val time = rememberTime(bonus, limit) { if (!over) { over = true; onMark(best) } }
    LaunchedEffect(length) {
        typed = -1
        delay(700)
        for (k in 0 until length) {
            lit = tune[k]; Feel.key(tune[k])
            delay(480L - length * 18)
            lit = null
            delay(110)
        }
        typed = 0
    }
    LaunchedEffect(taps) { if (taps > 0) { delay(210); lit = null } }
    LaunchedEffect(over) { if (over && time() < limit) { delay(900); onMark(best) } }
    Text(if (over) "That wasn’t it" else if (typed < 0) "Listen" else "Your turn", Modifier.padding(top = 20.dp).arrive((typed < 0) to over).semantics { liveRegion = LiveRegionMode.Polite }, fontSize = 38.sp, fontWeight = FontWeight.W900)
    Text("${typed.coerceAtLeast(0)} of $length", fontSize = 20.sp, fontWeight = FontWeight.W700)
    Column(Modifier.weight(1f), Arrangement.Center) {
        for (row in 0..1) Row {
            for (n in listOf(row * 2, row * 2 + 1)) {
                val on = lit == n
                val glow by animateFloatAsState(if (on) 1f else 0f, tween(if (on) 30 else 180), label = "glow")
                val color = seatColor(listOf(0, 1, 4, 3)[n])
                val tap by rememberUpdatedState {
                    if (typed >= 0 && !over) {
                        lit = n; taps++
                        if (tune[typed] == n) {
                            Feel.key(n)
                            typed++
                            if (typed == length) { best = length; typed = -1; if (length < tune.size) length++ else { over = true } }
                        } else { Feel.wrong(); over = true }
                    }
                }
                Canvas(
                    Modifier.padding(7.dp).weight(1f, fill = false).widthIn(max = 190.dp).fillMaxWidth().aspectRatio(1f)
                        .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume(); tap() } }
                        .semantics { role = Role.Button; contentDescription = listOf("Low", "Middle", "High", "Top")[n] + " note"; onClick { tap(); true } },
                ) {
                    val r = size.width * 0.43f
                    val deep = 12.dp.toPx()
                    val top = Offset(center.x, center.y - deep / 2 + deep * glow)
                    val c = Coin.of(lerp(color, Color.White, glow * 0.6f))
                    if (glow > 0f) drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.7f * glow), Color.Transparent), center, r * 1.35f), r * 1.35f)
                    coin(c, top, r, outline = true); coinSide(c, top, r, deep * (1 - glow)); coin(c, top, r)
                }
            }
        }
    }
    TimeLeft((limit - time()).toLong().coerceAtLeast(0), limit.toLong(), LocalTone.current.ink, bonus)
}

// --- Count the coins ---

@Composable
private fun ColumnScope.Count(bonus: Bonus, onMark: (Int) -> Unit) {
    val tone = LocalTone.current
    val look = tone.coin()
    val coins = remember(bonus) { bonus.coins }
    var sent by remember(bonus) { mutableStateOf(false) }
    val limit = bonus.mini.seconds * 1000
    val time = rememberTime(bonus, limit) { if (!sent) onMark(Mini.NONE) }
    val hidden = time() > LOOK_MS
    LaunchedEffect(hidden) { if (hidden) Feel.sweep() }
    if (!hidden) Canvas(Modifier.weight(1f).fillMaxWidth().padding(vertical = 14.dp).semantics { contentDescription = "Coins" }) {
        val r = 21.dp.toPx()
        coins.forEachIndexed { i, (x, y) -> coin(look, Offset(r + x * (size.width - 2 * r), r + y * (size.height - 2 * r)), r, i * 0.31f % 0.6f, outline = true) }
    } else {
        Column(Modifier.weight(1f), Arrangement.Center) { Text("How many were there?", fontSize = 40.sp, lineHeight = 44.sp, fontWeight = FontWeight.W900, textAlign = TextAlign.Center) }
        val color = tone.color(bonus.mini.like)
        Sliding(bonus, 5..45, null, null, Ticketing(tone.accent(color, true), tone.onAccent(color, true), tone.ticket(tone.ground(color))), !sent) { reply ->
            sent = true
            onMark(-abs((reply as Reply.Number).value - coins.size))
        }
        Box(Modifier.padding(top = 14.dp)) { TimeLeft((limit - time()).toLong().coerceAtLeast(0), limit.toLong() - LOOK_MS, tone.ink, bonus) }
    }
}

private const val LOOK_MS = 1_800

// --- Which comes first? ---

@Composable
private fun ColumnScope.First(bonus: Bonus, onMark: (Int) -> Unit) {
    val tone = LocalTone.current
    var at by remember(bonus) { mutableIntStateOf(0) }
    var right by remember(bonus) { mutableIntStateOf(0) }
    var chosen by remember(bonus) { mutableStateOf<Int?>(null) }
    var sent by remember(bonus) { mutableStateOf(false) }
    val limit = bonus.mini.seconds * 1000
    val time = rememberTime(bonus, limit) { if (!sent) { sent = true; onMark(right * 100 - limit / 1000) } }
    LaunchedEffect(chosen) {
        if (chosen == null) return@LaunchedEffect
        delay(650)
        if (sent) return@LaunchedEffect
        if (at == bonus.duels.lastIndex) { sent = true; onMark(right * 100 - time() / 1000) } else { at++; chosen = null }
    }
    val duel = bonus.duels[at]
    val color = tone.color(bonus.mini.like)
    val ink = Ticketing(tone.accent(color, true), tone.onAccent(color, true), tone.ticket(tone.ground(color)))
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), Arrangement.Center) {
        Text("${at + 1} of ${bonus.duels.size}", fontWeight = FontWeight.W700)
        Text(duel.text, Modifier.padding(top = 6.dp).arrive(at), fontSize = 23.sp, lineHeight = 28.sp, fontWeight = FontWeight.W700)
        Text("Which comes first?", Modifier.padding(top = 6.dp, bottom = 22.dp).arrive(at), fontSize = 36.sp, lineHeight = 40.sp, fontWeight = FontWeight.W900)
        for ((i, text) in listOf(duel.a, duel.b).withIndex()) Box(Modifier.padding(bottom = 12.dp).arrive(at, i + 1)) {
            val mark = if (chosen == null) Mark.OPEN else if (i == duel.first) Mark.RIGHT else if (chosen == i) Mark.WRONG else Mark.REST
            Option(i, text, ink, mark, chosen == null && !sent, false, false) {
                chosen = i
                if (i == duel.first) { right++; Feel.right(right) } else Feel.wrong()
            }
        }
    }
    TimeLeft((limit - time()).toLong().coerceAtLeast(0), limit.toLong(), tone.ink, bonus)
}

// --- How it went ---

/** One player's line in the results. */
data class Placing(val name: String, val seat: Int, val mark: Int?, val points: Int, val you: Boolean)

/** After a drum roll, everyone's results from last to first. For one player, a medal. */
@Composable
fun MiniResult(bonus: Bonus, places: List<Placing>, roll: Boolean, foot: @Composable ColumnScope.() -> Unit) {
    val tone = LocalTone.current
    val sorted = remember(places) { places.sortedByDescending { it.mark ?: Int.MIN_VALUE } }
    val coins = remember { Coins() }
    var shown by remember(bonus) { mutableStateOf(Motion.reduced) }
    LaunchedEffect(bonus) {
        if (roll) Feel.drumroll()
        delay(if (Motion.reduced) 0 else Feel.ROLL_MS)
        shown = true
        val mine = places.firstOrNull { it.you }?.points ?: 0
        if (mine > 0) { Feel.right(mine * 2); coins.from(Offset(520f, 900f), 8 * mine) }
    }
    CoinShower(coins) {
        Note(bonus.mini) {
            Text(bonus.mini.title, fontSize = 20.sp, fontWeight = FontWeight.W900)
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), Arrangement.Center) {
                val one = places.singleOrNull()
                if (one != null) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    val spin = remember { Animatable(0f) }
                    LaunchedEffect(shown) { if (!shown) while (true) { spin.snapTo(0f); spin.animateTo(2 * PI.toFloat(), tween(420, easing = androidx.compose.animation.core.LinearEasing)) } else spin.animateTo(0f, Motion.spring(0.5f, 90f)) }
                    val medal = when (one.points) { 3 -> Coin(Color(0xFFFFCB37), Color(0xFFB57A12)); 2 -> Coin(Color(0xFFCFD8E1), Color(0xFF75818F), Color(0xFFE9EDEE)); 1 -> Coin(Color(0xFFF09A66), Color(0xFF9C4C25)); else -> Dull }
                    Canvas(Modifier.size(190.dp)) { coin(if (shown) medal else tone.coin(), center, size.width * 0.44f, spin.value, outline = true, letter = true) }
                    Text(if (!shown) " " else listOf("No medal this time", "Bronze", "Silver", "Gold")[one.points], Modifier.padding(top = 16.dp).arrive(shown), fontSize = 46.sp, lineHeight = 50.sp, fontWeight = FontWeight.W900, textAlign = TextAlign.Center)
                    Text(if (!shown) " " else (one.mark?.let(bonus::say) ?: "") + if (one.points > 0) ". ${number(one.points, "bonus point")}" else "", fontSize = 22.sp, lineHeight = 27.sp, fontWeight = FontWeight.W700, textAlign = TextAlign.Center)
                } else sorted.forEachIndexed { i, p ->
                    val order = if (shown) sorted.size - i else 0
                    androidx.compose.material3.Surface(
                        Modifier.fillMaxWidth().padding(bottom = 10.dp).graphicsLayer { alpha = if (shown) 1f else 0.25f }.arrive(shown, order), shape = Corner,
                        color = if (shown && i == 0 && p.points > 0) tone.ink else tone.ticket(tone.ground(tone.color(bonus.mini.like))), contentColor = if (shown && i == 0 && p.points > 0) tone.back else tone.ink,
                    ) {
                        Row(Modifier.heightIn(min = 66.dp).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                            Canvas(Modifier.size(26.dp)) { if (shown) coin(Coin.of(seatColor(p.seat)), center, size.width * 0.44f, outline = true) }
                            Column(Modifier.weight(1f)) {
                                Text(if (!shown) " " else if (p.you) "You" else p.name, fontSize = 20.sp, fontWeight = FontWeight.W900)
                                Text(if (!shown) " " else p.mark?.let(bonus::say) ?: "Didn’t finish", fontSize = 16.sp, lineHeight = 20.sp)
                            }
                            if (shown && p.points > 0) Text("+${p.points}", fontSize = 30.sp, fontWeight = FontWeight.W900)
                        }
                    }
                }
            }
            foot()
        }
    }
}

/** [Mini.FIRST] by voice: Quid reads each pair, and lights up whichever it's on. */
@Composable
fun SpokenFirst(bonus: Bonus, at: Int, reading: Int?, chosen: Int?, voice: @Composable () -> Unit) = Note(bonus.mini) {
    val tone = LocalTone.current
    val color = tone.color(bonus.mini.like)
    val ink = Ticketing(tone.accent(color, true), tone.onAccent(color, true), tone.ticket(tone.ground(color)))
    val duel = bonus.duels[at.coerceIn(bonus.duels.indices)]
    Text("Bonus round", fontSize = 20.sp, fontWeight = FontWeight.W900)
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), Arrangement.Center) {
        Text("${at + 1} of ${bonus.duels.size}", fontWeight = FontWeight.W700)
        Text(duel.text, Modifier.padding(top = 6.dp).arrive(at), fontSize = 23.sp, lineHeight = 28.sp, fontWeight = FontWeight.W700)
        Text("Which comes first?", Modifier.padding(top = 6.dp, bottom = 22.dp).arrive(at), fontSize = 36.sp, lineHeight = 40.sp, fontWeight = FontWeight.W900)
        for ((i, text) in listOf(duel.a, duel.b).withIndex()) Box(Modifier.padding(bottom = 12.dp).arrive(at, i + 1)) {
            Option(i, text, ink, if (chosen == null) Mark.OPEN else if (i == duel.first) Mark.RIGHT else if (chosen == i) Mark.WRONG else Mark.REST, false, false, reading == i) {}
        }
    }
    voice()
}

/** A mini-game, as a small picture. */
@Composable
fun MiniPicture(mini: Mini, line: Color, fill: Color, modifier: Modifier) = Canvas(modifier) {
    val w = size.width
    val h = size.height
    val pen = 2.6.dp.toPx()
    val r = h * 0.44f
    when (mini) {
        Mini.SAFE -> { drawCircle(line, r, style = Stroke(pen)); for (k in 0..7) { val a = k * PI.toFloat() / 4; drawLine(line, center + Offset(cos(a), sin(a)) * (r * 0.62f), center + Offset(cos(a), sin(a)) * (r * 0.8f), pen, StrokeCap.Round) }; drawCircle(fill, r * 0.34f) }
        Mini.CLOCK -> { drawCircle(line, r, style = Stroke(pen)); drawLine(fill, center, center + Offset(0f, -r * 0.62f), pen * 1.3f, StrokeCap.Round); drawLine(fill, center, center + Offset(r * 0.45f, r * 0.2f), pen * 1.3f, StrokeCap.Round) }
        Mini.GRAB -> { for ((k, x) in listOf(0.2f, 0.5f, 0.8f).withIndex()) { val y = h * listOf(0.66f, 0.36f, 0.66f)[k]; drawCircle(if (k == 1) fill else line, h * 0.2f, Offset(w * x, y), style = if (k == 1) androidx.compose.ui.graphics.drawscope.Fill else Stroke(pen)) } }
        Mini.TUNE -> { drawLine(line, Offset(w * 0.4f, h * 0.78f), Offset(w * 0.4f, h * 0.16f), pen, StrokeCap.Round); drawLine(line, Offset(w * 0.68f, h * 0.68f), Offset(w * 0.68f, h * 0.08f), pen, StrokeCap.Round); drawLine(line, Offset(w * 0.4f, h * 0.16f), Offset(w * 0.68f, h * 0.08f), pen * 2f, StrokeCap.Round); drawCircle(fill, h * 0.14f, Offset(w * 0.32f, h * 0.8f)); drawCircle(fill, h * 0.14f, Offset(w * 0.6f, h * 0.7f)) }
        Mini.COUNT -> for ((k, p) in listOf(0.2f to 0.3f, 0.45f to 0.22f, 0.72f to 0.34f, 0.32f to 0.68f, 0.6f to 0.74f, 0.86f to 0.7f).withIndex()) drawCircle(if (k % 3 == 1) fill else line, h * 0.13f, Offset(w * p.first, h * p.second))
        Mini.FIRST -> { drawLine(fill, Offset(w * 0.22f, h * 0.84f), Offset(w * 0.22f, h * 0.2f), pen * 1.7f, StrokeCap.Round); drawLine(fill, Offset(w * 0.22f, h * 0.2f), Offset(w * 0.12f, h * 0.34f), pen * 1.5f, StrokeCap.Round); drawLine(line, Offset(w * 0.48f, h * 0.36f), Offset(w * 0.9f, h * 0.36f), pen * 1.7f, StrokeCap.Round); drawLine(line, Offset(w * 0.48f, h * 0.7f), Offset(w * 0.76f, h * 0.7f), pen * 1.7f, StrokeCap.Round) }
    }
}
