package app.quid

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Process
import app.quid.core.Echo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** The speaker and the microphone, for a voice that can be talked over. */
interface Air {
    /** Plays [sound], at [Speech.SPOKEN] samples a second. True if somebody talked [over] it, which stops it. [onPart] is told how far it's got, from 0 to 1. */
    suspend fun play(sound: FloatArray, over: Boolean, onPart: (Float) -> Unit = {}): Boolean
    /** Gives [onBlock] a [Sherpa.BLOCK] of sound at a time until it says that it's had enough, starting with anything that was said over the end of [play]. */
    suspend fun listen(onBlock: (FloatArray) -> Boolean)
    fun begin() {}
    fun end() {}
    /** Switches the microphone off now, whatever's going on. */
    fun rest() {}
}

/** A speaker and a microphone running side by side. [speak] and [hear] each wait until there's room, or something there. */
interface Sockets {
    fun open(): Boolean
    /** [Booth.OUT] samples at [Speech.SPOKEN]. */
    fun speak(block: FloatArray)
    /** Fills [block] with [Echo.BLOCK] samples at [Speech.HEARD]. False if the microphone has gone. */
    fun hear(block: FloatArray): Boolean
    fun close()
    fun begin() {}
    fun end() {}
}

/**
 * Plays and listens at once. Whatever it plays is taken back out of what it hears by [Echo]. When somebody seems to be
 * talking over it, it drops its voice for a moment: if they can still be heard, it was them, and it stops.
 */
class Booth(private val sockets: Sockets) : Air {
    private class Playing(val sound: FloatArray, val copy: FloatArray, val over: Boolean, val onPart: (Float) -> Unit) {
        val done = CompletableDeferred<Boolean>()
        var at = 0
        var after = 0
    }

    private val echo = Echo()
    private val lock = Any()
    private var round = 0
    private var running = false
    private var usedAt = 0L

    private var playing: Playing? = null
    /** What has gone to the speaker and hasn't been matched with the microphone yet. */
    private val sent = ArrayDeque<FloatArray>()
    private var gain = 1f
    private var aim = 1f

    /** The last few seconds, so that nobody's first word is lost. */
    private val ring = ArrayDeque<FloatArray>()
    private var listener: Channel<FloatArray>? = null
    /** What was said just before anybody asked to listen, and since. */
    private val opening = ArrayDeque<FloatArray>()
    private var keeping = false

    // Making sure that it's somebody else.
    private var checking = -1
    /** How long ago it first seemed that somebody might be, even if the check didn't bear that out. People stop for breath. */
    private var suspected = -1
    private var before = 0f
    /** How loud what's left of its own voice usually is. */
    private var usual = 0f
    /** How loud it is in the microphone before anything's taken out. */
    private var raw = 0f
    private var since = 0f
    private var trained = 0
    private var wait = 0
    private var alarms = 0

    override fun begin() = sockets.begin()
    override fun end() { rest(); sockets.end() }

    override suspend fun play(sound: FloatArray, over: Boolean, onPart: (Float) -> Unit): Boolean {
        if (sound.isEmpty()) return false
        val mine = Playing(sound, slower(sound), over, onPart)
        synchronized(lock) { playing = mine; keeping = false; opening.clear(); aim = 1f; gain = 1f; checking = -1; suspected = -1; wait = 12; echo.starting() }
        start()
        try {
            return mine.done.await()
        } finally {
            synchronized(lock) { if (playing === mine) playing = null; usedAt = now() }
        }
    }

    override suspend fun listen(onBlock: (FloatArray) -> Boolean) {
        val channel = Channel<FloatArray>(Channel.UNLIMITED)
        val first = synchronized(lock) { listener = channel; keeping = false; opening.toList().also { opening.clear() } }
        start()
        try {
            var half: FloatArray? = null
            // Two of these blocks make one of those.
            fun give(block: FloatArray): Boolean {
                val front = half ?: run { half = block; return true }
                half = null
                return onBlock(front + block)
            }
            for (block in first) if (!give(block)) return
            for (block in channel) if (!give(block)) return
            // It was switched off, or something else has the microphone. There's no hurry to try again.
            delay(400)
        } finally {
            synchronized(lock) { if (listener === channel) listener = null; usedAt = now() }
        }
    }

