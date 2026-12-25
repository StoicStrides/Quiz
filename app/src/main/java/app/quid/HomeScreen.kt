package app.quid

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.quid.core.Category
import app.quid.core.Host
import app.quid.core.Level
import java.util.Locale
import kotlinx.coroutines.delay

fun Int.grouped(): String = String.format(Locale.UK, "%,d", this)

@Composable
fun HomeScreen(choices: Choices, ready: Boolean, unseen: Int, onChoose: (Choices) -> Unit, onStart: () -> Unit, onAbout: () -> Unit) {
    val tone = LocalTone.current
    Page(
        Modifier.background(tone.back),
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
                enabled = ready && named && (choices.way == Way.JOIN || choices.categories.isNotEmpty() && choices.levels.isNotEmpty()), onClick = onStart,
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
                unseen == 0 -> "You’ve seen all of these. The oldest will come round again."
                else -> "${rolling.grouped()} questions you haven’t seen"
            },
            color = tone.soft,
        )
        Column(Modifier.padding(top = 18.dp)) { OneOf(Way.entries.map { it to it.title }, choices.way) { onChoose(choices.copy(way = it)) } }
        if (choices.way != Way.SOLO) {
            Heading("Your name")
            NameField(choices.name) { onChoose(choices.copy(name = it)) }
        }
        if (choices.way == Way.JOIN) {
            Text(
                "The host picks the subjects and starts the game. Everyone gets the same question, and the first to buzz gets to answer.",
                Modifier.padding(top = 18.dp), color = tone.soft,
            )
            return@Page
        }
        val all = choices.categories.size == Category.entries.size
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.SpaceBetween, Alignment.Bottom) {
            Heading("Subjects", Modifier.alignByBaseline())
            QuietButton(if (all) "Clear" else "Choose all", Modifier.alignByBaseline()) {
                onChoose(choices.copy(categories = if (all) emptySet() else Category.entries.toSet()))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val across = if (LocalDensity.current.fontScale > 1.3f) 1 else 2
            for (pair in Category.entries.chunked(across)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (category in pair) {
                    val on = category in choices.categories
                    Pick(category.title, tone.color(category), Ink, on, Modifier.weight(1f)) {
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
                    Pick(level.title, tone.ink, tone.back, on, Modifier.weight(1f)) {
                        onChoose(choices.copy(levels = if (on) choices.levels - level else choices.levels + level))
                    }
                }
            }
        }
        Heading("Questions")
        OneOf(listOf(10, 20, 30).map { it to "$it" }, choices.count) { onChoose(choices.copy(count = it)) }
        Heading("Seconds for each")
        OneOf(listOf(10 to "10", 20 to "20", 30 to "30", 0 to "None"), choices.seconds) { onChoose(choices.copy(seconds = it)) }
    }
}

/** The letters drop in one after another. Tap them and they do it again. */
@Composable
private fun Title() {
    var drops by rememberSaveable { mutableIntStateOf(0) }
    Row(
        Modifier.offset(x = (-4).dp).clickable(remember { MutableInteractionSource() }, null) { Feel.toggle(true); drops++ }
            .clearAndSetSemantics { heading(); contentDescription = "Quid" },
    ) {
        "Quid".forEachIndexed { i, letter ->
            val y = remember(drops) { Animatable(if (Motion.reduced) 0f else -1f) }
            LaunchedEffect(drops) {
                delay(60L * i)
                y.animateTo(0f, Motion.spring(0.42f, 260f))
            }
            Text(
                "$letter", Modifier.graphicsLayer { translationY = y.value * 46.dp.toPx(); rotationZ = y.value * if (i % 2 == 0) 9f else -9f },
                fontSize = 92.sp, lineHeight = 92.sp, fontWeight = FontWeight.W900, letterSpacing = (-3).sp,
            )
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
        Modifier.fillMaxWidth().border(1.5.dp, tone.ink.copy(alpha = 0.3f), Corner).padding(horizontal = 16.dp, vertical = 14.dp)
            .semantics { contentDescription = "Your name" },
        singleLine = true, cursorBrush = SolidColor(tone.ink),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = tone.ink, fontSize = 20.sp, fontWeight = FontWeight.W700),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, autoCorrectEnabled = false, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions { focus.clearFocus() },
    )
}

/** A subject or a level, which can be on or off whatever the others are. */
@Composable
private fun Pick(title: String, color: Color, onColor: Color, on: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    val tone = LocalTone.current
    val ink = if (on) onColor else tone.soft
    val press = rememberPress(0.93f)
    val fill by animateColorAsState(color.copy(alpha = if (on) 1f else 0f), tween(200), label = "fill")
    Surface(
        modifier.then(press.shrink()).clip(Corner).toggleable(on, press.source, LocalIndication.current, role = Role.Checkbox) { Feel.toggle(it); onToggle() },
        shape = Corner, color = fill, contentColor = ink,
        border = BorderStroke(1.5.dp, if (on) color else tone.ink.copy(alpha = 0.3f)),
    ) {
        Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 14.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), fontWeight = FontWeight.W700)
            if (on) Tick(ink, 16.dp)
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
    onChoose: (Choices) -> Unit, onForget: () -> Unit, onRestore: () -> Unit, onSend: () -> Unit, onLook: () -> Unit, onBack: () -> Unit,
) {
    val tone = LocalTone.current
    var asking by remember { mutableStateOf(false) }
    Page(Modifier.background(tone.back), bottom = { BigButton("Done", onClick = onBack) }) {
        Text("Settings", Modifier.semantics { heading() }, fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.W900)
        val press = rememberPress(0.96f)
        Surface({ Feel.tap(); onLook() }, press.shrink().fillMaxWidth().padding(top = 18.dp), shape = Corner, color = tone.slab, contentColor = tone.ink, interactionSource = press.source) {
            Row(Modifier.padding(16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                val look = tone.coin()
                Canvas(Modifier.size(44.dp)) { coin(look, center, size.width * 0.44f, outline = true) }
                Column(Modifier.weight(1f)) {
                    Text("Make it yours", fontSize = 19.sp, fontWeight = FontWeight.W700)
                    Text("Themes, colours, movement and your buzzer", color = tone.soft)
                }
            }
        }
        Heading("Vibration")
        OneOf(listOf(0 to "Off", 1 to "Light", 2 to "Full"), choices.vibration) { onChoose(choices.copy(vibration = it)); Feel.right() }
        Turn("Sounds", "Not while your phone is on silent or vibrate.", choices.sounds) { onChoose(choices.copy(sounds = it)) }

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
                "nobody gets a repeat, and forgets them when the game closes.",
            color = tone.soft,
        )

        Heading("Credits")
        Text(
            "Many questions were made from Wikipedia, OpenTriviaQA and goodbooks-10k, which are shared under Creative Commons " +
                "Attribution-ShareAlike licences, and from mledoze/countries, under the Open Database License. They were chosen, " +
                "reworded and corrected for Quid, and are shared the same way at github.com/StoicStrides/Quiz. Others were made from " +
                "GeoNames (CC BY 4.0), Pantheon, OurAirports, TidyTuesday, Periodic-Table-JSON, corpora and WordNet 3.1, " +
                "copyright Princeton University. Film questions use data from TMDB, which hasn’t endorsed or certified Quid. " +
                "The typeface is Gabarito by The Gabarito Project Authors, under the SIL Open Font License 1.1.",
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
