package app.quid

import android.content.Intent
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.quid.core.Move
import kotlinx.coroutines.delay

/** Ink-coloured text in Quid's typeface, unless something says otherwise. */
@Composable
fun Shown(content: @Composable () -> Unit) = CompositionLocalProvider(
    LocalContentColor provides LocalTone.current.ink,
    LocalTextStyle provides MaterialTheme.typography.bodyLarge,
    content = content,
)

@Composable
fun QuidApp(model: QuidModel) = Shown {
    val game = model.game
    var about by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }

    when {
        game != null && game.over -> {
            BackHandler { model.leave() }
            ScoreScreen(game, onAgain = model::start, onHome = model::leave)
        }
        game != null -> {
            Clock(running = game.limitMs != null && game.shown == null && !leaving, question = game.index, onWait = { model.play(Move.Wait(it)) })
            BackHandler { leaving = true }
            val id = game.asked.question.id
            GameScreen(game, id in model.removed, model::play) { model.setRemoved(id, it) }
            if (leaving) AlertDialog(
                onDismissRequest = { leaving = false },
                title = { Text("Stop this game?") },
                text = { Text("Your score so far won’t be kept.") },
                confirmButton = { QuietButton("Stop") { leaving = false; model.leave() } },
                dismissButton = { QuietButton("Keep playing") { leaving = false } },
            )
        }
        about -> {
            BackHandler { about = false }
            val context = LocalContext.current
            AboutScreen(
                model.choices, model.checkedCount, model.extraCount, model.seenAny, model.removed.size,
                model::choose, model::forgetSeen, model::restoreRemoved,
                onSend = {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, model.removedAsText())
                    context.startActivity(Intent.createChooser(send, null))
                },
                onBack = { about = false },
            )
        }
        else -> HomeScreen(model.choices, model.ready, model.unseen, model::choose, model::start) { about = true }
    }
}

/** Counts down only while the question can be seen, so a phone call doesn't cost you the answer. */
@Composable
private fun Clock(running: Boolean, question: Int, onWait: (Long) -> Unit) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(running, question, owner) {
        if (running) owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = SystemClock.elapsedRealtime()
            while (true) {
                delay(50)
                val now = SystemClock.elapsedRealtime()
                onWait(now - last)
                last = now
            }
        }
    }
}
