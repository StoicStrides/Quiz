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
import app.quid.core.Bonus
import app.quid.core.Category
import app.quid.core.Duel
import app.quid.core.Level
import app.quid.core.Question
import app.quid.core.Rest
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
 * Runs a game out loud: reads each question, listens for the answer, and says how it went. With [cutIn], it can be talked
 * over: it stops to listen, and picks up where it left off if that wasn't an answer.
 *
 * Call [turn] with the game as it stands, and do what it returns. It should be cancelled and called again whenever a
 * question opens or closes, so that a touch always wins. [aloud] gives the way a text is said, if that isn't how it's written.
 */
class Quizmaster(
    private val speech: Speech, private val air: Air, private val aloud: (String) -> String = { it },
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

    var speaker = Speaker.MAX
    var pace = Pace.NORMAL
    var cutIn = true

    /** Part of something said, and what comes [after] it. If it's an option, [option] says which. */
    class Piece(val text: String, val after: String = " ", val option: Int? = null)

    /** Said as one breath, such as "Is it Rome, Paris, Madrid, or Berlin?" */
    class Line(val pieces: List<Piece>) {
        /** Which option it's reading by the time it's this far through. */
        fun at(part: Float): Int? {
            val all = pieces.sumOf { it.text.length + 1 }
            var from = 0
            var now: Int? = null
            for (p in pieces) {
                if (from.toFloat() / all > part) break
                now = p.option
                from += p.text.length + 1
            }
            return now
        }
    }

    private fun line(vararg texts: String) = Line(texts.map { Piece(it) })

    /** [those], as somebody would read them out: "One, two, three, or four?" */
    private fun list(before: String?, those: List<String>, last: String, end: String) =
        Line(listOfNotNull(before?.let { Piece(it) }) + those.mapIndexed { i, s -> Piece(s, if (i == those.lastIndex) end else if (i == those.lastIndex - 1 && last.isNotEmpty()) ", $last " else ", ", i) })

    private fun words(line: Line): String {
        val out = StringBuilder()
        for ((i, p) in line.pieces.withIndex()) {
            val text = aloud(p.text)
            // A full stop in the middle of a sentence would have it stop.
            out.append(if (i < line.pieces.lastIndex && p.after != " ") text.trimEnd('.') else text).append(p.after)
        }
        return out.trim().toString().let { if (it.isNotEmpty() && it.last() !in ".?!") "$it." else it }
    }

    // --- Making speech before it's needed ---

    private class Take(val words: String, val speaker: Speaker, val pace: Pace) {
        val sound = CompletableDeferred<FloatArray>()
    }

    private val takes = LinkedHashMap<String, Take>()
    private var queue = emptyList<Take>()
    private var maker: Job? = null

    private fun take(line: Line): Take {
        val words = words(line)
        return takes.getOrPut("$speaker $pace $words") { Take(words, speaker, pace) }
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
                next.sound.complete(runCatching { if (next.words.isEmpty()) FloatArray(0) else speech.say(next.words, next.speaker, next.pace) }.getOrDefault(FloatArray(0)))
            }
        }
    }

    /** Gives back which line it was on if somebody talked over it, or null if it got to the end. */
    private suspend fun say(lines: List<Line>, then: List<Line> = emptyList(), over: Boolean = false): Int? {
        waiting = false
        own = ""
        var before = ""
        plan(lines + then)
        if (talk != Talk.LOADING) talk = Talk.READING
        try {
            for ((i, line) in lines.withIndex()) {
                val sound = synchronized(takes) { take(line) }.sound.await()
                talk = Talk.READING
                level = 0.55f
                var at = 0f
                if (air.play(sound, over && cutIn) { part -> reading = line.at(part); at = part }) {
                    // About the last five seconds of it.
                    own = "$before ${words(line).let { it.take(it.indexOf(' ', (it.length * at).toInt() + 15).takeIf { n -> n > 0 } ?: it.length) }}".takeLast(90).substringAfter(' ')
                    return i
                }
                before = words(line)
                level = 0f
                reading = null
            }
            return null
        } finally {
            reading = null
            level = 0f
        }
    }

    private suspend fun say(vararg texts: String) { say(listOf(line(*texts))) }

    // --- Listening ---

    /** What it was in the middle of saying when somebody talked over it. */
    private var own = ""

    /** Waits for one thing to be said, for as long as [ms] if that's given. */
    private suspend fun catch(ms: Long?): FloatArray? {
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
        return sound
    }

    /** What somebody meant by what they said. Null if nobody said anything within [ms]. */
    private suspend fun hear(asked: Asked?, ms: Long? = null): Heard? {
        var start = emptyList<String>()
        while (true) {
            // After "I think it's…", there's a while to finish the sentence.
            val got = catch(if (start.isEmpty()) ms else 7_000) ?: return if (start.isEmpty()) null else Heard.Thinking
            talk = Talk.THINKING
            val all = withContext(hearing) { speech.write(got, Ear.expect(asked)) }
            val written = if (own.isEmpty()) all else all.map { Ear.others(it, own, asked?.options.orEmpty().flatMap { o -> listOf(o, aloud(o)) }) }
            own = ""
            // It was only hearing itself. If there was somebody else, they'll still be talking.
            if (written.all { it.isBlank() } && !all.all { it.isBlank() }) continue
            val whole = if (start.isEmpty()) written else start.zip(written) { a, b -> "$a $b" }
            heard = whole.filter { it.isNotBlank() }.maxByOrNull { Ear.gist(it).length }?.let { if (it.length <= 60) it.lowercase().trim() else Ear.gist(it).take(60) }
            var what = Ear.understand(written, asked)
            if (start.isNotEmpty() && (what == Heard.Unclear || what is Heard.Perhaps)) what = Ear.understand(whole, asked).takeIf { it != Heard.Thinking } ?: what
            if (what != Heard.Thinking) return what
            start = whole
        }
    }

    // --- The game ---

    private fun script(asked: Asked): List<Line> {
        val question = line(asked.question.text)
        val then = PAST.containsMatchIn(asked.question.text)
        return when (asked.form) {
            Form.CHOICE -> listOf(question, list(if (then) "Was it" else "Is it", asked.options, "or", "?"))
            // These need numbers, because the names can be long to say in a row.
            Form.ORDER -> listOf(question) + asked.options.mapIndexed { i, option -> Line(listOf(Piece(NUMBERS[i], ", ", i), Piece(option, ".", i))) } + line("What’s the right order?")
            // Not on its own, because the voice mumbles anything as short as "1989".
            Form.TRUTH -> listOf(question, Line(listOf(Piece(if (then) "Was it" else "Is it"), Piece(asked.claim!!, "? "), Piece("True or false?"))))
            else -> listOf(question)
        }
    }

    /** One of [those]. The same for the same question, but not for every question. */
    private fun some(those: List<String>, asked: Asked) = those[abs(asked.question.id.hashCode()) % those.size]

    /** What to say about [reply], or about no reply at all. */
    private fun verdict(asked: Asked, reply: Reply?, right: Boolean, ranOut: Boolean): List<Line> {
        val answer = asked.question.answer
        val well = line(some(WELL, asked))
        return when {
            asked.form == Form.ORDER || asked.form == Form.PAIRS -> if (right) listOf(well) else listOf(list("The right order was", asked.question.items, "and", "."))
            asked.form == Form.TRUTH && asked.claim == answer -> listOf(if (right) well else line("It was true."))
            asked.form == Form.TRUTH -> listOf(if (right) well else line("It was false."), line("It was", answer))
            right && reply is Reply.Number && reply.value != answer.toInt() -> listOf(line("Near enough. It was", answer))
            right -> listOf(well)
            ranOut -> listOf(line("Time’s up. It was", answer))
            reply == null -> listOf(line("It was", answer))
            else -> listOf(line(some(MISSED, asked), answer))
        }
    }

    private fun after(game: Game): List<Line> = game.breaks[game.index + 1]?.let { break_(it) } ?: game.questions.getOrNull(game.index + 1)?.let(::script).orEmpty()

    suspend fun turn(game: Game): Said? {
        // What was heard stays up beside the verdict, so you can tell a wrong answer from a wrong hearing.
        if (game.shown == null || game.over) heard = null
        if (talk == Talk.LOADING) {
            // The first words are being made while the listeners load.
            if (!game.over && game.shown == null && game.rest == null) plan(opening(game) + script(game.asked))
            withContext(hearing) { speech.prepare() }
        }
        return when {
            game.over -> finish(game)
            game.rest != null -> game.rest!!.let { rest -> if (rest.points == null) bonus(rest.bonus) else medal(rest) }
            game.shown == null -> ask(game)
            else -> tell(game)
        }
    }

    private fun opening(game: Game): List<Line> = when (game.index) {
        0 -> listOf(line("Here’s the first question."))
        game.questions.lastIndex -> listOf(line(if (game.grand) "Last question, and it’s for double points." else "Last question."))
        else -> emptyList()
    }

    private suspend fun ask(game: Game): Said {
        val asked = game.asked
        fun answer(reply: Reply) = Said.Play(Move.Answer(QuidModel.ME, reply))
        // While they're thinking, it gets ready for whatever they might say, and then for the next question.
        val ahead = verdict(asked, null, right = true, ranOut = false) + verdict(asked, Reply.Words(""), right = false, ranOut = false) + after(game)
        val lines = opening(game) + script(asked)
        var from = 0
        var missed = 0
        while (true) {
            val cut = if (from < lines.size) say(lines.drop(from), then = ahead, over = true)?.plus(from) else null
            // If they talked over it and it wasn't an answer, it carries on from the start of that sentence.
            from = cut ?: lines.size
            when (val h = hear(asked, if (cut == null) null else 2_500)) {
                is Heard.Answer -> return answer(h.reply)
                is Heard.Perhaps -> {
                    heard = h.saying
                    say(listOf(Line(listOf(Piece("Did you say"), Piece(h.saying, "?")))))
                    val sure = hear(asked, 8_000)
                    if (sure is Heard.Answer) return answer(sure.reply)
                    if (sure == Heard.Do(Command.YES)) return answer(h.reply)
                    if (sure == Heard.Do(Command.PASS)) return Said.Play(Move.Pass(QuidModel.ME))
                    if (cut == null) say("Say it again?")
                }
                is Heard.Do -> when (h.command) {
                    Command.PASS -> return Said.Play(Move.Pass(QuidModel.ME))
                    Command.REPEAT -> from = lines.size - script(asked).size
                    Command.SCORE -> score(game)
                    Command.STOP -> if (sure()) return Said.Leave
                    else -> {}
                }
                // Twice is helpful. After that, it's probably somebody else talking.
                Heard.Unclear -> if (cut == null && heard != null && missed++ < 2) say("Sorry, I didn’t catch that.")
                Heard.Thinking, null -> {}
            }
        }
    }

    /** Whether they really want to stop. */
    private suspend fun sure(): Boolean {
        say("Stop the game?")
        return hear(null, 6_000).let { it == Heard.Do(Command.YES) || it == Heard.Do(Command.STOP) }
    }

    private suspend fun score(game: Game) = say("Your score is", "${game.score(QuidModel.ME)}", "so far.")

    private suspend fun tell(game: Game): Said {
        val result = game.shown!!
        val lines = verdict(result.asked, result.picks[QuidModel.ME], result.winner != null, result.ranOut)
        plan(lines + after(game))
        // After the chime.
        delay(350)
        val run = game.streak(QuidModel.ME)
        say(if (result.winner != null && run in listOf(3, 5, 7, 10)) lines + line("That’s $run in a row!") else lines, then = after(game))
        while (true) when (val h = hear(null, 2_000)) {
            is Heard.Do -> when (h.command) {
                Command.REPEAT -> say(script(result.asked) + lines, over = true)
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
        val lines = listOf(
            if (game.grand) line("That’s the end. You finished with", if (score == 1) "1 point." else "$score points.") else if (score == of) line("You got every one of them!") else line("You got", "$score", "out of", "$of."),
            line("Say again to play another, or stop."),
        )
        plan(lines)
        // The score on the screen takes this long to count up.
        delay(2_300)
        say(lines, over = true)
        repeat(6) {
            when ((hear(null, 10_000) as? Heard.Do)?.command) {
                Command.REPEAT, Command.YES, Command.NEXT -> return Said.Again
                Command.STOP, Command.NO -> { say("Goodbye."); return Said.Leave }
                else -> {}
            }
        }
        return null
    }

    // --- The bonus round ---

    /** Which pair it's on, and which was chosen once it has been. */
    var duel by mutableStateOf(0)
        private set
    var chosen by mutableStateOf<Int?>(null)
        private set

    private fun break_(bonus: Bonus) = listOf(line("Time for a bonus round! ${bonus.duels.size} quick pairs. Just tell me which comes first.")) + bonus.duels.first().let(::pair)
    private fun pair(d: Duel) = listOf(line("${d.text}."), list("Which comes first,", listOf(d.a, d.b), "or", "?"))

    private suspend fun bonus(bonus: Bonus): Said {
        var right = 0
        for ((i, d) in bonus.duels.withIndex()) {
            duel = i
            chosen = null
            heard = null
            // The same as a question with two answers, as far as listening goes.
            val asked = Asked(Question("", Category.GENERAL, null, Level.EASY, d.text, if (d.first == 0) d.a else d.b, listOf(if (d.first == 0) d.b else d.a)), listOf(d.a, d.b))
            val lines = (if (i == 0) break_(bonus).take(1) else emptyList()) + pair(d)
            val next = bonus.duels.getOrNull(i + 1)?.let(::pair).orEmpty()
            var from = 0
            var goes = 0
            while (chosen == null && goes < 3) {
                val cut = if (from < lines.size) say(lines.drop(from), then = next, over = true)?.plus(from) else null
                from = cut ?: lines.size
                when (val h = hear(asked, if (cut == null) 9_000 else 2_500)) {
                    is Heard.Answer -> chosen = (h.reply as Reply.Pick).option
                    is Heard.Perhaps -> chosen = (h.reply as Reply.Pick).option
                    is Heard.Do -> when (h.command) {
                        Command.PASS -> break
                        Command.REPEAT -> from = if (i == 0) 1 else 0
                        Command.STOP -> if (sure()) return Said.Leave
                        else -> {}
                    }
                    else -> if (cut == null) goes++
                }
            }
            val good = chosen == d.first
            if (good) right++
            if (chosen == null) chosen = d.first
            if (good) Feel.right(right) else Feel.wrong()
            delay(300)
            say(listOf(if (good) line(WELL[i % WELL.size]) else line("No, it was", if (d.first == 0) d.a else d.b)), then = next)
        }
        return Said.Play(Move.Mark(QuidModel.ME, right * 100))
    }

    private suspend fun medal(rest: Rest): Said {
        val points = rest.points?.get(QuidModel.ME) ?: 0
        val lines = listOf(line("You got", rest.bonus.say(rest.marks[QuidModel.ME] ?: 0) + ".", listOf("No medal this time, but good try.", "That’s a bronze, for one bonus point.", "That’s a silver, for two bonus points!", "That’s gold, for three bonus points!")[points]))
        plan(lines)
        // After the drum roll.
        delay(Feel.ROLL_MS + 700)
        say(lines)
        hear(null, 1_500)
        return Said.Play(Move.Next)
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

    /** Switches the microphone off at once, for when Quid isn't on the screen any more. */
    fun rest() = air.rest()

    companion object {
        private val PAST = Regex("\\b(did|was|were|had|wrote|sang|won|painted|composed|directed|invented|discovered|founded|released|played|became|came|starred|built|designed|led|ruled|died|born)\\b")
        private val NUMBERS = listOf("One.", "Two.", "Three.", "Four.")
        private val WELL = listOf("That’s right.", "Yes, that’s it.", "Correct.", "That’s spot on.", "You got it.", "Nice one, that’s right.", "Well done, that’s it.", "Exactly right.")
        private val MISSED = listOf("No, it’s", "Not this time. It’s", "Not quite. It’s", "Afraid not. It’s", "Good guess, but it’s")
    }
}
