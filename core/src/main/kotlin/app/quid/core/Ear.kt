package app.quid.core

import kotlin.math.max

/** What can be said at any time, whatever the question is. */
enum class Command { PASS, REPEAT, NEXT, STOP, YES, NO, SCORE }

/** What Quid made of something that was said. */
sealed interface Heard {
    data class Answer(val reply: Reply) : Heard
    data class Do(val command: Command) : Heard
    /** It might have been this, so it's worth asking. */
    data class Perhaps(val reply: Reply, val saying: String) : Heard
    /** Somebody's working up to an answer: "Ooh, I think it's…". There's more to come. */
    data object Thinking : Heard
    /** Something was said, but nothing that means anything here. */
    data object Unclear : Heard
}

/**
 * Works out what was said from what each of the listeners wrote down. There are two of them, because each catches short
 * words that the other misses.
 *
 * People don't talk in single words, so it looks for the answer anywhere in the sentence. When there's more than one, it
 * goes by the last: "Paris. No, Rome." An answer always comes before a command, so "I don't know, is it Paris?" isn't a
 * pass, and nor is "Khyber Pass".
 */
object Ear {
    private fun bits(s: String) = Match.plain(Numbers.say(s)).split(' ').filter { it.isNotEmpty() }
    private fun same(a: String, b: String) = a == b || a.length > 3 && b.length > 3 && Match.likeness(a, b) >= 0.75f

    /**
     * What's left of [heard] without the app's [own] voice. When somebody talks over it, a few words of what it was reading can
     * be heard before theirs, as in "which country Venezuela". And if nobody did, "is it Switzerland" isn't an answer.
     * An option by itself always counts as theirs, because that's exactly what people do say.
     */
    fun others(heard: String, own: String, options: List<String>): String {
        val words = bits(heard)
        val mine = bits(own)
        val names = options.map(::bits)
        // The first word might have been cut in half.
        for (skip in 0..1) {
            var most = 0
            for (at in mine.indices) {
                var n = 0
                while (skip + n < words.size && at + n < mine.size && same(words[skip + n], mine[at + n])) n++
                most = max(most, n)
            }
            if (most < 2) continue
            val run = words.subList(skip, skip + most)
            if (names.any { name -> (0..name.size - run.size).any { at -> run.indices.all { same(run[it], name[at + it]) } } }) return heard
            return words.drop(skip + most).joinToString(" ")
        }
        return heard
    }

    private fun table(vararg lines: Pair<Command, String>) = lines.flatMap { (command, sayings) -> sayings.split(", ").map { it to command } }.toMap()

    /** What each command sounds like when it's all that was said. */
    private val commands = table(
        Command.PASS to "pass, i pass, skip, skip it, skip this, dont know, i dont know, no idea, i have no idea, havent a clue, i havent a clue, havent got a clue, not a clue, give up, i give up, no clue, dunno, i dunno",
        Command.REPEAT to "repeat, repeat that, repeat it, repeat the question, repeat please, say that again, say it again, again, again please, pardon, sorry, what, what was that, come again, read it again, one more time, can you repeat that",
        Command.NEXT to "next, next one, next question, carry on, continue, go on, move on, ready, im ready",
        Command.STOP to "stop, stop it, stop the game, stop playing, quit, end the game, finish, stop stop",
        Command.YES to "yes, yeah, yep, yup, yes it is, thats it, thats right, yes please, correct, uh huh, yess",
        Command.NO to "no, nope, nah, no it isnt, no it wasnt, no thats wrong, now, know",
        Command.SCORE to "score, whats my score, whats the score, my score, how am i doing",
    )

