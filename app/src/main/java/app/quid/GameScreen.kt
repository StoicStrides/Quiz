package app.quid

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.quid.core.Asked
import app.quid.core.Form
import app.quid.core.Game
import app.quid.core.Move
import app.quid.core.Reply
import app.quid.core.Result
import kotlinx.coroutines.delay

/** A game for one, by touch. */
@Composable
fun GameScreen(game: Game, removed: Boolean, onMove: (Move) -> Unit, onRemove: (Boolean) -> Unit, reading: Int? = null, voice: (@Composable () -> Unit)? = null) {
    val asked = game.asked
    val shown = game.shown
    val board = Board(
        key = game.index, category = asked.question.category, level = asked.question.level, text = asked.question.text, options = asked.options,
        marks = asked.options.indices.map { i ->
            when {
                shown == null -> Mark.OPEN
                i == asked.right -> Mark.RIGHT
                Reply.Pick(i) == shown.picks[QuidModel.ME] -> Mark.WRONG
                else -> Mark.REST
            }
        },
        place = "${game.index + 1} of ${game.questions.size}", limitMs = game.timeMs, leftMs = game.leftMs,
        headline = shown?.let(::verdict), mine = shown?.let { it.winner != null },
        form = asked.form, matches = asked.matches, claim = asked.claim, range = asked.range, given = shown?.picks?.get(QuidModel.ME),
        places = if (shown != null) asked.places else emptyList(), answer = if (shown != null) asked.question.answer else null, number = asked.question.answer.all { it.isDigit() },
        reading = reading, aloud = voice != null,
    )
    BoardScreen(board, { Feel.tap(); onMove(Move.Answer(QuidModel.ME, it)) }) {
        voice?.invoke()
        // As tall as it is with Next in it, so that the answers never move under your finger.
        Row(Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 66.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            if (shown == null) {
                QuietButton("Pass", Modifier.weight(1f)) { onMove(Move.Pass(QuidModel.ME)) }
            } else {
                RemoveButton(removed, onRemove)
                BigButton(if (game.index == game.questions.lastIndex) "See your score" else "Next", Modifier.weight(1f).arrive(game.index)) { onMove(Move.Next) }
            }
        }
    }
}

@Composable
fun RemoveButton(removed: Boolean, onRemove: (Boolean) -> Unit) =
    QuietButton(if (removed) "Removed. Undo" else "Bad question?") { onRemove(!removed) }

/** The right answer in words. */
fun solution(asked: Asked): String = when (asked.form) {
    Form.ORDER -> asked.question.items.joinToString(", ")
    Form.PAIRS -> asked.question.items.zip(asked.question.matches).joinToString("\n") { (a, b) -> "$a: $b" }
    else -> asked.question.answer
}

private fun verdict(result: Result) = when {
    result.winner != null -> (result.picks[QuidModel.ME] as? Reply.Number)?.takeIf { it.value != result.asked.question.answer.toInt() }?.let { "Near enough" } ?: "That’s right"
    result.ranOut -> "Out of time"
    result.picks[QuidModel.ME] == null -> "Passed"
    else -> "Not this time"
}

/** Your winnings: a coin for every right answer, dropped onto piles of five. */
@Composable
private fun Pile(count: Int, most: Int) {
    val look = LocalTone.current.coin()
    val fall = remember { Animatable(1f) }
    LaunchedEffect(count) {
        if (count == 0 || Motion.reduced) return@LaunchedEffect
        fall.snapTo(0f)
        fall.animateTo(1f, tween(150, easing = LinearEasing))
    }
    // As tall as it could get, so that nothing below it moves.
    Canvas(Modifier.fillMaxWidth().height((34 + 11 * most.coerceAtMost(5)).dp).clearAndSetSemantics { }) {
        val half = (size.width / 6 / 2 * 0.86f).coerceAtMost(34.dp.toPx())
        val tall = 11.dp.toPx()
        for (k in 0 until count) {
            val drop = if (k == count - 1) (1 - fall.value * fall.value) * 90.dp.toPx() else 0f
            // Nobody stacks coins perfectly.
            val lean = (k * 37 % 11 - 5) * 0.55.dp.toPx()
            flatCoin(look, half * 1.1f + (k / 5) * half * 2.25f + lean, size.height - half * 0.4f - (k % 5) * tall - drop, half, tall)
        }
    }
}

