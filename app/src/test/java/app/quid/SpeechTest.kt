package app.quid

import app.quid.core.Asked
import app.quid.core.Ear
import app.quid.core.Form
import app.quid.core.Game
import app.quid.core.Heard
import app.quid.core.Match
import app.quid.core.Mini
import app.quid.core.Move
import app.quid.core.Numbers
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

    private fun sherpa() = Sherpa(null, File("src/release/assets/voice").path)

    private fun slower(sound: FloatArray) = Booth.slower(sound).also { for (i in it.indices) it[i] *= 0.4f }

    @Test fun `a game with real speech, talking over it`() = runBlocking {
        assumeTrue(library.isNotEmpty())
        val speech = sherpa()
        speech.prepare()
        val den = Den()
        val master = Quizmaster(speech, Booth(den))
        // What the player will say while it's listening, and what they'll say over the top and when.
        val player = ConcurrentLinkedDeque<FloatArray>()
        val over = AtomicReference<Pair<Int, FloatArray>?>()
        var fired = false
        var clips = emptyList<FloatArray>()
        var tries = 0
        val history = ArrayList<String>()
        den.player = { d ->
            master.heard?.let { if (history.lastOrNull() != it) history += it }
            if (clips.isNotEmpty()) (if (master.waiting && d.silence > 95) clips[master.duel] else null) else over.get()?.let { o -> if (d.spoken >= o.first) { over.set(null); fired = true; tries++; o.second } else null } ?: if (master.waiting && d.silence > 95) { over.set(null); player.poll() } else null
        }
        val random = Random(System.getProperty("quid.seed")?.toInt() ?: 11)
        val forms = setOf(Form.CHOICE, Form.TRUTH, Form.TYPE, Form.SLIDE, Form.ORDER)
        val count = 16
        val questions = Picker(random).pick(pack.filterNot { it.needsEyes }, count, emptyList(), forms)
        var game = Game(questions, listOf(QuidModel.ME), null, breaks = Game.breaks(questions, setOf(Mini.FIRST), pack, random, QuidModel.SPOKEN_DUELS), grand = true)
        var pairs = 0
        var known = 0
        val who = listOf(Speaker.THEO, Speaker.RUBY, Speaker.MAX, Speaker.SKYE)
        val numbers = listOf("one", "two", "three", "four")
        var straight = 0
        while (!game.over) {
            val rest = game.rest
            if (rest != null) {
                if (rest.points == null) {
                    val duels = rest.bonus.duels
                    // Every other one is said in a sentence.
                    clips = duels.mapIndexed { i, d -> (if (d.first == 0) d.a else d.b).let { slower(speech.say(if (i % 2 == 0) "I think it’s $it." else "It’s $it, isn’t it?", who[i % 4], Pace.NORMAL)) } }
                }
                val move = (master.turn(game) as Said.Play).move
                if (move is Move.Mark) {
                    val right = (move.mark + 99) / 100
                    pairs += rest.bonus.duels.size; known += right
                    println("Bonus round: $right of ${rest.bonus.duels.size}. ${rest.bonus.duels.joinToString { "${it.text}: ${it.a} or ${it.b}, ${it.first + 1}" }} -> $history")
                }
                history.clear()
                clips = emptyList()
                game = game.after(move)
                continue
            }
            var talked = false
            fired = false
            if (game.shown == null) {
                val q: Asked = game.asked
                fun say(words: String) = slower(speech.say(words, who[game.index % 4], Pace.NORMAL))
                val words = when (q.form) {
                    Form.TRUTH -> if (q.right == 0) listOf("I think that’s true.", "That sounds right to me.").random(random) else listOf("No, that’s false.", "I think that’s wrong.").random(random)
                    Form.ORDER -> q.places.joinToString(", ") { numbers[it] } + "."
                    else -> listOf("Ooh, I think it’s %s.", "It’s %s, isn’t it?", "%s.", "I reckon that’s %s.").random(random).format(q.question.answer)
                }
                run {
                    player.clear()
                    // Most of the time, over the top. If that isn't heard, it's said again afterwards.
                    talked = game.index > 0 && random.nextInt(3) > 0
                    if (talked) over.set(random.nextInt(50, 150) to say(words))
                    player += say(words)
                    player += if (q.form == Form.TRUTH) say(words) else say("Yes, it is.")
                    player += say(words)
                    player += say("I don’t know.")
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
                println("${game.asked.form}${if (talked) " over" else ""}: ${game.asked.question.answer.ifEmpty { game.asked.question.items.joinToString() }} -> heard ${history + listOfNotNull(master.heard)}${if (talked && !first) " only afterwards" else ""} -> ${if (right) "right" else "WRONG ${move.reply}"}")
            } else if (move is Move.Pass) println("never understood ${game.asked.form} ${game.asked.question.text} ${game.asked.question.answer} from $history")
            history.clear()
            game = game.after(move)
        }
        val score = game.results.count { it.winner != null }
        println("$known of $pairs pairs, and $score of $count questions. Talked over $tries times, and heard straight away $straight times")
        master.close()
        assertTrue("only $score", score >= count - 3)
        assertTrue("only $known of $pairs pairs", known >= pairs * 0.8)
        assertTrue("only $straight of $tries", straight >= tries * 0.5)
    }

    @Test fun `years are understood`() = runBlocking {
        assumeTrue(library.isNotEmpty())
        val speech = sherpa()
        var right = 0
        var wrong = 0
        val years = listOf(1066, 1492, 1789, 1805, 1879, 1900, 1912, 1945, 1969, 1980, 1989, 1999, 2000, 2004, 2016)
        for ((n, year) in years.withIndex()) for (k in 0..3) {
            val q = pack.first { Form.SLIDE in it.forms }.copy(answer = "$year")
            val asked = Picker().ask(q, Form.SLIDE)
            val quiet = FloatArray(Speech.HEARD)
            val all = quiet + slower(speech.say("I think it was $year.", Speaker.entries[(n + k) % 4], Pace.NORMAL)) + quiet + quiet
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

    /** Real questions, written down again by the listeners. */
    @Test fun `every voice reads questions clearly`() {
        assumeTrue(library.isNotEmpty())
        val speech = sherpa()
        val random = Random(6)
        for (speaker in Speaker.entries) {
            var clear = 0
            var spent = 0L
            var length = 0f
            val asked = pack.filter { Form.CHOICE in it.forms && !it.needsEyes }.shuffled(random).take(12).map { it.text + " Is it " + it.wrong.joinToString(", ") + ", or " + it.answer + "?" }
            for (text in asked) {
                val from = System.nanoTime()
                val sound = speech.say(text, speaker, Pace.NORMAL)
                spent += System.nanoTime() - from
                length += sound.size / Speech.SPOKEN.toFloat()
                val written = speech.write(FloatArray(4_000) + slower(sound) + FloatArray(4_000), emptyList())
                val how = written.maxOf { Match.likeness(Match.plain(Numbers.say(it)), Match.plain(Numbers.say(text))) }
                if (how >= 0.8f) clear++ else println("$speaker: $text was heard as $written")
            }
            println("$speaker: $clear of 12 clear, at ${"%.2f".format(spent / 1e9 / length)} of the time it takes to say")
            assertTrue("$speaker $clear", clear >= 10)
        }
        speech.close()
    }

    @Test fun `what it says between rounds is clear`() {
        assumeTrue(library.isNotEmpty())
        val speech = sherpa()
        val lines = listOf(
            "Time for a bonus round! 5 quick pairs. Just tell me which comes first.", "That’s 3 in a row!", "That’s 10 in a row!", "Last question, and it’s for double points.", "No, it was Sodium.",
            "You got 5 of 5. That’s gold, for three bonus points!", "You got 4 of 5. That’s a silver, for two bonus points!", "You got 3 of 5. That’s a bronze, for one bonus point.", "You got 0 of 5. No medal this time, but good try.",
            "That’s the end. You finished with 1 point.", "That’s the end. You finished with 18 points.", "Films in order, oldest first.", "Monarchs in order of when they came to the throne.", "Which comes first, Jupiter or Mars?",
        )
        val unclear = Speaker.entries.flatMap { speaker ->
            lines.mapNotNull { text ->
                val written = speech.write(FloatArray(4_000) + slower(speech.say(text, speaker, Pace.NORMAL)) + FloatArray(4_000), emptyList())
                "$speaker: $text was heard as $written".takeIf { written.maxOf { Match.likeness(Match.plain(Numbers.say(it)), Match.plain(Numbers.say(text))) } < 0.8f }
            }
        }
        unclear.forEach(::println)
        println("${Speaker.entries.size * lines.size - unclear.size} of ${Speaker.entries.size * lines.size} clear")
        speech.close()
        assertTrue("$unclear", unclear.size <= 3 && unclear.none { it.startsWith("MAX") })
    }
}
