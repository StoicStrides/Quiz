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

    @Test fun `an answer is found anywhere in a sentence`() {
        val cities = choice("Paris", "Rome", "Madrid", "Berlin")
        val bands = choice("The Rolling Stones", "The Who", "Fleetwood Mac", "Bob Dylan")
        fun both(asked: Asked, said: String) = hear(asked, said.uppercase(), said)
        for ((said, n) in listOf(
            "Ooh, I reckon it's probably Paris to be honest" to 0, "I'm not sure but I'd say Madrid" to 2, "that's got to be Berlin hasn't it" to 3, "I don't know, is it Rome?" to 1,
            "Paris. No, wait, Rome" to 1, "Paris, actually Berlin" to 3, "It's not Paris, I think it's Madrid" to 2, "It can't be Rome so I'll say Paris" to 0,
            "I'll go for number three please" to 2, "I think it's the second one" to 1, "it's definitely the last one, number four" to 3, "we went to Berlin last year so Berlin" to 3,
            "it isn't Paris and it isn't Rome and it's not Berlin" to 2, "hang on, let me think, um, Rome" to 1, "my wife says Madrid" to 2,
        )) assertEquals(said, pick(n), both(cities, said))
        for ((said, n) in listOf("I love this one, it's the Rolling Stones" to 0, "that's Dylan, surely" to 3, "was it fleetwood mac maybe" to 2, "oh that's Bob Dylan that is" to 3)) assertEquals(said, pick(n), both(bands, said))
        assertEquals("two minds", Heard.Perhaps(Reply.Pick(1), "Rome"), both(cities, "it's either Paris or Rome"))
        // Everyday words that happen to be answers need to be said on their own.
        assertEquals(Heard.Unclear, both(bands, "who wants another mince pie"))
        assertEquals(pick(1), both(bands, "the who"))
        for (chat in listOf("can you pass the gravy", "shall we get a takeaway later", "I went to the shops with your mum", "turn that down a bit would you", "there were two of them", "who's got the remote", "is anybody still hungry", "she said she'd be back by four", "that was a lovely dinner", "put the kettle on love"))
            assertEquals(chat, Heard.Unclear, both(cities, chat))
    }

    @Test fun `it waits for the end of a sentence`() {
        val cities = choice("Paris", "Rome", "Madrid", "Berlin")
        for (start in listOf("Um", "ooh I think it's", "hang on", "it's the", "let me think", "I know this one", "oh is it", "I'm going to say")) assertEquals(start, Heard.Thinking, hear(cities, start.uppercase(), start))
        assertEquals(Heard.Thinking, hear(typed("Charles Dickens"), "I THINK IT WAS", "I think it was"))
    }

    @Test fun `commands work inside sentences`() {
        val cities = choice("Paris", "Rome", "Madrid", "Berlin")
        for ((said, command) in listOf(
            "I haven't got a clue mate" to Command.PASS, "honestly I've no idea" to Command.PASS, "I think I'll pass on that" to Command.PASS, "let's skip this one" to Command.PASS, "I really don't know this" to Command.PASS,
            "sorry can you say that again please" to Command.REPEAT, "what were the options" to Command.REPEAT, "I missed that" to Command.REPEAT, "could you repeat the question" to Command.REPEAT,
            "so what's my score at the moment" to Command.SCORE, "I want to stop the game now" to Command.STOP,
        )) assertEquals(said, Heard.Do(command), hear(cities, said.uppercase(), said))
        assertEquals(Heard.Do(Command.YES), hear(cities, "YES THAT'S RIGHT", "yes that's right"))
        assertEquals(Heard.Do(Command.NEXT), hear(null, "OKAY NEXT QUESTION THEN", "okay next question then"))
    }

    @Test fun `every way of answering takes sentences`() {
        val q = Question("x", Category.HISTORY, null, Level.EASY, "?", "1912", listOf("1905", "1920", "1899"))
        val truth = Asked(q, listOf("True", "False"), Form.TRUTH, claim = "1912")
        for ((said, n) in listOf("I'd say that's true" to 0, "no that's not true" to 1, "I think that's false" to 1, "that can't be right" to 1, "yeah that sounds right to me" to 0, "that's definitely wrong" to 1)) assertEquals(said, pick(n), hear(truth, said.uppercase(), said))
        assertFalse(hear(truth, "TRUE OR FALSE", "true or false") is Heard.Answer)
        val slide = Asked(q, emptyList(), Form.SLIDE, range = 1880..1940)
        for ((said, n) in listOf("it was around nineteen twelve I think" to 1912, "nineteen ten, no, nineteen eleven" to 1911, "the first world war started in nineteen fourteen so I'd say nineteen fourteen" to 1914)) assertEquals(said, Heard.Answer(Reply.Number(n)), hear(slide, said.uppercase(), said))
        val kings = Asked(Question("y", Category.HISTORY, null, Level.EASY, "?", "", emptyList(), setOf(Form.ORDER), items = listOf("Henry V", "Elizabeth I", "Charles II", "George I")), listOf("Charles II", "Henry V", "George I", "Elizabeth I"), Form.ORDER)
        val right = Heard.Answer(Reply.Places(listOf(1, 3, 0, 2)))
        assertEquals(right, hear(kings, "TWO THEN FOUR THEN ONE AND THEN THREE", ""))
        assertEquals(right, hear(kings, "I THINK IT'S TWO FOUR ONE AND THREE", ""))
        assertEquals(right, hear(kings, "", "Henry the Fifth, then Elizabeth the First, Charles the Second and George the First"))
        assertEquals(Heard.Perhaps(Reply.Places(listOf(2, 1, 0, 3)), "three, two, one, four"), hear(kings, "THREE TWO AND FOUR", ""))
        for (said in listOf("ooh I think that was Charles Dickens wasn't it", "Dickens, I reckon", "Hardy. No, Dickens", "is it Austen or Dickens", "that's the bloke who wrote Oliver Twist, Dickens"))
            assertTrue(said, (hear(typed("Charles Dickens"), said.uppercase(), said) as? Heard.Answer)?.let { typed("Charles Dickens").isRight(it.reply) } == true)
        for (said in listOf("it's not Dickens, it's Jane Austen", "Dickens, no, Jane Austen")) assertFalse(said, (hear(typed("Charles Dickens"), said.uppercase(), said) as? Heard.Answer)?.let { typed("Charles Dickens").isRight(it.reply) } == true)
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
        assertEquals(Heard.Unclear, hear(late, "SHALL WE HAVE DINNER AT HALF PAST SEVEN", "shall we have dinner at half past seven"))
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

    @Test fun `it knows its own voice from somebody else's`() {
        val cities = listOf("Switzerland", "Romania", "The Cold War", "1989")
        val own = "country is Dracula’s castle in? Is it Switzerland, Romania, The Cold War, or 1989?"
        fun left(heard: String) = Ear.others(heard, own, cities)
        // Itself, whole or with the first word cut in half.
        for (s in listOf("is it Switzerland", "IS IT SWITZERLAND ROMANIA", "stle in is it switzerland", "or nineteen eighty nine", "Romania, the Cold War")) assertEquals(s, "", left(s))
        // Itself, and then somebody.
        assertEquals("romania", left("is it Romania"))
        assertEquals("i think its romania", left("Is it Switzerland I think it's Romania"))
        assertEquals("venezuela", Ear.others("which country Venezuela", "Which country has Caracas as its capital?", emptyList()))
        assertEquals("true", Ear.others("true or false true", "Is it Japan? True or false?", listOf("True", "False")))
        // Only somebody.
        for (s in listOf("Romania", "the Cold War", "the cold war isn't it", "ooh, it's 1989", "nineteen eighty nine", "Switzerland", "number two", "I don't know", "repeat the question", "the second one")) assertEquals(s, s, left(s))
        for (s in listOf("true", "that's false", "I think that's true")) assertEquals(s, s, Ear.others(s, "Is it Japan? True or false?", listOf("True", "False")))
    }
}
