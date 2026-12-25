package app.quid

import android.content.res.AssetManager
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Who reads the questions. [number] is their place in the voice model. */
enum class Speaker(val title: String, val number: Int) { MAX("Max", 5), RUBY("Ruby", 0), SKYE("Skye", 3), THEO("Theo", 6) }

enum class Pace(val title: String, val speed: Float) { SLOW("Slower", 0.88f), NORMAL("Normal", 1f), QUICK("Quicker", 1.15f) }

/** Turns sounds into speech and speech into words. Everything about it happens on this phone. */
interface Speech {
    /** Loads everything, which takes a few seconds the first time. */
    fun prepare()
    /** Speech at [SPOKEN] samples a second. */
    fun say(words: String, speaker: Speaker, pace: Pace): FloatArray
    /** What each listener wrote down. [expect] are words that are likely to come up. */
    fun write(sound: FloatArray, expect: List<String>): List<String>
    /** Tells speech from silence and noise. */
    fun ears(): Ears
    fun close()

    companion object {
        const val SPOKEN = 24_000
        const val HEARD = 16_000
    }
}

/** Takes sound a block at a time, and gives back what was said once it's been followed by a short silence. */
interface Ears {
    val speaking: Boolean
    fun take(block: FloatArray): FloatArray?
    fun close() {}
}

/**
 * [Speech] with sherpa-onnx, which has no way of going online: the build checks. voice/README.md says which models these
 * are and how they were chosen.
 */
class Sherpa(private val assets: AssetManager?, private val root: String = "voice") : Speech {
    private val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)

    private var voice: OfflineTts? = null
    private var first: OfflineRecognizer? = null
    private var second: OfflineRecognizer? = null

    @Synchronized
    private fun voice(): OfflineTts = voice ?: OfflineTts(
        assets,
        OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                supertonic = OfflineTtsSupertonicModelConfig(
                    durationPredictor = "$root/voice-timing.onnx", textEncoder = "$root/voice-reader.onnx", vectorEstimator = "$root/voice.onnx", vocoder = "$root/voice-sound.onnx",
                    ttsJson = "$root/voice-settings.json", unicodeIndexer = "$root/voice-letters.bin", voiceStyle = "$root/voice-speakers.bin",
                ),
                numThreads = threads,
            ),
        ),
    ).also { voice = it }

    @Synchronized
    private fun first(): OfflineRecognizer = first ?: OfflineRecognizer(
        assets,
        OfflineRecognizerConfig(
            modelConfig = OfflineModelConfig(
                transducer = OfflineTransducerModelConfig("$root/first-encoder.onnx", "$root/first-decoder.onnx", "$root/first-joiner.onnx"),
                tokens = "$root/first-tokens.txt", modelingUnit = "bpe", bpeVocab = "$root/first-words.txt", numThreads = threads,
            ),
            decodingMethod = "modified_beam_search", maxActivePaths = 8, hotwordsScore = 2.5f,
        ),
    ).also { first = it }

    @Synchronized
    private fun second(): OfflineRecognizer = second ?: OfflineRecognizer(
        assets,
        OfflineRecognizerConfig(modelConfig = OfflineModelConfig(nemo = OfflineNemoEncDecCtcModelConfig("$root/second.onnx"), tokens = "$root/second-tokens.txt", numThreads = threads)),
    ).also { second = it }

    override fun prepare() { first(); second() }

    override fun say(words: String, speaker: Speaker, pace: Pace): FloatArray {
        val made = voice().generateWithConfig(words, GenerationConfig(sid = speaker.number, speed = pace.speed * 1.02f, numSteps = 10, extra = mapOf("lang" to "en")))
        return even(rate(made.samples, made.sampleRate, Speech.SPOKEN))
    }

    /** As loud as every other line, because some come out quieter. */
    private fun even(sound: FloatArray): FloatArray {
        var sum = 0.0
        var count = 1
        for (x in sound) if (abs(x) > 0.01f) { sum += x * x; count++ }
        val gain = (LOUD / sqrt(sum / count).coerceAtLeast(1e-3)).toFloat().coerceAtMost(4f)
        return FloatArray(sound.size) { (sound[it] * gain).coerceIn(-0.98f, 0.98f) }
    }

    override fun write(sound: FloatArray, expect: List<String>): List<String> {
        // They can't manage anything shorter than this.
        val long = if (sound.size >= Speech.HEARD) sound else sound + FloatArray(Speech.HEARD - sound.size)
        return listOf(first() to expect.joinToString("/"), second() to "").map { (listener, words) ->
            // One of them giving up on something odd is no reason to stop the game.
            runCatching {
                val stream = if (words.isEmpty()) listener.createStream() else listener.createStream(words)
                try {
                    stream.acceptWaveform(long, Speech.HEARD)
                    listener.decode(stream)
                    listener.getResult(stream).text
                } finally {
                    stream.release()
                }
            }.getOrDefault("")
        }
    }

    override fun ears(): Ears = object : Ears {
        private val vad = Vad(assets, VadModelConfig(sileroVadModelConfig = SileroVadModelConfig(model = "$root/ears.onnx", threshold = 0.5f, minSilenceDuration = 0.45f, minSpeechDuration = 0.12f, windowSize = BLOCK, maxSpeechDuration = 9f), numThreads = 1))
        private val kept = ArrayDeque<FloatArray>()
        /** How many blocks have been let go. */
        private var gone = 0
        override var speaking = false

        override fun take(block: FloatArray): FloatArray? {
            kept += block
            vad.acceptWaveform(block)
            speaking = vad.isSpeechDetected()
            // Only the last few seconds are ever held, and only until they've been understood.
            if (kept.size > KEEP) { kept.removeFirst(); gone++ }
            if (vad.empty()) return null
            val part = vad.front()
            vad.pop()
            // A little from either side, because the listeners do better with a run-up.
            val start = part.start.toInt() - gone * BLOCK
            val all = FloatArray(kept.size * BLOCK).also { to -> kept.forEachIndexed { i, b -> b.copyInto(to, i * BLOCK) } }
            return all.copyOfRange((start - Speech.HEARD / 3).coerceIn(0, all.size), (start + part.samples.size + Speech.HEARD / 5).coerceIn(0, all.size))
        }

        override fun close() = vad.release()
    }

    @Synchronized
    override fun close() {
        voice?.release(); first?.release(); second?.release()
        voice = null; first = null; second = null
    }

    companion object {
        const val BLOCK = 512
        /** Twelve seconds of blocks: longer than anything that's taken as one answer. */
        const val KEEP = 375
        private const val LOUD = 0.13

        /** [sound] at another rate, without letting through anything that the new one couldn't hold. */
        fun rate(sound: FloatArray, from: Int, to: Int): FloatArray {
            if (from == to || sound.isEmpty()) return sound
            val step = from.toDouble() / to
            val wide = maxOf(1.0, step) * 1.06
            val reach = (12 * wide).toInt()
            return FloatArray((sound.size / step).toInt()) { i ->
                val at = i * step
                val middle = at.toInt()
                var sum = 0.0
                for (k in maxOf(0, middle - reach)..minOf(sound.lastIndex, middle + reach)) {
                    val x = (k - at) / wide
                    val wave = if (abs(x) < 1e-6) 1.0 else sin(PI * x) / (PI * x)
                    sum += sound[k] * wave * (0.5 + 0.5 * cos(PI * (k - at) / (reach + 1)))
                }
                (sum / wide).toFloat()
            }
        }
    }
}
