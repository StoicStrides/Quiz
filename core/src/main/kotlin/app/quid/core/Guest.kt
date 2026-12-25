package app.quid.core

/** A phone in someone else's game. It shows what the host says, and tells the host what its player does. */
class Guest(
    private val id: String,
    private val name: String,
    private val seen: () -> Seen,
    private val onView: (View) -> Unit,
    private val onRefused: (Refusal) -> Unit,
) {
    private var wire: Wire? = null
    var view: View? = null
        private set
    val connected: Boolean get() = wire != null

    fun open(wire: Wire) {
        this.wire = wire
        wire.send(Message.Hello(VERSION, id, name, seen()))
    }

    fun hear(from: Wire, message: Message) {
        if (from !== wire) return
        when (message) {
            is Message.Table -> message.view.let { view = it; onView(it) }
            is Message.Ping -> from.send(Message.Pong(message.stamp))
            is Message.No -> {
                // With a different version, there might be an update to pass on first.
                if (message.why == Refusal.DIFFERENT_VERSION) wire = null else leave()
                onRefused(message.why)
            }
            else -> {}
        }
    }

    /** Whether it was this game's connection that closed, and not an older one. */
    fun lost(from: Wire): Boolean = (from === wire).also { if (it) wire = null }

    fun buzz(turn: Turn, reactionMs: Long) = send(Message.Buzz(turn, reactionMs))
    fun answer(turn: Turn, reply: Reply) = send(Message.Answer(turn, reply))
    fun pass(turn: Turn) = send(Message.Pass(turn))
    fun mark(turn: Turn, mark: Int) = send(Message.Mark(turn, mark))

    fun leave() {
        wire?.close()
        wire = null
    }

    private fun send(message: Message) {
        wire?.send(message)
    }
}
