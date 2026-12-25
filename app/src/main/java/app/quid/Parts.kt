package app.quid

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

/**
 * Something solid that stands [deep] above the page, with a thicker edge at the foot of it. It goes down when it's
 * pressed, and stays down for as long as [down] says so.
 */
@Composable
fun Raised(
    modifier: Modifier, face: Brush, edge: Color, press: Press, deep: Dp = 5.dp, down: Boolean = false, border: Color = Color.Transparent,
    shape: Shape = Corner, content: @Composable BoxScope.() -> Unit,
) {
    val sink = press.sink(down)
    val focused by press.source.collectIsFocusedAsState()
    val ring = LocalTone.current.ink
    Box(
        modifier.drawWithCache {
            val side = deep.toPx()
            val outline = shape.createOutline(Size(size.width, size.height - side), layoutDirection, this)
            val line = Stroke(1.5.dp.toPx())
            onDrawBehind {
                val at = side * sink.value
                translate(0f, side) { drawOutline(outline, edge) }
                if (at < side * 0.5f) for (step in 1..3) translate(0f, at + (side - at) * step / 4) { drawOutline(outline, edge) }
                translate(0f, at) {
                    drawOutline(outline, face)
                    if (border != Color.Transparent) drawOutline(outline, border, style = line)
                    // For anyone who's using a keyboard.
                    if (focused) drawOutline(outline, ring, style = Stroke(4.dp.toPx()))
                }
            }
        }.padding(bottom = deep).graphicsLayer { translationY = sink.value * deep.toPx() }.clip(shape),
        content = content, propagateMinConstraints = true,
    )
}

/** The metal of [look], with a streak of light that moves as the phone leans. */
fun struck(look: Coin): Brush {
    val at = 0.46f + (Tilt.x * 0.4f).coerceIn(-0.3f, 0.3f)
    return Brush.linearGradient(
        0f to lerp(look.face, Color.White, 0.22f), at - 0.15f to look.face, at to lerp(look.face, Color.White, 0.42f), at + 0.15f to look.face,
        1f to lerp(look.face, look.edge, 0.3f), start = Offset.Zero, end = Offset.Infinite,
    )
}

/** The main thing to press on any screen. It's struck out of the same metal as this phone's coins. */
@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val tone = LocalTone.current
    val look = tone.coin()
    val press = rememberPress(1f)
    val face = if (enabled) struck(look) else SolidColor(tone.ink.copy(alpha = 0.12f))
    Raised(
        modifier.fillMaxWidth().clip(Corner).clickable(press.source, null, enabled, role = Role.Button) { Feel.tap(); onClick() },
        face, if (enabled) look.edge else Color.Transparent, press, deep = 6.dp, down = !enabled,
    ) {
        Box(Modifier.heightIn(min = 58.dp).padding(horizontal = 16.dp, vertical = 8.dp), Alignment.Center) {
            Text(text, color = if (enabled) Ink else tone.ink.copy(alpha = 0.6f), fontSize = 22.sp, fontWeight = FontWeight.W900, textAlign = TextAlign.Center)
        }
    }
}

/** A [Page] on Quid's own paper. */
@Composable
fun PaperPage(bottom: @Composable ColumnScope.() -> Unit, pinned: (@Composable ColumnScope.() -> Unit)? = null, top: @Composable ColumnScope.() -> Unit) =
    Paper { Page(bottom = bottom, pinned = pinned, top = top) }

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
            // Like the buttons on an old radio: the one that's chosen stays in.
            val press = rememberPress(1f)
            val fill by animateColorAsState(if (on) tone.ink else tone.slab, tween(180), label = "fill")
            Raised(
                Modifier.weight(1f).clip(Corner).selectable(on, press.source, null, role = Role.RadioButton) { Feel.toggle(true); onChoose(value) },
                SolidColor(fill), if (on) Color.Transparent else tone.lip(tone.slab), press, deep = 4.dp, down = on,
            ) {
                Box(Modifier.heightIn(min = 46.dp).padding(horizontal = 6.dp, vertical = 7.dp), Alignment.Center) {
                    Text(label, color = if (on) tone.back else tone.ink, style = MaterialTheme.typography.labelLarge, maxLines = 1)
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
