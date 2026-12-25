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

/** A way of answering. [extraMs] is added to the time for a question, and [holdMs] is how long there is after a buzz. */
enum class Form(val title: String, val extraMs: Long, val holdMs: Long) {
    CHOICE("Multiple choice", 0, 5_000),
    TRUTH("True or false", 0, 5_000),
    TYPE("Type it", 10_000, 15_000),
    SLIDE("Slider", 5_000, 10_000),
    ORDER("Put in order", 15_000, 25_000),
    PAIRS("Pairs", 20_000, 30_000),
}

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
    /** How it can be asked. [Form.ORDER] and [Form.PAIRS] have questions of their own, which can't be asked any other way. */
    val forms: Set<Form> = setOf(Form.CHOICE, Form.TRUTH),
    /** For [Form.TYPE]: real answers to questions like it that are spelt so nearly the same that they mustn't be let through. */
    val near: List<String> = emptyList(),
    /** For [Form.ORDER], in the right order. For [Form.PAIRS], each goes with the one in the same place in [matches]. */
    val items: List<String> = emptyList(),
    val matches: List<String> = emptyList(),
) {
    /** Whether it's about a picture, so that nobody could answer it by ear. */
    val needsEyes: Boolean get() = text.isNotEmpty() && text.codePointAt(0) in 0x1F1E6..0x1F1FF

    companion object {
        private val categories = Category.entries.associateBy { it.code }
        private fun level(s: String) = Level.entries[s.toInt() - 1]

        /** Reads the pack made by questions/build.py. */
        fun read(lines: Sequence<String>): List<Question> = lines.filter { it.isNotEmpty() }.map { line ->
            val p = line.split('\t')
            require(p.size == 11) { "Not a question: $line" }
            Question(
                p[0], categories.getValue(p[1]), p[2].takeIf { it != "-" }, level(p[3]), p[4], p[5], p.subList(6, 9),
                buildSet {
                    add(Form.CHOICE)
                    if ('f' in p[9]) add(Form.TRUTH)
                    if ('t' in p[9]) add(Form.TYPE)
                    if ('y' in p[9]) add(Form.SLIDE)
                },
                p[10].split('|').filter { it.isNotEmpty() },
            )
        }.toList()

        /** Reads the things to put in order and to pair up, from the same place. */
        fun readSets(lines: Sequence<String>): List<Question> = lines.filter { it.isNotEmpty() }.map { line ->
            val p = line.split('\t')
            require(p.size == 8) { "Not a set: $line" }
            Question(
                p[0], categories.getValue(p[1]), p[2], level(p[3]), p[4], "", emptyList(), setOf(if (p[5] == "o") Form.ORDER else Form.PAIRS),
                items = p[6].split('|'), matches = p[7].split('|').filter { it.isNotEmpty() },
            )
        }.toList()
    }
}

/** What somebody answered. */
sealed interface Reply {
    /** One of the options. */
    data class Pick(val option: Int) : Reply
    /** Typed or spoken, with no options to choose from. */
    data class Words(val text: String) : Reply
    data class Number(val value: Int) : Reply
    /** For [Form.ORDER], the options from first to last. For [Form.PAIRS], the match for each option. */
    data class Places(val places: List<Int>) : Reply
}

/** A question as it's asked: every device in a game shows it in the same way. */
data class Asked(
    val question: Question,
    /** What's on the screen, in the order it's shown. Empty if you have to think of the answer yourself. */
    val options: List<String>,
    val form: Form = Form.CHOICE,
    /** The other side of the [Form.PAIRS]. */
    val matches: List<String> = emptyList(),
    /** For [Form.TRUTH], the answer that may or may not be right. */
    val claim: String? = null,
    /** For [Form.SLIDE], the ends of the slider. */
    val range: IntRange? = null,
) {
    val right: Int = when (form) {
        Form.CHOICE -> options.indexOf(question.answer)
        Form.TRUTH -> if (claim == question.answer) 0 else 1
        else -> -1
    }

    /** The [Reply.Places] that's right. */
    val places: List<Int> = when (form) {
        Form.ORDER -> question.items.map(options::indexOf)
        Form.PAIRS -> options.map { matches.indexOf(question.matches[question.items.indexOf(it)]) }
        else -> emptyList()
    }

    /** How far out a slider can be and still be right: closer for recent years than for long ago. */
    val leeway: Int get() = question.answer.toIntOrNull()?.let { leeway(it) } ?: 0

    /** Whether it's an answer to this question at all. */
    fun fits(reply: Reply): Boolean = when (reply) {
        is Reply.Pick -> reply.option in options.indices && right >= 0
        is Reply.Words -> form == Form.TYPE && reply.text.isNotBlank()
        is Reply.Number -> form == Form.SLIDE
        is Reply.Places -> places.isNotEmpty() && reply.places.sorted() == places.sorted()
    }

    fun isRight(reply: Reply): Boolean = fits(reply) && when (reply) {
        is Reply.Pick -> reply.option == right
        is Reply.Words -> Match.accepts(reply.text, question.answer, question.near + question.wrong)
        is Reply.Number -> kotlin.math.abs(reply.value - question.answer.toInt()) <= leeway
        is Reply.Places -> reply.places == places
    }

    companion object {
        fun leeway(year: Int) = if (year >= 1950) 2 else if (year >= 1900) 3 else if (year >= 1700) 8 else 20
    }
}
