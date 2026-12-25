package app.quid.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.util.PriorityQueue
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** Two ends of one connection on this computer. */
private fun ends(): Pair<Streams, Streams> = java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()).use { door ->
    val near = java.net.Socket(door.inetAddress, door.localPort).apply { tcpNoDelay = true }
    val far = door.accept().apply { tcpNoDelay = true }
    fun java.net.Socket.streams() = Streams(getInputStream(), getOutputStream(), ::close)
    near.streams() to far.streams()
}

/** A room full of pretend phones, on a clock of its own, with connections as slow as each test likes. */
private class Room(seed: Int = 1, hostSeen: Seen = emptyMap()) {
    private class Event(val at: Long, val order: Long, val run: () -> Unit)

    val random = Random(seed)
    var clock = 1_000L
    private var order = 0L
    private val events = PriorityQueue(compareBy<Event>({ it.at }, { it.order }))
    var hostView: View? = null
    val host = Host(47, "host", "Hetty", hostSeen, { clock }, random) { hostView = it }

    fun after(ms: Long, run: () -> Unit) = events.add(Event(clock + ms, order++, run))

    /** Two ends of one connection. Messages go through as bytes, as they would for real. */
    private inner class End(val delay: () -> Long) : Wire {
        lateinit var other: End
        lateinit var hear: (Message) -> Unit
        lateinit var gone: () -> Unit
        var open = true
        var last = 0L
        override fun send(message: Message) {
            if (!open) return
            val bytes = message.bytes()
            // Slower or faster, but never out of order.
            last = maxOf(last, clock + delay())
            events.add(Event(last, order++) { if (other.open) other.hear(Message.read(bytes)) })
        }
        override fun close() {
            if (!open) return
            open = false
            after(delay()) { if (other.open) { other.open = false; other.gone() } }
        }
    }

    inner class Phone(val id: String, val name: String, val seen: Seen = emptyMap(), val delay: () -> Long = { 20 }) {
        var view: View? = null
        var refused: Refusal? = null
        private var end: End? = null
        val guest = Guest(id, name, { seen }, { view = it }, { refused = it })
        val key get() = view!!.you

        fun join() = apply {
            val mine = End(delay)
            val theirs = End(delay)
            mine.other = theirs
            theirs.other = mine
            mine.hear = { guest.hear(mine, it) }
            mine.gone = { guest.lost(mine) }
            theirs.hear = { host.hear(theirs, it) }
            theirs.gone = { host.lost(theirs) }
            end = mine
            guest.open(mine)
        }

        /** The connection just stops, without a word to either side. */
        fun vanish() {
            end!!.open = false
            end!!.other.let { theirs -> theirs.other = End { 0 }.also { it.hear = {}; it.gone = {}; it.open = false } }
            guest.lost(end!!)
        }

        fun buzz(reaction: Long) = after(0) { guest.buzz(view!!.turn, reaction) }
        fun answer(right: Boolean) = guest.answer(view!!.turn, Reply.Pick(option(right)))
    }

    fun option(right: Boolean): Int = hostView!!.options.indexOfFirst { (it == "right") == right }

    fun run(ms: Long) {
        val end = clock + ms
        var tick = clock
        while (true) {
            val next = events.peek()
            if (next != null && next.at <= minOf(tick, end)) {
                events.poll()
                clock = maxOf(clock, next.at)
                next.run()
            } else if (tick <= end) {
                clock = maxOf(clock, tick)
                host.tick()
                tick += 50
            } else break
        }
        clock = end
    }

    fun start(count: Int = 5, limitMs: Long? = 20_000) = assertTrue(host.start(pool, count, limitMs))

    companion object {
        val pool = List(300) { Question("%010x".format(it), Category.entries[it % 10], null, Level.entries[it % 3], "Question $it?", "right", listOf("a", "b", "c")) }
    }
}

class BuzzerTest {
    private fun Room.winner() = hostView!!.name(hostView!!.holder)

    @Test fun `everyone gets the same question at once`() {
        val room = Room()
        val phones = listOf("Ann", "Bob", "Cat").map { room.Phone(it.lowercase(), it).join() }
        room.run(500)
        assertEquals(listOf("Hetty", "Ann", "Bob", "Cat"), room.hostView!!.seats.map { it.name })
        room.start()
        room.run(100)
        for (phone in phones) {
            assertEquals(room.hostView, phone.view!!.copy(you = "host"))
            assertEquals(Stage.OPEN, phone.view!!.stage)
            assertEquals(4, phone.view!!.options.size)
            assertNull("the answer isn't given away", phone.view!!.right)
        }
    }

