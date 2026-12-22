package de.flkaiser.audioanalyzer.tools.multitone

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.flkaiser.audioanalyzer.audio.AudioEngine
import de.flkaiser.audioanalyzer.audio.AudioSetup
import de.flkaiser.audioanalyzer.data.CalibrationStore
import de.flkaiser.audioanalyzer.data.SaveTarget
import de.flkaiser.audioanalyzer.data.saveToolRecord
import de.flkaiser.audioanalyzer.dsp.MultitoneRecords
import de.flkaiser.audioanalyzer.dsp.WavFile
import de.flkaiser.audioanalyzer.dsp.MultitoneDocument
import de.flkaiser.audioanalyzer.dsp.MultitoneFile
import de.flkaiser.audioanalyzer.dsp.MultitoneResult
import de.flkaiser.audioanalyzer.dsp.MultitoneSettings
import de.flkaiser.audioanalyzer.tools.ToolPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The chart shown for a result. */
enum class MultitoneView(val label: String) {
    LEVELS("Levels"),
    RELATIVE("Relative"),
    SPECTRUM("Spectrum"),
}

data class MultitoneUiState(
    val settings: MultitoneSettings = MultitoneSettings(),
    val running: Boolean = false,
    val stage: MultitoneStage? = null,
    val progress: Double = 0.0,
    val result: MultitoneResult? = null,
    val createdAtMillis: Long = 0L,
    val view: MultitoneView = MultitoneView.LEVELS,
    val error: String? = null,
)

interface MultitoneActions {
    fun start()
    fun cancel()
    fun updateSettings(settings: MultitoneSettings)
    fun selectView(view: MultitoneView)

    /** Saves the result with its recording into the open database ([target] object). */
    fun save(name: String, target: SaveTarget)

    /** The result as CSV for sharing, with a file name; null without a result. */
    fun export(): Pair<String, String>?
}

/** Multitone distortion: one sparse multitone, fundamental and distortion between the tones. */
class MultitoneViewModel(application: Application) : AndroidViewModel(application), MultitoneActions {
    private val runner = MultitoneRunner(AudioEngine(application))
    private val prefs = ToolPrefs(application)
    private val calibrationStore = CalibrationStore(application)
    private val _state = MutableStateFlow(MultitoneUiState(settings = load()))
    val state: StateFlow<MultitoneUiState> = _state.asStateFlow()
    private var job: Job? = null

    /** Output, channel, input and sample rate from the global settings. */
    var audio = AudioSetup()

    /** The recording of the last run, kept to store it with the result. */
    private var lastRecording: FloatArray? = null
    private var lastSampleRate = 48_000

    private fun load(): MultitoneSettings {
        val d = MultitoneSettings()
        return d.copy(
            startHz = prefs.double("mt.start", d.startHz),
            endHz = prefs.double("mt.end", d.endHz),
            tonesPerOctave = prefs.int("mt.tones", d.tonesPerOctave),
            levelDbfs = prefs.double("mt.level", d.levelDbfs),
            crestFactorDb = prefs.double("mt.crest", d.crestFactorDb),
            periodSec = prefs.double("mt.period", d.periodSec),
            averages = prefs.int("mt.averages", d.averages),
        ).takeIf { it.validate().isEmpty() } ?: d
    }

    override fun updateSettings(settings: MultitoneSettings) {
        if (settings.validate().isNotEmpty()) return
        prefs.edit {
            put("mt.start", settings.startHz)
            put("mt.end", settings.endHz)
            put("mt.tones", settings.tonesPerOctave)
            put("mt.level", settings.levelDbfs)
            put("mt.crest", settings.crestFactorDb)
            put("mt.period", settings.periodSec)
            put("mt.averages", settings.averages)
        }
        _state.update { it.copy(settings = settings) }
    }

    override fun selectView(view: MultitoneView) = _state.update { it.copy(view = view) }

    override fun start() {
        if (job?.isActive == true) return
        val settings = _state.value.settings
        val audio = audio
        job = viewModelScope.launch {
            _state.update { it.copy(running = true, error = null, progress = 0.0, stage = MultitoneStage.PREPARING) }
            try {
                val run = runner.run(settings, audio, calibrationStore.load()) { stage, p ->
                    _state.update { it.copy(stage = stage, progress = p) }
                }
                lastRecording = run.recording
                lastSampleRate = run.sampleRate
                _state.update { it.copy(result = run.result, createdAtMillis = run.createdAtMillis) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
            } finally {
                _state.update { it.copy(running = false, stage = null) }
            }
        }
    }

    override fun cancel() {
        job?.cancel()
    }

    override fun save(name: String, target: SaveTarget) {
        val s = _state.value
        val result = s.result ?: return
        val recording = lastRecording
        viewModelScope.launch {
            val wav = recording?.let { withContext(Dispatchers.Default) { WavFile.write(it, lastSampleRate) } }
            saveToolRecord(getApplication(), MultitoneRecords.from(result, name, s.createdAtMillis, wav), target)
        }
    }

    override fun export(): Pair<String, String>? {
        val s = _state.value
        val result = s.result ?: return null
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(Date(s.createdAtMillis))
        val name = "Multitone $stamp"
        val file = "multitone-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.ROOT).format(Date(s.createdAtMillis)) + ".csv"
        return file to MultitoneFile.write(MultitoneDocument(name, s.createdAtMillis, result))
    }
}
