package app.quid

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.quid.core.Game
import app.quid.core.Move
import app.quid.core.Picker
import app.quid.core.Question
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Holds the game that's being played and everything the screens show. */
class QuidModel(app: Application, private val disk: CoroutineDispatcher) : AndroidViewModel(app) {
    constructor(app: Application) : this(app, Dispatchers.IO.limitedParallelism(1))

    private val store = Store(app)
    private var packs by mutableStateOf<Packs?>(null)
    var seen by mutableStateOf(emptyMap<String, Long>())
        private set

    var choices by mutableStateOf(store.choices)
        private set
    var removed by mutableStateOf(emptySet<String>())
        private set
    var game by mutableStateOf<Game?>(null)
        private set

    private class Packs(val checked: List<Question>, val extra: List<Question>)

    init {
        Feel.start(app)
        feel(choices)
        viewModelScope.launch {
            val (read, before) = withContext(disk) {
                Packs(store.pack("checked"), store.pack("extra")) to (store.seen() to store.removed())
            }
            seen = before.first
            removed = before.second
            packs = read
        }
    }

    val ready: Boolean get() = packs != null
    val checkedCount: Int get() = packs?.checked?.size ?: 0
    val extraCount: Int get() = packs?.extra?.size ?: 0

    val pool: List<Question>
        get() = packs?.run { if (choices.extra) checked + extra else checked }.orEmpty()
            .filter { it.category in choices.categories && it.id !in removed }

    /** How many questions are left that this phone hasn't shown yet. */
    val unseen: Int get() = pool.count { it.id !in seen }
    val seenAny: Boolean get() = seen.isNotEmpty()

    private fun feel(value: Choices) {
        Feel.vibration = value.vibration
        Feel.sounds = value.sounds
        Feel.horn = value.horn
    }

    fun choose(value: Choices) {
        choices = value
        feel(value)
        viewModelScope.launch(disk) { store.choices = value }
    }

    fun start() {
        val questions = Picker().pick(pool, choices.count, listOf(seen))
        if (questions.isEmpty()) return
        game = Game(questions, listOf(ME), choices.seconds.takeIf { it > 0 }?.times(1000L))
        remember()
    }

    fun play(move: Move) {
        val before = game ?: return
        val after = before.after(move)
        if (after === before) return
        game = after
        if (after.index != before.index && !after.over) remember()
    }

    fun leave() {
        game = null
    }

    /** Notes the question as soon as it's on the screen, so it won't come back even if the game is stopped. */
    private fun remember() = saw(game!!.asked.question.id)

    fun saw(id: String) {
        val now = System.currentTimeMillis()
        seen = seen + (id to now)
        viewModelScope.launch(disk) { store.addSeen(id, now) }
    }

    fun forgetSeen() {
        seen = emptyMap()
        viewModelScope.launch(disk) { store.forgetSeen() }
    }

    fun setRemoved(id: String, gone: Boolean) {
        val now = if (gone) removed + id else removed - id
        removed = now
        viewModelScope.launch(disk) { store.keepRemoved(now) }
    }

    fun restoreRemoved() {
        removed = emptySet()
        viewModelScope.launch(disk) { store.keepRemoved(emptySet()) }
    }

    /** The removed questions as text, for passing on to whoever looks after the pack. */
    fun removedAsText(): String = packs?.run { checked + extra }.orEmpty().filter { it.id in removed }
        .joinToString("\n") { "${it.id}  ${it.text}  ${it.answer}" }

    companion object {
        const val ME = "me"
    }
}
