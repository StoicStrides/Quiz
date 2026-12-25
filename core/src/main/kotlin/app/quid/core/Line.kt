package app.quid.core

import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * An encrypted [Wire] over any open connection. Everything it reports goes through [main], so the game only
 * ever hears from one thread. [onClosed] is called once, whether or not it ever opened.
 */
class Line(
    private val streams: Streams,
    /** One end has to speak first. It's the phone that joins. */
    private val first: Boolean,
    private val main: (() -> Unit) -> Unit,
    private val onOpen: (Line) -> Unit,
    private val onMessage: (Line, Message) -> Unit,
    private val onClosed: (Line) -> Unit,
    /** Something about versions. It comes on the connection's own thread. */
    private val onNews: (Line, ByteArray) -> Unit = { _, _ -> },
) : Wire, Courier, Pipe.Handler {
    private val done = AtomicBoolean()
    @Volatile private var pipe: Pipe? = null

    fun start() = thread(name = "quid-hello", isDaemon = true) {
        val tooLong = Pipe.timer.schedule({ runCatching { streams.close() } }, 10, TimeUnit.SECONDS)
        try {
            val keys = Handshake.run(streams.input, streams.output, first)
            // It has to be in place before it starts, because the very first message can go out straight away.
            Pipe(streams, keys, this, quietMs = 8_000).also { pipe = it }.start()
        } catch (_: IOException) {
            runCatching { streams.close() }
            finish()
        } finally {
            tooLong.cancel(false)
        }
    }

    override fun send(message: Message) {
        pipe?.post(DATA, message.bytes())
    }

    /** Kept apart from the game, because phones with different versions have to understand it. */
    override fun news(bytes: ByteArray) {
        pipe?.post(NEWS, bytes)
    }

    /** Lets what has already been sent go out first. */
    override fun close() {
        val open = pipe ?: return run { runCatching { streams.close() }; finish() }
        open.post(LAST, ByteArray(0)) { Pipe.timer.schedule({ thread(isDaemon = true) { open.close() } }, 400, TimeUnit.MILLISECONDS) }
    }

    override fun onUp(pipe: Pipe) = main { onOpen(this) }

    override fun onFrame(pipe: Pipe, type: Int, data: ByteBuffer) {
        if (type != DATA && type != NEWS) return
        val bytes = ByteArray(data.remaining()).also { data.get(it) }
        if (type == NEWS) return onNews(this, bytes)
        val message = Message.read(bytes)
        main { onMessage(this, message) }
    }

    override fun onClosed(pipe: Pipe) = finish()

    private fun finish() {
        if (done.compareAndSet(false, true)) main { onClosed(this) }
    }

    private companion object {
        const val DATA = 1
        const val LAST = 2
        const val NEWS = 3
    }
}