    @Test fun `the quicker player wins, even over a slower connection`() {
        val room = Room()
        val near = room.Phone("near", "Near") { 10 }.join()
        val far = room.Phone("far", "Far") { 400 }.join()
        room.run(5_000)
        room.start()
        room.run(1_000)
        // Far saw the question 390 ms later, and was 100 ms quicker once it was there.
        room.after(900) { far.guest.buzz(far.view!!.turn, 1_510) }
        room.after(610) { near.guest.buzz(near.view!!.turn, 1_600) }
        room.run(650)
        assertEquals("still waiting for Far", Stage.OPEN, room.hostView!!.stage)
        room.run(1_500)
        assertEquals(Stage.HELD, room.hostView!!.stage)
        assertEquals("Far", room.winner())
    }

    @Test fun `with quick connections nobody waits long`() {
        val room = Room()
        val ann = room.Phone("ann", "Ann").join()
        room.Phone("bob", "Bob").join()
        room.run(5_000)
        room.start()
        room.run(1_000)
        ann.buzz(900)
        room.run(200)
        assertEquals("Ann", room.winner())
    }

    @Test fun `everyone hears how close it was`() {
        val room = Room()
        val ann = room.Phone("ann", "Ann").join()
        val bob = room.Phone("bob", "Bob").join()
        room.run(5_000)
        room.start()
        room.run(1_000)
        ann.buzz(700)
        room.run(20)
        room.host.buzz(room.hostView!!.turn, 780)
        room.run(200)
        assertEquals("Ann", room.winner())
        // Bob was on his way too, but it had been decided by the time it arrived.
        bob.buzz(1_150)
        room.run(100)
        assertEquals(mapOf("host" to 80L, "bob" to 450L), bob.view!!.behind)
        ann.answer(right = false)
        room.run(100)
        assertEquals(emptyMap<String, Long>(), bob.view!!.behind)
    }

    @Test fun `the host has no head start`() {
        val room = Room()
        val ann = room.Phone("ann", "Ann") { 80 }.join()
        room.run(5_000)
        room.start()
        room.run(1_000)
        room.host.buzz(room.hostView!!.turn, 700)
        ann.buzz(650)
        room.run(400)
        assertEquals("Ann", room.winner())
    }

    @Test fun `a wrong answer opens it to the others, and a right one scores`() {
        val room = Room()
        val ann = room.Phone("ann", "Ann").join()
        val bob = room.Phone("bob", "Bob").join()
        room.run(3_000)
        room.start()
        room.run(500)
        ann.buzz(400)
        room.run(300)
        val late = bob.view!!.turn
        bob.answer(right = true)
        room.run(100)
        assertEquals("only the one who buzzed can answer", Stage.HELD, room.hostView!!.stage)
        ann.answer(right = false)
        room.run(100)
        assertEquals(Stage.OPEN, bob.view!!.stage)
        assertEquals(1, bob.view!!.turn.go)
        ann.buzz(10)
        bob.guest.buzz(late.copy(go = 0), 5)
        room.run(500)
        assertEquals("Ann is out, and an old buzz doesn't count", Stage.OPEN, room.hostView!!.stage)
        bob.buzz(200)
        room.run(500)
        assertEquals("Bob", room.winner())
        bob.answer(right = true)
        room.run(100)
        val shown = ann.view!!
        assertEquals(Stage.SHOWN, shown.stage)
        assertEquals("right", shown.options[shown.right!!])
        assertEquals(bob.key, shown.winner)
        assertEquals(mapOf("Hetty" to 0, "Ann" to 0, "Bob" to 1), shown.seats.associate { it.name to it.score })
    }

    @Test fun `buzzing without answering puts you out after five seconds`() {
        val room = Room()
        val ann = room.Phone("ann", "Ann").join()
        room.run(3_000)
        room.start(limitMs = null)
        room.run(500)
        ann.buzz(400)
        room.run(4_800)
        assertEquals(Stage.HELD, room.hostView!!.stage)
        room.run(1_000)
        assertEquals(Stage.OPEN, room.hostView!!.stage)
        assertEquals(setOf(ann.key), room.hostView!!.picks.keys)
    }

    @Test fun `a buzz at the last moment counts over a slow connection`() {
        val room = Room()
        val ann = room.Phone("ann", "Ann") { 300 }.join()
        room.run(5_000)
        room.start(limitMs = 10_000)
        room.run(400)
        room.after(9_850) { ann.guest.buzz(ann.view!!.turn, 9_950) }
        room.run(11_000)
        assertEquals("Ann", room.winner())
    }

    @Test fun `when nobody buzzes the time runs out, and passing ends it sooner`() {
        val room = Room()
        val ann = room.Phone("ann", "Ann").join()
        room.run(3_000)
        room.start(limitMs = 10_000)
        room.run(9_900)
        assertEquals(Stage.OPEN, ann.view!!.stage)
        room.run(600)
        assertEquals(Stage.SHOWN, ann.view!!.stage)
        assertNull(ann.view!!.winner)
        room.host.next()
        room.run(200)
        ann.guest.pass(ann.view!!.turn)
        room.host.pass(room.hostView!!.turn)
        room.run(100)
        assertEquals(Stage.SHOWN, ann.view!!.stage)
    }

