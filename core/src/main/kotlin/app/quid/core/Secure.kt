package app.quid.core

import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

/** An open connection of any kind: Bluetooth, or a pretend one in a test. */
class Streams(val input: InputStream, val output: OutputStream, val close: () -> Unit)

/** The two directions have a key each. */
class Keys(val send: ByteArray, val receive: ByteArray)

/**
 * Agrees on fresh keys with whoever is at the other end, so that nobody nearby can listen in.
 *
 * It doesn't prove *who* is there. In a quiz that's plain to see: the players are in the room, and the host's
 * screen lists everyone who has joined. This is the same method that Filex uses.
 */
object Handshake {
    private val MAGIC = "QUID01".toByteArray()

    fun run(input: InputStream, output: OutputStream, first: Boolean): Keys {
        val inp = DataInputStream(input)
        val pair = KeyPairGenerator.getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val mine = pair.public.encoded + random(32)
        val theirs: ByteArray
        val commit: ByteArray
        if (first) {
            commit = sha256(MAGIC + mine)
            output.write(MAGIC + commit)
            output.flush()
            theirs = readBlock(inp)
            writeBlock(output, mine)
        } else {
            val head = ByteArray(MAGIC.size + 32).also(inp::readFully)
            if (!head.copyOf(MAGIC.size).contentEquals(MAGIC)) throw IOException("not Quid")
            commit = head.copyOfRange(MAGIC.size, head.size)
            writeBlock(output, mine)
            theirs = readBlock(inp)
            if (!MessageDigest.isEqual(commit, sha256(MAGIC + theirs))) throw IOException("key changed")
        }
        if (theirs.contentEquals(mine)) throw IOException("talking to itself")
        val shared = try {
            val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(theirs.copyOf(theirs.size - 32)))
            KeyAgreement.getInstance("ECDH").run {
                init(pair.private)
                doPhase(key, true)
                generateSecret()
            }
        } catch (e: java.security.GeneralSecurityException) {
            throw IOException("bad key", e)
        }
        val transcript = sha256(commit + if (first) mine + theirs else theirs + mine)
        return derive(shared, transcript, first)
    }

    private fun derive(shared: ByteArray, salt: ByteArray, first: Boolean): Keys {
        val prk = hmac(salt, shared)
        fun part(label: String) = hmac(prk, label.toByteArray() + 1)
        val a = part("first to second")
        val b = part("second to first")
        return Keys(if (first) a else b, if (first) b else a)
    }

    fun random(n: Int) = ByteArray(n).also { SecureRandom().nextBytes(it) }
    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b)
    private fun hmac(key: ByteArray, data: ByteArray) =
        Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }

    private fun writeBlock(out: OutputStream, b: ByteArray) {
        out.write(byteArrayOf((b.size shr 8).toByte(), b.size.toByte()) + b)
        out.flush()
    }

    private fun readBlock(inp: DataInputStream): ByteArray {
        val n = inp.readUnsignedShort()
        if (n !in 64..512) throw IOException("bad length")
        return ByteArray(n).also(inp::readFully)
    }
}

/**
 * Sends and receives encrypted frames (AES-256-GCM), as in Filex. A frame that was changed, dropped, repeated or
 * moved doesn't decrypt, and the connection closes.
 */