    /** What gives a command away in the middle of a sentence. They're longer, so that ordinary talk doesn't set them off. */
    private val phrases = table(
        Command.PASS to "dont know, no idea, no clue, got a clue, not a clue, havent a clue, give up, ill pass, i pass, to pass, lets pass, just pass, have to pass, pass on this, pass on that, pass on it, skip this, skip that, skip it, beats me, search me, the foggiest, not sure at all, dunno, move on to the next",
        Command.REPEAT to "say that again, say it again, repeat that, repeat it, repeat the, read that again, read it again, one more time, what was the question, what were the options, what are the options, what were the answers, what were the choices, what was that, what did you say, didnt catch, didnt hear, didnt get that, missed that",
        Command.STOP to "stop the game, stop playing, end the game, quit the game, finish the game, want to stop, had enough",
        Command.SCORE to "my score, the score, how am i doing, how many have i got, how many points, how many right",
        Command.NEXT to "next question, next one, carry on, keep going, move on",
        Command.YES to "yes i did, yes it is, yes thats, yeah thats, yep thats, thats what i said, thats the one, yes please, i did",
        Command.NO to "no i didnt, no i said, not what i said, thats not it, thats wrong, no it isnt",
    ).entries.sortedByDescending { it.key.length }

    // What the listeners really wrote when people said these, as well as the words themselves.
    private val numbers = listOf(
        "one, won, wan, juan, bun, ban, wun, 1, number one, option one, the first one, first one, first",
        "two, to, too, tw, tu, tour, chew, 2, number two, option two, the second one, second one, second",
        "three, free, threes, 3, number three, option three, the third one, third one, third, tree",
        "four, for, fore, ford, fours, 4, number four, option four, the fourth one, fourth one, fourth, the last one, last one",
    ).flatMapIndexed { i, sayings -> sayings.split(", ").map { it to i } }.toMap()

    /** The same, for the middle of a sentence, where "to" and "for" are only words. */
    private val counted = listOf("one, first, 1", "two, second, 2", "three, third, 3", "four, fourth, 4").flatMapIndexed { i, words -> words.split(", ").map { it to i } }.toMap()
    private val counting = setOf("number", "option", "answer", "the")

    private val truths = mapOf("true" to 0, "its true" to 0, "thats true" to 0, "yes" to 0, "yeah" to 0, "yep" to 0, "right" to 0, "correct" to 0, "true true" to 0, "drew" to 0, "through" to 0, "threw" to 0,
        "false" to 1, "its false" to 1, "thats false" to 1, "no" to 1, "nope" to 1, "wrong" to 1, "not true" to 1, "falls" to 1, "fours" to 1, "force" to 1, "forth" to 1, "fall" to 1, "fault" to 1, "faults" to 1, "folks" to 1)
    private val yes = setOf("true", "right", "correct")
    private val no = setOf("false", "untrue", "wrong", "incorrect", "rubbish", "nonsense")

    private fun either(words: String) = words.split(", ").sortedByDescending { it.length }.joinToString("|")

    private val lead = Regex("^(" + either(
        "um+, uh+, erm+, er+, ah+, aah+, oh+, ooh+, hm+, well, okay, ok, right, so, and, but, like, yeah, yes, easy, thats easy, i know this one, i know this, i know, i know that one, wait, hang on, hold on, let me think, let me see, " +
            "is it, is that, was it, could it be, would it be, might it be, i think its, i think it is, i think it was, i think thats, i think, i reckon its, i reckon, i guess its, i guess, i believe its, i believe, i suppose its, i suppose, i feel like its, i want to say, " +
            "im thinking, im going with, im going to go with, im gonna go with, im going to say, im gonna say, gonna say, going to say, ill say, id say, ill go for, ill go with, id go for, id go with, lets go with, lets go for, lets say, go for, go with, ill have, ill try, " +
            "its, it is, it was, its got to be, its gotta be, it has to be, it must be, it might be, it could be, it would be, it will be, itll be, itd be, thatll be, that would be, must be, has to be, got to be, might be, could be, the answer is, that is, thats, this is, " +
            "maybe, probably, perhaps, possibly, definitely, surely, obviously, im sure its, im sure, im pretty sure its, im pretty sure, pretty sure its, pretty sure, final answer, my answer is, my final answer is, a, an",
    ) + ") ")
    private val trail = Regex(" (" + either(
        "please, final answer, i think, i reckon, i guess, i believe, i suppose, id say, maybe, probably, possibly, perhaps, definitely, surely, obviously, isnt it, wasnt it, is it, was it, right, yeah, mate, to be honest, or something, or something like that, " +
            "something like that, im sure, im pretty sure, of course, actually, then, um+, uh+, er+, erm+, if i remember right, if i had to guess, for me, thanks, thank you",
    ) + ")$")

