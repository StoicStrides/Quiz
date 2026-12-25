package app.quid.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.Inflater

/*
 * Passing a new version of Quid from phone to phone, so that only one of them has to download it. When two phones connect, each
 * says which version it has. The one that's behind can ask for the pieces it's missing. Most of Quid is the voice, which
 * hardly ever changes, so that's a small part of the whole.
 *
 * This is apart from the game's own messages, because it has to work between any two versions. What's sent can be added to, but
 * never changed.
 */

/** Something that these messages can be sent through. */
fun interface Courier { fun news(bytes: ByteArray) }

/** What it needs from the phone it's on. */
interface Shop {
    val build: Int
    val version: String
    /** The app itself, as it was installed. */
    fun file(): File?
    /** Somewhere to put a new one together. */
    val dir: File
    /** What's wrong with [file] if it isn't really Quid's version [build], signed with the same key. */
    fun check(file: File, build: Int): String?
}

/** A newer version, [from] somebody's phone. */
data class Update(
    val build: Int, val version: String, val from: String, val stage: Stage,
    /** How many bytes have to be sent, once that's known, and how many have been. */
    val needed: Long = 0, val got: Long = 0,
    val file: File? = null, val problem: String? = null,
) {
    enum class Stage { OFFERED, GETTING, WAITING, READY, FAILED }
}

/** [behind] is whose phones have an older version than this one. */
data class Exchange(val update: Update? = null, val behind: Set<String> = emptySet())

