package app.quid

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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

        rule.onNodeWithText("Questions and privacy").performScrollTo().performClick()
        rule.onNodeWithText("You’ve removed 1 question.").assertExists()
        rule.onNodeWithText("Done").performScrollTo().performClick()
        rule.onNodeWithText("Start").assertExists()
    }
}
