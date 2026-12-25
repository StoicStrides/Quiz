package app.quid

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import app.quid.core.Asked
import app.quid.core.Award
import app.quid.core.Bonus
import app.quid.core.Mini
import app.quid.core.Prize
import app.quid.core.Category
import androidx.compose.ui.test.performTextInput
import kotlin.random.Random
import app.quid.core.Picker
import app.quid.core.Reply
import app.quid.core.Form
import app.quid.core.Game
import app.quid.core.Level
import app.quid.core.Move
import app.quid.core.Question
import app.quid.core.Seat
import app.quid.core.Stage
import app.quid.core.Turn
import app.quid.core.Update
import app.quid.core.View
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private fun ask(category: Category, text: String, right: Int, vararg options: String) =
    Asked(Question(text, category, null, Level.MEDIUM, text, options[right], options.filterIndexed { i, _ -> i != right }), options.toList())

private val asked = listOf(
    ask(Category.NATURE, "What is a baby hare called?", 2, "Pup", "Fawn", "Leveret", "Kid"),
    ask(Category.GEOGRAPHY, "What is the capital of Bosnia and Herzegovina?", 0, "Sarajevo", "Skopje", "Belgrade", "Podgorica"),
    ask(Category.SCREEN, "Which film follows Oskar, a businessman who saves Jewish workers during World War Two?", 3, "The Pianist", "The Great Dictator", "Life Is Beautiful", "Schindler’s List"),
    ask(Category.MUSIC, "Which musical features the song Any Dream Will Do?", 1, "Fiddler on the Roof", "Joseph and the Amazing Technicolor Dreamcoat", "Les Misérables", "Guys and Dolls"),
)
private val fresh = Game(asked, listOf(QuidModel.ME), 20_000)
private fun Game.go(vararg moves: Move) = moves.fold(this) { g, m -> g.after(m) }
private fun say(n: Int) = Move.Answer(QuidModel.ME, n)
private val right = fresh.go(Move.Wait(6_400), say(2))
private val wrong = right.go(Move.Next, Move.Wait(3_000), say(3))
private val long = wrong.go(Move.Next, Move.Wait(12_300))
private val out = long.go(Move.Wait(60_000))
private val song = out.go(Move.Next)
private val done = song.go(say(1), Move.Next)

private val seats = listOf(Seat("h", "Hetty", 2, true), Seat("a", "Ann", 3, true), Seat("b", "Bob", 0, false), Seat("c", "Catherine", 1, true))
private val open = View(
    47, "a", "h", seats, Stage.OPEN, Turn(1, 5, 0), 10, 20_000, 14_200, 0, null, "0000000001", Category.GEOGRAPHY, Level.MEDIUM,
    asked[1].question.text, options = asked[1].options,
)
private val held = open.copy(stage = Stage.HELD, holder = "a", answerMs = 5_000)
private val again = open.copy(turn = Turn(1, 5, 1), picks = mapOf("h" to Reply.Pick(2)), leftMs = 9_000)
private val won = held.copy(stage = Stage.SHOWN, holder = null, picks = mapOf("h" to Reply.Pick(2), "a" to Reply.Pick(0)), right = 0, winner = "a")
private val film = open.copy(category = Category.SCREEN, text = asked[2].question.text, options = asked[2].options)

private fun bonus(mini: Mini) = Bonus.plan(1, setOf(mini), pack, Random(5))[0].copy(seed = 77)
private val resting = View(47, "a", "h", seats, Stage.BONUS, Turn(1, 5, 0), 10, bonus = Bonus(Mini.GRAB, 3), marks = mapOf("h" to 24, "c" to 19, "a" to 11))

/** One of each way of answering, from the real pack. */
private fun example(form: Form, id: Int = 0) = Picker(Random(3)).ask(pack.filter { form in it.forms && it.text.length < 70 && !it.needsEyes }.let { it[(id * 97 + 11) % it.size] }, form)
private fun solo(form: Form, id: Int = 0, vararg moves: Move) = Game(listOf(example(form, id), asked[0]), listOf(QuidModel.ME), 20_000).go(Move.Wait(4_000)).go(*moves)
private fun Asked.amiss(): Reply = when (form) {
    Form.TYPE -> Reply.Words("Bananarama")
    Form.SLIDE -> Reply.Number(range!!.first + 2)
    Form.ORDER, Form.PAIRS -> Reply.Places(places.toMutableList().also { val a = it[0]; it[0] = it[1]; it[1] = a })
    else -> Reply.Pick((right + 1) % options.size)
}
private fun shared(form: Form, base: View) = example(form, 2).let { base.copy(category = it.question.category, text = it.question.text, options = it.options, form = form, matches = it.matches, claim = it.claim, range = it.range) }

