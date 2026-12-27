package de.flkaiser.audioanalyzer

import android.view.View
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.unit.height
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.Manifest
import android.app.Activity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.percentOffset
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import de.flkaiser.audioanalyzer.dsp.LiveSettings
import de.flkaiser.audioanalyzer.dsp.TempoSettings
import de.flkaiser.audioanalyzer.live.LiveSource
import de.flkaiser.audioanalyzer.room.PositionSource
import de.flkaiser.audioanalyzer.screenshots.DemoRoom
import de.flkaiser.audioanalyzer.screenshots.DemoTools
import de.flkaiser.audioanalyzer.screenshots.NoActions
import de.flkaiser.audioanalyzer.screenshots.NoRoomActions
import de.flkaiser.audioanalyzer.screenshots.ToolScreenshotTest
import de.flkaiser.audioanalyzer.settings.AppSettings
import de.flkaiser.audioanalyzer.settings.SettingsForm
import de.flkaiser.audioanalyzer.tools.spl.SplSettingsContent
import de.flkaiser.audioanalyzer.ui.AppActions
import de.flkaiser.audioanalyzer.ui.AppScaffold
import de.flkaiser.audioanalyzer.ui.AudioAnalyzerTheme
import de.flkaiser.audioanalyzer.ui.BpmMethod
import de.flkaiser.audioanalyzer.ui.LIVE_Y
import de.flkaiser.audioanalyzer.ui.LiveMode
import de.flkaiser.audioanalyzer.ui.LiveUiState
import de.flkaiser.audioanalyzer.ui.LiveViewState
import de.flkaiser.audioanalyzer.ui.Page
import de.flkaiser.audioanalyzer.ui.RoomActions
import de.flkaiser.audioanalyzer.ui.RoomPhase
import de.flkaiser.audioanalyzer.ui.RoomScreen
import de.flkaiser.audioanalyzer.ui.RoomUiState
import de.flkaiser.audioanalyzer.ui.ToolSettingsPage
import de.flkaiser.audioanalyzer.ui.UiState
import de.flkaiser.audioanalyzer.ui.liveAudioNote
import de.flkaiser.audioanalyzer.ui.roundAveraging
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
        override fun selectLiveSource(source: LiveSource) = state.update { it.copy(live = it.live.copy(source = source)) }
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

    // ---- Keyboard ----

    @Test
    fun theLastFieldsAreReachedAboveTheKeyboard() {
        lateinit var view: View
        compose.setContent {
            view = LocalView.current
            val state = UiState(page = Page.SWEEP_SETTINGS, form = SettingsForm.from(AppSettings()))
            AudioAnalyzerTheme(dark = false, dynamicColor = false) { AppScaffold(state, NoActions) }
        }
        fun bottomOf(text: String) = compose.onNodeWithText(text).performScrollTo().getUnclippedBoundsInRoot().bottom
        val keyboard = 350.dp
        val screen = compose.onRoot().getUnclippedBoundsInRoot().height
        assertTrue("the test needs a field that the keyboard would cover", bottomOf("Silence after") > screen - keyboard)
        openKeyboard(view, keyboard)
        assertTrue("${bottomOf("Silence after")} of $screen", bottomOf("Silence after") <= screen - keyboard)
    }

    /** Held sideways, the keyboard leaves little of the page: the audio card makes room for the field. */
    @Test
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi")
    fun aFieldFitsAboveTheKeyboardInLandscape() {
        lateinit var view: View
        compose.setContent {
            view = LocalView.current
            val state = UiState(page = Page.SPL, form = SettingsForm.from(AppSettings()))
            AudioAnalyzerTheme(dark = false, dynamicColor = false) {
                // Below the status bar and the top bar, like in the app.
                Box(Modifier.fillMaxSize().padding(top = 72.dp).imePadding()) {
                    ToolSettingsPage(state, onChangeAudio = {}) { SplSettingsContent(DemoTools.spl, ToolScreenshotTest.NoSpl) }
                }
            }
        }
        assertShown(AUDIO_CARD)
        openKeyboard(view, 200.dp)
        val field = compose.onNodeWithText("Reference dB").performScrollTo()
        assertEquals(field.getUnclippedBoundsInRoot().height, field.getBoundsInRoot().height)
        assertTrue(field.getBoundsInRoot().bottom <= 160.dp)
        assertNotShown(AUDIO_CARD)
        openKeyboard(view, 0.dp)
        assertShown(AUDIO_CARD)
    }

    private fun openKeyboard(view: View, height: Dp) {
        compose.runOnIdle {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, with(compose.density) { height.roundToPx() }))
                .setVisible(WindowInsetsCompat.Type.ime(), height > 0.dp)
            ViewCompat.dispatchApplyWindowInsets(view.rootView, insets.build())
        }
        compose.waitForIdle()
    }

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
    fun theSourceIsChosenInTheSettingsOnly() {
        val actions = show(Page.LIVE)
        assertNotShown("Microphone")
        assertNotShown("Phone audio")
        actions.state.update { it.copy(live = it.live.copy(mode = LiveMode.BPM)) }
        compose.waitForIdle()
        assertNotShown("Microphone")
        assertNotShown("Phone audio")
        open("BPM counter settings")
        compose.onNodeWithText("Phone audio").assertExists()
        // Tapping needs no source.
        actions.state.update { it.copy(live = it.live.copy(bpmMethod = BpmMethod.TAP)) }
        compose.waitForIdle()
        assertNotShown("Phone audio")
        actions.state.update { it.copy(live = it.live.copy(mode = LiveMode.SPECTRUM, source = LiveSource.PHONE, phoneCaptureActive = true)) }
        compose.waitForIdle()
        click("Microphone")
        assertEquals(LiveSource.MICROPHONE, actions.state.value.live.source)
    }

    @Test
    fun phoneAudioWithoutPermissionOffersTheMicrophone() {
        val actions = show(Page.LIVE, LiveUiState(source = LiveSource.PHONE))
        assertShown("Start capture")
        actions.state.update { it.copy(live = it.live.copy(mode = LiveMode.BPM)) }
        compose.waitForIdle()
        assertShown("Start capture")
        click("Use microphone")
        assertEquals(LiveSource.MICROPHONE, actions.state.value.live.source)
        assertNotShown("Start capture")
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

    @Test
    fun cursorStaysWhileTheSettingsAreOpenButNotAfterLeaving() {
        val actions = show(Page.LIVE)
        compose.onRoot().performTouchInput { click(percentOffset(0.6f, 0.4f)) }
        compose.onNodeWithText("Cursor", substring = true).assertExists()
        open("Spectrum settings")
        click("Change")
        back()
        back()
        compose.onNodeWithText("Cursor", substring = true).assertExists()
        actions.selectPage(Page.HOME)
        compose.waitForIdle()
        actions.selectPage(Page.LIVE)
        compose.waitForIdle()
        compose.onNodeWithText("Cursor", substring = true).assertDoesNotExist()
    }

    @Test
    fun zoomStartsOverOnlyWithANewSampleRateOrReset() {
        val view = LiveViewState()
        val chart = view.chart(48_000)
        chart.gestures { LIVE_Y }.zoom(4.0, 1.0, 0.5, 0.5)
        assertTrue(chart.xRange != chart.fullX)
        assertSame(chart, view.chart(48_000))
        val other = view.chart(96_000)
        assertNotSame(chart, other)
        assertEquals(48_000.0, other.xRange.endInclusive, 0.0)
        view.reset()
        assertNotSame(other, view.chart(96_000))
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

    /** Material's RangeSlider jumps to the finger even when the page takes the gesture for scrolling. */
    private fun scrollFromTheTempoRange(bpm: Int) {
        val actions = show(Page.LIVE, LiveUiState(mode = LiveMode.BPM, running = true))
        click("Filters")
        val label = compose.onNodeWithText("Tempo range").fetchSemanticsNode().boundsInRoot
        val finger = Offset(36f + (bpm - 30) / 270f * 728f, label.bottom + 48f) // on the track below the label
        compose.onRoot().performTouchInput {
            down(finger)
            for (i in 1..20) moveTo(finger - Offset(0f, 15f * i))
            up()
        }
        compose.waitForIdle()
        assertTrue("the page scrolls", compose.onNodeWithText("Tempo range").fetchSemanticsNode().boundsInRoot.top < label.top)
        assertEquals(TempoSettings(), actions.state.value.live.tempo)
        assertShown("60-200 BPM")
    }

    @Test
    fun scrollingOverTheLowerThumbKeepsTheTempoRange() = scrollFromTheTempoRange(bpm = 100)

    @Test
    fun scrollingOverTheUpperThumbKeepsTheTempoRange() = scrollFromTheTempoRange(bpm = 165)

    @Test
    fun aTapOnTheTempoRangeStillSetsIt() {
        val actions = show(Page.LIVE, LiveUiState(mode = LiveMode.BPM, running = true))
        click("Filters")
        val label = compose.onNodeWithText("Tempo range").fetchSemanticsNode().boundsInRoot
        compose.onRoot().performTouchInput { click(Offset(36f + 70 / 270f * 728f, label.bottom + 48f)) }
        compose.waitForIdle()
        assertEquals(100.0, actions.state.value.live.tempo.minBpm, 5.0)
        assertEquals(200.0, actions.state.value.live.tempo.maxBpm, 10.0)
    }

    @Test
    fun theTempoRangeAlwaysSpansAnOctave() {
        val actions = show(Page.LIVE, LiveUiState(mode = LiveMode.BPM, running = true))
        click("Filters")
        val upper = compose.onNode(SemanticsMatcher("upper end of the tempo range") {
            it.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)?.range?.endInclusive == 300f
        })
        upper.performScrollTo()
        // First 60-200 to 60-100, corrected to 60-120. Then again: the corrected range equals the old one.
        repeat(2) {
            upper.performSemanticsAction(SemanticsActions.SetProgress) { it(100f) }
            compose.waitForIdle()
            assertEquals(60.0, actions.state.value.live.tempo.minBpm, 0.0)
            assertEquals(120.0, actions.state.value.live.tempo.maxBpm, 0.0)
            assertShown("60-120 BPM")
        }
    }

    @Test
    fun theNoteSaysWhatOfTheAudioPathIsNotUsed() {
        assertNull(liveAudioNote(LiveUiState()))
        assertNull(liveAudioNote(LiveUiState(mode = LiveMode.BPM)))
        val tap = liveAudioNote(LiveUiState(mode = LiveMode.BPM, bpmMethod = BpmMethod.TAP, source = LiveSource.PHONE))
        assertTrue(tap!!, tap.startsWith("Tap doesn't listen") && "permission" !in tap)
        // A capture started in Listen runs on in Tap; Change ends it there as well.
        val tapCapture = liveAudioNote(LiveUiState(mode = LiveMode.BPM, bpmMethod = BpmMethod.TAP, source = LiveSource.PHONE, phoneCaptureActive = true))!!
        assertTrue(tapCapture, tapCapture.startsWith("Tap doesn't listen") && "permission" in tapCapture)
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

    @Test
    fun aMessageRaisedBehindTheRoomSettingsWaitsOnTheMap() {
        val actions = Actions(UiState(page = Page.ROOM, form = SettingsForm.from(AppSettings())))
        val room = MutableStateFlow(RoomUiState(survey = DemoRoom.survey, source = PositionSource.MANUAL, cameraSupported = false))
        val roomActions = object : RoomActions by NoRoomActions {
            override fun messageShown() = room.update { it.copy(message = null) }
        }
        compose.setContent {
            val state by actions.state.collectAsState()
            val roomState by room.collectAsState()
            AudioAnalyzerTheme(dark = false, dynamicColor = false) {
                AppScaffold(state, actions) { landscape, settingsOpen ->
                    RoomScreen(roomState, roomActions, state, landscape, settingsOpen, onChangeAudio = {}, cameraPreview = {})
                }
            }
        }
        open("Room map settings")
        room.update { it.copy(message = "Could not save the survey") }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(10_000)
        back()
        assertShown("Could not save the survey")
        compose.mainClock.advanceTimeBy(7_000)
        compose.waitForIdle()
        assertNotShown("Could not save the survey")
    }

    @Test
    fun theKeyboardDoesNotReachTheMapBehindTheRoomSettings() {
        val actions = Actions(UiState(page = Page.ROOM, form = SettingsForm.from(AppSettings())))
        lateinit var focus: FocusManager
        var reached = false
        compose.setContent {
            focus = LocalFocusManager.current
            val state by actions.state.collectAsState()
            AudioAnalyzerTheme(dark = false, dynamicColor = false) {
                AppScaffold(state, actions) { landscape, settingsOpen ->
                    RoomScreen(
                        RoomUiState(survey = DemoRoom.survey), NoRoomActions, state, landscape, settingsOpen, onChangeAudio = {},
                        cameraPreview = { m -> Box(m.onFocusChanged { if (it.isFocused) reached = true }.focusable()) },
                    )
                }
            }
        }
        fun tab() = repeat(40) { compose.runOnIdle { focus.moveFocus(FocusDirection.Next) } }
        tab()
        assertTrue("reachable on the open map", reached)
        compose.runOnIdle {
            focus.clearFocus(force = true)
            reached = false
        }
        open("Room map settings")
        tab()
        assertFalse(reached)
    }

    private companion object {
        const val AUDIO_CARD = "Audio, same for all tools"
    }
}
