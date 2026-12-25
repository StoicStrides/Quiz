package app.quid.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/** Goes up whenever phones with the old number couldn't follow the new one. */
const val VERSION = 5

/** Points at one opening of one question, so that a buzz that arrives late can't count for the next one. */
data class Turn(val game: Int, val question: Int, val go: Int)

enum class Stage { LOBBY, OPEN, HELD, SHOWN, OVER, BONUS, MARKED }

enum class Refusal { FULL, DIFFERENT_VERSION, REMOVED, CLOSED }

/** A player. [streak] is how many they've just got in a row. */
data class Seat(val key: String, val name: String, val score: Int, val here: Boolean, val streak: Int = 0)

/** Everything that a phone needs to draw the game. The right answer is only in it once it's been decided. */
data class View(
    /** The number that players look for when they join. */
    val number: Int,
    val you: String,
    val host: String,
    val seats: List<Seat>,
    val stage: Stage = Stage.LOBBY,
    val turn: Turn = Turn(0, 0, 0),
    val total: Int = 0,
    val limitMs: Long? = null,
    val leftMs: Long? = null,
    val answerMs: Long = 0,
    val holder: String? = null,
    val id: String = "",
    val category: Category = Category.GENERAL,
    val level: Level = Level.EASY,
    val text: String = "",
    val form: Form = Form.CHOICE,
    val options: List<String> = emptyList(),
    val matches: List<String> = emptyList(),
    val claim: String? = null,
    val range: IntRange? = null,
    val picks: Map<String, Reply?> = emptyMap(),
    /** These say what was right, once it's over. */
    val right: Int? = null,
    val places: List<Int> = emptyList(),
    val answer: String = "",
    val winner: String? = null,
    /** Who else buzzed for the question that [holder] is answering, and how many milliseconds later. */
    val behind: Map<String, Long> = emptyMap(),
    /** What the host has called this game, or nothing if it goes by its number. */
    val title: String = "",
    /** The picture on its coin, or 0 for the number. */
    val picture: Int = 0,
    /** How many points this question is for. */
    val worth: Int = 1,
    /** The mini-game that's on, how everyone who's finished did, and what they got for it once it's over. */
    val bonus: Bonus? = null,
    val marks: Map<String, Int> = emptyMap(),
    val points: Map<String, Int> = emptyMap(),
    /** For the end of the game. */
    val awards: List<Award> = emptyList(),
) {
    val hosting: Boolean get() = you == host
    fun name(key: String?): String = seats.firstOrNull { it.key == key }?.name ?: "Someone"
}

/** What phones say to each other. */
sealed interface Message {
    // From a guest.
    data class Hello(val version: Int, val id: String, val name: String, val seen: Seen) : Message
    data class Buzz(val turn: Turn, val reactionMs: Long) : Message
    data class Answer(val turn: Turn, val reply: Reply) : Message
    data class Pass(val turn: Turn) : Message
    data class Pong(val stamp: Long) : Message
    data class Mark(val turn: Turn, val mark: Int) : Message

    // From the host.
    data class Table(val view: View) : Message
    data class Ping(val stamp: Long) : Message
    data class No(val why: Refusal) : Message

    fun bytes(): ByteArray = ByteArrayOutputStream().also { DataOutputStream(it).put(this) }.toByteArray()

    companion object {
        /** Throws [IOException] for anything that isn't a message. */
        fun read(bytes: ByteArray): Message = try {
            DataInputStream(ByteArrayInputStream(bytes)).message()
        } catch (e: RuntimeException) {
            throw IOException("not a message", e)
        }
    }
}

private fun DataOutputStream.put(m: Message) {
    when (m) {
        is Message.Hello -> {
            writeByte(1)
            writeInt(m.version)
            writeUTF(m.id)
            writeUTF(m.name)
            // Nine bytes each, so even ten thousand of them cross in a few seconds.
            val known = m.seen.filterKeys { it.length == 10 && it.toLongOrNull(16) != null }
            writeInt(known.size)
            for ((id, time) in known) {
                val n = id.toLong(16)
                writeByte((n shr 32).toInt())
                writeInt(n.toInt())
                writeInt((time / 60_000).toInt())
            }
        }
        is Message.Buzz -> { writeByte(2); put(m.turn); writeLong(m.reactionMs) }
        is Message.Answer -> { writeByte(3); put(m.turn); put(m.reply) }
        is Message.Pass -> { writeByte(4); put(m.turn) }
        is Message.Pong -> { writeByte(5); writeLong(m.stamp) }
        is Message.Table -> { writeByte(6); put(m.view) }
        is Message.Ping -> { writeByte(7); writeLong(m.stamp) }
        is Message.No -> { writeByte(8); writeByte(m.why.ordinal) }
        is Message.Mark -> { writeByte(9); put(m.turn); writeInt(m.mark) }
    }
}

private fun DataInputStream.message(): Message = when (val type = readByte().toInt()) {
    1 -> {
        val version = readInt()
        // Another version may say the rest differently, and it's about to be turned away.
        if (version != VERSION) Message.Hello(version, "", "", emptyMap()) else {
            val id = readUTF()
            val name = readUTF()
            val count = readInt()
            if (count !in 0..100_000) throw IOException("too many")
            val seen = HashMap<String, Long>(count * 2)
            repeat(count) {
                val n = (readUnsignedByte().toLong() shl 32) or (readInt().toLong() and 0xffffffffL)
                seen[n.toString(16).padStart(10, '0')] = readInt() * 60_000L
            }
            Message.Hello(version, id, name, seen)
        }
    }
    2 -> Message.Buzz(turn(), readLong())
    3 -> Message.Answer(turn(), reply() ?: throw IOException("no answer"))
    4 -> Message.Pass(turn())
    5 -> Message.Pong(readLong())
    6 -> Message.Table(view())
    7 -> Message.Ping(readLong())
    8 -> Message.No(Refusal.entries[readByte().toInt()])
    9 -> Message.Mark(turn(), readInt())
    else -> throw IOException("unknown message $type")
}

