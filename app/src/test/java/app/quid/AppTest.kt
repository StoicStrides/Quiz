package app.quid

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Opens the app the way a phone does. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-xxhdpi")
class AppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun `opens, plays and can be stopped`() {
        rule.waitUntilAtLeastOneExists(hasText("Start") and isEnabled(), 20_000)
        rule.onNodeWithText("Start").performClick()
        rule.onNodeWithText("1 of 10").assertExists()
        rule.onNodeWithText("Pass").performClick()
        rule.onNodeWithText("Bad question?").performClick()
        rule.onNodeWithText("Removed. Undo").assertExists()
        rule.onNodeWithText("Next").performClick()
        rule.onNodeWithText("2 of 10").assertExists()

        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText("Keep playing").performClick()
        rule.onNodeWithText("2 of 10").assertExists()
        rule.activityRule.scenario.recreate()
        rule.onNodeWithText("2 of 10").assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText("Stop").performClick()

        rule.onNodeWithText("Settings").performScrollTo().performClick()
        rule.onNodeWithText("You’ve removed 1 question.").assertExists()
        rule.onNodeWithText("Done").performScrollTo().performClick()
        rule.onNodeWithText("Start").assertExists()
    }

    @Test fun `a mini-game comes after five questions, and then the sixth`() {
        rule.waitUntilAtLeastOneExists(hasText("Start") and isEnabled(), 20_000)
        rule.onNodeWithText("Start").performClick()
        repeat(5) { n ->
            rule.onNodeWithText("${n + 1} of 10").assertExists()
            rule.onNodeWithText("Pass").performClick()
            rule.onNodeWithText("Next").assertExists()
            // From here on, something's always moving.
            if (n == 4) rule.mainClock.autoAdvance = false
            rule.onNodeWithText("Next").performClick()
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithText("Bonus round").assertExists()
        rule.onNodeWithText("Ready?").assertExists()
        // Nobody touches it, so it ends by itself.
        var waited = 0
        while (rule.onAllNodesWithText("Next round").fetchSemanticsNodes().isEmpty()) {
            rule.mainClock.advanceTimeBy(2_000)
            waited += 2
            check(waited < 110) { "It never ended" }
        }
        rule.mainClock.advanceTimeBy(3_000)
        rule.onNodeWithText("No medal this time").assertExists()
        rule.onNodeWithText("Next round").performClick()
        rule.mainClock.advanceTimeBy(1_000)
        rule.mainClock.autoAdvance = true
        rule.onNodeWithText("6 of 10").assertExists()
    }
}
