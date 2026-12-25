package app.quid.core

/** How one question went. */
data class Result(
    val asked: Asked,
    /** Who got it right, if anyone did. */
    val winner: String?,
    /** The option that each player chose, or null if they passed. */
    val picks: Map<String, Int?>,
    val ranOut: Boolean,
)

/** What can happen in a game. It's the same whether it came from a touch, a voice or another phone. */
sealed interface Move {
    data class Answer(val player: String, val option: Int) : Move
    data class Pass(val player: String) : Move
    data class Wait(val ms: Long) : Move
    data object Next : Move
}

/**
 * A whole game, and the rules. It never changes: [after] gives the game that follows a move, and gives back
 * the same game if the move isn't allowed.
 */
data class Game(
    val questions: List<Asked>,
    val players: List<String>,
    /** Time for each question, or null for as long as you like. */
    val limitMs: Long?,
    val index: Int = 0,
    val leftMs: Long? = limitMs,
    /** Who has answered or passed on this question, and what they chose. */
    val picks: Map<String, Int?> = emptyMap(),
    val results: List<Result> = emptyList(),
) {
    init {
        require(questions.isNotEmpty() && players.isNotEmpty())
    }

    val asked: Asked get() = questions[minOf(index, questions.lastIndex)]
    val over: Boolean get() = index > questions.lastIndex

    /** The result of this question once it's been decided, and null while it's still open. */
    val shown: Result? get() = results.getOrNull(index)

    fun score(player: String): Int = results.count { it.winner == player }

    fun after(move: Move): Game = when {
        over -> this
        move is Move.Next -> if (shown == null) this else copy(index = index + 1, leftMs = limitMs, picks = emptyMap())
        shown != null -> this
        move is Move.Answer -> if (!canPlay(move.player) || move.option !in asked.options.indices) this else {
            val now = copy(picks = picks + (move.player to move.option))
            if (move.option == asked.right) now.decide(winner = move.player) else now.decideIfAllOut()
        }
        move is Move.Pass -> if (!canPlay(move.player)) this else copy(picks = picks + (move.player to null)).decideIfAllOut()
        move is Move.Wait -> {
            val left = leftMs?.minus(move.ms.coerceAtLeast(0))
            if (left == null) this else if (left > 0) copy(leftMs = left) else copy(leftMs = 0).decide(ranOut = true)
        }
        else -> this
    }

    /** Everyone gets one go at each question. */
    private fun canPlay(player: String) = player in players && player !in picks

    private fun decideIfAllOut() = if (picks.keys.containsAll(players)) decide() else this

    private fun decide(winner: String? = null, ranOut: Boolean = false) =
        copy(results = results + Result(asked, winner, picks, ranOut))
}