    /** Words that mean that whatever came before them doesn't count. */
    private val turning = setOf("actually", "sorry", "wait", "rather", "mean", "meant", "no", "nope", "instead", "change")

    /** [s] without the ums, the "I think it's" and anything said twice over. */
    fun gist(s: String): String {
        var t = Match.plain(s)
        while (true) {
            val next = "$t ".replace(lead, "").trim().ifEmpty { t }.let { front -> " $front".replace(trail, "").trim().ifEmpty { front } }
            if (next == t) break
            t = next
        }
        val words = t.split(' ')
        // "No no" and "pass pass pass".
        return if (words.size > 1 && words.toSet().size == 1) words[0] else t
    }

    /** Whether [s] is nothing but the start of a sentence, or a noise. */
    private fun unfinished(s: String): Boolean {
        val plain = Match.plain(s)
        var left = "$plain "
        while (lead.containsMatchIn(left)) left = left.replace(lead, "")
        return left.isBlank() || plain.split(' ').last() in setOf("the", "of", "called", "um", "erm", "its", "and", "or", "maybe")
    }

    /** Every way that [option] might be written down after it's been said. */
    private fun said(option: String): List<String> = listOf(option, Numbers.say(option)).distinct()

    private fun like(heard: String, option: String): Float = listOf(heard, gist(heard)).maxOf { h -> said(option).maxOf { Match.likeness(h, it) } }

    fun understand(heard: List<String>, asked: Asked?, open: Boolean = true): Heard {
        val written = heard.map(Match::plain).filter { it.isNotEmpty() }
        if (written.isEmpty()) return Heard.Unclear
        val gists = written.flatMap { listOf(it, gist(it)) }.distinct()
        if (asked != null && open) answer(written, gists, asked)?.let { return it }
        // "Now" and "know" are only "no" when they're all that was written, not what's left of "right now".
        val said = gists.filter { it != "now" && it != "know" || it in written }.mapNotNull { commands[it] }.distinct()
        // The listeners have to agree, or only one of them to have heard a command at all.
        if (said.size == 1) return Heard.Do(said[0])
        val inside = written.mapNotNull { line -> phrases.firstOrNull { " ${it.key} " in " $line " }?.value }.distinct()
        if (inside.size == 1) return Heard.Do(inside[0])
        return if (written.all(::unfinished)) Heard.Thinking else Heard.Unclear
    }

    private fun answer(written: List<String>, gists: List<String>, asked: Asked): Heard? = when (asked.form) {
        Form.CHOICE -> choice(written, gists, asked)
        Form.TRUTH -> gists.mapNotNull { truths[it] }.distinct().singleOrNull()?.let { Heard.Answer(Reply.Pick(it)) }
            ?: written.mapNotNull(::truth).distinct().singleOrNull()?.let { Heard.Answer(Reply.Pick(it)) }
        Form.SLIDE -> year(written, asked.range!!)
        Form.ORDER -> gists.firstNotNullOfOrNull { line -> places(line.split(' ').mapNotNull { numbers[it] }, asked) ?: places(line.split(' ').mapNotNull { counted[it] }, asked) }
            // By name is just as good as by number.
            ?: written.firstNotNullOfOrNull { line -> places(mentions(line, asked.options).map { it.option }, asked) }
            ?: gists.firstNotNullOfOrNull { allButOne(it, asked) }
        Form.TYPE -> typed(written, gists, asked)
        Form.PAIRS -> null
    }

    /** "Three, two, something, four" can only be one thing, but it's worth asking. */
    private fun allButOne(line: String, asked: Asked): Heard? {
        val said = line.split(' ').map { counted[it] ?: numbers[it] }
        val known = said.filterNotNull()
        if (said.size != asked.options.size || known.size != said.size - 1 || known.toSet().size != known.size) return null
        val places = said.map { it ?: (asked.options.indices - known.toSet()).single() }
        return Heard.Perhaps(Reply.Places(places), places.joinToString(", ") { Numbers.say("${it + 1}") })
    }

