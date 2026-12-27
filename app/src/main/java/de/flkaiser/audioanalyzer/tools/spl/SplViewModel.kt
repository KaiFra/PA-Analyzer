package de.flkaiser.audioanalyzer.tools.spl

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.flkaiser.audioanalyzer.audio.AudioEngine
import de.flkaiser.audioanalyzer.audio.AudioSetup
import de.flkaiser.audioanalyzer.audio.LiveJob
import de.flkaiser.audioanalyzer.data.SaveTarget
import de.flkaiser.audioanalyzer.data.saveToolRecord
import de.flkaiser.audioanalyzer.dsp.RecordText
import de.flkaiser.audioanalyzer.dsp.SetupEntry
import de.flkaiser.audioanalyzer.dsp.SoundLevelRecords
import de.flkaiser.audioanalyzer.dsp.AssessmentBlock
import de.flkaiser.audioanalyzer.dsp.LevelCalibration
import de.flkaiser.audioanalyzer.dsp.LevelLog
import de.flkaiser.audioanalyzer.dsp.LevelReading
import de.flkaiser.audioanalyzer.dsp.LevelStatus
import de.flkaiser.audioanalyzer.dsp.LogGap
import de.flkaiser.audioanalyzer.dsp.SoundLevelMeter
import de.flkaiser.audioanalyzer.dsp.TimeWeighting
import de.flkaiser.audioanalyzer.tools.ToolPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings of the sound level meter. */
data class SplSettings(
    val timeWeighting: TimeWeighting = TimeWeighting.FAST,
    /** K1 after DIN 15905-5: added to logged levels when measuring away from the loudest audience spot. */
    val correctionDb: Double = 0.0,
    /** Logging runs while the meter runs. */
    val logging: Boolean = true,
)

/** What the level meter shows. */
data class SplUiState(
    val settings: SplSettings = SplSettings(),
    /** The microphone and its processing ([AudioSetup.microphoneKey]), which [calibration] belongs to. */
    val microphone: String = "",
    val calibration: LevelCalibration = LevelCalibration(),
    val running: Boolean = false,
    /** The level right now, null while the microphone is off. */
    val reading: LevelReading? = null,
    /** The calibration [reading] was taken with. */
    val readingOffsetDb: Double = LevelCalibration.DEFAULT_OFFSET_DB,
    /** Recent time-weighted A levels for the trend chart (newest last, 10 per second). */
    val history: List<Float> = emptyList(),
    val laeq30Db: Double = Double.NaN,
    val laeqTotalDb: Double = Double.NaN,
    val lcPeakMaxDb: Double = Double.NaN,
    val status: LevelStatus = LevelStatus.OK,
    val blocks: List<AssessmentBlock> = emptyList(),
    val loggedSeconds: Int = 0,
    /** When nothing was logged since the log began. */
    val gaps: List<LogGap> = emptyList(),
    /** Seconds of the last 30 minutes that fall into [gaps], so [laeq30Db] does not cover them. */
    val missingSec: Long = 0,
    val error: String? = null,
) {
    /** True once the time weighting has settled after the microphone started, so [reading] can be calibrated to. */
    val settled: Boolean get() = reading != null && reading.timeSec >= maxOf(1.0, 5 * settings.timeWeighting.tauSec)
}

/** The actions of the level meter screen; screenshot tests use a no-op. */
interface SplActions {
    /** Runs the meter while [visible]; without [logging] it only shows the level (for the calibration in its settings). */
    fun setVisible(visible: Boolean, logging: Boolean = true)
    fun updateSettings(settings: SplSettings)
    /** Calibrates the microphone so the current reading becomes [referenceDb]. */
    fun calibrateTo(referenceDb: Double)
    /** Calibrates the microphone with its known sensitivity: the level of a full-scale sine. */
    fun setFullScale(offsetDb: Double)
    fun resetCalibration()
    fun clearLog()
    /** The log as CSV, null when empty. */
    suspend fun logCsv(): String?

    /** Saves the log (levels of every second and the assessment) into the open database ([target] object). */
    fun save(name: String, target: SaveTarget)
}

class SplViewModel(application: Application) : AndroidViewModel(application), SplActions {
    private val engine = AudioEngine(application)
    private val prefs = ToolPrefs(application)
    private val calibrations = LevelCalibrations(prefs)
    private val log = LevelLog()
    private val listening = LiveJob(viewModelScope)
    private var visible = false
    private var logging = true
    private val _state = MutableStateFlow(SplUiState(settings = load()).withMicrophone(AudioSetup()))
    val state: StateFlow<SplUiState> = _state.asStateFlow()

    /** Input, sample rate and microphone processing from the global settings; a change restarts the microphone. */
    var audio = AudioSetup()
        set(value) {
            if (value == field) return
            val restart = visible && value.recordingKey != field.recordingKey
            field = value
            if (restart) listening.stop()
            _state.update { it.withMicrophone(value) }
            if (restart) start()
        }

    private fun SplUiState.withMicrophone(audio: AudioSetup): SplUiState {
        val key = audio.microphoneKey(engine.supportsUnprocessed)
        return if (key == microphone) this else copy(microphone = key, calibration = calibrations[key], reading = null)
    }

    private fun load() = SplSettings(
        timeWeighting = TimeWeighting.entries.firstOrNull { it.name == prefs.string("spl.weighting", "") } ?: TimeWeighting.FAST,
        correctionDb = prefs.double("spl.k1", 0.0),
        logging = prefs.bool("spl.logging", true),
    )