class Pipe(
    private val streams: Streams,
    keys: Keys,
    private val handler: Handler,
    private val quietMs: Long = 20_000,
) {
    /** Called on the pipe's own thread. */
    interface Handler {
        /** The other end has proved that it has the keys. */
        fun onUp(pipe: Pipe)
        fun onFrame(pipe: Pipe, type: Int, data: ByteBuffer)
        fun onClosed(pipe: Pipe)
    }

    private val sendKey = SecretKeySpec(keys.send, "AES")
    private val receiveKey = SecretKeySpec(keys.receive, "AES")
    private val closed = AtomicBoolean()
    private val beatWaiting = AtomicBoolean()
    private val poster = Executors.newSingleThreadExecutor { Thread(it, "quid-post").apply { isDaemon = true } }

    private val lock = ReentrantLock(true)
    private val sealer = Cipher.getInstance(CIPHER)
    private var plainOut = ByteArray(1024)
    private var sealedOut = ByteArray(1024)
    private var sentFrames = 0L

    @Volatile private var heardAt = System.nanoTime()

    fun start() {
        thread(name = "quid-read", isDaemon = true, block = ::read)
        beat()
    }

    private fun beat() {
        if (closed.get()) return
        if (System.nanoTime() - heardAt > quietMs * 1_000_000) {
            thread(isDaemon = true) { close() }
            return
        }
        sendBeat()
        timer.schedule({ beat() }, quietMs / 5, TimeUnit.MILLISECONDS)
    }

    private fun sendBeat() {
        if (beatWaiting.compareAndSet(false, true)) post(BEAT, ByteArray(0)) { beatWaiting.set(false) }
    }

    /** Queues a small message, and returns straight away. Messages keep their order. */
    fun post(type: Int, data: ByteArray, sent: () -> Unit = {}) {
        try {
            poster.execute {
                try {
                    write(type, data)
                    sent()
                } catch (_: IOException) {
                    close()
                }
            }
        } catch (_: RejectedExecutionException) {
            // Already closed.
        }
    }

    /** Sends one frame, and waits until it has gone. */
    fun write(type: Int, head: ByteArray, body: ByteArray = EMPTY, length: Int = body.size): Unit = lock.withLock {
        if (closed.get()) throw IOException("closed")
        val n = 1 + head.size + length
        if (n + 16 > MAX) throw IOException("too big")
        if (plainOut.size < n) plainOut = ByteArray(n)
        if (sealedOut.size < n + 20) sealedOut = ByteArray(n + 20)
        plainOut[0] = type.toByte()
        head.copyInto(plainOut, 1)
        body.copyInto(plainOut, 1 + head.size, 0, length)
        sealer.init(Cipher.ENCRYPT_MODE, sendKey, nonce(sentFrames++))
        val size = sealer.doFinal(plainOut, 0, n, sealedOut, 4)
        ByteBuffer.wrap(sealedOut).putInt(size)
        streams.output.write(sealedOut, 0, size + 4)
        streams.output.flush()
    }

    private fun read() {
        try {
            val inp = DataInputStream(streams.input)
            val opener = Cipher.getInstance(CIPHER)
            var sealed = ByteArray(1024)
            var plain = ByteArray(1024)
            var frames = 0L
            while (true) {
                val size = inp.readInt()
                if (size !in 17..MAX) throw IOException("bad length")
                if (sealed.size < size) {
                    sealed = ByteArray(size)
                    plain = ByteArray(size)
                }
                inp.readFully(sealed, 0, size)
                opener.init(Cipher.DECRYPT_MODE, receiveKey, nonce(frames++))
                val n = opener.doFinal(sealed, 0, size, plain, 0)
                heardAt = System.nanoTime()
                if (frames == 1L) handler.onUp(this)
                val type = plain[0].toInt()
                if (type == BEAT) continue
                handler.onFrame(this, type, ByteBuffer.wrap(plain, 1, n - 1).slice())
            }
        } catch (_: Exception) {
            // Whatever went wrong, this connection can't be trusted to continue.
        }
        close()
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { streams.close() }
        poster.shutdownNow()
        handler.onClosed(this)
    }

    private fun nonce(n: Long) = GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(0).putLong(n).array())

    companion object {
        const val BEAT = 0
        private const val CIPHER = "AES/GCM/NoPadding"
        private const val MAX = 1 shl 20
        private val EMPTY = ByteArray(0)
        val timer: ScheduledExecutorService =
            Executors.newSingleThreadScheduledExecutor { Thread(it, "quid-timer").apply { isDaemon = true } }
    }
}
