package app.quid

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.quid.core.Category
import app.quid.core.Form
import app.quid.core.Host
import app.quid.core.Level
import java.util.Locale
import kotlin.math.PI
import kotlinx.coroutines.delay

fun Int.grouped(): String = String.format(Locale.UK, "%,d", this)

@Composable
fun HomeScreen(choices: Choices, ready: Boolean, unseen: Int, onChoose: (Choices) -> Unit, onStart: () -> Unit, onAbout: () -> Unit, onAloud: (Boolean) -> Unit = {}) {
    val tone = LocalTone.current
    PaperPage(
        bottom = { QuietButton("Settings", Modifier.align(Alignment.CenterHorizontally), onAbout) },
        pinned = {
            val named = choices.way == Way.SOLO || choices.name.isNotBlank()
            BigButton(
                when {
                    !ready -> "Getting the questions…"
                    choices.way == Way.SOLO -> "Start"
                    choices.way == Way.HOST -> "Host a game"
                    else -> "Find a game"
                },
                enabled = ready && named && (choices.way == Way.JOIN || choices.categories.isNotEmpty() && choices.levels.isNotEmpty() && choices.playable.isNotEmpty()), onClick = onStart,
            )
        },
    ) {
        Title()
        // Rolls to its new value as subjects come and go.
        val rolling by animateIntAsState(unseen, tween(450, easing = Motion.Swoop), label = "unseen")
        Text(
            when {
                !ready -> " "
                choices.way == Way.JOIN -> "Join a game on a phone nearby"
                choices.categories.isEmpty() -> "Choose at least one subject"
                choices.levels.isEmpty() -> "Choose at least one level"
                choices.forms.isEmpty() -> "Choose at least one way to answer"
                choices.playable.isEmpty() -> "Pairs can’t be played hands-free. Choose another way to answer."
                unseen == 0 -> "You’ve seen all of these. The oldest will come round again."
                else -> "${rolling.grouped()} questions you haven’t seen"
            },
            color = tone.soft,
        )
        Box(Modifier.padding(top = 16.dp)) { Ways(choices.way) { onChoose(choices.copy(way = it)) } }
        if (choices.way == Way.SOLO) Box(Modifier.padding(top = 10.dp)) { HandsFree(choices.aloud, onAloud) }
        if (choices.way != Way.SOLO) {
            Heading("Your name")
            NameField(choices.name) { onChoose(choices.copy(name = it)) }
        }
        if (choices.way == Way.JOIN) {
            Text(
                "The host picks the subjects and starts the game. Everyone gets the same question, and the first to buzz gets to answer.",
                Modifier.padding(top = 18.dp), color = tone.soft,
            )
            return@PaperPage
        }
        val all = choices.categories.size == Category.entries.size
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.SpaceBetween, Alignment.Bottom) {
            Heading("Subjects", Modifier.alignByBaseline())
            QuietButton(if (all) "Clear" else "Choose all", Modifier.alignByBaseline()) {
                onChoose(choices.copy(categories = if (all) emptySet() else Category.entries.toSet()))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            val across = if (LocalDensity.current.fontScale > 1.3f) 1 else 2
            for (pair in Category.entries.chunked(across)) Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                for (category in pair) {
                    val on = category in choices.categories
                    Subject(category, on, Modifier.weight(1f)) {
                        onChoose(choices.copy(categories = if (on) choices.categories - category else choices.categories + category))
                    }
                }
            }
        }
        Heading("Level")
        val stacked = LocalDensity.current.fontScale > 1.3f
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (some in Level.entries.chunked(if (stacked) 1 else 3)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (level in some) {
                    val on = level in choices.levels
                    Hardness(level, on, Modifier.weight(1f)) {
                        onChoose(choices.copy(levels = if (on) choices.levels - level else choices.levels + level))
                    }
                }
            }
        }
        Heading("Ways to answer")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (some in Form.entries.chunked(if (stacked) 2 else 3)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (form in some) {
                    val on = form in choices.forms
                    val can = !(form == Form.PAIRS && choices.handsFree)
                    Method(form, on && can, can, Modifier.weight(1f)) { onChoose(choices.copy(forms = if (on) choices.forms - form else choices.forms + form)) }
                }
            }
        }
        if (choices.handsFree) Text("Pairs needs the screen, so it’s left out while you’re hands-free.", Modifier.padding(top = 10.dp), color = tone.soft)
        Heading("Questions")
        OneOf(listOf(10, 20, 30).map { it to "$it" }, choices.count) { onChoose(choices.copy(count = it)) }
        Heading("Seconds for each")
        OneOf(listOf(10 to "10", 20 to "20", 30 to "30", 0 to "None"), choices.seconds) { onChoose(choices.copy(seconds = it)) }
    }
}