    private fun places(those: List<Int>, asked: Asked): Heard? = those.takeIf { it.sorted() == asked.options.indices.toList() }?.let { Heard.Answer(Reply.Places(it)) }

    /** "I'd say that's true" and "that can't be right". */
    private fun truth(line: String): Int? {
        val words = line.split(' ')
        // It's only been read out, or somebody's asking what the choice was.
        if ("true or false" in line) return null
        val at = words.indexOfLast { it in yes || it in no }
        if (at < 0) return null
        val flipped = words.subList(maxOf(0, at - 3), at).any { it in negatives }
        return if ((words[at] in yes) != flipped) 0 else 1
    }

    private fun year(written: List<String>, range: IntRange): Heard? {
        val found = written.map { line -> Numbers.all(line).filter { it in range } }.filter { it.isNotEmpty() }
        val years = found.map { it.last() }.distinct()
        // "Nineteen sixty or nineteen sixty one" isn't an answer yet.
        return if (years.size == 1) (if (found.all { it.distinct().size == 1 } || written.any { turns(it.split(' ')) }) Heard.Answer(Reply.Number(years[0])) else Heard.Perhaps(Reply.Number(years[0]), "${years[0]}"))
        else years.firstOrNull()?.let { Heard.Perhaps(Reply.Number(it), "$it") }
    }

    private fun typed(written: List<String>, gists: List<String>, asked: Asked): Heard? {
        val answer = asked.question.answer
        val size = Match.plain(answer).split(' ').size
        // "Dickens. No, Hardy", and "Dickens or Hardy", are both an answer of Hardy.
        val last = written.map { line -> gist(line.split(Regex(" (or|no|sorry|actually|i mean|wait) ")).last { it.isNotBlank() }) }
        for (line in last + gists) if (asked.isRight(Reply.Words(line)) && written.any { line in it }) {
            // The whole of what was said might name it and then think better of it.
            if (line in last || written.none { turns(it.split(' ')) || " or " in it }) return Heard.Answer(Reply.Words(line))
        }
        // Somewhere in the sentence.
        for (line in last) {
            val words = line.split(' ')
            for (n in minOf(size + 1, words.size) downTo 1) for (from in 0..words.size - n) {
                val some = words.subList(from, from + n).joinToString(" ")
                if (some.length > 2 && asked.isRight(Reply.Words(some)) && words.subList(maxOf(0, from - 3), from).none { it in negatives }) return Heard.Answer(Reply.Words(some))
            }
        }
        // A command isn't an answer, and nor is a mumble.
        if (gists.any { it in commands } || written.any { line -> phrases.any { " ${it.key} " in " $line " } } || written.all(::unfinished) || last.all { it.length < 3 }) return null
        val saying = last.maxBy { it.length }
        if (saying.split(' ').size > size + 4) return null
        // Asking about every wrong answer would give the game away, so it only asks about one that might have
        // been the right answer badly heard, or that only one of the listeners caught.
        return if (written.size > 1 && written.maxOf { like(it, answer) } < DOUBT && last.all { Match.likeness(it, saying) >= DOUBT }) Heard.Answer(Reply.Words(saying))
        else Heard.Perhaps(Reply.Words(saying), saying)
    }

    private fun choice(written: List<String>, gists: List<String>, asked: Asked): Heard? {
        // An option that is itself a number, a command or "True" comes before what those words usually mean.
        asked.options.indices.filter { i -> said(asked.options[i]).any { Match.plain(it) in gists } }.singleOrNull()?.let { return Heard.Answer(Reply.Pick(it)) }
        val digits = asked.options.any { Match.plain(it).toIntOrNull() in 1..4 }
        if (!digits) gists.mapNotNull { numbers[it] }.distinct().singleOrNull()?.let { return Heard.Answer(Reply.Pick(it)) }
        if (gists.any { it in commands }) return null
        inside(written, asked.options, digits)?.let { return it }
        // Nothing in the sentence is exactly any of them, so it's down to which the whole of it sounds most like.
        val scores = asked.options.map { option -> written.maxOf { like(it, option) } }
        val best = scores.indices.maxBy { scores[it] }
        val margin = scores[best] - scores.filterIndexed { i, _ -> i != best }.max()
        return when {
            scores[best] >= SURE && margin >= CLEAR -> Heard.Answer(Reply.Pick(best))
            scores[best] >= MAYBE && margin >= CLEAR / 2 -> Heard.Perhaps(Reply.Pick(best), asked.options[best])
            else -> null
        }
    }

