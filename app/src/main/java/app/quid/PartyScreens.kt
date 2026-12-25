package app.quid

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.quid.core.Category
import app.quid.core.Game
import app.quid.core.Exchange
import app.quid.core.Host
import app.quid.core.Prize
import app.quid.core.Refusal
import app.quid.core.Reply
import app.quid.core.Seat
import app.quid.core.Stage
import app.quid.core.Turn
import app.quid.core.View
import java.util.Locale
import kotlin.math.PI
import kotlinx.coroutines.delay

/** A player's own colour. */
@Composable
private fun Dot(seat: Int, size: Dp) = Box(Modifier.size(size).clip(CircleShape).background(seatColor(seat)).border(1.5.dp, Ink.copy(alpha = 0.5f), CircleShape))

fun names(those: List<String>) = if (those.size < 2) those.joinToString() else those.dropLast(1).joinToString() + " and " + those.last()

/** 84 becomes 0.08. */
private fun seconds(ms: Long) = String.format(Locale.UK, if (ms < 10) "%.3f" else "%.2f", ms / 1000.0)

fun number(n: Int, one: String) = if (n == 1) "1 $one" else "$n ${one}s"

/** A coin that goes on turning while something is being waited for. */
@Composable
private fun TurningCoin(size: Dp) {
    val turn by rememberInfiniteTransition(label = "coin").animateFloat(0f, 2 * PI.toFloat(), infiniteRepeatable(tween(1_700, easing = LinearEasing)), label = "turn")
    val look = LocalTone.current.coin()
    Canvas(Modifier.size(size)) { coin(look, center, this.size.width * 0.44f, if (Motion.reduced) 0f else turn, outline = true) }
}

/** What can go on a game's coin instead of its number. Their places matter: phones only send each other the number of the one that's chosen. */
val PICTURES: List<String> = "🎄 🎅 ⛄ 🎁 🦌 🔔 🎉 🎂 👑 🏆 💎 🔥 🌈 ⭐ 🚀 🌍 🧠 💡 🎲 🎸 🎮 ⚽ 🍕 🍺 ☕ 🍰 🐶 🐱 🦊 🐸 🐧 🦄 🦖 🐙 🦁 🐝 😎 🤓 👻 🤖 👽 🏴‍☠️ ❤️ 🌻".split(" ")

/** A game's coin, with its number or a picture. It spins to a stop. [picture] is 0 for the number, then the ten subjects, then [PICTURES]. */
@Composable
fun GameCoin(number: Int?, picture: Int, size: Dp, spin: Boolean = true) {
    val turn = remember(number, picture) { Animatable(if (Motion.reduced || !spin) 0f else 4 * PI.toFloat()) }
    val tone = LocalTone.current
    val look = tone.coin()
    LaunchedEffect(number, picture) { turn.animateTo(0f, Motion.spring(0.75f, 28f)) }
    Box(Modifier.size(size), Alignment.Center) {
        val there = Modifier.graphicsLayer { alpha = (1f - turn.value * 0.8f).coerceIn(0f, 1f) }
        val subject = Category.entries.getOrNull(picture - 1)
        Canvas(Modifier.fillMaxSize()) { coin(look, center, this.size.width * 0.44f, turn.value, outline = true) }
        when {
            subject != null -> Canvas(there.size(size * 0.56f)) { emblem(subject, tone.inks(subject, tone.color(subject)), STILL) }
            picture > 0 -> Text(PICTURES.getOrElse(picture - 1 - Category.entries.size) { "⭐" }, there.clearAndSetSemantics { }, fontSize = with(LocalDensity.current) { (size * 0.42f).toSp() }, softWrap = false)
            else -> Text(number?.toString() ?: "?", there, color = Ink, fontSize = with(LocalDensity.current) { (size * 0.27f).toSp() }, fontWeight = FontWeight.W900, letterSpacing = (-1).sp, softWrap = false)
        }
    }
}

// --- Before the game ---

