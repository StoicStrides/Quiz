package app.quid

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.quid.core.Category
import java.util.Locale

fun Int.grouped(): String = String.format(Locale.UK, "%,d", this)

@Composable
fun HomeScreen(choices: Choices, ready: Boolean, unseen: Int, onChoose: (Choices) -> Unit, onStart: () -> Unit, onAbout: () -> Unit) {
    val tone = LocalTone.current
    Page(
        Modifier.background(tone.back),
        bottom = {
            BigButton(if (ready) "Start" else "Getting the questions…", enabled = ready && choices.categories.isNotEmpty(), onClick = onStart)
            QuietButton("Questions and privacy", Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp), onAbout)
        },
    ) {
        Text(
            "Quid", Modifier.offset(x = (-4).dp).semantics { heading() },
            fontSize = 92.sp, lineHeight = 92.sp, fontWeight = FontWeight.W900, letterSpacing = (-3).sp,
        )
        Text(
            when {
                !ready -> " "
                choices.categories.isEmpty() -> "Choose at least one subject"
                unseen == 0 -> "You’ve seen all of these. The oldest will come round again."
                else -> "${unseen.grouped()} questions you haven’t seen"
            },
            color = tone.soft,
        )
        val all = choices.categories.size == Category.entries.size
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.SpaceBetween, Alignment.Bottom) {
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
                    Subject(category, on, Modifier.weight(1f)) {
                        onChoose(choices.copy(categories = if (on) choices.categories - category else choices.categories + category))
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

@Composable
private fun Subject(category: Category, on: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    val tone = LocalTone.current
    val ink = if (on) Color(0xFF1A1512) else tone.soft
    Surface(
        modifier.clip(Corner).toggleable(on, role = Role.Checkbox) { onToggle() },
        shape = Corner, color = if (on) category.color else Color.Transparent, contentColor = ink,
        border = BorderStroke(1.5.dp, if (on) category.color else tone.ink.copy(alpha = 0.3f)),
    ) {
        Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 14.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(category.title, Modifier.weight(1f), fontWeight = FontWeight.W700)
            if (on) Tick(ink, 16.dp)
        }
    }
}

@Composable
fun AboutScreen(
    choices: Choices, checked: Int, extra: Int, seenAny: Boolean, removed: Int,
    onChoose: (Choices) -> Unit, onForget: () -> Unit, onRestore: () -> Unit, onSend: () -> Unit, onBack: () -> Unit,
) {
    val tone = LocalTone.current
    var asking by remember { mutableStateOf(false) }
    Page(Modifier.background(tone.back), bottom = { BigButton("Done", onClick = onBack) }) {
        Text("Questions and privacy", Modifier.semantics { heading() }, fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.W900)

        Row(
            Modifier.fillMaxWidth().padding(top = 18.dp).clip(Corner)
                .toggleable(choices.extra, role = Role.Switch) { onChoose(choices.copy(extra = it)) },
            Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Add unchecked questions", fontWeight = FontWeight.W700)
                Text("There are ${checked.grouped()} checked questions. This adds ${extra.grouped()} more that nobody has read, so some will be odd or wrong.", color = tone.soft)
            }
            Switch(
                choices.extra, onCheckedChange = null,
                colors = SwitchDefaults.colors(checkedTrackColor = tone.ink, checkedThumbColor = tone.back, uncheckedTrackColor = Color.Transparent, uncheckedBorderColor = tone.soft, uncheckedThumbColor = tone.soft),
            )
        }

        Heading("What you’ve seen")
        Text("Quid notes which questions this phone has shown, so they don’t come back until you’ve been through the rest.", color = tone.soft)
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
        Text("Quid works entirely on this phone. It doesn’t have Android’s internet permission, so it can’t go online or send anything to anyone.", color = tone.soft)

        Heading("Credits")
        Text(
            "Some questions come from OpenTriviaQA (github.com/uberspot/OpenTriviaQA), used under the Creative Commons " +
                "Attribution-ShareAlike 4.0 licence. Many were reworded, corrected or left out. The typeface is Gabarito by " +
                "The Gabarito Project Authors, under the SIL Open Font License 1.1.",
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