    override fun rest() = synchronized(lock) { stop() }

    private fun now() = System.nanoTime() / 1_000_000

    // --- The two sides ---

    private fun start(): Unit = synchronized(lock) {
        usedAt = now()
        if (running) return
        sent.clear(); ring.clear(); opening.clear(); keeping = false
        running = sockets.open()
        if (!running) {
            // Something else has the microphone or the speaker. Whoever's waiting shouldn't wait for ever.
            playing?.done?.complete(false)
            listener?.close()
            return
        }
        val mine = ++round
        thread(name = "quid-speaker", isDaemon = true) { side(mine) { speak() } }
        thread(name = "quid-microphone", isDaemon = true) { side(mine) { hear() } }
    }

    private inline fun side(mine: Int, turn: () -> Boolean) {
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
        while (synchronized(lock) { running && round == mine }) if (!runCatching(turn).getOrDefault(false)) synchronized(lock) { if (round == mine) stop() }
    }

    private fun stop() {
        if (!running) return
        running = false
        round++
        playing?.done?.complete(false)
        listener?.close()
        sockets.close()
    }

    private fun speak(): Boolean {
        val out = FloatArray(OUT)
        val copy = FloatArray(Echo.BLOCK)
        synchronized(lock) {
            val p = playing
            if (p != null && p.at * OUT < p.sound.size) {
                val step = (aim - gain) / OUT
                for (i in 0 until OUT) out[i] = p.sound.getOrElse(p.at * OUT + i) { 0f } * (gain + step * i)
                for (i in copy.indices) copy[i] = p.copy.getOrElse(p.at * Echo.BLOCK + i) { 0f } * (gain + step * i * 1.5f)
                gain = aim
                p.at++
            } else if (p != null && ++p.after > lag()) {
                // It has only finished once the last of it has been heard.
                keep(if (echo.talkedOver) EARLY else 6)
                p.done.complete(false)
                playing = null
            }
            sent += copy
        }
        sockets.speak(out)
        return true
    }

    /** How many blocks it takes for something to get from here, out of the speaker and back. */
    private fun lag() = if (echo.delay > 0) echo.delay / Echo.BLOCK + 1 else 10

    private fun hear(): Boolean {
        val mic = FloatArray(Echo.BLOCK)
        if (!sockets.hear(mic)) return false
        val told: Pair<Playing, Float>?
        synchronized(lock) {
            val copy = sent.removeFirstOrNull() ?: FloatArray(Echo.BLOCK)
            val clean = echo.clean(mic, copy)
            if (copy.any { it != 0f }) trained++
            ring += clean
            if (ring.size > RING) ring.removeFirst()
            listener?.trySend(clean)
            if (keeping) { opening += clean; if (opening.size > RING + 300) opening.removeFirst() }
            val p = playing
            if (p != null) watch(p, clean, mic)
            told = p?.let { it to ((it.at - lag()).toFloat() * OUT / it.sound.size).coerceIn(0f, 1f) }
            // Nobody's using it, so it doesn't stay on.
            if (playing == null && listener == null && now() - usedAt > 2_500) stop()
        }
        told?.let { (p, part) -> p.onPart(part) }
        return true
    }

    private fun watch(p: Playing, clean: FloatArray, mic: FloatArray) {
        val loud = clean.fold(0f) { s, x -> s + x * x }
        if (wait > 0) wait--
        if (suspected >= 0 && ++suspected > RING - EARLY && checking < 0) suspected = -1
        // It has to have heard itself for a few seconds before it can tell itself apart.
        if (!p.over || trained < 190) return
        if (checking < 0) {
            before = 0.8f * before + 0.2f * loud
            raw += (mic.fold(0f) { s, x -> s + x * x } - raw) * 0.02f
            usual += (min(loud, usual * 8 + 1e-3f) - usual) * 0.01f
            if (wait > 0) echo.starting()
            else if (echo.talkedOver) { checking = 0; if (suspected < 0) suspected = 0; since = 0f; aim = 0.25f }
            return
        }
        checking++
        val arrived = lag() + 2
        if (checking > arrived) since += loud / CHECK
        when {
            echo.certain && before > usual * 5 || checking >= arrived + CHECK && since > max(usual * 3, raw * 0.03f) && (since > before * 0.25f || since > usual * 15) -> {
                keep(EARLY + suspected)
                alarms = 0
                playing = null
                p.done.complete(true)
            }
            checking >= arrived + CHECK -> {
                echo.wasMe()
                checking = -1
                // The more often it's wrong, the longer it leaves it before trying again.
                wait = 40 * (1 shl minOf(alarms++, 5))
                aim = 1f
            }
        }
    }