/** Everything happens on [run], one thing at a time. */
class Updater(
    private val shop: Shop,
    private val run: (() -> Unit) -> Unit,
    private val now: () -> Long,
    private val tell: (Exchange) -> Unit,
) {
    private class Peer(val build: Int, val version: String, val who: String)
    private class Stock(val file: File, val sha: ByteArray, val chunks: List<Chunk>, val offsets: LongArray)

    private class Job(val build: Int, val version: String, val who: String) {
        var source: Courier? = null
        var sha: ByteArray? = null
        val list = ArrayList<Chunk>()
        var assembly: Assembly? = null
        val asked = HashMap<Int, Long>()
        var listAt = 0L
        var needed = 0L
        var bad = 0
        var file: File? = null
        var problem: String? = null
    }

    private val peers = LinkedHashMap<Courier, Peer>()
    private var stock: Stock? = null
    private var job: Job? = null
    private var told: Exchange? = null

    init { run(::restore) }

    // --- Connections coming and going ---

    fun open(to: Courier, who: String) = run { to.news(message(HAVE) { writeInt(shop.build); writeUTF(shop.version); writeUTF(who) }) }

    fun lost(from: Courier) = run {
        peers -= from
        job?.let { if (it.source === from) { it.source = null; seek(it) } }
        publish()
    }

    fun hear(from: Courier, bytes: ByteArray) = run {
        // Whatever else a later version might say can be ignored, and so can nonsense.
        runCatching { DataInputStream(ByteArrayInputStream(bytes)).read(from) }
        publish()
    }

    private fun DataInputStream.read(from: Courier) {
        when (readByte().toInt()) {
            HAVE -> {
                val it = Peer(readInt(), readUTF().take(20), readUTF().take(40))
                peers[from] = it
                // They'll probably want it, and this takes a few seconds.
                if (it.build < shop.build) stock()
                job?.let(::seek)
            }
            ASK_LIST -> {
                val s = stock() ?: return
                val first = readInt()
                if (first !in s.chunks.indices) return
                val some = s.chunks.subList(first, minOf(first + 3_000, s.chunks.size))
                from.news(message(LIST) {
                    writeInt(s.chunks.size); writeInt(first); write(s.sha); writeShort(some.size)
                    for (c in some) { writeShort(c.length); write(c.hash) }
                })
            }
            LIST -> {
                val j = job?.takeIf { it.source === from && it.assembly == null && it.problem == null } ?: return
                val total = readInt()
                val first = readInt()
                val sha = ByteArray(32).also(::readFully)
                if (total !in 1..200_000) return fail(j, "That didn’t make sense. Try again.")
                if (j.sha?.contentEquals(sha) != true) { j.sha = sha; j.list.clear() }
                if (first != j.list.size) return askList(j)
                repeat(readUnsignedShort()) { j.list += Chunk(readUnsignedShort(), ByteArray(Chunks.HASH_BYTES).also(::readFully)) }
                if (j.list.size < total) askList(j) else if (j.list.size == total) assemble(j) else fail(j, "That didn’t make sense. Try again.")
            }
            ASK -> {
                val s = stock() ?: return
                val wanted = List(readUnsignedByte()) { readInt() }.filter { it in s.chunks.indices }
                RandomAccessFile(s.file, "r").use { file ->
                    for (i in wanted) {
                        val data = ByteArray(s.chunks[i].length)
                        file.seek(s.offsets[i]); file.readFully(data)
                        val small = Chunks.pack(data)
                        from.news(message(PIECE) { writeInt(i); writeBoolean(small != null); write(small ?: data) })
                    }
                }
            }
            PIECE -> {
                val j = job?.takeIf { it.source === from } ?: return
                val a = j.assembly ?: return
                val i = readInt()
                val data = if (readBoolean()) Chunks.unpack(readBytes()) else readBytes()
                j.asked -= i
                if (!a.put(i, data) && ++j.bad > 8) return fail(j, "It didn’t arrive in one piece. Try again.")
                if (a.done) finish(j) else ask(j)
            }
        }
    }

    // --- Getting it ---

    /** Somebody has said yes to what was offered. */
    fun get() = run {
        val best = peers.values.filter { it.build > shop.build }.maxByOrNull { it.build }
        val had = job
        if (best != null && (had == null || had.problem != null || had.build < best.build)) job = Job(best.build, best.version, best.who).also(::seek)
        publish()
    }

    /** Gives up. What has arrived so far is kept, in case they change their mind. */
    fun stop() = run { if (job?.file == null) job = null; publish() }

    /** Every second or so: asks again for anything that never came. */
    fun tick() = run {
        val j = job
        if (j?.source != null && j.problem == null && j.file == null) {
            if (j.assembly == null) { if (now() - j.listAt > 25_000) askList(j) }
            else if (j.asked.values.any { now() - it > 25_000 }) { j.asked.clear(); ask(j) }
        }
    }

    /** Finds somebody to get it from. */
    private fun seek(j: Job) {
        if (j.source != null || j.file != null || j.problem != null) return
        j.source = peers.entries.firstOrNull { it.value.build == j.build }?.key ?: return
        j.asked.clear()
        if (j.assembly == null) askList(j) else ask(j)
    }

    private fun askList(j: Job) {
        j.listAt = now()
        j.source?.news(message(ASK_LIST) { writeInt(j.list.size) })
    }

    private fun assemble(j: Job) {
        val part = File(shop.dir, "${j.build}.part")
        shop.dir.mkdirs()
        val size = j.list.sumOf { it.length.toLong() }
        // Android needs room for a copy as well, while it installs it.
        if (shop.dir.usableSpace + part.length() < size * 2 + (50 shl 20)) return fail(j, "There isn’t enough room. Free up about ${(size * 2 / 100_000_000 + 1) / 10f} GB and try again.")
        publish()
        val a = Assembly(part, j.list)
        a.prepare(shop.file())
        j.assembly = a
        j.needed = a.missingBytes
        if (a.done) finish(j) else ask(j)
    }

    private fun ask(j: Job) {
        val more = j.assembly!!.next(WINDOW - j.asked.size, j.asked.keys)
        if (more.isEmpty()) return
        for (i in more) j.asked[i] = now()
        j.source?.news(message(ASK) { writeByte(more.size); more.forEach(::writeInt) })
    }

    private fun finish(j: Job) {
        val part = File(shop.dir, "${j.build}.part")
        publish()
        val wrong = if (!Chunks.sha256(part).contentEquals(j.sha)) "It didn’t arrive in one piece. Try again." else shop.check(part, j.build)
        if (wrong != null) { part.delete(); return fail(j, wrong) }
        val whole = File(shop.dir, "${j.build}.apk")
        part.renameTo(whole)
        j.file = whole
    }

    private fun fail(j: Job, why: String) { j.problem = why; j.source = null }

    /** Something that was fetched last time, and hasn't been installed. */
    private fun restore() {
        for (f in shop.dir.listFiles().orEmpty()) {
            val build = f.nameWithoutExtension.toIntOrNull() ?: 0
            if (build <= shop.build) f.delete()
            else if (f.extension == "apk") {
                if (shop.check(f, build) != null) f.delete()
                else if (build > (job?.build ?: 0)) job = Job(build, "", "").also { it.file = f }
            }
        }
        publish()
    }

    private fun stock(): Stock? = stock ?: shop.file()?.let { file ->
        val chunks = ArrayList<Chunk>()
        val offsets = ArrayList<Long>()
        val sha = Chunks.scan(file) { at, c -> offsets += at; chunks += c }
        Stock(file, sha, chunks, offsets.toLongArray()).also { stock = it }
    }

    private fun publish() {
        val best = peers.values.filter { it.build > shop.build }.maxByOrNull { it.build }
        val j = job?.takeIf { best == null || it.build >= best.build }
        val update = when {
            j == null -> best?.let { Update(it.build, it.version, it.who, Update.Stage.OFFERED) }
            j.problem != null -> Update(j.build, j.version, j.who, Update.Stage.FAILED, problem = j.problem)
            j.file != null -> Update(j.build, j.version, j.who, Update.Stage.READY, file = j.file)
            else -> Update(j.build, j.version, j.who, if (j.source == null) Update.Stage.WAITING else Update.Stage.GETTING, j.needed, j.needed - (j.assembly?.missingBytes ?: j.needed))
        }
        val all = Exchange(update, peers.values.filter { it.build < shop.build }.map { it.who }.toSet())
        if (all != told) { told = all; tell(all) }
    }

    private fun message(type: Int, what: DataOutputStream.() -> Unit) = ByteArrayOutputStream().also { DataOutputStream(it).apply { writeByte(type) }.what() }.toByteArray()

    private companion object {
        const val HAVE = 1
        const val ASK_LIST = 2
        const val LIST = 3
        const val ASK = 4
        const val PIECE = 5
        /** Enough on the way at once to keep the connection busy, without holding up a game. */
        const val WINDOW = 5
    }
}

