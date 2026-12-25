package app.quid

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Every sound in Quid, worked out here from sums rather than kept as recordings, so they're nobody else's. Each function gives
 * one sound at [RATE] samples a second.
 */
object Sounds {
    const val RATE = 44_100

    class Tape(seconds: Float) {
        val wave = FloatArray((seconds * RATE).toInt())
        inline fun add(at: Float, seconds: Float, sound: (Float) -> Float) {
            val from = (at * RATE).toInt()
            val n = min((seconds * RATE).toInt(), wave.size - from)
            for (i in 0 until n) wave[from + i] += sound(i / RATE.toFloat())
        }

        /** Rounds off whatever's too loud, and never ends with a click. */
        fun done(loud: Float = 1f): FloatArray {
            val fade = min(wave.size, RATE / 100)
            for (i in wave.indices) {
                val x = wave[i] * loud
                wave[i] = (if (abs(x) < 0.6f) x else (if (x > 0) 1 else -1) * (0.6f + 0.38f * (1 - exp(-(abs(x) - 0.6f) / 0.38f)))) * min(1f, (wave.size - i) / fade.toFloat())
            }
            return wave
        }
    }

    private fun turn(pitch: Float, t: Float) = sin(2 * PI * (pitch.toDouble() * t % 1.0)).toFloat()
    private fun note(semitones: Int, from: Float = 523.25f) = from * 2f.pow(semitones / 12f)
    /** From nothing to full in [up] seconds, then dying away by half every [half]. */
    private fun ring(t: Float, up: Float, half: Float) = min(1f, t / up) * 0.5f.pow(t / half)

    /** A struck coin: a few high notes that don't quite belong together. [size] is bigger for a bigger coin. */
    private fun Tape.clink(at: Float, loud: Float, size: Float = 1f) = add(at, 0.5f) { t ->
        loud * (turn(3_520f / size, t) * ring(t, 0.0006f, 0.045f) * 0.5f + turn(5_870f / size, t) * ring(t, 0.0005f, 0.035f) * 0.4f + turn(8_310f / size, t) * ring(t, 0.0004f, 0.018f) * 0.3f + turn(2_140f / size, t) * ring(t, 0.001f, 0.02f) * 0.25f)
    }

    /** A soft mallet on wood. */
    private fun Tape.mallet(at: Float, pitch: Float, loud: Float, half: Float = 0.09f) = add(at, half * 8) { t ->
        loud * (turn(pitch, t) * ring(t, 0.002f, half) + 0.28f * turn(pitch * 3.93f, t) * ring(t, 0.001f, half * 0.22f) + 0.08f * turn(pitch * 9.6f, t) * ring(t, 0.0008f, half * 0.08f))
    }

    private fun Tape.bell(at: Float, pitch: Float, loud: Float, half: Float = 0.28f) = add(at, half * 6) { t ->
        loud * (sin(2 * PI * (pitch.toDouble() * t % 1.0) + 1.6 * ring(t, 0.001f, half * 0.4f) * turn(pitch * 3.5f, t)).toFloat() * ring(t, 0.002f, half))
    }

    /** A small brass band. */
    private fun Tape.brass(at: Float, seconds: Float, pitch: Float, loud: Float) = add(at, seconds + 0.12f) { t ->
        val shape = min(1f, t / 0.03f) * if (t < seconds) 1f - 0.18f * min(1f, t / 0.2f) else ((seconds + 0.12f - t) / 0.12f).coerceAtLeast(0f)
        var s = 0f
        val bright = 3f + 5f * min(1f, t / 0.06f)
        for (h in 1..9) for (off in 0..1) s += turn(pitch * h * (1f + off * 0.0035f), t) / h * (bright / h).coerceAtMost(1f)
        loud * 0.3f * s * shape
    }

    /** Hiss with the bass taken out, or most of the treble. Between them they make breath, brushes, drums and hands. */
    private class Hiss(seed: Int, private val low: Float, private val high: Float) {
        private val r = Random(seed)
        private var a = 0f
        private var b = 0f
        fun next(shift: Float = 1f): Float {
            val x = r.nextFloat() * 2 - 1
            a += (x - a) * (high * shift).coerceAtMost(0.99f)
            b += (a - b) * (low * shift).coerceAtMost(0.99f)
            return a - b
        }
    }