private fun DataOutputStream.put(t: Turn) { writeInt(t.game); writeShort(t.question); writeShort(t.go) }
private fun DataInputStream.turn() = Turn(readInt(), readUnsignedShort(), readUnsignedShort())

private fun DataOutputStream.put(v: View) {
    writeByte(v.number); writeUTF(v.you); writeUTF(v.host)
    writeByte(v.seats.size)
    for (s in v.seats) { writeUTF(s.key); writeUTF(s.name); writeShort(s.score); writeBoolean(s.here); writeByte(s.streak.coerceAtMost(100)) }
    writeByte(v.stage.ordinal); put(v.turn); writeShort(v.total)
    writeLong(v.limitMs ?: -1); writeLong(v.leftMs ?: -1); writeLong(v.answerMs)
    writeUTF(v.holder.orEmpty()); writeUTF(v.id); writeByte(v.category.ordinal); writeByte(v.level.ordinal); writeUTF(v.text)
    writeByte(v.form.ordinal); put(v.options); put(v.matches); writeUTF(v.claim.orEmpty())
    writeInt(v.range?.first ?: 0); writeInt(v.range?.last ?: -1)
    writeByte(v.picks.size)
    for ((player, reply) in v.picks) { writeUTF(player); put(reply) }
    writeByte(v.right ?: -1); putPlaces(v.places); writeUTF(v.answer); writeUTF(v.winner.orEmpty())
    writeByte(v.behind.size)
    for ((player, ms) in v.behind) { writeUTF(player); writeInt(ms.coerceIn(0, 600_000).toInt()) }
    writeUTF(v.title); writeByte(v.picture); writeByte(v.worth)
    writeByte(v.bonus?.mini?.ordinal ?: -1)
    v.bonus?.let { b ->
        writeInt(b.seed); writeByte(b.duels.size)
        for (d in b.duels) { writeUTF(d.text); writeUTF(d.a); writeUTF(d.b); writeByte(d.first) }
    }
    put(v.marks); put(v.points)
    writeByte(v.awards.size)
    for (a in v.awards) { writeByte(a.prize.ordinal); writeUTF(a.player); writeInt(a.value) }
}

private fun DataOutputStream.put(those: Map<String, Int>) { writeByte(those.size); for ((player, n) in those) { writeUTF(player); writeInt(n) } }
private fun DataInputStream.numbers() = List(readUnsignedByte()) { readUTF() to readInt() }.toMap()
private fun DataOutputStream.put(those: List<String>) { writeByte(those.size); those.forEach(::writeUTF) }
private fun DataOutputStream.putPlaces(those: List<Int>) { writeByte(those.size); those.forEach(::writeByte) }
private fun DataInputStream.texts() = List(readUnsignedByte()) { readUTF() }
private fun DataInputStream.places() = List(readUnsignedByte()) { readByte().toInt() }

private fun DataOutputStream.put(reply: Reply?) = when (reply) {
    null -> writeByte(0)
    is Reply.Pick -> { writeByte(1); writeByte(reply.option) }
    is Reply.Words -> { writeByte(2); writeUTF(reply.text.take(80)) }
    is Reply.Number -> { writeByte(3); writeInt(reply.value) }
    is Reply.Places -> { writeByte(4); putPlaces(reply.places) }
}

private fun DataInputStream.reply(): Reply? = when (val type = readByte().toInt()) {
    0 -> null
    1 -> Reply.Pick(readByte().toInt())
    2 -> Reply.Words(readUTF())
    3 -> Reply.Number(readInt())
    4 -> Reply.Places(places())
    else -> throw IOException("unknown answer $type")
}

private fun DataInputStream.view(): View {
    fun time() = readLong().takeIf { it >= 0 }
    fun key() = readUTF().ifEmpty { null }
    fun option() = readByte().toInt().takeIf { it >= 0 }
    return View(
        number = readUnsignedByte(), you = readUTF(), host = readUTF(),
        seats = List(readUnsignedByte()) { Seat(readUTF(), readUTF(), readUnsignedShort(), readBoolean(), readByte().toInt()) },
        stage = Stage.entries[readByte().toInt()], turn = turn(), total = readUnsignedShort(),
        limitMs = time(), leftMs = time(), answerMs = readLong(),
        holder = key(), id = readUTF(), category = Category.entries[readByte().toInt()],
        level = Level.entries[readByte().toInt()], text = readUTF(),
        form = Form.entries[readByte().toInt()], options = texts(), matches = texts(), claim = key(),
        range = (readInt()..readInt()).takeIf { !it.isEmpty() },
        picks = List(readUnsignedByte()) { readUTF() to reply() }.toMap(),
        right = option(), places = places(), answer = readUTF(), winner = key(),
        behind = List(readUnsignedByte()) { readUTF() to readInt().toLong() }.toMap(), title = readUTF(),
        picture = readUnsignedByte(), worth = readByte().toInt(),
        bonus = readByte().toInt().takeIf { it >= 0 }?.let { mini -> Bonus(Mini.entries[mini], readInt(), List(readUnsignedByte()) { Duel(readUTF(), readUTF(), readUTF(), readByte().toInt()) }) },
        marks = numbers(), points = numbers(), awards = List(readUnsignedByte()) { Award(Prize.entries[readByte().toInt()], readUTF(), readInt()) },
    )
}