@Composable
private fun Party(view: View) = PartyScreen(view, false, false, { _, _ -> }, { _, _ -> }, {}, {}, {})

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-xxhdpi")
class ScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    /** Draws every screen in both themes into build/screens, for looking at. */
    @Test fun pictures() = draw("")

    @Test @Config(fontScale = 1.8f, qualifiers = "w360dp-h640dp-xhdpi")
    fun `pictures on a small phone with big text`() = draw("small-")

    private val names = listOf(
        "1-home", "2-question", "3-right", "4-wrong", "5-long", "6-song", "7-score", "8-settings", "9-join", "a-looking", "b-found",
        "c-lobby", "d-buzzer", "e-buzzer-film", "f-first", "g-other", "h-again", "i-won", "j-table", "k-look", "l-out", "m-lost-race", "n-flag",
    ) + (Form.entries - Form.CHOICE).flatMap { f -> listOf("open", "right", "wrong", "buzz", "held").map { "form-${f.name.lowercase()}-$it" } } +
        listOf("words-arts", "words-food", "words-sport", "host-home", "party-roll", "party-double", "party-table", "solo-score") + Mini.entries.flatMap { m -> listOf("intro", "play", "result").map { "mini-${m.name.lowercase()}-$it" } } + listOf("mini-party-result", "mini-party-wait", "voice-mini", "voice-home", "voice-load", "voice-read", "voice-listen", "voice-type", "voice-told", "voice-score")

    @Test @Config(qualifiers = "w411dp-h1900dp-xhdpi")
    fun `pictures of the long pages in full`() = draw("tall-", listOf("1-home", "host-home", "voice-home", "8-settings"))

    private fun draw(prefix: String, names: List<String> = this.names) {
        val folder = File("build/screens").apply { mkdirs() }
        var name by mutableStateOf("")
        var dark by mutableStateOf(false)
        var style by mutableStateOf(Style())
        rule.setContent {
            Look(style, dark) {
                Shown {
                    when (name) {
                        "1-home" -> HomeScreen(Choices(categories = Category.entries.toSet() - Category.SPORT - Category.FOOD, levels = setOf(Level.EASY, Level.MEDIUM)), true, 12_644, {}, {}, {})
                        "2-question" -> GameScreen(fresh.go(Move.Wait(6_400)), false, {}, {})
                        "3-right" -> GameScreen(right, false, {}, {})
                        "4-wrong" -> GameScreen(wrong, false, {}, {})
                        "5-long" -> GameScreen(long, false, {}, {})
                        "6-song" -> GameScreen(song, false, {}, {})
                        "7-score" -> ScoreScreen(done, {}, {})
                        "8-settings" -> AboutScreen(Choices(), 15_304, true, 2, {}, {}, {}, {}, {}, {})
                        "k-look" -> LookScreen(Choices(style = style), {}, {})
                        "9-join" -> HomeScreen(Choices(way = Way.JOIN, name = "Ann"), true, 2_644, {}, {}, {})
                        "a-looking" -> LookingScreen(emptyList(), null, null, {}, {})
                        "b-found" -> LookingScreen(listOf(Found("x", 47, "Quizmas", 11), Found("y", 82), Found("z", 33, "Grandad’s game", 6)), null, null, {}, {})
                        "c-lobby" -> LobbyScreen(View(47, "h", "h", seats.map { it.copy(score = 0, here = true) }, title = "Quizmas", picture = 11), null, {}, {}, {})
                        "d-buzzer" -> Party(open)
                        "e-buzzer-film" -> Party(film)
                        "f-first" -> Party(held)
                        "g-other" -> Party(held.copy(you = "c"))
                        "h-again" -> Party(again)
                        "i-won" -> Party(won.copy(host = "a"))
                        "l-out" -> Party(again.copy(you = "h"))
                        "m-lost-race" -> Party(held.copy(you = "c", behind = mapOf("c" to 84L, "h" to 410L)))
                        "n-flag" -> Party(open.copy(level = Level.EASY, text = "🇫🇷 Whose flag is this?", options = listOf("France", "Italy", "Netherlands", "Luxembourg")))
                        "words-arts", "words-food", "words-sport" -> {
                            // The longest question there is about it.
                            val q = pack.filter { Form.CHOICE in it.forms && it.category.name.startsWith(name.substringAfter('-').uppercase()) }.maxBy { it.text.length }
                            GameScreen(Game(Picker(Random(2)).pick(listOf(q), 1, emptyList(), setOf(Form.CHOICE)), listOf(QuidModel.ME), 20_000), false, {}, {})
                        }
                        "party-roll" -> Party(won.copy(seats = seats.map { if (it.key == "a") it.copy(score = 6, streak = 4) else it }))
                        "party-double" -> Party(open.copy(turn = Turn(1, 9, 0), worth = 2))
                        "party-table" -> TableScreen(open.copy(stage = Stage.OVER, you = "h", awards = listOf(Award(Prize.FAST, "a", 412), Award(Prize.STREAK, "h", 4), Award(Prize.STEAL, "c", 2), Award(Prize.BONUS, "h", 6), Award(Prize.NEAR, "b", 1))), {}, {}, {})
                        "solo-score" -> ScoreScreen(done.copy(breaks = mapOf(5 to bonus(Mini.SAFE)), bonus = mapOf(QuidModel.ME to 5), grand = true), {}, {})
                        "mini-party-result" -> PartyMini(resting.copy(stage = Stage.MARKED, points = mapOf("h" to 3, "c" to 2, "a" to 0)), { _, _ -> }, {})
                        "mini-party-wait" -> PartyMini(resting, { _, _ -> }, {})
                        "voice-mini" -> SpokenFirst(bonus(Mini.FIRST), 1, 0, null) { VoiceBar(Talk.READING, { 0.5f }, null, false) }
                        "host-home" -> HomeScreen(Choices(way = Way.HOST, name = "Hetty", title = "Quizmas", picture = 11), true, 12_644, {}, {}, {})
                        "voice-home" -> HomeScreen(Choices(aloud = true), true, 12_644, {}, {}, {})
                        "voice-load" -> GameScreen(fresh, false, {}, {}) { VoiceBar(Talk.LOADING, { 0f }, null, false) }
                        "voice-read" -> GameScreen(fresh, false, {}, {}, 1) { VoiceBar(Talk.READING, { 0.55f }, null, false) }
                        "voice-listen" -> GameScreen(solo(Form.ORDER), false, {}, {}) { VoiceBar(Talk.LISTENING, { 0.8f }, null, false) }
                        "voice-type" -> GameScreen(solo(Form.TYPE), false, {}, {}) { VoiceBar(Talk.LISTENING, { 0.3f }, "bob dull", false) }
                        "voice-told" -> GameScreen(right, false, {}, {}) { VoiceBar(Talk.LISTENING, { 0.2f }, "leveret", true) }
                        "voice-score" -> ScoreScreen(done, {}, {}) { VoiceBar(Talk.LISTENING, { 0.2f }, null, true, over = true) }
                        "j-table" -> TableScreen(open.copy(stage = Stage.OVER, you = "h"), {}, {}, {})
                        else -> if (name.startsWith("mini-")) {
                            val (_, which, how) = name.split('-')
                            val b = bonus(Mini.valueOf(which.uppercase()))
                            when (how) {
                                "result" -> MiniResult(b, listOf(Placing("You", 0, listOf(Mini.CRACKED - 17_300, -420, 22, 4, 0, 580)[b.mini.ordinal], listOf(3, 2, 2, 1, 3, 2)[b.mini.ordinal], true)), false) { BigButton("Next round") {} }
                                else -> MiniScreen(b, null, null, skipIntro = how == "play") {}
                            }
                        } else if (name.startsWith("form-")) {
                            val (_, way, how) = name.split('-')
                            val form = Form.valueOf(way.uppercase())
                            val q = example(form)
                            when (how) {
                                "open" -> GameScreen(solo(form), false, {}, {})
                                "right" -> GameScreen(solo(form, 0, Move.Answer(QuidModel.ME, q.best())), false, {}, {})
                                "wrong" -> GameScreen(solo(form, 0, Move.Answer(QuidModel.ME, q.amiss())), false, {}, {})
                                "buzz" -> Party(shared(form, open))
                                "held" -> Party(shared(form, held))
                            }
                        }
                    }
                }
            }
        }
        for (night in listOf(false, true)) for (n in names) {
            // The mini-games never keep still, so the clock is stopped for them.
            val moving = n.startsWith("mini-")
            rule.mainClock.autoAdvance = !moving
            dark = night
            name = n
            rule.waitForIdle()
            if (moving) {
                rule.mainClock.advanceTimeBy(if (n.endsWith("-play")) 1_300 else 4_200)
                rule.waitForIdle()
            } else {
                rule.mainClock.advanceTimeBy(5_000)
                rule.waitForIdle()
            }
            val view = rule.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            rule.runOnUiThread { view.draw(Canvas(bitmap)) }
            File(folder, "$prefix$n-${if (night) "dark" else "light"}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (moving) { name = ""; rule.waitForIdle(); rule.mainClock.advanceTimeBy(100) }
        }
    }

    /** Stops the clock part of the way through, to see the things that move. */
    @Test fun `pictures of things moving`() {
        val folder = File("build/screens").apply { mkdirs() }
        fun shoot(name: String) {
            val view = rule.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            rule.runOnUiThread { view.draw(Canvas(bitmap)) }
            File(folder, "moving-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        var game by mutableStateOf(fresh)
        var view by mutableStateOf<View?>(null)
        rule.setContent { Look { Shown { view?.let { Party(it) } ?: GameScreen(game, false, {}, {}) } } }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        game = right
        for (n in 1..3) { rule.mainClock.advanceTimeBy(220); shoot("coins-$n") }
        rule.mainClock.advanceTimeBy(3_000)
        game = right.go(Move.Next)
        for (n in 1..3) { rule.mainClock.advanceTimeBy(130); shoot("flood-$n") }
        view = open
        rule.mainClock.advanceTimeBy(3_000)
        rule.onNodeWithContentDescription("Buzz").performTouchInput { down(center) }
        for (n in 1..2) { rule.mainClock.advanceTimeBy(160); shoot("buzz-$n") }
    }

    /** Each subject's picture, at a few moments. */
    @Test fun `pictures of the subjects`() {
        val folder = File("build/screens").apply { mkdirs() }
        rule.setContent {
            Look(Style(), false) {
                val tone = LocalTone.current
                Column {
                    for (row in Category.entries.chunked(2)) Row {
                        for (c in row) Box(Modifier.background(tone.color(c)).size(205.dp, 176.dp)) {
                            Emblem(c, tone.inks(c), mutableFloatStateOf(STILL + 0.35f), Modifier.size(172.dp))
                            Emblem(c, tone.inks(c), mutableFloatStateOf(STILL + 2.4f), Modifier.align(Alignment.BottomEnd).size(48.dp))
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        val view = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bitmap)) }
        File(folder, "subjects.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** A few phones in the same room, each with a look of its own. */
    @Test fun `pictures of different styles`() {
        val folder = File("build/screens").apply { mkdirs() }
        val styles = listOf(
            Style(Mode.LIGHT, Palette.SOFT, backdrop = Backdrop.RAYS, metal = Metal.SILVER, corners = Corners.ROUND),
            Style(Mode.BLACK, Palette.CLEAR, metal = Metal.COPPER, corners = Corners.SQUARE),
            Style(Mode.DARK, Palette.OWN, hue = 285f, fill = Fill.FULL, metal = Metal.OWN),
            Style(Mode.LIGHT, Palette.OWN, hue = 20f, fill = Fill.PLAIN, backdrop = Backdrop.DOTS, metal = Metal.SUBJECT, letters = Letters.PHONE),
        )
        var at by mutableStateOf(0 to 0)
        rule.setContent {
            val style = styles[at.first]
            Look(style, false) { Shown { if (at.second == 0) LookScreen(Choices(style = style), {}, {}) else Party(open) } }
        }
        for (i in styles.indices) for (screen in 0..1) {
            at = i to screen
            rule.waitForIdle()
            val view = rule.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            rule.runOnUiThread { view.draw(Canvas(bitmap)) }
            File(folder, "style-$i-$screen.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun `every phone says who buzzed, how close it was and what they said`() {
        var view by mutableStateOf(held.copy(you = "c", behind = mapOf("c" to 84L)))
        rule.setContent { Look { Shown { Party(view) } } }
        rule.onNodeWithText("Ann buzzed").assertExists()
        rule.onNodeWithText("Ann beat you by 0.08 seconds").assertExists()
        rule.onNodeWithText("If Ann is wrong, you can buzz").assertExists()
        view = open.copy(you = "c", turn = Turn(1, 5, 1), picks = mapOf("a" to Reply.Pick(2)))
        rule.onNodeWithText("Ann said Belgrade. It’s open again.").assertExists()
        rule.onNodeWithContentDescription("Buzz").assertExists()
        view = view.copy(you = "a")
        rule.onNodeWithText("You said Belgrade. It’s open again.").assertExists()
        rule.onNodeWithText("Hetty and Catherine can still buzz").assertExists()
        view = won.copy(you = "c")
        rule.onNodeWithText("Ann got it").assertExists()
    }

    @Test fun `a game can be played by touch`() {
        var game by mutableStateOf(fresh)
        rule.setContent { Look { Shown { if (game.over) ScoreScreen(game, {}, {}) else GameScreen(game, false, { game = game.after(it) }, {}) } } }
        rule.onNodeWithText("Leveret").performScrollTo().performClick()
        rule.onNodeWithText("That’s right").assertExists()
        rule.onNodeWithText("Pup").assertIsNotEnabled()
        rule.onNodeWithText("Next").performClick()
        rule.onNodeWithText("Pass").performClick()
        rule.onNodeWithText("Passed").assertExists()
        rule.onNodeWithText("Next").performClick()
        rule.onNodeWithText("The Pianist").performScrollTo().performClick()
        rule.onNodeWithText("Not this time").assertExists()
        rule.onNodeWithText("Next").performClick()
        game = game.after(Move.Wait(20_000))
        rule.onNodeWithText("Out of time").assertExists()
        rule.onNodeWithText("See your score").performClick()
        rule.onNodeWithContentDescription("1 out of 4").assertExists()
        assertEquals(1, game.score(QuidModel.ME))
    }

    @Test fun `the answers stay where they are once you've chosen`() {
        var game by mutableStateOf(fresh)
        rule.setContent { Look { Shown { GameScreen(game, false, { game = game.after(it) }, {}) } } }
        fun places() = listOf("Pup", "Fawn", "Leveret", "Kid").map { rule.onNodeWithText(it).getUnclippedBoundsInRoot().top }
        val before = places()
        rule.onNodeWithText("Kid").performClick()
        assertEquals(before, places())
    }

    @Test fun `the buzzer measures from when the question appears to when it's touched`() {
        val buzzes = ArrayList<Long>()
        rule.setContent { Look { Shown { PartyScreen(open, false, false, { _, ms -> buzzes += ms }, { _, _ -> }, {}, {}, {}) } } }
        rule.waitForIdle()
        rule.onNodeWithText("Sarajevo").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Buzz").performTouchInput { down(center) }
        rule.waitForIdle()
        assertEquals("it counts before the finger lifts", 1, buzzes.size)
        rule.onNodeWithContentDescription("Buzz").performTouchInput { up(); down(center); up() }
        rule.waitForIdle()
        assertEquals("only the first counts", 1, buzzes.size)
        assertTrue("${buzzes[0]} ms", buzzes[0] in 0..60_000)
    }

    @Test fun `only the player who buzzed can answer`() {
        val answers = ArrayList<Reply>()
        var view by mutableStateOf(held.copy(you = "c"))
        rule.setContent { Look { Shown { PartyScreen(view, false, false, { _, _ -> }, { _, n -> answers += n }, {}, {}, {}) } } }
        rule.onNodeWithText("Ann buzzed").assertExists()
        rule.onNodeWithText("Sarajevo").assertIsNotEnabled()
        view = held
        rule.onNodeWithText("You got there first").assertExists()
        rule.onNodeWithText("Sarajevo").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Skopje").assertIsNotEnabled()
        assertEquals(listOf<Reply>(Reply.Pick(0)), answers)
    }

    @Test fun `each way of answering works by touch`() {
        var game by mutableStateOf(fresh)
        rule.setContent { Look { Shown { GameScreen(game, false, { game = game.after(it) }, {}) } } }
        fun right() { rule.waitForIdle(); assertEquals("${game.asked}", QuidModel.ME, game.shown?.winner) }

        game = solo(Form.TRUTH)
        rule.onNodeWithText(game.asked.options[game.asked.right]).performClick()
        right()
        game = solo(Form.TYPE)
        rule.onNodeWithText("That’s my answer").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Your answer").performTextInput(" " + game.asked.question.answer.lowercase())
        rule.onNodeWithText("That’s my answer").performClick()
        right()
        game = solo(Form.ORDER)
        for (item in game.asked.question.items) rule.onNodeWithText(item).performClick()
        rule.onNodeWithText("That’s the order").performClick()
        right()
        game = solo(Form.PAIRS)
        for ((a, b) in game.asked.question.items.zip(game.asked.question.matches)) { rule.onNodeWithText(a).performClick(); rule.onNodeWithText(b).performClick() }
        rule.onNodeWithText("Those are the pairs").performClick()
        right()
    }

    @Test fun `pairs can be played by touch, and the mark comes back`() {
        val b = bonus(Mini.FIRST)
        val marks = ArrayList<Int>()
        rule.mainClock.autoAdvance = false
        rule.setContent { Look { Shown { MiniScreen(b, null, null, skipIntro = true) { marks += it } } } }
        rule.mainClock.advanceTimeBy(1_000)
        for ((i, d) in b.duels.withIndex()) {
            // One wrong on purpose.
            rule.onNodeWithText(if ((d.first == 0) == (i != 2)) d.a else d.b).performClick()
            rule.mainClock.advanceTimeBy(1_500)
        }
        assertEquals(1, marks.size)
        assertEquals("7 of 8", b.say(marks[0]))
    }

    @Test fun `the safe opens by feel`() {
        val b = bonus(Mini.SAFE)
        val marks = ArrayList<Int>()
        rule.mainClock.autoAdvance = false
        rule.setContent { Look { Shown { MiniScreen(b, null, null, skipIntro = true) { marks += it } } } }
        rule.mainClock.advanceTimeBy(100)
        fun at() = rule.onNodeWithContentDescription("The dial, at", substring = true).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription][0].substringAfterLast(' ').toInt()
        for (n in b.numbers) {
            var goes = 0
            rule.onNodeWithContentDescription("The dial, at", substring = true).performTouchInput { down(center + androidx.compose.ui.geometry.Offset(200f, 0f)) }
            var a = 0.0
            while (at() != n && goes++ < 400) {
                a -= 0.1
                rule.onNodeWithContentDescription("The dial, at", substring = true).performTouchInput { moveTo(center + androidx.compose.ui.geometry.Offset((200 * kotlin.math.cos(a)).toFloat(), (200 * kotlin.math.sin(a)).toFloat())) }
                rule.mainClock.advanceTimeBy(20)
            }
            assertEquals(n, at())
            rule.onNodeWithContentDescription("The dial, at", substring = true).performTouchInput { up() }
            rule.mainClock.advanceTimeBy(900)
        }
        rule.mainClock.advanceTimeBy(1_500)
        assertTrue("$marks", marks.size == 1 && marks[0] > Mini.CRACKED / 2)
    }

    @Test fun `the host can choose a picture for the game`() {
        var choices by mutableStateOf(Choices(way = Way.HOST, name = "Hetty"))
        rule.setContent { Look { Shown { HomeScreen(choices, true, 5, { choices = it }, {}, {}) } } }
        rule.onNodeWithContentDescription("The game’s picture").performScrollTo().performClick()
        rule.waitForIdle()
        shootTop("picker")
        rule.onNodeWithContentDescription("Its number").assertIsSelected()
        rule.onNodeWithContentDescription("👑").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("👑", PICTURES[choices.picture - 1 - Category.entries.size])
        rule.onAllNodesWithText("Picture").assertCountEquals(0)
        rule.onNodeWithContentDescription("The game’s picture").performClick()
        rule.onNodeWithContentDescription("Music").performClick()
        rule.waitForIdle()
        assertEquals(1 + Category.MUSIC.ordinal, choices.picture)
    }

    @Test fun `a new version is offered once, and installed without being asked twice`() {
        val file = File(rule.activity.filesDir, "updates/40.apk").apply { parentFile!!.mkdirs(); writeText("quid") }
        var update by mutableStateOf<Update?>(null)
        var got = 0
        var stopped = 0
        fun at(stage: Update.Stage, needed: Long = 0, got: Long = 0, build: Int = 40) = Update(build, "0.1.$build", "Hetty", stage, needed, got, file.takeIf { stage == Update.Stage.READY }, "There isn’t enough room. Free up about 0.9 GB and try again.")
        rule.setContent { Look { Shown { Updating(update, { got++ }, { stopped++ }) } } }
        fun shoot(name: String) { rule.waitForIdle(); shootTop("update-$name") }
        update = at(Update.Stage.OFFERED); shoot("offered")
        rule.onNodeWithText("Not now").performClick()
        rule.onAllNodesWithText("There’s a new version of Quid").assertCountEquals(0)
        update = at(Update.Stage.OFFERED, build = 41)
        rule.onNodeWithText("Get it").performClick()
        assertEquals(1, got)
        update = at(Update.Stage.GETTING); shoot("starting")
        update = at(Update.Stage.GETTING, 3_100_000, 1_400_000); shoot("getting")
        rule.onNodeWithText("1.4 of 3.1 MB", substring = true).assertExists()
        update = at(Update.Stage.WAITING, 3_100_000, 1_400_000); shoot("waiting")
        rule.onNodeWithText("Stop").performClick()
        assertEquals(1, stopped)
        val phone = org.robolectric.Shadows.shadowOf(rule.activity)
        assertNull(phone.peekNextStartedActivity())
        update = at(Update.Stage.READY); shoot("ready")
        val ask = phone.nextStartedActivity
        assertEquals("content://app.quid.updates/updates/40.apk", ask.data.toString())
        assertEquals("application/vnd.android.package-archive", ask.type)
        assertTrue(ask.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        // Only once by itself.
        rule.waitForIdle()
        assertNull(phone.peekNextStartedActivity())
        rule.onNodeWithText("Install").performClick()
        assertNotNull(phone.nextStartedActivity)
        update = at(Update.Stage.FAILED); shoot("failed")
        rule.onNodeWithText("Try again").performClick()
        assertEquals(2, got)
    }

    /** What's on top of everything, which [View.draw][android.view.View.draw] on the activity wouldn't have. */
    private fun shootTop(name: String) {
        val view = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bitmap)) }
        File("build/screens").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `a game needs a way to answer`() {
        var choices by mutableStateOf(Choices(forms = setOf(Form.PAIRS)))
        rule.setContent { Look { Shown { HomeScreen(choices, true, 5, { choices = it }, {}, {}, { choices = choices.copy(aloud = it) }) } } }
        rule.onNodeWithText("Start").assertIsEnabled()
        rule.onNodeWithText("Hands-free").performClick()
        rule.onNodeWithText("Pairs").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithText("Start").assertIsNotEnabled()
        rule.onNodeWithText("Type it").performClick()
        rule.onNodeWithText("Start").assertIsEnabled()
        rule.onNodeWithText("Type it").performClick()
        rule.onNodeWithText("Hands-free").performScrollTo().performClick()
        rule.onNodeWithText("Pairs").performScrollTo().performClick()
        rule.onNodeWithText("Start").assertIsNotEnabled()
    }

    @Test fun `a game needs a subject`() {
        var choices by mutableStateOf(Choices(categories = setOf(Category.MUSIC)))
        rule.setContent { Look { Shown { HomeScreen(choices, true, 5, { choices = it }, {}, {}) } } }
        rule.onNodeWithText("Start").assertIsEnabled()
        rule.onNodeWithText("Music").performScrollTo().performClick()
        rule.onNodeWithText("Start").assertIsNotEnabled()
        rule.onNodeWithText("Choose all").performScrollTo().performClick()
        assertTrue(choices.categories.size == Category.entries.size)
    }
}
