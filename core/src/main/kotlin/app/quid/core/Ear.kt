package app.quid.core

/** What can be said at any time, whatever the question is. */
enum class Command { PASS, REPEAT, NEXT, STOP, YES, NO, SCORE }

/** What Quid made of something that was said. */
sealed interface Heard {
    data class Answer(val reply: Reply) : Heard
    data class Do(val command: Command) : Heard
    /** It might have been this, so it's worth asking. */
    data class Perhaps(val reply: Reply, val saying: String) : Heard
    /** Something was said, but nothing that means anything here. */
    data object Unclear : Heard
}

/**
 * Works out what was said from what each of the listeners wrote down. There are two of them, because each catches short
 * words that the other misses.
 *
 * A command only counts when it's all that was said, so "Khyber Pass" isn't a pass.
 */
object Ear {
    private val commands = mapOf(
        Command.PASS to "pass, i pass, skip, skip it, skip this, dont know, i dont know, no idea, i have no idea, havent a clue, i havent a clue, havent got a clue, not a clue, give up, i give up, no clue, dunno, i dunno",
        Command.REPEAT to "repeat, repeat that, repeat it, repeat the question, repeat please, say that again, say it again, again, again please, pardon, sorry, what, what was that, come again, read it again, one more time, can you repeat that",
        Command.NEXT to "next, next one, next question, carry on, continue, go on, move on, ready, im ready",
        Command.STOP to "stop, stop it, stop the game, stop playing, quit, end the game, finish, stop stop",
        Command.YES to "yes, yeah, yep, yup, yes it is, thats it, thats right, yes please, correct, uh huh, yess",
        Command.NO to "no, nope, nah, no it isnt, no it wasnt, no thats wrong, now, know",
        Command.SCORE to "score, whats my score, whats the score, my score, how am i doing",
    ).flatMap { (command, sayings) -> sayings.split(", ").map { it to command } }.toMap()

    // What the listeners really wrote when people said these, as well as the words themselves.
    private val numbers = listOf(
        "one, won, wan, juan, bun, ban, wun, 1, number one, option one, the first one, first one, first",
        "two, to, too, tw, tu, tour, chew, 2, number two, option two, the second one, second one, second",
        "three, free, threes, 3, number three, option three, the third one, third one, third, tree",
        "four, for, fore, ford, fours, 4, number four, option four, the fourth one, fourth one, fourth, the last one, last one",
    ).flatMapIndexed { i, sayings -> sayings.split(", ").map { it to i } }.toMap()

    private val truths = mapOf("true" to 0, "its true" to 0, "thats true" to 0, "yes" to 0, "yeah" to 0, "yep" to 0, "right" to 0, "correct" to 0, "true true" to 0, "drew" to 0, "through" to 0, "threw" to 0,
        "false" to 1, "its false" to 1, "thats false" to 1, "no" to 1, "nope" to 1, "wrong" to 1, "not true" to 1, "falls" to 1, "fours" to 1, "force" to 1, "forth" to 1, "fall" to 1, "fault" to 1, "faults" to 1, "folks" to 1)

    private val lead = Regex("^(um+|uh+|er+|erm+|ah|oh|hmm+|well|okay|ok|so|is it|is that|was it|i think its|i think it is|i think it was|i think|its|it is|it was|the answer is|that is|thats|id say|ill say|ill go for|ill go with|go for|maybe|probably|could it be|must be|final answer) ")

    /** [s] without the ums, the "I think it's" and anything said twice over. */
    fun gist(s: String): String {
        var t = Match.plain(s)
        while (true) {
            val next = "$t ".replace(lead, "").trim()
            if (next == t || next.isEmpty()) break
            t = next
        }
        t = t.removeSuffix(" please").removeSuffix(" final answer")
        val words = t.split(' ')
        // "No no" and "pass pass pass".
        return if (words.size > 1 && words.toSet().size == 1) words[0] else t
    }

    /** Every way that [option] might be written down after it's been said. */
    private fun said(option: String): List<String> = listOf(option, Numbers.say(option)).distinct()

    private fun like(heard: String, option: String): Float = listOf(heard, gist(heard)).maxOf { h -> said(option).maxOf { Match.likeness(h, it) } }

