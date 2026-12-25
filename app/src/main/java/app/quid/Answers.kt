package app.quid

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.quid.core.Asked
import app.quid.core.Form
import app.quid.core.Reply
import kotlin.math.abs
import kotlin.math.roundToInt

/** The inks of the tickets on one question. */
class Ticketing(val badge: Color, val onBadge: Color, val paper: Color)

/** Something printed on a ticket, with a [stub] that would tear off. It's a button if there's anything to do. */
@Composable
fun Ticket(
    ink: Ticketing, mark: Mark, modifier: Modifier = Modifier, enabled: Boolean = false, asleep: Boolean = false, lit: Boolean = false, saying: String? = null,
    stubWidth: Dp = 54.dp, minHeight: Dp = 58.dp, onClick: () -> Unit = {}, stub: @Composable BoxScope.() -> Unit, body: @Composable RowScope.() -> Unit,
) {
    val tone = LocalTone.current
    val look = tone.coin()
    val press = rememberPress(1f)
    val rest = animateFloatAsState(if (mark == Mark.REST || asleep && mark == Mark.OPEN) 0.6f else 1f, tween(200), label = "rest")
    val right = mark == Mark.RIGHT
    val wrong = mark == Mark.WRONG
    val paper = if (lit) lerp(ink.paper, look.face, 0.45f) else ink.paper
    Raised(
        modifier.pop(right || lit).shake(wrong).fillMaxWidth().alpha(rest.value).clip(Corner)
            .clickable(press.source, null, enabled, role = Role.Button, onClick = onClick)
            .semantics { if (right) stateDescription = "Right answer" else if (wrong) stateDescription = "Wrong answer" else if (saying != null) stateDescription = saying },
        face = if (right) struck(look) else SolidColor(if (wrong) paper.copy(alpha = 0.35f) else paper),
        edge = if (right) look.edge else if (wrong) Color.Transparent else tone.lip(if (tone.dark) paper else lerp(paper, ink.badge, 0.35f)),
        press = press, deep = 5.dp, down = wrong || mark == Mark.REST, border = if (wrong) tone.ink else Color.Transparent,
    ) {
        Row(Modifier.glint(right).height(IntrinsicSize.Min).heightIn(min = minHeight), verticalAlignment = Alignment.CenterVertically) {
            val open = !right && !wrong
            Box(
                Modifier.width(stubWidth).fillMaxHeight().drawBehind {
                    if (open) drawRect(ink.badge)
                    // Where it would tear.
                    val hole = 2.6.dp.toPx()
                    val holes = (size.height / (hole * 3.4f)).toInt()
                    if (!wrong) for (k in 0 until holes) drawCircle(if (open) paper else look.edge, hole, Offset(size.width, size.height * (k + 0.5f) / holes))
                },
                Alignment.Center, content = stub,
            )
            body()
        }
    }
}

@Composable
private fun RowScope.Words(text: String, mark: Mark, size: Int = 20) = Text(
    text, Modifier.weight(1f).padding(start = 16.dp, end = 14.dp, top = 9.dp, bottom = 9.dp), color = if (mark == Mark.RIGHT) Ink else LocalTone.current.ink,
    fontSize = size.sp, lineHeight = (size + 4).sp, fontWeight = FontWeight.W700, textDecoration = if (mark == Mark.WRONG) TextDecoration.LineThrough else null,
)

@Composable
private fun Stub(mark: Mark, color: Color, text: String) {
    when (mark) {
        Mark.RIGHT -> Tick(Ink, 28.dp)
        Mark.WRONG -> Cross(LocalTone.current.ink, 26.dp)
        else -> Text(text, color = color, fontWeight = FontWeight.W900, fontSize = 25.sp)
    }
}

/** An answer to press. The numbers are the ones you can say out loud. */
@Composable
fun Option(index: Int, text: String, ink: Ticketing, mark: Mark, enabled: Boolean, asleep: Boolean, lit: Boolean, onClick: () -> Unit) =
    Ticket(ink, mark, enabled = enabled && mark == Mark.OPEN, asleep = asleep, lit = lit, onClick = onClick, stub = { Stub(mark, ink.onBadge, "${index + 1}") }) { Words(text, mark) }