    @Test fun `a phone that drops out comes back to its score`() {
        val room = Room()
        val ann = room.Phone("ann", "Ann").join()
        val bob = room.Phone("bob", "Bob").join()
        room.run(3_000)
        room.start()
        room.run(300)
        ann.buzz(200); room.run(300); ann.answer(right = true); room.run(100)
        room.host.next(); room.run(200)
        ann.buzz(200); room.run(300)
        assertEquals("Ann", room.winner())
        ann.vanish()
        room.run(8_000)
        assertFalse(bob.view!!.seats.first { it.name == "Ann" }.here)
        assertEquals("the question goes on without her", Stage.OPEN, bob.view!!.stage)
        ann.join()
        room.run(200)
        assertEquals(1, ann.view!!.seats.first { it.key == ann.key }.score)
        assertTrue(bob.view!!.seats.first { it.name == "Ann" }.here)
        // And again after her phone restarts, when only her name is the same.
        ann.vanish()
        room.run(8_000)
        val again = room.Phone("new-id", "ann").join()
        room.run(200)
        assertEquals(1, again.view!!.seats.first { it.key == again.key }.score)
        assertEquals(3, again.view!!.seats.size)
    }

    @Test fun `nobody gets a question that they've seen`() {
        fun seen(from: Int, to: Int): Seen = (from until to).associate { "%010x".format(it) to 60_000_000L }
        val room = Room(hostSeen = seen(0, 100))
        val ann = room.Phone("ann", "Ann", seen = seen(100, 200)).join()
        room.run(500)
        val asked = ArrayList<Int>()
        repeat(2) {
            room.start(count = 30)
            repeat(30) {
                room.run(100)
                asked += ann.view!!.id.toInt(16)
                room.host.pass(room.hostView!!.turn); ann.guest.pass(ann.view!!.turn)
                room.run(100)
                room.host.next()
            }
            room.run(100)
            assertEquals(Stage.OVER, ann.view!!.stage)
        }
        assertEquals(60, asked.toSet().size)
        assertTrue(asked.all { it >= 200 })
    }

    @Test fun `who can join`() {
        val room = Room()
        val seven = List(7) { room.Phone("p$it", "Sam").join() }
        room.run(500)
        assertEquals(8, room.hostView!!.seats.map { it.name }.toSet().size)
        val eighth = room.Phone("late", "Late").join()
        room.run(500)
        assertEquals(Refusal.FULL, eighth.refused)
        room.host.remove(seven[0].key)
        room.run(500)
        assertEquals(Refusal.REMOVED, seven[0].refused)
        seven[0].join()
        room.run(500)
        assertEquals(7, room.hostView!!.seats.size)
        room.host.close()
        room.run(500)
        assertEquals(Refusal.CLOSED, seven[1].refused)
    }

    @Test fun `a game needs two`() {
        val room = Room()
        assertFalse(room.host.start(Room.pool, 5, null))
        room.Phone("ann", "Ann").join()
        room.run(100)
        assertTrue(room.host.canStart)
    }

    /** Hundreds of games of chaos: random buzzes, answers, passes and lost connections. */
    @Test fun `whatever happens, the game ends and every phone agrees`() {
        for (seed in 1..300) {
            val room = Room(seed)
            val random = Random(seed)
            val phones = List(1 + random.nextInt(6)) { n ->
                val slow = random.nextLong(5, 400)
                room.Phone("p$n", "P$n") { random.nextLong(5, slow + 5) }.join()
            }
            room.run(3_000)
            room.start(count = 4, limitMs = if (random.nextBoolean()) 8_000 else null)
            var steps = 0
            while (room.hostView!!.stage != Stage.OVER) {
                assertTrue("seed $seed never ended", steps++ < 3_000)
                room.run(random.nextLong(20, 400))
                val phone = phones.random(random)
                val view = phone.view
                when (random.nextInt(12)) {
                    0, 1, 2 -> if (view != null) phone.guest.buzz(view.turn, random.nextLong(0, 2_000))
                    3, 4 -> if (view != null) phone.guest.answer(view.turn, Reply.Pick(random.nextInt(4)))
                    5 -> if (view != null) phone.guest.pass(view.turn)
                    6 -> room.host.buzz(room.hostView!!.turn, random.nextLong(0, 2_000))
                    7 -> room.host.answer(room.hostView!!.turn, Reply.Pick(random.nextInt(4)))
                    8 -> room.host.pass(room.hostView!!.turn)
                    9, 10 -> room.host.next()
                    else -> if (phone.guest.connected) { if (random.nextInt(4) == 0) phone.vanish() } else phone.join()
                }
            }
            for (phone in phones) if (!phone.guest.connected) phone.join()
            room.run(9_000)
            val scores = room.hostView!!.seats.sumOf { it.score }
            assertTrue("seed $seed", scores <= 4)
            for (phone in phones) assertEquals("seed $seed", room.hostView, phone.view!!.copy(you = "host"))
        }
    }