    fun understand(heard: List<String>, asked: Asked?, open: Boolean = true): Heard {
        val written = heard.map(Match::plain).filter { it.isNotEmpty() }
        if (written.isEmpty()) return Heard.Unclear
        val gists = written.flatMap { listOf(it, gist(it)) }.distinct()
        if (asked != null && open) answer(written, gists, asked)?.let { return it }
        val said = gists.mapNotNull { commands[it] }.distinct()
        // The listeners have to agree, or only one of them to have heard a command at all.
        return if (said.size == 1) Heard.Do(said[0]) else Heard.Unclear
    }

    private fun answer(written: List<String>, gists: List<String>, asked: Asked): Heard? = when (asked.form) {
        Form.CHOICE -> choice(written, gists, asked)
        Form.TRUTH -> gists.mapNotNull { truths[it] }.distinct().singleOrNull()?.let { Heard.Answer(Reply.Pick(it)) }
        Form.SLIDE -> gists.mapNotNull(Numbers::find).distinct().let { years ->
            val inside = years.filter { it in asked.range!! }
            if (inside.size == 1) Heard.Answer(Reply.Number(inside[0]))
            else inside.firstOrNull()?.let { Heard.Perhaps(Reply.Number(it), "$it") }
        }
        Form.ORDER -> gists.firstNotNullOfOrNull { line ->
            val places = line.split(' ').mapNotNull { numbers[it] }
            places.takeIf { it.sorted() == asked.options.indices.toList() }
        }?.let { Heard.Answer(Reply.Places(it)) }
        Form.TYPE -> {
            val right = written.map(::gist).filter { asked.isRight(Reply.Words(it)) }
            if (right.isNotEmpty()) Heard.Answer(Reply.Words(right[0]))
            // A command isn't an answer, and nor is a mumble.
            else if (gists.any { it in commands } || written.all { gist(it).length < 3 }) null
            else {
                val saying = gist(written.maxBy { it.length })
                val answer = asked.question.answer
                val long = saying.split(' ').size > Match.plain(answer).split(' ').size + 4
                // Asking about every wrong answer would give the game away, so it only asks about one that might have
                // been the right answer badly heard, or that only one of the listeners caught.
                if (long) null
                else if (written.size > 1 && written.maxOf { like(it, answer) } < DOUBT && written.all { Match.likeness(gist(it), saying) >= DOUBT }) Heard.Answer(Reply.Words(saying))
                else Heard.Perhaps(Reply.Words(saying), saying)
            }
        }
        Form.PAIRS -> null
    }

    private fun choice(written: List<String>, gists: List<String>, asked: Asked): Heard? {
        // An option that is itself a number, a command or "True" comes before what those words usually mean.
        asked.options.indices.filter { i -> said(asked.options[i]).any { Match.plain(it) in gists } }.singleOrNull()?.let { return Heard.Answer(Reply.Pick(it)) }
        val digits = asked.options.any { Match.plain(it).toIntOrNull() in 1..4 }
        if (!digits) gists.mapNotNull { numbers[it] }.distinct().singleOrNull()?.let { return Heard.Answer(Reply.Pick(it)) }
        if (gists.any { it in commands }) return null
        val scores = asked.options.map { option -> written.maxOf { like(it, option) } }
        val best = scores.indices.maxBy { scores[it] }
        val margin = scores[best] - scores.filterIndexed { i, _ -> i != best }.max()
        return when {
            scores[best] >= SURE && margin >= CLEAR -> Heard.Answer(Reply.Pick(best))
            scores[best] >= MAYBE && margin >= CLEAR / 2 -> Heard.Perhaps(Reply.Pick(best), asked.options[best])
            else -> null
        }
    }

    /** The words that the listeners should expect, in the capital letters that they know. */
    fun expect(asked: Asked?): List<String> {
        val words = when (asked?.form) {
            Form.CHOICE -> asked.options
            Form.TYPE -> asked.question.wrong + asked.question.answer + asked.question.near
            Form.TRUTH -> listOf("true", "false")
            else -> emptyList()
        }
        return words.map { Match.plain(Numbers.say(it)).uppercase().replace(Regex("[^A-Z ]"), "").trim() }.filter { it.length > 1 }.distinct()
    }

    // Set by trying 300 spoken answers in 54 voices with other people talking: see questions/README.md.
    private const val SURE = 0.62f
    private const val CLEAR = 0.12f
    private const val MAYBE = 0.45f
    private const val DOUBT = 0.4f
}
