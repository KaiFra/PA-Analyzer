package de.flkaiser.paanalyzer.tools.steps

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.flkaiser.paanalyzer.audio.AudioEngine
import de.flkaiser.paanalyzer.audio.AudioSetup
import de.flkaiser.paanalyzer.data.CalibrationStore
import de.flkaiser.paanalyzer.dsp.LevelCalibration
import de.flkaiser.paanalyzer.dsp.MeasurementAnalyzer
import de.flkaiser.paanalyzer.dsp.MeasurementResult
import de.flkaiser.paanalyzer.dsp.MicCalibration
import de.flkaiser.paanalyzer.dsp.PlaybackPlan
import de.flkaiser.paanalyzer.dsp.StepKind
import de.flkaiser.paanalyzer.dsp.StepLimit
import de.flkaiser.paanalyzer.dsp.StepMetric
import de.flkaiser.paanalyzer.dsp.StepParameter
import de.flkaiser.paanalyzer.dsp.StepPlan
import de.flkaiser.paanalyzer.dsp.StepSeries
import de.flkaiser.paanalyzer.dsp.StepSummary
import de.flkaiser.paanalyzer.dsp.StepSweep
import de.flkaiser.paanalyzer.dsp.SweepSettings
import de.flkaiser.paanalyzer.dsp.SweepSteps
import de.flkaiser.paanalyzer.dsp.formatX
import de.flkaiser.paanalyzer.settings.LastSweep
import de.flkaiser.paanalyzer.settings.LastSweepStore
import de.flkaiser.paanalyzer.tools.ToolPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.ceil

/** What to step and how: the measurement, the plan (parameter, range, limits) and the measurement's signal. */
data class SteppedSettings(
    val kind: StepKind = StepKind.SWEEP,
    val plan: StepPlan = StepPlan(),
    val sweep: StepSweep = StepSweep(),
) {
    /** Loudest level the measurement can play (a multitone's peaks lie above its RMS level). */
    val maxLevelDbfs: Double get() = 0.0

    fun validate(): List<String> = plan.validate(kind, maxLevelDbfs) + if (kind == StepKind.SWEEP) sweep.validate() else emptyList()
}

/** The curves of one step, as the charts draw them. */
class StepCurves(
    val number: Int,
    /** "-12 dBFS", "45 s". */
    val label: String,
    val frequencies: DoubleArray,
    /** Response relative to the drive, dB. */
    val responseDb: DoubleArray,
    /** Distortion relative to the response (THD of the sweep), dB. */
    val distortionDb: DoubleArray,
)

data class SteppedUiState(
    val settings: SteppedSettings = SteppedSettings(),
    val running: Boolean = false,
    /** Level of the step being played, null when idle or pausing. */
    val currentLevel: Double? = null,
    val stepProgress: Double = 0.0,
    /** Seconds left of the pause before the next run (repeat). */
    val pauseLeftSec: Int? = null,
    val summary: StepSummary? = null,
    val curves: List<StepCurves> = emptyList(),
    /** The series was stopped with the Stop button. */
    val stoppedByHand: Boolean = false,
    val error: String? = null,
    /** True when the sound level meter was calibrated, so the output level is in real dB SPL. */
    val splCalibrated: Boolean = false,
)

interface SteppedActions {
    fun start()
    fun stop()
    fun updateSettings(settings: SteppedSettings)
}

/**
 * Stepped measurement: runs a measurement again and again at rising levels (or repeatedly at one
 * level) and stops as soon as a limit is reached, before the next step is played. Contains the
 * former maximum level test: a sweep stepped in level with compression and THD limits.
 */
class SteppedViewModel(application: Application) : AndroidViewModel(application), SteppedActions {
    private val engine = AudioEngine(application)
    private val prefs = ToolPrefs(application)
    private val calibrationStore = CalibrationStore(application)
    private val lastSweep = LastSweepStore.get(application)
    private val _state = MutableStateFlow(SteppedUiState(settings = load(), splCalibrated = prefs.bool("spl.calibrated", false)))
    val state: StateFlow<SteppedUiState> = _state.asStateFlow()
    private var job: Job? = null

