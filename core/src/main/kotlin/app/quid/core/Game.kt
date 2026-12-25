package app.quid.core

import kotlin.random.Random

/** How one question went. */
data class Result(
    val asked: Asked,
    /** Who got it right, if anyone did. */
    val winner: String?,
    /** What each player answered, or null if they passed or ran out of time. */
    val picks: Map<String, Reply?>,
    val ranOut: Boolean,
)

/** What can happen in a game. It's the same whether it came from a touch, a voice or another phone. */
sealed interface Move {
    data class Buzz(val player: String) : Move
    data class Answer(val player: String, val reply: Reply) : Move {
        constructor(player: String, option: Int) : this(player, Reply.Pick(option))
    }
    data class Pass(val player: String) : Move
    data class Wait(val ms: Long) : Move
    data class Leave(val player: String) : Move
    data class Arrive(val player: String) : Move
    /** How somebody did in the mini-game. */
    data class Mark(val player: String, val mark: Int) : Move
    data object Next : Move
}

/**
 * A whole game, and the rules. It never changes: [after] gives the game that follows a move, and gives back
 * the same game if the move isn't allowed.
 *
 * With [buzzers], you have to buzz before you can answer, and then you have a few seconds to do it. A wrong
 * answer puts you out of that question and opens it to the others again.
 *
 * There can be a [rest] between rounds, with a mini-game for bonus points.
 */
