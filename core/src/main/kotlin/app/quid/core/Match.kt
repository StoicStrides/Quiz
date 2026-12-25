package app.quid.core

import java.text.Normalizer
import kotlin.math.max

/** Tells whether what somebody typed or said is what they were meant to. */
object Match {
    /** Small letters and numbers only, without accents. */
    fun plain(s: String): String {
        val swapped = s.lowercase().replace("ø", "o").replace("ł", "l").replace("ß", "ss").replace("æ", "ae").replace("œ", "oe").replace("đ", "d").replace("&", " and ")
        return Normalizer.normalize(swapped, Normalizer.Form.NFKD).filter { it.category != CharCategory.NON_SPACING_MARK && it != '\'' && it != '’' }
            .map { if (it in 'a'..'z' || it in '0'..'9') it else ' ' }.joinToString("").replace(Regex(" +"), " ").trim()
    }

    private val sounds = listOf(
        "tch" to "C", "sch" to "S", "ch" to "C", "sh" to "S", "ph" to "f", "th" to "T", "ck" to "k", "qu" to "kw", "kn" to "n", "wr" to "r", "wh" to "w",
        "gh" to "", "dge" to "J", "tion" to "Sn", "x" to "ks", "q" to "k", "z" to "s",
    )

    /** Roughly how it sounds, so that two spellings of one sound come out the same. */
    fun sound(s: String): String {
        var t = plain(s).replace(" ", "")
        for ((from, to) in sounds) t = t.replace(from, to)
        return t.replace(Regex("c(?=[eiy])"), "s").replace("c", "k").replace(Regex("g(?=[eiy])"), "J").replace("j", "J").replace("y", "i")
            .replace(Regex("r(?![aeiou])"), "").replace(Regex("h(?![aeiou])"), "").replace(Regex("[aeiou]+"), "a").replace(Regex("(.)\\1+"), "$1")
    }

    /** How many letters have to be changed, added, dropped or swapped with the next one to get from [a] to [b]. */
    fun distance(a: String, b: String): Int {
        val d = Array(a.length + 1) { i -> IntArray(b.length + 1) { j -> if (i == 0) j else if (j == 0) i else 0 } }
        for (i in 1..a.length) for (j in 1..b.length) {
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
        }
        return d[a.length][b.length]
    }

    private fun share(a: String, b: String) = 1f - distance(a, b) / max(1, max(a.length, b.length)).toFloat()

    /** From 0, nothing like it, to 1, the same. Half of it is spelling and half is sound. */
    fun likeness(a: String, b: String): Float {
        val x = plain(a).replace(" ", "")
        val y = plain(b).replace(" ", "")
        if (x.isEmpty() || y.isEmpty()) return 0f
        return if (x == y) 1f else 0.5f * share(x, y) + 0.5f * share(sound(a), sound(b))
    }

    /** Different names for the same thing. */
    private val same: List<Set<String>> = """
        united kingdom, uk, britain, great britain, the uk
        united states, usa, us, america, united states of america, the usa, the us, the states
        netherlands, holland, the netherlands
        czechia, czech republic, the czech republic
        turkiye, turkey
        ivory coast, cote divoire
        myanmar, burma
        korea, south korea
        democratic republic of the congo, dr congo, drc, the congo, congo
        united arab emirates, uae, the uae, emirates
        second world war, world war two, world war 2, ww2, wwii, world war ii
        first world war, world war one, world war 1, ww1, wwi, world war i
        american war of independence, american revolutionary war, american revolution
        football, soccer
        beethoven, ludwig van beethoven
        mozart, wolfgang amadeus mozart
        new york, new york city, nyc
        television, tv
        aeroplane, plane, airplane
        aluminium, aluminum
        bosnia and herzegovina, bosnia
        trinidad and tobago, trinidad
        vatican city, the vatican, vatican
        eswatini, swaziland
        east timor, timor leste
        cape verde, cabo verde
        ice hockey, hockey
        motor racing, racing, formula one, formula 1, f1
        athletics, running, track and field
    """.trimIndent().lines().map { line -> line.split(", ").toSet() }

    private val particles = setOf("de", "van", "von", "der", "la", "le", "da", "di", "del", "du")
    private val little = setOf("the", "a", "an", "of", "and", "in", "on", "to", "de", "la", "le", "van", "von", "st", "saint")

