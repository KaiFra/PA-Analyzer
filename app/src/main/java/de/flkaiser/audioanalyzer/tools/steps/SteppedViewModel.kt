package de.flkaiser.audioanalyzer.tools.steps

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.flkaiser.audioanalyzer.audio.AudioEngine
import de.flkaiser.audioanalyzer.audio.AudioSetup
import de.flkaiser.audioanalyzer.audio.OutputChannel
import de.flkaiser.audioanalyzer.audio.SilentMicrophoneException
import de.flkaiser.audioanalyzer.data.CalibrationStore
import de.flkaiser.audioanalyzer.data.SaveTarget
import de.flkaiser.audioanalyzer.data.saveToolRecord
import de.flkaiser.audioanalyzer.dsp.DistortionUnit
import de.flkaiser.audioanalyzer.dsp.LevelCalibration
import de.flkaiser.audioanalyzer.dsp.MeasurementAnalyzer
import de.flkaiser.audioanalyzer.dsp.MeasurementException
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
import de.flkaiser.audioanalyzer.dsp.StepObservation
import de.flkaiser.audioanalyzer.dsp.StepParameter
import de.flkaiser.audioanalyzer.dsp.StepPlan
import de.flkaiser.audioanalyzer.dsp.StepSeries
import de.flkaiser.audioanalyzer.dsp.StepSummary
import de.flkaiser.audioanalyzer.dsp.StepSweep
import de.flkaiser.audioanalyzer.dsp.StepTries
import de.flkaiser.audioanalyzer.dsp.SweepProblem
import de.flkaiser.audioanalyzer.dsp.SweepSettings
import de.flkaiser.audioanalyzer.dsp.SweepSteps
import de.flkaiser.audioanalyzer.dsp.formatX
import de.flkaiser.audioanalyzer.settings.LastSweep
import de.flkaiser.audioanalyzer.settings.LastSweepStore
import de.flkaiser.audioanalyzer.tools.ToolPrefs
import de.flkaiser.audioanalyzer.tools.spl.LevelCalibrations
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
 * signal. The multitone's signal (range, tones, crest factor, period, averages) is set here, like the
 * sweep's; only its level is stepped.
 */
