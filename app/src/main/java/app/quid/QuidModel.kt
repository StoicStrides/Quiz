package app.quid

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.quid.core.Game
import app.quid.core.Mini
import app.quid.core.Move
import app.quid.core.Picker
import app.quid.core.Truths
import app.quid.core.Question
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Holds the game that's being played and everything the screens show. */
class QuidModel(app: Application, private val disk: CoroutineDispatcher, private val speech: Speech = Sherpa(app.assets), private val air: Air = Booth(PhoneSockets(app))) : AndroidViewModel(app) {
    constructor(app: Application) : this(app, Dispatchers.IO.limitedParallelism(1))

    private val store = Store(app)
    private var all by mutableStateOf<List<Question>?>(null)
    var seen by mutableStateOf(emptyMap<String, Long>())
        private set

    var choices by mutableStateOf(store.choices)
        private set
    var removed by mutableStateOf(emptySet<String>())
        private set
    var game by mutableStateOf<Game?>(null)
        private set
    /** Whoever is running this game out loud, if anyone is. */
    var quizmaster by mutableStateOf<Quizmaster?>(null)
        private set
    private var sampling: Job? = null
    private val voice by lazy {
        val aloud by lazy(store::aloud)
        Quizmaster(speech, air, { aloud[it] ?: it })
    }

    init {
        Feel.start(app)
        feel(choices)
        viewModelScope.launch {
            val (read, before) = withContext(disk) {
                store.questions() to (store.seen() to store.removed())
            }
            seen = before.first
            removed = before.second
            all = read
        }
    }

    val ready: Boolean get() = all != null
    val total: Int get() = all?.size ?: 0

    val pool: List<Question>
        get() = all.orEmpty().filter { it.category in choices.categories && it.level in choices.levels && it.id !in removed && it.forms.any { form -> form in choices.playable } && !(choices.handsFree && it.needsEyes) }

    /** How many questions are left that this phone hasn't shown yet. */
    val unseen: Int get() = pool.count { it.id !in seen }
    val seenAny: Boolean get() = seen.isNotEmpty()

    private fun feel(value: Choices) {
        Feel.vibration = value.vibration
        Feel.sounds = value.sounds
        Feel.horn = value.horn
        Feel.music = value.music
    }

    fun choose(value: Choices) {
        choices = value
        feel(value)
        viewModelScope.launch(disk) { store.choices = value }
    }

    /** Keeps true and false about even from one game to the next. */
    fun truths() = Truths(store.truths) { store.truths = it }

    fun start() {
        val questions = Picker(truths = truths()).pick(pool, choices.count, listOf(seen), choices.playable)
        if (questions.isEmpty()) return
        if (choices.handsFree) speak { begin() } else quiet()
        val minis = choices.playableMinis
        val breaks = Game.breaks(questions, minis, all.orEmpty(), duels = if (choices.handsFree) SPOKEN_DUELS else Mini.DUELS)
        Feel.warm()
        game = Game(questions, listOf(ME), choices.seconds.takeIf { it > 0 }?.times(1000L), breaks = breaks, grand = minis.isNotEmpty())
        remember()
    }

    fun play(move: Move) {
        val before = game ?: return
        val after = before.after(move)
        if (after === before) return
        game = after
        // A question that's waiting behind a mini-game hasn't been seen yet.
        if (after.rest == null && !after.over && (after.index != before.index || before.rest != null)) remember()
    }

    fun leave() {
        game = null
        quiet()
    }

    /** Gets hold of the voice, with whichever speaker has been chosen. */
    private fun speak(then: Quizmaster.() -> Unit) {
        voice.speaker = choices.speaker
        voice.pace = choices.pace
        voice.cutIn = choices.cutIn
        quizmaster = voice
        voice.then()
    }

    /** Says hello in the voice that's been chosen. */
    fun sample() = speak {
        sampling?.cancel()
        sampling = viewModelScope.launch { withContext(Dispatchers.Default) { sample() } }
    }

    /** Puts the voice away, which frees about a gigabyte of memory. */
    fun quiet() {
        sampling?.cancel()
        quizmaster?.close()
        quizmaster = null
    }

    override fun onCleared() = quiet()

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
    fun removedAsText(): String = all.orEmpty().filter { it.id in removed }
        .joinToString("\n") { "${it.id}  ${it.text}  ${it.answer.ifEmpty { it.items.joinToString(", ") }}" }

    companion object {
        const val ME = "me"
        /** Reading pairs out takes a while, so there are fewer of them. */
        const val SPOKEN_DUELS = 5
    }
}