    /** Puts the last few blocks aside for whoever listens next. */
    private fun keep(blocks: Int) {
        opening.clear()
        opening += ring.takeLast(blocks)
        // It takes a moment to start listening, and they don't stop talking for that.
        keeping = true
    }

    companion object {
        const val OUT = 384
        /** How many blocks it remembers: about three seconds. */
        private const val RING = 190
        /** How long people have usually been talking by the time it notices, and a run-up. In blocks. */
        private const val EARLY = 26
        /** How long it listens with its voice down. Its own echo would be 12 decibels quieter by then. */
        private const val CHECK = 12

        // Lets nothing through above 7.5 kHz, which the slower rate couldn't hold.
        private val soft = FloatArray(49) { i ->
            val x = i - 24
            val wave = if (x == 0) 0.625 else sin(PI * 0.625 * x) / (PI * x)
            (wave * (0.54 + 0.46 * cos(PI * x / 24))).toFloat()
        }

        /** From [Speech.SPOKEN] to [Speech.HEARD]. */
        fun slower(sound: FloatArray): FloatArray = FloatArray(sound.size * 2 / 3) { i ->
            val at = i * 3 / 2
            val half = i % 2 == 1
            fun around(centre: Int): Float { var s = 0f; for (k in soft.indices) s += soft[k] * sound.getOrElse(centre + k - 24) { 0f }; return s }
            if (half) (around(at) + around(at + 1)) / 2 else around(at)
        }
    }
}

/** The phone's own speaker and microphone. */
class PhoneSockets(context: Context) : Sockets {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val how = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(how).build()
    private var track: AudioTrack? = null
    private var mic: AudioRecord? = null

    /** Asks any music to pause while a game is being read. */
    override fun begin() { audio.requestAudioFocus(focus) }
    override fun end() { audio.abandonAudioFocusRequest(focus) }

    // Only called once the permission has been given.
    @SuppressLint("MissingPermission")
    override fun open(): Boolean = runCatching {
        val out = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(Speech.SPOKEN).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
        val room = AudioTrack.getMinBufferSize(Speech.SPOKEN, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val t = AudioTrack.Builder().setAudioAttributes(how).setAudioFormat(out).setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(maxOf(room, Booth.OUT * 4 * 4)).build()
        val least = AudioRecord.getMinBufferSize(Speech.HEARD, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT).coerceAtLeast(Speech.HEARD)
        val m = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, Speech.HEARD, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, least)
        track = t; mic = m
        if (t.state != AudioTrack.STATE_INITIALIZED || m.state != AudioRecord.STATE_INITIALIZED) { close(); return false }
        m.startRecording()
        t.play()
        true
    }.getOrElse { close(); false }

    override fun speak(block: FloatArray) { track?.write(block, 0, block.size, AudioTrack.WRITE_BLOCKING) }

    override fun hear(block: FloatArray): Boolean {
        val m = mic ?: return false
        var at = 0
        while (at < block.size) {
            val got = m.read(block, at, block.size - at, AudioRecord.READ_BLOCKING)
            if (got <= 0) return false
            at += got
        }
        return true
    }

    override fun close() {
        // Either could be in the middle of something on another thread, and stopping is what frees it.
        mic?.let { m -> runCatching { m.stop() }; thread(isDaemon = true) { Thread.sleep(300); m.release() } }
        track?.let { t -> runCatching { t.pause(); t.flush() }; thread(isDaemon = true) { Thread.sleep(300); t.release() } }
        mic = null; track = null
    }
}

fun loudness(block: FloatArray): Float = sqrt(block.fold(0f) { sum, x -> sum + x * x } / block.size.coerceAtLeast(1))
