package app.quid

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibrationEffect.Composition
import android.os.Vibrator
import android.os.VibratorManager
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/** What a buzzer can sound like. */
enum class Horn(val title: String) { BUZZ("Buzzer"), BELL("Bell"), HORN("Klaxon"), BOING("Boing"), LASER("Laser") }

/**
 * Every vibration and sound in Quid. The vibrations are built the way Sonus and Filex build theirs. The phone's own
 * touch-vibration switch still wins, and there are no sounds while the phone is set to silent or vibrate.
 */
object Feel {
    /** 0 is off, 1 is light and 2 is full. */
    @Volatile var vibration = 2
    @Volatile var sounds = true
    @Volatile var horn = Horn.BUZZ
    /** Whether there's a tune to think to. */
    @Volatile var music = true
    val silent: Boolean get() = !sounds || audio?.ringerMode != AudioManager.RINGER_MODE_NORMAL

    private class P(val prim: Int, val scale: Float, val delay: Int = 0)

    private const val TICK = Composition.PRIMITIVE_TICK
    private const val LOW = Composition.PRIMITIVE_LOW_TICK
    private const val CLICK = Composition.PRIMITIVE_CLICK
    private const val THUD = Composition.PRIMITIVE_THUD
    private const val RISE = Composition.PRIMITIVE_QUICK_RISE

    private var motor: Vibrator? = null
    private var audio: AudioManager? = null
    private var can: Set<Int> = emptySet()
    @Volatile private var lastTick = 0L

    // Never on the drawing thread.
    private val worker = Executors.newSingleThreadScheduledExecutor { Thread(it, "quid-feel").apply { isDaemon = true } }

    fun start(context: Context) {
        if (motor != null) return
        motor = context.getSystemService(VibratorManager::class.java)?.defaultVibrator?.takeIf { it.hasVibrator() }
        audio = context.getSystemService(AudioManager::class.java)
        can = listOf(TICK, LOW, CLICK, THUD, RISE).filter { motor?.areAllPrimitivesSupported(it) == true }.toSet()
    }

    private fun send(fallback: Int, vararg ps: P) {
        val level = vibration
        val v = motor ?: return
        if (level == 0) return
        worker.execute {
            runCatching {
                val effect = if (TICK in can && CLICK in can) VibrationEffect.startComposition().also { c ->
                    for (p in ps) {
                        val prim = if (p.prim in can) p.prim else if (p.prim == LOW) TICK else CLICK
                        c.addPrimitive(prim, (p.scale * if (level == 1) 0.5f else 1f).coerceIn(0.05f, 1f), p.delay)
                    }
                }.compose() else VibrationEffect.createPredefined(fallback)
                v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
            }
        }
    }

    fun tap() = send(VibrationEffect.EFFECT_TICK, P(TICK, 0.7f))
    fun toggle(on: Boolean) = send(VibrationEffect.EFFECT_TICK, if (on) P(THUD, 0.5f) else P(TICK, 0.4f))

    /** A game begins. */
    fun begin() { send(VibrationEffect.EFFECT_CLICK, P(RISE, 0.6f), P(CLICK, 0.8f, 40)); play("begin", Sounds::begin) }

    /** The next question sweeps in. */
    fun sweep() { send(VibrationEffect.EFFECT_TICK, P(TICK, 0.3f), P(TICK, 0.5f, 35), P(TICK, 0.7f, 35)); play("sweep") { Sounds.whoosh() } }
    fun pass() { send(VibrationEffect.EFFECT_TICK, P(TICK, 0.5f), P(TICK, 0.25f, 40)); play("pass", Sounds::pass) }

    /** Higher and brighter for every one in a row. */
    fun right(streak: Int = 1) {
        val more = List((streak - 1).coerceIn(0, 4)) { P(TICK, 0.8f, 55) }
        send(VibrationEffect.EFFECT_DOUBLE_CLICK, P(CLICK, 0.6f), P(CLICK, 1f, 90), P(TICK, 0.5f, 80), P(TICK, 0.35f, 60), P(TICK, 0.2f, 60), *more.toTypedArray())
        val high = streak.coerceIn(1, 8)
        play("right$high") { Sounds.right(high) }
        play("coins", 240) { Sounds.coins(12) }
    }