    private fun Tape.drum(at: Float, loud: Float, hiss: Hiss) = add(at, 0.11f) { t -> loud * (hiss.next() * 1.5f * ring(t, 0.001f, 0.022f) + 0.6f * turn(188f - 260f * t, t) * ring(t, 0.001f, 0.026f)) }

    private fun Tape.crash(at: Float, loud: Float, half: Float = 0.3f) { val h = Hiss(8, 0.35f, 0.95f); add(at, half * 5) { t -> loud * h.next() * ring(t, 0.002f, half) } }

    // --- The sounds ---

    fun coins(many: Int): FloatArray = Tape(1.5f).apply {
        val r = Random(many)
        for (k in 0 until many.coerceAtMost(26)) clink(0.05f + r.nextFloat() * r.nextFloat() * 0.85f, 0.08f + 0.13f * r.nextFloat(), 0.8f + 0.5f * r.nextFloat())
    }.done()

    fun clink(size: Float = 1f): FloatArray = Tape(0.45f).apply { clink(0f, 0.42f, size) }.done()

    /** Higher for every one in a row, up to eight. */
    fun right(streak: Int): FloatArray = Tape(1.1f).apply {
        val up = listOf(0, 2, 4, 5, 7, 9, 11, 12)[(streak - 1).coerceIn(0, 7)]
        mallet(0f, note(up - 5), 0.26f); mallet(0.085f, note(up), 0.28f); bell(0.17f, note(up + 7), 0.17f)
        if (streak >= 3) { bell(0.25f, note(up + 12), 0.13f); clink(0.3f, 0.12f) }
        if (streak >= 5) for (k in 0..3) bell(0.32f + k * 0.055f, note(up + listOf(12, 16, 19, 24)[k]), 0.08f, 0.14f)
    }.done()

    /** Two sad notes, the second one sliding away. */
    fun wrong(): FloatArray = Tape(0.85f).apply {
        for ((at, from, to, long) in listOf(listOf(0f, 233f, 226f, 0.2f), listOf(0.23f, 196f, 158f, 0.45f))) {
            var phase = 0f
            add(at, long + 0.1f) { t ->
                phase += (from + (to - from) * (t / long).coerceAtMost(1f)) * (1 + 0.012f * turn(6f, t)) / RATE
                val s = (1..6).sumOf { h -> sin(2 * PI * (phase * h % 1f)) / h * (3.2 / h).coerceAtMost(1.0) }.toFloat()
                0.12f * s * min(1f, t / 0.02f) * if (t < long) 1f else 1 - (t - long) / 0.1f
            }
        }
    }.done()

    fun pass(): FloatArray = whoosh(0.32f, down = true)

    /** Something going by. */
    fun whoosh(seconds: Float = 0.36f, down: Boolean = false, loud: Float = 0.3f): FloatArray = Tape(seconds).apply {
        val h = Hiss(3, 0.05f, 0.16f)
        add(0f, seconds) { t -> val p = t / seconds; loud * h.next(if (down) 2.6f - 2f * p else 0.6f + 2.2f * p) * sin(PI * p).toFloat().pow(1.5f) * 2f }
    }.done()

    /** Quicker and louder, up to a crash. */
    fun drumroll(seconds: Float = 1.7f): FloatArray = Tape(seconds + 1.5f).apply {
        val h = Hiss(5, 0.08f, 0.6f)
        val r = Random(5)
        var at = 0f
        while (at < seconds) { val p = at / seconds; drum(at + r.nextFloat() * 0.004f, 0.07f + 0.22f * p * p, h); at += 0.052f - 0.014f * p }
        crash(seconds, 0.3f); drum(seconds, 0.5f, h); add(seconds, 0.4f) { t -> 0.5f * turn(72f - 40f * t, t) * ring(t, 0.002f, 0.07f) }
    }.done()

    /** A room full of people, or a few of them. */
    fun applause(seconds: Float = 2.8f, people: Int = 26): FloatArray = Tape(seconds).apply {
        val r = Random(people)
        repeat(people) { who ->
            val h = Hiss(100 + who, 0.05f + 0.09f * r.nextFloat(), 0.25f + 0.35f * r.nextFloat())
            val gap = 0.17f + 0.09f * r.nextFloat()
            val loud = 0.10f + 0.16f * r.nextFloat()
            val stop = seconds * (0.62f + 0.33f * r.nextFloat())
            var at = r.nextFloat() * 0.3f
            while (at < stop) { val fade = min(1f, (stop - at) / (seconds * 0.35f)); add(at, 0.05f) { t -> loud * fade * h.next() * 2f * ring(t, 0.0008f, 0.007f) }; at += gap * (0.92f + 0.16f * r.nextFloat()) }
        }
    }.done(0.8f)