/** An answer that may or may not be right, and two buttons. */
@Composable
fun TrueOrFalse(claim: String, answer: String?, marks: List<Mark>, ink: Ticketing, enabled: Boolean, asleep: Boolean, onAnswer: (Reply) -> Unit) {
    val tone = LocalTone.current
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        val state = if (answer == null) Mark.OPEN else if (answer == claim) Mark.RIGHT else Mark.WRONG
        Ticket(ink, state, minHeight = 74.dp, stub = { Stub(state, ink.onBadge, "?") }) { Words(claim, state, 25) }
        if (state == Mark.WRONG) Ticket(ink, Mark.RIGHT, stub = { Tick(Ink, 28.dp) }) { Words(answer!!, Mark.RIGHT, 22) }
        else Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            listOf("True", "False").forEachIndexed { i, text ->
                val mark = marks[i]
                val press = rememberPress(1f)
                val chosen = mark == Mark.RIGHT
                Raised(
                    Modifier.weight(1f).shake(mark == Mark.WRONG).alpha(if (mark == Mark.REST || asleep && mark == Mark.OPEN) 0.6f else 1f).clip(Corner)
                        .clickable(press.source, null, enabled && mark == Mark.OPEN, role = Role.Button) { onAnswer(Reply.Pick(i)) },
                    if (chosen) struck(tone.coin()) else SolidColor(if (mark == Mark.WRONG) ink.paper.copy(alpha = 0.35f) else ink.paper),
                    if (chosen) tone.coin().edge else if (mark == Mark.WRONG) Color.Transparent else tone.lip(ink.paper), press, down = mark == Mark.WRONG || mark == Mark.REST,
                    border = if (mark == Mark.WRONG) tone.ink else Color.Transparent,
                ) {
                    Row(Modifier.heightIn(min = 72.dp), Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                        val line = if (chosen) Ink else tone.ink
                        if (i == 0) Tick(line, 24.dp) else Cross(line, 22.dp)
                        Text(text, color = line, fontSize = 23.sp, fontWeight = FontWeight.W900, softWrap = false)
                    }
                }
            }
        }
    }
}

/** Nothing to choose from. Spelling isn't what's being tested. */
@Composable
fun Typing(key: Any, given: String?, answer: String?, right: Boolean, number: Boolean, ink: Ticketing, enabled: Boolean, aloud: Boolean, onAnswer: (Reply) -> Unit) {
    val tone = LocalTone.current
    if (answer != null) {
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            if (given != null && !right) Ticket(ink, Mark.WRONG, stub = { Cross(tone.ink, 26.dp) }) { Words(given, Mark.WRONG) }
            Ticket(ink, Mark.RIGHT, minHeight = 74.dp, stub = { Tick(Ink, 28.dp) }) { Words(answer, Mark.RIGHT, 25) }
        }
        return
    }
    var text by remember(key) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    fun send() { if (text.isNotBlank()) { Feel.tap(); onAnswer(Reply.Words(text.trim())) } }
    LaunchedEffect(key, enabled) { if (enabled && !aloud) runCatching { focus.requestFocus() } }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val press = rememberPress(1f)
        Raised(Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.6f), SolidColor(ink.paper), tone.lip(ink.paper), press) {
            Box(Modifier.heightIn(min = 66.dp).padding(horizontal = 18.dp), Alignment.CenterStart) {
                if (text.isEmpty()) Text(if (aloud) "Say it, or type it" else if (enabled) "Type your answer" else "No options for this one", color = tone.ink.copy(alpha = 0.62f), fontSize = 23.sp, fontWeight = FontWeight.W700)
                BasicTextField(
                    text, { text = it.take(60) }, Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Your answer" }, enabled = enabled, singleLine = true,
                    cursorBrush = SolidColor(tone.ink), textStyle = TextStyle(color = tone.ink, fontSize = 25.sp, fontWeight = FontWeight.W900, fontFamily = androidx.compose.material3.LocalTextStyle.current.fontFamily),
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, autoCorrectEnabled = false, keyboardType = if (number) KeyboardType.Number else KeyboardType.Text, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions { send() },
                )
            }
        }
        if (enabled && (!aloud || text.isNotEmpty())) BigButton("That’s my answer", enabled = text.isNotBlank()) { send() }
    }
}