    /** Output, channel, input and sample rate from the global settings. */
    var audio = AudioSetup()

    /** Full results of the last series' steps (sweeps), kept for saving. */
    var sweepResults: List<MeasurementResult> = emptyList()
        private set

    private fun load(): SteppedSettings {
        val d = SteppedSettings()
        // The former max level test's values are the defaults, so nobody loses their settings.
        fun legacy(key: String, old: String, default: Double) = prefs.double(key, prefs.double(old, default))
        val plan = d.plan.copy(
            parameter = StepParameter.entries.firstOrNull { it.name == prefs.string("steps.parameter", "") } ?: d.plan.parameter,
            startDbfs = legacy("steps.start", "max.start", d.plan.startDbfs),
            stopDbfs = legacy("steps.stop", "max.stop", d.plan.stopDbfs),
            stepDb = legacy("steps.step", "max.step", d.plan.stepDb),
            fineSteps = prefs.bool("steps.fine", d.plan.fineSteps),
            repeatLevelDbfs = prefs.double("steps.repeatLevel", d.plan.repeatLevelDbfs),
            repeats = prefs.int("steps.repeats", d.plan.repeats),
            pauseSec = prefs.double("steps.pause", d.plan.pauseSec),
            limits = d.plan.limits.map { l ->
                l.copy(threshold = prefs.double("steps.limit.${l.metric.name}", l.threshold), enabled = prefs.bool("steps.limit.${l.metric.name}.on", l.enabled))
            },
        )
        val sweep = StepSweep(
            startHz = legacy("steps.startHz", "max.startHz", d.sweep.startHz),
            endHz = legacy("steps.endHz", "max.endHz", d.sweep.endHz),
            sweepSec = legacy("steps.sweep", "max.sweep", d.sweep.sweepSec),
        )
        val kind = StepKind.entries.firstOrNull { it.name == prefs.string("steps.kind", "") && it in KINDS } ?: d.kind
        val loaded = SteppedSettings(kind, plan, sweep)
        return if (loaded.validate().isEmpty()) loaded else d
    }

    override fun updateSettings(settings: SteppedSettings) {
        if (settings.validate().isNotEmpty() || settings.kind !in KINDS) return
        val p = settings.plan
        prefs.edit {
            put("steps.kind", settings.kind.name)
            put("steps.parameter", p.parameter.name)
            put("steps.start", p.startDbfs)
            put("steps.stop", p.stopDbfs)
            put("steps.step", p.stepDb)
            put("steps.fine", p.fineSteps)
            put("steps.repeatLevel", p.repeatLevelDbfs)
            put("steps.repeats", p.repeats)
            put("steps.pause", p.pauseSec)
            for (l in p.limits) {
                put("steps.limit.${l.metric.name}", l.threshold)
                put("steps.limit.${l.metric.name}.on", l.enabled)
            }
            put("steps.startHz", settings.sweep.startHz)
            put("steps.endHz", settings.sweep.endHz)
            put("steps.sweep", settings.sweep.sweepSec)
        }
        _state.update { it.copy(settings = settings) }
    }