// --- Pieces. This part comes from Homing. ---

/** One piece of an app file: its length and the first 16 bytes of its SHA-256. */
class Chunk(val length: Int, val hash: ByteArray)

/**
 * Splits a file where its content says to (a rolling hash), not at fixed positions, so two versions of an
 * app split into mostly the same pieces even when something in the middle grew. The phone being updated
 * already has most pieces inside the version it's running, and only the rest are sent.
 */
object Chunks {
    const val MIN = 8 * 1024
    const val MAX = 56 * 1024
    const val HASH_BYTES = 16
    private const val MASK = (1L shl 15) - 1

    /** Fixed for good: both phones must split alike whatever version they're on. */
    private val GEAR = LongArray(256).also { table ->
        var s = 0x486F6D696E6731L
        for (i in table.indices) {
            s += -0x61c8864680b583ebL
            var z = s
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
            table[i] = z xor (z ushr 31)
        }
    }

    /** [data] compressed, or null if that wouldn't make it smaller. */
    fun pack(data: ByteArray): ByteArray? {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        try {
            deflater.setInput(data)
            deflater.finish()
            val out = ByteArray(data.size)
            val n = deflater.deflate(out)
            return if (deflater.finished() && n < data.size) out.copyOf(n) else null
        } finally {
            deflater.end()
        }
    }

    /** Undoes [pack]; never gives more than one piece can hold, whatever was sent. */
    fun unpack(packed: ByteArray): ByteArray {
        val inflater = Inflater(true)
        try {
            inflater.setInput(packed)
            val out = ByteArray(MAX)
            var n = 0
            while (n < MAX && !inflater.finished()) {
                val got = inflater.inflate(out, n, MAX - n)
                if (got == 0) break
                n += got
            }
            return out.copyOf(n)
        } finally {
            inflater.end()
        }
    }

