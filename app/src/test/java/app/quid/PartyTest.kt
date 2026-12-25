package app.quid

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.quid.core.Form
import app.quid.core.Award
import app.quid.core.Mini
import app.quid.core.Prize
import app.quid.core.Category
import app.quid.core.Level
import app.quid.core.Question
import app.quid.core.Reply
import app.quid.core.Refusal
import app.quid.core.Stage
import app.quid.core.Shop
import app.quid.core.Update
import app.quid.core.Streams
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.random.Random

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
        override fun host(number: Int, title: String, picture: Int, onGuest: (Streams) -> Unit) { open = Found("token$number", number, title, picture) to onGuest }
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
        val host = phone().also { it.host("Hetty", "Quizmas", 11, emptyMap()) }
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

    @Test fun `everyone plays the mini-game at once, and sees who won it`() {
        val (host, guests) = party(3)
        val all = guests + host
        host.start(pool, 6, null, setOf(Form.CHOICE), setOf(Mini.GRAB))
        repeat(5) { n ->
            until("question $n") { all.all { it.view!!.stage == Stage.OPEN && it.view!!.turn.question == n } }
            for (p in all) p.pass(p.view!!.turn)
            until("shown") { all.all { it.view!!.stage == Stage.SHOWN } }
            host.next()
        }
        until("the mini-game") { all.all { it.view!!.stage == Stage.BONUS } }
        assertEquals("the same one for everybody", 1, all.map { it.view!!.bonus }.toSet().size)
        assertTrue("nothing's given away about the next question", all.all { it.view!!.text.isEmpty() && it.view!!.id.isEmpty() })
        host.mark(host.view!!.turn, 9)
        guests[0].mark(guests[0].view!!.turn, 21)
        until("two are done") { all.all { it.view!!.marks.size == 2 } }
        assertTrue(all.all { it.view!!.stage == Stage.BONUS })
        guests[1].mark(guests[1].view!!.turn, 14)
        // One phone goes away partway through, and nobody's left waiting for it.
        guests[2].leave()
        until("marked") { (all - guests[2]).all { it.view!!.stage == Stage.MARKED } }
        host.next()
        until("the last question") { (all - guests[2]).all { it.view!!.stage == Stage.OPEN && it.view!!.turn.question == 5 } }
        assertEquals(2, guests[0].view!!.worth)
        assertEquals(mapOf("Hetty" to 0, "Guest 0" to 3, "Guest 1" to 2), host.view!!.seats.filter { it.here }.associate { it.name to it.score })
        val ann = guests[0]
        ann.buzz(ann.view!!.turn, 412)
        until("held") { ann.view!!.stage == Stage.HELD }
        ann.answer(ann.view!!.turn, Reply.Pick(ann.view!!.options.indexOf("right")))
        until("shown") { ann.view!!.stage == Stage.SHOWN }
        host.next()
        until("over") { (all - guests[2]).all { it.view!!.stage == Stage.OVER } }
        assertEquals(5, ann.view!!.seats.first { it.key == ann.view!!.you }.score)
        assertTrue("${ann.view!!.awards}", Award(Prize.FAST, ann.view!!.you, 412) in ann.view!!.awards && Award(Prize.BONUS, ann.view!!.you, 3) in ann.view!!.awards)
    }

    /** A version of Quid, with [new] in it and a lot that's always the same. */
    private inner class Pretend(override val build: Int, new: Int) : Shop {
        override val version = "0.1.$build"
        override val dir: File = File(app.filesDir, "updates-$build-${System.nanoTime()}")
        private val apk = File.createTempFile("quid", ".apk").apply { deleteOnExit(); writeBytes(Random(new).nextBytes(400_000) + Random(1).nextBytes(3_000_000)) }
        override fun file() = apk
        override fun check(file: File, build: Int): String? = null
    }

    @Test fun `a new version passes from phone to phone, whichever has it`() {
        for (hostHasIt in listOf(true, false)) {
            val old = Pretend(31, 5)
            val new = Pretend(32, 6)
            fun phone(shop: Shop) = PartyModel(app, shop) { air.Phone().also { radios += it } }.also { phones += it }
            val host = phone(if (hostHasIt) new else old).also { it.host("Hetty", "Quizmas", 11, emptyMap()) }
            val guest = phone(if (hostHasIt) old else new).also { it.look("Ann") { emptyMap() }; it.join(it.games.single()) }
            val (behind, ahead) = if (hostHasIt) guest to host else host to guest
            until("it's offered") { behind.exchange.update?.stage == Update.Stage.OFFERED }
            assertEquals(if (hostHasIt) "Hetty" else "Ann", behind.exchange.update!!.from)
            until("the other knows") { ahead.exchange.behind == setOf(if (hostHasIt) "Ann" else "Hetty") }
            assertNull(ahead.exchange.update)
            // They're in the same game, and can play while it's coming.
            until("in") { host.view!!.seats.size == 2 && guest.step == Step.IN }
            behind.getUpdate()
            host.start(pool, 5, 20_000, setOf(Form.CHOICE))
            until("they're playing") { guest.view!!.stage == Stage.OPEN }
            until("it's here") { behind.exchange.update?.stage == Update.Stage.READY }
            assertArrayEquals(new.file().readBytes(), behind.exchange.update!!.file!!.readBytes())
            assertEquals(Step.IN, guest.step)
            host.leave(); guest.leave()
        }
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
        val host = phone().also { it.host("Hetty", "Quizmas", 11, emptyMap()) }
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
        val host = phone().also { it.host("Hetty", "Quizmas", 11, emptyMap()) }
        val ann = phone().also { it.look("Ann") { emptyMap() } }
        air.broken = true
        ann.join(ann.games.single())
        air.broken = false
        until("she's in") { radios[1].hear(); host.view!!.seats.size == 2 && ann.step == Step.IN }
    }

    @Test fun `a game can have a name, as long as it fits`() {
        val whole = Notice(byteArrayOf(1, 2, 3), 47, 54, "  The Big Family Quiz of the Year")
        assertEquals("The Big Family Quiz ", whole.title)
        val sent = whole.bytes(200)
        assertTrue("${sent.size}", sent.size <= 27)
        val (read, door) = Notice.read(sent)!!
        assertEquals(listOf("The Big Family Quiz", 47, 54, 200), listOf(read.title, read.number, read.picture, door))
        // An emoji is four bytes, and mustn't be cut in half.
        assertEquals("🎄🎄🎄🎄🎄", Notice.read(Notice(ByteArray(3), 9, 0, "🎄🎄🎄🎄🎄🎄").bytes(1))!!.first.title)
        assertEquals("", Notice.read(Notice(ByteArray(3), 9, 0, "").bytes(1))!!.first.title)
        assertNull(Notice.read(byteArrayOf(1, 2, 3)))
        assertNull(Notice.read(ByteArray(27)))
    }
}
