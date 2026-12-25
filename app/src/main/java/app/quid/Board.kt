package app.quid

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.quid.core.Category
import app.quid.core.Form
import app.quid.core.Level
import app.quid.core.Reply

enum class Mark { OPEN, RIGHT, WRONG, REST }

/** A question as it stands, in any kind of game. */
data class Board(
    /** Changes with every new question, and brings it in with a sweep. */
    val key: Any,
    val category: Category,
    val level: Level,
    val text: String,
    val options: List<String>,
    val marks: List<Mark>,
    val place: String,
    val limitMs: Long?,
    val leftMs: Long?,
    /** Takes the place of the timer. */
    val headline: String? = null,
    /** A line under it that says what just happened. */
    val note: String? = null,
    /** Fills the screen with a player's colour instead of the subject's. */
    val wash: Color? = null,
    val canAnswer: Boolean = true,
    /** There are only seconds to answer, so the answers have to be in sight. */
    val hurry: Boolean = false,
    /** Whether the player holding this phone got it right, once that's known. */
    val mine: Boolean? = null,
    val form: Form = Form.CHOICE,
    val matches: List<String> = emptyList(),
    val claim: String? = null,
    val range: IntRange? = null,
    /** The answer to show once it's over: this player's, or the winner's. */
    val given: Reply? = null,
    val places: List<Int> = emptyList(),
    /** What was right, once it's over. */
    val answer: String? = null,
    /** Whether the answer is a number, for the right keyboard. */
    val number: Boolean = false,
    /** Which option is being read aloud. */
    val reading: Int? = null,
    /** Answers can be spoken, so there's no need for the keyboard until it's asked for. */
    val aloud: Boolean = false,
    /** How many points it's for. */
    val worth: Int = 1,
    /** How many this player has just got in a row. */
    val streak: Int = 1,
    /** How hurried the tune should be, from 0 to 1, or null for no tune. */
    val tune: Float? = null,
)