    fun hash(bytes: ByteArray, from: Int = 0, length: Int = bytes.size): ByteArray =
        MessageDigest.getInstance("SHA-256").apply { update(bytes, from, length) }.digest().copyOf(HASH_BYTES)

    /** Calls [each] with every piece of [file] in order; returns the whole file's SHA-256. */
    fun scan(file: File, each: (offset: Long, chunk: Chunk) -> Unit): ByteArray {
        val whole = MessageDigest.getInstance("SHA-256")
        val piece = ByteArray(MAX)
        var n = 0
        var offset = 0L
        var h = 0L
        fun cut() {
            whole.update(piece, 0, n)
            each(offset, Chunk(n, hash(piece, 0, n)))
            offset += n
            n = 0
            h = 0
        }
        file.inputStream().use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                for (i in 0 until read) {
                    val b = buffer[i]
                    piece[n++] = b
                    h = (h shl 1) + GEAR[b.toInt() and 0xff]
                    // The high bits depend on the last 64 bytes; the low ones on only a few.
                    if (n == MAX || (n >= MIN && ((h ushr 40) and MASK) == 0L)) cut()
                }
            }
        }
        if (n > 0) cut()
        return whole.digest()
    }

    fun sha256(file: File): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest()
    }
}

/**
 * Builds a new version in [part] from pieces already on this phone and pieces sent. Every piece is checked
 * as it's written, so an interrupted download picks up where it left off.
 */
class Assembly(private val part: File, private val chunks: List<Chunk>) {
    private val offsets = LongArray(chunks.size + 1).also { for (i in chunks.indices) it[i + 1] = it[i] + chunks[i].length }
    private val missing = sortedSetOf<Int>()
    val size get() = offsets.last()
    val missingBytes get() = missing.sumOf { chunks[it].length.toLong() }
    val done get() = missing.isEmpty()

    /** Fills in what's already here: from an earlier attempt, and from [base], the installed version. */
    fun prepare(base: File?) {
        missing.clear()
        val local = HashMap<String, Pair<Long, Int>>()
        if (base != null && base.exists()) Chunks.scan(base) { offset, c -> local.putIfAbsent(key(c.hash), offset to c.length) }
        RandomAccessFile(part, "rw").use { out ->
            val had = out.length()
            if (had != size) out.setLength(size)
            val source = base?.takeIf { it.exists() }?.let { RandomAccessFile(it, "r") }
            source.use {
                val buffer = ByteArray(Chunks.MAX)
                for (i in chunks.indices) {
                    val c = chunks[i]
                    if (offsets[i + 1] <= had) {
                        out.seek(offsets[i])
                        out.readFully(buffer, 0, c.length)
                        if (Chunks.hash(buffer, 0, c.length).contentEquals(c.hash)) continue
                    }
                    val at = local[key(c.hash)]
                    if (at != null && at.second == c.length && source != null) {
                        source.seek(at.first)
                        source.readFully(buffer, 0, c.length)
                        if (Chunks.hash(buffer, 0, c.length).contentEquals(c.hash)) {
                            out.seek(offsets[i])
                            out.write(buffer, 0, c.length)
                            continue
                        }
                    }
                    missing += i
                }
            }
        }
    }

    /** The next pieces to ask for, leaving out those already [asked] for. */
    fun next(count: Int, asked: Set<Int>): List<Int> = missing.asSequence().filter { it !in asked }.take(count).toList()

    /** Writes a piece that arrived; false if it isn't the one expected. */
    fun put(index: Int, data: ByteArray): Boolean {
        val c = chunks.getOrNull(index) ?: return false
        if (index !in missing) return true
        if (data.size != c.length || !Chunks.hash(data).contentEquals(c.hash)) return false
        RandomAccessFile(part, "rw").use { it.seek(offsets[index]); it.write(data) }
        missing -= index
        return true
    }

    private fun key(hash: ByteArray) = String(hash, Charsets.ISO_8859_1)
}
