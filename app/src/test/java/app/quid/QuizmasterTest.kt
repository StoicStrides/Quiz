package app.quid

import app.quid.core.Asked
import app.quid.core.Ear
import app.quid.core.Form
import app.quid.core.Game
import app.quid.core.Heard
import app.quid.core.Duel
import app.quid.core.Mini
import app.quid.core.Move
import app.quid.core.Picker
import app.quid.core.Question
import app.quid.core.Reply
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

private val assets = File("src/main/assets")
internal val pack by lazy {
    Question.read(File(assets, "questions.tsv").readLines().asSequence()) + Question.readSets(File(assets, "sets.tsv").readLines().asSequence())
}

/** Runs whole games by voice, with somebody pretend to talk to. */
@OptIn(ExperimentalCoroutinesApi::class)
class QuizmasterTest {
    /** Every sound is one block long and stands for a text, so that the test can read what was "said". */
    private class Room(private val scope: TestScope) : Speech, Air {
        val script = ArrayList<String>()
        /** What the player says each time that it listens. Null is saying nothing. */
        val player = ArrayDeque<String?>()
        var talking = false
        var listening = false
        var closed = 0
        var loads = 0
        private val texts = ArrayList<String>()

        override fun prepare() { loads++ }
        override fun say(words: String, speaker: Speaker, pace: Pace): FloatArray { texts += words; return floatArrayOf((texts.size - 1).toFloat()) }
        override fun write(sound: FloatArray, expect: List<String>) = texts[sound[0].toInt()].let { listOf(it, it) }
        override fun ears() = object : Ears {
            override var speaking = false
            override fun take(block: FloatArray): FloatArray? = block.takeIf { it[0] >= 0 }
        }
        override fun close() { closed++ }

        /** What the player says while Quid is saying something with these words in it. */
        val over = ArrayDeque<Pair<String, String>>()
        private var cut: String? = null
        val parts = ArrayList<Float>()

        override suspend fun play(sound: FloatArray, over: Boolean, onPart: (Float) -> Unit): Boolean {
            assertFalse("talked while it was listening", listening)
            talking = true
            val text = texts[sound[0].toInt()]
            script += text
            try {
                for (k in 0..9) { onPart(k / 10f); delay(100) }
            } finally {
                talking = false
            }
            val next = this.over.firstOrNull()
            if (!over || next == null || next.first !in text) return false
            cut = this.over.removeFirst().second
            return true
        }

        override suspend fun listen(onBlock: (FloatArray) -> Boolean) {
            assertFalse("listened to itself", talking)
            listening = true
            try {
                delay(800)
                val words = cut?.also { cut = null } ?: player.removeFirstOrNull()
                if (words == null) { delay(60_000); return }
                texts += words
                onBlock(floatArrayOf((texts.size - 1).toFloat()))
            } finally {
                listening = false
            }
        }
    }

    private fun questions(vararg forms: Form, count: Int = 4) = Picker(Random(5)).pick(pack.filterNot { it.needsEyes }, count, emptyList(), forms.toSet())
    private fun game(vararg forms: Form, count: Int = 4) = Game(questions(*forms, count = count), listOf(QuidModel.ME), null)
    private fun TestScope.master(room: Room) = StandardTestDispatcher(testScheduler).let { Quizmaster(room, room, making = it, hearing = it) }

    /** What somebody who always knows would say. */
    private fun Asked.words(): String = when (form) {
        Form.TRUTH -> options[right].lowercase()
        Form.ORDER -> places.joinToString(" ") { listOf("one", "two", "three", "four")[it] }
        else -> question.answer
    }

    @Test fun `a whole game can be played without touching the phone`() = runTest {
        val room = Room(this)
        val master = master(room)
        var game = game(Form.CHOICE, Form.TRUTH, Form.TYPE, Form.SLIDE, Form.ORDER, count = 20)
        while (!game.over) {
            if (game.shown == null) room.player += game.asked.words() else room.player += "next"
            game = game.after((master.turn(game) as Said.Play).move)
        }
        assertEquals(20, game.score(QuidModel.ME))
        room.player += "again"
        assertEquals(Said.Again, master.turn(game))
        assertTrue(room.script.any { "every one of them" in it })
        assertEquals("loads once", 1, room.loads)
    }

