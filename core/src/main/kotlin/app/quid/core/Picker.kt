package app.quid.core

import kotlin.math.abs
import kotlin.random.Random

/** When each question was last seen by one player, by question id. */
typealias Seen = Map<String, Long>

/**
 * Decides whether what's claimed is true. Tossing a coin would be fair, but it gives long runs of the same answer, and people
 * notice those. This leans towards whichever there's been less of, without ever being certain. [ahead] is how many more have been
 * true than false, for picking up where the last game left off.
 */
class Truths(ahead: Int = 0, private val random: Random = Random.Default, private val keep: (Int) -> Unit = {}) {
    private var ahead = ahead.coerceIn(-3, 3)
    fun next(): Boolean = (random.nextDouble() < (0.5 - 0.2 * ahead).coerceIn(0.05, 0.95)).also { ahead += if (it) 1 else -1; keep(ahead) }
}

/**
 * Chooses the questions for a game.
 *
 * Questions that nobody playing has seen always come first. When there aren't enough, the rest are the ones
 * that were seen longest ago. The levels are shared out evenly, and a game climbs from easy to hard.
 */
class Picker(private val random: Random = Random.Default, private val truths: Truths = Truths(random = random)) {

    /**
     * [forms] are the ways of answering that may come up. Multiple choice is the backbone of a game when it's one of
     * them, and the others are shared out through the rest.
     */
    fun pick(pool: List<Question>, count: Int, players: List<Seen>, forms: Set<Form> = setOf(Form.CHOICE)): List<Asked> {
        // The most recent time that anyone playing saw it, or never.
        val lastSeen = HashMap<String, Long>()
        for (seen in players) for ((id, time) in seen) lastSeen.merge(id, time, ::maxOf)

        val usable = pool.filter { q -> q.forms.any { it in forms } }
        val wanted = plan(count, forms)
        val chosen = ArrayList<Asked>()
        val used = HashSet<String>()
        // The rarer ways first, so that they get the questions that suit them.
        for (form in forms.sortedBy { f -> usable.count { f in it.forms } }) {
            val able = usable.filter { form in it.forms && it.id !in used }
            for (q in choose(able, wanted.getValue(form), lastSeen, chosen.map { it.question })) { used += q.id; chosen += ask(q, form) }
        }
        // Whatever couldn't be filled goes to anything that's left.
        for (q in choose(usable.filter { it.id !in used }, count - chosen.size, lastSeen, chosen.map { it.question })) chosen += ask(q, q.forms.filter { it in forms }.random(random))
        return chosen.shuffled(random).sortedBy { it.question.level }
    }

    /** How many of each form there'll be: twice as many multiple choices as any other. */
    private fun plan(count: Int, forms: Set<Form>): Map<Form, Int> {
        val turns = forms.shuffled(random).flatMap { if (it == Form.CHOICE) listOf(it, it) else listOf(it) }.shuffled(random)
        val out = forms.associateWith { 0 }.toMutableMap()
        for (i in 0 until count) out.merge(turns[i % turns.size], 1, Int::plus)
        return out
    }

    private fun choose(able: List<Question>, count: Int, lastSeen: Map<String, Long>, already: List<Question>): List<Question> {
        if (count <= 0) return emptyList()
        val chosen = spread(able.filter { it.id !in lastSeen }.shuffled(random), count, already).toMutableList()
        if (chosen.size < count) chosen += able.filter { it.id in lastSeen }.shuffled(random).sortedBy { lastSeen[it.id] }.take(count - chosen.size)
        return chosen
    }

    fun ask(q: Question, form: Form): Asked = when (form) {
        Form.CHOICE -> Asked(q, (q.wrong + q.answer).shuffled(random))
        Form.TRUTH -> Asked(q, listOf("True", "False"), form, claim = if (truths.next()) q.answer else q.wrong.random(random))
        Form.TYPE -> Asked(q, emptyList(), form)
        Form.SLIDE -> {
            val year = q.answer.toInt()
            val wide = if (year >= 1900) 60 else if (year >= 1700) 120 else 300
            // Anywhere but the very ends, so that where it is gives nothing away. It mustn't be in the middle either,
            // because that's where the slider starts.
            var from: Int
            do from = (year - (wide * (0.12 + 0.76 * random.nextDouble())).toInt()).coerceAtMost(LATEST - wide)
            while (from != LATEST - wide && abs(from + wide / 2 - year) <= Asked.leeway(year) * 2)
            if (abs(from + wide / 2 - year) <= Asked.leeway(year) * 2) from -= wide / 5
            Asked(q, emptyList(), form, range = from..from + wide)
        }
        Form.ORDER -> {
            var shown = q.items.shuffled(random)
            while (shown == q.items) shown = q.items.shuffled(random)
            Asked(q, shown, form)
        }
        Form.PAIRS -> Asked(q, q.items.shuffled(random), form, matches = q.matches.shuffled(random))
    }

    /**
     * Takes turns between the categories, with no more than [PER_KIND] of a kind unless there's nothing else.
     * The one-offs count as a few kinds of their own, or they'd come up in every game until they ran out.
     */
    private fun spread(questions: List<Question>, count: Int, already: List<Question>): List<Question> {
        val kinds = HashMap<String, Int>()
        for (q in already) kinds.merge(q.kind ?: "${q.category} ${q.level}", 1, Int::plus)
        val (first, spare) = questions.partition { q ->
            if (q.kind == null) kinds.merge("${q.category} ${q.level}", 1, Int::plus)!! <= maxOf(ONE_OFFS, count / 12)
            else kinds.merge(q.kind, 1, Int::plus)!! <= PER_KIND
        }
        // Shuffled again, because the first few of anything are near the front.
        return (takeTurns(first.shuffled(random), already).take(count) + takeTurns(spare, already)).take(count).toList()
    }

    private fun takeTurns(questions: List<Question>, already: List<Question>): Sequence<Question> = sequence {
        // The categories that have come up least go first.
        val piles = questions.groupBy { it.category }.entries.shuffled(random).sortedBy { (category, _) -> already.count { it.category == category } }.map { (_, pile) ->
            pile.groupBy { it.level }.mapValues { ArrayDeque(it.value) }
        }
        val taken = IntArray(Level.entries.size) { n -> already.count { it.level.ordinal == n } }
        do {
            var any = false
            for (pile in piles) {
                // Whichever level has come up least so far.
                val next = pile.filterValues { it.isNotEmpty() }.minByOrNull { taken[it.key.ordinal] } ?: continue
                taken[next.key.ordinal]++
                any = true
                yield(next.value.removeFirst())
            }
        } while (any)
    }

    companion object {
        const val PER_KIND = 2

        /** For each category and level. */
        const val ONE_OFFS = 2

        /** No slider goes past this year. */
        const val LATEST = 2026
    }
}