/** The coin from the icon is the Q. Tap it and it spins, and the letters drop in again. */
@Composable
private fun Title() {
    var drops by rememberSaveable { mutableIntStateOf(0) }
    val tone = LocalTone.current
    val look = tone.coin()
    val spin = remember(drops) { Animatable(if (Motion.reduced) 0f else 6 * PI.toFloat()) }
    LaunchedEffect(drops) { spin.animateTo(0f, Motion.spring(0.8f, 22f)) }
    Row(
        Modifier.clickable(remember { MutableInteractionSource() }, null) { Feel.toggle(true); drops++ }
            .clearAndSetSemantics { heading(); contentDescription = "Quid" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(104.dp)) {
            val at = Offset(size.width * 0.46f, size.height * 0.47f)
            val r = size.width * 0.41f
            coin(look, at, r, spin.value, outline = true, letter = true)
        }
        "uid".forEachIndexed { i, letter ->
            val y = remember(drops) { Animatable(if (Motion.reduced) 0f else -1f) }
            LaunchedEffect(drops) {
                delay(90L * (i + 1))
                y.animateTo(0f, Motion.spring(0.42f, 260f))
            }
            Text(
                "$letter", Modifier.graphicsLayer { translationY = y.value * 46.dp.toPx(); rotationZ = y.value * if (i % 2 == 0) 9f else -9f },
                fontSize = 104.sp, lineHeight = 104.sp, fontWeight = FontWeight.W900, letterSpacing = (-3).sp, softWrap = false,
                style = LocalTextStyle.current.copy(shadow = Shadow(look.face, Offset(with(LocalDensity.current) { 3.5.dp.toPx() }, with(LocalDensity.current) { 3.5.dp.toPx() }), 0.01f)),
            )
        }
    }
}

/** Playing alone, on this phone's game, or on someone else's. */
@Composable
private fun Ways(chosen: Way, onChoose: (Way) -> Unit) {
    val tone = LocalTone.current
    val look = tone.coin()
    Row(Modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(9.dp)) {
        for (way in Way.entries) {
            val on = way == chosen
            val press = rememberPress(1f)
            val lively by animateFloatAsState(if (on) 1f else 0f, Motion.spring(0.45f, 260f), label = "way")
            Raised(
                Modifier.weight(1f).clip(Corner).selectable(on, press.source, null, role = Role.RadioButton) { Feel.toggle(true); onChoose(way) },
                SolidColor(if (on) tone.ink else tone.slab), if (on) Color.Transparent else tone.lip(tone.slab), press, deep = 5.dp, down = on,
            ) {
                Column(Modifier.padding(top = 9.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val line = if (on) tone.back else tone.ink
                    Canvas(Modifier.size(72.dp, 42.dp)) {
                        val r = 15.dp.toPx() * (0.92f + 0.16f * lively)
                        val turn = (1 - lively) * PI.toFloat() * if (on) 1f else 0f
                        when (way) {
                            Way.SOLO -> coin(look, center, r, turn, outline = true)
                            Way.HOST -> {
                                for (k in 1..2) for (side in listOf(-1f, 1f)) drawArc(
                                    line, if (side > 0) -42f else 138f, 84f, false, Offset(center.x - r - k * 7.dp.toPx(), center.y - r - k * 7.dp.toPx()),
                                    Size((r + k * 7.dp.toPx()) * 2, (r + k * 7.dp.toPx()) * 2), if (k == 1) 0.9f else 0.45f, Stroke(2.6.dp.toPx(), cap = StrokeCap.Round),
                                )
                                coin(look, center, r, turn, outline = true)
                            }
                            Way.JOIN -> {
                                val apart = 17.dp.toPx() - 5.dp.toPx() * lively
                                coin(look, Offset(center.x - apart, center.y), r * 0.92f, turn, outline = true)
                                coin(look, Offset(center.x + apart, center.y), r * 0.92f, turn, outline = true)
                            }
                        }
                    }
                    Text(way.title, color = line, fontSize = 18.sp, fontWeight = FontWeight.W900, softWrap = false)
                }
            }
        }
    }
}

@Composable
private fun NameField(name: String, onName: (String) -> Unit) {
    val tone = LocalTone.current
    var text by rememberSaveable { mutableStateOf(name) }
    val focus = LocalFocusManager.current
    BasicTextField(
        text, { text = it.take(Host.MAX_NAME); onName(text) },
        Modifier.fillMaxWidth().clip(Corner).background(tone.slab).border(2.dp, tone.ink.copy(alpha = 0.35f), Corner).padding(horizontal = 16.dp, vertical = 14.dp)
            .semantics { contentDescription = "Your name" },
        singleLine = true, cursorBrush = SolidColor(tone.ink),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = tone.ink, fontSize = 20.sp, fontWeight = FontWeight.W700),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, autoCorrectEnabled = false, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions { focus.clearFocus() },
    )
}