    override fun start() {
        if (job?.isActive == true) return
        val settings = _state.value.settings
        settings.validate().firstOrNull()?.let { e -> _state.update { it.copy(error = e) }; return }
        val audio = audio
        val splOffset = prefs.double("spl.offset", LevelCalibration.DEFAULT_OFFSET_DB)
        val calibration = calibrationStore.load()
        if (settings.kind == StepKind.SWEEP) lastSweep.record(LastSweep.of(TOOL, settings.sweep.sweepFor(settings.plan.plannedLevels.last())))
        sweepResults = emptyList()
        job = viewModelScope.launch {
            _state.update {
                it.copy(running = true, summary = null, curves = emptyList(), stoppedByHand = false, error = null, splCalibrated = prefs.bool("spl.calibrated", false))
            }
            val series = StepSeries(settings.plan, settings.kind)
            val results = ArrayList<MeasurementResult>()
            val started = SystemClock.elapsedRealtime()
            try {
                while (true) {
                    // Decided after the last step was evaluated: once a limit is reached there is no next step.
                    val level = series.nextLevel() ?: break
                    if (series.points.isNotEmpty() && settings.plan.parameter == StepParameter.REPEAT) pause(settings.plan.pauseSec)
                    _state.update { it.copy(currentLevel = level, stepProgress = 0.0, pauseLeftSec = null) }
                    val timeSec = (SystemClock.elapsedRealtime() - started) / 1000.0
                    val (observation, curves) = when (settings.kind) {
                        StepKind.SWEEP -> {
                            val result = measureSweep(settings.sweep, level, audio, calibration)
                            results += result
                            SweepSteps.observe(result, timeSec, splOffset) to result
                        }
                        StepKind.MULTITONE -> error("Multitone stepping is not available yet.")
                    }
                    val point = series.add(observation)
                    sweepResults = results.toList()
                    val stepCurves = StepCurves(point.number, formatX(point.x, settings.plan.parameter), curves.frequencies, curves.fundamentalDb, curves.thdDb)
                    _state.update { it.copy(summary = series.summary(), curves = it.curves + stepCurves) }
                }
            } catch (e: CancellationException) {
                _state.update { it.copy(stoppedByHand = true) }
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
            } finally {
                _state.update {
                    it.copy(running = false, currentLevel = null, pauseLeftSec = null, summary = if (series.points.isEmpty()) null else series.summary())
                }
            }
        }
    }

    /** Silence between repeated runs, counted down on screen. */
    private suspend fun pause(seconds: Double) {
        var left = seconds
        while (left > 0) {
            _state.update { it.copy(currentLevel = null, pauseLeftSec = ceil(left).toInt()) }
            val chunk = minOf(left, 0.5)
            delay((chunk * 1000).toLong())
            left -= chunk
        }
    }

    private suspend fun measureSweep(sweep: StepSweep, level: Double, audio: AudioSetup, calibration: MicCalibration?): MeasurementResult {
        val s = sweep.sweepFor(level, SweepSettings(sampleRate = audio.sampleRate, preSilenceSec = 0.3, postSilenceSec = 0.8))
        val plan = PlaybackPlan(s)
        val signal = withContext(Dispatchers.Default) { plan.render() }
        val recording = engine.playAndRecord(signal, s.sampleRate, plan.recordSamples, audio.channel, audio.output, audio.input, audio.micSource) { p ->
            _state.update { it.copy(stepProgress = 0.9 * p) }
        }
        return withContext(Dispatchers.Default) {
            val result = MeasurementAnalyzer(s).analyze(recording)
            calibration?.apply(result) ?: result
        }
    }

    override fun stop() {
        job?.cancel()
    }

    companion object {
        const val TOOL = "Stepped measurement"

        /** Measurements this version can step. */
        val KINDS = listOf(StepKind.SWEEP)
    }
}

/** Short text for what ended the series. */
fun stopText(state: SteppedUiState): String? {
    val s = state.summary ?: return null
    val stop = s.stop
    return when {
        stop != null -> stop.describe(s.parameter)
        state.stoppedByHand -> "Stopped by hand after ${s.points.size} steps"
        state.running -> null
        s.complete -> "All ${s.points.size} steps measured, no limit reached"
        else -> null
    }
}

/** Limits that apply to [kind], in the order of its metrics. */
fun StepPlan.limitsFor(kind: StepKind): List<StepLimit> = kind.metrics.mapNotNull { m -> limits.firstOrNull { it.metric == m } }

/** Metrics with an enabled limit, for texts like "stops at 3 dB compression or 10 % THD". */
fun StepPlan.activeLimits(kind: StepKind): List<StepLimit> = limitsFor(kind).filter { it.enabled }

/** The metric of a kind that measures distortion (THD for the sweep). */
val StepKind.distortion: StepMetric get() = if (this == StepKind.MULTITONE) StepMetric.MULTITONE_DISTORTION else StepMetric.THD