    @Test fun `the bonus round can be played by voice`() = runTest {
        val room = Room(this)
        val master = master(room)
        val questions = questions(Form.CHOICE, count = 6)
        var game = Game(questions, listOf(QuidModel.ME), null, breaks = Game.breaks(questions, setOf(Mini.FIRST), pack, Random(3), 5), grand = true)
        repeat(5) { game = game.after(Move.Answer(QuidModel.ME, game.asked.right)).after(Move.Next) }
        val duels = game.rest!!.bonus.duels
        // By name, in a sentence, by number, by saying nothing for one, and one wrong.
        fun Duel.name(right: Boolean) = if ((first == 0) == right) a else b
        room.player += listOf(duels[0].name(true), "ooh I think it's ${duels[1].name(true)}", if (duels[2].first == 0) "the first one" else "the second one", "pass", duels[4].name(false))
        val said = master.turn(game) as Said.Play
        assertEquals("3 of 5", game.rest!!.bonus.say((said.move as Move.Mark).mark))
        assertTrue(room.script.any { "bonus round" in it })
        game = game.after(said.move)
        assertEquals(Said.Play(Move.Next), master.turn(game))
        assertTrue("${room.script.takeLast(2)}", room.script.any { "bronze" in it && "3 of 5" in it })
        game = game.after(Move.Next)
        assertEquals(6, game.score(QuidModel.ME))
        room.player += "pass"
        master.turn(game)
        assertTrue(room.script.any { "double points" in it })
    }

    @Test fun `passing, repeating, the score and stopping all work`() = runTest {
        val room = Room(this)
        val master = master(room)
        val game = game(Form.CHOICE)
        room.player += listOf("say that again", "whats my score", "i dont know")
        assertEquals(Said.Play(Move.Pass(QuidModel.ME)), master.turn(game))
        assertEquals(2, room.script.count { game.asked.question.text in it })
        assertTrue(room.script.any { "Your score is" in it && "0" in it })
        room.player += listOf("stop", "no", "stop", "yes")
        assertEquals(Said.Leave, master.turn(game))
        assertEquals(2, room.script.count { it == "Stop the game?" })
    }

    @Test fun `it moves on by itself after the answer`() = runTest {
        val room = Room(this)
        val passed = game(Form.CHOICE).after(Move.Pass(QuidModel.ME))
        room.player += null
        assertEquals(Said.Play(Move.Next), master(room).turn(passed))
        assertEquals("It was ${passed.asked.question.answer}".trimEnd('.'), room.script.single().trimEnd('.'))
    }

    @Test fun `when it isn't sure, it asks`() = runTest {
        val room = Room(this)
        val asked = Picker(Random(1)).ask(pack.first { it.answer == "Bob Dylan" && it.wrong.none { w -> "Bob" in w } }, Form.CHOICE)
        val game = Game(listOf(asked), listOf(QuidModel.ME), null)
        val mumble = listOf("bob dull", "bod ill in", "bobbed ill", "bo dill on", "bobbin", "bab dell an", "dilland", "bob", "dull", "bobby dale", "mob dealing", "dillon", "rob dilla").first { Ear.understand(listOf(it, it), asked) is Heard.Perhaps }
        room.player += listOf(mumble, "yes")
        assertEquals(Said.Play(Move.Answer(QuidModel.ME, asked.right)), master(room).turn(game))
        assertTrue("${room.script}", room.script.any { it == "Did you say Bob Dylan?" })
    }

    @Test fun `a touch interrupts it, and it carries on from there`() = runTest {
        val room = Room(this)
        val master = master(room)
        val game = game(Form.CHOICE)
        val reading = launch { master.turn(game) }
        advanceTimeBy(2_500)
        assertTrue(room.talking)
        reading.cancelAndJoin()
        assertFalse(room.talking)
        assertNull(master.reading)
        assertFalse(master.waiting)
        room.script.clear()
        val answered = game.after(Move.Answer(QuidModel.ME, game.asked.right))
        assertEquals(Said.Play(Move.Next), master.turn(answered))
        assertEquals(1, room.script.size)
    }