    override fun updateSettings(settings: SplSettings) {
        prefs.edit {
            put("spl.weighting", settings.timeWeighting.name)
            put("spl.k1", settings.correctionDb)
            put("spl.logging", settings.logging)
        }
        log.correctionDb = settings.correctionDb
        _state.update { it.copy(settings = settings) }
    }

    override fun calibrateTo(referenceDb: Double) {
        val s = _state.value
        val reading = s.reading?.takeIf { s.settled } ?: return
        // From the calibration the reading was taken with, so a second tap doesn't add the difference again.
        calibrate(LevelCalibration(s.readingOffsetDb).calibratedTo(reading.laDb, referenceDb))
    }

    override fun setFullScale(offsetDb: Double) = calibrate(LevelCalibration(offsetDb, calibrated = true))

    override fun resetCalibration() = calibrate(LevelCalibration())

    private fun calibrate(calibration: LevelCalibration) {
        val s = _state.value
        calibrations[s.microphone] = calibration
        log.recalibrate(s.microphone, calibration.offsetDb - s.calibration.offsetDb)
        _state.update { it.copy(calibration = calibration) }
    }

    override fun clearLog() {
        log.clear()
        _state.update { it.withLog() }
    }

    private fun SplUiState.withLog() = copy(
        laeq30Db = log.movingLaeq(),
        laeqTotalDb = log.totalLaeq(),
        lcPeakMaxDb = log.maxLcPeak(),
        status = log.status(),
        blocks = log.blocks(),
        loggedSeconds = log.size,
        gaps = log.gaps(),
        missingSec = log.missingSec(),
    )

    override suspend fun logCsv(): String? {
        val copy = log.snapshot()
        return if (copy.isEmpty) null else withContext(Dispatchers.Default) { copy.toCsv() }
    }

    override fun save(name: String, target: SaveTarget) {
        val copy = log.snapshot()
        if (copy.isEmpty) return
        val s = _state.value.settings
        val calibration = copy.microphones().map { calibrations[it] }
            .map { if (it.calibrated) "${RecordText.num(it.offsetDb)} dB offset" else "not calibrated" }.distinct()
        val setup = listOf(
            SetupEntry("Time weighting", s.timeWeighting.label),
            SetupEntry("Level calibration", calibration.joinToString(" and ")),
            SetupEntry("Correction K1", "${RecordText.num(s.correctionDb)} dB"),
            SetupEntry("Sample rate", "${audio.sampleRate} Hz"),
        )
        viewModelScope.launch {
            val record = withContext(Dispatchers.Default) { SoundLevelRecords.from(copy, name, copy.entries.first().epochSec * 1000, setup) }
            saveToolRecord(getApplication(), record, target)
        }
    }

    override fun setVisible(visible: Boolean, logging: Boolean) {
        this.visible = visible
        this.logging = logging
        if (visible) start() else listening.stop()
    }

    private fun start() {
        val audio = audio
        val microphone = _state.value.microphone
        val logging = logging
        log.correctionDb = _state.value.settings.correctionDb
        listening.start(onEnd = {
            log.flush()
            _state.update { it.copy(running = false, reading = null) }
        }) {
            _state.update { it.copy(running = true, reading = null, error = null) }
            try {
                withContext(Dispatchers.IO) { run(audio, microphone, logging) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Replaced meanwhile (another microphone): its error is not the new recording's.
                currentCoroutineContext().ensureActive()
                _state.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    private suspend fun run(audio: AudioSetup, microphone: String, logging: Boolean) {
        val rate = audio.sampleRate
        val meter = SoundLevelMeter(rate, _state.value.calibration, _state.value.settings.timeWeighting, intervalMs = 100)
        val history = ArrayDeque<Float>()
        engine.openLiveMic(rate, audio.input(engine), audio.micSource).use { mic ->
            val buffer = FloatArray(rate / 100)
            var secondsSeen = -1L
            while (true) {
                val n = mic.read(buffer)
                // After the read: it may have waited while the microphone or its calibration was changed.
                currentCoroutineContext().ensureActive()
                val s = _state.value
                if (s.microphone != microphone) continue
                val settings = s.settings
                val shift = s.calibration.offsetDb - meter.calibration.offsetDb
                if (shift != 0.0) for (i in history.indices) history[i] += shift.toFloat()
                meter.calibration = s.calibration
                meter.timeWeighting = settings.timeWeighting
                for (r in meter.process(buffer, 0, n)) {
                    val now = System.currentTimeMillis()
                    if (logging && settings.logging) log.add(r, now, microphone)
                    history.addLast(r.laDb.toFloat())
                    while (history.size > HISTORY) history.removeFirst()
                    // Log statistics once per second; the reading itself ten times a second.
                    val second = now / 1000
                    val stats = second != secondsSeen
                    secondsSeen = second
                    _state.update {
                        // Stopped just now: this level must not stay behind for the next recording.
                        currentCoroutineContext().ensureActive()
                        val current = it.copy(reading = r, readingOffsetDb = s.calibration.offsetDb, history = history.toList())
                        if (stats) current.withLog() else current
                    }
                }
            }
        }
    }

    override fun onCleared() {
        listening.stop()
    }

    companion object {
        /** Two minutes at ten readings per second. */
        const val HISTORY = 1_200
    }
}
