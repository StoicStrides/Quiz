package app.quid.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MiniTest {
    private val pool = List(60) { Question("%010x".format(it), Category.entries[it % 10], null, Level.EASY, "Q$it", "right", listOf("a", "b", "c")) } +
        List(20) { Question("%010x".format(900 + it), Category.HISTORY, "k$it", Level.EASY, "Put these things in order, oldest first", "", emptyList(), setOf(Form.ORDER), items = listOf("w$it", "x$it", "y$it", "z$it")) }
    private fun game(count: Int, vararg players: String, minis: Set<Mini> = Mini.entries.toSet()): Game {
        val asked = Picker(Random(3)).pick(pool, count, emptyList())
        return Game(asked, players.toList(), 20_000, breaks = Game.breaks(asked, minis, pool, Random(4)), grand = true)
    }
    private fun Game.right(player: String) = after(Move.Answer(player, asked.right))

    @Test fun `every phone gets the same mini-game`() {
        for (seed in 0..300) {
            val one = Bonus(Mini.SAFE, seed)
            val two = Bonus(Mini.SAFE, seed)
            assertEquals(one.numbers, two.numbers); assertEquals(one.coins, two.coins); assertEquals(one.pops, two.pops); assertEquals(one.tune, two.tune); assertEquals(one.target, two.target)
            assertTrue(one.numbers.size == 3 && one.numbers.all { it in 0 until Bonus.DIAL } && Bonus.apart(one.numbers[0], one.numbers[1]) >= 7)
            assertTrue("${one.coins.size}", one.coins.size in 14..37 && one.coins.all { (x, y) -> x in 0f..1f && y in 0f..1f })
            assertTrue(one.target in 5_000..12_000)
            val golds = one.pops.count { it.gold }
            assertTrue("$golds", golds >= 20 && one.pops.count { !it.gold } >= 10 && one.pops.all { it.stays > 600 })
            // Never two in one place at once.
            for (cell in 0 until Bonus.CELLS) one.pops.filter { it.cell == cell }.zipWithNext { a, b -> assertTrue(a.at + a.stays < b.at) }
        }
    }

    @Test fun `there's one after every round, and they're all different to begin with`() {
        val game = game(30, "me")
        assertEquals(setOf(5, 10, 15, 20, 25), game.breaks.keys)
        assertEquals(5, game.breaks.values.map { it.mini }.toSet().size)
        assertTrue(game(5, "me").breaks.isEmpty())
        assertTrue(game(20, "me", minis = emptySet()).breaks.isEmpty())
        val first = game(20, "me", minis = setOf(Mini.FIRST)).breaks.values
        assertTrue(first.all { it.mini == Mini.FIRST && it.duels.size == 8 })
        for (d in first.flatMap { it.duels }) {
            assertEquals("Things in order, oldest first", d.text)
            // They're named from w to z, in order.
            assertEquals(if (d.a < d.b) 0 else 1, d.first)
        }
    }

    @Test fun `points go to the best, and never to the last`() {
        assertEquals(mapOf("a" to 3, "b" to 2, "c" to 1, "d" to 0), Mini.points(Bonus(Mini.GRAB, 1), mapOf("a" to 20, "b" to 15, "c" to 9, "d" to 2), 4))
        assertEquals(mapOf("a" to 3, "b" to 0), Mini.points(Bonus(Mini.CLOCK, 1), mapOf("a" to -20, "b" to -900), 2))
        assertEquals("a draw", mapOf("a" to 3, "b" to 3, "c" to 0), Mini.points(Bonus(Mini.COUNT, 1), mapOf("a" to 0, "b" to 0, "c" to -5), 3))
        assertEquals("nobody did it", mapOf("a" to 0, "b" to 0), Mini.points(Bonus(Mini.COUNT, 1), mapOf("a" to Mini.NONE, "b" to Mini.NONE), 2))
        assertEquals("alone, it's a medal", mapOf("a" to 2), Mini.points(Bonus(Mini.TUNE, 1), mapOf("a" to 6), 1))
        val eight = Bonus(Mini.FIRST, 1, List(8) { Duel("", "a", "b", 0) })
        assertEquals(listOf(3, 3, 2, 1, 0), listOf(780, 680, 590, 480, 390).map(eight::medal))
        assertEquals("12.4 seconds", Bonus(Mini.SAFE, 1).say(Mini.CRACKED - 12_400)); assertEquals("2 of 3 numbers", Bonus(Mini.SAFE, 1).say(2)); assertEquals("7 of 8", eight.say(700 - 23)); assertEquals("0 of 8", eight.say(-12)); assertEquals("Exactly right", Bonus(Mini.COUNT, 1).say(0)); assertEquals("0.34 seconds out", Bonus(Mini.CLOCK, 1).say(-340))
    }

    @Test fun `a break comes and goes, and the last question is worth double`() {
        var g = game(10, "a", "b")
        repeat(5) { assertNull(g.rest); g = g.right("a").after(Move.Next) }
        assertNotNull(g.rest)
        assertEquals(5, g.streak("a"))
        assertFalse("nobody can answer yet", g.canPlay("a"))
        assertSame(g, g.after(Move.Next))
        g = g.after(Move.Mark("a", 10))
        assertNull(g.rest!!.points)
        assertSame("only once", g, g.after(Move.Mark("a", 99)))
        val left = g.leftMs
        g = g.after(Move.Wait(3_000))
        assertEquals("the question's time hasn't started", left, g.leftMs)
        g = g.after(Move.Mark("b", 12))
        assertEquals(mapOf("a" to 0, "b" to 3), g.rest!!.points)
        assertEquals(5, g.score("a")); assertEquals(3, g.score("b"))
        g = g.after(Move.Next)
        assertNull(g.rest)
        assertEquals(5, g.index)
        repeat(4) { g = g.right("b").after(Move.Next) }
        assertEquals(2, g.worth(g.index))
        g = g.right("b").after(Move.Next)
        assertTrue(g.over)
        assertEquals(3 + 4 + 2, g.score("b"))
        assertEquals(5, g.bestStreak("a")); assertEquals(5, g.bestStreak("b"))
    }

    @Test fun `it doesn't wait for ever, or for anyone who's gone`() {
        var g = game(10, "a", "b", "c")
        repeat(5) { g = g.right("a").after(Move.Next) }
        val late = g.after(Move.Mark("a", 5)).after(Move.Wait(200_000))
        assertEquals(mapOf("a" to 3), late.rest!!.points)
        val gone = g.after(Move.Mark("a", 5)).after(Move.Mark("b", 9)).after(Move.Leave("c"))
        assertEquals(mapOf("a" to 0, "b" to 3), gone.rest!!.points)
    }

    @Test fun `everything about it gets to the other phones`() {
        val asked = Bonus(Mini.FIRST, -77, listOf(Duel("Things", "a", "b", 1)))
        val view = View(47, "a", "h", listOf(Seat("a", "Ann", 4, true, 3)), Stage.MARKED, Turn(1, 5, 0), title = "Quizmas 🎄", picture = 12, worth = 2, bonus = asked, marks = mapOf("a" to -5), points = mapOf("a" to 3), awards = listOf(Award(Prize.STEAL, "a", 2)))
        for (m in listOf(Message.Table(view), Message.Mark(Turn(1, 5, 0), Mini.NONE), Message.Table(view.copy(bonus = null)))) assertEquals(m, Message.read(m.bytes()))
    }

    @Test fun `a hosted game stops for mini-games and gives out awards`() {
        class Phone : Wire { var view: View? = null; override fun send(message: Message) { if (message is Message.Table) view = message.view }; override fun close() {} }
        var now = 0L
        var mine: View? = null
        val host = Host(47, "h", "Hetty", emptyMap(), { now }, Random(1), "Quizmas", 3) { mine = it }
        val ann = Phone()
        host.hear(ann, Message.Hello(VERSION, "a", "Ann", emptyMap()))
        assertTrue(host.start(pool, 10, null, setOf(Form.CHOICE), Mini.entries.toSet()))
        assertEquals("Quizmas" to 3, ann.view!!.title to ann.view!!.picture)
        var rests = 0
        while (mine!!.stage != Stage.OVER) {
            val turn = mine!!.turn
            fun wait(ms: Long) { repeat((ms / 50).toInt()) { now += 50; host.hear(ann, Message.Pong(now)); host.tick() } }
            when (mine!!.stage) {
                Stage.OPEN -> {
                    // Hetty's quicker, but she's wrong every other time.
                    host.buzz(turn, 400); host.hear(ann, Message.Buzz(turn, 500)); wait(2_000)
                    assertEquals("h", mine!!.holder)
                    val right = mine!!.options.indexOf("right")
                    if (turn.question % 2 == 0) host.answer(turn, Reply.Pick(right)) else {
                        host.answer(turn, Reply.Pick((right + 1) % 4))
                        host.hear(ann, Message.Buzz(mine!!.turn, 300)); wait(500)
                        host.hear(ann, Message.Answer(mine!!.turn, Reply.Pick(right)))
                    }
                }
                Stage.BONUS -> {
                    rests++
                    assertEquals("the next question isn't shown early", "", ann.view!!.text)
                    assertEquals(mine!!.bonus, ann.view!!.bonus)
                    host.mark(turn, 5); host.hear(ann, Message.Mark(turn, 9))
                    assertEquals(Stage.MARKED, ann.view!!.stage)
                    assertEquals(3, ann.view!!.points["a"])
                }
                else -> host.next()
            }
        }
        assertEquals(1, rests)
        assertEquals("the last one counts for two", mapOf("h" to 5, "a" to 5 + 1 + 3), ann.view!!.seats.associate { it.key to it.score })
        val awards = ann.view!!.awards.associate { it.prize to (it.player to it.value) }
        assertEquals("a" to 300, awards[Prize.FAST]); assertEquals("a" to 5, awards[Prize.STEAL]); assertEquals("a" to 3, awards[Prize.BONUS]); assertEquals("a", awards[Prize.NEAR]!!.first)
    }

    /** Somebody who needs [see] to tell a coin from a fake, and [reach] to get from one to the next. */
    private fun grab(seed: Int, see: Int, reach: Int): Int {
        val pops = Bonus(Mini.GRAB, seed).pops
        val taken = HashSet<Int>()
        val luck = Random(seed)
        var now = 0
        var score = 0
        while (now < 16_000) {
            val i = pops.indices.firstOrNull { val p = pops[it]; it !in taken && now >= p.at + see && now + reach < p.at + p.stays && (p.real(now - see / 2) || luck.nextInt(100) < 1) }
            if (i == null) { now += 20; continue }
            now += reach
            taken += i
            score += if (pops[i].real(now)) 1 else -2
        }
        return score
    }

    @Test fun `it takes quick hands to get a gold for grabbing coins`() {
        fun average(see: Int, reach: Int) = (1..300).map { grab(it, see, reach) }.average()
        println("slow ${average(450, 330)}, middling ${average(350, 260)}, quick ${average(280, 200)}")
        fun medals(see: Int, reach: Int) = (1..300).map { Bonus(Mini.GRAB, it).medal(grab(it, see, reach)) }.average()
        println("medals: slow ${medals(450, 330)}, middling ${medals(350, 260)}, quick ${medals(280, 200)}")
        assertTrue(medals(450, 330) < 1.3 && medals(350, 260) in 1.0..2.3 && medals(280, 200) > 2.0)
    }

    @Test fun `true and false come up about as often, without long runs`() {
        val luck = Random(3)
        var kept = 0
        // A new one for every game, picking up where the last left off.
        val all = List(20_000) { var it = false; Truths(kept, luck) { n -> kept = n }.next().also { b -> it = b }; it }
        assertTrue("${all.count { it }}", all.count { it } in 9_900..10_100)
        var run = 0; var last = false; var longest = 0; var fives = 0
        for (b in all) { run = if (b == last) run + 1 else 1; last = b; longest = maxOf(longest, run); if (run == 5) fives++ }
        // With a coin there'd be about 625 runs of five.
        assertTrue("$longest $fives", longest <= 8 && fives < 100)
        // And never so even that it gives the next one away.
        val after = all.windowed(3).filter { it[0] && it[1] }
        assertTrue(after.count { it[2] } > after.size / 12)
    }
}
