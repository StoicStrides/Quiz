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

data class Question(
    /** Never changes, even if the wording does. */
    val id: String,
    val category: Category,
    /** Questions made from the same pattern share a kind, so a game can avoid ten capitals in a row. */
    val kind: String?,
    val text: String,
    val answer: String,
    val wrong: List<String>,
) {
    companion object {
        private val categories = Category.entries.associateBy { it.code }

        /** Reads a pack made by questions/build.py. */
        fun read(lines: Sequence<String>): List<Question> = lines.filter { it.isNotEmpty() }.map { line ->
            val p = line.split('\t')
            require(p.size == 8) { "Not a question: $line" }
            Question(p[0], categories.getValue(p[1]), p[2].takeIf { it != "-" }, p[3], p[4], p.subList(5, 8))
        }.toList()
    }
}

/** A question as it's asked: every device in a game shows the options in this order. */
data class Asked(val question: Question, val options: List<String>) {
    val right: Int = options.indexOf(question.answer)
}
