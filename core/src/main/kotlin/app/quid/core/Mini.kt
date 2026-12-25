package app.quid.core

import kotlin.random.Random

/** Two things from one of the [Form.ORDER] questions, and which of them comes first. */
data class Duel(val text: String, val a: String, val b: String, val first: Int)

/**
 * A mini-game between rounds. Everyone plays the same one at once, on their own phone, and sends back a mark. A higher mark
 * is always better, whatever it means.
 */
enum class Mini(val title: String, val how: String, val seconds: Int) {
    SAFE("Safe cracker", "Turn the dial slowly. When you feel the clunk, hold it there. Three numbers open the safe.", 60),
    CLOCK("Stop the clock", "The numbers will vanish. Stop the clock when you think it’s time.", 25),
    GRAB("Coin grab", "Tap the real coins as they pop up. A fake costs you two, and some turn fake if you’re slow.", 16),
    TUNE("Copy the tune", "Watch and listen, then tap it back. It gets longer each time.", 70),
    COUNT("Count the coins", "You’ll only see them for a moment. How many are there?", 25),
    FIRST("Which comes first?", "Eight quick pairs. Tap whichever comes first.", 40);

    companion object {
        const val CRACKED = 100_000
        /** For somebody who didn't give an answer. */
        const val NONE = -1_000_000
        const val DUELS = 8
        /** How long there is to read how it works, and count down. */
        const val INTRO_MS = 6_500L

        /** How many points each player gets for their [marks]: three, two and one, but nothing for coming last. */
        fun points(bonus: Bonus, marks: Map<String, Int>, players: Int): Map<String, Int> {
            if (players == 1) return marks.mapValues { bonus.medal(it.value) }
            return marks.mapValues { (_, mark) ->
                val better = marks.values.count { it > mark }
                val last = better > 0 && marks.values.none { it < mark }
                if (last || mark <= NONE) 0 else (3 - better).coerceAtLeast(0)
            }
        }
    }
}

/** One mini-game, as it will be on every phone. Everything that's left to chance comes from [seed]. */
data class Bonus(val mini: Mini, val seed: Int, val duels: List<Duel> = emptyList()) {
    private fun chance() = Random(seed)

    /** For somebody playing alone: three points for gold, two for silver and one for bronze. */
    fun medal(mark: Int): Int {
        val (bronze, silver, gold) = when (mini) {
            Mini.SAFE -> Triple(Mini.CRACKED - 60_000, Mini.CRACKED - 32_000, Mini.CRACKED - 18_000)
            Mini.CLOCK -> Triple(-1_500, -700, -250)
            Mini.GRAB -> Triple(7, 11, 15)
            Mini.TUNE -> Triple(4, 5, 7)
            Mini.COUNT -> Triple(-6, -3, -1)
            // All but one of eight is still a gold.
            Mini.FIRST -> (right(mark) * 100 / duels.size.coerceAtLeast(1)).let { return if (it > 85) 3 else if (it > 70) 2 else if (it > 55) 1 else 0 }
        }
        return if (mark >= gold) 3 else if (mark >= silver) 2 else if (mark >= bronze) 1 else 0
    }

    /** What [mark] means, in words. */
    fun say(mark: Int): String = when (mini) {
        Mini.SAFE -> if (mark > Mini.CRACKED / 2) "${"%.1f".format((Mini.CRACKED - mark) / 1000f)} seconds" else "$mark of 3 numbers"
        Mini.CLOCK -> if (mark <= Mini.NONE) "Didn’t stop it" else "${"%.2f".format(-mark / 1000f)} seconds out"
        Mini.GRAB -> if (mark == 1) "1 coin" else "$mark coins"
        Mini.TUNE -> if (mark == 0) "No notes" else "$mark notes"
        Mini.COUNT -> if (mark <= Mini.NONE) "No guess" else if (mark == 0) "Exactly right" else "${-mark} out"
        Mini.FIRST -> "${right(mark)} of ${duels.size}"
    }

    /** [Mini.FIRST] is marked by how many were right, and then by how quickly. */
    private fun right(mark: Int) = (mark + 99).coerceAtLeast(0) / 100

