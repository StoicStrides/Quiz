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
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.quid.core.Game
import app.quid.core.Move
import app.quid.core.Stage
import app.quid.core.View
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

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
        game != null -> Scene(if (game.over) "score" else if (game.rest != null) "mini" else "game", game)
        party.step == Step.LOOKING || party.step == Step.JOINING -> Scene("looking")
        party.step == Step.ENDED -> Scene("ended")
        party.step != Step.OFF && view != null -> Scene(
            when (view.stage) { Stage.LOBBY -> "lobby"; Stage.OVER -> "table"; Stage.BONUS, Stage.MARKED -> "partymini"; else -> "party" }, view = view,
        )
        styling -> Scene("look")
        about -> Scene("settings")
        else -> Scene("home")
    }
    val choices = model.choices
    val nearby = rememberAllowed(NEARBY, "Quid needs to find the other phones", "Allow “Nearby devices” in Quid’s permissions. It’s only used to connect the players’ phones to each other.", bluetooth = true) {
        if (choices.way == Way.HOST) party.host(choices.name, choices.title, choices.picture, model.seen) else party.look(choices.name) { model.seen }
    }

    val begin = { Feel.begin(); model.start() }
    val aloud = rememberAllowed(MICROPHONE, HEAR, HEARD) { begin() }
    val listen = rememberAllowed(MICROPHONE, HEAR, HEARD) { model.choose(model.choices.copy(aloud = true)) }
    val master = model.quizmaster?.takeIf { game != null }
    if (master != null && game != null) Aloud(master, game, paused = leaving) { said ->
        when (said) {
            is Said.Play -> model.play(said.move)
            Said.Again -> begin()
            Said.Leave -> model.leave()
        }
    }

    // Reading aloud doesn't use up your time, and nor does working out what you said.
    if (game != null && !game.over) Clock(running = game.rest == null && game.limitMs != null && game.shown == null && !leaving && master?.waiting != false, question = game.index, onWait = { model.play(Move.Wait(it)) })
    // Every phone notes what it has shown, whoever is hosting.
    LaunchedEffect(view?.id, view?.turn?.game) { view?.id?.takeIf { it.isNotEmpty() }?.let(model::saw) }

    when (scene.kind) {
        "home" -> {}
        "look" -> BackHandler { styling = false }
        "settings" -> BackHandler { about = false; model.quiet() }
        "score" -> BackHandler { model.leave() }
        "game", "party", "lobby", "table", "mini", "partymini" -> BackHandler { leaving = true }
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
            "game" -> now.game!!.let { g ->
                GameScreen(
                    g, g.asked.question.id in model.removed, model::play, { model.setRemoved(g.asked.question.id, it) }, master?.reading,
                    master?.let { m -> { VoiceBar(m.talk, { m.level }, m.heard, answered = g.shown != null, cutIn = m.cutIn) } },
                )
            }
            "mini" -> now.game!!.let { g ->
                // It's still on the screen for a moment while it goes.
                val rest = g.rest ?: return@let
                val points = rest.points
                val bar: @Composable () -> Unit = { master?.let { m -> VoiceBar(m.talk, { m.level }, m.heard, answered = points != null, cutIn = m.cutIn) } }
                if (points != null) MiniResult(rest.bonus, listOf(Placing("You", 0, rest.marks[QuidModel.ME], points[QuidModel.ME] ?: 0, true)), roll = true) {
                    bar()
                    BigButton("Next round", Modifier.padding(top = 12.dp)) { model.play(Move.Next) }
                } else if (master != null) SpokenFirst(rest.bonus, master.duel, master.reading, master.chosen, bar)
                else MiniScreen(rest.bonus, rest.marks[QuidModel.ME], null) { model.play(Move.Mark(QuidModel.ME, it)) }
            }
            "partymini" -> PartyMini(now.view!!, party::mark) { party.next() }
            "score" -> ScoreScreen(now.game!!, onAgain = begin, onHome = model::leave, voice = master?.let { m -> { VoiceBar(m.talk, { m.level }, m.heard, answered = true, over = true) } })
            "looking" -> LookingScreen(party.games, party.joining, party.problem, party::join, party::leave)
            "ended" -> EndedScreen(party.refusal, party.exchange, party::getUpdate, party::leave)
            "lobby" -> LobbyScreen(now.view!!, party.problem ?: party.exchange.behind.takeIf { it.isNotEmpty() }?.let { "${names(it.toList())} can get this version of Quid from your phone." }, onStart = { party.begin(model) }, party::remove, onLeave = { leaving = true })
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
                    onLook = { styling = true }, onBack = { about = false; model.quiet() }, onHear = model::sample,
                )
            }
            else -> HomeScreen(
                choices, model.ready, model.unseen, model::choose,
                onStart = { if (choices.handsFree) aloud() else if (choices.way == Way.SOLO) begin() else nearby() }, onAbout = { about = true },
                onAloud = { if (it) listen() else model.choose(choices.copy(aloud = false)) },
            )
        }
    }

    // Not in the middle of a game, unless it's one that's being put together.
    if (!leaving && scene.kind in CALM) Updating(party.exchange.update, party::getUpdate, party::stopUpdate)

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
    Feel.warm()
    start(model.pool, model.choices.count, model.choices.seconds.takeIf { it > 0 }?.times(1000L), model.choices.playable, model.choices.playableMinis, model.truths())
}

private val CALM = setOf("home", "settings", "looking", "lobby", "table", "ended")
private val NEARBY = arrayOf(Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
private val MICROPHONE = arrayOf(Manifest.permission.RECORD_AUDIO)
private const val HEAR = "Quid needs to hear you"
private const val HEARD = "Allow the microphone in Quid’s permissions. What it hears is turned into words on this phone. It’s never saved, and never sent anywhere."

/** Asks for [needed] at the moment that it's needed, and not before. With [bluetooth], that has to be switched on too. */
@Composable
private fun rememberAllowed(needed: Array<String>, why: String, how: String, bluetooth: Boolean = false, onReady: () -> Unit): () -> Unit {
    val context = LocalContext.current
    var refused by remember { mutableStateOf(false) }
    val turnOn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) onReady() }
    fun go() {
        val adapter = if (!bluetooth) null else context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || adapter.isEnabled) onReady() else turnOn.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { got -> if (got.values.all { it }) go() else refused = true }
    if (refused) AlertDialog(
        onDismissRequest = { refused = false },
        title = { Text(why) },
        text = { Text(how) },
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

/** Has [master] play this moment of the game out loud, for as long as it can be seen. */
@Composable
private fun Aloud(master: Quizmaster, game: Game, paused: Boolean, onSaid: (Said) -> Unit) {
    val owner = LocalLifecycleOwner.current
    val now by rememberUpdatedState(game)
    val said by rememberUpdatedState(onSaid)
    LaunchedEffect(master, game.questions, game.index, game.shown != null, game.over, game.rest != null, game.rest?.points != null, paused, owner) {
        if (!paused) owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            withContext(Dispatchers.Default) { master.turn(now) }?.let { said(it) }
        }
    }
    if (paused) LaunchedEffect(master) { master.rest() }
    DisposableEffect(master, owner) {
        val watch = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) master.rest() }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch) }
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
