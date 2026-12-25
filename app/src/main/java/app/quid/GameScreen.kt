package app.quid

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.quid.core.Game
import app.quid.core.Move
import app.quid.core.Result

@Composable
fun GameScreen(game: Game, removed: Boolean, onMove: (Move) -> Unit, onRemove: (Boolean) -> Unit) {
    val tone = LocalTone.current
    val asked = game.asked
    val shown = game.shown
    val subject = asked.question.category.color
    // By day the subject's colour fills the screen. In the dark it lights the timer and the numbers instead.
    val back by animateColorAsState(if (tone.dark) tone.back else subject, tween(350), label = "back")

    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(shown) {
        if (shown != null) view.performHapticFeedback(
            if (shown.winner != null) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.REJECT,
        )
    }

    Page(
        Modifier.background(back),
        bottom = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                asked.options.forEachIndexed { i, option ->
                    Option(i, option, subject, markFor(i, shown, game)) { onMove(Move.Answer(QuidModel.ME, i)) }
                }
            }
            // As tall as it is with Next in it, so that the answers never move under your finger.
            Row(Modifier.fillMaxWidth().padding(top = 14.dp).heightIn(min = 62.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                if (shown == null) {
                    QuietButton("Pass", Modifier.weight(1f)) { onMove(Move.Pass(QuidModel.ME)) }
                } else {
                    QuietButton(if (removed) "Removed. Undo" else "Bad question?") { onRemove(!removed) }
                    BigButton(if (game.index == game.questions.lastIndex) "See your score" else "Next", Modifier.weight(1f)) { onMove(Move.Next) }
                }
            }
        },
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(asked.question.category.title, fontWeight = FontWeight.W700)
            Text("${game.index + 1} of ${game.questions.size}", fontWeight = FontWeight.W700)
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 34.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            val left = game.leftMs
            val limit = game.limitMs
            when {
                shown != null -> Text(verdict(shown), Modifier.semantics { liveRegion = LiveRegionMode.Assertive }, fontSize = 25.sp, fontWeight = FontWeight.W900)
                left != null && limit != null -> {
                    TimeLeft(left / limit.toFloat(), if (tone.dark) subject else tone.ink, Modifier.weight(1f))
                    Text("${(left + 999) / 1000}", Modifier.widthIn(min = 32.dp).clearAndSetSemantics { }, softWrap = false, fontSize = 25.sp, fontWeight = FontWeight.W900)
                }
            }
        }
        val length = asked.question.text.length
        Text(
            asked.question.text, Modifier.padding(top = 22.dp).semantics { heading() },
            fontSize = (if (length <= 45) 38 else if (length <= 80) 33 else 28).sp,
            lineHeight = (if (length <= 45) 41 else if (length <= 80) 37 else 33).sp,
            fontWeight = FontWeight.W700, letterSpacing = (-0.4).sp,
        )
    }
}

private fun verdict(result: Result) = when {
    result.winner != null -> "That’s right"
    result.ranOut -> "Out of time"
    result.picks[QuidModel.ME] == null -> "Passed"
    else -> "Not this time"
}

@Composable
private fun TimeLeft(share: Float, color: Color, modifier: Modifier) = Box(
    modifier.height(12.dp).clearAndSetSemantics { }.drawBehind {
        val round = CornerRadius(size.height / 2)
        drawRoundRect(color.copy(alpha = 0.2f), cornerRadius = round)
        if (share > 0f) drawRoundRect(color, size = Size((size.width * share).coerceAtLeast(size.height), size.height), cornerRadius = round)
    },
)

private enum class Mark { OPEN, RIGHT, WRONG, REST }

private fun markFor(option: Int, shown: Result?, game: Game) = when {
    shown == null -> Mark.OPEN
    option == game.asked.right -> Mark.RIGHT
    option == shown.picks[QuidModel.ME] -> Mark.WRONG
    else -> Mark.REST
}

/** An answer to press. The numbers are the ones you'll be able to say out loud. */
@Composable
private fun Option(index: Int, text: String, subject: Color, look: Mark, onClick: () -> Unit) {
    val tone = LocalTone.current
    val solid = look == Mark.RIGHT
    Surface(
        onClick,
        Modifier.fillMaxWidth().alpha(if (look == Mark.REST) 0.55f else 1f).semantics {
            when (look) {
                Mark.RIGHT -> stateDescription = "Right answer"
                Mark.WRONG -> stateDescription = "Your answer, wrong"
                else -> {}
            }
        },
        enabled = look == Mark.OPEN, shape = Corner,
        color = if (solid) tone.ink else if (look == Mark.WRONG) Color.Transparent else tone.slab,
        contentColor = if (solid) tone.back else tone.ink,
        border = if (look == Mark.WRONG) BorderStroke(2.dp, tone.ink) else null,
    ) {
        Row(Modifier.heightIn(min = 62.dp).padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            val mark = if (tone.dark) subject else tone.ink
            Box(Modifier.size(32.dp).clip(CircleShape).background(if (look == Mark.OPEN || look == Mark.REST) mark else Color.Transparent), Alignment.Center) {
                when (look) {
                    Mark.RIGHT -> Tick(tone.back, 24.dp)
                    Mark.WRONG -> Cross(tone.ink, 24.dp)
                    else -> Text("${index + 1}", color = if (tone.dark) tone.back else tone.slab, fontWeight = FontWeight.W900, fontSize = 18.sp)
                }
            }
            Text(text, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.W700)
        }
    }
}

@Composable
fun ScoreScreen(game: Game, onAgain: () -> Unit, onHome: () -> Unit) {
    val tone = LocalTone.current
    val score = game.score(QuidModel.ME)
    Page(
        Modifier.background(tone.back),
        bottom = {
            BigButton("Play again", onClick = onAgain)
            QuietButton("Change the game", Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp), onHome)
        },
    ) {
        Text("Your score", fontWeight = FontWeight.W700)
        Row(Modifier.semantics(mergeDescendants = true) { heading() }, Arrangement.spacedBy(10.dp)) {
            Text("$score", Modifier.alignByBaseline(), fontSize = 120.sp, lineHeight = 120.sp, fontWeight = FontWeight.W900, letterSpacing = (-5).sp)
            Text("out of ${game.results.size}", Modifier.alignByBaseline(), color = tone.soft, fontSize = 24.sp, fontWeight = FontWeight.W700)
        }
        // One block for each question, in its subject's colour and hollow if you missed it.
        Row(Modifier.fillMaxWidth().padding(top = 6.dp).clearAndSetSemantics { }, Arrangement.spacedBy(4.dp)) {
            for (result in game.results) {
                val color = result.asked.question.category.color
                Box(Modifier.weight(1f).height(18.dp).clip(CircleShape).background(if (result.winner != null) color else tone.ink.copy(alpha = 0.14f)))
            }
        }
        val missed = game.results.filter { it.winner == null }
        if (missed.isEmpty()) {
            Heading("Every single one. Nothing to go over.")
        } else {
            Heading("The ones you missed")
            for (result in missed) Row(Modifier.padding(bottom = 16.dp), Arrangement.spacedBy(12.dp)) {
                Box(Modifier.padding(top = 5.dp).size(13.dp).clip(CircleShape).background(result.asked.question.category.color))
                Column {
                    Text(result.asked.question.text, color = tone.soft)
                    Text(result.asked.question.answer, fontSize = 19.sp, fontWeight = FontWeight.W700)
                }
            }
        }
    }
}