@Composable
fun LookingScreen(games: List<Found>, joining: Found?, problem: String?, onJoin: (Found) -> Unit, onLeave: () -> Unit) {
    val tone = LocalTone.current
    LaunchedEffect(games.size) { if (games.isNotEmpty()) Feel.arrive() }
    PaperPage(bottom = { QuietButton("Cancel", Modifier.align(Alignment.CenterHorizontally), onLeave) }) {
        Text(
            if (joining != null) "Joining ${joining.title.ifEmpty { "game ${joining.number}" }}…" else if (games.isEmpty()) "Looking for games nearby" else "Which game?",
            Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite }, fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.W900,
        )
        Text(
            problem ?: if (joining != null) "This takes a few seconds." else if (games.isEmpty()) "Someone needs to choose Host on their phone first. If anyone’s Quid is newer, the others are offered it." else "Tap the one that’s on the host’s screen.",
            Modifier.padding(top = 10.dp), color = tone.soft,
        )
        if (games.isEmpty() || joining != null) Box(Modifier.fillMaxWidth().padding(top = 70.dp), Alignment.Center) { TurningCoin(170.dp) }
        else Column(Modifier.padding(top = 24.dp), Arrangement.spacedBy(12.dp)) {
            for (game in games) key(game.token) {
                val press = rememberPress(1f)
                Raised(Modifier.arrive(game.token).fillMaxWidth().clip(Corner).clickable(press.source, null, role = Role.Button) { Feel.tap(); onJoin(game) }, SolidColor(tone.slab), tone.lip(tone.slab), press) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                        Box(Modifier.clearAndSetSemantics { }) { GameCoin(game.number, game.picture, 78.dp) }
                        Text(game.title.ifEmpty { "Game ${game.number}" }, fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.W900)
                    }
                }
            }
        }
    }
}

@Composable
fun LobbyScreen(view: View, problem: String?, onStart: () -> Unit, onRemove: (String) -> Unit, onLeave: () -> Unit) {
    val tone = LocalTone.current
    LaunchedEffect(view.seats.size) { Feel.arrive() }
    PaperPage(
        bottom = {
            val others = view.seats.count { it.here } - 1
            if (view.hosting) BigButton(if (others > 0) "Start with ${number(others + 1, "player")}" else "Waiting for players", enabled = others > 0, onClick = onStart)
            else Text("Waiting for ${view.name(view.host)} to start", Modifier.fillMaxWidth().padding(vertical = 18.dp), textAlign = TextAlign.Center, fontSize = 20.sp, fontWeight = FontWeight.W700)
            QuietButton(if (view.hosting) "Close the game" else "Leave", Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp), onLeave)
        },
    ) {
        Text(
            if (view.title.isNotEmpty()) view.title else if (view.hosting) "Your game is open" else "You’re in",
            Modifier.semantics { heading() }, fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.W900,
        )
        Text(
            problem ?: if (view.hosting) "On the other phones, open Quid, choose Join and pick ${view.title.ifEmpty { "game ${view.number}" }}. Up to ${Host.MAX_PLAYERS} can play." else "Keep this phone near ${view.name(view.host)}’s.",
            Modifier.padding(top = 10.dp), color = tone.soft,
        )
        Box(Modifier.fillMaxWidth().padding(top = 18.dp).semantics(mergeDescendants = true) { if (view.picture == 0) contentDescription = "Game number ${view.number}" }, Alignment.Center) { GameCoin(view.number, view.picture, 190.dp) }
        Heading("Players")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            view.seats.forEachIndexed { i, seat -> key(seat.key) {
                Surface(Modifier.fillMaxWidth().arrive(seat.key), shape = Corner, color = tone.slab, contentColor = tone.ink) {
                    Row(Modifier.heightIn(min = 54.dp).padding(start = 16.dp, end = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Dot(i, 20.dp)
                        Text(seat.name + if (seat.key == view.you) " (you)" else "", Modifier.weight(1f), fontSize = 19.sp, fontWeight = FontWeight.W700)
                        if (view.hosting && seat.key != view.you) QuietButton("Remove") { onRemove(seat.key) }
                        else if (seat.key == view.host) Text("Host", Modifier.padding(end = 6.dp), color = tone.soft)
                    }
                }
            } }
        }
    }
}

