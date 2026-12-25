package app.quid

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.quid.core.Asked
import app.quid.core.Command
import app.quid.core.Ear
import app.quid.core.Form
import app.quid.core.Game
import app.quid.core.Heard
import app.quid.core.Move
import app.quid.core.Reply
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

enum class Talk { LOADING, READING, LISTENING, THINKING }

/** What was decided out loud. */
sealed interface Said {
    data class Play(val move: Move) : Said
    data object Again : Said
    data object Leave : Said
}

/**
 * Runs a game out loud: reads each question, listens for the answer, and says how it went. It never listens while it's
 * talking, or it would hear itself.
 *
 * Call [turn] with the game as it stands, and do what it returns. It should be cancelled and called again whenever a
 * question opens or closes, so that a touch always wins. [said] gives the sounds of a text.
 */
class Quizmaster(
    private val speech: Speech, private val air: Air, private val said: (String) -> String?,
    private val making: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
    private val hearing: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
) {
    var talk by mutableStateOf(Talk.LOADING)
        private set
    /** How loud it is, from 0 to 1, for something to move to. */
    var level by mutableFloatStateOf(0f)
        private set
    /** What it thinks somebody said, for them to see. */
    var heard by mutableStateOf<String?>(null)
        private set
    /** Which option it's reading. */
    var reading by mutableStateOf<Int?>(null)
        private set
    /** True while it's waiting for somebody to speak, which is the only time that the clock runs. */
    var waiting by mutableStateOf(false)
        private set

    /** Whether anybody still needs the voice. It can be asked for again before it has finished being put away. */
    @Volatile private var wanted = false

    var speaker = Speaker.EMMA
    var pace = Pace.NORMAL

    /** Texts said as one breath, such as "One. Paris." */
    class Line(val texts: List<String>, val option: Int? = null, val list: Boolean = false)

    private fun line(vararg texts: String, option: Int? = null) = Line(texts.toList(), option)

    private fun sounds(line: Line): String = line.texts.mapNotNull(said).mapIndexed { i, s -> if (i < line.texts.lastIndex && line.option == null) s.trimEnd('.') + if (line.list && i > 0) "," else "" else s }
        .joinToString(" ").let { if (it.isNotEmpty() && it.last() !in ".?!") "$it." else it }

    // --- Making speech before it's needed ---

    private class Take(val sounds: String, val speaker: Speaker, val pace: Pace) {
        val sound = CompletableDeferred<FloatArray>()
    }

    private val takes = LinkedHashMap<String, Take>()
    private var queue = emptyList<Take>()
    private var maker: Job? = null

    private fun take(line: Line): Take {
        val sounds = sounds(line)
        return takes.getOrPut("$speaker $pace $sounds") { Take(sounds, speaker, pace) }
    }

    /** Makes [lines] next, in this order, and forgets anything else that was going to be made. */
    private fun plan(lines: List<Line>): Unit = synchronized(takes) {
        val wanted = lines.map(::take)
        queue = wanted.filter { !it.sound.isCompleted }
        val keep = wanted.toSet()
        if (takes.size > 80) takes.values.filter { it !in keep }.take(takes.size - 80).toSet().let { old -> takes.values.removeAll(old) }
        if (maker?.isActive != true && queue.isNotEmpty()) maker = CoroutineScope(making).launch {
            while (true) {
                val next = synchronized(takes) {
                    queue.firstOrNull { !it.sound.isCompleted }.also { found -> queue = queue.filter { it !== found }; if (found == null) maker = null }
                } ?: break
                next.sound.complete(runCatching { if (next.sounds.isEmpty()) FloatArray(0) else speech.say(next.sounds, next.speaker, next.pace) }.getOrDefault(FloatArray(0)))
            }
        }
    }

    private suspend fun say(lines: List<Line>, then: List<Line> = emptyList()) {
        waiting = false
        plan(lines + then)
        if (talk != Talk.LOADING) talk = Talk.READING
        try {
            for (line in lines) {
                val sound = synchronized(takes) { take(line) }.sound.await()
                talk = Talk.READING
                reading = line.option
                level = 0.55f
                air.play(sound)
                level = 0f
            }
        } finally {
            reading = null
            level = 0f
        }
    }

    private suspend fun say(vararg texts: String) = say(listOf(line(*texts)))

    // --- Listening ---

    /** Listens for one thing to be said, for as long as [ms] if that's given. Null if nothing was. */
    private suspend fun hear(asked: Asked?, ms: Long? = null): Heard? {
        val ears = withContext(hearing) { speech.ears() }
        var sound: FloatArray? = null
        try {
            talk = Talk.LISTENING
            waiting = true
            suspend fun listen() {
                while (sound == null) air.listen { block ->
                    level = level * 0.6f + (loudness(block) * 9f).coerceAtMost(1f) * 0.4f
                    sound = ears.take(block)
                    waiting = sound == null && !ears.speaking
                    sound == null
                }
            }
            if (ms == null) listen()
            // Somebody who's in the middle of a word gets to finish it.
            else if (withTimeoutOrNull(ms) { listen() } == null && ears.speaking) withTimeoutOrNull(4_000) { listen() }
        } finally {
            waiting = false
            level = 0f
            ears.close()
        }
        val got = sound ?: return null
        talk = Talk.THINKING
        val written = withContext(hearing) { speech.write(got, Ear.expect(asked)) }
        val what = Ear.understand(written, asked)
        heard = written.map(Ear::gist).filter { it.isNotEmpty() }.maxByOrNull { it.length }?.take(60)
        return what
    }

    // --- The game ---

    private fun script(asked: Asked): List<Line> {
        val question = line(asked.question.text)
        fun options() = asked.options.mapIndexed { i, option -> line(NUMBERS[i], option, option = i) }
        return when (asked.form) {
            Form.CHOICE -> listOf(question) + options()
            Form.ORDER -> listOf(question) + options() + line("Say the numbers in order.")
            Form.TRUTH -> listOf(question, line(asked.claim!!), line("True or false?"))
            else -> listOf(question)
        }
    }

    /** What to say about [reply], or about no reply at all. */
    private fun verdict(asked: Asked, reply: Reply?, right: Boolean, ranOut: Boolean): List<Line> {
        val answer = asked.question.answer
        // The same for the same question, but not for every question.
        val well = WELL[abs(asked.question.id.hashCode()) % WELL.size]
        return when {
            asked.form == Form.ORDER || asked.form == Form.PAIRS -> if (right) listOf(line(well)) else listOf(Line(listOf("The right order was") + asked.question.items, list = true))
            asked.form == Form.TRUTH && asked.claim == answer -> listOf(if (right) line(well) else line("It was true."))
            asked.form == Form.TRUTH -> listOf(line(if (right) well else "It was false."), line("It was", answer))
            right && reply is Reply.Number && reply.value != answer.toInt() -> listOf(line("Near enough. It was", answer))
            right -> listOf(line(well))
            ranOut -> listOf(line("Time’s up. It was", answer))
            reply == null -> listOf(line("It was", answer))
            else -> listOf(line("No, it’s", answer))
        }
    }

    private fun after(game: Game): List<Line> = game.questions.getOrNull(game.index + 1)?.let(::script).orEmpty()

    suspend fun turn(game: Game): Said? {
        // What was heard stays up beside the verdict, so you can tell a wrong answer from a wrong hearing.
        if (game.shown == null || game.over) heard = null
        if (talk == Talk.LOADING) {
            // The first words are being made while the listeners load.
            if (!game.over && game.shown == null) plan(opening(game) + script(game.asked))
            withContext(hearing) { speech.prepare() }
        }
        return when {
            game.over -> finish(game)
            game.shown == null -> ask(game)
            else -> tell(game)
        }
    }

    private fun opening(game: Game): List<Line> = when (game.index) {
        0 -> listOf(line("Here’s the first question."))
        game.questions.lastIndex -> listOf(line("Last question."))
        else -> emptyList()
    }

    private suspend fun ask(game: Game): Said {
        val asked = game.asked
        fun answer(reply: Reply) = Said.Play(Move.Answer(QuidModel.ME, reply))
        // While they're thinking, it gets ready for whatever they might say, and then for the next question.
        val ahead = verdict(asked, null, right = true, ranOut = false) + verdict(asked, Reply.Words(""), right = false, ranOut = false) + after(game)
        say(opening(game) + script(asked), then = ahead)
        var missed = 0
        while (true) when (val h = hear(asked)) {
            null -> {}
            is Heard.Answer -> return answer(h.reply)
            is Heard.Perhaps -> {
                heard = h.saying
                if (said(h.saying) != null) say("Did you say", h.saying) else say("Is that your answer?")
                val sure = hear(asked)
                if (sure is Heard.Answer) return answer(sure.reply)
                if (sure == Heard.Do(Command.YES)) return answer(h.reply)
                if (sure == Heard.Do(Command.PASS)) return Said.Play(Move.Pass(QuidModel.ME))
                say("Say it again?")
            }
            is Heard.Do -> when (h.command) {
                Command.PASS -> return Said.Play(Move.Pass(QuidModel.ME))
                Command.REPEAT -> say(script(asked), then = ahead)
                Command.SCORE -> score(game)
                Command.STOP -> if (sure()) return Said.Leave
                else -> {}
            }
            // Twice is helpful. After that, it's probably somebody else talking.
            Heard.Unclear -> if (heard != null && missed++ < 2) say("Sorry, I didn’t catch that.")
        }
    }

    /** Whether they really want to stop. */
    private suspend fun sure(): Boolean {
        say("Stop the game?")
        return hear(null, 6_000).let { it == Heard.Do(Command.YES) || it == Heard.Do(Command.STOP) }
    }

    private suspend fun score(game: Game) = say("Your score is", "${game.score(QuidModel.ME)}.", "so far.")

    private suspend fun tell(game: Game): Said {
        val result = game.shown!!
        val lines = verdict(result.asked, result.picks[QuidModel.ME], result.winner != null, result.ranOut)
        plan(lines + after(game))
        // After the chime.
        delay(350)
        say(lines, then = after(game))
        while (true) when (val h = hear(null, 2_000)) {
            is Heard.Do -> when (h.command) {
                Command.REPEAT -> say(script(result.asked) + lines)
                Command.SCORE -> score(game)
                Command.STOP -> if (sure()) return Said.Leave
                else -> return Said.Play(Move.Next)
            }
            else -> return Said.Play(Move.Next)
        }
    }

    private suspend fun finish(game: Game): Said? {
        val score = game.score(QuidModel.ME)
        val of = game.results.size
        val lines = listOf(if (score == of) line("You got every one of them!") else line("You got", "$score.", "out of", "$of."), line("Say again to play another, or stop."))
        plan(lines)
        // The score on the screen takes this long to count up.
        delay(2_300)
        say(lines)
        repeat(6) {
            when ((hear(null, 10_000) as? Heard.Do)?.command) {
                Command.REPEAT, Command.YES, Command.NEXT -> return Said.Again
                Command.STOP, Command.NO -> { say("Goodbye."); return Said.Leave }
                else -> {}
            }
        }
        return null
    }

    /** Lets somebody hear the voice they've chosen. */
    suspend fun sample() {
        wanted = true
        say("Hello. This is how I sound.")
    }

    fun begin() {
        wanted = true
        air.begin()
    }

    /** Lets go of everything. The next [turn] loads it again. */
    fun close() {
        wanted = false
        air.end()
        synchronized(takes) { takes.clear(); queue = emptyList() }
        talk = Talk.LOADING
        // Nothing can be using it here, because everything that does runs on one of these two.
        CoroutineScope(making).launch { withContext(hearing) { if (!wanted) speech.close() } }
    }

    /** Every text that this can say about [asked], and at any other time. */
    fun everything(asked: Asked): List<String> =
        (script(asked) + verdict(asked, null, true, false) + verdict(asked, null, false, false) + verdict(asked, null, false, true) + verdict(asked, Reply.Words(""), false, false)).flatMap { it.texts }

    companion object {
        private val NUMBERS = listOf("One.", "Two.", "Three.", "Four.")
        val WELL = listOf("That’s right.", "Yes, that’s it.", "Correct.", "That’s spot on.", "You got it.")
        val ASIDES = listOf(
            "Here’s the first question.", "Last question.", "Did you say", "Is that your answer?", "Say it again?", "Sorry, I didn’t catch that.", "Stop the game?", "Your score is", "so far.",
            "Near enough. It was", "You got every one of them!", "You got", "out of", "Say again to play another, or stop.", "Goodbye.", "Hello. This is how I sound.",
        ) + (0..30).map { "$it." }
    }
}
