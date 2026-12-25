package app.quid

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import app.quid.core.Exchange
import app.quid.core.Form
import app.quid.core.Guest
import app.quid.core.Handshake
import app.quid.core.Host
import app.quid.core.Line
import app.quid.core.Mini
import app.quid.core.Question
import app.quid.core.Refusal
import app.quid.core.Reply
import app.quid.core.Seen
import app.quid.core.Shop
import app.quid.core.Streams
import app.quid.core.Truths
import app.quid.core.Turn
import app.quid.core.Updater
import app.quid.core.View
import java.util.concurrent.Executors
import kotlin.random.Random

/** Where a game with buzzers has got to, on this phone. */
enum class Step { OFF, LOOKING, JOINING, IN, LOST, ENDED }

/** A game with buzzers, whether this phone is hosting it or has joined it. */
class PartyModel(app: Application, shop: Shop = OwnShop(app), radio: ((String?) -> Unit) -> Radio) : AndroidViewModel(app) {
    constructor(app: Application) : this(app, OwnShop(app), { BleRadio(app, it) })

    private val main = Handler(Looper.getMainLooper())
    private val radio = radio { problem = it }

    // New every time Quid starts, and only ever sent to the host. It's how a phone that drops out gets its place back.
    private val id = Handshake.random(8).joinToString("") { "%02x".format(it) }

    var step by mutableStateOf(Step.OFF)
        private set
    var view by mutableStateOf<View?>(null)
        private set
    var games by mutableStateOf(emptyList<Found>())
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    /** Why it ended, or null if the connection was lost for good. */
    var refusal by mutableStateOf<Refusal?>(null)
        private set
    var joining by mutableStateOf<Found?>(null)
        private set
    val hosting: Boolean get() = host != null
    /** Which phones have a newer or older Quid than this one, and how passing it on is going. */
    var exchange by mutableStateOf(Exchange())
        private set

    private var host: Host? = null
    private var guest: Guest? = null
    private var line: Line? = null
    private var lostAt = 0L
    private var tries = 0

    // --- Passing on new versions ---

