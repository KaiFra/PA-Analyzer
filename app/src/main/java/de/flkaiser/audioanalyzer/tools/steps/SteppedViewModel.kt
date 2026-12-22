package de.flkaiser.audioanalyzer.tools.steps

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.flkaiser.audioanalyzer.audio.AudioEngine
import de.flkaiser.audioanalyzer.audio.AudioSetup
import de.flkaiser.audioanalyzer.data.CalibrationStore
import de.flkaiser.audioanalyzer.data.SaveTarget
import de.flkaiser.audioanalyzer.data.saveToolRecord
import de.flkaiser.audioanalyzer.dsp.LevelCalibration
import de.flkaiser.audioanalyzer.dsp.MeasurementAnalyzer
import de.flkaiser.audioanalyzer.dsp.MeasurementResult
import de.flkaiser.audioanalyzer.dsp.MicCalibration
import de.flkaiser.audioanalyzer.dsp.MultitoneResult
import de.flkaiser.audioanalyzer.dsp.MultitoneSettings
import de.flkaiser.audioanalyzer.dsp.MultitoneSteps
import de.flkaiser.audioanalyzer.dsp.PlaybackPlan
import de.flkaiser.audioanalyzer.dsp.RecordText
import de.flkaiser.audioanalyzer.dsp.SetupEntry
import de.flkaiser.audioanalyzer.dsp.StepData
import de.flkaiser.audioanalyzer.dsp.SteppedRecords
import de.flkaiser.audioanalyzer.dsp.StepKind
import de.flkaiser.audioanalyzer.dsp.StepLimit
import de.flkaiser.audioanalyzer.dsp.StepMetric
import de.flkaiser.audioanalyzer.dsp.StepParameter
import de.flkaiser.audioanalyzer.dsp.StepPlan
import de.flkaiser.audioanalyzer.dsp.StepSeries
import de.flkaiser.audioanalyzer.dsp.StepSummary
import de.flkaiser.audioanalyzer.dsp.StepSweep
import de.flkaiser.audioanalyzer.dsp.SweepSettings
import de.flkaiser.audioanalyzer.dsp.SweepSteps
import de.flkaiser.audioanalyzer.dsp.formatX
import de.flkaiser.audioanalyzer.settings.LastSweep
import de.flkaiser.audioanalyzer.settings.LastSweepStore
import de.flkaiser.audioanalyzer.tools.ToolPrefs
import de.flkaiser.audioanalyzer.tools.multitone.MultitoneRunner
import de.flkaiser.audioanalyzer.tools.multitone.MultitoneStage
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

/**
 * What to step and how: the measurement, the plan (parameter, range, limits) and the measurement's
 * signal. The multitone's signal (range, tones, crest factor, period, averages) is the one set in
 * the multitone tool; only its level is stepped.
 */
data class SteppedSettings(
    val kind: StepKind = StepKind.SWEEP,
    val plan: StepPlan = StepPlan(),
    val sweep: StepSweep = StepSweep(),
    val multitone: MultitoneSettings = MultitoneSettings(),
) {
    /** Loudest level the measurement can play: a multitone's level is its RMS, its peaks lie a crest factor higher. */
    val maxLevelDbfs: Double get() = if (kind == StepKind.MULTITONE) -multitone.crestFactorDb else 0.0

    fun validate(): List<String> = plan.validate(kind, maxLevelDbfs) + if (kind == StepKind.SWEEP) sweep.validate() else emptyList()

    /** The same settings with the levels moved into what [kind] can play (after switching the measurement). */
    fun clamped(): SteppedSettings {
        val max = maxLevelDbfs
        val stop = minOf(plan.stopDbfs, max)
        val start = minOf(plan.startDbfs, stop - plan.stepDb).coerceAtLeast(SweepSettings.MIN_LEVEL_DBFS)
        return copy(plan = plan.copy(startDbfs = start, stopDbfs = stop, repeatLevelDbfs = minOf(plan.repeatLevelDbfs, max)))
    }
}

