package de.flkaiser.audioanalyzer.ui

import android.app.Activity
import android.app.Application
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.flkaiser.audioanalyzer.audio.AudioEngine
import de.flkaiser.audioanalyzer.audio.AudioSetup
import de.flkaiser.audioanalyzer.settings.LastSweep
import de.flkaiser.audioanalyzer.settings.LastSweepStore
import de.flkaiser.audioanalyzer.data.RoomRepository
import de.flkaiser.audioanalyzer.data.SavedRoom
import de.flkaiser.audioanalyzer.dsp.BandSelection
import de.flkaiser.audioanalyzer.dsp.FloorPosition
import de.flkaiser.audioanalyzer.dsp.FloorTransform
import de.flkaiser.audioanalyzer.dsp.MeasurementAnalyzer
import de.flkaiser.audioanalyzer.dsp.MicCalibration
import de.flkaiser.audioanalyzer.dsp.RoomMeasurement
import de.flkaiser.audioanalyzer.dsp.RoomQuantity
import de.flkaiser.audioanalyzer.dsp.RoomSurvey
import de.flkaiser.audioanalyzer.dsp.RoomSurveyFile
import de.flkaiser.audioanalyzer.room.ArCoreTracker
import de.flkaiser.audioanalyzer.room.PositionSource
import de.flkaiser.audioanalyzer.room.PositionTracker
import de.flkaiser.audioanalyzer.room.TrackingStatus
import de.flkaiser.audioanalyzer.settings.AppSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** What a room measurement needs from the rest of the app: sweep settings, devices and calibration. */
data class RoomMeasureRequest(
    val settings: AppSettings,
    /** Output, input, channel and sample rate from the global settings. */
    val audio: AudioSetup,
    val calibration: MicCalibration?,
)

/**
 * Sweep for room measurements, when it differs from the Measure page's sweep:
 * a longer, louder sweep gives more decay range for the reverberation time.
 */
data class RoomSweep(val durationSec: Double? = null, val levelDbfs: Double? = null) {
    fun applyTo(base: de.flkaiser.audioanalyzer.dsp.SweepSettings) = base.copy(
        durationSec = durationSec ?: base.durationSec,
        levelDbfs = levelDbfs ?: base.levelDbfs,
    )

    companion object {
        val DURATIONS = listOf(null, 3.0, 5.0, 10.0)
    }
}

sealed interface RoomPhase {
    data object Idle : RoomPhase
    data class Measuring(val progress: Double) : RoomPhase
    data object Analyzing : RoomPhase
    data class Failed(val message: String) : RoomPhase
}

data class RoomUiState(
    val survey: RoomSurvey,
    /** File of the open survey; null until it is first saved. */
    val surveyId: String? = null,
    val saved: List<SavedRoom> = emptyList(),
    val quantity: RoomQuantity = RoomQuantity.LEVEL,
    val band: BandSelection = BandSelection.Overall,
    val source: PositionSource = PositionSource.CAMERA,
    /** False on phones without ARCore support: only manual placement is offered. */
    val cameraSupported: Boolean = true,
    /** Spot tapped on the map in manual mode, where the next point goes. */
    val manualPosition: FloorPosition? = null,
    /** From tracking coordinates to the survey's floor plan (changes when re-aligning). */
    val alignment: FloorTransform = FloorTransform.IDENTITY,
    /** The tracked positions fit the plan: something was placed with this tracking, or the map was aligned to it. */
    val aligned: Boolean = false,
    /** Spots on the plan the map was aligned to since the tracking started. */
    val alignedAt: List<FloorPosition> = emptyList(),
    val selectedPointId: Int? = null,
    val sweep: RoomSweep = RoomSweep(),
    val phase: RoomPhase = RoomPhase.Idle,
    val message: String? = null,
) {
    val busy: Boolean get() = phase is RoomPhase.Measuring || phase is RoomPhase.Analyzing

    /**
     * What is on the plan was placed with an earlier tracking (before the app was restarted, say) or by
     * hand: a new camera position would land in the wrong place until the map is aligned.
     */
    val needsAlignment: Boolean get() = source == PositionSource.CAMERA && !aligned && !survey.isEmpty

    /** The speaker is the spot to align the map at: the only one on the plan, or the only one that shows how it is turned. */
    val alignsAtSpeaker: Boolean get() {
        val speaker = survey.speaker ?: return false
        // The speaker's own spot doesn't count: pressed too early there, it can be repeated.
        fun FloorPosition.farFromAligned() = alignedAt.any { it != speaker && it.distanceTo(this) >= FloorTransform.MIN_DISTANCE }
        return needsAlignment && (survey.points.isEmpty() || speaker.farFromAligned() && survey.points.none { it.position.farFromAligned() })
    }
}

