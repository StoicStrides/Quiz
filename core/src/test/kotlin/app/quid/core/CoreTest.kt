package app.quid.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class CoreTest {
    private fun question(n: Int, category: Category = Category.entries[n % 10], kind: String? = null) =
        Question("q$n", category, kind, "Question $n?", "right", listOf("a", "b", "c"))

    private val asked = List(3) { Asked(question(it), listOf("a", "right", "b", "c")) }
    private val solo = Game(asked, listOf("me"), 20_000)
    private val pair = Game(asked, listOf("me", "you"), null)

    @Test fun `a right answer scores and is shown until next`() {
        val shown = solo.after(Move.Answer("me", 1))
        assertEquals("me", shown.shown!!.winner)
        assertEquals(1, shown.score("me"))
        assertSame(shown, shown.after(Move.Answer("me", 0)))
        val next = shown.after(Move.Next)
        assertEquals(1, next.index)
        assertNull(next.shown)
        assertEquals(20_000L, next.leftMs)
    }

    @Test fun `a wrong answer or a pass scores nothing`() {
        for (move in listOf(Move.Answer("me", 0), Move.Pass("me"))) {
            val shown = solo.after(move)
            assertNull(shown.shown!!.winner)
            assertEquals(0, shown.score("me"))
        }
    }

    @Test fun `next is ignored while the question is open`() = assertSame(solo, solo.after(Move.Next))

    @Test fun `an option that isn't there and a stranger are ignored`() {
        assertSame(solo, solo.after(Move.Answer("me", 4)))
        assertSame(solo, solo.after(Move.Answer("stranger", 1)))
        assertSame(solo, solo.after(Move.Pass("stranger")))
    }

    @Test fun `time runs out once and never goes below nothing`() {
        val almost = solo.after(Move.Wait(19_999))
        assertNull(almost.shown)
        val out = almost.after(Move.Wait(5_000))
        assertTrue(out.shown!!.ranOut)
        assertEquals(0L, out.leftMs)
        assertSame(out, out.after(Move.Wait(5_000)))
    }

    @Test fun `without a limit waiting changes nothing`() = assertSame(pair, pair.after(Move.Wait(1_000_000)))

    @Test fun `with two players a wrong answer leaves the other a chance`() {
        val open = pair.after(Move.Answer("me", 0))
        assertNull(open.shown)
        assertSame(open, open.after(Move.Answer("me", 1)))
        val won = open.after(Move.Answer("you", 1))
        assertEquals("you", won.shown!!.winner)
        assertEquals(mapOf("me" to 0, "you" to 1), won.shown!!.picks)
        assertNotNull(open.after(Move.Pass("you")).shown)
    }

    @Test fun `the game ends after the last question`() {
        var game = solo
        repeat(3) { game = game.after(Move.Answer("me", 1)).after(Move.Next) }
        assertTrue(game.over)
        assertEquals(3, game.score("me"))
        assertSame(game, game.after(Move.Next))
        assertSame(game, game.after(Move.Answer("me", 1)))
    }

    @Test fun `nothing repeats until everything has been seen, then the oldest comes back first`() {
        val pool = List(100) { question(it) }
        val picker = Picker(Random(1))
        val seen = LinkedHashMap<String, Long>()
        var clock = 0L
        val first = List(5) { picker.pick(pool, 20, listOf(seen)).map { a -> a.question.id }.onEach { seen[it] = clock++ } }
        assertEquals(100, first.flatten().toSet().size)
        assertEquals(first[0].toSet(), picker.pick(pool, 20, listOf(seen)).map { it.question.id }.toSet())
    }

    @Test fun `a question that any player has seen waits`() {
        val pool = List(30) { question(it) }
        val mine = (0 until 10).associate { "q$it" to 5L }
        val yours = (10 until 20).associate { "q$it" to 5L }
        val picked = Picker(Random(2)).pick(pool, 10, listOf(mine, yours)).map { it.question.id }.toSet()
        assertEquals((20 until 30).map { "q$it" }.toSet(), picked)
    }

    @Test fun `categories take turns and one kind doesn't take over`() {
        val pool = List(200) { question(it, Category.GEOGRAPHY, "capitals") } + List(40) { question(1000 + it, Category.entries[it % 10]) }
        val picked = Picker(Random(3)).pick(pool, 20, emptyList()).map { it.question }
        assertTrue(picked.count { it.kind == "capitals" } <= Picker.PER_KIND)
        assertEquals(List(10) { 2 }, picked.groupBy { it.category }.values.map { it.size })
    }

    @Test fun `a small pool gives what it has, without doubles`() {
        val picked = Picker(Random(4)).pick(List(7) { question(it, kind = "same") }, 20, emptyList())
        assertEquals(7, picked.map { it.question.id }.toSet().size)
        assertEquals(7, picked.size)
    }

    @Test fun `the right option is always one of four and moves around`() {
        val picked = Picker(Random(5)).pick(List(200) { question(it) }, 200, emptyList())
        assertTrue(picked.all { it.options.size == 4 && it.options[it.right] == "right" })
        assertEquals(setOf(0, 1, 2, 3), picked.map { it.right }.toSet())
    }

    @Test fun `the packs in the app are sound`() {
        val packs = listOf("checked", "extra").map { name ->
            java.io.File("../app/src/main/assets/$name.tsv").useLines { Question.read(it) }
        }
        assertTrue("Only ${packs[0].size} checked questions", packs[0].size >= 3_000)
        val all = packs.flatten()
        assertEquals(all.size, all.map { it.id }.toSet().size)
        for (q in all) assertEquals(q.text, 4, (q.wrong + q.answer).toSet().size)
        for (c in Category.entries) assertTrue(c.title, packs[0].count { it.category == c } >= 150)
    }
}