    /** Somewhere that an option comes up in a sentence. */
    private class Mention(val option: Int, val from: Int, val to: Int, val denied: Boolean)

    private val negatives = setOf("not", "isnt", "wasnt", "never", "cant", "cannot", "couldnt", "arent", "werent", "doesnt", "aint")

    /** Too ordinary to mean the answer unless it's on its own, or there'd be one in every sentence. */
    private val everyday = "the, a, an, i, it, he, she, we, you, they, them, him, her, who, what, that, this, is, was, be, yes, no, not, now, up, down, go, stop, wait, help, one, ones, two, to, for, on, in, of, or, and, if, so, us, me, my, all, first, last, time, right, true, false, now, again, again, question, answer, day, man, home, love, red, hot, cold, big, little".split(", ").toSet()

    private fun mentions(line: String, options: List<String>): List<Mention> {
        val words = line.split(' ')
        val out = ArrayList<Mention>()
        for ((i, option) in options.withIndex()) {
            val others = options.filterIndexed { k, _ -> k != i }
            val ways = said(option).map(Match::plain).distinct()
            if (ways.all { it in everyday }) continue
            val longest = ways.maxOf { it.split(' ').size } + 1
            var from = 0
            while (from < words.size) {
                // The longest stretch that's near enough, so that "New York City" isn't left as "New York".
                val size = (minOf(longest, words.size - from) downTo 1).firstOrNull { n ->
                    val some = words.subList(from, from + n).joinToString(" ")
                    some !in everyday && some.length > 2 && (Match.accepts(some, option, others) || ways.any { Match.likeness(some, it) >= SPOT } && others.none { Match.likeness(some, it) >= SPOT })
                }
                if (size != null) out += Mention(i, from, from + size, words.subList(maxOf(0, from - 3), from).any { it in negatives })
                from += size ?: 1
            }
        }
        return out.sortedBy { it.from }
    }

    /** The answer that's somewhere in the sentence, if there is one. */
    private fun inside(written: List<String>, options: List<String>, digits: Boolean): Heard? {
        val found = written.mapNotNull { line ->
            val words = line.split(' ')
            var those = mentions(line, options)
            if (those.isEmpty() && !digits) those = words.indices.mapNotNull { at ->
                // "Number two" and "the second one", but not "the two of them".
                val n = counted[words[at]] ?: return@mapNotNull null
                val named = at > 0 && words[at - 1] in counting && (words[at - 1] != "the" || words[at] in setOf("first", "second", "third", "fourth") || words.getOrNull(at + 1) == "one")
                if (named) Mention(n, at, at + 1, words.subList(maxOf(0, at - 4), at).any { it in negatives }) else null
            }
            val meant = those.filter { !it.denied }
            when {
                meant.isEmpty() -> {
                    // Ruling out all but one is as good as naming it.
                    val left = options.indices - those.map { it.option }.toSet()
                    left.singleOrNull()?.let { it to true }
                }
                meant.map { it.option }.distinct().size == 1 -> meant[0].option to true
                // Changing your mind is fine. Being in two minds needs asking about.
                else -> meant.last().let { last -> last.option to meant.last { it.option != last.option }.to.let { from -> from < last.from && turns(words.subList(from, last.from)) } }
            }
        }
        if (found.isEmpty()) return null
        val picks = found.map { it.first }.distinct()
        return if (picks.size == 1) (if (found.any { it.second }) Heard.Answer(Reply.Pick(picks[0])) else Heard.Perhaps(Reply.Pick(picks[0]), options[picks[0]])) else null
    }

    private fun turns(words: List<String>) = words.any { it in turning }

    /** The words that the listeners should expect, in the capital letters that they know. */
    fun expect(asked: Asked?): List<String> {
        val words = when (asked?.form) {
            Form.CHOICE, Form.ORDER -> asked.options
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
    private const val SPOT = 0.8f
}