    /** Each way of giving [answer] that's as good as the whole of it. */
    private fun ways(answer: String): Set<String> {
        val whole = plain(answer)
        val bare = whole.removePrefix("the ").removePrefix("a ").removePrefix("an ")
        val out = linkedSetOf(whole, bare)
        same.filter { whole in it || bare in it }.forEach { out += it }
        // Anything in brackets is an extra.
        if ('(' in answer) out += plain(answer.replace(Regex("\\(.*?\\)"), " "))
        // "Dickens" will do for "Charles Dickens", but "Tale" won't do for "The Winter's Tale".
        val words = bare.split(' ')
        if (words.size in 2..4 && words.none { it in little && it !in particles } && isName(answer)) {
            out += words.last()
            // And "van Gogh" for "Vincent van Gogh".
            words.indexOfFirst { it in particles }.takeIf { it > 0 }?.let { out += words.drop(it).joinToString(" ") }
        }
        Numbers.read(whole)?.let { out += it.toString() }
        return out
    }

    /** Looks like a person: every word starts with a capital, and none of them is one that only things have. */
    private fun isName(answer: String): Boolean {
        val words = answer.split(' ')
        return words.all { it.first().isUpperCase() || it in particles } && words.last().length > 3 &&
            words.last().lowercase() !in things && words.first().lowercase() !in things
    }

    private val things = setOf(
        "the", "a", "an", "united", "south", "north", "new", "saint", "san", "sao", "los", "great", "sierra", "costa", "el", "burkina", "sri", "war", "city", "sea", "ocean", "band", "group", "games", "studios", "north", "west", "east",
        "union", "football", "hockey", "racing", "stones", "boys", "girls", "republic", "islands", "island", "river", "mountain", "mount", "lake", "park", "town", "county", "wednesday", "albion", "hotspur", "athletic", "rovers", "wanderers",
    )

    /** Whether [given] is near enough to [answer], with nothing to choose from. [others] are other real answers that it mustn't be. */
    fun accepts(given: String, answer: String, others: List<String> = emptyList()): Boolean {
        val not = others.filter { plain(it) != plain(answer) }
        val said = plain(given).ifEmpty { return false }
        val bare = said.removePrefix("the ")
        val ways = ways(answer)
        if (said in ways || bare in ways) {
            // "James" could be several people, so it takes more than that to tell which.
            val surname = bare == ways.first().substringAfterLast(' ') && bare != ways.first()
            return !surname || not.none { ' ' in it.trim() && plain(it).substringAfterLast(' ') == bare }
        }
        val number = Numbers.read(said)
        // A number is either right or it isn't.
        if (number != null || answer.any { it.isDigit() } && answer.count { it.isLetter() } < 3) return number != null && number.toString() in ways
        if (not.any { plain(it).let { n -> n == said || n.removePrefix("the ") == bare } }) return false
        return ways.any { way ->
            val far = distance(bare.replace(" ", ""), way.replace(" ", ""))
            val long = way.replace(" ", "").length
            val slack = if (long <= 3) 0 else if (long <= 6) 1 else if (long <= 10) 2 else if (long <= 16) 3 else 4
            val close = far <= slack || long >= 6 && sound(bare) == sound(way) && far <= slack + 2
            // It has to be nearer to this than to anything else it might be.
            close && not.none { distance(bare.replace(" ", ""), plain(it).removePrefix("the ").replace(" ", "")) < far }
        }
    }
}

/** Numbers as people write and say them: "1984", "nineteen eighty-four", "two hundred and six". */
object Numbers {
    private val small = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen".split(' ')
    private val round = ",,twenty,thirty,forty,fifty,sixty,seventy,eighty,ninety".split(',')

    private fun say(n: Int): String = when {
        n < 20 -> small[n]
        n < 100 -> round[n / 10] + if (n % 10 == 0) "" else " " + small[n % 10]
        n < 1000 -> small[n / 100] + " hundred" + if (n % 100 == 0) "" else " and " + say(n % 100)
        n < 1_000_000 -> say(n / 1000) + " thousand" + if (n % 1000 == 0) "" else if (n % 1000 < 100) " and " + say(n % 1000) else " " + say(n % 1000)
        else -> "$n"
    }

