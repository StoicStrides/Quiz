package app.quid

import android.content.Context
import app.quid.core.Category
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
    /** Whether to use the questions that nobody has checked as well. */
    val extra: Boolean = false,
    val way: Way = Way.SOLO,
    /** What the other players see. */
    val name: String = "",
    /** 0 is off, 1 is light and 2 is full. */
    val vibration: Int = 2,
    val sounds: Boolean = true,
)

/** Everything that Quid keeps. It's all in the app's own private folder on this phone. */
class Store(private val context: Context) {
    private val prefs = context.getSharedPreferences("choices", Context.MODE_PRIVATE)
    private val seenFile = File(context.filesDir, "seen.txt")
    private val removedFile = File(context.filesDir, "removed.txt")

    var choices: Choices
        get() {
            val codes = prefs.getStringSet("categories", null)
            return Choices(
                count = prefs.getInt("count", 10),
                seconds = prefs.getInt("seconds", 20),
                categories = Category.entries.filter { codes == null || it.code in codes }.toSet(),
                extra = prefs.getBoolean("extra", false),
                way = Way.entries.getOrElse(prefs.getInt("way", 0)) { Way.SOLO },
                name = prefs.getString("name", null).orEmpty(),
                vibration = prefs.getInt("vibration", 2),
                sounds = prefs.getBoolean("sounds", true),
            )
        }
        set(value) = prefs.edit()
            .putInt("count", value.count)
            .putInt("seconds", value.seconds)
            .putStringSet("categories", value.categories.map { it.code }.toSet())
            .putBoolean("extra", value.extra)
            .putInt("way", value.way.ordinal)
            .putString("name", value.name)
            .putInt("vibration", value.vibration)
            .putBoolean("sounds", value.sounds)
            .apply()

    fun pack(name: String): List<Question> =
        context.assets.open("$name.tsv").bufferedReader().useLines { Question.read(it) }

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
