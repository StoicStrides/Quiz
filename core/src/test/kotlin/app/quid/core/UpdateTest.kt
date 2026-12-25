package app.quid.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.random.Random

class UpdateTest {
    @get:Rule val folder = TemporaryFolder()
    private val jobs = ArrayDeque<() -> Unit>()
    private var clock = 0L

    private inner class Phone(override val build: Int, val app: File, val who: String) : Shop {
        override val version = "0.1.$build"
        override val dir: File = folder.newFolder()
        var wrong: String? = null
        var exchange = Exchange()
        var received = 0L
        override fun file() = app
        override fun check(file: File, build: Int) = wrong
        var updater = Updater(this, { jobs += it }, { clock }, { exchange = it })
        fun restart() { updater = Updater(this, { jobs += it }, { clock }, { exchange = it }) }
    }

    /** Both ends of a connection. [spoil] can change or drop what's sent. */
    private inner class Link(val a: Phone, val b: Phone, val spoil: (ByteArray) -> ByteArray? = { it }) {
        var on = true
        val toB: Courier = object : Courier { override fun news(bytes: ByteArray) { jobs += { if (on) spoil(bytes)?.let { b.received += it.size; b.updater.hear(toA, it) } } } }
        val toA: Courier = object : Courier { override fun news(bytes: ByteArray) { jobs += { if (on) spoil(bytes)?.let { a.received += it.size; a.updater.hear(toB, it) } } } }
        init { a.updater.open(toB, a.who); b.updater.open(toA, b.who) }
        fun cut() { on = false; a.updater.lost(toB); b.updater.lost(toA) }
    }

    private fun settle(most: Int = Int.MAX_VALUE) { var n = 0; while (jobs.isNotEmpty() && n++ < most) jobs.removeFirst()() }

    private val voice = Random(1).nextBytes(6_000_000)
    private fun app(name: String, code: ByteArray) = folder.newFile(name).apply { writeBytes(code + voice + code.reversedArray()) }
    private val old by lazy { app("old.apk", Random(2).nextBytes(300_000)) }
    // Some of it is the same, some is new, and everything after it has moved along.
    private val new by lazy { app("new.apk", Random(2).nextBytes(200_000) + Random(3).nextBytes(170_000)) }

    @Test fun `the phone that's behind can get it, and only the pieces it hasn't got`() {
        for (host in listOf(true, false)) {
            val ann = Phone(31, old, "Ann")
            val bob = Phone(40, new, "Bob")
            if (host) Link(ann, bob) else Link(bob, ann)
            settle()
            assertEquals(Exchange(Update(40, "0.1.40", "Bob", Update.Stage.OFFERED)), ann.exchange)
            assertEquals(Exchange(null, setOf("Ann")), bob.exchange)
            assertTrue("nothing's sent until somebody says so", ann.received < 200)
            ann.updater.get()
            settle()
            assertEquals(Update.Stage.READY, ann.exchange.update!!.stage)
            assertArrayEquals(new.readBytes(), ann.exchange.update!!.file!!.readBytes())
            assertTrue("${ann.received}", ann.received < 900_000)
        }
    }

    @Test fun `phones with the same version have nothing to say`() {
        val ann = Phone(31, old, "Ann")
        val bob = Phone(31, old, "Bob")
        Link(ann, bob)
        settle()
        assertEquals(Exchange(), ann.exchange)
        ann.updater.get()
        settle()
        assertEquals(Exchange(), ann.exchange)
    }

