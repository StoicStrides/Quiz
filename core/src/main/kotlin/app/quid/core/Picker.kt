package app.quid.core

import kotlin.random.Random

/** When each question was last seen by one player, by question id. */
typealias Seen = Map<String, Long>

/**
 * Chooses the questions for a game.
 *
 * Questions that nobody playing has seen always come first. When there aren't enough, the rest are the ones
 * that were seen longest ago. The levels are shared out evenly, and a game climbs from easy to hard.
 */
class Picker(private val random: Random = Random.Default) {

    fun pick(pool: List<Question>, count: Int, players: List<Seen>): List<Asked> {
        // The most recent time that anyone playing saw it, or never.
        val lastSeen = HashMap<String, Long>()
        for (seen in players) for ((id, time) in seen) lastSeen.merge(id, time, ::maxOf)

        val fresh = pool.filter { it.id !in lastSeen }.shuffled(random)
        val chosen = spread(fresh, count).toMutableList()
        if (chosen.size < count) {
            val oldest = pool.filter { it.id in lastSeen }.shuffled(random).sortedBy { lastSeen[it.id] }
            chosen += oldest.take(count - chosen.size)
        }
        return chosen.shuffled(random).sortedBy { it.level }.map { Asked(it, (it.wrong + it.answer).shuffled(random)) }
    }

    /**
     * Takes turns between the categories, with no more than [PER_KIND] of a kind unless there's nothing else.
     * The one-offs count as a few kinds of their own, or they'd come up in every game until they ran out.
     */
    private fun spread(questions: List<Question>, count: Int): List<Question> {
        val kinds = HashMap<String, Int>()
        val (first, spare) = questions.partition { q ->
            if (q.kind == null) kinds.merge("${q.category} ${q.level}", 1, Int::plus)!! <= maxOf(ONE_OFFS, count / 12)
            else kinds.merge(q.kind, 1, Int::plus)!! <= PER_KIND
        }
        // Shuffled again, because the first few of anything are near the front.
        return (takeTurns(first.shuffled(random)).take(count) + takeTurns(spare)).take(count).toList()
    }

    private fun takeTurns(questions: List<Question>): Sequence<Question> = sequence {
        val piles = questions.groupBy { it.category }.values.shuffled(random).map { pile ->
            pile.groupBy { it.level }.mapValues { ArrayDeque(it.value) }
        }
        val taken = IntArray(Level.entries.size)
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
    }
}
