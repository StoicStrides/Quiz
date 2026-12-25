package app.quid

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * One column that fills the screen, with [bottom] resting at the foot of it. When the text is too big to
 * fit, it scrolls, so nothing is ever cut off. [pinned] stays below it all, where a thumb can always reach.
 */
@Composable
fun Page(
    modifier: Modifier = Modifier, bottom: @Composable ColumnScope.() -> Unit,
    pinned: (@Composable ColumnScope.() -> Unit)? = null, scroll: ScrollState = rememberScrollState(), top: @Composable ColumnScope.() -> Unit,
) = Column(modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
    BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
        val tall = maxHeight
        Column(
            Modifier.verticalScroll(scroll).widthIn(max = 560.dp).fillMaxWidth()
                .heightIn(min = tall).padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = if (pinned == null) 14.dp else 0.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.fillMaxWidth(), content = top)
            Column(Modifier.fillMaxWidth().padding(top = 20.dp), content = bottom)
        }
    }
    if (pinned != null) Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 14.dp), content = pinned)
}

@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val tone = LocalTone.current
    val press = rememberPress()
    Button(
        { Feel.tap(); onClick() }, press.shrink().then(modifier).fillMaxWidth().heightIn(min = 62.dp), enabled, shape = Corner,
        colors = ButtonDefaults.buttonColors(tone.ink, tone.back, tone.ink.copy(alpha = 0.14f), tone.ink.copy(alpha = 0.6f)),
        interactionSource = press.source,
    ) { Text(text, fontSize = 21.sp, fontWeight = FontWeight.W700) }
}

@Composable
fun QuietButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val press = rememberPress(0.93f)
    TextButton(
        { Feel.tap(); onClick() }, press.shrink().then(modifier).heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 4.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = LocalTone.current.ink),
        interactionSource = press.source,
    ) { Text(text, fontWeight = FontWeight.W700) }
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(top = 22.dp, bottom = 8.dp).semantics { heading() }, fontWeight = FontWeight.W700, fontSize = 17.sp)

/** One choice out of a few, side by side. Those that don't fit go onto another row. */
@Composable
fun <T> OneOf(options: List<Pair<T, String>>, chosen: T, onChoose: (T) -> Unit) {
    val across = if (options.size <= 4 && options.sumOf { it.second.length } <= 26) options.size else if (options.size == 4) 2 else 3
    Column(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp)) { for (row in options.chunked(across)) OneRow(row, chosen, onChoose) }
}

@Composable
private fun <T> OneRow(options: List<Pair<T, String>>, chosen: T, onChoose: (T) -> Unit) {
    val tone = LocalTone.current
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        for ((value, label) in options) {
            val on = value == chosen
            val press = rememberPress(0.92f)
            val fill by animateColorAsState(if (on) tone.ink else tone.ink.copy(alpha = 0f), tween(180), label = "fill")
            Surface(
                press.shrink().weight(1f).clip(Corner).selectable(on, press.source, LocalIndication.current, role = Role.RadioButton) { Feel.toggle(true); onChoose(value) },
                shape = Corner, color = fill,
                contentColor = if (on) tone.back else tone.ink,
                border = BorderStroke(1.5.dp, if (on) tone.ink else tone.ink.copy(alpha = 0.3f)),
            ) {
                Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 6.dp, vertical = 8.dp), Alignment.Center) {
                    Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun Tick(color: Color, size: Dp = 20.dp) {
    // Drawn in two strokes, as you'd write it.
    val pen = strokes()
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val (a, b, c) = listOf(Offset(w * 0.12f, w * 0.55f), Offset(w * 0.4f, w * 0.82f), Offset(w * 0.88f, w * 0.2f))
        if (pen.value > 0f) drawLine(color, a, lerp(a, b, (pen.value * 2.5f).coerceAtMost(1f)), w * 0.16f, StrokeCap.Round)
        if (pen.value > 0.4f) drawLine(color, b, lerp(b, c, (pen.value - 0.4f) / 0.6f), w * 0.16f, StrokeCap.Round)
    }
}

@Composable
private fun strokes(): Animatable<Float, AnimationVector1D> {
    val pen = remember { Animatable(if (Motion.reduced) 1f else 0f) }
    LaunchedEffect(Unit) { pen.animateTo(1f, tween(260)) }
    return pen
}

@Composable
fun Cross(color: Color, size: Dp = 20.dp) {
    val pen = strokes()
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val (near, far) = Offset(w * 0.2f, w * 0.2f) to Offset(w * 0.8f, w * 0.8f)
        if (pen.value > 0f) drawLine(color, near, lerp(near, far, (pen.value * 2).coerceAtMost(1f)), w * 0.16f, StrokeCap.Round)
        if (pen.value > 0.5f) drawLine(color, Offset(far.x, near.y), lerp(Offset(far.x, near.y), Offset(near.x, far.y), pen.value * 2 - 1), w * 0.16f, StrokeCap.Round)
    }
}
