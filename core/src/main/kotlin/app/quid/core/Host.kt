package app.quid.core

import kotlin.random.Random

/** A way of reaching one other phone. It could be Bluetooth, or anything else that keeps messages in order. */
interface Wire {
    fun send(message: Message)
    fun close()
}

/**
 * Runs a game with buzzers for several phones, including its own. It decides everything, and sends every phone
 * a fresh [View] after each change, so a phone that dropped out only needs the next one to be back in the game.
 *
 * Each phone times its own player, from when the question appeared on its own screen. The first buzz to arrive
 * doesn't win yet: the host waits as long as a quicker buzz could still be on its way, then compares the times.
 *
 * Everything here has to be called from one thread.
 */
class Host(
    val number: Int,
    private val me: String,
    name: String,
    seen: Seen,
    private val now: () -> Long,
    private val random: Random = Random.Default,
    private val title: String = "",
    private val picture: Int = 0,
    private val onView: (View) -> Unit,
) {
    private class Place(val key: String, var name: String) {
        var wire: Wire? = null
        var seen: HashMap<String, Long> = HashMap()
        var heardAt = 0L
        val trips = ArrayDeque<Long>()

        /** The longest that a message has recently taken to get there and back. */
        val trip: Long get() = (trips.maxOrNull() ?: 300).coerceAtMost(MAX_TRIP)
    }

    private val places = LinkedHashMap<String, Place>()
    private val keys = HashMap<String, String>()
    private val removed = HashSet<String>()
    private var game: Game? = null
    private var games = 0

    /** Buzzes for the question that's open, which haven't been compared yet: who, and how quick they were. */
    private val buzzes = LinkedHashMap<String, Long>()
    private var compareAt = 0L
    private var best = 0L
    private var behind: Map<String, Long> = emptyMap()
    private var openedWith: Long? = null

    // For the awards: everyone's quickest winning buzz, how often they got one that somebody else had just got wrong, and how
    // often they were beaten to it by a quarter of a second or less.
    private val quickest = HashMap<String, Long>()
    private val steals = HashMap<String, Int>()
    private val near = HashMap<String, Int>()
    private var lateSince: Long? = null
    private var tickedAt = now()
    private var pingedAt = 0L

    init {
        places[me] = Place(me, tidy(name)).also { it.seen = HashMap(seen) }
        keys[me] = me
        tell()
    }

    private fun here(place: Place) = place.key == me || place.wire != null
    val canStart: Boolean get() = places.values.count(::here) >= 2 && game.let { it == null || it.over }

    // --- Phones coming and going ---

    fun hear(wire: Wire, message: Message) {
        if (message is Message.Hello) return welcome(wire, message)
        val place = places.values.firstOrNull { it.wire === wire } ?: return
        place.heardAt = now()
        when (message) {
            is Message.Buzz -> buzz(place.key, message.turn, message.reactionMs)
            is Message.Answer -> answer(place.key, message.turn, message.reply)
            is Message.Pass -> pass(place.key, message.turn)
            is Message.Mark -> mark(place.key, message.turn, message.mark)
            is Message.Pong -> {
                place.trips.addLast((now() - message.stamp).coerceAtLeast(0))
                if (place.trips.size > 6) place.trips.removeFirst()
            }
            else -> {}
        }
    }

    private fun welcome(wire: Wire, hello: Message.Hello) {
        fun refuse(why: Refusal) {
            wire.send(Message.No(why))
            wire.close()
        }
        // It's left open, because one of them may want the other's version.
        if (hello.version != VERSION) return wire.send(Message.No(Refusal.DIFFERENT_VERSION))
        if (hello.id in removed || hello.id == me || hello.id.isEmpty()) return refuse(Refusal.REMOVED)
        val name = tidy(hello.name)
        // Someone who's coming back gets their old place. If their phone restarted, it's known by its name.
        val old = keys[hello.id]?.let(places::get)
            ?: places.values.firstOrNull { !here(it) && it.name.equals(name, ignoreCase = true) }
        if (old == null && places.values.count(::here) >= MAX_PLAYERS) return refuse(Refusal.FULL)
        val place = old ?: Place(hello.id, unique(name)).also { places[it.key] = it }
        keys[hello.id] = place.key
        val before = place.wire
        place.wire = wire
        place.heardAt = now()
        place.trips.clear()
        for ((id, time) in hello.seen) place.seen.merge(id, time, ::maxOf)
        if (before !== wire) before?.close()
        game?.takeIf { !it.over }?.let { change(it.after(Move.Arrive(place.key))) }
        tell()
    }

    fun lost(wire: Wire) {
        val place = places.values.firstOrNull { it.wire === wire } ?: return
        place.wire = null
        val running = game
        if (running == null) places.remove(place.key) else change(running.after(Move.Leave(place.key)))
        buzzes.remove(place.key)
        tell()
    }

    fun remove(key: String) {
        val place = places[key]?.takeIf { key != me } ?: return
        removed += keys.filterValues { it == key }.keys
        val wire = place.wire ?: return
        wire.send(Message.No(Refusal.REMOVED))
        lost(wire)
        wire.close()
    }

    fun close() {
        for (place in places.values) place.wire?.let {
            it.send(Message.No(Refusal.CLOSED))
            it.close()
        }
        places.values.forEach { it.wire = null }
    }

    // --- Playing ---

    /** Starts a game with questions that are new to everyone here. */
    fun start(pool: List<Question>, count: Int, limitMs: Long?, forms: Set<Form> = setOf(Form.CHOICE), minis: Set<Mini> = emptySet(), truths: Truths = Truths(random = random)): Boolean {
        if (!canStart) return false
        places.values.filterNot(::here).forEach { places.remove(it.key) }
        val questions = Picker(random, truths).pick(pool, count, places.values.map { it.seen }, forms)
        if (questions.isEmpty()) return false
        games++
        quickest.clear(); steals.clear(); near.clear()
        change(Game(questions, places.keys.toList(), limitMs, buzzers = true, breaks = Game.breaks(questions, minis, pool, random), grand = minis.isNotEmpty()))
        tell()
        return true
    }

    fun next() = play(Move.Next)
    fun buzz(turn: Turn, reactionMs: Long) = buzz(me, turn, reactionMs)
    fun answer(turn: Turn, reply: Reply) = answer(me, turn, reply)
    fun pass(turn: Turn) = pass(me, turn)
    fun mark(turn: Turn, mark: Int) = mark(me, turn, mark)

    /** Back to the lobby, so that others can join before the next game. */
    fun lobby() {
        if (game?.over != true) return
        game = null
        places.values.filterNot(::here).forEach { places.remove(it.key) }
        tell()
    }

    private fun buzz(key: String, turn: Turn, reactionMs: Long) {
        val running = game ?: return
        if (turn != turn() || !running.canPlay(key) || key in buzzes) return
        val reaction = reactionMs.coerceAtLeast(0)
        if (running.holder != null) {
            // Too late to win, but it's fun to know how close it was.
            if (key == running.holder || key in behind) return
            behind = behind + (key to (reaction - best).coerceAtLeast(0))
            return tell()
        }
        if (openedWith.let { it != null && reaction > it + SPARE }) return
        if (buzzes.isEmpty()) compareAt = now() + slowest(others(running))
        buzzes[key] = reaction
        compareIfReady()
    }

    /** The players who could still buzz but haven't. */
    private fun others(running: Game) = places.values.filter { running.canPlay(it.key) && it.key !in buzzes }
    private fun slowest(those: List<Place>) = (those.filter { it.key != me }.maxOfOrNull { it.trip } ?: 0) + SPARE

    private fun compareIfReady() {
        val running = game ?: return
        if (buzzes.isEmpty() || others(running).isNotEmpty() && now() < compareAt) return
        best = buzzes.values.min()
        val first = buzzes.filterValues { it == best }.keys.random(random)
        behind = (buzzes - first).mapValues { it.value - best }
        quickest.merge(first, best, ::minOf)
        for ((key, late) in behind) if (late < 250) near.merge(key, 1, Int::plus)
        play(Move.Buzz(first))
    }

    private fun answer(key: String, turn: Turn, reply: Reply) {
        if (turn == turn()) play(Move.Answer(key, reply))
    }

    private fun mark(key: String, turn: Turn, mark: Int) {
        if (turn == turn()) play(Move.Mark(key, mark))
    }

    private fun pass(key: String, turn: Turn) {
        if (turn != turn() || key in buzzes) return
        play(Move.Pass(key))
        compareIfReady()
    }

    private fun play(move: Move) {
        val before = game ?: return
        val after = before.after(move)
        if (after === before) return
        if (after.results.size > before.results.size) after.results.last().let { r -> if (r.winner != null && r.picks.any { it.key != r.winner && it.value != null }) steals.merge(r.winner, 1, Int::plus) }
        change(after)
        tell()
    }

    /** Takes on the new state of the game, and starts afresh with the buzzes if a question has just opened. */
    private fun change(after: Game) {
        val before = game
        game = after
        val opened = before == null || before.rest != null && after.rest == null || before.index != after.index || before.go != after.go || before.results.size > after.results.size
        if (opened || after.holder != before?.holder || after.shown != null) buzzes.clear()
        if (opened) {
            openedWith = after.leftMs
            behind = emptyMap()
        }
        if (opened || after.holder != before?.holder) lateSince = null
        // Everyone who can see the question has now seen it.
        if (!after.over && after.rest == null && (before == null || before.rest != null || before.index != after.index || before.results.size > after.results.size)) {
            val id = after.asked.question.id
            for (place in places.values) if (here(place)) place.seen[id] = System.currentTimeMillis()
        }
    }

    /** Call about twenty times a second. */
    fun tick() {
        val time = now()
        val passed = time - tickedAt
        tickedAt = time
        if (time - pingedAt >= PING_EVERY) {
            pingedAt = time
            for (place in places.values.toList()) place.wire?.let { wire ->
                if (time - place.heardAt > QUIET) {
                    wire.close()
                    lost(wire)
                } else {
                    wire.send(Message.Ping(time))
                }
            }
        }
        val running = game ?: return
        running.rest?.let { rest -> if (rest.points == null) if (passed < rest.leftMs) game = running.after(Move.Wait(passed)) else play(Move.Wait(passed)); return }
        if (buzzes.isNotEmpty()) return compareIfReady()
        val left = (if (running.holder != null) running.answerMs else running.leftMs) ?: return
        if (running.over || running.shown != null) return
        if (passed < left) {
            game = running.after(Move.Wait(passed))
            return
        }
        // Time's up here, but a buzz or an answer that was in time may still be on its way.
        if (left > 1) game = running.after(Move.Wait(left - 1))
        val since = lateSince ?: time.also { lateSince = it }
        val waitFor = running.holder?.let { listOfNotNull(places[it]) } ?: others(running)
        if (time - since >= slowest(waitFor)) play(Move.Wait(1))
    }

    // --- Telling everyone ---

    private fun turn(): Turn = game?.run { Turn(games, index, go) } ?: Turn(games, 0, 0)

    private fun tell() {
        val view = view()
        onView(view)
        for (place in places.values) place.wire?.send(Message.Table(view.copy(you = place.key)))
    }

    private fun view(): View {
        val running = game
        val seats = places.values.map { Seat(it.key, it.name, running?.score(it.key) ?: 0, here(it), running?.streak(it.key) ?: 0) }
        val lobby = View(number, me, me, seats, turn = turn(), title = title, picture = picture)
        if (running == null) return lobby
        if (running.over) return lobby.copy(stage = Stage.OVER, total = running.questions.size, awards = awards(running))
        running.rest?.let { rest ->
            return lobby.copy(stage = if (rest.points == null) Stage.BONUS else Stage.MARKED, total = running.questions.size, bonus = rest.bonus, marks = rest.marks, points = rest.points.orEmpty())
        }
        val asked = running.asked
        val shown = running.shown
        return lobby.copy(
            stage = if (shown != null) Stage.SHOWN else if (running.holder != null) Stage.HELD else Stage.OPEN,
            total = running.questions.size, limitMs = running.timeMs, leftMs = running.leftMs,
            answerMs = running.answerMs, holder = running.holder,
            id = asked.question.id, category = asked.question.category, level = asked.question.level, text = asked.question.text,
            form = asked.form, options = asked.options, matches = asked.matches, claim = asked.claim, range = asked.range,
            picks = running.picks, right = asked.right.takeIf { shown != null && it >= 0 },
            places = if (shown != null) asked.places else emptyList(), answer = if (shown != null) asked.question.answer else "",
            winner = shown?.winner, behind = behind, worth = running.worth(running.index),
        )
    }

    /** At most one of each, and only for something worth mentioning. */
    private fun awards(running: Game): List<Award> = buildList {
        fun give(prize: Prize, values: Map<String, Int>, least: Int, best: (Collection<Int>) -> Int = { it.max() }) {
            val able = values.filter { it.value >= least && it.key in places }
            if (able.isNotEmpty()) best(able.values).let { v -> able.entries.first { it.value == v }.let { add(Award(prize, it.key, v)) } }
        }
        give(Prize.FAST, quickest.mapValues { it.value.toInt() }, 0) { it.min() }
        give(Prize.STREAK, running.players.associateWith(running::bestStreak), 2)
        give(Prize.STEAL, steals, 1)
        give(Prize.BONUS, running.bonus, 1)
        give(Prize.NEAR, near, 1)
    }

    private fun unique(name: String): String {
        val taken = places.values.map { it.name.lowercase() }.toSet()
        if (name.lowercase() !in taken) return name
        return generateSequence(2) { it + 1 }.map { "$name $it" }.first { it.lowercase() !in taken }
    }

    companion object {
        const val MAX_PLAYERS = 8
        const val MAX_NAME = 14
        private const val PING_EVERY = 1_000L

        /** A phone that hasn't answered for this long has gone, even if Bluetooth hasn't noticed. */
        private const val QUIET = 6_000L
        private const val MAX_TRIP = 1_500L

        /** Covers the time that the phones themselves take over a message. */
        private const val SPARE = 60L

        /** As much of a game's name as fits into what a phone can announce, which is measured in bytes. */
        const val MAX_TITLE = 20
        fun title(name: String): String {
            val out = StringBuilder()
            var i = 0
            val plain = name.filterNot { it.isISOControl() }.trimStart().replace(Regex("\\s+"), " ")
            while (i < plain.length) {
                val next = String(Character.toChars(plain.codePointAt(i)))
                if ((out.toString() + next).toByteArray().size > MAX_TITLE) break
                out.append(next)
                i += next.length
            }
            return out.toString()
        }

        fun tidy(name: String): String =
            name.filterNot { it.isISOControl() }.trim().replace(Regex("\\s+"), " ").take(MAX_NAME).trim().ifEmpty { "Player" }
    }
}