/** How hurried the tune should be with [left] of [limit] to go. */
fun hurry(left: Long?, limit: Long?): Float = if (left == null || limit == null) 0.12f else (1f - left / limit.toFloat()).coerceIn(0f, 1f)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BoardScreen(board: Board, onAnswer: (Reply) -> Unit, strip: @Composable ColumnScope.() -> Unit = {}, foot: @Composable ColumnScope.() -> Unit) {
    val tone = LocalTone.current
    val subject = board.wash ?: tone.color(board.category)
    val full = board.wash != null || tone.filled
    val coins = remember { Coins() }
    val spots = remember { arrayOfNulls<Offset>(8) }

    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    val scroll = remember(board.key) { ScrollState(0) }
    LaunchedEffect(board.key) { Feel.sweep() }
    LaunchedEffect(board.key, board.hurry) { if (board.hurry) scroll.animateScrollTo(scroll.maxValue) }
    LaunchedEffect(board.key, board.mine) {
        when (board.mine) {
            true -> { Feel.right(board.streak); (spots.getOrNull(board.marks.indexOf(Mark.RIGHT)) ?: spots[7])?.let { coins.from(it) } }
            false -> Feel.wrong()
            null -> {}
        }
    }

    val playing = board.tune != null
    LaunchedEffect(playing) { if (playing) Music.start() else Music.stop() }
    SideEffect { board.tune?.let { Music.hurry = it } }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val watch = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) Music.stop() }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch); Music.stop() }
    }

    val ground = if (board.wash != null) tone.wash(subject) else tone.ground(subject)
    val inks = tone.inks(board.category, subject)
    val drift = rememberDrift()
    val stage = remember { Stagehand() }
    val entrance = remember(board.key) { Animatable(if (Motion.reduced) 1f else 0f) }
    LaunchedEffect(board.key) { entrance.animateTo(1f, Motion.spring(0.5f, 130f)) }

    CoinShower(coins) {
        Box(
            Modifier.fillMaxSize().flood(ground, middle = board.wash != null).drawBehind {
                // Light from above, so that the colour isn't flat.
                drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = if (tone.dark) 0.05f else 0.20f), Color.Transparent, Color.Black.copy(alpha = if (tone.dark) 0.25f else 0.05f))))
            },
        ) {
            Engraving(board.category, ground, inks, drift) { stage.spot(size = null) }
            // The subject's picture takes whatever room there is between the question and the answers.
            Canvas(Modifier.matchParentSize()) {
                val spot = stage.spot(size)
                val (side, strong) = stage.side(this)
                val t = entrance.value
                // Lit from behind, so that dark ink still shows on a dark note.
                val glow = if (tone.dark) subject.copy(alpha = 0.42f * t) else Color.White.copy(alpha = 0.5f * t)
                drawCircle(Brush.radialGradient(listOf(glow, glow.copy(alpha = glow.alpha * 0.55f), Color.Transparent), spot, side * 0.62f), side * 0.62f, spot)
                translate(spot.x + Tilt.x * 14.dp.toPx() - side / 2, spot.y - Tilt.y * 10.dp.toPx() - side / 2) {
                    rotate((1 - t) * -50f, Offset(side / 2, side / 2)) {
                        scale(t.coerceAtLeast(0.01f), Offset(side / 2, side / 2)) {
                            if (strong) emblem(board.category, inks, drift.floatValue, side)
                            else watermark(board.category, inks, drift.floatValue, side, tone.dark)
                        }
                    }
                }
            }
            Page(
                Modifier.onGloballyPositioned { stage.whole = it.size },
                bottom = {
                    val ink = Ticketing(tone.accent(subject, full), tone.onAccent(subject, full), tone.ticket(ground))
                    val asleep = board.wash != null && !board.canAnswer
                    val can = board.canAnswer && board.answer == null
                    Column(Modifier.onGloballyPositioned { stage.answers = it.positionInRoot().y; spots[7] = it.boundsInRoot().center }, verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        if (board.form == Form.CHOICE) board.options.forEachIndexed { i, option ->
                            Box(Modifier.onGloballyPositioned { spots[i] = it.boundsInRoot().center }.arrive(board.key, i + 1)) {
                                Option(i, option, ink, board.marks[i], can, asleep, board.reading == i) { onAnswer(Reply.Pick(i)) }
                            }
                        } else Box(Modifier.arrive(board.key, 2)) {
                            when (board.form) {
                                Form.TRUTH -> TrueOrFalse(board.claim.orEmpty(), board.answer, board.marks, ink, can, asleep, onAnswer)
                                Form.TYPE -> Typing(board.key, (board.given as? Reply.Words)?.text, board.answer, board.mine == true, board.answer == null && board.number, ink, can, board.aloud, onAnswer)
                                Form.SLIDE -> Sliding(board.key, board.range!!, (board.given as? Reply.Number)?.value, board.answer?.toIntOrNull(), ink, can, onAnswer)
                                Form.ORDER -> Ordering(board.key, board.options, (board.given as? Reply.Places)?.places, board.places, ink, can, asleep, board.reading, board.aloud, onAnswer)
                                else -> Pairing(board.key, board.options, board.matches, (board.given as? Reply.Places)?.places, board.places, ink, can, asleep, onAnswer)
                            }
                        }
                    }
                },
                pinned = foot, scroll = scroll,
            ) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Column {
                        Text(board.category.title, fontSize = 20.sp, fontWeight = FontWeight.W900)
                        Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                            Pips(board.level)
                            Text(board.level.title, fontSize = 15.sp, lineHeight = 18.sp)
                        }
                    }
                    // One above the other if the text's too big for both.
                    FlowRow(Modifier.weight(1f), Arrangement.spacedBy(10.dp, Alignment.End), Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        if (board.worth > 1) Text("Double points", Modifier.arrive(board.key).clip(Corner).background(tone.coin().face).padding(horizontal = 10.dp, vertical = 5.dp), color = Ink, fontSize = 15.sp, fontWeight = FontWeight.W900)
                        Text(board.place, softWrap = false, fontWeight = FontWeight.W700)
                    }
                }
                strip()
                Row(Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 34.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    val left = board.leftMs
                    val limit = board.limitMs
                    if (board.headline != null) Text(
                        board.headline, Modifier.arrive(board.headline).semantics { liveRegion = LiveRegionMode.Assertive },
                        fontSize = 27.sp, lineHeight = 30.sp, fontWeight = FontWeight.W900,
                    ) else if (left != null && limit != null) TimeLeft(left, limit, tone.accent(subject, full), board.key)
                }
                if (board.note != null) Text(board.note, Modifier.padding(top = 2.dp).arrive(board.note).semantics { liveRegion = LiveRegionMode.Polite }, fontWeight = FontWeight.W700)
                // A question about a flag starts with the flag, which is worth showing properly.
                val flag = board.text.takeIf { it.codePointAt(0) in 0x1F1E6..0x1F1FF }?.substringBefore(' ')
                val text = if (flag == null) board.text else board.text.substringAfter(' ')
                Column(Modifier.onGloballyPositioned { stage.question = it.positionInRoot().y + it.size.height }) {
                    if (flag != null) Text(
                        flag, Modifier.padding(top = 14.dp).arrive(board.key).clearAndSetSemantics { contentDescription = "A flag" },
                        fontSize = 110.sp, lineHeight = 120.sp,
                    )
                    val length = text.length
                    Text(
                        text, Modifier.padding(top = if (flag == null) 18.dp else 0.dp).arrive(board.key).semantics { heading() },
                        fontSize = (if (length <= 45) 38 else if (length <= 80) 33 else 28).sp,
                        lineHeight = (if (length <= 45) 41 else if (length <= 80) 37 else 33).sp,
                        fontWeight = FontWeight.W900, letterSpacing = (-0.5).sp,
                    )
                }
            }
        }
    }
}

