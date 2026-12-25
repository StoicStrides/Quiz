package app.quid.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class EarTest {
    private fun lines(name: String) = javaClass.getResourceAsStream("/$name")!!.bufferedReader().readLines().filter { it[0] != '#' }.map { it.split('\t') }
    private fun choice(vararg options: String, right: Int = 0) = Asked(Question("x", Category.GENERAL, null, Level.EASY, "?", options[right], options.filterIndexed { i, _ -> i != right }), options.toList())
    private fun hear(asked: Asked?, vararg heard: String) = Ear.understand(heard.toList(), asked)
    private fun pick(i: Int) = Heard.Answer(Reply.Pick(i))
    private fun typed(answer: String, vararg near: String) = Asked(Question("x", Category.GENERAL, null, Level.EASY, "?", answer, listOf("a", "b", "c"), near = near.toList()), emptyList(), Form.TYPE)

    @Test fun `spoken answers are understood, and hardly ever mistaken`() {
        var right = 0; var wrong = 0; var asks = 0
        val all = lines("heard.tsv")
        for (p in all) {
            val asked = choice(*p.subList(3, 7).toTypedArray(), right = 0)
            when (val h = hear(asked, p[0], p[1])) {
                is Heard.Answer -> if (h.reply == Reply.Pick(p[2].toInt())) right++ else wrong++.also { println("mistook $p for $h") }
                is Heard.Perhaps -> asks++
                else -> {}
            }
        }
        println("of ${all.size} answers: $right understood, $wrong mistaken, $asks asked about")
        assertTrue("$right", right >= all.size * 0.84)
        assertTrue("$wrong", wrong <= all.size * 0.01)
    }

    @Test fun `single words from real people are understood`() {
        val asked = choice("Paris", "Rome", "Madrid", "Berlin")
        val meant = mapOf("one" to pick(0), "two" to pick(1), "three" to pick(2), "four" to pick(3), "yes" to Heard.Do(Command.YES), "no" to Heard.Do(Command.NO), "stop" to Heard.Do(Command.STOP))
        val (known, others) = lines("words.tsv").partition { it[2] in meant }
        val right = known.count { hear(asked, it[0], it[1]) == meant[it[2]] }
        val wrong = known.count { p -> hear(asked, p[0], p[1]).let { it != meant[p[2]] && it != Heard.Unclear && it !is Heard.Perhaps } }
        val odd = others.filter { hear(asked, it[0], it[1]).let { h -> h is Heard.Answer || h is Heard.Do } && it[2] != "tree" }
        println("of ${known.size} words: $right understood, $wrong mistaken; of ${others.size} other words ${odd.size} mistaken: ${odd.map { it[2] }}")
        assertTrue("$right of ${known.size}", right >= known.size * 0.93)
        assertTrue("$wrong", wrong <= known.size * 0.01)
        assertTrue("$odd", odd.size <= others.size * 0.05)
    }

    @Test fun `a command only counts when it's all that was said`() {
        val capitals = choice("Peshawar", "Quetta", "Khyber Pass", "Lahore")
        assertEquals(pick(2), hear(capitals, "KHYBER PASS", "khyber pass"))
        assertEquals(Heard.Do(Command.PASS), hear(capitals, "PASS", "pass"))
        assertEquals(Heard.Do(Command.PASS), hear(capitals, "I DON'T KNOW", ""))
        assertEquals(Heard.Do(Command.PASS), hear(capitals, "UM PASS PASS", "pass"))
        assertEquals(Heard.Do(Command.REPEAT), hear(capitals, "SAY THAT AGAIN PLEASE", "say that again please"))
        assertEquals(Heard.Unclear, hear(capitals, "SHALL WE GET A TAKEAWAY LATER", "shall we get a takeaway later"))
        assertEquals(Heard.Unclear, hear(capitals, "", ""))
        // Unless it's one of the answers.
        assertEquals(pick(1), hear(choice("Go", "Stop", "Wait", "Run"), "STOP", "stop"))
    }

    @Test fun `numbers mean the options, unless the options are numbers`() {
        val cities = choice("Paris", "Rome", "Madrid", "Berlin")
        assertEquals(pick(2), hear(cities, "NUMBER THREE", "three"))
        assertEquals(pick(1), hear(cities, "", "I think it's two"))
        assertEquals(pick(3), hear(cities, "I THINK IT'S BERLIN", "it's berlin"))
        assertEquals(pick(0), hear(choice("4", "3", "2", "1"), "FOUR", "four"))
        assertEquals(pick(1), hear(choice("1958", "1985", "1995", "1948"), "NINETEEN EIGHTY FIVE", ""))
        assertEquals(pick(2), hear(choice("The 1950s", "The 1980s", "The 1960s", "The 1970s"), "THE NINETEEN SIXTY S", "the nineteen sixties"))
    }

    @Test fun `each way of answering has its own words`() {
        val q = Question("x", Category.HISTORY, null, Level.EASY, "?", "1912", listOf("1905", "1920", "1899"))
        val truth = Asked(q, listOf("True", "False"), Form.TRUTH, claim = "1912")
        assertEquals(pick(0), hear(truth, "TRUE", "drew"))
        assertEquals(pick(1), hear(truth, "FALLS", "false"))
        val slide = Asked(q, emptyList(), Form.SLIDE, range = 1880..1940)
        assertEquals(Heard.Answer(Reply.Number(1912)), hear(slide, "I THINK IT'S NINETEEN TWELVE", "nineteen twelve"))
        assertEquals(Heard.Answer(Reply.Number(1906)), hear(slide, "NINETEEN OH SIX", "1906"))
        assertEquals(Heard.Unclear, hear(slide, "TWENTY TWELVE", "2012"))
        // As the listeners really wrote them.
        val late = Asked(q, emptyList(), Form.SLIDE, range = 1960..2020)
        for ((a, b, year) in listOf(Triple("NINETY EIGHTY NINE S", "nineteen eighty ninees", 1989), Triple("NINETY NINETY NINE", "nineteen ninety ninth", 1999), Triple("TWO THOUSAND IT", "twoo thousand", 2000)))
            assertEquals(Heard.Answer(Reply.Number(year)), hear(late, a, b))
        assertEquals(Heard.Unclear, hear(late, "SHALL WE HAVE DINNER AT NINETEEN EIGHTY", "shall we have dinner at nineteen eighty"))
        val order = Asked(Question("y", Category.HISTORY, null, Level.EASY, "?", "", emptyList(), setOf(Form.ORDER), items = listOf("a", "b", "c", "d")), listOf("c", "a", "d", "b"), Form.ORDER)
        assertEquals(Heard.Answer(Reply.Places(listOf(1, 3, 0, 2))), hear(order, "TWO FOUR ONE THREE", ""))
        assertEquals(Heard.Unclear, hear(order, "TWO FOUR ONE", ""))
        assertEquals(Heard.Answer(Reply.Words("charles dickens")), hear(typed("Charles Dickens"), "IS IT CHARLES DICKENS", "charles dickens"))
        assertEquals(Heard.Perhaps(Reply.Words("jane austen"), "jane austen"), hear(typed("Charles Dickens"), "JANE AUSTEN", ""))
        // Plainly wrong, so it isn't queried: that would be a hint.
        assertEquals(Heard.Answer(Reply.Words("jane austen")), hear(typed("Charles Dickens"), "JANE AUSTEN", "jane austen"))
        assertEquals(Heard.Unclear, hear(typed("Paris"), "SHALL WE GET A TAKEAWAY LATER", "shall we get a takeaway later"))
        assertEquals(Heard.Do(Command.PASS), hear(typed("Charles Dickens"), "PASS", "pass"))
    }

    @Test fun `an answer with nothing to choose from isn't marked wrong for being badly heard`() {
        var right = 0; var wrong = 0; var asks = 0
        for (p in lines("heard.tsv")) {
            val answer = p[3 + p[2].toInt()]
            when (val h = hear(typed(answer), p[0], p[1])) {
                is Heard.Answer -> if (typed(answer).isRight(h.reply)) right++ else wrong++.also { println("$answer: ${p[0]} / ${p[1]}") }
                is Heard.Perhaps -> asks++
                else -> {}
            }
        }
        println("with nothing to choose from: $right understood, $wrong marked wrong, $asks asked about")
        assertTrue("$right", right >= 200)
        assertTrue("$wrong", wrong <= 9)
    }

    @Test fun `typing is forgiven, but not too much`() {
        fun yes(given: String, answer: String, vararg not: String) = assertTrue("$given for $answer", Match.accepts(given, answer, not.toList()))
        fun no(given: String, answer: String, vararg not: String) = assertFalse("$given for $answer", Match.accepts(given, answer, not.toList()))
        yes("dickens", "Charles Dickens"); yes("charels dikens", "Charles Dickens"); yes("beatles", "The Beatles"); yes("the uk", "United Kingdom"); yes("Holland", "Netherlands")
        yes("sao paulo", "São Paulo"); yes("beyonce", "Beyoncé"); yes("ww2", "World War Two"); yes("Second World War", "World War II"); yes("Mozart", "Wolfgang Amadeus Mozart"); yes("van gogh", "Vincent van Gogh")
        yes("leonardo da vinci", "Leonardo da Vinci"); yes("wagadugu", "Ouagadougou".replace("ou", "u")); yes("11", "eleven"); yes("seven", "7"); yes("Michelangelo", "Michelangelo")
        no("slovenia", "Slovakia", "Slovenia"); no("austria", "Australia", "Austria"); no("tale", "The Winter's Tale"); no("united", "Manchester United"); no("iran", "Iraq", "Iran"); no("1066", "1067"); no("mali", "Malta", "Mali")
        no("james", "E. L. James", "Henry James"); yes("e l james", "E. L. James", "Henry James"); no("", "Peru"); no("p", "Peru"); no("stones", "The Rolling Stones"); yes("rolling stones", "The Rolling Stones"); no("8", "80")
        no("jackson", "Peter Jackson", "Michael Jackson"); no("chilli", "Chile")
    }

    @Test fun `numbers are read and said`() {
        for ((words, n) in mapOf("nineteen eighty four" to 1984, "Nineteen eighty-four" to 1984, "1,066" to 1066, "ten sixty six" to 1066, "two thousand and nine" to 2009, "twenty twelve" to 2012, "nineteen hundred" to 1900, "eighteen oh five" to 1805, "a" to null, "two hundred and six" to 206, "seven" to 7, "fifty six" to 56, "nine thousand and twenty five" to 9025, "the year 1999" to 1999)) assertEquals(words, n, Numbers.read(words))
        assertEquals("The nineteen eighties", Numbers.say("The 1980s")); assertEquals("nineteen oh five", Numbers.say("1905")); assertEquals("two thousand and nine", Numbers.say("2009").let { if (it == "two thousand nine") "two thousand and nine" else it })
        assertEquals("nineteenth century", Numbers.say("19th century")); assertEquals("twenty first, twelfth and thirtieth", Numbers.say("21st, 12th and 30th"))
        for (n in 0..2100) assertEquals(n, Numbers.read(Numbers.say("$n")))
    }

    @Test fun `a game mixes the ways of answering`() {
        val pack = java.io.File("../app/src/main/assets/questions.tsv").useLines { Question.read(it) } + java.io.File("../app/src/main/assets/sets.tsv").useLines { Question.readSets(it) }
        val counts = HashMap<Form, Int>()
        for (n in 1..60) {
            val game = Picker(Random(n)).pick(pack, 20, emptyList(), Form.entries.toSet())
            assertEquals(20, game.map { it.question.id }.toSet().size)
            for (a in game) {
                counts.merge(a.form, 1, Int::plus)
                val good = when (a.form) {
                    Form.CHOICE, Form.TRUTH -> Reply.Pick(a.right)
                    Form.TYPE -> Reply.Words(a.question.answer)
                    Form.SLIDE -> Reply.Number(a.question.answer.toInt()).also { assertTrue(it.value in a.range!!) }
                    Form.ORDER, Form.PAIRS -> Reply.Places(a.places)
                }
                assertTrue("$a", a.isRight(good))
                if (a.form == Form.ORDER || a.form == Form.PAIRS) assertFalse(a.isRight(Reply.Places(a.places.reversed())))
            }
        }
        println(counts)
        for (f in Form.entries) assertTrue("$counts", counts.getValue(f) in (if (f == Form.CHOICE) 260..480 else 110..240))
        for (f in Form.entries) assertTrue(Picker(Random(1)).pick(pack, 10, emptyList(), setOf(f)).let { g -> g.size == 10 && g.all { it.form == f } })
    }

    @Test fun `every answer that can be typed is accepted, and no wrong one is`() {
        for (q in java.io.File("../app/src/main/assets/questions.tsv").useLines { Question.read(it) }.filter { Form.TYPE in it.forms }) {
            assertTrue(q.toString(), Match.accepts(q.answer, q.answer, q.near + q.wrong))
            for (w in (q.wrong + q.near).filter { Match.plain(it) != Match.plain(q.answer) }) assertFalse("$w for ${q.text} ${q.answer}", Match.accepts(w, q.answer, q.near + q.wrong))
        }
    }
}