    @Test fun `it can be talked over, and carries on if that wasn't an answer`() = runTest {
        val room = Room(this)
        val master = master(room)
        val game = game(Form.CHOICE)
        val question = game.asked.question.text
        // Somebody chatting over the question, and then the answer in a sentence before the options are finished.
        room.over += question to "pass the potatoes would you"
        room.over += game.asked.options[3] to "ooh I think it's ${game.asked.question.answer}"
        assertEquals(Said.Play(Move.Answer(QuidModel.ME, game.asked.right)), master.turn(game))
        assertEquals("it said the question again", 2, room.script.count { it == question })
        assertFalse(room.script.any { "Sorry" in it })
        // Not if that's been turned off.
        master.cutIn = false
        room.over += question to "stop the game"
        room.player += "pass"
        assertEquals(Said.Play(Move.Pass(QuidModel.ME)), master.turn(game))
    }

    @Test fun `it doesn't answer itself`() = runTest {
        val room = Room(this)
        val master = master(room)
        val game = game(Form.CHOICE)
        val first = game.asked.options[0]
        // It stopped for nobody, and heard itself. Then it's left to carry on, and somebody does answer.
        room.over += first to "is it $first"
        room.player += listOf(null, game.asked.question.answer)
        assertEquals(Said.Play(Move.Answer(QuidModel.ME, game.asked.right)), master.turn(game))
        assertEquals(2, room.script.count { first in it })
        assertFalse(room.script.any { "Sorry" in it || "Did you" in it })
        // Its own words, and then somebody's.
        room.over += game.asked.question.text to game.asked.question.text.split(' ').take(3).joinToString(" ") + " " + game.asked.question.answer
        assertEquals(Said.Play(Move.Answer(QuidModel.ME, game.asked.right)), master.turn(game))
    }

    @Test fun `it waits for somebody to finish their sentence`() = runTest {
        val room = Room(this)
        val game = game(Form.CHOICE)
        room.player += listOf("um hang on I think it's", game.asked.question.answer)
        assertEquals(Said.Play(Move.Answer(QuidModel.ME, game.asked.right)), master(room).turn(game))
        assertFalse(room.script.any { "Sorry" in it })
    }

    @Test fun `each option lights up as it's read`() = runTest {
        val line = Quizmaster.Line(listOf(Quizmaster.Piece("Is it"), Quizmaster.Piece("Rome", ", ", 0), Quizmaster.Piece("Constantinople", ", or ", 1), Quizmaster.Piece("Bath", "?", 2)))
        assertEquals(listOf(null, 0, 1, 1, 2), listOf(0f, 0.25f, 0.45f, 0.7f, 0.95f).map(line::at))
    }

    @Test fun `the clock only runs while it's waiting for an answer`() = runTest {
        val room = Room(this)
        val master = master(room)
        val game = game(Form.CHOICE)
        val turn = launch { master.turn(game) }
        var before = 0
        while (!room.listening) { assertFalse(master.waiting); advanceTimeBy(100); before++ }
        assertTrue(before >= 20)
        assertTrue(master.waiting)
        turn.cancelAndJoin()
    }

    @Test fun `closing lets go of everything`() = runTest {
        val room = Room(this)
        val master = master(room)
        room.player += "pass"
        master.turn(game(Form.CHOICE))
        master.close()
        advanceTimeBy(100_000)
        assertEquals(1, room.closed)
        assertEquals(Talk.LOADING, master.talk)
    }

    @Test fun `it isn't put away if it's wanted again straight after`() = runTest {
        val room = Room(this)
        val master = master(room)
        room.player += "pass"
        master.begin()
        master.turn(game(Form.CHOICE))
        master.close()
        master.begin()
        advanceTimeBy(100_000)
        assertEquals(0, room.closed)
    }

    @Test fun `names and numbers are written out the way they're said`() {
        val aloud = File(assets, "aloud.tsv").readLines().associate { it.substringBefore('\t') to it.substringAfter('\t') }
        assertEquals("Edward the fourth of England", aloud["Edward IV of England"])
        assertEquals("Wally", aloud["WALL·E"])
        assertEquals("What is the chemical symbol for scandium?", aloud["What is the chemical symbol for scandium?"] ?: "What is the chemical symbol for scandium?")
        assertTrue(aloud.values.all { it.isNotBlank() && '\t' !in it })
    }
}

/** The right answer, however it has to be given. */
internal fun Asked.best(): Reply = when (form) {
    Form.TYPE -> Reply.Words(question.answer)
    Form.SLIDE -> Reply.Number(question.answer.toInt())
    Form.ORDER, Form.PAIRS -> Reply.Places(places)
    else -> Reply.Pick(right)
}
