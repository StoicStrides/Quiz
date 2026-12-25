package app.quid

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Corner = RoundedCornerShape(14.dp)

/**
 * One column that fills the screen, with [bottom] resting at the foot of it. When the text is too big to
 * fit, all of it scrolls, so nothing is ever cut off.
 */
@Composable
fun Page(modifier: Modifier = Modifier, bottom: @Composable ColumnScope.() -> Unit, top: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        val tall = maxHeight
        Column(
            Modifier.verticalScroll(rememberScrollState()).widthIn(max = 560.dp).fillMaxWidth()
                .heightIn(min = tall).padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(content = top)
            Column(Modifier.padding(top = 20.dp), content = bottom)
        }
    }
}

@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val tone = LocalTone.current
    Button(
        onClick, modifier.fillMaxWidth().heightIn(min = 62.dp), enabled, shape = Corner,
        colors = ButtonDefaults.buttonColors(tone.ink, tone.back, tone.ink.copy(alpha = 0.14f), tone.ink.copy(alpha = 0.6f)),
    ) { Text(text, fontSize = 21.sp, fontWeight = FontWeight.W700) }
}

@Composable
fun QuietButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    TextButton(
        onClick, modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 4.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = LocalTone.current.ink),
    ) { Text(text, fontWeight = FontWeight.W700) }
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(top = 22.dp, bottom = 8.dp).semantics { heading() }, fontWeight = FontWeight.W700, fontSize = 17.sp)

/** One choice out of a few, side by side. */
@Composable
fun <T> OneOf(options: List<Pair<T, String>>, chosen: T, onChoose: (T) -> Unit) {
    val tone = LocalTone.current
    Row(Modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(8.dp)) {
        for ((value, label) in options) {
            val on = value == chosen
            Surface(
                Modifier.weight(1f).clip(Corner).selectable(on, role = Role.RadioButton) { onChoose(value) },
                shape = Corner, color = if (on) tone.ink else Color.Transparent,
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
fun Tick(color: Color, size: Dp = 20.dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width
    drawLine(color, Offset(w * 0.12f, w * 0.55f), Offset(w * 0.4f, w * 0.82f), w * 0.16f, StrokeCap.Round)
    drawLine(color, Offset(w * 0.4f, w * 0.82f), Offset(w * 0.88f, w * 0.2f), w * 0.16f, StrokeCap.Round)
}

@Composable
fun Cross(color: Color, size: Dp = 20.dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width
    drawLine(color, Offset(w * 0.2f, w * 0.2f), Offset(w * 0.8f, w * 0.8f), w * 0.16f, StrokeCap.Round)
    drawLine(color, Offset(w * 0.8f, w * 0.2f), Offset(w * 0.2f, w * 0.8f), w * 0.16f, StrokeCap.Round)
}
