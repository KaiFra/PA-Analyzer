package de.flkaiser.audioanalyzer

import android.Manifest
import android.app.Activity
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import de.flkaiser.audioanalyzer.dsp.LiveSettings
import de.flkaiser.audioanalyzer.dsp.TempoSettings
import de.flkaiser.audioanalyzer.live.LiveSource
import de.flkaiser.audioanalyzer.screenshots.DemoRoom
import de.flkaiser.audioanalyzer.screenshots.NoActions
import de.flkaiser.audioanalyzer.screenshots.NoRoomActions
import de.flkaiser.audioanalyzer.settings.AppSettings
import de.flkaiser.audioanalyzer.settings.SettingsForm
import de.flkaiser.audioanalyzer.ui.AppActions
import de.flkaiser.audioanalyzer.ui.AppScaffold
import de.flkaiser.audioanalyzer.ui.AudioAnalyzerTheme
import de.flkaiser.audioanalyzer.ui.BpmMethod
import de.flkaiser.audioanalyzer.ui.LiveMode
import de.flkaiser.audioanalyzer.ui.LiveUiState
import de.flkaiser.audioanalyzer.ui.Page
import de.flkaiser.audioanalyzer.ui.RoomActions
import de.flkaiser.audioanalyzer.ui.RoomPhase
import de.flkaiser.audioanalyzer.ui.RoomScreen
import de.flkaiser.audioanalyzer.ui.RoomUiState
import de.flkaiser.audioanalyzer.ui.UiState
import de.flkaiser.audioanalyzer.ui.liveAudioNote
import de.flkaiser.audioanalyzer.ui.roundAveraging
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** The settings of the spectrum, the BPM counter and the room map are pages like those of every other tool. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h820dp-xhdpi")
class ToolSettingsTest {

    @get:Rule
    val compose = createComposeRule()

    /** Keeps the state the pages change; everything else does nothing. */
    private class Actions(initial: UiState) : AppActions by NoActions {
        val state = MutableStateFlow(initial)
        var visible = false
        override fun selectPage(page: Page) = state.update { it.copy(page = page) }
        override fun setLiveVisible(visible: Boolean) { this.visible = visible }
        override fun updateLiveSettings(settings: LiveSettings) = state.update { it.copy(live = it.live.copy(settings = settings)) }
        override fun updateTempoSettings(settings: TempoSettings) = state.update { it.copy(live = it.live.copy(tempo = settings.normalized())) }
    }