/** A subject. It stands up in full colour when it's in, and lies flat and pale when it isn't. */
@Composable
private fun Subject(category: Category, on: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    val tone = LocalTone.current
    val color = tone.color(category)
    val press = rememberPress(1f)
    val lit by animateFloatAsState(if (on) 1f else 0f, Motion.spring(0.5f, 300f), label = "lit")
    // Its picture plays for a moment when it's put in.
    val play = remember { Animatable(0f) }
    LaunchedEffect(on) { if (on && !Motion.reduced) { play.snapTo(0f); play.animateTo(1f, tween(2_400, easing = LinearEasing)) } }
    val shown = lit.coerceIn(0f, 1f)
    val face = lerp(tone.slab, color, shown)
    val inks = tone.inks(category, color)
    val pale = Inks(lerp(tone.slab, tone.ink, 0.42f), lerp(tone.slab, tone.ink, 0.25f), lerp(tone.slab, tone.ink, 0.08f), lerp(tone.slab, tone.ink, 0.18f))
    Raised(
        modifier.clip(Corner).toggleable(on, press.source, null, role = Role.Checkbox) { Feel.toggle(it); onToggle() },
        Brush.linearGradient(listOf(lerp(face, Color.White, 0.28f * shown), face, lerp(face, inks.pop, 0.22f * shown))), if (on) tone.lip(color) else Color.Transparent, press, deep = 5.dp, down = !on,
        border = if (on) Color.Transparent else tone.ink.copy(alpha = 0.18f),
    ) {
        Box(Modifier.heightIn(min = 84.dp)) {
            if (tone.style.backdrop != Backdrop.PLAIN) Canvas(Modifier.matchParentSize()) {
                val middle = Offset(size.width - 34.dp.toPx(), size.height * 0.56f)
                for (k in 1..9) drawCircle(inks.deep, k * 9.dp.toPx(), middle, 0.17f * shown, Stroke(1.dp.toPx()))
            }
            Canvas(Modifier.align(Alignment.CenterEnd).padding(end = 5.dp).size(70.dp).graphicsLayer { val s = 0.86f + 0.14f * lit; scaleX = s; scaleY = s }) {
                emblem(category, Inks(lerp(pale.deep, inks.deep, shown), lerp(pale.mid, inks.mid, shown), lerp(pale.light, inks.light, shown), lerp(pale.pop, inks.pop, shown)), STILL + play.value * 2.4f)
            }
            Text(
                category.title.replace(" & ", " &\n"), Modifier.align(Alignment.CenterStart).padding(start = 13.dp, end = 72.dp, top = 8.dp, bottom = 8.dp),
                color = if (on) Ink else tone.soft, fontSize = 18.sp, lineHeight = 20.sp, fontWeight = FontWeight.W900,
            )
        }
    }
}