    @Test fun `it carries on where it left off, with the same phone or another`() {
        val ann = Phone(31, old, "Ann")
        val bob = Phone(40, new, "Bob")
        val link = Link(ann, bob)
        settle()
        ann.updater.get()
        settle(24)
        val before = ann.exchange.update!!
        assertTrue("$before", before.stage == Update.Stage.GETTING && before.got > 0 && before.got < before.needed)
        link.cut()
        settle()
        assertEquals(Update.Stage.WAITING, ann.exchange.update!!.stage)
        // Quid was even closed in between.
        ann.restart()
        settle()
        assertNull(ann.exchange.update)
        ann.received = 0
        Link(ann, Phone(40, new, "Cat"))
        settle()
        ann.updater.get()
        settle()
        assertEquals(Update.Stage.READY, ann.exchange.update!!.stage)
        assertArrayEquals(new.readBytes(), ann.exchange.update!!.file!!.readBytes())
        assertTrue("${ann.received} ${before.needed}", ann.received < before.needed - before.got / 2 + 20_000)

        // It's still there next time, until it's installed.
        ann.restart()
        settle()
        assertEquals(Update.Stage.READY, ann.exchange.update!!.stage)
        val later = object : Shop by ann { override val build = 40 }
        var said: Exchange? = null
        Updater(later, { it() }, { 0 }, { said = it })
        assertNull(said!!.update)
        assertEquals(0, ann.dir.listFiles()!!.size)
    }

    @Test fun `lost and spoilt pieces are asked for again`() {
        val ann = Phone(31, old, "Ann")
        val bob = Phone(40, new, "Bob")
        val luck = Random(5)
        var spoilt = 0
        Link(ann, bob) { m -> if (m.size > 5_000 && m[0].toInt() == 5 && spoilt < 6 && luck.nextInt(2) == 0) { spoilt++; if (spoilt % 2 == 0) null else m.copyOf().also { it[m.size / 2] = (it[m.size / 2] + 1).toByte() } } else m }
        settle()
        ann.updater.get()
        repeat(12) { settle(); clock += 30_000; ann.updater.tick() }
        assertTrue("$spoilt", spoilt >= 4)
        assertArrayEquals(new.readBytes(), ann.exchange.update!!.file!!.readBytes())
    }

    @Test fun `anything that isn't really Quid is thrown away`() {
        val ann = Phone(31, old, "Ann").apply { wrong = "It’s signed with a different key." }
        Link(ann, Phone(40, new, "Mallory"))
        settle()
        ann.updater.get()
        settle()
        assertEquals(Update.Stage.FAILED, ann.exchange.update!!.stage)
        assertEquals("It’s signed with a different key.", ann.exchange.update!!.problem)
        assertEquals(0, ann.dir.listFiles()!!.size)
        // Nonsense does nothing.
        val luck = Random(9)
        repeat(3_000) { ann.updater.hear({ }, luck.nextBytes(luck.nextInt(80)).also { b -> if (b.isNotEmpty()) b[0] = (it % 7).toByte() }) }
        settle()
        assertFalse(ann.exchange.update!!.stage == Update.Stage.READY)
    }

    @Test fun `phones that can't play together still get to talk about it`() {
        val sent = ArrayList<Message>()
        var closed = false
        val wire = object : Wire { override fun send(message: Message) { sent += message }; override fun close() { closed = true } }
        Host(47, "h", "Hetty", emptyMap(), { 0 }) { }.hear(wire, Message.Hello(VERSION + 1, "", "", emptyMap()))
        assertEquals(listOf(Message.No(Refusal.DIFFERENT_VERSION)), sent)
        assertFalse("the host hung up", closed)
        var why: Refusal? = null
        val guest = Guest("a", "Ann", { emptyMap() }, { }, { why = it })
        guest.open(wire)
        guest.hear(wire, Message.No(Refusal.DIFFERENT_VERSION))
        assertEquals(Refusal.DIFFERENT_VERSION, why)
        assertFalse("the guest hung up", closed)
        assertFalse(guest.connected)
    }

    /** With two real builds: -Pquid.apks=old.apk:new.apk */
    @Test fun `how much a real update sends`() {
        val apks = System.getProperty("quid.apks").orEmpty().split(':').map(::File)
        assumeTrue(apks.size == 2)
        val ann = Phone(31, apks[0], "Ann")
        Link(ann, Phone(40, apks[1], "Bob"))
        settle()
        ann.updater.get()
        val from = System.nanoTime()
        settle()
        println("${ann.received / 1e6} MB sent of ${apks[1].length() / 1e6}, in ${(System.nanoTime() - from) / 1e9} s here")
        assertEquals(Update.Stage.READY, ann.exchange.update!!.stage)
    }
}
