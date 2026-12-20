package de.flkaiser.paanalyzer.tools.maxlevel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.flkaiser.paanalyzer.audio.AudioEngine
import de.flkaiser.paanalyzer.dsp.LevelStep
import de.flkaiser.paanalyzer.dsp.MaxLevelAnalyzer
import de.flkaiser.paanalyzer.dsp.MaxLevelResult
import de.flkaiser.paanalyzer.dsp.MaxLevelSettings
import de.flkaiser.paanalyzer.dsp.MeasurementAnalyzer
import de.flkaiser.paanalyzer.dsp.PlaybackPlan
import de.flkaiser.paanalyzer.dsp.SweepSettings
import de.flkaiser.paanalyzer.audio.AudioSetup
import de.flkaiser.paanalyzer.settings.LastSweep
import de.flkaiser.paanalyzer.settings.LastSweepStore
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

data class MaxLevelUiState(
    val settings: MaxLevelSettings = MaxLevelSettings(),
    val running: Boolean = false,
    /** Level of the step being played, null when idle. */
    val currentDbfs: Double? = null,
    val stepProgress: Double = 0.0,
    val steps: List<LevelStep> = emptyList(),
    val result: MaxLevelResult? = null,
    /** True when the sequence ended early at the stop limits. */
    val stoppedEarly: Boolean = false,
    val error: String? = null,
)

interface MaxLevelActions {
    fun start()
    fun cancel()
    fun updateSettings(settings: MaxLevelSettings)
}

/** Maximum level test: sweeps at rising levels until compression or distortion set in. */
class MaxLevelViewModel(application: Application) : AndroidViewModel(application), MaxLevelActions {
    private val engine = AudioEngine(application)
    private val prefs = ToolPrefs(application)
    private val _state = MutableStateFlow(MaxLevelUiState(settings = load()))
    val state: StateFlow<MaxLevelUiState> = _state.asStateFlow()
    private var job: Job? = null
    /** Output, channel, input and sample rate from the global settings. */
    var audio = AudioSetup()
    private val lastSweep = LastSweepStore.get(application)

    private fun load(): MaxLevelSettings {
        val d = MaxLevelSettings()
        return d.copy(
            startDbfs = prefs.double("max.start", d.startDbfs),
            stopDbfs = prefs.double("max.stop", d.stopDbfs),
            stepDb = prefs.double("max.step", d.stepDb),
            startHz = prefs.double("max.startHz", d.startHz),
            endHz = prefs.double("max.endHz", d.endHz),
            sweepSec = prefs.double("max.sweep", d.sweepSec),
            compressionLimitDb = prefs.double("max.compression", d.compressionLimitDb),
            thdLimitPercent = prefs.double("max.thd", d.thdLimitPercent),
        ).takeIf { it.validate().isEmpty() } ?: d
    }

    override fun updateSettings(settings: MaxLevelSettings) {
        if (settings.validate().isNotEmpty()) return
        prefs.edit {
            put("max.start", settings.startDbfs)
            put("max.stop", settings.stopDbfs)
            put("max.step", settings.stepDb)
            put("max.startHz", settings.startHz)
            put("max.endHz", settings.endHz)
            put("max.sweep", settings.sweepSec)
            put("max.compression", settings.compressionLimitDb)
            put("max.thd", settings.thdLimitPercent)
        }
        _state.update { it.copy(settings = settings) }
    }

    override fun start() {
        if (job?.isActive == true) return
        val settings = _state.value.settings
        val audio = audio
        lastSweep.record(LastSweep.of(TOOL, settings.sweepFor(settings.startDbfs)))
        job = viewModelScope.launch {
            _state.update { it.copy(running = true, steps = emptyList(), result = null, stoppedEarly = false, error = null) }
            val analyzer = MaxLevelAnalyzer(settings)
            try {
                for (level in settings.steps) {
                    _state.update { it.copy(currentDbfs = level, stepProgress = 0.0) }
                    val sweep = settings.sweepFor(level, SweepSettings(sampleRate = audio.sampleRate, preSilenceSec = 0.3, postSilenceSec = 0.8))
                    val plan = PlaybackPlan(sweep)
                    val recording = engine.playAndRecord(plan.render(), sweep.sampleRate, plan.recordSamples, audio.channel, audio.output, audio.input, audio.micSource) { p ->
                        _state.update { it.copy(stepProgress = 0.9 * p) }
                    }
                    val step = withContext(Dispatchers.Default) { analyzer.add(MeasurementAnalyzer(sweep).analyze(recording)) }
                    _state.update { it.copy(steps = analyzer.results.toList(), result = analyzer.result()) }
                    if (analyzer.shouldStop(step)) {
                        _state.update { it.copy(stoppedEarly = level < settings.steps.last()) }
                        break
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
            } finally {
                _state.update { it.copy(running = false, currentDbfs = null, result = if (analyzer.results.isEmpty()) null else analyzer.result()) }
            }
        }
    }

    override fun cancel() {
        job?.cancel()
    }

    companion object {
        const val TOOL = "Max level test"
    }
}