/** The curves of one step, as the charts draw them. */
class StepCurves(
    val number: Int,
    /** "-12 dBFS", "45 s". */
    val label: String,
    val frequencies: DoubleArray,
    /** Response relative to the drive, dB. */
    val responseDb: DoubleArray,
    /** Distortion relative to the response (THD of the sweep, distortion between the tones of a multitone), dB. */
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

    /** Saves the series into the open database ([target] object). */
    fun save(name: String, target: SaveTarget)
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

    private val multitoneRunner = MultitoneRunner(engine)

    /** Full results of the last series' steps, kept for saving: sweeps or multitones. */
    var sweepResults: List<MeasurementResult> = emptyList()
        private set
    var multitoneResults: List<MultitoneResult> = emptyList()
        private set

    /** The multitone tool's signal settings (its own keys in the shared tool preferences). */
    private fun multitoneSettings(): MultitoneSettings {
        val d = MultitoneSettings()
        return d.copy(
            startHz = prefs.double("mt.start", d.startHz),
            endHz = prefs.double("mt.end", d.endHz),
            tonesPerOctave = prefs.int("mt.tones", d.tonesPerOctave),
            crestFactorDb = prefs.double("mt.crest", d.crestFactorDb),
            periodSec = prefs.double("mt.period", d.periodSec),
            averages = prefs.int("mt.averages", d.averages),
        ).takeIf { it.validate().isEmpty() } ?: d
    }

    /** The series shown, as it was measured, for saving. */
    private class Run(val settings: SteppedSettings, val startedAtMillis: Long, val sampleRate: Int, val calibration: String?, val splCalibrated: Boolean)

    private var run: Run? = null

    override fun save(name: String, target: SaveTarget) {
        val r = run ?: return
        val s = _state.value
        val summary = s.summary ?: return
        if (s.running || summary.points.isEmpty()) return
        val steps = when (r.settings.kind) {
            StepKind.SWEEP -> sweepResults.mapIndexed { i, m -> StepData.sweep(m, "$name, step ${i + 1}", r.startedAtMillis) }
            StepKind.MULTITONE -> multitoneResults.mapIndexed { i, m -> StepData.multitone(m, "$name, step ${i + 1}", r.startedAtMillis) }
        }
        val signal = when (r.settings.kind) {
            StepKind.SWEEP -> r.settings.sweep.let { "Sweep ${RecordText.hz(it.startHz)}-${RecordText.hz(it.endHz)}, ${RecordText.seconds(it.sweepSec)}" }
            StepKind.MULTITONE -> r.settings.multitone.let {
                "Multitone ${RecordText.hz(it.startHz)}-${RecordText.hz(it.endHz)}, ${it.tonesPerOctave} tones per octave, crest factor ${RecordText.num(it.crestFactorDb, 0)} dB, ${it.averages} averages"
            }
        }
        val setup = listOf(
            SetupEntry("Measurement", signal),
            SetupEntry("Sample rate", "${r.sampleRate} Hz"),
            SetupEntry("Microphone calibration", r.calibration ?: "none"),
            SetupEntry("Output level", if (r.splCalibrated) "sound level meter calibration" else "estimate (sound level meter not calibrated)"),
        )
        val record = SteppedRecords.from(summary, r.settings.plan, r.settings.kind, steps, name, r.startedAtMillis, setup, s.stoppedByHand)
        viewModelScope.launch { saveToolRecord(getApplication(), record, target) }
    }

    /** Takes over changes made in the multitone tool; called when the tool or its settings open. */
    fun refreshMultitone() {
        val m = multitoneSettings()
        if (m == _state.value.settings.multitone) return
        _state.update { it.copy(settings = it.settings.copy(multitone = m).clamped()) }
    }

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
        val loaded = SteppedSettings(kind, plan, sweep, multitoneSettings()).clamped()
        return if (loaded.validate().isEmpty()) loaded else d.copy(multitone = loaded.multitone)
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
        refreshMultitone()
        val settings = _state.value.settings
        settings.validate().firstOrNull()?.let { e -> _state.update { it.copy(error = e) }; return }
        val audio = audio
        val splOffset = prefs.double("spl.offset", LevelCalibration.DEFAULT_OFFSET_DB)
        val calibration = calibrationStore.load()
        if (settings.kind == StepKind.SWEEP) lastSweep.record(LastSweep.of(TOOL, settings.sweep.sweepFor(settings.plan.plannedLevels.last())))
        sweepResults = emptyList()
        multitoneResults = emptyList()
        run = Run(settings, System.currentTimeMillis(), audio.sampleRate, calibration?.name, prefs.bool("spl.calibrated", false))
        job = viewModelScope.launch {
            _state.update {
                it.copy(running = true, summary = null, curves = emptyList(), stoppedByHand = false, error = null, splCalibrated = prefs.bool("spl.calibrated", false))
            }
            val series = StepSeries(settings.plan, settings.kind)
            val sweeps = ArrayList<MeasurementResult>()
            val multitones = ArrayList<MultitoneResult>()
            val started = SystemClock.elapsedRealtime()
            try {
                while (true) {
                    // Decided after the last step was evaluated: once a limit is reached there is no next step.
                    val level = series.nextLevel() ?: break
                    if (series.points.isNotEmpty() && settings.plan.parameter == StepParameter.REPEAT) pause(settings.plan.pauseSec)
                    _state.update { it.copy(currentLevel = level, stepProgress = 0.0, pauseLeftSec = null) }
                    val timeSec = (SystemClock.elapsedRealtime() - started) / 1000.0
                    val label = formatX(if (settings.plan.parameter == StepParameter.LEVEL) level else timeSec, settings.plan.parameter)
                    val (observation, stepCurves) = when (settings.kind) {
                        StepKind.SWEEP -> {
                            val result = measureSweep(settings.sweep, level, audio, calibration)
                            sweeps += result
                            sweepResults = sweeps.toList()
                            SweepSteps.observe(result, timeSec, splOffset) to
                                StepCurves(sweeps.size, label, result.frequencies, result.fundamentalDb, result.thdDb)
                        }
                        StepKind.MULTITONE -> {
                            val result = measureMultitone(settings.multitone, level, audio, calibration)
                            multitones += result
                            multitoneResults = multitones.toList()
                            MultitoneSteps.observe(result, level, timeSec, splOffset) to
                                StepCurves(multitones.size, label, result.frequencies, result.fundamentalDb, result.relativeDistortionDb)
                        }
                    }
                    series.add(observation)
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

    private suspend fun measureMultitone(multitone: MultitoneSettings, level: Double, audio: AudioSetup, calibration: MicCalibration?): MultitoneResult =
        multitoneRunner.run(multitone.copy(levelDbfs = level), audio, calibration) { stage, p ->
            val progress = when (stage) {
                MultitoneStage.PREPARING -> 0.0
                MultitoneStage.PLAYING -> 0.9 * p
                MultitoneStage.ANALYZING -> 0.9 + 0.1 * p
            }
            _state.update { it.copy(stepProgress = progress) }
        }.result

    override fun stop() {
        job?.cancel()
    }

    companion object {
        const val TOOL = "Stepped measurement"

        /** Measurements this version can step. */
        val KINDS = listOf(StepKind.SWEEP, StepKind.MULTITONE)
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