    /** For the winner. */
    fun fanfare(): FloatArray = Tape(3.1f).apply {
        val g = 392f
        for ((at, long, chord) in listOf(Triple(0f, 0.11f, listOf(0, 4, 7)), Triple(0.16f, 0.11f, listOf(0, 4, 7)), Triple(0.32f, 0.11f, listOf(0, 4, 7)), Triple(0.48f, 0.34f, listOf(5, 9, 12)), Triple(0.92f, 0.2f, listOf(2, 7, 11)), Triple(1.2f, 1.1f, listOf(5, 9, 12, 17))))
            for (n in chord) brass(at, long, note(n, g / 2), 0.13f)
        for (at in listOf(0f, 0.48f, 1.2f)) add(at, 0.5f) { t -> 0.32f * turn(92f - 50f * t, t) * ring(t, 0.003f, 0.09f) }
        crash(1.2f, 0.13f, 0.4f)
        val r = Random(2)
        for (k in 0..11) clink(1.35f + r.nextFloat() * 1.0f, 0.07f, 0.8f + r.nextFloat() * 0.4f)
    }.done()

    fun begin(): FloatArray = Tape(1.2f).apply { for ((k, n) in listOf(0, 4, 7, 12).withIndex()) mallet(k * 0.075f, note(n), 0.24f, 0.11f); bell(0.32f, note(19), 0.12f) }.done()

    fun arrive(): FloatArray = Tape(0.7f).apply { mallet(0f, note(7), 0.25f); mallet(0.1f, note(12), 0.25f) }.done()
    fun leave(): FloatArray = Tape(0.7f).apply { mallet(0f, note(12), 0.2f); mallet(0.1f, note(5), 0.2f) }.done()

    /** Beaten to the buzzer. */
    fun beaten(): FloatArray = Tape(0.35f).apply { mallet(0f, 175f, 0.32f, 0.05f); mallet(0.075f, 147f, 0.32f, 0.06f) }.done()

    fun tick(near: Float): FloatArray = Tape(0.09f).apply { add(0f, 0.09f) { t -> (0.10f + 0.16f * near) * (turn(1_250f, t) + 0.5f * turn(2_900f, t)) * ring(t, 0.0008f, 0.009f) } }.done()

    // For the mini-games.
    fun dial(): FloatArray = Tape(0.04f).apply { val h = Hiss(4, 0.4f, 0.9f); add(0f, 0.04f) { t -> 0.16f * h.next() * ring(t, 0.0004f, 0.003f) + 0.07f * turn(2_300f, t) * ring(t, 0.0004f, 0.004f) } }.done()
    fun clunk(): FloatArray = Tape(0.3f).apply { val h = Hiss(6, 0.05f, 0.3f); add(0f, 0.3f) { t -> 0.5f * turn(118f - 60f * t, t) * ring(t, 0.001f, 0.035f) + 0.22f * h.next() * ring(t, 0.0006f, 0.01f) } }.done()
    fun unlock(): FloatArray = Tape(1.4f).apply {
        for (k in 0..2) add(k * 0.09f, 0.2f) { t -> 0.4f * turn(140f + k * 30, t) * ring(t, 0.001f, 0.03f) }
        for ((k, n) in listOf(0, 7, 12, 16).withIndex()) bell(0.34f + k * 0.06f, note(n), 0.14f)
    }.done()
    fun fake(): FloatArray = Tape(0.25f).apply { add(0f, 0.25f) { t -> 0.35f * (turn(310f, t) + 0.6f * turn(457f, t)) * ring(t, 0.001f, 0.018f) } }.done()
    /** The four notes of [Mini.TUNE], which go together in any order. */
    fun key(n: Int): FloatArray = Tape(0.9f).apply { val p = note(listOf(0, 4, 7, 12)[n]); mallet(0f, p, 0.3f, 0.16f); bell(0f, p * 2, 0.06f, 0.2f) }.done()
}