@Composable
fun ScoreScreen(game: Game, onAgain: () -> Unit, onHome: () -> Unit, voice: (@Composable () -> Unit)? = null) {
    val tone = LocalTone.current
    val score = game.score(QuidModel.ME)
    // The questions go by one at a time, and the score climbs with them.
    var counted by remember(game) { mutableIntStateOf(if (Motion.reduced) game.results.size else 0) }
    val climb = game.results.take(counted).count { it.winner != null }
    val bump = remember { Animatable(1f) }
    val coins = remember { Coins() }
    var middle by remember { mutableIntStateOf(0) }
    LaunchedEffect(game) {
        delay(350)
        while (counted < game.results.size) {
            counted++
            if (game.results[counted - 1].winner != null) {
                Feel.count(counted)
                bump.snapTo(1.12f)
            }
            delay(1_400L / game.results.size.coerceIn(8, 30))
        }
        bump.animateTo(1f, Motion.spring(0.35f, 300f))
        Feel.finish()
        coins.from(Offset(middle.toFloat(), middle.toFloat() * 1.1f), count = 34 * score / game.results.size)
    }
    CoinShower(coins) {
        PaperPage(
            bottom = {
                voice?.invoke()
                BigButton("Play again", onClick = onAgain)
                QuietButton("Change the game", Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp), onHome)
            },
        ) {
            Text("Your score", fontWeight = FontWeight.W700)
            Row(
                Modifier.onGloballyPositioned { middle = it.boundsInRoot().center.x.toInt() }.clearAndSetSemantics {
                    heading()
                    contentDescription = "$score out of ${game.results.size}"
                },
                Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "$climb", Modifier.alignByBaseline().graphicsLayer { scaleX = bump.value; scaleY = bump.value },
                    fontSize = 112.sp, lineHeight = 112.sp, fontWeight = FontWeight.W900, letterSpacing = (-5).sp,
                )
                Text("out of ${game.results.size}", Modifier.alignByBaseline(), color = tone.soft, fontSize = 24.sp, fontWeight = FontWeight.W700)
            }
            Pile(climb, game.results.size)
            // One block for each question, in its subject's colour and hollow if you missed it.
            Row(Modifier.fillMaxWidth().padding(top = 6.dp).clearAndSetSemantics { }, Arrangement.spacedBy(4.dp)) {
                game.results.forEachIndexed { i, result ->
                    val lit = i < counted && result.winner != null
                    Box(Modifier.weight(1f).height(18.dp).pop(lit).clip(CircleShape).background(if (lit) tone.color(result.asked.question.category) else tone.ink.copy(alpha = 0.14f)))
                }
            }
            val missed = game.results.filter { it.winner == null }
            if (missed.isEmpty()) {
                Heading("Every single one. Nothing to go over.")
            } else {
                Heading("The ones you missed")
                missed.forEachIndexed { i, result ->
                    Row(Modifier.arrive(result, i + 2).padding(bottom = 16.dp), Arrangement.spacedBy(12.dp)) {
                        val subject = result.asked.question.category
                        Box(Modifier.size(48.dp).clip(Corner).background(tone.color(subject)), Alignment.Center) {
                            Canvas(Modifier.size(38.dp)) { emblem(subject, tone.inks(subject), STILL) }
                        }
                        Column(Modifier.weight(1f)) {
                            Text(result.asked.question.text, color = tone.soft)
                            Text(solution(result.asked), fontSize = 19.sp, fontWeight = FontWeight.W700)
                        }
                    }
                }
            }
        }
    }
}
