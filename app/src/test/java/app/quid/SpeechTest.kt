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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random

/**
 * Plays with the real voice and the real listeners, against a player who is another of the voices. It needs the speech
 * library for a computer, so it only runs when it's told where that is: see voice/README.md.
 */
class SpeechTest {
    private val library = System.getProperty("quid.speech").orEmpty()

    private fun slower(sound: FloatArray): FloatArray = FloatArray(sound.size * Speech.HEARD / Speech.SPOKEN) { i ->
        // An average over the gap is a good enough filter for speech.
        val at = i * 1.5f
        val k = at.toInt()
        val part = at - k
        0.4f * sound[k] * (1 - part) + 0.4f * sound[(k + 1).coerceAtMost(sound.lastIndex)] * part
    }

    @Test fun `a game with real speech, talking over it`() = runBlocking {
        assumeTrue(library.isNotEmpty())
        val speech = Sherpa(null, File("src/release/assets/voice").path)
        speech.prepare()
        val den = Den()
        val master = Quizmaster(speech, Booth(den), { spoken[it] })
        // What the player will say while it's listening, and what they'll say over the top and when.
        val player = ConcurrentLinkedDeque<FloatArray>()
        val over = AtomicReference<Pair<Int, FloatArray>?>()
        var fired = false
        var tries = 0
        den.player = { d ->
            over.get()?.let { o -> if (d.spoken >= o.first) { over.set(null); fired = true; tries++; o.second } else null } ?: if (master.waiting && d.silence > 95) { over.set(null); player.poll() } else null
        }
        val random = Random(System.getProperty("quid.seed")?.toInt() ?: 11)
        val forms = setOf(Form.CHOICE, Form.TRUTH, Form.TYPE, Form.SLIDE, Form.ORDER)
        val count = 16
        var game = Game(Picker(random).pick(pack.filterNot { it.needsEyes }, count, emptyList(), forms), listOf(QuidModel.ME), null)
        val who = listOf(Speaker.GEORGE, Speaker.LILY, Speaker.LEWIS, Speaker.ALICE)
        val numbers = listOf("One.", "Two.", "Three.", "Four.")
        var straight = 0
        while (!game.over) {
            var talked = false
            fired = false
            if (game.shown == null) {
                val q: Asked = game.asked
                fun say(sounds: String) = slower(speech.say(Spoken("", sounds), who[game.index % 4], Pace.NORMAL))
                val words = when (q.form) {
                    Form.TRUTH -> if (q.right == 0) "I θˈɪŋk ðæts tɹˈuː." else "I θˈɪŋk ɪts fˈɔːls."
                    Form.ORDER -> q.places.joinToString(" ") { spoken.getValue(numbers[it]).trimEnd('.') + "," }.trimEnd(',') + "."
                    else -> listOf("I θˈɪŋk ɪts ", "ɪts ", "").random(random) + spoken.getValue(q.question.answer) + "."
                }
                run {
                    player.clear()
                    // Most of the time, over the top. If that isn't heard, it's said again afterwards.
                    talked = game.index > 0 && random.nextInt(3) > 0
                    if (talked) over.set(random.nextInt(50, 150) to say(words))
                    player += say(words)
                    player += if (q.form == Form.TRUTH) say(words) else say("jˈɛs.")
                    player += say(words)
                    player += say("I dˈQnt nˈQ.")
                }
            } else player.clear()
            val said = master.turn(game)
            over.set(null)
            val move = (said as Said.Play).move
            if (move is Move.Answer) {
                val right = game.asked.isRight(move.reply)
                val first = player.size == 4
                talked = fired
                if (talked && right && first) straight++
                println("${game.asked.form}${if (talked) " over" else ""}: ${game.asked.question.answer.ifEmpty { game.asked.question.items.joinToString() }} -> heard ${master.heard}${if (talked && !first) " only afterwards" else ""} -> ${if (right) "right" else "WRONG ${move.reply}"}")
            } else if (move is Move.Pass) println("never understood ${game.asked}")
            game = game.after(move)
        }
        val score = game.score(QuidModel.ME)
        println("$score of $count. Talked over $tries times, and heard straight away $straight times")
        master.close()
        assertTrue("only $score", score >= count - 2)
        assertTrue("only $straight of $tries", straight >= tries * 0.7)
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
            val quiet = FloatArray(Speech.HEARD)
            val all = quiet + slower(speech.say(Spoken("", spoken.getValue("$year") + "."), Speaker.entries[(n + k * 2) % 8], Pace.NORMAL)) + quiet + quiet
            var sound: FloatArray? = null
            val ears = speech.ears()
            for (i in 0..all.size - Sherpa.BLOCK step Sherpa.BLOCK) if (sound == null) sound = ears.take(FloatArray(Sherpa.BLOCK) { all[i + it] + (kotlin.random.Random.nextFloat() - 0.5f) * 0.006f })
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
            val sound = slower(speech.say(Spoken(text, spoken.getValue(text)), speaker, Pace.NORMAL))
            val written = speech.write(FloatArray(4_000) + sound + FloatArray(4_000), emptyList())
            all++
            if (written.maxOf { Match.likeness(it, text) } >= 0.8f) clear++ else println("$speaker: $text was heard as $written")
        }
        println("$clear of $all phrases were clear")
        speech.close()
        assertTrue("$clear of $all", clear >= all * 0.95)
    }
}
