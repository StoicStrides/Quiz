package app.quid.core

import kotlin.random.Random

/** When each question was last seen by one player, by question id. */
typealias Seen = Map<String, Long>

/**
 * Chooses the questions for a game.
 *
 * Questions that nobody playing has seen always come first. When there aren't enough, the rest are the ones
 * that were seen longest ago.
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
        return chosen.shuffled(random).map { Asked(it, (it.wrong + it.answer).shuffled(random)) }
    }

    /** Takes turns between the categories, with no more than [PER_KIND] of a kind unless there's nothing else. */
    private fun spread(questions: List<Question>, count: Int): List<Question> {
        val kinds = HashMap<String, Int>()
        val (first, spare) = questions.partition { q ->
            q.kind == null || kinds.merge(q.kind, 1, Int::plus)!! <= PER_KIND
        }
        return (takeTurns(first).take(count) + takeTurns(spare)).take(count).toList()
    }

    private fun takeTurns(questions: List<Question>): Sequence<Question> = sequence {
        val piles = questions.groupBy { it.category }.values.shuffled(random).map { it.iterator() }
        while (piles.any { it.hasNext() }) for (pile in piles) if (pile.hasNext()) yield(pile.next())
    }

    companion object {
        const val PER_KIND = 2
    }
}
