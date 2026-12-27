package de.flkaiser.audioanalyzer

import android.app.Activity
import android.app.Application
import android.os.Looper
import org.robolectric.RuntimeEnvironment
import de.flkaiser.audioanalyzer.audio.AudioSetup
import de.flkaiser.audioanalyzer.data.MeasurementDatabases
import de.flkaiser.audioanalyzer.data.RoomRepository
import de.flkaiser.audioanalyzer.dsp.BandSelection
import de.flkaiser.audioanalyzer.dsp.FloorPosition
import de.flkaiser.audioanalyzer.dsp.RoomQuantity
import de.flkaiser.audioanalyzer.dsp.RoomSurvey
import de.flkaiser.audioanalyzer.dsp.RoomSurveyFile
import de.flkaiser.audioanalyzer.room.ArCoreTracker
import de.flkaiser.audioanalyzer.room.PositionSource
import de.flkaiser.audioanalyzer.room.PositionTracker
import de.flkaiser.audioanalyzer.room.TrackingStatus
import de.flkaiser.audioanalyzer.screenshots.DemoRoom
import de.flkaiser.audioanalyzer.settings.AppSettings
import de.flkaiser.audioanalyzer.ui.RoomMeasureRequest
import de.flkaiser.audioanalyzer.ui.RoomPhase
import de.flkaiser.audioanalyzer.ui.RoomSweep
import de.flkaiser.audioanalyzer.ui.RoomViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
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

    // ---- Deleting ----

    private fun saved(vararg names: String): List<String> = names.map { name -> runBlocking { RoomRepository(app).save(DemoRoom.survey.copy(name = name), null) } }

    @Test
    fun deletingTheOpenRoomStartsANewOne() {
        val (id) = saved("Town hall")
        val vm = viewModel()
        assertEquals(id, vm.state.value.surveyId)
        vm.deleteSurvey(id)
        settle()
        assertTrue(vm.state.value.survey.points.isEmpty())
        assertNull(vm.state.value.surveyId)
        // What comes next belongs to the new room.
        vm.placeManually(FloorPosition(1.0, -2.0))
        vm.markSpeaker()
        settle()
        val rooms = runBlocking { RoomRepository(app).list() }
        assertEquals(listOf(0), rooms.map { it.points })
        assertEquals(rooms.single().id, vm.state.value.surveyId)
    }

    @Test
    fun aRoomDeletedOnTheDatabasePageIsGoneFromTheMap() {
        val (id) = saved("Town hall")
        val vm = viewModel()
        // The change is still on its way to the database.
        vm.renamePoint(3, "Bar")
        CoroutineScope(Dispatchers.Unconfined).launch { MeasurementDatabases.get(app).delete(listOf(id.toLong())) }
        settle()
        assertTrue(vm.state.value.survey.points.isEmpty())
        assertNull(vm.state.value.surveyId)
        assertNull(vm.state.value.message)
        assertEquals(emptyList(), runBlocking { RoomRepository(app).list() })
    }

    @Test
    fun deletingAnotherRoomLeavesTheOpenOne() {
        val (other, open) = saved("Club", "Town hall")
        val vm = viewModel()
        vm.openSurvey(open)
        settle()
        vm.deleteSurvey(other)
        settle()
        assertEquals("Town hall", vm.state.value.survey.name)
        assertEquals(12, vm.state.value.survey.points.size)
        assertEquals(listOf(open), vm.state.value.saved.map { it.id })
    }

    @Test
    fun aChangeIsSavedBeforeAnotherRoomOpens() {
        val (club, hall) = saved("Club", "Town hall")
        val vm = viewModel()
        vm.openSurvey(hall)
        settle()
        vm.renamePoint(3, "Bar")
        vm.renamePoint(4, "Desk")
        vm.openSurvey(club)
        settle()
        assertEquals("Club", vm.state.value.survey.name)
        fun labels(id: String) = runBlocking { RoomRepository(app).load(id) }.points.filter { it.id in 3..4 }.map { it.label }
        assertEquals(listOf("Bar", "Desk"), labels(hall))
        assertEquals(listOf("P3", "P4"), labels(club))
    }

    @Test
    fun aNewNameIsKeptWhileAnEarlierChangeIsSaved() {
        val (id) = saved("Town hall")
        val vm = viewModel()
        vm.renamePoint(3, "Bar")
        vm.renameSurvey("Club")
        settle()
        assertEquals("Club", vm.state.value.survey.name)
        assertEquals("Club", runBlocking { RoomRepository(app).load(id) }.name)
        // Two new names, the second one while the first is being saved.
        vm.renameSurvey("Arena")
        vm.renameSurvey("Stadium")
        settle()
        assertEquals("Stadium", vm.state.value.survey.name)
        assertEquals("Stadium", runBlocking { RoomRepository(app).load(id) }.name)
        // A name given on the database page still arrives.
        CoroutineScope(Dispatchers.Unconfined).launch { MeasurementDatabases.get(app).rename(id.toLong(), "Theatre") }
        settle()
        assertEquals("Theatre", vm.state.value.survey.name)
    }

    @Test
    fun whatWasPlacedWithoutADatabaseIsSavedOnceOneOpens() {
        val dir = java.io.File(app.filesDir, "measurement-databases").apply { mkdirs() }
        try {
            // No new file can be created here, as with a full storage.
            assertTrue(dir.setWritable(false))
            org.junit.Assume.assumeFalse("root writes anywhere", dir.canWrite())
            val vm = viewModel()
            vm.placeManually(FloorPosition(1.0, -6.0))
            vm.markSpeaker()
            settle()
            assertTrue(vm.state.value.message!!.startsWith("Could not save the room"), vm.state.value.message)
            dir.setWritable(true)
            CoroutineScope(Dispatchers.Unconfined).launch { MeasurementDatabases.get(app).retry() }
            settle()
            assertEquals(FloorPosition(1.0, -6.0), vm.state.value.survey.speaker)
            val room = runBlocking { RoomRepository(app).list() }.single()
            assertEquals(room.id, vm.state.value.surveyId)
        } finally {
            dir.setWritable(true)
        }
    }

    @Test
    fun whatIsPlacedAfterTheDatabaseIsGoneIsKept() {
        saved("Town hall")
        val vm = viewModel()
        val databases = MeasurementDatabases.get(app)
        val dir = java.io.File(app.filesDir, "measurement-databases")
        val file = java.io.File(dir, databases.state.value.active!!.fileName)
        try {
            // It can be neither opened again nor replaced by a new one.
            file.writeText("x".repeat(500))
            assertTrue(dir.setWritable(false))
            org.junit.Assume.assumeFalse("root writes anywhere", dir.canWrite())
            CoroutineScope(Dispatchers.Unconfined).launch { databases.deleteDatabase(file.name) }
            settle()
            assertNull(databases.state.value.active)
            assertTrue(vm.state.value.survey.isEmpty)
            assertTrue(vm.state.value.saved.isEmpty())
            vm.placeManually(FloorPosition(1.0, -6.0))
            vm.markSpeaker()
            settle()
            dir.setWritable(true)
            CoroutineScope(Dispatchers.Unconfined).launch { databases.retry() }
            settle()
            assertEquals(FloorPosition(1.0, -6.0), vm.state.value.survey.speaker)
            assertEquals(vm.state.value.surveyId, runBlocking { RoomRepository(app).list() }.single().id)
        } finally {
            dir.setWritable(true)
        }
    }

    // ---- Camera positions ----

    /** The phone stands where the test puts it; a new origin starts there, as ARCore's does. */
    private class FakeTracker : PositionTracker {
        override val status = MutableStateFlow<TrackingStatus>(TrackingStatus.Off)
        override val origin = MutableStateFlow(0)
        var failure: String? = null
        private var wanted = false
        override fun isSupported() = true
        override fun resume(activity: Activity) = start().also { wanted = true }
        override fun pause() { wanted = false; status.value = TrackingStatus.Off }
        override fun reset() { status.value = TrackingStatus.Off; if (wanted) start() }
        override fun close() = pause()
        private fun start() {
            origin.value++
            status.value = failure?.let { TrackingStatus.Unavailable(it) } ?: TrackingStatus.Starting
        }
        fun standAt(x: Double, y: Double) { status.value = TrackingStatus.Tracking(FloorPosition(x, y), 0.0, -1.0) }
    }

    private val tracker = FakeTracker()

    private fun trackedViewModel(): RoomViewModel = RoomViewModel(app, cameraSupport = true, testTracker = tracker).also {
        settle()
        it.resumeTracking(Robolectric.buildActivity(Activity::class.java).get())
        settle()
    }

    private val request = RoomMeasureRequest(AppSettings(), AudioSetup(), null)

    @Test
    fun aRoomFromTheLastStartIsAlignedBeforeCameraPointsAreAdded() {
        saved("Town hall")
        val vm = trackedViewModel()
        tracker.standAt(0.0, 0.0)
        assertTrue(vm.state.value.needsAlignment)
        vm.measure(request)
        val refused = assertIs<RoomPhase.Failed>(vm.state.value.phase)
        assertTrue("I'm standing here" in refused.message, refused.message)
        vm.dismissError()

        // The first point shifts the map, the second one turns it.
        val points = vm.state.value.survey.points
        val (a, b) = points[0] to points[11]
        vm.alignToPoint(a.id)
        assertTrue(vm.state.value.needsAlignment)
        val (dx, dy) = b.position.x - a.position.x to b.position.y - a.position.y
        // The phone looked to the side when the tracking started: turned by 90 degrees.
        tracker.standAt(dy, -dx)
        vm.alignToPoint(b.id)
        assertEquals(false, vm.state.value.needsAlignment)
        vm.markSpeaker()
        val speaker = assertNotNull(vm.state.value.survey.speaker)
        assertEquals(b.position.x, speaker.x, 1e-6)
        assertEquals(b.position.y, speaker.y, 1e-6)

        // Another tracking, another origin.
        vm.restartTracking()
        settle()
        assertTrue(vm.state.value.needsAlignment)
        assertTrue(vm.state.value.message!!.startsWith("Tracking restarted. Stand on a measured point"), vm.state.value.message)
    }

    @Test
    fun aNewRoomNeedsNoAligning() {
        val vm = trackedViewModel()
        tracker.standAt(2.0, -3.0)
        assertEquals(false, vm.state.value.needsAlignment)
        vm.markSpeaker()
        settle()
        assertEquals(FloorPosition(2.0, -3.0), vm.state.value.survey.speaker)
        assertEquals(false, vm.state.value.needsAlignment)
        // Leaving the page and coming back keeps the origin only if ARCore does.
        tracker.origin.value++
        settle()
        assertTrue(vm.state.value.needsAlignment)
        // With nothing but the speaker on the plan, marking it again aligns the map.
        tracker.standAt(0.5, -1.0)
        vm.markSpeaker()
        settle()
        assertEquals(FloorPosition(0.5, -1.0), vm.state.value.survey.speaker)
        assertEquals(false, vm.state.value.needsAlignment)
    }

    private fun saved(survey: RoomSurvey) = runBlocking { RoomRepository(app).save(survey, null) }

    @Test
    fun theSpeakerAloneAlignsOnlyOnceThePositionIsKnown() {
        val old = FloorPosition(1.0, -2.0)
        saved(RoomSurvey("Hall", 1, speaker = old))
        val vm = trackedViewModel()
        assertEquals(TrackingStatus.Starting, vm.tracking.value)
        vm.markSpeaker()
        assertTrue(vm.state.value.needsAlignment)
        assertEquals(old, vm.state.value.survey.speaker)
        tracker.standAt(4.0, 4.0)
        assertTrue(vm.state.value.needsAlignment)
        vm.markSpeaker()
        assertEquals(false, vm.state.value.needsAlignment)
        assertEquals(FloorPosition(4.0, 4.0), vm.state.value.survey.speaker)
    }

    @Test
    fun onePointCorrectsTheDriftOfAnAlignedMap() {
        saved("Town hall")
        val vm = trackedViewModel()
        tracker.standAt(0.0, 0.0)
        vm.useWithoutAligning()
        val (a, b) = vm.state.value.survey.points.let { it[0] to it[11] }
        vm.alignToPoint(a.id)
        assertEquals(false, vm.state.value.needsAlignment)
        assertEquals("Map shifted to ${a.label}.", vm.state.value.message)
        // Turned by two spots; correcting it next to the second one keeps the rotation.
        tracker.standAt(b.position.y - a.position.y, a.position.x - b.position.x)
        vm.alignToPoint(b.id)
        assertEquals("Map aligned to two spots.", vm.state.value.message)
        val angle = vm.state.value.alignment.angleRad
        assertEquals(Math.PI / 2, Math.IEEEremainder(angle, 2 * Math.PI), 1e-9)
        tracker.standAt(b.position.y - a.position.y + 0.3, a.position.x - b.position.x)
        val near = vm.state.value.survey.points.first { it.id != a.id && it.id != b.id }
        vm.alignToPoint(near.id)
        assertEquals(angle, vm.state.value.alignment.angleRad, 0.0)
        assertEquals(false, vm.state.value.needsAlignment)
        vm.markSpeaker()
        val speaker = assertNotNull(vm.state.value.survey.speaker)
        assertEquals(0.0, speaker.distanceTo(near.position), 1e-6)
    }

    @Test
    fun twoSpotsCloseTogetherDoNotShowHowTheMapIsTurned() {
        saved("Town hall")
        val vm = trackedViewModel()
        val (a, b) = vm.state.value.survey.points.let { it[0] to it[11] }
        tracker.standAt(0.0, 0.0)
        vm.alignToPoint(a.id)
        // Tapped without walking there.
        tracker.standAt(0.4, 0.0)
        vm.alignToPoint(b.id)
        assertTrue(vm.state.value.needsAlignment)
        assertTrue("Stand on a second point" in vm.state.value.message!!, vm.state.value.message)
        tracker.standAt(b.position.y - a.position.y, a.position.x - b.position.x)
        vm.alignToPoint(b.id)
        assertEquals(false, vm.state.value.needsAlignment)
        vm.markSpeaker()
        assertEquals(0.0, vm.state.value.survey.speaker!!.distanceTo(b.position), 1e-6)
    }

    @Test
    fun withOnePointTheSpeakerShowsHowTheMapIsTurned() {
        val point = DemoRoom.survey.points[0].copy(position = FloorPosition(0.0, 0.0))
        val speaker = FloorPosition(0.0, -4.0)
        saved(RoomSurvey("Hall", 1, listOf(point), speaker))
        val vm = trackedViewModel()
        tracker.standAt(1.0, 1.0)
        assertEquals(false, vm.state.value.alignsAtSpeaker)
        vm.alignToPoint(point.id)
        assertTrue(vm.state.value.needsAlignment)
        assertTrue(vm.state.value.alignsAtSpeaker)
        assertEquals("Map shifted to ${point.label}. Stand at the speaker and press Speaker here, so the map isn't turned.", vm.state.value.message)
        // Pressed before walking there: it can be repeated.
        vm.markSpeaker()
        assertTrue(vm.state.value.needsAlignment)
        assertTrue(vm.state.value.alignsAtSpeaker)
        // The tracking sees the speaker to the side.
        tracker.standAt(5.0, 1.0)
        vm.markSpeaker()
        settle()
        assertEquals(false, vm.state.value.needsAlignment)
        assertEquals(speaker, vm.state.value.survey.speaker)
        // From now on it marks where the phone is again: two metres on, in the same direction.
        tracker.standAt(7.0, 1.0)
        vm.markSpeaker()
        assertEquals(0.0, vm.state.value.survey.speaker!!.distanceTo(FloorPosition(0.0, -6.0)), 1e-6)
    }

    @Test
    fun deletingPointsWhileAligning() {
        val (p, q) = DemoRoom.survey.points[0] to DemoRoom.survey.points[11]
        val id = saved(RoomSurvey("Hall", 1, listOf(p, q)))
        val vm = trackedViewModel()
        tracker.standAt(1.0, 1.0)
        // The point it was aligned to is deleted: the other one may still be turned away.
        vm.alignToPoint(p.id)
        vm.deletePoint(p.id)
        assertTrue(vm.state.value.needsAlignment)
        // The other one is deleted: only the aligned one is left.
        settle()
        val other = saved(RoomSurvey("Club", 2, listOf(p, q)))
        assertTrue(id != other)
        vm.openSurvey(other)
        settle()
        vm.alignToPoint(p.id)
        assertTrue(vm.state.value.needsAlignment)
        vm.deletePoint(q.id)
        assertEquals(false, vm.state.value.needsAlignment)
    }

    @Test
    fun aSinglePointIsAlignedAtOnce() {
        val point = DemoRoom.survey.points[0]
        saved(RoomSurvey("Hall", 1, listOf(point)))
        val vm = trackedViewModel()
        tracker.standAt(1.0, 1.0)
        assertTrue(vm.state.value.needsAlignment)
        vm.alignToPoint(point.id)
        assertEquals(false, vm.state.value.needsAlignment)
        assertEquals("Map shifted to ${point.label}.", vm.state.value.message)
    }

    private fun markSpeakerByHand(vm: RoomViewModel) {
        vm.setPositionSource(PositionSource.MANUAL)
        vm.placeManually(FloorPosition(3.0, 0.0))
        vm.markSpeaker()
        vm.setPositionSource(PositionSource.CAMERA)
    }

    @Test
    fun aSpeakerMovedByHandDoesNotFitTheTracking() {
        val vm = trackedViewModel()
        tracker.standAt(1.0, 1.0)
        vm.markSpeaker()
        assertEquals(false, vm.state.value.needsAlignment)
        markSpeakerByHand(vm)
        assertTrue(vm.state.value.needsAlignment)
    }

    @Test
    fun aPlanEmptiedAndBegunByHandDoesNotFitTheTracking() {
        val point = DemoRoom.survey.points[0]
        saved(RoomSurvey("Hall", 1, listOf(point)))
        val vm = trackedViewModel()
        tracker.standAt(1.0, 1.0)
        vm.useWithoutAligning()
        vm.deletePoint(point.id)
        assertEquals(false, vm.state.value.needsAlignment)
        markSpeakerByHand(vm)
        assertTrue(vm.state.value.needsAlignment)
    }

    @Test
    fun theUserCanDecideToUseThePositionsAsTheyAre() {
        saved("Town hall")
        val vm = trackedViewModel()
        tracker.standAt(1.0, 1.0)
        vm.useWithoutAligning()
        vm.markSpeaker()
        assertEquals(FloorPosition(1.0, 1.0), vm.state.value.survey.speaker)
    }

    @Test
    fun placingByHandNeedsNoAligning() {
        saved("Town hall")
        val vm = trackedViewModel()
        vm.setPositionSource(PositionSource.MANUAL)
        assertEquals(false, vm.state.value.needsAlignment)
        vm.setPositionSource(PositionSource.CAMERA)
        assertTrue(vm.state.value.needsAlignment)
    }

    @Test
    fun restartingTellsWhetherTheTrackingRuns() {
        val vm = trackedViewModel()
        tracker.failure = "The camera is in use by another app."
        vm.restartTracking()
        assertEquals("The camera is in use by another app.", vm.state.value.message)
        tracker.failure = null
        vm.restartTracking()
        assertEquals("Tracking restarted.", vm.state.value.message)
        vm.messageShown()
        vm.pauseTracking()
        vm.restartTracking()
        assertNull(vm.state.value.message)
    }

    @Test
    fun restartingTriesAgainWhereTheTrackingDidNotStart() {
        val tracker = ArCoreTracker(app)
        tracker.resume(Robolectric.buildActivity(Activity::class.java).get())
        // There is no ARCore here, so it doesn't get further than asking for it.
        assertEquals(TrackingStatus.NeedsInstall, tracker.status.value)
        tracker.reset()
        assertEquals(TrackingStatus.NeedsInstall, tracker.status.value)
        tracker.pause()
        tracker.reset()
        assertEquals(TrackingStatus.Off, tracker.status.value)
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
