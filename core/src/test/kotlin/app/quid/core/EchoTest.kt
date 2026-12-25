package app.quid.core

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

class EchoTest {
    /** A phone in a room: whatever comes out of the speaker comes back into the microphone, late, bent and with an echo. */
    private class Den(private val room: FloatArray, private val lateBy: Int, private val gain: Float, private val bend: Float) {
        private val past = FloatArray(room.size + lateBy + Echo.BLOCK)
        fun back(out: FloatArray): FloatArray {
            past.copyInto(past, 0, Echo.BLOCK, past.size)
            for (i in 0 until Echo.BLOCK) { val x = out[i]; past[past.size - Echo.BLOCK + i] = if (bend == 0f) x else tanh(x * bend + 0.12f * x * x * bend * bend) / bend }
            return FloatArray(Echo.BLOCK) { i ->
                val at = past.size - Echo.BLOCK + i - lateBy
                var s = 0f
                for (k in room.indices) if (at - k >= 0) s += room[k] * past[at - k]
                s * gain
            }
        }
    }

    private fun rms(x: FloatArray) = sqrt(x.fold(0f) { s, v -> s + v * v } / x.size)

    /** Something like speech: a buzz that changes, with gaps. */
    private fun chatter(seconds: Int, seed: Int): FloatArray {
        val r = Random(seed)
        val out = FloatArray(seconds * Echo.RATE)
        var at = 0
        var turn = 0.0
        while (at < out.size) {
            val long = r.nextInt(1_600, 5_000)
            val pitch = r.nextDouble(110.0, 240.0)
            val shape = List(12) { r.nextFloat() / (it + 1) }
            for (i in 0 until minOf(long, out.size - at)) {
                turn += 2 * Math.PI * pitch / Echo.RATE
                var s = (r.nextFloat() - 0.5f) * 0.1f
                for ((h, a) in shape.withIndex()) s += a * sin(turn * (h * 2 + 1)).toFloat()
                out[at + i] = s * 0.12f * sin(Math.PI * i / long).toFloat()
            }
            at += long + if (r.nextInt(4) == 0) r.nextInt(2_000, 6_000) else r.nextInt(200, 900)
        }
        return out
    }

    @Test fun `it takes its own voice out of what it hears`() {
        val out = chatter(12, 1)
        val r = Random(2)
        val room = FloatArray(1_200) { (r.nextFloat() - 0.5f) * Math.exp(-it / 220.0).toFloat() }.also { it[0] = 1f }
        val den = Den(room, 2_000, 0.5f, 0f)
        val echo = Echo()
        var heard = 0.0
        var kept = 0.0
        for (b in 0 until out.size / Echo.BLOCK) {
            val now = out.copyOfRange(b * Echo.BLOCK, (b + 1) * Echo.BLOCK)
            val mic = den.back(now)
            for (i in mic.indices) mic[i] += (r.nextFloat() - 0.5f) * 0.001f
            val clean = echo.clean(mic, now)
            if (b * Echo.BLOCK > out.size / 2) { heard += rms(mic) * rms(mic); kept += rms(clean) * rms(clean) }
        }
        assertTrue("late by ${echo.delay}", echo.delay in 1_700..2_500)
        val less = 10 * log10(heard / kept)
        println("the echo is $less dB quieter")
        assertTrue("only $less dB", less > 15)
    }

    // --- With recordings, for choosing the settings. See voice/README.md. ---

    private val folder = System.getProperty("quid.echo").orEmpty()
    private fun read(name: String): FloatArray = File(folder, "$name.f32").readBytes().let { b -> FloatArray(b.size / 4).also { ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it) } }
    private fun write(name: String, x: FloatArray) = File(folder, "$name.f32").writeBytes(ByteBuffer.allocate(x.size * 4).order(ByteOrder.LITTLE_ENDIAN).also { it.asFloatBuffer().put(x) }.array())

    @Test fun `players are heard over it, and it doesn't hear itself`() {
        assumeTrue(folder.isNotEmpty())
        val quid = read("quid")
        val babble = read("babble")
        val near = File(folder, "near.txt").readLines()
        val r = Random(9)
        var self = 0
        var minutes = 0f
        val report = StringBuilder()
        for (level in listOf(-18, -12, -6, 0)) {
            var found = 0; var slow = 0.0; var early = 0; var all = 0; var less = 0.0; var blocks = 0
            for (n in near.indices step 2) {
                val room = r.nextInt(6)
                val den = Den(read("room$room"), r.nextInt(800, 4_500), 0.5f, listOf(0.7f, 1.2f, 1.8f).random(r))
                val echo = Echo()
                val voice = read("near$n")
                // It has always been talking for a while by the time anyone answers.
                val starts = (r.nextDouble(5.0, 9.0) * Echo.RATE).toInt()
                val from = r.nextInt(quid.size - 16 * Echo.RATE)
                val loud = 0.045f * Math.pow(10.0, level / 20.0).toFloat()
                val hall = r.nextInt(babble.size - 16 * Echo.RATE)
                var cut = -1
                val kept = ArrayList<FloatArray>()
                for (b in 0 until (starts + voice.size) / Echo.BLOCK + 40) {
                    val at = b * Echo.BLOCK
                    val now = FloatArray(Echo.BLOCK) { i -> if (cut < 0) quid[from + at + i] else 0f }
                    val mic = den.back(now)
                    for (i in mic.indices) mic[i] += (voice.getOrElse(at + i - starts) { 0f }) * loud + babble[hall + at + i] * 0.001f
                    val clean = echo.clean(mic, now)
                    kept += clean
                    if (b * Echo.BLOCK in 4 * Echo.RATE until starts) { less += 10 * log10((rms(mic) + 1e-6) / (rms(clean) + 1e-6)) * 2; blocks++ }
                    if (cut < 0 && b > 190 && echo.talkedOver) { cut = b; if (at < starts) { early++; break } }
                }
                minutes += minOf(starts, if (cut >= 0) cut * Echo.BLOCK else starts) / 960_000f
                all++
                if (cut * Echo.BLOCK >= starts) {
                    found++; slow += (cut * Echo.BLOCK - starts) / 16.0
                    val a = maxOf(0, starts / Echo.BLOCK - 20)
                    write("out_${level}_$n", kept.subList(a, kept.size).flatMap { it.asList() }.toFloatArray())
                } else File(folder, "out_${level}_$n.f32").delete()
            }
            self += early
            report.append("player at $level dB: heard $found of ${all - early}, after ${(slow / maxOf(1, found)).toInt()} ms; it heard itself $early times; echo down ${(less / maxOf(1, blocks)).toInt()} dB\n")
        }
        println("$report$self times in $minutes minutes")
    }
}