/** A level, with as many coins as it's hard. */
@Composable
private fun Hardness(level: Level, on: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    val tone = LocalTone.current
    val press = rememberPress(1f)
    Raised(
        modifier.clip(Corner).toggleable(on, press.source, null, role = Role.Checkbox) { Feel.toggle(it); onToggle() },
        SolidColor(if (on) tone.ink else tone.slab), if (on) Color.Transparent else tone.lip(tone.slab), press, deep = 4.dp, down = on,
    ) {
        Column(Modifier.heightIn(min = 58.dp).padding(vertical = 8.dp), Arrangement.spacedBy(5.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            val look = tone.coin()
            Canvas(Modifier.size(56.dp, 17.dp)) {
                val r = size.height / 2
                val n = level.ordinal + 1
                for (k in 0 until n) coin(look, Offset(center.x + (k - (n - 1) / 2f) * r * 1.7f, r), r * 0.88f, alpha = if (on) 1f else 0.55f, outline = on)
            }
            Text(level.title, color = if (on) tone.back else tone.ink, fontWeight = FontWeight.W700)
        }
    }
}

/** A way of answering, with a picture of it. */
@Composable
private fun Method(form: Form, on: Boolean, enabled: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    val tone = LocalTone.current
    val press = rememberPress(1f)
    val line = if (on) tone.back else tone.ink.copy(alpha = if (enabled) 1f else 0.45f)
    Raised(
        modifier.clip(Corner).toggleable(on, press.source, null, enabled, Role.Checkbox) { Feel.toggle(it); onToggle() },
        SolidColor(if (on) tone.ink else tone.slab), if (on || !enabled) Color.Transparent else tone.lip(tone.slab), press, deep = 4.dp, down = on || !enabled,
    ) {
        Column(Modifier.heightIn(min = 92.dp).padding(horizontal = 4.dp, vertical = 9.dp), Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            FormPicture(form, line, if (on) tone.coin().face else line, Modifier.size(52.dp, 36.dp))
            Text(form.title, color = line, fontSize = 16.sp, lineHeight = 18.sp, fontWeight = FontWeight.W700, textAlign = TextAlign.Center)
        }
    }
}

/** Turns on the voice. */
@Composable
private fun HandsFree(on: Boolean, onTurn: (Boolean) -> Unit) {
    val tone = LocalTone.current
    val press = rememberPress(1f)
    val line = if (on) tone.back else tone.ink
    Raised(
        Modifier.fillMaxWidth().clip(Corner).toggleable(on, press.source, null, role = Role.Switch) { Feel.toggle(it); onTurn(it) },
        SolidColor(if (on) tone.ink else tone.slab), if (on) Color.Transparent else tone.lip(tone.slab), press, deep = 5.dp, down = on,
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Bars(if (on) tone.coin().face else line, Modifier.size(44.dp, 34.dp)) { if (on) 0.6f else 0f }
            Column(Modifier.weight(1f)) {
                Text("Hands-free", color = line, fontSize = 19.sp, fontWeight = FontWeight.W900)
                Text(if (on) "Quid reads aloud, and you say your answers" else "Play with your voice", color = line, fontSize = 16.sp, lineHeight = 20.sp)
            }
            if (on) Tick(line, 24.dp)
        }
    }
}

/** A setting that's on or off. */
@Composable
private fun Turn(title: String, about: String, on: Boolean, onTurn: (Boolean) -> Unit) {
    val tone = LocalTone.current
    Row(
        Modifier.fillMaxWidth().padding(top = 18.dp).clip(Corner).toggleable(on, role = Role.Switch) { Feel.toggle(it); onTurn(it) },
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.W700)
            Text(about, color = tone.soft)
        }
        Switch(
            on, onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedTrackColor = tone.ink, checkedThumbColor = tone.back, uncheckedTrackColor = Color.Transparent, uncheckedBorderColor = tone.soft, uncheckedThumbColor = tone.soft),
        )
    }
}