data class Game(
    val questions: List<Asked>,
    val players: List<String>,
    /** Time for each question, or null for as long as you like. Some forms get a little more. */
    val limitMs: Long?,
    val buzzers: Boolean = false,
    val index: Int = 0,
    val leftMs: Long? = limitMs?.plus(questions.first().form.extraMs),
    /** Who has answered or passed on this question, and what they chose. */
    val picks: Map<String, Reply?> = emptyMap(),
    val results: List<Result> = emptyList(),
    /** Who buzzed and is answering now, and how long they have left. */
    val holder: String? = null,
    val answerMs: Long = 0,
    /** How many times this question has been opened again after a wrong answer. */
    val go: Int = 0,
    /** Players whose phones aren't connected. They keep their score, and nobody waits for them. */
    val away: Set<String> = emptySet(),
    /** The mini-games to come, by the question that each one is before. */
    val breaks: Map<Int, Bonus> = emptyMap(),
    /** The break that it's having now. */
    val rest: Rest? = null,
    val bonus: Map<String, Int> = emptyMap(),
    /** Whether the last question counts for two. */
    val grand: Boolean = false,
) {
    init {
        require(questions.isNotEmpty() && players.isNotEmpty())
    }

    val asked: Asked get() = questions[minOf(index, questions.lastIndex)]
    /** The time for the question that's being asked. */
    val timeMs: Long? get() = limitMs?.plus(asked.form.extraMs)
    val over: Boolean get() = index > questions.lastIndex

    /** The result of this question once it's been decided, and null while it's still open. */
    val shown: Result? get() = results.getOrNull(index)

    /** How many points a question is for. */
    fun worth(question: Int) = if (grand && question == questions.lastIndex) 2 else 1

    fun score(player: String): Int = results.indices.sumOf { if (results[it].winner == player) worth(it) else 0 } + (bonus[player] ?: 0)

    /** How many in a row [player] has just got. With buzzers, somebody else getting one ends it. */
    fun streak(player: String): Int = results.reversed().takeWhile { it.winner == player }.size

    fun bestStreak(player: String): Int = results.fold(0 to 0) { (now, best), r -> (if (r.winner == player) now + 1 else 0).let { it to maxOf(best, it) } }.second

    /** Everyone gets one go at each question. */
    fun canPlay(player: String) = !over && rest == null && shown == null && player in players && player !in picks && player !in away

    fun after(move: Move): Game = when (move) {
        is Move.Leave -> if (move.player !in players || move.player in away) this else copy(away = away + move.player).let {
            if (it.over || it.shown != null) it else if (it.rest != null) it.decideRest() else if (it.holder == move.player) it.missed(move.player, null) else it.decideIfAllOut()
        }
        is Move.Arrive -> if (move.player in players && move.player !in away) this else
            copy(players = if (move.player in players) players else players + move.player, away = away - move.player)
        is Move.Next -> if (rest != null) (if (rest.points == null) this else copy(rest = null)) else if (over || shown == null) this else
            copy(rest = breaks[index + 1]?.let { Rest(it) }, index = index + 1, leftMs = limitMs?.plus((questions.getOrNull(index + 1) ?: asked).form.extraMs), picks = emptyMap(), holder = null, go = 0)
        is Move.Buzz -> if (!buzzers || holder != null || !canPlay(move.player)) this else
            copy(holder = move.player, answerMs = asked.form.holdMs)
        is Move.Answer -> if (!canPlay(move.player) || !asked.fits(move.reply) || buzzers && holder != move.player) this
            else if (!asked.isRight(move.reply)) missed(move.player, move.reply)
            else copy(picks = picks + (move.player to move.reply)).decide(winner = move.player)
        is Move.Pass -> if (!canPlay(move.player)) this else missed(move.player, null)
        is Move.Mark -> if (rest == null || rest.points != null || move.player !in players || move.player in rest.marks) this else
            copy(rest = rest.copy(marks = rest.marks + (move.player to move.mark))).decideRest()
        is Move.Wait -> wait(move.ms.coerceAtLeast(0))
    }

    private fun wait(ms: Long): Game = when {
        rest != null -> if (rest.points != null || ms == 0L) this else if (ms < rest.leftMs) copy(rest = rest.copy(leftMs = rest.leftMs - ms)) else decideRest(late = true)
        over || shown != null || ms == 0L -> this
        holder != null -> if (ms < answerMs) copy(answerMs = answerMs - ms) else missed(holder, null)
        leftMs == null -> this
        ms < leftMs -> copy(leftMs = leftMs - ms)
        else -> copy(leftMs = 0).decide(ranOut = true)
    }

    /** Puts a player out of this question, and opens it again if they were the one answering. */
    private fun missed(player: String, reply: Reply?): Game {
        val out = copy(picks = picks + (player to reply))
        // Once one of two answers is wrong, the other is no test of anything.
        if (asked.form == Form.TRUTH && reply != null) return out.decide()
        return (if (holder == player) out.copy(holder = null, answerMs = 0, go = go + 1) else out).decideIfAllOut()
    }

    /** Hands out the points once everybody's finished, or once it's too [late] for anyone who hasn't. */
    private fun decideRest(late: Boolean = false): Game {
        val now = rest ?: return this
        if (now.points != null || !late && !now.marks.keys.containsAll(players - away)) return this
        val points = Mini.points(now.bonus, now.marks, players.size)
        return copy(rest = now.copy(points = points), bonus = players.associateWith { (bonus[it] ?: 0) + (points[it] ?: 0) })
    }

    private fun decideIfAllOut() = if (holder == null && picks.keys.containsAll(players - away)) decide() else this

    private fun decide(winner: String? = null, ranOut: Boolean = false) =
        copy(results = results + Result(asked, winner, picks, ranOut), holder = null, answerMs = 0)

    companion object {
        /** How many questions there are between mini-games. */
        const val ROUND = 5

        /** Where the breaks go in a game of [questions], with a mini-game for each. */
        fun breaks(questions: List<Asked>, minis: Set<Mini>, pool: List<Question>, random: Random = Random.Default, duels: Int = Mini.DUELS): Map<Int, Bonus> {
            val at = (ROUND until questions.size step ROUND).toList()
            // Nothing that would give away an answer later on.
            val asked = questions.map { it.question.id }.toSet()
            return at.zip(Bonus.plan(at.size, minis, pool.filter { it.id !in asked }, random, duels)).toMap()
        }
    }
}