// --- The game ---

/** Counts down on this phone between one word from the host and the next. */
@Composable
private fun counted(view: View): Pair<Long?, Long> {
    var since by remember(view) { mutableLongStateOf(0) }
    LaunchedEffect(view) {
        if (view.stage != Stage.OPEN && view.stage != Stage.HELD) return@LaunchedEffect
        val from = SystemClock.elapsedRealtime()
        while (true) {
            delay(50)
            since = SystemClock.elapsedRealtime() - from
        }
    }
    return (if (view.stage == Stage.OPEN) view.leftMs?.minus(since) else view.leftMs)?.coerceAtLeast(0) to
        (view.answerMs - since).coerceAtLeast(0)
}

@Composable
fun PartyScreen(
    view: View, lost: Boolean, removed: Boolean,
    onBuzz: (Turn, Long) -> Unit, onAnswer: (Turn, Reply) -> Unit, onPass: (Turn) -> Unit, onNext: () -> Unit, onRemove: (Boolean) -> Unit,
) {
    val (left, answerLeft) = counted(view)
    val mine = view.holder == view.you
    val held = view.name(view.holder)
    var pressed by remember { mutableStateOf<Turn?>(null) }
    var answered by remember { mutableStateOf<Turn?>(null) }
    val seat = view.seats.indexOfFirst { it.key == view.you }

    LaunchedEffect(view.holder, view.turn) {
        if (view.stage == Stage.HELD) if (mine) Feel.buzzed(seat) else Feel.beaten()
    }
    val board = Board(
        key = view.turn.copy(go = 0), category = view.category, level = view.level, text = view.text, options = view.options,
        marks = view.options.indices.map { i ->
            when {
                i == view.right -> Mark.RIGHT
                // Somebody has already tried it, so everyone can see that it's wrong.
                Reply.Pick(i) in view.picks.values -> Mark.WRONG
                view.stage == Stage.SHOWN -> Mark.REST
                else -> Mark.OPEN
            }
        },
        place = "${view.turn.question + 1} of ${view.total}", limitMs = view.limitMs, leftMs = left,
        headline = when {
            lost -> "Reconnecting…"
            view.stage == Stage.HELD -> if (mine) "You got there first" else "$held buzzed"
            view.stage == Stage.SHOWN -> when (view.winner) {
                null -> "Nobody got it"
                view.you -> "That’s right"
                else -> "${view.name(view.winner)} got it"
            }
            view.you in view.picks -> if (view.picks[view.you] == null) "You’re sitting this one out" else "Not this time"
            else -> null
        },
        note = note(view, mine), worth = view.worth, streak = view.seats.firstOrNull { it.key == view.you }?.streak ?: 0,
        // Only the host's phone has the tune, or a room full of them would be a racket.
        tune = if (view.hosting && view.stage == Stage.OPEN && view.you !in view.picks) hurry(left, view.limitMs) else null,
        // Every phone in the room turns the colour of whoever buzzed, and stays that way if they got it.
        wash = (view.holder ?: view.winner)?.let { who -> view.seats.indexOfFirst { it.key == who } }?.takeIf { it >= 0 }?.let(::seatColor),
        canAnswer = view.stage == Stage.HELD && mine && answered != view.turn && !lost,
        hurry = view.stage == Stage.HELD && mine,
        // The buzz of failure is only for the one who got it wrong.
        mine = if (view.stage == Stage.SHOWN && view.winner == view.you) true else if (view.picks[view.you] != null && view.winner != view.you) false else null,
        form = view.form, matches = view.matches, claim = view.claim, range = view.range,
        given = view.picks[view.you] ?: view.picks[view.winner], places = view.places, answer = view.answer.takeIf { view.stage == Stage.SHOWN },
    )
    BoardScreen(board, { answered = view.turn; Feel.tap(); onAnswer(view.turn, it) }, strip = { Players(view) }) {
        Box(Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 206.dp), Alignment.Center) {
            when {
                view.stage == Stage.SHOWN -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    RemoveButton(removed, onRemove)
                    if (view.hosting) BigButton(if (view.turn.question + 1 == view.total) "See the scores" else "Next", Modifier.weight(1f).arrive(view.turn), onClick = onNext)
                    else Text("Waiting for ${view.name(view.host)}", Modifier.weight(1f), textAlign = TextAlign.Center, fontWeight = FontWeight.W700)
                }
                view.stage == Stage.HELD -> Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                    Text(if (mine) "Choose your answer" else if (view.you in view.picks) "Can $held get it?" else "If $held is wrong, you can buzz", Modifier.fillMaxWidth().arrive(view.turn to view.holder), textAlign = TextAlign.Center, fontSize = 22.sp, fontWeight = FontWeight.W700)
                    TimeLeft(answerLeft, view.form.holdMs, LocalTone.current.accent(seatColor(view.seats.indexOfFirst { it.key == view.holder }), full = true), view.turn)
                }
                lost -> {}
                view.you in view.picks -> {
                    val still = view.seats.filter { it.here && it.key !in view.picks }.map { it.name }
                    Text(
                        if (still.isEmpty()) "" else "${names(still)} can still buzz", Modifier.fillMaxWidth().arrive(still.size),
                        textAlign = TextAlign.Center, fontSize = 22.sp, lineHeight = 27.sp, fontWeight = FontWeight.W700,
                    )
                }
                else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Buzzer(view.turn, LocalTone.current.coin(LocalTone.current.color(view.category)), down = pressed == view.turn) { reaction -> if (pressed != view.turn) { pressed = view.turn; onBuzz(view.turn, reaction) } }
                    QuietButton("Pass", Modifier.alpha(if (pressed == view.turn) 0f else 1f)) { if (pressed != view.turn) { Feel.pass(); onPass(view.turn) } }
                }
            }
        }
    }
}