    private fun year(n: Int): String = when {
        n % 1000 < 10 -> say(n)
        n % 100 == 0 -> say(n / 100) + " hundred"
        n % 100 < 10 -> say(n / 100) + " oh " + say(n % 100)
        else -> say(n / 100) + " " + say(n % 100)
    }

    private fun nth(words: String): String {
        val last = words.substringAfterLast(' ')
        val odd = mapOf("one" to "first", "two" to "second", "three" to "third", "five" to "fifth", "eight" to "eighth", "nine" to "ninth", "twelve" to "twelfth")
        return words.removeSuffix(last) + (odd[last] ?: if (last.endsWith("y")) last.dropLast(1) + "ieth" else last + "th")
    }

    /** [text] with its numbers in words, as they'd be said: "The 1980s" is "The nineteen eighties". */
    fun say(text: String): String = text.replace(Regex("(?<=\\d),(?=\\d{3})"), "").replace(Regex("(\\d+)(st|nd|rd|th)\\b")) { m -> m.groupValues[1].toIntOrNull()?.let { nth(say(it)) } ?: m.value }.replace(Regex("\\d+s?\\b")) { m ->
        val many = m.value.endsWith("s")
        val n = m.value.removeSuffix("s").toIntOrNull() ?: return@replace m.value
        val words = if (n in 1000..2099 && m.value.length >= 4) year(n) else say(n)
        if (!many) words else if (words.endsWith("y")) words.dropLast(1) + "ies" else words + "s"
    }

    private val ones = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen".split(' ').withIndex().associate { it.value to it.index }
    private val tens = "twenty thirty forty fifty sixty seventy eighty ninety".split(' ').withIndex().associate { it.value to (it.index + 2) * 10 }

    private val listed = ones.keys + tens.keys + listOf("hundred", "thousand", "oh", "and")

    /** The number word that [word] is, or is a slightly stretched version of: "ninees", "sixer" or "ninth". */
    private fun tidy(word: String): String? = when {
        word in listed || word.toIntOrNull() != null -> word
        word == "ninth" -> "nine"
        else -> listed.filter { it.length > 2 && it != "and" && word.startsWith(it) && word.length - it.length <= 2 }.maxByOrNull { it.length }
    }

    /** The number that's somewhere in [text], with a few other words around it. */
    fun find(text: String): Int? {
        read(text)?.let { return it }
        val runs = arrayListOf(ArrayList<String>())
        var others = 0
        for (word in Match.plain(text).split(' ')) tidy(word)?.let { runs.last() += it } ?: run { others++; runs += ArrayList<String>() }
        return if (others > 3) null else runs.maxBy { it.size }.takeIf { it.isNotEmpty() }?.let { read(it.joinToString(" ")) }
    }

    fun read(text: String): Int? {
        val words = Match.plain(text.replace(Regex("(?<=\\d),(?=\\d)"), "")).split(' ').filter { it != "and" && it != "the" && it != "year" }
        if (words.isEmpty() || words[0].isEmpty()) return null
        if (words.size == 1) words[0].toIntOrNull()?.let { return it }
        // Each part is below a hundred, or a hundred, or a thousand: 19, 84 or 2, 100, 6.
        val parts = ArrayList<Int>()
        for (word in words) when {
            word.toIntOrNull() != null -> parts += word.toInt()
            word == "hundred" -> parts += 100
            word == "thousand" -> parts += 1000
            word == "oh" || word == "o" -> parts += 0
            word in ones -> { val n = ones.getValue(word); if (n in 1..9 && parts.isNotEmpty() && parts.last() in 20..90 && parts.last() % 10 == 0) parts[parts.lastIndex] += n else parts += n }
            word in tens -> parts += tens.getValue(word)
            else -> return null
        }
        if (parts.size == 1) return parts[0]
        if (100 in parts || 1000 in parts) {
            var total = 0
            var now = 0
            for (p in parts) when (p) {
                100 -> now = max(1, now) * 100
                1000 -> { total += max(1, now) * 1000; now = 0 }
                else -> now += p
            }
            return total + now
        }
        // A year said in two halves, with or without "oh" in the middle.
        if (parts.size == 3 && parts[1] == 0 && parts[2] in 1..9) return parts[0] * 100 + parts[2]
        return if (parts.size == 2 && parts[0] in 10..99 && parts[1] in 10..99) parts[0] * 100 + parts[1] else null
    }
}
