package app.quid

import android.content.Context
import app.quid.core.Category
import app.quid.core.Form
import app.quid.core.Level
import app.quid.core.Mini
import app.quid.core.Question
import java.io.File

/** How to play: alone, or with buzzers on this phone's game or someone else's. */
enum class Way(val title: String) { SOLO("Solo"), HOST("Host"), JOIN("Join") }

/** What was chosen on the first screen, and in the settings. */
data class Choices(
    val count: Int = 10,
    /** Seconds for each question, or 0 for no limit. */
    val seconds: Int = 20,
    val categories: Set<Category> = Category.entries.toSet(),
    val levels: Set<Level> = Level.entries.toSet(),
    /** The ways of answering that can come up. */
    val forms: Set<Form> = Form.entries.toSet(),
    val way: Way = Way.SOLO,
    /** Whether Quid reads a game for one out loud, and listens for the answers. */
    val aloud: Boolean = false,
    val speaker: Speaker = Speaker.MAX,
    val pace: Pace = Pace.NORMAL,
    /** Whether it can be talked over, which means that the microphone is on while it's reading. */
    val cutIn: Boolean = true,
    /** What a game on this phone is called. With nothing here, it goes by its number. */
    val title: String = "",
    /** What's on its coin: 0 for the number, or a place in [PICTURES] and the subjects before them. */
    val picture: Int = 0,
    /** The mini-games that can come up between rounds. */
    val minis: Set<Mini> = Mini.entries.toSet(),
    /** Whether there's a tune to think to. */
    val music: Boolean = true,
    /** What the other players see. */
    val name: String = "",
    /** 0 is off, 1 is light and 2 is full. */
    val vibration: Int = 2,
    val sounds: Boolean = true,
    /** What this phone's buzzer sounds like. */
    val horn: Horn = Horn.BUZZ,
    val style: Style = Style(),
) {
    val handsFree: Boolean get() = aloud && way == Way.SOLO

    /** Matching pairs out loud would be a memory test, so that one needs a screen. */
    val playable: Set<Form> get() = if (handsFree) forms - Form.PAIRS else forms
    /** Only one of them can be played by voice. */
    val playableMinis: Set<Mini> get() = if (handsFree) minis intersect setOf(Mini.FIRST) else minis
}

/** Everything that Quid keeps. It's all in the app's own private folder on this phone. */
class Store(private val context: Context) {
    private val prefs = context.getSharedPreferences("choices", Context.MODE_PRIVATE)
    private val seenFile = File(context.filesDir, "seen.txt")
    private val removedFile = File(context.filesDir, "removed.txt")

    /** How many more claims have been true than false. */
    var truths: Int
        get() = prefs.getInt("truths", 0)
        set(value) = prefs.edit().putInt("truths", value).apply()

    var choices: Choices
        get() {
            val codes = prefs.getStringSet("categories", null)
            return Choices(
                count = prefs.getInt("count", 10),
                seconds = prefs.getInt("seconds", 20),
                categories = Category.entries.filter { codes == null || it.code in codes }.toSet(),
                levels = prefs.getStringSet("levels", null).let { chosen -> Level.entries.filter { chosen == null || it.name in chosen }.toSet() },
                forms = prefs.getStringSet("forms", null).let { chosen -> Form.entries.filter { chosen == null || it.name in chosen }.toSet() },
                aloud = prefs.getBoolean("aloud", false),
                speaker = pick("speaker", Speaker.MAX),
                pace = pick("pace", Pace.NORMAL),
                cutIn = prefs.getBoolean("cutIn", true),
                title = prefs.getString("title", null).orEmpty(),
                picture = prefs.getInt("picture", 0),
                minis = prefs.getStringSet("minis", null).let { chosen -> Mini.entries.filter { chosen == null || it.name in chosen }.toSet() },
                music = prefs.getBoolean("music", true),
                way = Way.entries.getOrElse(prefs.getInt("way", 0)) { Way.SOLO },
                name = prefs.getString("name", null).orEmpty(),
                vibration = prefs.getInt("vibration", 2),
                sounds = prefs.getBoolean("sounds", true),
                horn = pick("horn", Horn.BUZZ),
                style = Style().run {
                    Style(
                        pick("mode", mode), pick("palette", palette), prefs.getFloat("hue", hue), pick("fill", fill), pick("backdrop", backdrop), pick("metal", metal),
                        pick("moves", moves), pick("shower", shower), pick("corners", corners), pick("letters", letters),
                    )
                },
            )
        }
        set(value) = prefs.edit()
            .putInt("count", value.count)
            .putInt("seconds", value.seconds)
            .putStringSet("categories", value.categories.map { it.code }.toSet())
            .putStringSet("levels", value.levels.map { it.name }.toSet())
            .putStringSet("forms", value.forms.map { it.name }.toSet())
            .putBoolean("aloud", value.aloud)
            .putString("speaker", value.speaker.name)
            .putString("pace", value.pace.name)
            .putBoolean("cutIn", value.cutIn)
            .putString("title", value.title)
            .putInt("picture", value.picture)
            .putStringSet("minis", value.minis.map { it.name }.toSet())
            .putBoolean("music", value.music)
            .putInt("way", value.way.ordinal)
            .putString("name", value.name)
            .putInt("vibration", value.vibration)
            .putBoolean("sounds", value.sounds)
            .putString("horn", value.horn.name)
            .apply { value.style.run { listOf("mode" to mode, "palette" to palette, "fill" to fill, "backdrop" to backdrop, "metal" to metal, "moves" to moves, "shower" to shower, "corners" to corners, "letters" to letters) }.forEach { (key, chosen) -> putString(key, chosen.name) } }
            .putFloat("hue", value.style.hue)
            .apply()

    /** What was chosen before, or [usual] if that's gone or was never chosen. */
    private inline fun <reified T : Enum<T>> pick(key: String, usual: T): T =
        enumValues<T>().firstOrNull { it.name == prefs.getString(key, null) } ?: usual

    fun questions(): List<Question> =
        context.assets.open("questions.tsv").bufferedReader().useLines { Question.read(it) } + context.assets.open("sets.tsv").bufferedReader().useLines { Question.readSets(it) }

    /** Whatever isn't said the way it's written, from questions/speak.py. */
    fun aloud(): Map<String, String> = context.assets.open("aloud.tsv").bufferedReader().useLines { lines ->
        lines.associate { it.substringBefore('\t') to it.substringAfter('\t') }
    }

    /** When each question was last seen. A line is added each time, so nothing is lost if the phone dies. */
    fun seen(): Map<String, Long> = lines(seenFile).mapNotNull { line ->
        line.split(' ').takeIf { it.size == 2 }?.let { (id, time) -> time.toLongOrNull()?.let { id to it } }
    }.toMap()

    fun addSeen(id: String, time: Long) = seenFile.appendText("$id $time\n")

    fun forgetSeen() {
        seenFile.delete()
    }

    fun removed(): Set<String> = lines(removedFile).toSet()

    fun keepRemoved(ids: Set<String>) = removedFile.writeText(ids.joinToString("") { "$it\n" })

    private fun lines(file: File) = if (file.exists()) file.readLines().filter { it.isNotBlank() } else emptyList()
}