    @Before
    fun permissions() =
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)

    private fun show(page: Page, live: LiveUiState = LiveUiState(running = true)): Actions {
        val actions = Actions(UiState(page = page, form = SettingsForm.from(AppSettings()), live = live))
        compose.setContent {
            val state by actions.state.collectAsState()
            AudioAnalyzerTheme(dark = false, dynamicColor = false) { AppScaffold(state, actions) }
        }
        return actions
    }

    private fun click(text: String) = compose.onNodeWithText(text).performClick()
    private fun open(description: String) = compose.onNodeWithContentDescription(description).performClick()
    private fun back() = open("Back")
    private fun assertShown(text: String) = compose.onNodeWithText(text).assertExists()
    private fun assertNotShown(text: String) = compose.onNodeWithText(text).assertDoesNotExist()

    // ---- Spectrum ----

    @Test
    fun spectrumSettingsShowTheGlobalAudioPathAndApplyAtOnce() {
        val actions = show(Page.LIVE)
        assertTrue(actions.visible)
        open("Spectrum settings")
        assertShown("Spectrum settings")
        assertShown(AUDIO_CARD)
        assertEquals("the analyzer pauses behind its settings", false, actions.visible)

        click("16k")
        assertEquals(16_384, actions.state.value.live.settings.fftSize)
        compose.onNodeWithText("Reset to defaults").performScrollTo().performClick()
        assertEquals(LiveSettings(), actions.state.value.live.settings)

        back()
        assertNotShown(AUDIO_CARD)
        assertTrue(actions.visible)
    }

    @Test
    fun resetKeepsTheGlobalSampleRate() {
        val actions = show(Page.LIVE, LiveUiState(settings = LiveSettings(sampleRate = 96_000, fftSize = 1_024)))
        open("Spectrum settings")
        compose.onNodeWithText("Reset to defaults").performScrollTo().performClick()
        assertEquals(LiveSettings(sampleRate = 96_000), actions.state.value.live.settings)
    }

    @Test
    fun everyAveragingStepIsValid() {
        val actions = show(Page.LIVE)
        open("Spectrum settings")
        val slider = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
        slider.performScrollTo()
        for (i in 0..19) {
            slider.performSemanticsAction(SemanticsActions.SetProgress) { it(i * 0.05f) }
            compose.waitForIdle()
            val s = actions.state.value.live.settings
            assertEquals(i * 0.05, s.averaging, 1e-9)
            assertEquals("step $i", emptyList<String>(), s.validate())
        }
        assertEquals(LiveSettings.MAX_AVERAGING, roundAveraging(19 * 0.05), 0.0)
    }

    @Test
    fun backFromTheGlobalSettingsReopensTheToolsSettings() {
        val actions = show(Page.LIVE)
        open("Spectrum settings")
        click("Change")
        assertEquals(Page.SETTINGS, actions.state.value.page)
        back()
        assertEquals(Page.LIVE, actions.state.value.page)
        assertShown("Spectrum settings")
        back()
        assertNotShown("Spectrum settings")
        assertEquals(Page.LIVE, actions.state.value.page)
        back()
        assertEquals(Page.HOME, actions.state.value.page)
    }

    @Test
    fun theWikiLeadsBackToTheSettingsItWasOpenedFrom() {
        val actions = show(Page.LIVE)
        open("Spectrum settings")
        compose.onAllNodesWithContentDescription("Explanation")[1].performClick()
        assertEquals(Page.WIKI, actions.state.value.page)
        back()
        assertShown("Spectrum settings")

        // Also with the global settings in between.
        click("Change")
        compose.onAllNodesWithContentDescription("Explanation")[0].performClick()
        assertEquals(Page.WIKI, actions.state.value.page)
        back()
        assertEquals(Page.SETTINGS, actions.state.value.page)
        back()
        assertShown("Spectrum settings")
    }

    @Test
    fun leavingTheToolClosesItsSettings() {
        val actions = show(Page.LIVE)
        open("Spectrum settings")
        actions.selectPage(Page.HOME)
        compose.waitForIdle()
        actions.selectPage(Page.LIVE)
        compose.waitForIdle()
        assertNotShown("Spectrum settings")
    }

    @Test
    fun barsStayWhileTheSettingsAreOpenButNotAfterLeaving() {
        val actions = show(Page.LIVE)
        click("FFT")
        assertShown("1/3 octave")
        open("Spectrum settings")
        click("Change")
        back()
        back()
        assertShown("1/3 octave")
        actions.selectPage(Page.HOME)
        compose.waitForIdle()
        actions.selectPage(Page.LIVE)
        compose.waitForIdle()
        assertShown("FFT")
    }

    // ---- BPM counter ----

    @Test
    fun tapsStayWhileTheSettingsAreOpen() {
        show(Page.LIVE, LiveUiState(mode = LiveMode.BPM, bpmMethod = BpmMethod.TAP))
        repeat(3) {
            compose.onNodeWithText("TAP").performTouchInput {
                down(center)
                up()
                advanceEventTime(500)
            }
            compose.waitForIdle()
        }
        assertShown("Pause for 3 s to start over")
        open("BPM counter settings")
        assertShown(AUDIO_CARD)
        assertNotShown("Pause for 3 s to start over")
        back()
        assertShown("Pause for 3 s to start over")
        assertShown("3") // the Taps tile
    }

    @Test
    fun tempoFiltersApplyAtOnce() {
        val actions = show(Page.LIVE, LiveUiState(mode = LiveMode.BPM, running = true))
        click("Filters")
        click("Hi-hats")
        assertEquals(5_000.0, actions.state.value.live.tempo.highPassHz)
        assertNull(actions.state.value.live.tempo.lowPassHz)
        compose.onNodeWithText("Reset to defaults").performScrollTo().performClick()
        assertEquals(TempoSettings(), actions.state.value.live.tempo)
    }

    @Test
    fun theNoteSaysWhatOfTheAudioPathIsNotUsed() {
        assertNull(liveAudioNote(LiveUiState()))
        assertNull(liveAudioNote(LiveUiState(mode = LiveMode.BPM)))
        val tap = liveAudioNote(LiveUiState(mode = LiveMode.BPM, bpmMethod = BpmMethod.TAP, source = LiveSource.PHONE))
        assertTrue(tap!!, tap.startsWith("Tap doesn't listen"))
        // Tap is a method of the BPM counter only.
        assertNull(liveAudioNote(LiveUiState(mode = LiveMode.SPECTRUM, bpmMethod = BpmMethod.TAP)))
        val phone = liveAudioNote(LiveUiState(source = LiveSource.PHONE))!!
        assertTrue(phone, "only the sample rate" in phone && "permission" !in phone)
        assertTrue("permission" in liveAudioNote(LiveUiState(source = LiveSource.PHONE, phoneCaptureActive = true))!!)
    }

    // ---- Room map ----

    private class Tracking : RoomActions by NoRoomActions {
        val calls = mutableListOf<String>()
        override fun resumeTracking(activity: Activity) { calls += "resume" }
        override fun pauseTracking() { calls += "pause" }
    }

    private fun showRoom(phase: RoomPhase = RoomPhase.Idle): Triple<Actions, Tracking, MutableList<String>> {
        val actions = Actions(UiState(page = Page.ROOM, form = SettingsForm.from(AppSettings())))
        val tracking = Tracking()
        val preview = mutableListOf<String>()
        compose.setContent {
            val state by actions.state.collectAsState()
            AudioAnalyzerTheme(dark = false, dynamicColor = false) {
                AppScaffold(state, actions) { landscape, settingsOpen ->
                    RoomScreen(
                        RoomUiState(survey = DemoRoom.survey, phase = phase), tracking, state, landscape, settingsOpen,
                        onChangeAudio = { actions.selectPage(Page.SETTINGS) },
                        cameraPreview = {
                            DisposableEffect(Unit) {
                                preview += "shown"
                                onDispose { preview += "gone" }
                            }
                        },
                    )
                }
            }
        }
        compose.waitForIdle()
        return Triple(actions, tracking, preview)
    }

    @Test
    fun cameraTrackingRunsOnBehindTheRoomSettings() {
        val (actions, tracking, preview) = showRoom()
        assertTrue("resume" in tracking.calls)
        tracking.calls.clear()
        open("Room map settings")
        assertShown("Room map settings")
        assertShown(AUDIO_CARD)
        // The covered map is hidden from screen readers.
        compose.onNodeWithContentDescription("Share as CSV").assertDoesNotExist()
        back()
        compose.onNodeWithContentDescription("Share as CSV").assertExists()
        assertEquals(emptyList<String>(), tracking.calls)
        assertEquals(listOf("shown"), preview)

        // The global settings are a page of their own and pause it.
        open("Room map settings")
        click("Change")
        assertEquals(Page.SETTINGS, actions.state.value.page)
        compose.waitForIdle()
        assertEquals(listOf("pause"), tracking.calls)
        back()
        assertShown("Room map settings")
        assertEquals("resume", tracking.calls.last())
    }

    @Test
    fun theAudioPathCannotChangeDuringARoomMeasurement() {
        showRoom(RoomPhase.Measuring(0.5))
        open("Room map settings")
        compose.onNodeWithText("Change").assertIsNotEnabled()
    }

    private companion object {
        const val AUDIO_CARD = "Audio, same for all tools"
    }
}