    fun wrong() {
        send(VibrationEffect.EFFECT_HEAVY_CLICK, P(LOW, 1f), P(LOW, 1f, 70), P(THUD, 0.7f, 70))
        play("wrong", Sounds::wrong)
    }

    /** The last few seconds, each one firmer than the one before. */
    fun countdown(left: Int) {
        val near = ((6 - left) / 5f).coerceIn(0.2f, 1f)
        send(VibrationEffect.EFFECT_TICK, P(LOW, near), P(TICK, near * 0.6f, 25))
        play("tick$left") { Sounds.tick(near) }
    }

    /** Your thumb on the buzzer. */
    fun press() = send(VibrationEffect.EFFECT_HEAVY_CLICK, P(THUD, 1f), P(TICK, 0.5f, 30))

    /** You got there first. Each player has a note of their own, so a room can hear who it was. */
    fun buzzed(seat: Int) {
        send(VibrationEffect.EFFECT_HEAVY_CLICK, P(RISE, 1f), P(THUD, 1f), P(CLICK, 0.8f, 60), P(CLICK, 0.6f, 60))
        val note = listOf(196f, 262f, 330f, 233f, 392f, 294f, 440f, 349f)[seat.mod(8)]
        sound(note)
    }

    /** This phone's buzzer, on its own. */
    fun sound(note: Float = 262f) = when (horn) {
        Horn.BUZZ -> play(Note(note, 0, 420, 0.3f, buzz = true), Note(note * 1.5f, 0, 420, 0.12f, buzz = true))
        Horn.BELL -> play(Note(note * 3, 0, 900, 0.3f), Note(note * 8.27f, 0, 500, 0.12f), Note(note * 3, 170, 900, 0.3f), Note(note * 8.27f, 170, 500, 0.12f))
        Horn.HORN -> play(Note(note * 0.75f, 0, 190, 0.34f, buzz = true, to = note * 1.1f), Note(note * 1.1f, 190, 330, 0.34f, buzz = true, to = note * 0.6f))
        Horn.BOING -> play(Note(note * 0.8f, 0, 420, 0.5f, to = note * 2.4f), Note(note * 2.2f, 150, 330, 0.24f, to = note))
        Horn.LASER -> play(Note(note * 9, 0, 260, 0.3f, to = note * 0.8f), Note(note * 9, 140, 300, 0.26f, to = note * 0.7f))
    }

    fun beaten() { send(VibrationEffect.EFFECT_CLICK, P(CLICK, 0.5f), P(LOW, 0.5f, 50)); play("beaten", Sounds::beaten) }

    /** Someone joins, or a game turns up. */
    fun arrive() { send(VibrationEffect.EFFECT_CLICK, P(TICK, 0.5f), P(THUD, 0.5f, 60)); play("arrive", Sounds::arrive) }
    fun leave() { send(VibrationEffect.EFFECT_TICK, P(TICK, 0.4f)); play("leave", Sounds::leave) }

    /** One step of a score counting up. */
    fun count(step: Int) {
        val now = SystemClock.uptimeMillis()
        if (now - lastTick < 20) return
        lastTick = now
        send(VibrationEffect.EFFECT_TICK, P(TICK, 0.55f))
        play("clink${step % 5}") { Sounds.clink(1.15f - step % 5 * 0.06f) }
    }

    /** The end of a game: a fanfare for a good one, and a round of applause. */
    fun finish(won: Boolean = true) {
        send(VibrationEffect.EFFECT_DOUBLE_CLICK, P(CLICK, 0.7f), P(CLICK, 0.8f, 90), P(THUD, 1f, 120))
        if (won) play("fanfare", Sounds::fanfare)
        play("applause", if (won) 1_300 else 0) { Sounds.applause() }
    }

    /** Under a drum roll, until something's revealed. It lasts [ROLL_MS]. */
    fun drumroll() {
        send(VibrationEffect.EFFECT_TICK, *Array(16) { P(LOW, 0.3f + it * 0.045f, 60) }, P(THUD, 1f, 60))
        play("drumroll") { Sounds.drumroll(ROLL_MS / 1000f) }
    }
    const val ROLL_MS = 1_700L

