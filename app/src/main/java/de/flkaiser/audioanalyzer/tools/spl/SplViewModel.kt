package de.flkaiser.audioanalyzer.tools.spl

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.flkaiser.audioanalyzer.audio.AudioEngine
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
import de.flkaiser.audioanalyzer.dsp.SoundLevelMeter
import de.flkaiser.audioanalyzer.dsp.TimeWeighting
import de.flkaiser.audioanalyzer.audio.AudioSetup
import de.flkaiser.audioanalyzer.tools.ToolPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
    val calibration: LevelCalibration = LevelCalibration(),
    /** K1 after DIN 15905-5: added to logged levels when measuring away from the loudest audience spot. */
    val correctionDb: Double = 0.0,
    /** Logging runs while the meter runs. */
    val logging: Boolean = true,
)

/** What the level meter shows. */
data class SplUiState(
    val settings: SplSettings = SplSettings(),
    val running: Boolean = false,
    val reading: LevelReading? = null,
    /** Recent time-weighted A levels for the trend chart (newest last, 10 per second). */
    val history: List<Float> = emptyList(),
    val laeq30Db: Double = Double.NaN,
    val laeqTotalDb: Double = Double.NaN,
    val lcPeakMaxDb: Double = Double.NaN,
    val status: LevelStatus = LevelStatus.OK,
    val blocks: List<AssessmentBlock> = emptyList(),
    val loggedSeconds: Int = 0,
    val error: String? = null,
)

/** The actions of the level meter screen; screenshot tests use a no-op. */
interface SplActions {
    fun setVisible(visible: Boolean)
    fun updateSettings(settings: SplSettings)
    /** Shifts the calibration so the current reading becomes [referenceDb]. */
    fun calibrateTo(referenceDb: Double)
    fun resetCalibration()
    fun clearLog()
    /** The log as CSV, null when empty. */
    fun logCsv(): String?

    /** Saves the log (levels of every second and the assessment) into the open database ([target] object). */
    fun save(name: String, target: SaveTarget)
}

class SplViewModel(application: Application) : AndroidViewModel(application), SplActions {
    private val engine = AudioEngine(application)
    private val prefs = ToolPrefs(application)
    private val log = LevelLog()
    private val _state = MutableStateFlow(SplUiState(settings = load()))
    val state: StateFlow<SplUiState> = _state.asStateFlow()
    private var job: Job? = null
    /** Input, sample rate and microphone processing from the global settings; a change restarts the microphone. */
    var audio = AudioSetup()
        set(value) {
            val restart = value.recordingKey != field.recordingKey && job?.isActive == true
            field = value
            if (restart) {
                job?.cancel()
                job = null
                start()
            }
        }

    private fun load() = SplSettings(
        timeWeighting = TimeWeighting.entries.firstOrNull { it.name == prefs.string("spl.weighting", "") } ?: TimeWeighting.FAST,
        calibration = LevelCalibration(prefs.double("spl.offset", LevelCalibration.DEFAULT_OFFSET_DB), prefs.bool("spl.calibrated", false)),
        correctionDb = prefs.double("spl.k1", 0.0),
        logging = prefs.bool("spl.logging", true),
    )

    override fun updateSettings(settings: SplSettings) {
        prefs.edit {
            put("spl.weighting", settings.timeWeighting.name)
            put("spl.offset", settings.calibration.offsetDb)
            put("spl.calibrated", settings.calibration.calibrated)
            put("spl.k1", settings.correctionDb)
            put("spl.logging", settings.logging)
        }
        log.correctionDb = settings.correctionDb
        _state.update { it.copy(settings = settings) }
    }

    override fun calibrateTo(referenceDb: Double) {
        val s = _state.value
        val current = s.reading?.laDb ?: return
        updateSettings(s.settings.copy(calibration = s.settings.calibration.calibratedTo(current, referenceDb)))
    }

    override fun resetCalibration() = updateSettings(_state.value.settings.copy(calibration = LevelCalibration()))

    override fun clearLog() {
        log.clear()
        _state.update { it.copy(laeq30Db = Double.NaN, laeqTotalDb = Double.NaN, lcPeakMaxDb = Double.NaN, blocks = emptyList(), loggedSeconds = 0, status = LevelStatus.OK) }
    }

    override fun logCsv(): String? = if (log.isEmpty) null else log.toCsv()

    override fun save(name: String, target: SaveTarget) {
        if (log.isEmpty) return
        val s = _state.value.settings
        val setup = listOf(
            SetupEntry("Time weighting", s.timeWeighting.label),
            SetupEntry("Level calibration", if (s.calibration.calibrated) "${RecordText.num(s.calibration.offsetDb)} dB offset" else "not calibrated"),
            SetupEntry("Correction K1", "${RecordText.num(s.correctionDb)} dB"),
            SetupEntry("Sample rate", "${audio.sampleRate} Hz"),
        )
        val start = log.entries.first().epochSec * 1000
        val record = SoundLevelRecords.from(log, name, start, setup)
        viewModelScope.launch { saveToolRecord(getApplication(), record, target) }
    }

    override fun setVisible(visible: Boolean) {
        if (visible) start() else stop()
    }

    private fun stop() {
        job?.cancel()
        job = null
    }

    private fun start() {
        if (job?.isActive == true) return
        val audio = audio
        val input = audio.input(engine)
        log.correctionDb = _state.value.settings.correctionDb
        job = viewModelScope.launch {
            _state.update { it.copy(running = true, error = null) }
            try {
                withContext(Dispatchers.IO) { run(audio, input) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
            } finally {
                log.flush()
                _state.update { it.copy(running = false) }
            }
        }
    }

    private suspend fun run(audio: AudioSetup, input: android.media.AudioDeviceInfo?) {
        val rate = audio.sampleRate
        val meter = SoundLevelMeter(rate, _state.value.settings.calibration, _state.value.settings.timeWeighting, intervalMs = 100)
        val history = ArrayDeque<Float>()
        engine.openLiveMic(rate, input, audio.micSource).use { mic ->
            val buffer = FloatArray(rate / 100)
            var secondsSeen = -1L
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = mic.read(buffer)
                val settings = _state.value.settings
                meter.calibration = settings.calibration
                meter.timeWeighting = settings.timeWeighting
                for (r in meter.process(buffer, 0, n)) {
                    val now = System.currentTimeMillis()
                    if (settings.logging) log.add(r, now)
                    history.addLast(r.laDb.toFloat())
                    while (history.size > HISTORY) history.removeFirst()
                    // Log statistics once per second; the reading itself ten times a second.
                    val second = now / 1000
                    val stats = second != secondsSeen
                    secondsSeen = second
                    _state.update {
                        if (stats) it.copy(
                            reading = r,
                            history = history.toList(),
                            laeq30Db = log.movingLaeq(),
                            laeqTotalDb = log.totalLaeq(),
                            lcPeakMaxDb = log.maxLcPeak(),
                            status = log.status(),
                            blocks = log.blocks(),
                            loggedSeconds = log.entries.size,
                        ) else it.copy(reading = r, history = history.toList())
                    }
                }
            }
        }
    }

    override fun onCleared() {
        stop()
    }

    companion object {
        /** Two minutes at ten readings per second. */
        const val HISTORY = 1_200
    }
}