@Composable
fun AboutScreen(
    choices: Choices, total: Int, seenAny: Boolean, removed: Int,
    onChoose: (Choices) -> Unit, onForget: () -> Unit, onRestore: () -> Unit, onSend: () -> Unit, onLook: () -> Unit, onBack: () -> Unit, onHear: () -> Unit = {},
) {
    val tone = LocalTone.current
    var asking by remember { mutableStateOf(false) }
    PaperPage(bottom = { BigButton("Done", onClick = onBack) }) {
        Text("Settings", Modifier.semantics { heading() }, fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.W900)
        val press = rememberPress(1f)
        val look = tone.coin()
        Raised(Modifier.fillMaxWidth().padding(top = 18.dp).clip(Corner).clickable(press.source, null, role = Role.Button) { Feel.tap(); onLook() }, SolidColor(tone.slab), tone.lip(tone.slab), press) {
            Row(Modifier.padding(16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Canvas(Modifier.size(58.dp)) { coin(look, center, size.width * 0.43f, outline = true) }
                Column(Modifier.weight(1f)) {
                    Text("Make it yours", fontSize = 20.sp, fontWeight = FontWeight.W900)
                    Text("Themes, colours, patterns, movement and your buzzer", color = tone.soft)
                }
            }
        }
        Heading("Vibration")
        OneOf(listOf(0 to "Off", 1 to "Light", 2 to "Full"), choices.vibration) { onChoose(choices.copy(vibration = it)); Feel.right() }
        Turn("Sounds", "Not while your phone is on silent or vibrate.", choices.sounds) { onChoose(choices.copy(sounds = it)) }

        Heading("Quid’s voice")
        OneOf(Speaker.entries.map { it to it.title }, choices.speaker) { onChoose(choices.copy(speaker = it)); onHear() }
        Heading("How quickly it speaks")
        OneOf(Pace.entries.map { it to it.title }, choices.pace) { onChoose(choices.copy(pace = it)); onHear() }

        Heading("What you’ve seen")
        Text("There are ${total.grouped()} questions. Quid notes which ones this phone has shown, so they don’t come back until you’ve been through the rest.", color = tone.soft)
        if (seenAny) QuietButton("Forget what I’ve seen") { asking = true }

        Heading("Removed questions")
        Text(
            when (removed) {
                0 -> "After any question you can remove it for good. Those are listed here."
                1 -> "You’ve removed 1 question."
                else -> "You’ve removed ${removed.grouped()} questions."
            },
            color = tone.soft,
        )
        if (removed > 0) Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            QuietButton("Put them back", onClick = onRestore)
            QuietButton("Share the list", onClick = onSend)
        }

        Heading("Privacy")
        Text(
            "Quid doesn’t have Android’s internet permission, so it can’t go online. In a game with buzzers, the phones connect straight " +
                "to each other over Bluetooth, encrypted. The host’s phone is told your name and which questions you’ve seen, so that " +
                "nobody gets a repeat, and forgets them when the game closes. When you play hands-free, this phone turns what it hears " +
                "into words by itself. The sound is never saved, and the microphone is off whenever Quid isn’t waiting for you to speak.",
            color = tone.soft,
        )

        Heading("Credits")
        Text(
            "Many questions were made from Wikipedia, OpenTriviaQA and goodbooks-10k, which are shared under Creative Commons " +
                "Attribution-ShareAlike licences, and from mledoze/countries, under the Open Database License. They were chosen, " +
                "reworded and corrected for Quid, and are shared the same way at github.com/StoicStrides/Quiz. Others were made from " +
                "GeoNames (CC BY 4.0), Pantheon, OurAirports, TidyTuesday, Periodic-Table-JSON, corpora and WordNet 3.1, " +
                "copyright Princeton University. Film questions use data from TMDB, which hasn’t endorsed or certified Quid. " +
                "Quid speaks with Kokoro by hexgrad. It listens with a Zipformer model from the k2 project, Parakeet by NVIDIA (CC BY 4.0) and Silero VAD. " +
                "They all run on this phone, in sherpa-onnx. The typeface is Gabarito by The Gabarito Project Authors, under the SIL Open Font License 1.1.",
            color = tone.soft,
        )
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("Forget what you’ve seen?") },
        text = { Text("Questions you’ve had before can come up again straight away.") },
        confirmButton = { QuietButton("Forget") { asking = false; onForget() } },
        dismissButton = { QuietButton("Cancel") { asking = false } },
    )
}
