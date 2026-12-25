package app.quid

import app.quid.core.Echo
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.tanh
import kotlin.random.Random

/** A phone on a table: whatever it says comes back into its microphone, along with a [player]. It runs faster than life. */
internal class Den(seed: Int = 4, private val loud: Float = 0.45f) : Sockets {
    private val random = Random(seed)
    private val out = LinkedBlockingQueue<FloatArray>(6)
    private val room = FloatArray(1_600) { (random.nextFloat() - 0.5f) * 0.5f * exp(-it / 260f) }.also { it[0] = 1f }
    private val past = FloatArray(room.size + LATE + Echo.BLOCK)

    /** How many blocks it has been talking for without a break, and how many it's been quiet for. */
    @Volatile var spoken = 0
    @Volatile var silence = 0
    @Volatile private var going = false
    val on: Boolean get() = going
    @Volatile var opened = 0
    private var saying: FloatArray? = null
    private var at = 0

    /** Asked before every block for something to say. */
    @Volatile var player: (Den) -> FloatArray? = { null }

    override fun open(): Boolean { out.clear(); going = true; opened++; return true }
    override fun close() { going = false }
    override fun speak(block: FloatArray) { while (going && !out.offer(block, 20, TimeUnit.MILLISECONDS)) Unit }

    override fun hear(block: FloatArray): Boolean {
        var got: FloatArray? = null
        while (going && got == null) got = out.poll(20, TimeUnit.MILLISECONDS)
        val sound = got ?: return false
        past.copyInto(past, 0, Echo.BLOCK, past.size)
        for (i in 0 until Echo.BLOCK) {
            val x = i * 1.5f
            val k = x.toInt()
            val s = sound[k] * (1 - (x - k)) + sound[(k + 1).coerceAtMost(sound.lastIndex)] * (x - k)
            // A small speaker, working hard.
            past[past.size - Echo.BLOCK + i] = tanh(s * 1.3f) / 1.3f
        }
        if (sound.any { abs(it) > 0.002f } || saying != null) { silence = 0; if (saying == null) spoken++ } else if (++silence > 40) spoken = 0
        if (saying == null) player(this)?.let { saying = it; at = 0 } ?: run { if (silence > 300) Thread.sleep(1) }
        for (i in 0 until Echo.BLOCK) {
            val here = past.size - Echo.BLOCK + i - LATE
            var s = 0f
            for (k in 0..minOf(room.lastIndex, here)) s += room[k] * past[here - k]
            block[i] = s * loud + (saying?.getOrNull(at + i) ?: 0f) + (random.nextFloat() - 0.5f) * 0.002f
        }
        at += Echo.BLOCK
        if (saying != null && at >= saying!!.size) saying = null
        return true
    }

    private companion object { const val LATE = 2_400 }
}

/** Quid asking questions, and then six players answering in three seconds each. They're computer voices, at 16,000 samples a second. */
internal object Voices {
    private const val QUID = 601813
    private val all by lazy {
        Voices::class.java.getResourceAsStream("/voices.ulaw")!!.readBytes().let { b -> FloatArray(b.size) { i -> ((b[i].toInt() and 0xff) / 127.5f - 1).let { u -> (if (u < 0) -1 else 1) * ((256.0.pow(abs(u).toDouble()) - 1) / 255).toFloat() } } }
    }
    fun player(n: Int, loud: Float) = FloatArray(48_000) { all[QUID + n * 48_000 + it] * loud }

    /** [seconds] of Quid, from somewhere in the middle, at the rate it's played at. */
    fun quid(from: Float, seconds: Float): FloatArray = FloatArray((seconds * Speech.SPOKEN).toInt()) { i ->
        val at = from * Speech.HEARD + i / 1.5f
        val k = at.toInt()
        all[k % QUID] * (1 - (at - k)) + all[(k + 1) % QUID] * (at - k)
    }
}

class BoothTest {
    private fun run(what: suspend () -> Unit) = runBlocking { withTimeout(60_000) { what() } }

    @Test fun `it plays to the end when nobody talks`() = run {
        for (seed in 1..3) {
            val booth = Booth(Den(seed))
            assertFalse(booth.play(Voices.quid(0f, 6f), over = false))
            var cuts = 0
            for (n in 0..7) if (booth.play(Voices.quid(6f + n * 5, 5f), over = true)) cuts++
            assertEquals("stopped for itself", 0, cuts)
            booth.rest()
        }
    }

    @Test fun `it stops for somebody else, and has all of what they said`() = run {
        var heard = 0
        val kept = ArrayList<Float>()
        for (seed in 1..3) {
            val den = Den(seed)
            val booth = Booth(den)
            assertFalse(booth.play(Voices.quid(20f, 6f), over = false))
            for (n in 0..5) {
                val voice = Voices.player(n, listOf(0.25f, 0.4f, 0.6f)[seed - 1])
                var said = false
                // Until the last one has died away.
                delay(300)
                var part = 0f
                den.player = { d -> if (!said && d.spoken > 70) { said = true; voice } else null }
                if (!booth.play(Voices.quid(n * 4f, 9f), over = true) { part = it }) continue
                assertTrue("$part", part in 0.08f..0.6f)
                var got = FloatArray(0)
                booth.listen { got += it; got.size < 4 * Speech.HEARD }
                val all = voice.fold(0f) { s, x -> s + x * x }
                // Now and then somebody's only noticed as they finish, which is as good as not being heard at all.
                kept += got.fold(0f) { s, x -> s + x * x } / all
                if (kept.last() > 0.7f) heard++
            }
            booth.rest()
        }
        println("heard $heard of 18, $kept")
        // It varies from 14 to 16 with how busy the computer is.
        assertTrue("only $heard of 18, $kept", heard >= 12)
    }

    @Test fun `the microphone goes off when nobody's using it`() = run {
        val den = Den()
        val booth = Booth(den)
        booth.play(Voices.quid(0f, 2f), over = true)
        assertEquals(1, den.opened)
        Thread.sleep(3_500)
        assertFalse(den.on)
        booth.play(Voices.quid(0f, 2f), over = true)
        assertEquals(2, den.opened)
        booth.rest()
        assertFalse(den.on)
    }
}