    @Test fun `messages survive the trip, and rubbish doesn't get in`() {
        val seen = mapOf("00000000ff" to 60_000L, "ffffffffff" to 1_798_000_000_000L / 60_000 * 60_000)
        val view = View(
            47, "me", "host", listOf(Seat("me", "Zoë", 3, true), Seat("host", "Hetty", 0, false)), Stage.SHOWN, Turn(2, 7, 1), 20,
            20_000, null, 0, null, "00000000ff", Category.FOOD, Level.HARD, "What’s “quid”?", Form.PAIRS, listOf("a", "b", "c", "d"), listOf("e", "f", "g", "h"), "yes", 1900..1960,
            mapOf("me" to Reply.Pick(2), "host" to null, "x" to Reply.Words("a pound"), "y" to Reply.Number(1971), "z" to Reply.Places(listOf(3, 0, 1, 2))), 2, listOf(1, 0, 3, 2), "Money", "me", mapOf("host" to 84L),
        )
        val all = listOf(
            Message.Hello(VERSION, "me", "Zoë", seen), Message.Buzz(Turn(1, 2, 3), 412), Message.Answer(Turn(1, 2, 0), Reply.Places(listOf(2, 0, 3, 1))),
            Message.Pass(Turn(9, 0, 0)), Message.Pong(5), Message.Ping(6), Message.Table(view), Message.No(Refusal.FULL),
        )
        for (message in all) assertEquals(message, Message.read(message.bytes()))
        val random = Random(1)
        repeat(3_000) {
            val bytes = if (it % 2 == 0) random.nextBytes(random.nextInt(60)) else all.random(random).bytes().also { b -> b[random.nextInt(b.size)] = random.nextInt().toByte() }
            try { Message.read(bytes) } catch (_: IOException) { }
        }
    }

    /** The first message is sent the moment the connection opens, and it's the one that matters most. */
    @Test fun `the first message always gets through`() {
        repeat(150) { n ->
            val (guestEnd, hostEnd) = ends()
            val heard = LinkedBlockingQueue<Message>()
            val host = Line(hostEnd, false, { it() }, { }, { _, m -> heard += m }, { }).also { it.start() }
            val guest = Line(guestEnd, true, { it() }, { it.send(Message.Ping(n.toLong())) }, { _, _ -> }, { }).also { it.start() }
            assertEquals(Message.Ping(n.toLong()), heard.poll(5, TimeUnit.SECONDS))
            host.close()
            guest.close()
        }
    }

    @Test fun `two phones agree on keys and talk, and a changed byte ends it`() {
        for (broken in listOf(false, true)) {
            val (guestEnd, hostEnd) = ends()
            val guestOut = object : java.io.FilterOutputStream(guestEnd.output) {
                var count = 0
                override fun write(b: ByteArray, off: Int, len: Int) {
                    // The seventh piece is well after the greeting.
                    if (broken && ++count == 7) b[off + len - 1] = (b[off + len - 1] + 1).toByte()
                    out.write(b, off, len)
                }
            }
            val heard = LinkedBlockingQueue<Any>()
            fun line(streams: Streams, first: Boolean, who: String) =
                Line(streams, first, { it() }, { heard += "$who open" }, { _, m -> heard += m }, { heard += "$who closed" }).also { it.start() }
            val host = line(hostEnd, false, "host")
            val guest = line(Streams(guestEnd.input, guestOut, guestEnd.close), true, "guest")
            val opened = setOf(heard.poll(5, TimeUnit.SECONDS), heard.poll(5, TimeUnit.SECONDS))
            assertEquals(setOf("host open", "guest open"), opened)
            repeat(8) { guest.send(Message.Ping(it.toLong())) }
            val got = List(8) { heard.poll(5, TimeUnit.SECONDS) }
            if (broken) assertTrue("$got", got.any { it == "host closed" || it == "guest closed" }) else {
                assertEquals(List(8) { Message.Ping(it.toLong()) }, got)
                host.send(Message.No(Refusal.CLOSED))
                host.close()
                assertEquals("the last words arrive", Message.No(Refusal.CLOSED), heard.poll(5, TimeUnit.SECONDS))
                assertNotNull(heard.poll(5, TimeUnit.SECONDS))
            }
        }
    }
}