/** What just happened, for everyone to see. */
private fun note(view: View, mine: Boolean): String? {
    val held = view.name(view.holder)
    return when (view.stage) {
        Stage.HELD -> {
            val closest = view.behind.minByOrNull { it.value }
            val me = view.behind[view.you]
            when {
                mine && closest != null -> "${seconds(closest.value)} seconds ahead of ${view.name(closest.key)}"
                me != null -> "$held beat you by ${seconds(me)} seconds"
                else -> null
            }
        }
        // The last wrong answer, once the question is open again.
        Stage.OPEN -> view.picks.entries.lastOrNull { it.value != null }?.takeIf { view.turn.go > 0 }?.let { (who, option) ->
            val what = when (option) {
                is Reply.Pick -> " said ${view.options[option.option]}"
                is Reply.Words -> " said ${option.text}"
                is Reply.Number -> " said ${option.value}"
                else -> " didn’t get it"
            }
            "${if (who == view.you) "You" else view.name(who)}$what. It’s open again."
        } ?: if (view.turn.go > 0) "No answer in time. It’s open again." else null
        Stage.SHOWN -> view.seats.firstOrNull { it.key == view.winner }?.takeIf { it.streak >= 3 }?.let { "${if (it.key == view.you) "You’ve got" else "${it.name} has got"} ${it.streak} in a row" }
        else -> null
    }
}

/**
 * The buzzer. It measures from the moment the question is on this screen until a finger touches the glass, not
 * until the finger lifts or the phone gets round to it.
 */