/**
 * The tune while you think: a bass, a mallet and a brush that never quite repeat. It starts off sparse, and gets quicker and
 * busier as the time runs out. It's an original, made up as it goes along from a few rules.
 */
object Music {
    @Volatile private var playing = 0
    /** From 0, all the time in the world, to 1, none left. */
    @Volatile var hurry = 0f

    @Synchronized
    fun start() {
        if (playing != 0 || Feel.silent || !Feel.music) return
        val mine = Random.nextInt(1, Int.MAX_VALUE)
        playing = mine
        thread(name = "quid-music", isDaemon = true) { runCatching { run(mine) } }
    }

    @Synchronized
    fun stop() { playing = 0 }

    private const val RATE = 24_000
    private val ROOTS = listOf(0, 0, -3, -3, -7, -7, -5, -5)
    private val CHORDS = mapOf(0 to listOf(0, 3, 7, 10), -3 to listOf(0, 4, 7, 11), -7 to listOf(0, 4, 7, 9), -5 to listOf(0, 3, 7, 10))

    /** Something ringing: how long it's been going, how fast it turns, how loud it is, and how much it fades with each sample. */
    private class Voice(val step: Float, var loud: Float, val fade: Float, val rich: Float) { var at = 0f }

    /** One bar at a time, four beats of four. Kept apart from the speaker so that it can be tested. */
    class Band(seed: Int) {
        private val r = Random(seed)
        private val voices = ArrayList<Voice>()
        private var step = 0
        private var brush = 0f
        private var smooth = 0f

        private fun strike(semitones: Int, loud: Float, half: Float, rich: Float) { voices += Voice(220f * 2f.pow(semitones / 12f) / RATE, loud, 0.5f.pow(1 / (half * RATE)), rich) }

        /** The next sixteenth of a bar, with [hurry] from 0 to 1. */
        fun next(hurry: Float): FloatArray {
            val beat = step % 16
            val bar = step / 16 % 8
            val root = ROOTS[bar]
            val chord = CHORDS.getValue(root)
            step++
            if (beat == 0 || beat == 10 || hurry > 0.55f && beat % 4 == 0) strike(root - 12, 0.20f, 0.13f, 0.5f)
            if (beat % 2 == 0 && r.nextFloat() < 0.42f + 0.5f * hurry || beat % 2 == 1 && r.nextFloat() < hurry - 0.35f)
                strike(root + chord[(step + bar) % 4] + if (r.nextInt(3) == 0) 24 else 12, 0.085f + 0.05f * hurry, 0.09f, 0.22f)
            if (beat % 4 == 2 || hurry > 0.7f && beat % 2 == 0) brush = 0.028f + 0.03f * hurry
            val beats = 96f + 62f * hurry * hurry
            return FloatArray((RATE * 60 / beats / 4).toInt()) {
                var s = 0f
                for (v in voices) {
                    s += v.loud * (sin(2 * PI * v.at).toFloat() + v.rich * sin(2 * PI * v.at * 4 % (2 * PI)).toFloat() * (v.loud * 5).coerceAtMost(1f))
                    v.at = (v.at + v.step) % 1f
                    v.loud *= v.fade
                }
                val hiss = r.nextFloat() * 2 - 1
                smooth += (hiss - smooth) * 0.5f
                brush *= 0.9988f
                s + (hiss - smooth) * brush
            }.also { voices.removeAll { it.loud < 0.0008f } }
        }
    }

    private fun run(mine: Int) {
        val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
        val how = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        val room = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val track = AudioTrack.Builder().setAudioAttributes(how).setAudioFormat(format).setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(room.coerceAtLeast(RATE / 4 * 4)).build()
        try {
            val band = Band(mine)
            var fade = 0f
            track.play()
            while (true) {
                val on = playing == mine
                val part = band.next(hurry)
                // In gently, and out a little quicker.
                for (i in part.indices) { fade = if (on) min(1f, fade + 1f / (RATE * 0.8f)) else fade - 1f / (RATE * 0.25f); part[i] *= fade.coerceAtLeast(0f) }
                track.write(part, 0, part.size, AudioTrack.WRITE_BLOCKING)
                if (!on && fade <= 0f) break
            }
        } finally {
            track.release()
        }
    }
}