/** A year, on a line with a coin that slides along it. */
@Composable
fun Sliding(key: Any, range: IntRange, given: Int?, answer: Int?, ink: Ticketing, enabled: Boolean, onAnswer: (Reply) -> Unit) {
    val tone = LocalTone.current
    val look = tone.coin()
    var year by remember(key) { mutableIntStateOf((range.first + range.last) / 2) }
    val shown = if (answer != null) given else year
    val change by rememberUpdatedState { to: Int ->
        val now = to.coerceIn(range)
        if (now != year) { if (now / 5 != year / 5) Feel.toggle(true) else Feel.tap(); year = now }
    }
    Column(Modifier.alpha(if (enabled || answer != null) 1f else 0.6f), Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            if (answer == null) Step("−", "A year earlier", ink, enabled) { change(year - 1) }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${answer ?: year}", fontSize = 66.sp, lineHeight = 68.sp, fontWeight = FontWeight.W900, letterSpacing = (-2).sp, softWrap = false)
                if (answer != null) Text(
                    if (given == null) "" else if (given == answer) "Exactly right" else "You said $given. ${abs(given - answer).let { if (it == 1) "1 year" else "$it years" }} out",
                    fontWeight = FontWeight.W700,
                )
            }
            if (answer == null) Step("+", "A year later", ink, enabled) { change(year + 1) }
        }
        Canvas(
            Modifier.fillMaxWidth().height(74.dp)
                .pointerInput(key, enabled) {
                    val pad = 24.dp.toPx()
                    fun at(x: Float) = change(range.first + ((x - pad) / (size.width - 2 * pad) * (range.last - range.first)).roundToInt())
                    if (enabled) awaitEachGesture {
                        val down = awaitFirstDown()
                        at(down.position.x); down.consume()
                        drag(down.id) { at(it.position.x); it.consume() }
                    }
                }
                .clearAndSetSemantics {
                    contentDescription = "Year"
                    stateDescription = "${answer ?: year}"
                    progressBarRangeInfo = ProgressBarRangeInfo((answer ?: year).toFloat(), range.first.toFloat()..range.last.toFloat())
                    if (enabled) setProgress { change(it.roundToInt()); true }
                },
        ) {
            val pad = 24.dp.toPx()
            val y = 28.dp.toPx()
            val span = (range.last - range.first).toFloat()
            fun x(year: Int) = pad + (size.width - 2 * pad) * (year - range.first) / span
            val step = if (span <= 60) 10 else if (span <= 120) 20 else 50
            drawLine(ink.badge.copy(alpha = 0.3f), Offset(pad, y), Offset(size.width - pad, y), 13.dp.toPx(), StrokeCap.Round)
            for (mark in range) if (mark % step == 0) drawLine(tone.ink.copy(alpha = 0.55f), Offset(x(mark), y + 15.dp.toPx()), Offset(x(mark), y + 24.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
            if (answer != null) {
                val near = Asked.leeway(answer)
                drawLine(look.face, Offset(x((answer - near).coerceIn(range)), y), Offset(x((answer + near).coerceIn(range)), y), 13.dp.toPx(), StrokeCap.Round)
                if (given != null) { drawCircle(tone.ink, 13.dp.toPx(), Offset(x(given.coerceIn(range)), y)); drawCircle(ink.paper, 9.dp.toPx(), Offset(x(given.coerceIn(range)), y)) }
                coin(look, Offset(x(answer), y), 19.dp.toPx(), outline = true)
            } else {
                drawLine(ink.badge, Offset(pad, y), Offset(x(shown!!), y), 13.dp.toPx(), StrokeCap.Round)
                coin(look, Offset(x(shown), y), 23.dp.toPx(), turn = 0f, outline = true, light = Tilt.light + x(shown) / 90f)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), Arrangement.SpaceBetween) {
            Text("${range.first}", fontWeight = FontWeight.W700)
            Text("${range.last}", fontWeight = FontWeight.W700)
        }
        if (enabled && answer == null) BigButton("I’ll say $year") { Feel.tap(); onAnswer(Reply.Number(year)) }
    }
}

@Composable
private fun Step(sign: String, about: String, ink: Ticketing, enabled: Boolean, onClick: () -> Unit) {
    val press = rememberPress(1f)
    Raised(
        Modifier.size(58.dp).clip(Corner).clickable(press.source, null, enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = about },
        SolidColor(ink.paper), LocalTone.current.lip(ink.paper), press,
    ) { Box(contentAlignment = Alignment.Center) { Text(sign, Modifier.clearAndSetSemantics { }, fontSize = 30.sp, fontWeight = FontWeight.W900) } }
}

