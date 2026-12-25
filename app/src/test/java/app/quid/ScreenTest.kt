package app.quid

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.quid.core.Asked
import app.quid.core.Category
import app.quid.core.Game
import app.quid.core.Move
import app.quid.core.Question
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private fun ask(category: Category, text: String, right: Int, vararg options: String) =
    Asked(Question(text, category, null, text, options[right], options.filterIndexed { i, _ -> i != right }), options.toList())

private val asked = listOf(
    ask(Category.NATURE, "What is a baby hare called?", 2, "Pup", "Fawn", "Leveret", "Kid"),
    ask(Category.GEOGRAPHY, "What is the capital of Bosnia and Herzegovina?", 0, "Sarajevo", "Skopje", "Belgrade", "Podgorica"),
    ask(Category.SCREEN, "Which film follows Oskar, a businessman who saves Jewish workers during World War Two?", 3, "The Pianist", "The Great Dictator", "Life Is Beautiful", "Schindler’s List"),
    ask(Category.MUSIC, "Which musical features the song Any Dream Will Do?", 1, "Fiddler on the Roof", "Joseph and the Amazing Technicolor Dreamcoat", "Les Misérables", "Guys and Dolls"),
)
private val fresh = Game(asked, listOf(QuidModel.ME), 20_000)
private fun Game.go(vararg moves: Move) = moves.fold(this) { g, m -> g.after(m) }
private fun say(n: Int) = Move.Answer(QuidModel.ME, n)
private val right = fresh.go(Move.Wait(6_400), say(2))
private val wrong = right.go(Move.Next, Move.Wait(3_000), say(3))
private val long = wrong.go(Move.Next, Move.Wait(12_300))
private val out = long.go(Move.Wait(60_000))
private val song = out.go(Move.Next)
private val done = song.go(say(1), Move.Next)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-xxhdpi")
class ScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    /** Draws every screen in both themes into build/screens, for looking at. */
    @Test fun pictures() = draw("")

    @Test @Config(fontScale = 1.8f, qualifiers = "w360dp-h640dp-xhdpi")
    fun `pictures on a small phone with big text`() = draw("small-")

    private fun draw(prefix: String) {
        val folder = File("build/screens").apply { mkdirs() }
        var name by mutableStateOf("")
        var dark by mutableStateOf(false)
        rule.setContent {
            Look(dark) {
                Shown {
                    when (name) {
                        "1-home" -> HomeScreen(Choices(categories = Category.entries.toSet() - Category.SPORT - Category.FOOD), true, 2_644, {}, {}, {})
                        "2-question" -> GameScreen(fresh.go(Move.Wait(6_400)), false, {}, {})
                        "3-right" -> GameScreen(right, false, {}, {})
                        "4-wrong" -> GameScreen(wrong, false, {}, {})
                        "5-long" -> GameScreen(long, false, {}, {})
                        "6-song" -> GameScreen(song, false, {}, {})
                        "7-score" -> ScoreScreen(done, {}, {})
                        "8-about" -> AboutScreen(Choices(), 3_060, 7_472, true, 2, {}, {}, {}, {}, {})
                    }
                }
            }
        }
        for (night in listOf(false, true)) for (n in listOf("1-home", "2-question", "3-right", "4-wrong", "5-long", "6-song", "7-score", "8-about")) {
            dark = night
            name = n
            rule.waitForIdle()
            val view = rule.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            rule.runOnUiThread { view.draw(Canvas(bitmap)) }
            File(folder, "$prefix$n-${if (night) "dark" else "light"}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun `a game can be played by touch`() {
        var game by mutableStateOf(fresh)
        rule.setContent { Look { Shown { if (game.over) ScoreScreen(game, {}, {}) else GameScreen(game, false, { game = game.after(it) }, {}) } } }
        rule.onNodeWithText("Leveret").performScrollTo().performClick()
        rule.onNodeWithText("That’s right").assertExists()
        rule.onNodeWithText("Pup").assertIsNotEnabled()
        rule.onNodeWithText("Next").performScrollTo().performClick()
        rule.onNodeWithText("Pass").performScrollTo().performClick()
        rule.onNodeWithText("Passed").assertExists()
        rule.onNodeWithText("Next").performScrollTo().performClick()
        rule.onNodeWithText("The Pianist").performScrollTo().performClick()
        rule.onNodeWithText("Not this time").assertExists()
        rule.onNodeWithText("Next").performScrollTo().performClick()
        game = game.after(Move.Wait(20_000))
        rule.onNodeWithText("Out of time").assertExists()
        rule.onNodeWithText("See your score").performScrollTo().performClick()
        rule.onNodeWithText("out of 4").assertExists()
        assertEquals(1, game.score(QuidModel.ME))
    }

    @Test fun `the answers stay where they are once you've chosen`() {
        var game by mutableStateOf(fresh)
        rule.setContent { Look { Shown { GameScreen(game, false, { game = game.after(it) }, {}) } } }
        fun places() = listOf("Pup", "Fawn", "Leveret", "Kid").map { rule.onNodeWithText(it).getUnclippedBoundsInRoot().top }
        val before = places()
        rule.onNodeWithText("Kid").performClick()
        assertEquals(before, places())
    }

    @Test fun `a game needs a subject`() {
        var choices by mutableStateOf(Choices(categories = setOf(Category.MUSIC)))
        rule.setContent { Look { Shown { HomeScreen(choices, true, 5, { choices = it }, {}, {}) } } }
        rule.onNodeWithText("Start").assertIsEnabled()
        rule.onNodeWithText("Music").performClick()
        rule.onNodeWithText("Start").assertIsNotEnabled()
        rule.onNodeWithText("Choose all").performClick()
        assertTrue(choices.categories.size == Category.entries.size)
    }
}
