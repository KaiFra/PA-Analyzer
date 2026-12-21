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
    val selectedPointId: Int? = null,
    val sweep: RoomSweep = RoomSweep(),
    val phase: RoomPhase = RoomPhase.Idle,
    val message: String? = null,
) {
    val busy: Boolean get() = phase is RoomPhase.Measuring || phase is RoomPhase.Analyzing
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

    /** Marks the phone's current position as the speaker's. */
    fun markSpeaker()
    fun deletePoint(id: Int)
    fun renamePoint(id: Int, label: String)

    /** The phone is standing on point [id] now: aligns the tracking to the saved plan. */
    fun alignToPoint(id: Int)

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
) : AndroidViewModel(application), RoomActions {

    constructor(application: Application) : this(application, null)

    private val engine = AudioEngine(application)
    private val repository = RoomRepository(application)
    private val databases = de.flkaiser.audioanalyzer.data.MeasurementDatabases.get(application)
    /** The camera tracking; the preview renderer draws its frames. */
    val tracker = ArCoreTracker(application)
    private val prefs = application.getSharedPreferences("room", android.content.Context.MODE_PRIVATE)
    private var job: Job? = null
    private val saveLock = Mutex()

    /** Tracked positions at points the user stood on for alignment, newest last. */
    private val alignmentPairs = mutableListOf<Pair<FloorPosition, FloorPosition>>()

    private val _state = MutableStateFlow(
        RoomUiState(
            survey = RoomSurvey(defaultName(System.currentTimeMillis()), System.currentTimeMillis()),
            cameraSupported = cameraSupport ?: tracker.isSupported(),
            sweep = RoomSweep(
                durationSec = prefs.getFloat(KEY_DURATION, 0f).takeIf { it > 0f }?.toDouble(),
                levelDbfs = prefs.getFloat(KEY_LEVEL, 1f).takeIf { it <= 0f }?.toDouble(),
            ),
        ).let { if (!it.cameraSupported) it.copy(source = PositionSource.MANUAL) else it },
    )
    val state: StateFlow<RoomUiState> = _state.asStateFlow()

    override val tracking: StateFlow<TrackingStatus> = tracker.status

    init {
        viewModelScope.launch {
            continueNewest(databases.awaitReady())
            var fileName = databases.state.value.active?.fileName
            databases.state.collect { db ->
                val active = db.active ?: return@collect
                if (active.fileName != fileName) {
                    // Another database was opened: continue with its newest survey, or a new one.
                    fileName = active.fileName
                    val now = System.currentTimeMillis()
                    _state.update { it.copy(survey = RoomSurvey(defaultName(now), now), surveyId = null, selectedPointId = null, manualPosition = null) }
                    continueNewest(db)
                    return@collect
                }
                // Renamed or deleted on the database page.
                val records = active.records.associateBy { it.id.toString() }
                _state.update { s ->
                    val record = s.surveyId?.let(records::get)
                    s.copy(
                        saved = repository.list(db),
                        surveyId = if (record == null) null else s.surveyId,
                        survey = if (record != null && record.name != s.survey.name) s.survey.copy(name = record.name) else s.survey,
                    )
                }
            }
        }
    }

    /** Opens the newest survey of the database [db] (when it has one). */
    private suspend fun continueNewest(db: de.flkaiser.audioanalyzer.data.DatabasesState) {
        val saved = repository.list(db)
        _state.update { it.copy(saved = saved) }
        saved.firstOrNull()?.let { entry ->
            runCatching { repository.load(entry.id) }.onSuccess { survey ->
                _state.update { it.copy(survey = survey, surveyId = entry.id) }
            }
        }
    }

    override fun onCleared() {
        tracker.close()
    }

    // ---- Position ----

    override fun setPositionSource(source: PositionSource) {
        if (source == PositionSource.CAMERA && !_state.value.cameraSupported) return
        _state.update { it.copy(source = source) }
        if (source == PositionSource.MANUAL) tracker.pause()
    }

    override fun resumeTracking(activity: Activity) {
        if (_state.value.source == PositionSource.CAMERA) tracker.resume(activity)
    }

    override fun pauseTracking() = tracker.pause()

    override fun restartTracking() {
        tracker.reset()
        alignmentPairs.clear()
        _state.update {
            it.copy(
                alignment = FloorTransform.IDENTITY,
                message = if (it.survey.points.isEmpty()) null else "Tracking restarted. Stand on a measured point and choose \"I'm here\" to align the map.",
            )
        }
    }

    override fun placeManually(position: FloorPosition) = _state.update { it.copy(manualPosition = position, selectedPointId = null) }

    override fun selectPoint(id: Int?) = _state.update { it.copy(selectedPointId = id) }

    /** The phone's position on the plan, or null with a reason. */
    private fun currentPosition(): Pair<FloorPosition?, String?> {
        val s = _state.value
        return when (s.source) {
            PositionSource.MANUAL -> s.manualPosition to "Tap your position on the map first."
            PositionSource.CAMERA -> when (val t = tracker.status.value) {
                is TrackingStatus.Tracking -> s.alignment.apply(t.position) to null
                is TrackingStatus.Lost -> null to t.reason
                is TrackingStatus.Unavailable -> null to t.reason
                else -> null to "Camera tracking hasn't found the position yet. Move the phone slowly."
            }
        }
    }

    override fun markSpeaker() {
        val (position, problem) = currentPosition()
        if (position == null) {
            _state.update { it.copy(message = problem) }
            return
        }
        updateSurvey { it.copy(speaker = position) }
        _state.update { it.copy(manualPosition = null, message = "Speaker position marked.") }
    }

    override fun alignToPoint(id: Int) {
        val point = _state.value.survey.points.firstOrNull { it.id == id } ?: return
        val tracked = (tracker.status.value as? TrackingStatus.Tracking)?.position
        if (tracked == null) {
            _state.update { it.copy(message = "Camera tracking must be running to align.") }
            return
        }
        alignmentPairs.removeAll { it.second == point.position }
        alignmentPairs += tracked to point.position
        val transform = if (alignmentPairs.size >= 2) {
            val (a1, b1) = alignmentPairs[alignmentPairs.size - 2]
            val (a2, b2) = alignmentPairs.last()
            FloorTransform.twoPoints(a1, b1, a2, b2)
        } else {
            FloorTransform.onePoint(tracked, point.position, _state.value.alignment)
        }
        val hint = if (alignmentPairs.size >= 2) "Map aligned to ${alignmentPairs.size} points." else
            "Map shifted to ${point.label}. Stand on a second point a few metres away to fix the rotation."
        _state.update { it.copy(alignment = transform, message = hint) }
    }

    // ---- Measuring ----

    override fun measure(request: RoomMeasureRequest) {
        if (_state.value.busy) return
        val (position, problem) = currentPosition()
        if (position == null) {
            _state.update { it.copy(phase = RoomPhase.Failed(problem ?: "Position unknown.")) }
            return
        }
        val tracked = _state.value.source == PositionSource.CAMERA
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
        val now = System.currentTimeMillis()
        restartTracking()
        _state.update {
            it.copy(
                survey = RoomSurvey(name.trim().ifEmpty { defaultName(now) }, now),
                surveyId = null,
                selectedPointId = null,
                manualPosition = null,
                message = null,
            )
        }
    }

    override fun openSurvey(id: String) {
        viewModelScope.launch {
            runCatching { repository.load(id) }
                .onSuccess { survey ->
                    _state.update {
                        it.copy(
                            survey = survey,
                            surveyId = id,
                            selectedPointId = null,
                            manualPosition = null,
                            message = if (survey.points.isNotEmpty() && it.source == PositionSource.CAMERA) {
                                "Stand on a measured point and choose \"I'm here\" to align the camera tracking with this map."
                            } else null,
                        )
                    }
                    alignmentPairs.clear()
                    _state.update { it.copy(alignment = FloorTransform.IDENTITY) }
                }
                .onFailure { e -> _state.update { it.copy(message = "Could not open the survey: ${e.message}") } }
        }
    }

    override fun renameSurvey(name: String) {
        val clean = name.trim().ifEmpty { return }
        updateSurvey { it.copy(name = clean) }
    }

    override fun deleteSurvey(id: String) {
        viewModelScope.launch {
            repository.delete(id)
            val saved = repository.list()
            _state.update { it.copy(saved = saved) }
            if (_state.value.surveyId == id) newSurvey("")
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
        viewModelScope.launch {
            // One save at a time, always of the latest state, so a new survey gets exactly one file.
            saveLock.withLock {
                val snapshot = _state.value
                val id = runCatching { repository.save(snapshot.survey, snapshot.surveyId) }.getOrElse { e ->
                    _state.update { it.copy(message = "Could not save the survey: ${e.message}") }
                    return@launch
                }
                val saved = repository.list()
                _state.update {
                    val same = it.survey.createdAtMillis == snapshot.survey.createdAtMillis
                    it.copy(surveyId = if (same) id else it.surveyId, saved = saved)
                }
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
