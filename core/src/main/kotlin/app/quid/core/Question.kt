package app.quid.core

enum class Category(val code: String, val title: String) {
    GEOGRAPHY("geo", "Geography"),
    HISTORY("his", "History"),
    SCIENCE("sci", "Science"),
    NATURE("nat", "Nature"),
    ARTS("art", "Arts & books"),
    MUSIC("mus", "Music"),
    SCREEN("scr", "Film & TV"),
    SPORT("spo", "Sport"),
    FOOD("foo", "Food & drink"),
    GENERAL("gen", "General"),
}

enum class Level(val title: String) { EASY("Easy"), MEDIUM("Medium"), HARD("Hard") }

data class Question(
    /** Never changes, even if the wording does. */
    val id: String,
    val category: Category,
    /** Questions made from the same pattern share a kind, so a game can avoid ten capitals in a row. */
    val kind: String?,
    val level: Level,
    val text: String,
    val answer: String,
    val wrong: List<String>,
) {
    companion object {
        private val categories = Category.entries.associateBy { it.code }

        /** Reads the pack made by questions/build.py. */
        fun read(lines: Sequence<String>): List<Question> = lines.filter { it.isNotEmpty() }.map { line ->
            val p = line.split('\t')
            require(p.size == 9) { "Not a question: $line" }
            Question(p[0], categories.getValue(p[1]), p[2].takeIf { it != "-" }, Level.entries[p[3].toInt() - 1], p[4], p[5], p.subList(6, 9))
        }.toList()
    }
}

/** A question as it's asked: every device in a game shows the options in this order. */
data class Asked(val question: Question, val options: List<String>) {
    val right: Int = options.indexOf(question.answer)
}
