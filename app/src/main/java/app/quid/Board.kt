package app.quid

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.quid.core.Category
import app.quid.core.Level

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
)

@Composable
fun BoardScreen(board: Board, onAnswer: (Int) -> Unit, strip: @Composable ColumnScope.() -> Unit = {}, foot: @Composable ColumnScope.() -> Unit) {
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
            true -> { Feel.right(); spots.getOrNull(board.marks.indexOf(Mark.RIGHT))?.let { coins.from(it) } }
            false -> Feel.wrong()
            null -> {}
        }
    }

    CoinShower(coins) {
        // By day the subject's colour fills the screen. In the dark it lights the timer and the numbers instead.
        Page(
            Modifier.flood(if (board.wash != null) tone.wash(subject) else tone.ground(subject), middle = board.wash != null),
            bottom = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    board.options.forEachIndexed { i, option ->
                        Box(Modifier.onGloballyPositioned { spots[i] = it.boundsInRoot().center }.arrive(board.key, i + 1)) {
                            Option(i, option, tone.accent(subject, full), tone.onAccent(subject, full), board.marks[i], board.canAnswer, asleep = board.wash != null && !board.canAnswer) { onAnswer(i) }
                        }
                    }
                }
            },
            pinned = foot, scroll = scroll,
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column {
                    Text(board.category.title, fontWeight = FontWeight.W700)
                    Text(board.level.title, fontSize = 15.sp, lineHeight = 18.sp)
                }
                Text(board.place, fontWeight = FontWeight.W700)
            }
            strip()
            Row(Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 34.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                val left = board.leftMs
                val limit = board.limitMs
                if (board.headline != null) Text(
                    board.headline, Modifier.arrive(board.headline).semantics { liveRegion = LiveRegionMode.Assertive },
                    fontSize = 25.sp, lineHeight = 28.sp, fontWeight = FontWeight.W900,
                ) else if (left != null && limit != null) TimeLeft(left, limit, tone.accent(subject, full), board.key)
            }
            if (board.note != null) Text(board.note, Modifier.padding(top = 2.dp).arrive(board.note).semantics { liveRegion = LiveRegionMode.Polite }, fontWeight = FontWeight.W700)
            // A question about a flag starts with the flag, which is worth showing properly.
            val flag = board.text.takeIf { it.codePointAt(0) in 0x1F1E6..0x1F1FF }?.substringBefore(' ')
            val text = if (flag == null) board.text else board.text.substringAfter(' ')
            if (flag != null) Text(
                flag, Modifier.padding(top = 14.dp).arrive(board.key).clearAndSetSemantics { contentDescription = "A flag" },
                fontSize = 110.sp, lineHeight = 120.sp,
            )
            val length = text.length
            Text(
                text, Modifier.padding(top = if (flag == null) 20.dp else 0.dp).arrive(board.key).semantics { heading() },
                fontSize = (if (length <= 45) 38 else if (length <= 80) 33 else 28).sp,
                lineHeight = (if (length <= 45) 41 else if (length <= 80) 37 else 33).sp,
                fontWeight = FontWeight.W700, letterSpacing = (-0.4).sp,
            )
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
    Box(Modifier.weight(1f).height(12.dp).clearAndSetSemantics { }.drawBehind {
        val round = CornerRadius(size.height / 2)
        val swell = (beat.value - 1f) * 6.dp.toPx()
        drawRoundRect(color.copy(alpha = 0.2f), cornerRadius = round)
        if (share.value > 0f) drawRoundRect(
            color, Offset(0f, -swell / 2), Size((size.width * share.value).coerceAtLeast(size.height), size.height + swell), CornerRadius((size.height + swell) / 2),
        )
    })
    Text(
        "$seconds", Modifier.widthIn(min = 32.dp).graphicsLayer { scaleX = beat.value; scaleY = beat.value }.clearAndSetSemantics { },
        softWrap = false, fontSize = 25.sp, fontWeight = FontWeight.W900,
    )
}

/** An answer to press. The numbers are the ones you'll be able to say out loud. */
@Composable
private fun Option(index: Int, text: String, badge: Color, onBadge: Color, mark: Mark, enabled: Boolean, asleep: Boolean, onClick: () -> Unit) {
    val tone = LocalTone.current
    val solid = mark == Mark.RIGHT
    val press = rememberPress(0.96f)
    val rest = animateFloatAsState(if (mark == Mark.REST || asleep && mark == Mark.OPEN) 0.55f else 1f, tween(200), label = "rest")
    Surface(
        onClick,
        press.shrink().pop(mark == Mark.RIGHT).shake(mark == Mark.WRONG).fillMaxWidth().alpha(rest.value).semantics {
            when (mark) {
                Mark.RIGHT -> stateDescription = "Right answer"
                Mark.WRONG -> stateDescription = "Wrong answer"
                else -> {}
            }
        },
        enabled = enabled && mark == Mark.OPEN, shape = Corner,
        color = if (solid) tone.ink else if (mark == Mark.WRONG) Color.Transparent else tone.slab,
        contentColor = if (solid) tone.back else tone.ink,
        border = if (mark == Mark.WRONG) BorderStroke(2.dp, tone.ink) else null,
        interactionSource = press.source,
    ) {
        Row(Modifier.heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 9.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Box(Modifier.size(32.dp).clip(CircleShape).background(if (mark == Mark.OPEN || mark == Mark.REST) badge else Color.Transparent), Alignment.Center) {
                when (mark) {
                    Mark.RIGHT -> Tick(tone.back, 24.dp)
                    Mark.WRONG -> Cross(tone.ink, 24.dp)
                    else -> Text("${index + 1}", color = onBadge, fontWeight = FontWeight.W900, fontSize = 18.sp)
                }
            }
            Text(text, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.W700)
        }
    }
}
