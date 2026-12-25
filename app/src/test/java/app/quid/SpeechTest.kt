package app.quid

import app.quid.core.Asked
import app.quid.core.Ear
import app.quid.core.Form
import app.quid.core.Game
import app.quid.core.Heard
import app.quid.core.Match
import app.quid.core.Move
import app.quid.core.Picker
import app.quid.core.Reply
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/**
 * Plays with the real voice and the real listeners, against a player who is another of the voices. It needs the speech
 * library for a computer, so it only runs when it's told where that is: see voice/README.md.
 */
class SpeechTest {
    private val library = System.getProperty("quid.speech").orEmpty()

    /** Plays the player's voice into the microphone, and keeps everything that Quid says. */
    private class Table : Air {
        val player = ArrayDeque<FloatArray>()
        val random = Random(4)
        var spoke = 0f
        override suspend fun play(sound: FloatArray) { spoke += sound.size / Speech.SPOKEN.toFloat(); delay(1) }
        override suspend fun listen(onBlock: (FloatArray) -> Boolean) {
            val quiet = FloatArray(Speech.HEARD)
            val sound = quiet + (player.removeFirstOrNull() ?: FloatArray(0)) + quiet + quiet
            for (i in 0..sound.size - Sherpa.BLOCK step Sherpa.BLOCK) {
                // Nowhere is ever silent.
                val block = FloatArray(Sherpa.BLOCK) { sound[i + it] + (random.nextFloat() - 0.5f) * 0.006f }
                if (!onBlock(block)) return
            }
            delay(5)
        }
    }

    private fun slower(sound: FloatArray): FloatArray = FloatArray(sound.size * Speech.HEARD / Speech.SPOKEN) { i ->
        // An average over the gap is a good enough filter for speech.
        val at = i * 1.5f
        val k = at.toInt()
        val part = at - k
        sound[k] * (1 - part) + sound[(k + 1).coerceAtMost(sound.lastIndex)] * part
    }

    @Test fun `a game with real speech`() = runBlocking {
        assumeTrue(library.isNotEmpty())
        val speech = Sherpa(null, File("src/release/assets/voice").path)
        val began = System.nanoTime()
        speech.prepare()
        println("loaded in ${(System.nanoTime() - began) / 1_000_000} ms")
        val table = Table()
        val master = Quizmaster(speech, table, { spoken[it] })
        val forms = setOf(Form.CHOICE, Form.TRUTH, Form.TYPE, Form.SLIDE, Form.ORDER)
        val count = 10
        var game = Game(Picker(Random(System.getProperty("quid.seed")?.toInt() ?: 11)).pick(pack.filterNot { it.needsEyes }, count, emptyList(), forms), listOf(QuidModel.ME), null)
        val who = listOf(Speaker.GEORGE, Speaker.LILY, Speaker.LEWIS, Speaker.ALICE)
        val numbers = listOf("One.", "Two.", "Three.", "Four.")
        var asked = 0
        while (!game.over) {
            if (game.shown == null) {
                println("asking ${game.asked.form} ${game.asked.question.text} ${game.asked.options} ${game.asked.claim}")
                val q: Asked = game.asked
                val words = when (q.form) {
                    Form.TRUTH -> if (q.right == 0) "ɪts tɹˈuː." else "I θˈɪŋk ɪts fˈɔːls."
                    Form.ORDER -> q.places.joinToString(" ") { spoken.getValue(numbers[it]).trimEnd('.') + "," }.trimEnd(',') + "."
                    else -> spoken.getValue(q.question.answer) + "."
                }
                table.player += slower(speech.say(words, who[game.index % 4], Pace.NORMAL))
                // In case it asks whether that was the answer, or didn't hear.
                repeat(2) {
                    table.player += if (q.form == Form.TRUTH) table.player.last() else slower(speech.say("jˈɛs.", who[game.index % 4], Pace.NORMAL))
                    table.player += table.player.first()
                }
                table.player += slower(speech.say("I dˈQnt nˈQ.", who[game.index % 4], Pace.NORMAL))
                asked++
            } else table.player.clear()
            val said = master.turn(game)
            val move = (said as Said.Play).move
            if (move is Move.Pass) println("never understood ${game.asked}")
            if (move is Move.Answer) println("${game.asked.form}: ${game.asked.question.answer.ifEmpty { game.asked.question.items.joinToString() }} -> heard ${master.heard} at try ${7 - table.player.size - 1} -> ${if (game.asked.isRight(move.reply)) "right" else "WRONG ${move.reply}"}")
            game = game.after(move)
        }
        val score = game.score(QuidModel.ME)
        println("$score of $asked, after ${table.spoke.toInt()} seconds of talking, in ${(System.nanoTime() - began) / 1_000_000_000} s")
        master.close()
        assertTrue("only $score", score >= count - 2)
    }

    @Test fun `years are understood`() = runBlocking {
        assumeTrue(library.isNotEmpty())
        val speech = Sherpa(null, File("src/release/assets/voice").path)
        var right = 0
        var wrong = 0
        val years = listOf(1066, 1492, 1789, 1805, 1879, 1900, 1912, 1945, 1969, 1980, 1989, 1999, 2000, 2004, 2016)
        for ((n, year) in years.withIndex()) for (k in 0..3) {
            val q = pack.first { Form.SLIDE in it.forms }.copy(answer = "$year")
            val asked = Picker().ask(q, Form.SLIDE)
            val table = Table()
            table.player += slower(speech.say(spoken.getValue("$year") + ".", Speaker.entries[(n + k * 2) % 8], Pace.NORMAL))
            var sound: FloatArray? = null
            val ears = speech.ears()
            table.listen { sound = ears.take(it); sound == null }
            ears.close()
            val written = sound?.let { speech.write(it, Ear.expect(asked)) }.orEmpty()
            val got = Ear.understand(written, asked)
            if (got == Heard.Answer(Reply.Number(year))) right++ else println("$year was written as $written and taken for $got")
            if (got is Heard.Answer && got.reply != Reply.Number(year)) wrong++
        }
        println("$right of ${years.size * 4} years, and $wrong mistaken")
        speech.close()
        assertTrue("$right", right >= years.size * 4 * 0.9)
        assertTrue("$wrong", wrong <= 1)
    }

    /** Quid's own set phrases, written down again by the listeners. The voice is at its worst with very short ones. */
    @Test fun `every voice says the set phrases clearly`() {
        assumeTrue(library.isNotEmpty())
        val speech = Sherpa(null, File("src/release/assets/voice").path)
        var clear = 0
        var all = 0
        for (text in Quizmaster.ASIDES.filter { it.first().isLetter() } + Quizmaster.WELL + listOf("It was true.", "It was false.", "True or false?")) for (speaker in Speaker.entries) {
            val sound = slower(speech.say(spoken.getValue(text), speaker, Pace.NORMAL))
            val written = speech.write(FloatArray(4_000) + sound + FloatArray(4_000), emptyList())
            all++
            if (written.maxOf { Match.likeness(it, text) } >= 0.8f) clear++ else println("$speaker: $text was heard as $written")
        }
        println("$clear of $all phrases were clear")
        speech.close()
        assertTrue("$clear of $all", clear >= all * 0.95)
    }
}
