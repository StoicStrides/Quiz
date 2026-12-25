package app.quid

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.quid.core.Game
import app.quid.core.Move
import app.quid.core.Stage
import app.quid.core.View
import kotlinx.coroutines.delay

/** Ink-coloured text in Quid's typeface, unless something says otherwise. */
@Composable
fun Shown(content: @Composable () -> Unit) = CompositionLocalProvider(
    LocalContentColor provides LocalTone.current.ink,
    LocalTextStyle provides MaterialTheme.typography.bodyLarge,
    content = content,
)

/** Which screen is up, with what it showed last, so that it can finish leaving once that has gone. */
private data class Scene(val kind: String, val game: Game? = null, val view: View? = null)

@Composable
fun QuidApp(model: QuidModel, party: PartyModel) = Shown {
    Tilt.Watch(on = !Motion.calm && !Motion.reduced)
    var about by rememberSaveable { mutableStateOf(false) }
    var styling by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    val game = model.game
    val view = party.view
    val scene = when {
        game != null -> Scene(if (game.over) "score" else "game", game)
        party.step == Step.LOOKING || party.step == Step.JOINING -> Scene("looking")
        party.step == Step.ENDED -> Scene("ended")
        party.step != Step.OFF && view != null -> Scene(
            when (view.stage) { Stage.LOBBY -> "lobby"; Stage.OVER -> "table"; else -> "party" }, view = view,
        )
        styling -> Scene("look")
        about -> Scene("settings")
        else -> Scene("home")
    }
    val choices = model.choices
    val nearby = rememberNearby {
        if (choices.way == Way.HOST) party.host(choices.name, model.seen) else party.look(choices.name) { model.seen }
    }

    if (game != null && !game.over) Clock(running = game.limitMs != null && game.shown == null && !leaving, question = game.index, onWait = { model.play(Move.Wait(it)) })
    // Every phone notes what it has shown, whoever is hosting.
    LaunchedEffect(view?.id, view?.turn?.game) { view?.id?.takeIf { it.isNotEmpty() }?.let(model::saw) }

    when (scene.kind) {
        "home" -> {}
        "look" -> BackHandler { styling = false }
        "settings" -> BackHandler { about = false }
        "score" -> BackHandler { model.leave() }
        "game", "party", "lobby", "table" -> BackHandler { leaving = true }
        else -> BackHandler { party.leave() }
    }

    AnimatedContent(
        scene, contentKey = { it.kind }, label = "scene",
        transitionSpec = {
            if (Motion.reduced) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
            else (fadeIn(tween(240, delayMillis = 60)) + scaleIn(tween(340, easing = Motion.Swoop), 0.94f)) togetherWith fadeOut(tween(140))
        },
    ) { now ->
        when (now.kind) {
            "game" -> now.game!!.let { g -> GameScreen(g, g.asked.question.id in model.removed, model::play) { model.setRemoved(g.asked.question.id, it) } }
            "score" -> ScoreScreen(now.game!!, onAgain = { Feel.begin(); model.start() }, onHome = model::leave)
            "looking" -> LookingScreen(party.games, party.joining, party.problem, party::join, party::leave)
            "ended" -> EndedScreen(party.refusal, party::leave)
            "lobby" -> LobbyScreen(now.view!!, party.problem, onStart = { party.begin(model) }, party::remove, onLeave = { leaving = true })
            "party" -> now.view!!.let { v ->
                PartyScreen(
                    v, party.step == Step.LOST, v.id in model.removed,
                    party::buzz, party::answer, party::pass, { party.next() }, { model.setRemoved(v.id, it) },
                )
            }
            "table" -> TableScreen(now.view!!, onAgain = { party.begin(model) }, onLobby = { party.lobby() }, onLeave = { leaving = true })
            "look" -> LookScreen(choices, model::choose) { styling = false }
            "settings" -> {
                val context = LocalContext.current
                AboutScreen(
                    choices, model.total, model.seenAny, model.removed.size,
                    model::choose, model::forgetSeen, model::restoreRemoved,
                    onSend = {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, model.removedAsText())
                        context.startActivity(Intent.createChooser(send, null))
                    },
                    onLook = { styling = true }, onBack = { about = false },
                )
            }
            else -> HomeScreen(
                choices, model.ready, model.unseen, model::choose,
                onStart = { if (choices.way == Way.SOLO) { Feel.begin(); model.start() } else nearby() }, onAbout = { about = true },
            )
        }
    }

    if (leaving) {
        val inParty = game == null
        val hosting = inParty && party.hosting
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text(if (hosting) "Close this game?" else if (inParty) "Leave this game?" else "Stop this game?") },
            text = { Text(if (hosting) "It ends for everyone." else if (inParty) "You can join again while it’s still open." else "Your score so far won’t be kept.") },
            confirmButton = { QuietButton(if (hosting) "Close" else if (inParty) "Leave" else "Stop") { leaving = false; if (inParty) party.leave() else model.leave() } },
            dismissButton = { QuietButton("Keep playing") { leaving = false } },
        )
        LaunchedEffect(scene.kind) { if (scene.kind == "home" || scene.kind == "ended") leaving = false }
    }
}

private fun PartyModel.begin(model: QuidModel) {
    Feel.begin()
    start(model.pool, model.choices.count, model.choices.seconds.takeIf { it > 0 }?.times(1000L))
}

/** Asks for what the buzzers need, and only then: Android's "Nearby devices" permission, and Bluetooth to be on. */
@Composable
private fun rememberNearby(onReady: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val needed = remember { arrayOf(Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN) }
    var refused by remember { mutableStateOf(false) }
    val turnOn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) onReady() }
    fun go() {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || adapter.isEnabled) onReady() else turnOn.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { got -> if (got.values.all { it }) go() else refused = true }
    if (refused) AlertDialog(
        onDismissRequest = { refused = false },
        title = { Text("Quid needs to find the other phones") },
        text = { Text("Allow “Nearby devices” in Quid’s permissions. It’s only used to connect the players’ phones to each other.") },
        confirmButton = {
            QuietButton("Open settings") {
                refused = false
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            }
        },
        dismissButton = { QuietButton("Not now") { refused = false } },
    )
    return { if (needed.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) go() else ask.launch(needed) }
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