@Composable
private fun Buzzer(turn: Turn, look: Coin, down: Boolean, onBuzz: (Long) -> Unit) {
    var shownAt by remember(turn) { mutableLongStateOf(0) }
    LaunchedEffect(turn) {
        repeat(2) { withFrameNanos { } }
        shownAt = SystemClock.uptimeMillis()
    }
    val press by rememberUpdatedState { at: Long ->
        if (!down && shownAt > 0) {
            Feel.press()
            onBuzz((at - shownAt).coerceAtLeast(0))
        }
    }
    val sink = animateFloatAsState(if (down) 1f else 0f, Motion.spring(0.5f, 1_600f), label = "sink")
    val breath by rememberInfiniteTransition(label = "breath").animateFloat(0f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "breath")
    val wave = remember(turn) { Animatable(0f) }
    LaunchedEffect(down) { if (down && !Motion.reduced) wave.animateTo(1f, tween(700)) }
    val ink = LocalTone.current.ink
    Box(
        Modifier.fillMaxWidth().height(158.dp).arrive(turn, 5)
            .pointerInput(turn) { awaitEachGesture { awaitFirstDown().let { it.consume(); press(it.uptimeMillis) } } }
            .semantics { role = Role.Button; contentDescription = "Buzz"; onClick { press(SystemClock.uptimeMillis()); true } },
        Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = 68.dp.toPx() * (1f + if (down || Motion.reduced) 0f else 0.02f * breath)
            val deep = 11.dp.toPx()
            val top = Offset(center.x, center.y - deep / 2 + deep * sink.value)
            if (wave.value in 0.01f..0.99f) for (k in 0..1) {
                val w = (wave.value * 1.25f - k * 0.25f).coerceIn(0f, 1f)
                drawCircle(ink.copy(alpha = 0.35f * (1f - w)), r + w * 150.dp.toPx(), center, style = androidx.compose.ui.graphics.drawscope.Stroke(5.dp.toPx() * (1f - w) + 1f))
            }
            // Its side, which disappears as it goes down.
            coin(look, top, r, outline = true)
            coinSide(look, top, r, deep * (1f - sink.value))
            coin(look, top, r)
        }
        Text(
            if (down) "Buzzed" else "Buzz", Modifier.graphicsLayer { translationY = (-5.5f + 11f * sink.value).dp.toPx() }.clearAndSetSemantics { },
            color = Ink, fontSize = if (down) 18.sp else 26.sp, fontWeight = FontWeight.W900, softWrap = false,
        )
    }
}

/** Everyone's score. Whoever is answering stands out, and anyone who has lost their connection fades. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Players(view: View) {
    val tone = LocalTone.current
    FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) {
        view.seats.forEachIndexed { i, seat -> key(seat.key) {
            val on = seat.key == view.holder || view.stage == Stage.SHOWN && seat.key == view.winner
            Surface(
                Modifier.alpha(if (seat.here) 1f else 0.4f).pop(on), shape = Corner,
                color = if (on) tone.ink else tone.ink.copy(alpha = 0.12f), contentColor = if (on) tone.back else tone.ink,
            ) {
                // Crossed out once they've had their go, so you can see who's left to beat.
                val out = view.stage != Stage.SHOWN && seat.key in view.picks
                Row(Modifier.padding(start = 8.dp, end = 10.dp, top = 4.dp, bottom = 4.dp).semantics(mergeDescendants = true) { if (out) stateDescription = "Out of this question" }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Dot(i, 12.dp)
                    Text(if (seat.key == view.you) "You" else seat.name, fontSize = 15.sp, fontWeight = FontWeight.W700, textDecoration = if (out) TextDecoration.LineThrough else null)
                    Text("${seat.score}", fontSize = 15.sp, fontWeight = FontWeight.W900)
                }
            }
        } }
    }
}

/** A mini-game that everyone's playing at once, and then how they all did. */
@Composable
fun PartyMini(view: View, onMark: (Turn, Int) -> Unit, onNext: () -> Unit) {
    val bonus = view.bonus ?: return
    var sent by remember(view.turn) { mutableStateOf<Int?>(null) }
    if (view.stage == Stage.BONUS) {
        val left = view.seats.filter { it.here && it.key !in view.marks && it.key != view.you }.map { it.name }
        MiniScreen(bonus, sent ?: view.marks[view.you], if (left.isEmpty()) null else "Waiting for ${names(left)}") { if (sent == null) { sent = it; onMark(view.turn, it) } }
    } else MiniResult(bonus, view.seats.mapIndexed { i, s -> Placing(s.name, i, view.marks[s.key], view.points[s.key] ?: 0, s.key == view.you) }, roll = view.hosting) {
        if (view.hosting) BigButton("Next round", onClick = onNext)
        else Text("Waiting for ${view.name(view.host)}", Modifier.fillMaxWidth().padding(vertical = 18.dp), textAlign = TextAlign.Center, fontWeight = FontWeight.W700)
    }
}