/** Everything the room page can ask for. Implemented by [RoomViewModel]; screenshot tests use a no-op. */
interface RoomActions {
    /** Camera tracking state, a flow of its own because it changes with every camera frame. */
    val tracking: StateFlow<TrackingStatus>

    fun setPositionSource(source: PositionSource)

    /** Starts or resumes camera tracking (the page is visible and the camera permission granted). */
    fun resumeTracking(activity: Activity)
    fun pauseTracking()

    /** Starts the camera tracking anew; the survey is then aligned by standing at measured points. */
    fun restartTracking()

    /** A tap on the map at a floor position (manual placement). */
    fun placeManually(position: FloorPosition)
    fun selectPoint(id: Int?)

    fun measure(request: RoomMeasureRequest)
    fun cancel()
    fun dismissError()

    /** Marks the phone's current position as the speaker's, or aligns the map to it ([RoomUiState.alignsAtSpeaker]). */
    fun markSpeaker()
    fun deletePoint(id: Int)
    fun renamePoint(id: Int, label: String)

    /** The phone is standing on point [id] now: aligns the tracking to the saved plan. */
    fun alignToPoint(id: Int)

    /** Uses the camera positions as they are, although the map [RoomUiState.needsAlignment]. */
    fun useWithoutAligning()

    fun selectQuantity(quantity: RoomQuantity)
    fun selectBand(band: BandSelection)
    fun updateSweep(sweep: RoomSweep)

    fun newSurvey(name: String)
    fun openSurvey(id: String)
    fun renameSurvey(name: String)
    fun deleteSurvey(id: String)
    fun exportSurvey(): ExportData
    fun messageShown()
}

