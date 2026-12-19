package de.flkaiser.paanalyzer.tools.align

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.flkaiser.paanalyzer.audio.AudioEngine
import de.flkaiser.paanalyzer.dsp.AlignmentResult
import de.flkaiser.paanalyzer.dsp.SweepSettings
import de.flkaiser.paanalyzer.dsp.TimeAlignmentAnalyzer
import de.flkaiser.paanalyzer.tools.ToolDevices
import de.flkaiser.paanalyzer.tools.ToolPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AlignSettings(
    /** The sub plays on the left channel (the top on the right); false swaps them. */
    val subOnLeft: Boolean = true,
    /** Null: find the crossover in the measurement. */
    val crossoverHz: Double? = null,
    val maxDelayMs: Double = 20.0,
    val levelDbfs: Double = -20.0,
    val sweepSec: Double = 3.0,
) {
    fun sweep() = SweepSettings(startHz = 20.0, endHz = 20_000.0, durationSec = sweepSec, levelDbfs = levelDbfs, preSilenceSec = 0.5, postSilenceSec = 1.0)
}

data class AlignUiState(
    val settings: AlignSettings = AlignSettings(),
    val running: Boolean = false,
    val progress: Double = 0.0,
    val result: AlignmentResult? = null,
    val error: String? = null,
)

interface AlignActions {
    fun start()
    fun cancel()
    fun updateSettings(settings: AlignSettings)
}

/** Sub/top time alignment: one sweep on each side of the stereo link, then delay and polarity. */
class AlignViewModel(application: Application) : AndroidViewModel(application), AlignActions {
    private val engine = AudioEngine(application)
    private val prefs = ToolPrefs(application)
    private val _state = MutableStateFlow(AlignUiState(settings = load()))
    val state: StateFlow<AlignUiState> = _state.asStateFlow()
    private var job: Job? = null
    var devices = ToolDevices()

    private fun load() = AlignSettings(
        subOnLeft = prefs.bool("align.subLeft", true),
        crossoverHz = prefs.double("align.crossover", 0.0).takeIf { it > 0 },
        maxDelayMs = prefs.double("align.maxDelay", 20.0),
        levelDbfs = prefs.double("align.level", -20.0),
        sweepSec = prefs.double("align.sweep", 3.0),
    )

    override fun updateSettings(settings: AlignSettings) {
        prefs.edit {
            put("align.subLeft", settings.subOnLeft)
            put("align.crossover", settings.crossoverHz ?: 0.0)
            put("align.maxDelay", settings.maxDelayMs)
            put("align.level", settings.levelDbfs)
            put("align.sweep", settings.sweepSec)
        }
        _state.update { it.copy(settings = settings) }
    }

    override fun start() {
        if (job?.isActive == true) return
        val s = _state.value.settings
        val output = devices.output(engine)
        val input = devices.input(engine)
        job = viewModelScope.launch {
            _state.update { it.copy(running = true, progress = 0.0, error = null) }
            try {
                val analyzer = TimeAlignmentAnalyzer(s.sweep(), s.maxDelayMs, s.crossoverHz)
                val plan = analyzer.plan
                val recording = engine.playStereoAndRecord(
                    plan.renderStereo(firstOnLeft = s.subOnLeft), plan.sweep.sampleRate, plan.recordSamples, output, input,
                ) { p -> _state.update { it.copy(progress = 0.9 * p) } }
                val result = withContext(Dispatchers.Default) { analyzer.analyze(recording) }
                _state.update { it.copy(result = result, progress = 1.0) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
            } finally {
                _state.update { it.copy(running = false) }
            }
        }
    }

    override fun cancel() {
        job?.cancel()
    }
}