/** Four things to tap from first to last. */
@Composable
fun Ordering(key: Any, items: List<String>, given: List<Int>?, places: List<Int>, ink: Ticketing, enabled: Boolean, asleep: Boolean, lit: Int?, numbered: Boolean, onAnswer: (Reply) -> Unit) {
    val tone = LocalTone.current
    val look = tone.coin()
    var tapped by remember(key) { mutableStateOf(emptyList<Int>()) }
    val over = places.isNotEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        items.forEachIndexed { i, item ->
            val at = tapped.indexOf(i)
            val mark = if (!over) Mark.OPEN else if (given == null) Mark.REST else if (given.indexOf(i) == places.indexOf(i)) Mark.RIGHT else Mark.WRONG
            Ticket(
                ink, if (mark == Mark.WRONG) Mark.REST else mark, enabled = enabled && !over, asleep = asleep, lit = at >= 0 && !over || lit == i, saying = if (at >= 0) "Number ${at + 1}" else null,
                onClick = {
                    Feel.toggle(at < 0)
                    // The last one can only go in one place, so it's filled in. Tapping it anyway mustn't take it out.
                    val now = if (at == items.lastIndex) tapped else if (at >= 0) tapped - i else tapped + i
                    tapped = if (at < 0 && now.size == items.size - 1) now + items.indices.first { it !in now } else now
                },
                stub = {
                    val number = if (over) places.indexOf(i) + 1 else at + 1
                    if (over) Text("$number", color = if (mark == Mark.RIGHT) Ink else ink.onBadge, fontSize = 27.sp, fontWeight = FontWeight.W900)
                    else if (at >= 0) Box(contentAlignment = Alignment.Center) {
                        Canvas(Modifier.size(42.dp)) { coin(look, center, size.width * 0.44f, outline = true) }
                        Text("$number", Modifier.pop(true), color = Ink, fontSize = 20.sp, fontWeight = FontWeight.W900)
                    }
                    // To say them in order, you need something to call them.
                    else if (numbered) Text("${i + 1}", color = ink.onBadge, fontSize = 27.sp, fontWeight = FontWeight.W900)
                    else Canvas(Modifier.size(30.dp)) { drawCircle(ink.onBadge.copy(alpha = 0.7f), size.width * 0.42f, style = Stroke(2.5.dp.toPx())) }
                },
            ) {
                Words(item, if (mark == Mark.RIGHT) mark else Mark.OPEN)
                if (over && given != null && mark == Mark.WRONG) Text("You: ${given.indexOf(i) + 1}", Modifier.padding(end = 14.dp), fontWeight = FontWeight.W700)
            }
        }
        if (enabled && !over) BigButton(if (tapped.isEmpty() && numbered) "Say or tap them in order" else if (tapped.isEmpty()) "Tap them in order" else "That’s the order", enabled = tapped.size == items.size) { onAnswer(Reply.Places(tapped)) }
    }
}