// --- After it ---

@Composable
fun TableScreen(view: View, onAgain: () -> Unit, onLobby: () -> Unit, onLeave: () -> Unit) {
    val tone = LocalTone.current
    val table = view.seats.sortedByDescending { it.score }
    val best = table.first().score
    val winners = table.filter { it.score == best && best > 0 }
    val coins = remember { Coins() }
    val window = LocalWindowInfo.current.containerSize
    LaunchedEffect(Unit) {
        if (view.hosting) Feel.drumroll()
        delay(if (Motion.reduced) 0 else maxOf(Feel.ROLL_MS, 250L + 170L * table.size))
        if (view.hosting || winners.any { it.key == view.you }) Feel.finish()
        if (winners.any { it.key == view.you }) coins.from(Offset(window.width / 2f, window.height * 0.3f), 34)
    }
    CoinShower(coins) {
        PaperPage(
            bottom = {
                if (view.hosting) {
                    BigButton("Play again", enabled = view.seats.count { it.here } > 1, onClick = onAgain)
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.SpaceEvenly) {
                        QuietButton("Let others join", onClick = onLobby)
                        QuietButton("Close the game", onClick = onLeave)
                    }
                } else {
                    Text("${view.name(view.host)} can start another", Modifier.fillMaxWidth().padding(vertical = 18.dp), textAlign = TextAlign.Center, fontSize = 19.sp, fontWeight = FontWeight.W700)
                    QuietButton("Leave", Modifier.align(Alignment.CenterHorizontally), onLeave)
                }
            },
        ) {
            Text(
                when {
                    winners.isEmpty() -> "Nobody scored"
                    winners.size > 1 -> "It’s a draw"
                    winners[0].key == view.you -> "You won"
                    else -> "${winners[0].name} won"
                },
                Modifier.semantics { heading() }, fontSize = 48.sp, lineHeight = 52.sp, fontWeight = FontWeight.W900, letterSpacing = (-1).sp,
            )
            Text("After ${number(view.total, "question")}", Modifier.padding(top = 4.dp, bottom = 18.dp), color = tone.soft)
            // From last place up to first, so the winner lands last.
            table.forEachIndexed { i, seat -> key(seat.key) { Standing(seat, view.seats.indexOf(seat), seat.key == view.you, best, table.size - i, i in winners.indices) } }
            if (view.awards.isNotEmpty()) {
                Heading("Awards")
                view.awards.forEachIndexed { i, award ->
                    Surface(Modifier.fillMaxWidth().padding(bottom = 8.dp).arrive(award, table.size + i), shape = Corner, color = tone.slab, contentColor = tone.ink) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 11.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                            Dot(view.seats.indexOfFirst { it.key == award.player }, 20.dp)
                            Column(Modifier.weight(1f)) {
                                Text(award.prize.title, fontSize = 18.sp, fontWeight = FontWeight.W900)
                                Text(if (award.player == view.you) "You" else view.name(award.player), color = tone.soft)
                            }
                            Text(
                                when (award.prize) {
                                    Prize.FAST -> "${seconds(award.value.toLong())} seconds"
                                    Prize.STREAK -> "${award.value} in a row"
                                    Prize.STEAL -> number(award.value, "steal")
                                    Prize.BONUS -> number(award.value, "point")
                                    Prize.NEAR -> if (award.value == 1) "Just beaten once" else "Just beaten ${award.value} times"
                                },
                                fontWeight = FontWeight.W700,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Standing(seat: Seat, place: Int, you: Boolean, best: Int, order: Int, won: Boolean) {
    val tone = LocalTone.current
    val look = tone.coin()
    val grow = remember { Animatable(if (Motion.reduced) 1f else 0f) }
    LaunchedEffect(Unit) {
        delay(170L * order)
        Feel.count(order * 3)
        grow.animateTo(1f, Motion.spring(0.6f, 200f))
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 14.dp).semantics(mergeDescendants = true) { }) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (you) "You" else seat.name, fontSize = 20.sp, fontWeight = FontWeight.W700)
                if (won) Canvas(Modifier.size(28.dp)) { coin(look, center, size.width * 0.42f, (1f - grow.value) * 9f, outline = true) }
            }
            Text("${seat.score}", fontSize = 24.sp, fontWeight = FontWeight.W900)
        }
        val share = if (best == 0) 0f else seat.score / best.toFloat()
        Canvas(Modifier.fillMaxWidth().padding(top = 4.dp).height(34.dp)) {
            val r = size.height / 2
            val thick = 20.dp.toPx()
            val color = seatColor(place)
            drawLine(tone.ink.copy(alpha = 0.12f), Offset(r, r), Offset(size.width - r, r), thick, StrokeCap.Round)
            val end = r + (size.width - 2 * r) * (share * grow.value).coerceIn(0f, 1f)
            if (share > 0f) {
                drawLine(engraved(color), Offset(r, r), Offset(end, r), thick + 4.dp.toPx(), StrokeCap.Round)
                drawLine(Brush.verticalGradient(listOf(lerp(color, Color.White, 0.5f), color, lerp(color, Ink, 0.18f)), r - thick / 2, r + thick / 2), Offset(r, r), Offset(end, r), thick, StrokeCap.Round)
            }
            // Each player's coin rolls out as far as their score.
            translate(end, r) { rotate((end - r) / r * 57.3f, Offset.Zero) { coin(Coin.of(color), Offset.Zero, r * 0.88f, outline = true) } }
        }
    }
}

