package de.flkaiser.audioanalyzer

import android.app.Application
import android.os.Looper
import org.robolectric.RuntimeEnvironment
import de.flkaiser.audioanalyzer.audio.AudioSetup
import de.flkaiser.audioanalyzer.data.RoomRepository
import de.flkaiser.audioanalyzer.dsp.BandSelection
import de.flkaiser.audioanalyzer.dsp.FloorPosition
import de.flkaiser.audioanalyzer.dsp.RoomQuantity
import de.flkaiser.audioanalyzer.dsp.RoomSurvey
import de.flkaiser.audioanalyzer.dsp.RoomSurveyFile
import de.flkaiser.audioanalyzer.room.PositionSource
import de.flkaiser.audioanalyzer.room.TrackingStatus
import de.flkaiser.audioanalyzer.screenshots.DemoRoom
import de.flkaiser.audioanalyzer.settings.AppSettings
import de.flkaiser.audioanalyzer.ui.RoomMeasureRequest
import de.flkaiser.audioanalyzer.ui.RoomPhase
import de.flkaiser.audioanalyzer.ui.RoomSweep
import de.flkaiser.audioanalyzer.ui.RoomViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomViewModelTest {

    private val app: Application = RuntimeEnvironment.getApplication()

    /** Lets the main looper and the IO work of the repository finish. */
    private fun settle() {
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    private fun viewModel(camera: Boolean = false) = RoomViewModel(app, cameraSupport = camera).also { settle() }

    @Test
    fun cameraTrackingIsTheDefaultWhereArCoreWorks() {
        val vm = viewModel(camera = true)
        assertEquals(PositionSource.CAMERA, vm.state.value.source)
        // Not tracking yet: measuring explains why instead of guessing a position.
        vm.measure(RoomMeasureRequest(AppSettings(), AudioSetup(), null))
        assertIs<RoomPhase.Failed>(vm.state.value.phase)
        vm.setPositionSource(PositionSource.MANUAL)
        assertEquals(PositionSource.MANUAL, vm.state.value.source)
    }

    @Test
    fun restartingTheTrackingBeforeItRanDoesNotCrash() {
        val vm = viewModel(camera = true)
        vm.restartTracking()
        vm.restartTracking()
        assertEquals(TrackingStatus.Off, vm.tracking.value)
    }

    @Test
    fun withoutArCoreThePointsArePlacedByHand() {
        val vm = viewModel()
        assertEquals(false, vm.state.value.cameraSupported)
        assertEquals(PositionSource.MANUAL, vm.state.value.source)
        vm.setPositionSource(PositionSource.CAMERA)
        assertEquals(PositionSource.MANUAL, vm.state.value.source)
    }

    @Test
    fun measuringNeedsAPosition() {
        val vm = viewModel()
        vm.measure(RoomMeasureRequest(AppSettings(), AudioSetup(), null))
        val phase = vm.state.value.phase
        assertIs<RoomPhase.Failed>(phase)
        assertTrue("Tap your position" in phase.message)
        vm.dismissError()
        assertEquals(RoomPhase.Idle, vm.state.value.phase)
    }

    @Test
    fun speakerIsMarkedAtTheTappedSpotAndSaved() {
        val vm = viewModel()
        vm.placeManually(FloorPosition(1.0, -6.0))
        vm.markSpeaker()
        settle()
        assertEquals(FloorPosition(1.0, -6.0), vm.state.value.survey.speaker)
        assertNull(vm.state.value.manualPosition)
        val id = assertNotNull(vm.state.value.surveyId)
        val saved = runBlocking { RoomRepository(app).load(id) }
        assertEquals(FloorPosition(1.0, -6.0), saved.speaker)
    }

    @Test
    fun theNewestSurveyIsOpenedOnStart() {
        runBlocking { RoomRepository(app).save(DemoRoom.survey, null) }
        val vm = viewModel()
        assertEquals("Town hall", vm.state.value.survey.name)
        assertEquals(12, vm.state.value.survey.points.size)
        assertEquals(1, vm.state.value.saved.size)
    }

    @Test
    fun editingPointsOfASurvey() {
        val id = runBlocking { RoomRepository(app).save(DemoRoom.survey, null) }
        val vm = viewModel()
        vm.renamePoint(3, "  Bar  ")
        vm.deletePoint(4)
        vm.renamePoint(5, "   ")
        settle()
        val points = vm.state.value.survey.points
        assertEquals("Bar", points.first { it.id == 3 }.label)
        assertEquals("P5", points.first { it.id == 5 }.label)
        assertTrue(points.none { it.id == 4 })
        val saved = runBlocking { RoomRepository(app).load(id) }
        assertEquals(11, saved.points.size)
    }

    @Test
    fun aToneFallsBackToItsOctaveForTimes() {
        val vm = viewModel()
        vm.selectBand(BandSelection.Tone(43.0))
        vm.selectQuantity(RoomQuantity.RT60)
        assertEquals(BandSelection.Octave(63), vm.state.value.band)
    }

    @Test
    fun roomSweepIsRemembered() {
        viewModel().updateSweep(RoomSweep(durationSec = 10.0, levelDbfs = -6.0))
        assertEquals(RoomSweep(10.0, -6.0), viewModel().state.value.sweep)
        viewModel().updateSweep(RoomSweep())
        assertEquals(RoomSweep(), viewModel().state.value.sweep)
    }

    @Test
    fun newSurveyStartsEmptyAndDeleteRemovesIt() {
        val id = runBlocking { RoomRepository(app).save(DemoRoom.survey, null) }
        val vm = viewModel()
        vm.newSurvey("Club")
        assertEquals("Club", vm.state.value.survey.name)
        assertTrue(vm.state.value.survey.points.isEmpty())
        assertNull(vm.state.value.surveyId)
        vm.deleteSurvey(id)
        settle()
        assertTrue(vm.state.value.saved.isEmpty())
    }

    @Test
    fun exportIsTheSurveyFile() {
        runBlocking { RoomRepository(app).save(DemoRoom.survey, null) }
        val export = viewModel().exportSurvey()
        assertEquals("Town hall", export.name)
        val back: RoomSurvey = RoomSurveyFile.read(export.csv)
        assertEquals(12, back.points.size)
        assertNull(export.wav)
    }
}
