package de.flkaiser.audioanalyzer

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import de.flkaiser.audioanalyzer.screenshots.NoActions
import de.flkaiser.audioanalyzer.settings.AppSettings
import de.flkaiser.audioanalyzer.settings.SettingsForm
import de.flkaiser.audioanalyzer.ui.BpmMethod
import de.flkaiser.audioanalyzer.ui.BpmScreen
import de.flkaiser.audioanalyzer.ui.LiveMode
import de.flkaiser.audioanalyzer.ui.LiveUiState
import de.flkaiser.audioanalyzer.ui.AudioAnalyzerTheme
import de.flkaiser.audioanalyzer.ui.Page
import de.flkaiser.audioanalyzer.ui.TapSession
import de.flkaiser.audioanalyzer.ui.UiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Taps on the BPM counter must show up right away, not only after switching modes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h820dp-xhdpi")
class BpmTapTest {

    @get:Rule
    val compose = createComposeRule()

    private val taps = TapSession()

    private fun showTapPad() = compose.setContent {
        val state = UiState(
            page = Page.LIVE,
            form = SettingsForm.from(AppSettings()),
            live = LiveUiState(mode = LiveMode.BPM, bpmMethod = BpmMethod.TAP),
        )
        AudioAnalyzerTheme(dark = false, dynamicColor = false) {
            BpmScreen(state, NoActions, landscape = false, taps = taps, onPhoneAudio = {}, onFilters = {})
        }
    }

    private fun tap() {
        compose.onNodeWithText("TAP").performTouchInput {
            down(center)
            up()
            advanceEventTime(500) // well apart, so no tap is dropped as a double touch
        }
        compose.waitForIdle()
    }

    @Test
    fun readoutsFollowEveryTap() {
        showTapPad()
        compose.onNodeWithText("Tap the circle along with the beat").assertExists()

        compose.onAllNodesWithText("-").assertCountEquals(3)

        tap()
        compose.onNodeWithText("Keep tapping…").assertExists()
        compose.onNodeWithText("1").assertExists() // the Taps tile

        tap()
        tap()
        compose.onNodeWithText("Pause for 3 s to start over").assertExists()
        compose.onNodeWithText("3").assertExists() // the Taps tile
        // The big readout, Recent and Peak all show a tempo instead of "-".
        compose.onAllNodesWithText("-").assertCountEquals(0)
    }

    @Test
    fun resetShowsThePreviousSessionRightAway() {
        showTapPad()
        tap()
        tap()
        compose.onNodeWithContentDescription("Reset taps").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Tap the circle along with the beat").assertExists()
        compose.onNodeWithText("· 2 taps ·", substring = true).assertExists()
    }
}