/** Knows where the question ends and the answers start, and finds the picture a place between them. */
@Stable
private class Stagehand {
    var whole by mutableStateOf(IntSize.Zero)
    var question by mutableFloatStateOf(0f)
    var answers by mutableFloatStateOf(0f)

    fun spot(size: Size?): Offset {
        val wide = size?.width ?: whole.width.toFloat()
        val gap = answers - question
        // With no room of its own, it sits faintly behind the words.
        return Offset(wide * 0.68f, if (gap > wide * 0.24f) question + gap / 2 else question - wide * 0.1f)
    }

    /** How big it can be, and whether there's room to print it at full strength. */
    fun side(on: Density): Pair<Float, Boolean> = with(on) {
        val gap = answers - question
        val room = gap > whole.width * 0.24f
        // It moves a little as the phone's tilted, and mustn't reach the words when it does.
        (if (room) (gap - 14.dp.toPx()).coerceAtMost(280.dp.toPx()) else 230.dp.toPx()) to room
    }
}

/** One coin for easy, two for medium and three for hard. */
@Composable
fun Pips(level: Level, size: Dp = 13.dp) {
    val look = LocalTone.current.coin()
    val ink = LocalTone.current.ink
    Canvas(Modifier.size(size * 2.9f, size)) {
        val r = this.size.height / 2
        for (k in 0..2) {
            val at = Offset(r + k * r * 1.9f, r)
            if (k <= level.ordinal) coin(look, at, r * 0.84f, outline = true) else drawCircle(ink, r * 0.6f, at, 0.45f, Stroke(1.4.dp.toPx()))
        }
    }
}

/** The bar and the seconds. The last five beat like a pulse, and you can feel them. */
@Composable
fun TimeLeft(left: Long, limit: Long, color: Color, key: Any) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    val share = animateFloatAsState(left / limit.toFloat(), tween(70, easing = LinearEasing), label = "time")
    val seconds = ((left + 999) / 1000).toInt()
    val beat = remember { Animatable(1f) }
    LaunchedEffect(seconds, key) {
        if (seconds !in 1..5 || left == limit) return@LaunchedEffect
        Feel.countdown(seconds)
        if (Motion.reduced) return@LaunchedEffect
        beat.snapTo(1.45f)
        beat.animateTo(1f, Motion.spring(0.45f, 300f))
    }
    val look = LocalTone.current.coin()
    Box(Modifier.weight(1f).height(26.dp).clearAndSetSemantics { }.drawBehind {
        val thick = 9.dp.toPx()
        val r = 12.dp.toPx() * (0.8f + 0.2f * beat.value)
        val y = size.height / 2
        val end = r + (size.width - 2 * r) * share.value
        drawLine(color.copy(alpha = 0.22f), Offset(thick / 2, y), Offset(size.width - thick / 2, y), thick, StrokeCap.Round)
        drawLine(color, Offset(thick / 2, y), Offset(end, y), thick, StrokeCap.Round)
        // It rolls as far as its own edge takes it.
        translate(end, y) { rotate(end / r * 57.3f, Offset.Zero) { coin(look, Offset.Zero, r, outline = true) } }
    })
    Text(
        "$seconds", Modifier.widthIn(min = 32.dp).graphicsLayer { scaleX = beat.value; scaleY = beat.value }.clearAndSetSemantics { },
        softWrap = false, fontSize = 25.sp, fontWeight = FontWeight.W900,
    )
}
