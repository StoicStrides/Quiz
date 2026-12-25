package app.quid

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

/** Nobody can listen to these in a test, but they can be checked for clipping, clicks and silence. They're written to build/sounds, for listening to. */
class SoundsTest {
    private fun save(name: String, wave: FloatArray, rate: Int) {
        val out = ByteBuffer.allocate(44 + wave.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray()).putInt(36 + wave.size * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(wave.size * 2)
        for (x in wave) out.putShort((x.coerceIn(-1f, 1f) * 32767).toInt().toShort())
        File("build/sounds").apply { mkdirs() }.resolve("$name.wav").writeBytes(out.array())
    }

    @Test fun `every sound is clean`() {
        val all = mapOf<String, () -> FloatArray>(
            "coins" to { Sounds.coins(12) }, "clink" to { Sounds.clink() }, "right1" to { Sounds.right(1) }, "right3" to { Sounds.right(3) }, "right8" to { Sounds.right(8) }, "wrong" to Sounds::wrong, "pass" to Sounds::pass, "sweep" to { Sounds.whoosh() },
            "drumroll" to { Sounds.drumroll() }, "applause" to { Sounds.applause() }, "fanfare" to Sounds::fanfare, "begin" to Sounds::begin, "arrive" to Sounds::arrive, "leave" to Sounds::leave, "beaten" to Sounds::beaten, "tick" to { Sounds.tick(1f) },
            "dial" to Sounds::dial, "clunk" to Sounds::clunk, "unlock" to Sounds::unlock, "fake" to Sounds::fake, "key0" to { Sounds.key(0) }, "key3" to { Sounds.key(3) },
        )
        for ((name, make) in all) {
            val wave = make()
            save(name, wave, Sounds.RATE)
            val loudest = wave.maxOf(::abs)
            assertTrue("$name peaks at $loudest", loudest in 0.05f..0.985f)
            assertTrue("$name ends with a click", wave.takeLast(3).all { abs(it) < 0.02f })
            assertTrue("$name isn't centred", abs(wave.average()) < 0.02)
            val clipped = wave.count { abs(it) > 0.95f }
            assertTrue("$name is squashed", clipped < wave.size / 200 + 20)
        }
    }

    @Test fun `the tune gets quicker, busier and never too loud`() {
        fun play(hurry: Float) = Music.Band(4).let { band -> List(128) { band.next(hurry) }.let { parts -> FloatArray(parts.sumOf { it.size }).also { out -> var at = 0; for (p in parts) { p.copyInto(out, at); at += p.size } } } }
        val calm = play(0.1f)
        val rushed = play(1f)
        save("tune-calm", calm, 24_000); save("tune-rushed", rushed, 24_000)
        assertTrue(rushed.size < calm.size * 0.75f)
        for (wave in listOf(calm, rushed)) { val top = wave.maxOf(::abs); assertTrue("$top", top in 0.15f..0.95f) }
        fun loud(w: FloatArray) = sqrt(w.fold(0f) { s, x -> s + x * x } / w.size)
        assertTrue("${loud(calm)} ${loud(rushed)}", loud(rushed) > loud(calm))
        // It changes as it goes along, rather than going round and round.
        val band = Music.Band(9)
        val bars = List(8) { List(16) { band.next(0.5f) }.flatMap { it.asList() }.hashCode() }
        assertTrue(bars.toSet().size == 8)
    }
}
