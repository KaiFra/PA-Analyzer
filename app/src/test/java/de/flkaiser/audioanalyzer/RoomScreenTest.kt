package de.flkaiser.audioanalyzer

import android.Manifest
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import de.flkaiser.audioanalyzer.data.SavedRoom
import de.flkaiser.audioanalyzer.room.PositionSource
import de.flkaiser.audioanalyzer.room.TrackingStatus
import de.flkaiser.audioanalyzer.screenshots.DemoRoom
import de.flkaiser.audioanalyzer.screenshots.NoRoomActions
import de.flkaiser.audioanalyzer.settings.AppSettings
import de.flkaiser.audioanalyzer.settings.SettingsForm
import de.flkaiser.audioanalyzer.ui.AudioAnalyzerTheme
import de.flkaiser.audioanalyzer.ui.Page
import de.flkaiser.audioanalyzer.ui.RoomActions
import de.flkaiser.audioanalyzer.ui.RoomMeasureRequest
import de.flkaiser.audioanalyzer.ui.RoomScreen
import de.flkaiser.audioanalyzer.ui.RoomSettingsContent
import de.flkaiser.audioanalyzer.ui.RoomSweep
import de.flkaiser.audioanalyzer.ui.RoomUiState
import de.flkaiser.audioanalyzer.ui.UiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** What the room map asks before it does something that can't be taken back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h820dp-xhdpi")
class RoomScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val room = MutableStateFlow(RoomUiState(survey = DemoRoom.survey, surveyId = "7", saved = listOf(SavedRoom("7", "Town hall", 1_734_620_000_000, 12))))
    private val calls = ArrayList<String>()
    private val position = MutableStateFlow(NoRoomActions.tracking.value)
    private val actions = object : RoomActions by NoRoomActions {
        override val tracking = position
        override fun measure(request: RoomMeasureRequest) { calls += "measure" }
        override fun markSpeaker() { calls += "speaker" }
        override fun newSurvey(name: String) { calls += "new" }
        override fun useWithoutAligning() { calls += "anyway" }
        override fun deleteSurvey(id: String) { calls += "delete $id" }
        override fun updateSweep(sweep: RoomSweep) = room.update { it.copy(sweep = sweep) }
    }
    private val app = UiState(page = Page.ROOM, form = SettingsForm.from(AppSettings()))

    @Before
    fun permissions() =
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)

    private fun show() = compose.setContent {
        val state by room.collectAsState()
        AudioAnalyzerTheme(dark = false, dynamicColor = false) {
            RoomScreen(state, actions, app, landscape = false, showSettings = false, onChangeAudio = {}, cameraPreview = {})
        }
    }

    private fun click(text: String) = compose.onNodeWithText(text).performClick()

    @Test
    fun aCameraPointWaitsUntilTheMapIsAligned() {
        show()
        compose.onNodeWithText("Stand on a measured point, tap it", substring = true).assertExists()
        click("Measure here")
        compose.onNodeWithText("Align the map first").assertExists()
        click("OK")
        click("Speaker here")
        click("OK")
        assertEquals(emptyList<String>(), calls)

        click("Measure here")
        click("New room")
        click("Measure here")
        click("Use it anyway")
        assertEquals(listOf("new", "anyway", "measure"), calls)
    }

    @Test
    fun withoutAPositionThereIsNothingToAlign() {
        position.value = TrackingStatus.Unavailable("The camera is in use by another app.")
        show()
        // The view model says why it can't measure.
        click("Measure here")
        compose.onNodeWithText("Align the map first").assertDoesNotExist()
        assertEquals(listOf("measure"), calls)
    }

    @Test
    fun anAlignedMapOrATappedPositionAsksNothing() {
        room.update { it.copy(aligned = true) }
        show()
        click("Measure here")
        room.update { it.copy(aligned = false, source = PositionSource.MANUAL) }
        click("Speaker here")
        assertEquals(listOf("measure", "speaker"), calls)
    }

    @Test
    fun aRoomIsDeletedOnlyAfterAQuestion() {
        show()
        click("Town hall")
        compose.onNodeWithContentDescription("Delete Town hall").performClick()
        compose.onNodeWithText("\"Town hall\" and its 12 points will be deleted. This can't be undone.").assertExists()
        assertEquals(emptyList<String>(), calls)
        compose.onNode(hasText("Delete") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(listOf("delete 7"), calls)
    }

    @Test
    fun theLevelGoesBackToTheOneOfTheFrequencyResponse() {
        room.update { it.copy(sweep = RoomSweep(durationSec = 5.0, levelDbfs = -6.0)) }
        compose.setContent {
            val state by room.collectAsState()
            AudioAnalyzerTheme(dark = false, dynamicColor = false) { RoomSettingsContent(state, actions, app) }
        }
        compose.onNodeWithText("-6 dBFS").assertExists()
        compose.onNodeWithText("As Measure (-20 dBFS)").performScrollTo().performClick().assertIsSelected()
        assertEquals(RoomSweep(durationSec = 5.0), room.value.sweep)
        compose.onNodeWithText("-20 dBFS").assertExists()
        // There is no camera tracking to restart while points are placed by hand.
        room.update { it.copy(source = PositionSource.MANUAL) }
        compose.onNodeWithText("Restart tracking").assertIsNotEnabled()
    }
}
