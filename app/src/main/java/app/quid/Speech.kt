package app.quid

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.AssetManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.sqrt

/** Who reads the questions. [id] is their place in the voice model. */
enum class Speaker(val title: String, val id: Int) {
    EMMA("Emma", 21), ISABELLA("Isabella", 22), ALICE("Alice", 20), LILY("Lily", 23), GEORGE("George", 26), LEWIS("Lewis", 27), FABLE("Fable", 25), DANIEL("Daniel", 24)
}

enum class Pace(val title: String, val speed: Float) { SLOW("Slower", 0.88f), NORMAL("Normal", 1f), QUICK("Quicker", 1.15f) }

/** Turns sounds into speech and speech into words. Everything about it happens on this phone. */
interface Speech {
    /** Loads everything, which takes a few seconds the first time. */
    fun prepare()
    /** Speech at [SPOKEN] samples a second, from the symbols in spoken.gz. */
    fun say(sounds: String, speaker: Speaker, pace: Pace): FloatArray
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
 * [Speech] with sherpa-onnx, which has no way of going online: the build checks. The voice is Kokoro. The two listeners
 * are a Zipformer trained on GigaSpeech, which can be told which words to expect, and NVIDIA's small Parakeet, which
 * is better at single words. questions/README.md says how they were chosen.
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
                kokoro = OfflineTtsKokoroModelConfig(model = "$root/voice.onnx", voices = "$root/voices.bin", tokens = "$root/voice-tokens.txt"),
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

    override fun prepare() { voice(); first(); second() }

    override fun say(sounds: String, speaker: Speaker, pace: Pace): FloatArray =
        voice().generateWithConfig("-", GenerationConfig(sid = speaker.id, speed = pace.speed, phonemeCodepoints = arrayOf(sounds.codePoints().toArray()))).samples

    override fun write(sound: FloatArray, expect: List<String>): List<String> = listOf(first() to expect.joinToString("/"), second() to "").map { (listener, words) ->
        val stream = if (words.isEmpty()) listener.createStream() else listener.createStream(words)
        try {
            stream.acceptWaveform(sound, Speech.HEARD)
            listener.decode(stream)
            listener.getResult(stream).text
        } finally {
            stream.release()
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
    }
}

/** The speaker and the microphone. */
interface Air {
    suspend fun play(sound: FloatArray)
    /** Gives [onBlock] a block of sound at a time, until it says that it's had enough. */
    suspend fun listen(onBlock: (FloatArray) -> Boolean)
    fun begin() {}
    fun end() {}
}

class PhoneAir(context: Context) : Air {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val how = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(how).build()

    /** Asks any music to pause while a game is being read. */
    override fun begin() { audio.requestAudioFocus(focus) }
    override fun end() { audio.abandonAudioFocusRequest(focus) }

    override suspend fun play(sound: FloatArray): Unit = withContext(Dispatchers.IO) {
        if (sound.isEmpty()) return@withContext
        val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(Speech.SPOKEN).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
        val track = AudioTrack.Builder().setAudioAttributes(how).setAudioFormat(format).setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(sound.size * 4).build()
        try {
            track.write(sound, 0, sound.size, AudioTrack.WRITE_BLOCKING)
            track.play()
            val ms = sound.size * 1000L / Speech.SPOKEN
            val from = System.nanoTime()
            while (track.playbackHeadPosition < sound.size && (System.nanoTime() - from) / 1_000_000 < ms + 600) delay(15)
        } finally {
            // Cut short if somebody answers by touch while it's still talking.
            runCatching { track.pause(); track.flush() }
            track.release()
        }
    }

    // Only called once the permission has been given.
    @SuppressLint("MissingPermission")
    override suspend fun listen(onBlock: (FloatArray) -> Boolean): Unit = withContext(Dispatchers.IO) {
        val room = AudioRecord.getMinBufferSize(Speech.HEARD, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT).coerceAtLeast(Speech.HEARD)
        val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, Speech.HEARD, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, room)
        try {
            if (mic.state != AudioRecord.STATE_INITIALIZED) { delay(1_000); return@withContext }
            mic.startRecording()
            val block = FloatArray(Sherpa.BLOCK)
            while (isActive) {
                val got = mic.read(block, 0, block.size, AudioRecord.READ_BLOCKING)
                if (got < 0) { delay(500); break }
                if (got == block.size && !onBlock(block.copyOf())) break
            }
        } finally {
            runCatching { mic.stop() }
            mic.release()
        }
        coroutineContext.ensureActive()
    }
}

fun loudness(block: FloatArray): Float = sqrt(block.fold(0f) { sum, x -> sum + x * x } / block.size.coerceAtLeast(1))
