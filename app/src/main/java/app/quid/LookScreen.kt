package app.quid

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.quid.core.Category

/** Everything about how Quid looks, moves and sounds on this phone. The top of the screen shows it as it changes. */
@Composable
fun LookScreen(choices: Choices, onChoose: (Choices) -> Unit, onBack: () -> Unit) {
    val tone = LocalTone.current
    val style = choices.style
    val coins = remember { Coins() }
    var middle by remember { mutableStateOf(Offset.Zero) }
    var subject by remember { mutableIntStateOf(0) }
    fun set(value: Style) = onChoose(choices.copy(style = value))

    CoinShower(coins) {
        Paper { Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp)) {
                Text("Make it yours", Modifier.semantics { heading() }, fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.W900)
                Text("Only this phone changes.", Modifier.padding(top = 2.dp, bottom = 12.dp), color = tone.soft)
                Preview(Category.entries[subject % 10], Modifier.onGloballyPositioned { middle = it.boundsInRoot().center }) {
                    subject++
                    Feel.right()
                    coins.from(middle)
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 20.dp)) {
                Heading("Theme")
                OneOf(Mode.entries.map { it to it.title }, style.mode) { set(style.copy(mode = it)) }
                Heading("Subject colours")
                OneOf(Palette.entries.map { it to it.title }, style.palette) { set(style.copy(palette = it)) }
                if (style.palette == Palette.OWN || style.metal == Metal.OWN) {
                    Heading("Your colour")
                    HueBar(style.hue) { set(style.copy(hue = it)) }
                }
                Heading("Pattern")
                OneOf(Backdrop.entries.map { it to it.title }, style.backdrop) { set(style.copy(backdrop = it)) }
                Heading("Behind a question")
                OneOf(Fill.entries.map { it to it.title }, style.fill) { set(style.copy(fill = it)) }
                Heading("Coin and buzzer")
                OneOf(Metal.entries.map { it to it.title }, style.metal) { set(style.copy(metal = it)) }
                Heading("Buzzer sound")
                OneOf(Horn.entries.map { it to it.title }, choices.horn) { onChoose(choices.copy(horn = it)); Feel.sound() }
                Heading("Movement")
                OneOf(Moves.entries.map { it to it.title }, style.moves) { set(style.copy(moves = it)) }
                Heading("For a right answer")
                OneOf(Shower.entries.map { it to it.title }, style.shower) { set(style.copy(shower = it)); coins.from(middle) }
                Heading("Corners")
                OneOf(Corners.entries.map { it to it.title }, style.corners) { set(style.copy(corners = it)) }
                Heading("Typeface")
                OneOf(Letters.entries.map { it to it.title }, style.letters) { set(style.copy(letters = it)) }
                Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), Arrangement.SpaceBetween) {
                    QuietButton("Surprise me") { set(Style.surprise().copy(moves = style.moves, letters = style.letters)); coins.from(middle) }
                    QuietButton("Start again") { onChoose(choices.copy(style = Style(), horn = Horn.BUZZ)) }
                }
            }
            BigButton("Done", Modifier.widthIn(max = 560.dp).padding(horizontal = 20.dp, vertical = 14.dp), onClick = onBack)
        } }
    }
}

/** A small question, to see it all on. Tap it for the next subject. */
@Composable
private fun Preview(category: Category, modifier: Modifier, onTap: () -> Unit) {
    val tone = LocalTone.current
    val color = tone.color(category)
    val ground = tone.ground(color)
    val inks = tone.inks(category, color)
    val drift = rememberDrift()
    val press = rememberPress(0.97f)
    var size by remember { mutableStateOf(IntSize.Zero) }
    Box(
        press.shrink().then(modifier).fillMaxWidth().clip(Corner).flood(ground).border(2.dp, tone.ink.copy(alpha = 0.25f), Corner)
            .clickable(press.source, null, onClick = onTap).onSizeChanged { size = it },
    ) {
        Engraving(category, ground, inks, drift) { Offset(size.width * 0.5f, size.height * 0.5f) }
        Column(Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text(category.title, fontSize = 20.sp, fontWeight = FontWeight.W900)
                Text("Tap me", fontWeight = FontWeight.W700)
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Emblem(category, inks, drift, Modifier.size(104.dp))
                val look = tone.coin(color)
                Canvas(Modifier.weight(1f).height(104.dp)) {
                    val r = 38.dp.toPx()
                    val at = Offset(center.x, center.y - 4.dp.toPx())
                    coin(look, at, r, outline = true)
                    coinSide(look, at, r, 9.dp.toPx())
                    coin(look, at, r)
                }
                Column(Modifier.width(118.dp), Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth().clip(Corner).background(struck(look)).heightIn(min = 44.dp), Alignment.Center) { Tick(Ink, 22.dp) }
                    Box(Modifier.fillMaxWidth().clip(Corner).background(tone.slab).heightIn(min = 44.dp), Alignment.CenterStart) {
                        Box(Modifier.background(tone.accent(color)).size(40.dp, 44.dp), Alignment.Center) { Text("2", color = tone.onAccent(color), fontSize = 20.sp, fontWeight = FontWeight.W900) }
                    }
                }
            }
        }
    }
}

/** The colour wheel, laid out flat. */
@Composable
private fun HueBar(hue: Float, onHue: (Float) -> Unit) {
    val wheel = remember { Brush.horizontalGradient(List(25) { readable(Color.hsv(it * 15f % 360f, 0.62f, 1f)) }) }
    val change by rememberUpdatedState(onHue)
    var last by remember { mutableIntStateOf(-1) }
    fun at(x: Float, width: Int) {
        val now = (x / width).coerceIn(0f, 1f) * 359f
        if ((now / 12).toInt() != last) { last = (now / 12).toInt(); Feel.tap() }
        change(now)
    }
    Box(
        Modifier.fillMaxWidth().height(52.dp).clip(Corner).background(wheel)
            .pointerInput(Unit) { detectTapGestures { at(it.x, size.width) } }
            .pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> change.consume(); at(change.position.x, size.width) } }
            .clearAndSetSemantics {
                contentDescription = "Your colour"
                progressBarRangeInfo = ProgressBarRangeInfo(hue, 0f..359f)
                setProgress { change(it.coerceIn(0f, 359f)); true }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val x = (size.width * hue / 359f).coerceIn(12.dp.toPx(), size.width - 12.dp.toPx())
            drawCircle(Ink, 13.dp.toPx(), Offset(x, center.y))
            drawCircle(Color.White, 9.dp.toPx(), Offset(x, center.y))
        }
    }
}