    /** Where the dial clunks, out of [DIAL]. Never close together, or it would be too easy. */
    val numbers: List<Int> get() = chance().let { r ->
        val out = ArrayList<Int>()
        while (out.size < 3) r.nextInt(3, DIAL - 2).let { n -> if (out.none { apart(it, n) < 7 }) out += n }
        out
    }

    /** When to stop the clock, in milliseconds. */
    val target: Int get() = chance().nextInt(5, 13) * 1_000

    /** How many coins there are, and where: across and down from 0 to 1, with none on top of another. */
    val coins: List<Pair<Float, Float>> get() = chance().let { r ->
        val many = r.nextInt(14, 38)
        val out = ArrayList<Pair<Float, Float>>()
        var near = 0.17f
        while (out.size < many) {
            val x = r.nextFloat(); val y = r.nextFloat()
            if (out.none { (a, b) -> (a - x) * (a - x) + (b - y) * (b - y) * 1.7f < near * near }) out += x to y else near *= 0.9985f
        }
        out
    }

    /** A coin that pops up at [at] milliseconds in one of [CELLS] places, for [stays]. A few start out real, and then [turns] milliseconds later they aren't. */
    data class Pop(val at: Int, val cell: Int, val gold: Boolean, val stays: Int, val turns: Int? = null) {
        /** Whether it's worth having at [now]. */
        fun real(now: Int) = gold && (turns == null || now < at + turns)
    }

    val pops: List<Pop> get() = chance().let { r ->
        val out = ArrayList<Pop>()
        val busy = IntArray(CELLS)
        var at = 300
        while (at < 15_000) {
            // Quicker as it goes on.
            val stays = 1_100 - at / 32
            val free = (0 until CELLS).filter { busy[it] < at }
            if (free.isNotEmpty()) free.random(r).let { cell ->
                busy[cell] = at + stays + 150
                val gold = r.nextInt(100) < 58
                out += Pop(at, cell, gold, stays, if (gold && at > 4_000 && r.nextInt(100) < 20) stays * 55 / 100 else null)
            }
            at += r.nextInt(200, 520) - at / 65
        }
        out
    }

    /** A tune on four notes, longer than anyone will get. */
    val tune: List<Int> get() = chance().let { r -> List(16) { r.nextInt(4) } }

    companion object {
        const val DIAL = 40
        const val CELLS = 20
        fun apart(a: Int, b: Int) = kotlin.math.abs(a - b).let { minOf(it, DIAL - it) }

        /** A mini-game for each break: all different, until they've all been had. */
        fun plan(breaks: Int, minis: Set<Mini>, pool: List<Question>, random: Random, duels: Int = Mini.DUELS): List<Bonus> {
            val sets = pool.filter { Form.ORDER in it.forms && it.items.size > 1 }
            val able = minis.filter { it != Mini.FIRST || sets.size >= duels }
            if (able.isEmpty()) return emptyList()
            val order = generateSequence { able.shuffled(random) }.flatten().take(breaks).toList()
            return order.map { mini -> Bonus(mini, random.nextInt(), if (mini == Mini.FIRST) sets.shuffled(random).take(duels).map { duel(it, random) } else emptyList()) }
        }

        private fun duel(q: Question, random: Random): Duel {
            val (x, y) = q.items.indices.shuffled(random).take(2)
            val text = q.text.removePrefix("Put these ").replaceFirstChar { it.uppercase() }
            return Duel(text, q.items[x], q.items[y], if (x < y) 0 else 1)
        }
    }
}

/** A break between rounds. [points] are only there once everybody has finished. */
data class Rest(val bonus: Bonus, val leftMs: Long = Mini.INTRO_MS + bonus.mini.seconds * 1000L + 4_000, val marks: Map<String, Int> = emptyMap(), val points: Map<String, Int>? = null)

/** Something to be proud of at the end of a game with buzzers. */
enum class Prize(val title: String) { FAST("Fastest finger"), STREAK("Longest streak"), STEAL("Most steals"), BONUS("Mini-game champion"), NEAR("So close") }
data class Award(val prize: Prize, val player: String, val value: Int)