@Composable
fun EndedScreen(why: Refusal?, exchange: Exchange = Exchange(), onGet: () -> Unit = {}, onHome: () -> Unit) {
    val tone = LocalTone.current
    val newer = exchange.update.takeIf { why == Refusal.DIFFERENT_VERSION }
    PaperPage(bottom = {
        if (newer != null) BigButton("Get the new version", onClick = onGet)
        QuietOrBig(newer != null, onHome)
    }) {
        val (title, about) = when (why) {
            Refusal.FULL -> "That game is full" to "Up to ${Host.MAX_PLAYERS} people can play at once."
            Refusal.DIFFERENT_VERSION -> when {
                newer != null -> "This Quid is too old" to "${newer.from}’s phone has a newer one, and can pass it on."
                exchange.behind.isNotEmpty() -> "Their Quid is too old" to "${names(exchange.behind.toList())}’s phone is being offered this one. Stay on this screen until it has it, then join again."
                else -> "Different versions" to "Every phone needs the same version of Quid. Install the newest one on them all."
            }
            Refusal.REMOVED -> "You’re out of this game" to "The host removed this phone."
            Refusal.CLOSED -> "The game has closed" to "The host has stopped it."
            null -> "Lost the connection" to "This phone couldn’t get back to the host. Move closer, then join again to carry on with your score."
        }
        Text(title, Modifier.semantics { heading() }, fontSize = 40.sp, lineHeight = 44.sp, fontWeight = FontWeight.W900)
        Text(about, Modifier.padding(top = 12.dp), color = tone.soft)
    }
}

@Composable
private fun QuietOrBig(quiet: Boolean, onHome: () -> Unit) = if (quiet) QuietButton("OK", Modifier.fillMaxWidth(), onClick = onHome) else BigButton("OK", onClick = onHome)