    // For the mini-games.
    fun dial() { send(VibrationEffect.EFFECT_TICK, P(LOW, 0.35f)); play("dial", Sounds::dial) }
    fun clunk() { send(VibrationEffect.EFFECT_HEAVY_CLICK, P(THUD, 1f), P(CLICK, 0.6f, 20)); play("clunk", Sounds::clunk) }
    fun unlock() { send(VibrationEffect.EFFECT_DOUBLE_CLICK, P(CLICK, 0.8f), P(CLICK, 0.9f, 70), P(THUD, 1f, 70)); play("unlock", Sounds::unlock) }
    fun clink() { send(VibrationEffect.EFFECT_CLICK, P(CLICK, 0.7f)); play("clink0") { Sounds.clink(1.15f) } }
    fun fake() { send(VibrationEffect.EFFECT_HEAVY_CLICK, P(LOW, 1f), P(THUD, 0.6f, 40)); play("fake", Sounds::fake) }
    fun key(n: Int) { send(VibrationEffect.EFFECT_CLICK, P(CLICK, 0.4f + n * 0.15f)); play("key$n") { Sounds.key(n) } }

    // --- Sounds, made here rather than kept as files ---

    private class Note(val pitch: Float, val at: Int, val ms: Int, val volume: Float, val buzz: Boolean = false, /** Where it slides to. */ val to: Float = pitch)

    private const val RATE = 24_000

    /** The ones from [Sounds], which are only worked out once. */
    private val made = HashMap<String, ShortArray>()

    private fun play(name: String, after: Int = 0, make: () -> FloatArray) {
        if (silent) return
        worker.schedule({
            runCatching { out(made.getOrPut(name) { make().let { w -> ShortArray(w.size) { (w[it].coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort() } } }, Sounds.RATE) }
        }, after.toLong(), TimeUnit.MILLISECONDS)
    }
    private fun play(name: String, make: () -> FloatArray) = play(name, 0, make)

    /** Gets the ones that take a moment ready, so that they're never late. */
    fun warm() {
        for ((name, make) in listOf<Pair<String, () -> FloatArray>>("applause" to { Sounds.applause() }, "fanfare" to Sounds::fanfare, "drumroll" to { Sounds.drumroll(ROLL_MS / 1000f) }, "coins" to { Sounds.coins(12) }))
            worker.execute { runCatching { made.getOrPut(name) { make().let { w -> ShortArray(w.size) { (w[it].coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort() } } } } }
    }

    private fun out(pcm: ShortArray, rate: Int) {
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
        track.write(pcm, 0, pcm.size)
        track.play()
        worker.schedule({ runCatching { track.release() } }, pcm.size * 1000L / rate + 300, TimeUnit.MILLISECONDS)
    }

    private fun play(vararg notes: Note) {
        if (silent) return
        worker.execute {
            runCatching {
                val length = notes.maxOf { it.at + it.ms }
                val wave = FloatArray(RATE * length / 1000)
                for (n in notes) {
                  var turn = 0f
                  for (i in 0 until RATE * n.ms / 1000) {
                    val at = RATE * n.at / 1000 + i
                    if (at >= wave.size) break
                    val t = i / RATE.toFloat()
                    turn = (turn + 2 * PI.toFloat() / RATE * n.pitch * (n.to / n.pitch).pow(t * 1000 / n.ms)) % (2 * PI.toFloat())
                    val body = if (n.buzz) sin(turn) + sin(3 * turn) / 2.4f + sin(5 * turn) / 4f + sin(7 * turn) / 6f else sin(turn) + sin(2 * turn) * 0.25f
                    val left = (n.ms / 1000f - t).coerceAtLeast(0f)
                    val shape = (t / 0.004f).coerceAtMost(1f) * (left / 0.03f).coerceAtMost(1f) * if (n.buzz) 1f else exp(-t * 7f)
                    wave[at] += body * shape * n.volume
                  }
                }
                val pcm = ShortArray(wave.size) { (wave[it].coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort() }
                out(pcm, RATE)
            }
        }
    }
}