class RoomViewModel internal constructor(
    application: Application,
    /** Overrides the ARCore availability check (tests); null asks ARCore. */
    cameraSupport: Boolean?,
    /** Stands in for ARCore (tests). */
    testTracker: PositionTracker? = null,
) : AndroidViewModel(application), RoomActions {

    constructor(application: Application) : this(application, null)

    private val engine = AudioEngine(application)
    private val repository = RoomRepository(application)
    private val databases = de.flkaiser.audioanalyzer.data.MeasurementDatabases.get(application)
    /** The camera tracking; the preview renderer draws its frames. */
    val tracker = ArCoreTracker(application)
    private val positions: PositionTracker = testTracker ?: tracker
    private val prefs = application.getSharedPreferences("room", android.content.Context.MODE_PRIVATE)
    private var job: Job? = null

    /** Held while a survey is saved, and while another one takes its place: so its last change is saved first. */
    private val saveLock = Mutex()

    /** Counts the surveys shown, to tell them apart. */
    private var shown = 0

    /** The database of the shown survey; null while none could be opened. */
    private var fileName: String? = null

    /** The shown survey's name in the database, to tell a new name given there from one that is still being saved. */
    private var savedName: String? = null

    /** Tracked positions at spots of the plan the user stood on for alignment, newest last. */
    private val alignmentPairs = mutableListOf<Pair<FloorPosition, FloorPosition>>()

    private val _state = MutableStateFlow(
        RoomUiState(
            survey = RoomSurvey(defaultName(System.currentTimeMillis()), System.currentTimeMillis()),
            cameraSupported = cameraSupport ?: positions.isSupported(),
            sweep = RoomSweep(
                durationSec = prefs.getFloat(KEY_DURATION, 0f).takeIf { it > 0f }?.toDouble(),
                levelDbfs = prefs.getFloat(KEY_LEVEL, 1f).takeIf { it <= 0f }?.toDouble(),
            ),
        ).let { if (!it.cameraSupported) it.copy(source = PositionSource.MANUAL) else it },
    )
    val state: StateFlow<RoomUiState> = _state.asStateFlow()

    override val tracking: StateFlow<TrackingStatus> = positions.status

    init {
        viewModelScope.launch {
            positions.origin.collect { forgetAlignment() }
        }
        viewModelScope.launch {
            val ready = databases.awaitReady()
            fileName = ready.active?.fileName
            continueNewest(ready)
            databases.state.collect { db ->
                val active = db.active
                if (active == null) {
                    // Deleted, and no other one could be opened: its room is gone with it, what comes next is kept.
                    if (_state.value.surveyId != null) show(emptySurvey(), null)
                    fileName = null
                    _state.update { it.copy(saved = emptyList()) }
                    return@collect
                }
                if (active.fileName != fileName) {
                    // Another database was opened: continue with its newest survey, or a new one.
                    if (fileName != null) show(emptySurvey(), null)
                    fileName = active.fileName
                    // What was measured while none could be opened is kept.
                    if (_state.value.survey.isEmpty) continueNewest(db) else updateSurvey { it }
                    return@collect
                }
                _state.update { it.copy(saved = repository.list(db)) }
                // Renamed or deleted on the database page.
                val id = _state.value.surveyId ?: return@collect
                val record = active.records.firstOrNull { it.id.toString() == id }
                if (record == null) show(emptySurvey(), null)
                else if (record.name != savedName) {
                    savedName = record.name
                    _state.update { it.copy(survey = it.survey.copy(name = record.name)) }
                }
            }
        }
    }

    /** Opens the newest survey of the database [db] (when it has one). */
    private suspend fun continueNewest(db: de.flkaiser.audioanalyzer.data.DatabasesState) {
        val saved = repository.list(db)
        _state.update { it.copy(saved = saved) }
        saved.firstOrNull()?.let { entry ->
            // Unless one was begun meanwhile.
            runCatching { repository.load(entry.id) }.onSuccess { survey -> if (_state.value.let { it.survey.isEmpty && !it.busy }) show(survey, entry.id) }
        }
    }

    /** Shows another survey. A measurement still running belongs to the one before, so it ends. */
    private fun show(survey: RoomSurvey, id: String?) {
        job?.cancel()
        shown++
        savedName = survey.name
        forgetAlignment()
        _state.update { it.copy(survey = survey, surveyId = id, selectedPointId = null, manualPosition = null, message = null) }
    }

    /** The tracking or the plan is another one now. */
    private fun forgetAlignment() {
        unalign()
        _state.update { it.copy(alignment = FloorTransform.IDENTITY) }
    }

    /** Nothing on the plan was placed with the tracking. The transform stays: a point being measured was placed with it. */
    private fun unalign() {
        alignmentPairs.clear()
        _state.update { it.copy(aligned = false, alignedAt = emptyList()) }
    }

    override fun onCleared() {
        positions.close()
    }

    // ---- Position ----

    override fun setPositionSource(source: PositionSource) {
        if (source == PositionSource.CAMERA && !_state.value.cameraSupported) return
        _state.update { it.copy(source = source) }
        if (source == PositionSource.MANUAL) positions.pause()
    }

    override fun resumeTracking(activity: Activity) {
        if (_state.value.source == PositionSource.CAMERA) positions.resume(activity)
    }

    override fun pauseTracking() = positions.pause()

    override fun restartTracking() {
        positions.reset()
        forgetAlignment()
        val message = when (val status = positions.status.value) {
            is TrackingStatus.Unavailable -> status.reason
            TrackingStatus.Off, TrackingStatus.NeedsInstall -> null
            else -> "Tracking restarted." + RoomPresentation.alignText(_state.value)?.let { " $it" }.orEmpty()
        }
        _state.update { it.copy(message = message) }
    }

    override fun placeManually(position: FloorPosition) = _state.update { it.copy(manualPosition = position, selectedPointId = null) }

    override fun selectPoint(id: Int?) = _state.update { it.copy(selectedPointId = id) }

    /** The phone's position on the plan, or null with a reason; [aligned] false takes it although the map isn't aligned. */
    private fun currentPosition(aligned: Boolean = true): Pair<FloorPosition?, String?> {
        val s = _state.value
        return when (s.source) {
            PositionSource.MANUAL -> s.manualPosition to "Tap your position on the map first."
            PositionSource.CAMERA -> when (val t = positions.status.value) {
                is TrackingStatus.Tracking -> if (aligned && s.needsAlignment) null to RoomPresentation.alignText(s) else s.alignment.apply(t.position) to null
                is TrackingStatus.Lost -> null to t.reason
                is TrackingStatus.Unavailable -> null to t.reason
                else -> null to "Camera tracking hasn't found the position yet. Move the phone slowly."
            }
        }
    }

    override fun markSpeaker() {
        val s = _state.value
        val alone = s.survey.points.isEmpty()
        if (s.alignsAtSpeaker && !alone) {
            s.survey.speaker?.let { alignTo(it, "the speaker") }
            return
        }
        // Without points the speaker is all there is on the plan: it moves to where the phone is, and the map fits.
        val (position, problem) = currentPosition(aligned = !alone)
        if (position == null) {
            _state.update { it.copy(message = problem) }
            return
        }
        if (alone && s.source == PositionSource.MANUAL) unalign()
        updateSurvey { it.copy(speaker = position) }
        _state.update { it.copy(manualPosition = null, aligned = it.aligned || it.source == PositionSource.CAMERA, message = "Speaker position marked.") }
    }

    override fun alignToPoint(id: Int) {
        val point = _state.value.survey.points.firstOrNull { it.id == id } ?: return
        alignTo(point.position, point.label)
    }

    /** The phone is at [onPlan] now. Two spots far enough apart also show how the map is turned. */
    private fun alignTo(onPlan: FloorPosition, name: String) {
        val tracked = (positions.status.value as? TrackingStatus.Tracking)?.position
        if (tracked == null) {
            _state.update { it.copy(message = "Camera tracking must be running to align.") }
            return
        }
        val before = _state.value
        alignmentPairs.removeAll { it.second == onPlan }
        // Once the rotation is known, only the spot just before may change it (none if a point was measured since,
        // see measure): the tracking has drifted since the older ones, and they would turn the map wrongly.
        val second = alignmentPairs.takeLast(if (before.aligned) 1 else alignmentPairs.size).lastOrNull { (t, p) ->
            t.distanceTo(tracked) >= FloorTransform.MIN_DISTANCE && p.distanceTo(onPlan) >= FloorTransform.MIN_DISTANCE
        }
        alignmentPairs += tracked to onPlan
        val transform = second?.let { (t, p) -> FloorTransform.twoPoints(t, p, tracked, onPlan) } ?: FloorTransform.onePoint(tracked, onPlan, before.alignment)
        _state.update {
            val now = it.copy(alignment = transform, aligned = it.aligned || second != null || !it.survey.showsRotation, alignedAt = alignmentPairs.map { p -> p.second })
            now.copy(message = if (second != null) "Map aligned to two spots." else "Map shifted to $name." + RoomPresentation.alignText(now)?.let { t -> " $t" }.orEmpty())
        }
    }

    override fun useWithoutAligning() = _state.update { it.copy(aligned = true) }

    // ---- Measuring ----

    override fun measure(request: RoomMeasureRequest) {
        if (_state.value.busy) return
        val (position, problem) = currentPosition()
        if (position == null) {
            _state.update { it.copy(phase = RoomPhase.Failed(problem ?: "Position unknown.")) }
            return
        }
        val tracked = _state.value.source == PositionSource.CAMERA
        val origin = positions.origin.value
        val settings = RoomMeasurement.settings(_state.value.sweep.applyTo(request.settings.sweep))
        settings.validate().firstOrNull()?.let { error ->
            _state.update { it.copy(phase = RoomPhase.Failed(error)) }
            return
        }
        val audio = request.audio
        LastSweepStore.get(getApplication()).record(LastSweep.of(TOOL, settings))
        _state.update { it.copy(phase = RoomPhase.Measuring(0.0)) }
        job = viewModelScope.launch {
            try {
                val analyzer = MeasurementAnalyzer(settings)
                val plan = analyzer.plan
                val signal = withContext(Dispatchers.Default) { plan.render() }
                val recording = engine.playAndRecord(
                    signal = signal,
                    sampleRate = settings.sampleRate,
                    recordSamples = plan.recordSamples,
                    channel = audio.channel,
                    output = audio.output,
                    input = audio.input,
                    micSource = audio.micSource,
                ) { p -> _state.update { it.copy(phase = RoomPhase.Measuring(p)) } }
                _state.update { it.copy(phase = RoomPhase.Analyzing) }
                val survey = _state.value.survey
                val id = survey.nextId
                val point = withContext(Dispatchers.Default) {
                    val prepared = analyzer.prepare(recording)
                    RoomMeasurement.point(prepared, id, "P$id", position, tracked, System.currentTimeMillis(), request.calibration)
                }
                updateSurvey { it.withPoint(point) }
                // From the first point on, the plan and the tracking belong together.
                if (tracked && positions.origin.value == origin) {
                    alignmentPairs.clear()
                    _state.update { it.copy(aligned = true, alignedAt = emptyList()) }
                }
                val warning = when {
                    point.irSnrDb < LOW_SNR_DB -> "Low signal-to-noise (%.0f dB): raise the volume for reliable reverberation times.".format(point.irSnrDb)
                    else -> null
                }
                _state.update { it.copy(phase = RoomPhase.Idle, selectedPointId = id, manualPosition = null, message = warning) }
            } catch (e: CancellationException) {
                _state.update { it.copy(phase = RoomPhase.Idle) }
                throw e
            } catch (e: OutOfMemoryError) {
                _state.update { it.copy(phase = RoomPhase.Failed("Not enough memory; use a shorter sweep.")) }
            } catch (e: Exception) {
                _state.update { it.copy(phase = RoomPhase.Failed(e.message ?: e.javaClass.simpleName)) }
            }
        }
    }

    override fun cancel() {
        job?.cancel()
    }

    override fun dismissError() = _state.update { if (it.phase is RoomPhase.Failed) it.copy(phase = RoomPhase.Idle) else it }

    // ---- Points ----

    override fun deletePoint(id: Int) {
        updateSurvey { it.withoutPoint(id) }
        _state.update { if (it.selectedPointId == id) it.copy(selectedPointId = null) else it }
    }

    override fun renamePoint(id: Int, label: String) {
        val clean = label.trim().ifEmpty { return }
        updateSurvey { s -> s.copy(points = s.points.map { if (it.id == id) it.copy(label = clean) else it }) }
    }

    override fun selectQuantity(quantity: RoomQuantity) = _state.update {
        // A single tone only makes sense for the level; the other quantities fall back to its octave.
        val band = it.band.let { b -> if (quantity != RoomQuantity.LEVEL && b is BandSelection.Tone) BandSelection.Octave(b.octave) else b }
        it.copy(quantity = quantity, band = band)
    }

    override fun selectBand(band: BandSelection) = _state.update { it.copy(band = band) }

    override fun updateSweep(sweep: RoomSweep) {
        _state.update { it.copy(sweep = sweep) }
        prefs.edit {
            putFloat(KEY_DURATION, sweep.durationSec?.toFloat() ?: 0f)
            putFloat(KEY_LEVEL, sweep.levelDbfs?.toFloat() ?: 1f)
        }
    }

    // ---- Surveys ----

    override fun newSurvey(name: String) {
        viewModelScope.launch { saveLock.withLock { begin(emptySurvey(name)) } }
    }

    private fun begin(survey: RoomSurvey) {
        positions.reset()
        show(survey, null)
    }

    private fun emptySurvey(name: String = ""): RoomSurvey {
        val now = System.currentTimeMillis()
        return RoomSurvey(name.trim().ifEmpty { defaultName(now) }, now)
    }

    override fun openSurvey(id: String) {
        if (id == _state.value.surveyId) return
        viewModelScope.launch {
            saveLock.withLock {
                runCatching { repository.load(id) }
                    .onSuccess { show(it, id) }
                    .onFailure { e -> _state.update { it.copy(message = "Could not open the room: ${e.message}") } }
            }
        }
    }

    override fun renameSurvey(name: String) {
        val clean = name.trim().ifEmpty { return }
        updateSurvey { it.copy(name = clean) }
    }

    override fun deleteSurvey(id: String) {
        viewModelScope.launch {
            saveLock.withLock {
                val open = _state.value.surveyId == id
                val before = shown
                runCatching { repository.delete(id) }.onFailure { e ->
                    _state.update { it.copy(message = "Could not delete the room: ${e.message}") }
                    return@launch
                }
                // The database has told about it, too: then the new room is there already.
                if (open && shown == before) show(emptySurvey(), null)
                _state.update { it.copy(saved = repository.list()) }
            }
        }
    }

    override fun exportSurvey(): ExportData {
        val survey = _state.value.survey
        return ExportData(survey.name, RoomSurveyFile.write(survey), wav = null)
    }

    override fun messageShown() = _state.update { it.copy(message = null) }

    /** Changes the open survey and saves it. */
    private fun updateSurvey(change: (RoomSurvey) -> RoomSurvey) {
        _state.update { it.copy(survey = change(it.survey)) }
        // What comes next may be placed by hand.
        if (_state.value.survey.isEmpty) unalign()
        // All that is left is where the map was aligned: nothing shows how it is turned any more.
        _state.update { s ->
            val at = s.alignedAt.lastOrNull()
            val left = s.survey.points.map { it.position } + listOfNotNull(s.survey.speaker)
            if (at != null && left.all { it.distanceTo(at) < FloorTransform.MIN_DISTANCE }) s.copy(aligned = true) else s
        }
        val changed = shown
        viewModelScope.launch {
            // One save at a time, always of the latest state, so a new survey gets exactly one file.
            saveLock.withLock {
                // Deleted meanwhile.
                if (shown != changed) return@launch
                val snapshot = _state.value
                // The database tells about this name before the save returns; it is not one given there.
                val nameBefore = savedName
                savedName = snapshot.survey.name
                val id = runCatching { repository.save(snapshot.survey, snapshot.surveyId, fileName) }.getOrElse { e ->
                    if (shown == changed) savedName = nameBefore
                    if (shown == changed) _state.update { it.copy(message = "Could not save the room: ${e.message}") }
                    return@launch
                }
                val saved = repository.list()
                _state.update { it.copy(surveyId = if (shown == changed) id else it.surveyId, saved = saved) }
            }
        }
    }

    private companion object {
        const val TOOL = "Room map"
        const val LOW_SNR_DB = 35.0
        const val KEY_DURATION = "sweep_duration"
        const val KEY_LEVEL = "sweep_level"

        fun defaultName(millis: Long): String = "Room " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(millis))
    }
}