    private var name = ""
    /** Every connection there is, including to phones that couldn't join because their version's too different. */
    private val lines = LinkedHashSet<Line>()
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "quid-update").apply { isDaemon = true } }
    private val updater = Updater(shop, { job -> runCatching { worker.execute { runCatching(job) } } }, SystemClock::elapsedRealtime) { e -> main.post { exchange = e } }

    fun getUpdate() = updater.get()
    fun stopUpdate() = updater.stop()

    private fun met(line: Line) {
        if (lines.isEmpty()) main.postDelayed(::beat, 1_000)
        lines += line
        updater.open(line, name)
    }

    private fun parted(line: Line) {
        lines -= line
        updater.lost(line)
    }

    private fun beat() {
        if (lines.isEmpty()) return
        updater.tick()
        main.postDelayed(::beat, 1_000)
    }

    // --- Hosting ---

    fun host(name: String, title: String, picture: Int, seen: Seen) {
        leave()
        step = Step.IN
        this.name = Host.tidy(name)
        val number = Random.nextInt(10, 100)
        val h = Host(number, id, name, seen, SystemClock::elapsedRealtime, title = Host.title(title).trim(), picture = picture) { view = it }
        host = h
        radio.host(number, title, picture) { streams ->
            Line(streams, first = false, ::post, { if (host === h) met(it) else it.close() }, { l, m -> if (host === h) h.hear(l, m) }, { parted(it); h.lost(it) }, updater::hear).start()
        }
        tick(h)
    }

    private fun tick(h: Host) {
        if (host !== h) return
        h.tick()
        main.postDelayed({ tick(h) }, 40)
    }

    fun start(pool: List<Question>, count: Int, limitMs: Long?, forms: Set<Form>, minis: Set<Mini> = emptySet(), truths: Truths = Truths()) = host?.start(pool, count, limitMs, forms, minis, truths)
    fun next() = host?.next()
    fun lobby() = host?.lobby()
    fun remove(key: String) = host?.remove(key)

    // --- Joining ---

    fun look(name: String, seen: () -> Seen) {
        leave()
        step = Step.LOOKING
        this.name = Host.tidy(name)
        guest = Guest(id, this.name, seen, { view = it; step = Step.IN }, ::refused)
        radio.look { games = it }
    }

    fun join(game: Found) {
        if (guest == null || step != Step.LOOKING) return
        joining = game
        problem = null
        tries = 1
        step = Step.JOINING
        connect(game)
    }

    private fun connect(game: Found) {
        val g = guest ?: return
        radio.join(game) { streams -> if (guest === g) { if (streams == null) dropped() else greet(g, streams) } }
    }

    private fun greet(g: Guest, streams: Streams) {
        line = Line(
            streams, first = true, ::post,
            onOpen = { if (line === it && guest === g) { g.open(it); met(it) } else it.close() },
            onMessage = { l, m -> g.hear(l, m) },
            onClosed = { parted(it); g.lost(it); if (line === it && guest === g) dropped() },
            onNews = updater::hear,
        ).also { mine ->
            mine.start()
            // It should be over in a second or two. If it isn't, start again.
            main.postDelayed({ if (line === mine && step != Step.IN) mine.close() }, 12_000)
        }
    }

    /** The connection failed or went away. Someone who was in the game keeps trying to get back in for a while. */
    private fun dropped() {
        line = null
        val game = joining ?: return
        val now = SystemClock.elapsedRealtime()
        if (step == Step.JOINING) {
            // Bluetooth often needs a second go.
            if (tries++ < 3) return find(game, 10_000) { cantJoin(game) }
            return cantJoin(game)
        }
        if (step != Step.IN && step != Step.LOST) return
        if (step == Step.IN) lostAt = now
        step = Step.LOST
        if (now - lostAt > GIVE_UP) return end(null)
        find(game, lostAt + GIVE_UP - now) { end(null) }
    }

    /** Waits for a game to turn up again and connects to it, or gives up after [ms]. */
    private fun find(game: Found, ms: Long, giveUp: () -> Unit) {
        val g = guest
        var done = false
        radio.look { found ->
            val it = found.firstOrNull { it.token == game.token }
            if (!done && guest === g && it != null) {
                done = true
                main.post { if (guest === g) connect(it) }
            }
        }
        main.postDelayed({ if (!done && guest === g) { done = true; giveUp() } }, ms)
    }

    private fun cantJoin(game: Found) {
        step = Step.LOOKING
        joining = null
        problem = "Couldn’t connect to ${game.title.ifEmpty { "game ${game.number}" }}. Move closer and try again."
        radio.look { games = it }
    }

    private fun refused(why: Refusal) = end(why)

    private fun end(why: Refusal?) {
        line = null
        guest?.leave()
        guest = null
        radio.rest()
        refusal = why
        step = Step.ENDED
    }

    // --- Both ---

    fun buzz(turn: Turn, reactionMs: Long) { host?.buzz(turn, reactionMs) ?: guest?.buzz(turn, reactionMs) }
    fun answer(turn: Turn, reply: Reply) { host?.answer(turn, reply) ?: guest?.answer(turn, reply) }
    fun pass(turn: Turn) { host?.pass(turn) ?: guest?.pass(turn) }
    fun mark(turn: Turn, mark: Int) { host?.mark(turn, mark) ?: guest?.mark(turn, mark) }

    fun leave() {
        host?.close()
        host = null
        guest?.leave()
        guest = null
        line = null
        updater.stop()
        lines.toList().forEach { it.close() }
        radio.rest()
        view = null
        games = emptyList()
        joining = null
        problem = null
        refusal = null
        step = Step.OFF
    }

    override fun onCleared() { leave(); worker.shutdown() }

    private fun post(what: () -> Unit) {
        main.post(what)
    }

    private companion object {
        const val GIVE_UP = 90_000L
    }
}