/** Two columns to join up. Each pair gets a colour and a number of its own. */
@Composable
fun Pairing(key: Any, items: List<String>, matches: List<String>, given: List<Int>?, places: List<Int>, ink: Ticketing, enabled: Boolean, asleep: Boolean, onAnswer: (Reply) -> Unit) {
    val tone = LocalTone.current
    var joined by remember(key) { mutableStateOf(emptyMap<Int, Int>()) }
    var left by remember(key) { mutableStateOf<Int?>(null) }
    var right by remember(key) { mutableStateOf<Int?>(null) }
    val over = places.isNotEmpty()
    val pairs = if (over) places.withIndex().associate { it.index to it.value } else joined
    fun join(a: Int?, b: Int?) {
        left = a; right = b
        if (a == null || b == null) return
        Feel.arrive()
        var now = joined.filterKeys { it != a }.filterValues { it != b } + (a to b)
        // The last two can only go together.
        if (now.size == items.size - 1) now = now + (items.indices.first { it !in now } to matches.indices.first { it !in now.values })
        joined = now; left = null; right = null
    }
    @Composable
    fun Tile(text: String, pair: Int?, chosen: Boolean, wrong: Boolean, modifier: Modifier, onClick: () -> Unit) {
        val press = rememberPress(1f)
        val color = pair?.let { seatColor(listOf(0, 1, 4, 3)[it % 4]) }
        val face = if (color != null) lerp(if (tone.dark) tone.wash(color) else color, ink.paper, if (tone.dark) 0f else 0.35f) else ink.paper
        Raised(
            modifier.fillMaxWidth().alpha(if (asleep || over && given == null) 0.75f else 1f).clip(Corner).clickable(press.source, null, enabled && !over, role = Role.Button, onClick = onClick)
                .semantics { if (pair != null) stateDescription = "Pair ${pair + 1}" else if (chosen) stateDescription = "Chosen" },
            SolidColor(if (chosen) tone.coin().face else face), tone.lip(face), press, deep = 4.dp, down = chosen, border = if (chosen) tone.ink else Color.Transparent,
        ) {
            Row(Modifier.heightIn(min = 62.dp).padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                // Small enough that the longest word fits across, even when the phone's text is set to its biggest.
                val fit = (255f / (text.split(' ', '-').maxOf { it.length } * LocalDensity.current.fontScale)).coerceIn(10f, 17f)
                Text(text, Modifier.weight(1f), color = if (chosen) Ink else tone.ink, fontSize = fit.sp, lineHeight = (fit + 3).sp, fontWeight = FontWeight.W700)
                if (wrong) Cross(tone.ink, 16.dp)
                else if (over && given != null && pair != null) Tick(tone.ink, 17.dp)
                else if (pair != null) Text("${pair + 1}", color = tone.ink, fontSize = 17.sp, fontWeight = FontWeight.W900)
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        for (row in items.indices) Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) {
            Tile(items[row], row.takeIf { it in pairs }, left == row, over && given != null && given[row] != places[row], Modifier.weight(1f).fillMaxHeight()) {
                Feel.tap()
                if (row in joined) joined = joined - row
                join(if (left == row) null else row, right)
            }
            val pair = pairs.entries.firstOrNull { it.value == row }?.key
            Tile(matches[row], pair, right == row, over && given != null && pair != null && given[pair] != places[pair], Modifier.weight(1f).fillMaxHeight()) {
                Feel.tap()
                if (pair != null) joined = joined - pair
                join(left, if (right == row) null else row)
            }
        }
        if (enabled && !over) BigButton(if (joined.isEmpty()) "Tap two that go together" else "Those are the pairs", enabled = joined.size == items.size) { onAnswer(Reply.Places(items.indices.map { joined.getValue(it) })) }
    }
}

/** A way of answering, as a small picture. */
@Composable
fun FormPicture(form: Form, line: Color, fill: Color, modifier: Modifier) = Canvas(modifier) {
    val w = size.width
    val h = size.height
    val pen = 2.6.dp.toPx()
    fun bar(x: Float, y: Float, to: Float, color: Color = line, thick: Float = pen * 1.7f) = drawLine(color, Offset(w * x, h * y), Offset(w * to, h * y), thick, StrokeCap.Round)
    when (form) {
        Form.CHOICE -> for (k in 0..3) { val on = k == 1; drawCircle(if (on) fill else line, pen * 1.2f, Offset(w * 0.18f, h * (0.17f + k * 0.22f))); bar(0.36f, 0.17f + k * 0.22f, 0.86f, if (on) fill else line) }
        Form.TRUTH -> {
            drawLine(fill, Offset(w * 0.08f, h * 0.52f), Offset(w * 0.2f, h * 0.7f), pen * 1.5f, StrokeCap.Round); drawLine(fill, Offset(w * 0.2f, h * 0.7f), Offset(w * 0.42f, h * 0.32f), pen * 1.5f, StrokeCap.Round)
            drawLine(line, Offset(w * 0.6f, h * 0.35f), Offset(w * 0.88f, h * 0.68f), pen * 1.5f, StrokeCap.Round); drawLine(line, Offset(w * 0.88f, h * 0.35f), Offset(w * 0.6f, h * 0.68f), pen * 1.5f, StrokeCap.Round)
        }
        Form.TYPE -> {
            drawRoundRect(line, Offset(w * 0.06f, h * 0.22f), androidx.compose.ui.geometry.Size(w * 0.88f, h * 0.56f), androidx.compose.ui.geometry.CornerRadius(pen * 2), style = Stroke(pen))
            drawLine(fill, Offset(w * 0.22f, h * 0.36f), Offset(w * 0.22f, h * 0.64f), pen * 1.3f, StrokeCap.Round); bar(0.36f, 0.5f, 0.74f)
        }
        Form.SLIDE -> { bar(0.08f, 0.5f, 0.92f); drawCircle(fill, h * 0.2f, Offset(w * 0.62f, h * 0.5f)); drawCircle(line, h * 0.2f, Offset(w * 0.62f, h * 0.5f), style = Stroke(pen * 0.8f)) }
        Form.ORDER -> for (k in 0..2) { bar(0.1f, 0.24f + k * 0.26f, 0.38f + k * 0.24f, if (k == 0) fill else line, pen * 2.6f) }
        Form.PAIRS -> for (k in 0..1) {
            val a = Offset(w * 0.16f, h * (0.28f + k * 0.44f)); val b = Offset(w * 0.84f, h * (0.72f - k * 0.44f)); val c = if (k == 0) fill else line
            drawLine(c, a, b, pen, StrokeCap.Round); drawCircle(c, pen * 2f, a); drawCircle(c, pen * 2f, b)
        }
    }
}
