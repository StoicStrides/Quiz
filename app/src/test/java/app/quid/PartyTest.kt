package app.quid

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.quid.core.Form
import app.quid.core.Category
import app.quid.core.Level
import app.quid.core.Question
import app.quid.core.Reply
import app.quid.core.Refusal
import app.quid.core.Stage
import app.quid.core.Streams
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/** Two ends of one connection on this computer. */
private fun ends(): Pair<Streams, Streams> = java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()).use { door ->
    val near = java.net.Socket(door.inetAddress, door.localPort).apply { tcpNoDelay = true }
    val far = door.accept().apply { tcpNoDelay = true }
    fun java.net.Socket.streams() = Streams(getInputStream(), getOutputStream(), ::close)
    near.streams() to far.streams()
}

/** The air between the pretend phones. */
private class Ether {
    var open: Pair<Found, (Streams) -> Unit>? = null
    var broken = false
    val links = ArrayList<Streams>()

    inner class Phone : Radio {
        private var looking: ((List<Found>) -> Unit)? = null
        override fun host(number: Int, onGuest: (Streams) -> Unit) { open = Found("token$number", number) to onGuest }
        override fun look(onGames: (List<Found>) -> Unit) { looking = onGames; hear() }
        fun hear() { if (!broken) looking?.invoke(listOfNotNull(open?.first)) }
        override fun join(game: Found, onDone: (Streams?) -> Unit) {
            looking = null
            val there = open?.takeIf { it.first == game && !broken } ?: return onDone(null)
            val (near, far) = ends()
            links += far
            there.second(far)
            onDone(near)
        }
        override fun rest() { looking = null }
    }
}

/** Whole games between several copies of the app, over real encrypted connections. Only the radio is pretend. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PartyTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val air = Ether()
    private val radios = ArrayList<Ether.Phone>()
    private val phones = ArrayList<PartyModel>()
    private fun phone() = PartyModel(app) { air.Phone().also { radios += it } }.also { phones += it }
    private val pool = List(60) { Question("%010x".format(it), Category.entries[it % 10], null, Level.entries[it % 3], "Question $it?", "right", listOf("a", "b", "c")) }

    @After fun close() = phones.forEach { it.leave() }

    /** Real threads carry the messages, so this gives them real time as well as the phone's own. */
    private fun until(what: String, done: () -> Boolean) {
        val end = System.nanoTime() + 15_000_000_000
        while (!done()) {
            if (System.nanoTime() > end) fail("never: $what. ${phones.map { "${it.step} ${it.view?.stage}" }}")
            Thread.sleep(2)
            shadowOf(Looper.getMainLooper()).idleFor(5, TimeUnit.MILLISECONDS)
        }
    }

    private fun party(guests: Int): Pair<PartyModel, List<PartyModel>> {
        val host = phone().also { it.host("Hetty", emptyMap()) }
        val joined = List(guests) { n -> phone().also { it.look("Guest $n") { emptyMap() }; it.join(it.games.single()) } }
        until("everyone's in") { host.view!!.seats.size == guests + 1 && joined.all { it.view?.seats?.size == guests + 1 } }
        return host to joined
    }

    @Test fun `a whole game over encrypted connections`() {
        val (host, guests) = party(3)
        host.start(pool, 4, 20_000, setOf(Form.CHOICE))
        val all = guests + host
        repeat(4) { n ->
            until("question $n") { all.all { it.view!!.stage == Stage.OPEN && it.view!!.turn.question == n } }
            assertEquals(1, all.map { it.view!!.text to it.view!!.options }.toSet().size)
            val quick = guests[n % 3]
            quick.buzz(quick.view!!.turn, 300)
            guests[(n + 1) % 3].let { it.buzz(it.view!!.turn, 900) }
            until("the quick one has it") { all.all { it.view!!.stage == Stage.HELD && it.view!!.holder == quick.view!!.you } }
            quick.answer(quick.view!!.turn, Reply.Pick(quick.view!!.options.indexOf("right")))
            until("it's shown") { all.all { it.view!!.stage == Stage.SHOWN } }
            host.next()
        }
        until("it's over") { all.all { it.view!!.stage == Stage.OVER } }
        assertEquals(mapOf("Hetty" to 0, "Guest 0" to 2, "Guest 1" to 1, "Guest 2" to 1), host.view!!.seats.associate { it.name to it.score })
        host.start(pool, 4, 20_000, setOf(Form.CHOICE))
        until("another starts") { all.all { it.view!!.stage == Stage.OPEN && it.view!!.turn.game == 2 } }
    }

    @Test fun `a lost connection is found again, and the score's still there`() {
        val (host, guests) = party(2)
        val (ann, bob) = guests
        host.start(pool, 5, null, setOf(Form.CHOICE))
        until("open") { ann.view!!.stage == Stage.OPEN }
        ann.buzz(ann.view!!.turn, 100)
        until("held") { ann.view!!.stage == Stage.HELD }
        ann.answer(ann.view!!.turn, Reply.Pick(ann.view!!.options.indexOf("right")))
        until("shown") { host.view!!.stage == Stage.SHOWN }

        air.broken = true
        air.links[0].close()
        until("Ann knows") { ann.step == Step.LOST }
        until("and so does Bob") { bob.view!!.seats.any { !it.here } }
        host.next()
        air.broken = false
        radios[1].hear()
        until("she's back") { ann.step == Step.IN && ann.view!!.turn.question == 1 && host.view!!.seats.all { it.here } }
        assertEquals(1, ann.view!!.seats.first { it.key == ann.view!!.you }.score)
        assertEquals(3, host.view!!.seats.size)
    }

    @Test fun `closing the game tells everyone, and being removed tells one`() {
        val (host, guests) = party(2)
        host.remove(guests[0].view!!.you)
        until("removed") { guests[0].step == Step.ENDED }
        assertEquals(Refusal.REMOVED, guests[0].refusal)
        assertEquals(Step.IN, guests[1].step)
        host.leave()
        until("closed") { guests[1].step == Step.ENDED }
        assertEquals(Refusal.CLOSED, guests[1].refusal)
    }

    @Test fun `a game that can't be reached leaves you looking`() {
        val host = phone().also { it.host("Hetty", emptyMap()) }
        val ann = phone().also { it.look("Ann") { emptyMap() } }
        val game = ann.games.single()
        air.broken = true
        ann.join(game)
        assertEquals("still trying", Step.JOINING, ann.step)
        until("she gives up") { ann.step == Step.LOOKING }
        assertNotNull(ann.problem)
        assertTrue(host.view!!.seats.size == 1)
    }

    @Test fun `a connection that fails at first is tried again`() {
        val host = phone().also { it.host("Hetty", emptyMap()) }
        val ann = phone().also { it.look("Ann") { emptyMap() } }
        air.broken = true
        ann.join(ann.games.single())
        air.broken = false
        until("she's in") { radios[1].hear(); host.view!!.seats.size == 2 && ann.step == Step.IN }
    }
}
