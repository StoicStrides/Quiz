package app.quid

import android.app.Application
import android.content.pm.PackageManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.quid.core.Category
import app.quid.core.Form
import app.quid.core.Level
import app.quid.core.Mini
import app.quid.core.Move
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Plays with the real question packs, and starts Quid again to see what it kept. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ModelTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private fun open() = QuidModel(app, Dispatchers.Unconfined).also { shadowOf(Looper.getMainLooper()).idle(); assertTrue(it.ready) }

    private fun QuidModel.playThrough(): List<String> {
        start()
        val ids = game!!.questions.map { it.question.id }
        while (!game!!.over) {
            if (game!!.rest != null) play(Move.Mark(QuidModel.ME, Mini.NONE)) else play(Move.Answer(QuidModel.ME, game!!.asked.best()))
            play(Move.Next)
        }
        return ids
    }

    @Test fun `no question comes back, even after closing Quid`() {
        val total = open().unseen
        val seen = HashSet<String>()
        repeat(5) {
            val quid = open()
            quid.choose(quid.choices.copy(count = 30))
            val ids = quid.playThrough()
            assertEquals(31, quid.game!!.score(QuidModel.ME))
            assertTrue("repeated", ids.none { it in seen })
            seen += ids
            assertEquals(total - seen.size, open().unseen)
        }
    }

    @Test fun `only questions that were shown count as seen`() {
        val quid = open()
        val total = quid.unseen
        quid.start()
        quid.play(Move.Pass(QuidModel.ME))
        quid.play(Move.Next)
        quid.leave()
        assertNull(quid.game)
        assertEquals(total - 2, quid.unseen)
        quid.forgetSeen()
        assertEquals(total, open().unseen)
    }

    @Test fun `the choices are kept and used`() {
        open().choose(Choices(20, 0, setOf(Category.FOOD, Category.SPORT), setOf(Level.HARD)))
        val quid = open()
        assertEquals(Choices(20, 0, setOf(Category.FOOD, Category.SPORT), setOf(Level.HARD)), quid.choices)
        quid.start()
        assertEquals(20, quid.game!!.questions.size)
        assertNull(quid.game!!.limitMs)
        assertTrue(quid.game!!.questions.all { it.question.category in quid.choices.categories && it.question.level == Level.HARD })
    }

    @Test fun `a removed question stays away until it's put back`() {
        val quid = open()
        val total = quid.unseen
        quid.start()
        val bad = quid.game!!.asked.question
        quid.leave()
        quid.forgetSeen()
        quid.setRemoved(bad.id, true)
        val again = open()
        assertEquals(total - 1, again.unseen)
        assertTrue(bad.text in again.removedAsText())
        again.restoreRemoved()
        assertEquals(total, open().unseen)
    }

    @Test fun `each level has its own questions and together they're all of them`() {
        val quid = open()
        assertEquals(quid.total, quid.unseen)
        assertEquals(quid.total, Level.entries.sumOf { quid.choose(quid.choices.copy(levels = setOf(it))); quid.unseen })
    }

    @Test fun `Quid can't go online`() {
        assertEquals(PackageManager.PERMISSION_DENIED, app.checkSelfPermission(android.Manifest.permission.INTERNET))
        assertNotNull(app.packageManager)
    }

    @Test fun `every way of answering comes up, and only the ones that were chosen`() {
        val quid = open()
        quid.choose(quid.choices.copy(count = 30))
        quid.start()
        assertEquals(Form.entries.toSet(), quid.game!!.questions.map { it.form }.toSet())
        quid.leave()
        quid.choose(quid.choices.copy(forms = setOf(Form.TYPE, Form.ORDER)))
        assertEquals(setOf(Form.TYPE, Form.ORDER), open().choices.forms)
        quid.start()
        assertEquals(setOf(Form.TYPE, Form.ORDER), quid.game!!.questions.map { it.form }.toSet())
    }

    @Test fun `playing by voice leaves out whatever has to be seen`() {
        val quid = open()
        val all = quid.pool.size
        quid.choose(quid.choices.copy(count = 30, aloud = true, speaker = Speaker.RUBY, pace = Pace.QUICK))
        assertTrue(quid.pool.size < all && quid.pool.none { it.needsEyes || Form.PAIRS in it.forms })
        quid.start()
        assertNotNull(quid.quizmaster)
        assertEquals(Speaker.RUBY, quid.quizmaster!!.speaker)
        quid.leave()
        assertNull(quid.quizmaster)
        assertEquals(Pace.QUICK, open().choices.pace)
        // It's only for a game on your own.
        quid.choose(quid.choices.copy(way = Way.HOST))
        assertEquals(all, quid.pool.size)
    }

    @Test fun `a question behind a mini-game doesn't count as seen until it's shown`() {
        val quid = open()
        val total = quid.unseen
        quid.start()
        repeat(5) { quid.play(Move.Pass(QuidModel.ME)); quid.play(Move.Next) }
        assertNotNull(quid.game!!.rest)
        assertEquals(total - 5, quid.unseen)
        quid.play(Move.Mark(QuidModel.ME, 1)); quid.play(Move.Next)
        assertEquals(total - 6, quid.unseen)
        quid.leave()
        quid.choose(quid.choices.copy(minis = emptySet()))
        quid.start()
        assertTrue(quid.game!!.breaks.isEmpty() && !quid.game!!.grand)
        quid.choose(quid.choices.copy(aloud = true, minis = Mini.entries.toSet()))
        quid.start()
        assertTrue(quid.game!!.breaks.values.all { it.mini == Mini.FIRST && it.duels.size == 5 })
    }
}