data class SteppedSettings(
    val kind: StepKind = StepKind.SWEEP,
    val plan: StepPlan = StepPlan(),
    val sweep: StepSweep = StepSweep(),
    val multitone: MultitoneSettings = MultitoneSettings(),
) {
    /** Loudest level the measurement can play: a multitone's level is its RMS, its peaks lie a crest factor higher. */
    val maxLevelDbfs: Double get() = if (kind == StepKind.MULTITONE) -multitone.crestFactorDb else 0.0

    fun validate(): List<String> = plan.validate(kind, maxLevelDbfs) + when (kind) {
        StepKind.SWEEP -> sweep.validate()
        StepKind.MULTITONE -> multitone.validate()
    }

    /** The same settings with the levels moved into what [kind] can play (after switching the measurement). */
    fun clamped(): SteppedSettings {
        val max = maxLevelDbfs
        val stop = minOf(plan.stopDbfs, max)
        val start = minOf(plan.startDbfs, stop - plan.stepDb).coerceAtLeast(SweepSettings.MIN_LEVEL_DBFS)
        return copy(plan = plan.copy(startDbfs = start, stopDbfs = stop, repeatLevelDbfs = minOf(plan.repeatLevelDbfs, max)))
    }

    /** True if a series measured with [other] can go on with these settings: same measurement and signal, see also [StepPlan.canContinue]. */
    fun canContinue(other: SteppedSettings): Boolean = kind == other.kind && plan.canContinue(other.plan) && when (kind) {
        StepKind.SWEEP -> sweep == other.sweep
        StepKind.MULTITONE -> multitone.copy(levelDbfs = 0.0) == other.multitone.copy(levelDbfs = 0.0)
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
    /** Rub & buzz (RMS re fundamental, dB) of a sweep over its own frequencies; empty for the multitone. */
    val rubBuzzFrequencies: DoubleArray = DoubleArray(0),
    val rubBuzzDb: DoubleArray = DoubleArray(0),
)

data class SteppedUiState(
    /** What the next series will use. */
    val settings: SteppedSettings = SteppedSettings(),
    /** What the series shown was measured with. */
    val measured: SteppedSettings = settings,
    val running: Boolean = false,
    /** Level of the step being played, null when idle or pausing. */
    val currentLevel: Double? = null,
    /** Number of the step being measured (1 for the first). */
    val currentStep: Int = 0,
    /** Try of the current step: a failed step is measured again up to [SteppedViewModel.ATTEMPTS] times. */
    val attempt: Int = 1,
    val stepProgress: Double = 0.0,
    /** Seconds left of the pause before the next run (repeat). */
    val pauseLeftSec: Int? = null,
    val summary: StepSummary? = null,
    val curves: List<StepCurves> = emptyList(),
    /** Why the series broke off before its end (Stop, the tool left, a step that failed), null if it didn't. */
    val interrupted: String? = null,
    val error: String? = null,
    /** True when the sound level meter was calibrated, so the output level is in real dB SPL. */
    val splCalibrated: Boolean = false,
    /** Level the series would go on with (Continue), null when it is complete, stopped by a limit or can't go on. */
    val continueLevel: Double? = null,
    /** Why the series can't go on although steps are missing (the measurement was changed). */
    val continueBlocked: String? = null,
    /** Single steps can be measured again. */
    val canRemeasure: Boolean = false,
)

interface SteppedActions {
    /** Starts a new series. */
    fun start()
    fun stop()

    /** Goes on with the series after an error or Stop, from the next step on. */
    fun resume()

    /** Measures step [number] (from 1) again and puts it in place of the old one. */
    fun remeasure(number: Int)
    fun updateSettings(settings: SteppedSettings)

    /** Saves the series into the open database ([target] object). */
    fun save(name: String, target: SaveTarget)
}

/**
 * Stepped measurement: runs a measurement again and again at rising levels (or repeatedly at one
 * level) and stops as soon as a limit is reached, before the next step is played. Contains the
 * former maximum level test: a sweep stepped in level with compression and THD limits.
 *
 * A step that fails (dropout, noise burst) is measured again up to [ATTEMPTS] times before the
 * series pauses; [resume] then goes on from there, keeping the steps measured. Any step can be
 * measured again with [remeasure]. A step that was recognisably disturbed is measured again too,
 * before its results can stop the series ([StepTries]).
 */
class SteppedViewModel(application: Application) : AndroidViewModel(application), SteppedActions {
    private val engine = AudioEngine(application)
    private val prefs = ToolPrefs(application)
    private val calibrationStore = CalibrationStore(application)
    private val levelCalibrations = LevelCalibrations(prefs)
    private val lastSweep = LastSweepStore.get(application)
    private val _state = MutableStateFlow(SteppedUiState(settings = load()))
    val state: StateFlow<SteppedUiState> = _state.asStateFlow()
    private var job: Job? = null

    /** A series or step is being measured, or its end is still being cleaned up. */
    private val busy: Boolean get() = job?.isCompleted == false

    /** Why the running series is cancelled. */
    private var cancelledBy: String? = null

    /** Output, channel, input and sample rate from the global settings. */
    var audio = AudioSetup()
        set(value) {
            if (value == field) return
            field = value
            publish() // whether the series can go on depends on the microphone
        }

    /** Unit of distortion values in texts that are saved (stop reason, limits); set from the global settings. */
    var distortionUnit = DistortionUnit.DB

    private val multitoneRunner = MultitoneRunner(engine)

    /** The series shown and what was measured for it, step by step, for continuing and saving. */
    private class Run(
        var settings: SteppedSettings,
        val startedAtMillis: Long,
        var startedElapsed: Long,
        val sampleRate: Int,
        /** Output and channel: another speaker must not get its first signal at the level this one had reached. */
        val output: String?,
        val channel: OutputChannel,
        /** The microphone's calibration file: one for all steps, or their differences would read as compression. */
        val calibration: MicCalibration?,
        /** The microphone ([AudioSetup.microphoneKey]) and its sound level calibration, the same for every step. */
        val microphone: String,
        var level: LevelCalibration,
        var series: StepSeries,
        val sweeps: MutableList<MeasurementResult> = ArrayList(),
        val multitones: MutableList<MultitoneResult> = ArrayList(),
        val curves: MutableList<StepCurves> = ArrayList(),
        /** The series has begun again because its first step was incomplete; this happens only once. */
        var begunAgain: Boolean = false,
    ) {
        /** Forgets the steps measured, to begin with the first one again. */
        fun beginAgain(nowElapsed: Long) {
            startedElapsed = nowElapsed
            series = StepSeries(settings.plan, settings.kind)
            sweeps.clear()
            multitones.clear()
            curves.clear()
            begunAgain = true
        }
    }

    private var run: Run? = null

    /** The multitone tool's signal settings: where the stepped multitone starts from until it is set here. */
    private fun multitoneToolSettings(): MultitoneSettings {
        val d = MultitoneSettings()
        return d.copy(
            startHz = prefs.double("mt.start", d.startHz),
            endHz = prefs.double("mt.end", d.endHz),
            tonesPerOctave = prefs.int("mt.tones", d.tonesPerOctave),
            crestFactorDb = prefs.double("mt.crest", d.crestFactorDb),
            periodSec = prefs.double("mt.period", d.periodSec),
            averages = prefs.int("mt.averages", d.averages),
        ).let { it.copy(levelDbfs = minOf(d.levelDbfs, -it.crestFactorDb)) }.takeIf { it.validate().isEmpty() } ?: d
    }

    private fun loadMultitone(): MultitoneSettings {
        val tool = multitoneToolSettings()
        return tool.copy(
            startHz = prefs.double("steps.mt.start", tool.startHz),
            endHz = prefs.double("steps.mt.end", tool.endHz),
            tonesPerOctave = prefs.int("steps.mt.tones", tool.tonesPerOctave),
            crestFactorDb = prefs.double("steps.mt.crest", tool.crestFactorDb),
            periodSec = prefs.double("steps.mt.period", tool.periodSec),
            averages = prefs.int("steps.mt.averages", tool.averages),
        ).let { it.copy(levelDbfs = minOf(tool.levelDbfs, -it.crestFactorDb)) }.takeIf { it.validate().isEmpty() } ?: tool
    }

    override fun save(name: String, target: SaveTarget) {
        val r = run ?: return
        val s = _state.value
        val summary = s.summary ?: return
        if (s.running || summary.points.isEmpty()) return
        val steps = when (r.settings.kind) {
            StepKind.SWEEP -> r.sweeps.mapIndexed { i, m -> StepData.sweep(m, "$name, step ${i + 1}", r.startedAtMillis) }
            StepKind.MULTITONE -> r.multitones.mapIndexed { i, m -> StepData.multitone(m, "$name, step ${i + 1}", r.startedAtMillis) }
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
            SetupEntry("Microphone calibration", r.calibration?.name ?: "none"),
            SetupEntry("Output level", if (r.level.calibrated) "sound level meter calibration" else "estimate (sound level meter not calibrated)"),
        )
        val record = SteppedRecords.from(summary, r.settings.plan, r.settings.kind, steps, name, r.startedAtMillis, setup, s.interrupted, distortionUnit)
        viewModelScope.launch { saveToolRecord(getApplication(), record, target) }
    }

    private fun load(): SteppedSettings {
        val d = SteppedSettings()
        // The former max level test's values are the defaults, so nobody loses their settings.
        fun legacy(key: String, old: String, default: Double) = prefs.double(key, prefs.double(old, default))
        val stored = prefs.string("steps.limits", "")
        val limits = if (prefs.has("steps.limits")) StepLimit.decode(stored) else legacyLimits()
        val plan = d.plan.copy(
            parameter = StepParameter.entries.firstOrNull { it.name == prefs.string("steps.parameter", "") } ?: d.plan.parameter,
            startDbfs = legacy("steps.start", "max.start", d.plan.startDbfs),
            stopDbfs = legacy("steps.stop", "max.stop", d.plan.stopDbfs),
            stepDb = legacy("steps.step", "max.step", d.plan.stepDb),
            fineSteps = prefs.bool("steps.fine", d.plan.fineSteps),
            repeatLevelDbfs = prefs.double("steps.repeatLevel", d.plan.repeatLevelDbfs),
            repeats = prefs.int("steps.repeats", d.plan.repeats),
            pauseSec = prefs.double("steps.pause", d.plan.pauseSec),
            limits = limits,
        )
        val sweep = StepSweep(
            startHz = legacy("steps.startHz", "max.startHz", d.sweep.startHz),
            endHz = legacy("steps.endHz", "max.endHz", d.sweep.endHz),
            sweepSec = legacy("steps.sweep", "max.sweep", d.sweep.sweepSec),
        )
        val kind = StepKind.entries.firstOrNull { it.name == prefs.string("steps.kind", "") && it in KINDS } ?: d.kind
        val loaded = SteppedSettings(kind, plan, sweep, loadMultitone()).clamped()
        return if (loaded.validate().isEmpty()) loaded else d.copy(multitone = loaded.multitone)
    }

    /** Limits as the first version stored them: one switch and threshold per metric. */
    private fun legacyLimits(): List<StepLimit> {
        val old = listOf(
            StepLimit(StepMetric.COMPRESSION, 3.0), StepLimit(StepMetric.THD, 10.0), StepLimit(StepMetric.THD_MAX, 30.0, enabled = false),
            StepLimit(StepMetric.MULTITONE_DISTORTION, 10.0), StepLimit(StepMetric.OUTPUT_LEVEL, 110.0, enabled = false),
        )
        return old.map { l -> l.copy(threshold = prefs.double("steps.limit.${l.metric.name}", l.threshold), enabled = prefs.bool("steps.limit.${l.metric.name}.on", l.enabled)) }
            .filter { it.enabled }
    }

    override fun updateSettings(settings: SteppedSettings) {
        // A running series keeps to its settings; the page says so and is locked.
        if (busy || settings.validate().isNotEmpty() || settings.kind !in KINDS) return
        val p = settings.plan
        val m = settings.multitone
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
            put("steps.limits", StepLimit.encode(p.limits))
            put("steps.startHz", settings.sweep.startHz)
            put("steps.endHz", settings.sweep.endHz)
            put("steps.sweep", settings.sweep.sweepSec)
            put("steps.mt.start", m.startHz)
            put("steps.mt.end", m.endHz)
            put("steps.mt.tones", m.tonesPerOctave)
            put("steps.mt.crest", m.crestFactorDb)
            put("steps.mt.period", m.periodSec)
            put("steps.mt.averages", m.averages)
        }
        // A series on screen is evaluated with the new limits, so it can go on with them. It takes over the
        // rest only when it does go on: until then these settings are those of the next series.
        val r = run
        if (r != null && settings.canContinue(r.settings)) r.replan(r.settings.plan.copy(limits = p.limits))
        _state.update { it.copy(settings = settings) }
        publish()
    }

    private fun Run.replan(plan: StepPlan) {
        if (plan == settings.plan) return
        settings = settings.copy(plan = plan)
        series = series.withPlan(plan)
    }

    /** Shows the series as it stands: summary, curves and whether it can go on. */
    private fun publish(running: Boolean = _state.value.running) {
        val r = run
        _state.update { s ->
            if (r == null) return@update s
            val plan = r.settings.plan.let { if (s.settings.canContinue(r.settings)) it.continuedAs(s.settings.plan) else it }
            val next = r.series.withPlan(plan).nextLevel()
            val blocked = changedSince(r)?.let { "The $it was changed since this series. Start a new series." }
                ?: if (s.settings.canContinue(r.settings)) null else "The measurement was changed since this series. Start a new series to use it."
            val canGoOn = !running && next != null && r.series.points.isNotEmpty()
            s.copy(
                measured = r.settings,
                canRemeasure = !running && r.settings.plan.parameter == StepParameter.LEVEL && changedSince(r) == null,
                summary = if (r.series.points.isEmpty()) null else r.series.summary(),
                curves = r.curves.toList(),
                continueLevel = if (canGoOn && blocked == null) next else null,
                continueBlocked = if (canGoOn) blocked else null,
            )
        }
    }

    override fun start() {
        if (busy) return
        val settings = _state.value.settings
        settings.validate().firstOrNull()?.let { e -> _state.update { it.copy(error = e) }; return }
        if (settings.kind == StepKind.SWEEP) lastSweep.record(LastSweep.of(TOOL, settings.sweep.sweepFor(settings.plan.plannedLevels.last())))
        run = Run(
            settings, System.currentTimeMillis(), SystemClock.elapsedRealtime(), audio.sampleRate, audio.output?.key, audio.channel, calibrationStore.load(),
            microphone(), levelCalibrations[microphone()], StepSeries(settings.plan, settings.kind),
        )
        _state.update { it.copy(measured = settings, summary = null, curves = emptyList(), error = null) }
        launchSeries()
    }

    private fun microphone() = audio.microphoneKey(engine.supportsUnprocessed)

    /** What was changed since [r] was measured, so that a step measured now would not compare; null if nothing. */
    private fun changedSince(r: Run): String? = when {
        audio.sampleRate != r.sampleRate -> "sample rate"
        audio.output?.key != r.output -> "output"
        audio.channel != r.channel -> "output channel"
        microphone() != r.microphone -> "microphone"
        else -> null
    }

    private fun sameRecording(r: Run): Boolean {
        val changed = changedSince(r) ?: return true
        _state.update { it.copy(error = "The $changed was changed since this series. Start a new series.") }
        return false
    }

    /**
     * Takes over a sound level calibration changed since the series was measured. The steps so far are
     * corrected too, because their microphone had the same sensitivity.
     */
    fun refreshCalibration() {
        val r = run ?: return
        if (busy) return
        val now = levelCalibrations[r.microphone]
        if (now == r.level) return
        r.series = r.series.withOutputShift(now.offsetDb - r.level.offsetDb)
        r.level = now
        _state.update { it.copy(splCalibrated = now.calibrated) }
        publish()
    }

    override fun resume() {
        if (busy) return
        val r = run ?: return
        refreshCalibration()
        val settings = _state.value.settings
        if (!settings.canContinue(r.settings)) return
        if (!sameRecording(r)) return
        r.replan(r.settings.plan.continuedAs(settings.plan))
        if (r.series.nextLevel() != null) launchSeries() else publish()
    }

    /** Measures the steps from the next one on until the series is complete or stopped. */
    private fun launchSeries() {
        val r = run ?: return
        val settings = r.settings
        val audio = audio
        job = viewModelScope.launch {
            _state.update { it.copy(running = true, error = null, interrupted = null, splCalibrated = r.level.calibrated) }
            publish(running = true)
            try {
                while (true) {
                    // Decided after the last step was evaluated: once a limit is reached there is no next step.
                    val level = r.series.nextLevel() ?: break
                    if (r.series.points.isNotEmpty() && settings.plan.parameter == StepParameter.REPEAT) pause(settings.plan.pauseSec)
                    val number = r.series.points.size + 1
                    val step = measureStep(r, number, level, audio)
                    r.series.add(step.observation)
                    r.keep(number, step)
                    if (!r.begunAgain && !r.series.finished && r.series.firstStepDroppedOut()) r.beginAgain(SystemClock.elapsedRealtime())
                    publish(running = true)
                }
            } catch (e: CancellationException) {
                _state.update { it.copy(interrupted = cancelledBy) }
                throw e
            } catch (e: StepFailed) {
                _state.update { it.copy(error = e.message, interrupted = e.message) }
            } finally {
                _state.update { it.copy(running = false, currentLevel = null, pauseLeftSec = null, attempt = 1) }
                publish(running = false)
            }
        }
    }

    override fun remeasure(number: Int) {
        if (busy) return
        val r = run ?: return
        val point = r.series.points.getOrNull(number - 1) ?: return
        if (r.settings.plan.parameter != StepParameter.LEVEL) return
        val audio = audio
        if (!sameRecording(r)) return
        job = viewModelScope.launch {
            _state.update { it.copy(running = true, error = null) }
            publish(running = true)
            try {
                val step = measureStep(r, number, point.levelDbfs, audio)
                r.series.replace(number, step.observation)
                r.keep(number, step)
            } catch (e: CancellationException) {
                throw e
            } catch (e: StepFailed) {
                _state.update { it.copy(error = e.message) }
            } finally {
                _state.update { it.copy(running = false, currentLevel = null, attempt = 1) }
                publish(running = false)
            }
        }
    }

    /** One measured step: what the series needs, the curves and the full result. */
    private class Step(val observation: StepObservation, val curves: StepCurves, val sweep: MeasurementResult?, val multitone: MultitoneResult?)

    /** Puts [step] in place [number] (appends a new one). */
    private fun Run.keep(number: Int, step: Step) {
        fun <T> MutableList<T>.put(v: T) = if (number - 1 < size) set(number - 1, v) else add(v)
        step.sweep?.let { sweeps.put(it) }
        step.multitone?.let { multitones.put(it) }
        curves.put(step.curves)
    }

    private class StepFailed(override val message: String) : Exception(message)

    /**
     * Measures one step, and again (up to [ATTEMPTS] times) when it fails or was disturbed: a dropout of
     * the output or a noise burst spoils one recording, rarely the next. If the last try fails altogether,
     * so does the step, even if an earlier one could be measured: an output that gives up (a protection
     * circuit, a lost connection) must not get the next, louder step.
     */
    private suspend fun measureStep(r: Run, number: Int, level: Double, audio: AudioSetup): Step {
        val settings = r.settings
        val tries = StepTries<Step>(r.series, number) { it.observation }
        var last: Exception? = null
        for (attempt in 1..ATTEMPTS) {
            _state.update { it.copy(currentLevel = level, currentStep = number, attempt = attempt, stepProgress = 0.0, pauseLeftSec = null) }
            val timeSec = (SystemClock.elapsedRealtime() - r.startedElapsed) / 1000.0
            val label = formatX(if (settings.plan.parameter == StepParameter.LEVEL) level else timeSec, settings.plan.parameter)
            requireDevices(audio)
            try {
                val step = when (settings.kind) {
                    StepKind.SWEEP -> {
                        val (result, noise) = measureSweep(settings.sweep, level, audio, r.calibration)
                        Step(
                            SweepSteps.observe(result, timeSec, r.level.offsetDb, noise),
                            StepCurves(number, label, result.frequencies, result.fundamentalDb, result.thdDb, result.rubBuzz.frequencies, result.rubBuzz.rmsDb),
                            result, null,
                        )
                    }
                    StepKind.MULTITONE -> {
                        val result = measureMultitone(settings.multitone, level, audio, r.calibration)
                        Step(
                            MultitoneSteps.observe(result, level, timeSec, r.level.offsetDb),
                            StepCurves(number, label, result.frequencies, result.fundamentalDb, result.relativeDistortionDb),
                            null, result,
                        )
                    }
                }
                requireDevices(audio)
                tries.add(step)?.let { return it }
                last = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: StepFailed) {
                throw e
            } catch (e: SilentMicrophoneException) {
                // Every louder step would read the same nothing.
                throw StepFailed(e.message)
            } catch (e: Exception) {
                last = e
            }
            if (attempt < ATTEMPTS) delay(RETRY_PAUSE_MS)
        }
        if (last == null) tries.best?.let { return it }
        val reason = last?.message ?: last?.javaClass?.simpleName ?: "unknown error"
        throw StepFailed("Step $number (${formatX(level, StepParameter.LEVEL)}) failed $ATTEMPTS times: $reason")
    }

    /** Without the chosen device Android would go on with the phone's own, at another level and without a message. */
    private fun requireDevices(audio: AudioSetup) {
        if (audio.input != null && audio.input(engine) == null) throw StepFailed("The microphone was disconnected.")
        if (audio.output != null && !audio.output.isNetwork && engine.outputDevice(audio.output) == null) throw StepFailed("The output was disconnected.")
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

    /** One sweep, and what its background noise alone would read (null if unknown). */
    private suspend fun measureSweep(sweep: StepSweep, level: Double, audio: AudioSetup, calibration: MicCalibration?): Pair<MeasurementResult, MeasurementResult?> {
        val s = sweep.sweepFor(level, SweepSettings(sampleRate = audio.sampleRate, preSilenceSec = 0.3, postSilenceSec = 0.8))
        val plan = PlaybackPlan(s)
        val signal = withContext(Dispatchers.Default) { plan.render() }
        val recording = engine.playAndRecord(signal, s.sampleRate, plan.recordSamples, audio.channel, audio.output, audio.input, audio.micSource) { p ->
            _state.update { it.copy(stepProgress = 0.9 * p) }
        }
        SilentMicrophoneException.check(recording)
        return withContext(Dispatchers.Default) {
            val measured = MeasurementAnalyzer(s).prepare(recording)
            val result = measured.evaluate()
            when (result.problem) {
                SweepProblem.NO_SWEEP -> throw MeasurementException("no sweep in the recording. Is the speaker connected and turned up? In a loud room, start at a higher level.")
                SweepProblem.CUT_OFF -> throw MeasurementException("the sound arrived %.1f s late, so the end of the sweep is missing.".format(result.delayMs / 1000))
                null -> Unit
            }
            fun corrected(r: MeasurementResult) = calibration?.apply(r) ?: r
            corrected(result) to measured.noiseOnly(result)?.let(::corrected)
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

    override fun stop() = cancel("stopped by hand")

    /** The tool or the app was left: stops a running series at once, so it doesn't get louder unseen. */
    fun leave() = cancel("the tool was left")

    private fun cancel(reason: String) {
        if (job?.isActive != true) return
        cancelledBy = reason
        job?.cancel()
    }

    companion object {
        const val TOOL = "Stepped measurement"

        /** Measurements this version can step. */
        val KINDS = listOf(StepKind.SWEEP, StepKind.MULTITONE)

        /** Tries per step before the series pauses with an error. */
        const val ATTEMPTS = 3
        private const val RETRY_PAUSE_MS = 1_500L
    }
}

/** Short text for what ended the series. */
fun stopText(state: SteppedUiState, distortion: DistortionUnit = DistortionUnit.DB): String? {
    val s = state.summary ?: return null
    // While it runs there is no end yet, and an error that ended it is shown on its own.
    if (s.stop == null && (state.running || state.error != null)) return null
    return s.ending(state.interrupted, distortion)
}

/** The metric of a kind that measures distortion (THD for the sweep). */
val StepKind.distortion: StepMetric get() = if (this == StepKind.MULTITONE) StepMetric.MULTITONE_DISTORTION else StepMetric.THD
