package app.quid

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin

/** Five bars that move to [level], from 0 to 1. */
@Composable
fun Bars(color: Color, modifier: Modifier, level: () -> Float) {
    val roll = if (Motion.reduced) null else rememberInfiniteTransition(label = "bars").animateFloat(0f, 2 * PI.toFloat(), infiniteRepeatable(tween(1_100, easing = LinearEasing), RepeatMode.Restart), label = "roll")
    Canvas(modifier.clearAndSetSemantics { }) {
        val loud = level().coerceIn(0f, 1f)
        val t = roll?.value ?: 1f
        val thick = size.width / 9.5f
        val rest = listOf(0.34f, 0.62f, 0.9f, 0.55f, 0.3f)
        for (k in 0..4) {
            val wave = 0.5f + 0.5f * sin(t * (1 + k % 2) + k * 1.7f)
            val tall = size.height * (rest[k] * 0.45f + (0.12f + 0.55f * wave) * loud).coerceIn(0.12f, 0.95f)
            val x = thick / 2 + k * (size.width - thick) / 4
            drawLine(color, Offset(x, center.y - tall / 2), Offset(x, center.y + tall / 2), thick, StrokeCap.Round)
        }
    }
}

/** What the voice is doing, what it heard, and what you could say. */
@Composable
fun VoiceBar(talk: Talk, level: () -> Float, heard: String?, answered: Boolean, over: Boolean = false, cutIn: Boolean = true) {
    val tone = LocalTone.current
    val live = talk == Talk.LISTENING
    // A nudge you can feel when it's your turn, for anyone who isn't looking.
    LaunchedEffect(live) { if (live) Feel.toggle(true) }
    val back = if (live) tone.ink else tone.ink.copy(alpha = 0.12f)
    val line = if (live) tone.back else tone.ink
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp).clip(Corner).background(back).heightIn(min = 58.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        Arrangement.spacedBy(13.dp), Alignment.CenterVertically,
    ) {
        Bars(if (live) tone.coin().face else line, Modifier.size(36.dp, 30.dp), level)
        AnimatedContent(Triple(talk, heard, answered), Modifier.weight(1f), { fadeIn(tween(if (Motion.reduced) 0 else 160)) togetherWith fadeOut(tween(if (Motion.reduced) 0 else 80)) }, label = "voice") { (now, words, done) ->
            Column {
                Text(
                    when (now) { Talk.LOADING -> "Warming up its voice…"; Talk.READING -> "Reading"; Talk.LISTENING -> "Listening"; Talk.THINKING -> "Working out what you said…" },
                    color = line, fontSize = 18.sp, lineHeight = 21.sp, fontWeight = FontWeight.W900,
                )
                val more = when {
                    now == Talk.LOADING -> null
                    now == Talk.READING && !done -> if (cutIn) "Answer whenever you’re ready" else "You can tap an answer without waiting"
                    words != null -> "Heard “$words”"
                    over -> "Say “again” or “stop”"
                    done -> "Say “next”, or wait"
                    else -> "Or say “pass”, “repeat” or “stop”"
                }
                if (more != null) Text(more, color = line, fontSize = 15.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
