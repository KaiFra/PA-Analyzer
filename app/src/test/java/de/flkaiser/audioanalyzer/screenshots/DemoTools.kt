package de.flkaiser.audioanalyzer.screenshots

import de.flkaiser.audioanalyzer.dsp.AlignmentResult
import de.flkaiser.audioanalyzer.dsp.AssessmentBlock
import de.flkaiser.audioanalyzer.dsp.BandLevels
import de.flkaiser.audioanalyzer.dsp.DelayEstimate
import de.flkaiser.audioanalyzer.dsp.EqFilter
import de.flkaiser.audioanalyzer.dsp.FeedbackFinder
import de.flkaiser.audioanalyzer.dsp.FilterType
import de.flkaiser.audioanalyzer.dsp.LevelCalibration
import de.flkaiser.audioanalyzer.dsp.LevelReading
import de.flkaiser.audioanalyzer.dsp.LevelStatus
import de.flkaiser.audioanalyzer.dsp.LogGap
import de.flkaiser.audioanalyzer.dsp.LiveSettings
import de.flkaiser.audioanalyzer.dsp.LiveSpectrum
import de.flkaiser.audioanalyzer.dsp.LiveSpectrumAnalyzer
import de.flkaiser.audioanalyzer.dsp.LogGrid
import de.flkaiser.audioanalyzer.dsp.MeasurementAnalyzer
import de.flkaiser.audioanalyzer.dsp.MultitoneAnalyzer
import de.flkaiser.audioanalyzer.dsp.MultitonePlayback
import de.flkaiser.audioanalyzer.dsp.MultitoneSettings
import de.flkaiser.audioanalyzer.dsp.MultitoneSignal
import de.flkaiser.audioanalyzer.dsp.SincInterpolator
import de.flkaiser.audioanalyzer.dsp.OctaveBands
import de.flkaiser.audioanalyzer.dsp.PlaybackPlan
import de.flkaiser.audioanalyzer.dsp.StepKind
import de.flkaiser.audioanalyzer.dsp.dbToPercent
import de.flkaiser.audioanalyzer.dsp.StepMetric
import de.flkaiser.audioanalyzer.dsp.StepLimit
import de.flkaiser.audioanalyzer.dsp.StepPlan
import de.flkaiser.audioanalyzer.dsp.StepSeries
import de.flkaiser.audioanalyzer.dsp.StepSweep
import de.flkaiser.audioanalyzer.dsp.SweepSettings
import de.flkaiser.audioanalyzer.dsp.SweepSteps
import de.flkaiser.audioanalyzer.dsp.formatX
import de.flkaiser.audioanalyzer.dsp.TimeAlignmentAnalyzer
import de.flkaiser.audioanalyzer.dsp.TransferEstimate
import de.flkaiser.audioanalyzer.dsp.TwoSweepPlan
import de.flkaiser.audioanalyzer.tools.align.AlignSettings
import de.flkaiser.audioanalyzer.tools.feedback.FeedbackUiState
import de.flkaiser.audioanalyzer.tools.multitone.MultitoneUiState
import de.flkaiser.audioanalyzer.tools.multitone.MultitoneView
import de.flkaiser.audioanalyzer.tools.spl.SplUiState
import de.flkaiser.audioanalyzer.tools.steps.StepCurves
import de.flkaiser.audioanalyzer.tools.steps.SteppedSettings
import de.flkaiser.audioanalyzer.tools.steps.SteppedUiState
import de.flkaiser.audioanalyzer.tools.transfer.TransferUiState
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Demo data for the tool screenshots. Where it is cheap, the real analysis runs on simulated
 * signals (alignment, stepped measurement, feedback, bands), so the pictures show what the app computes.
 */
object DemoTools {
    private val fs = 48_000

    // ---- Level meter ----

    val spl: SplUiState by lazy {
        val random = Random(4)
        val history = List(1_200) { i -> (94 + 4 * sin(i / 37.0) + 2 * sin(i / 5.3) + random.nextDouble(-1.5, 1.5)).toFloat() }
        val zone = ZoneId.systemDefault()
        fun at(h: Int, m: Int) = LocalDateTime.of(2026, 7, 4, h, m).atZone(zone).toEpochSecond()
        SplUiState(
            running = true,
            reading = LevelReading(
                timeSec = 3_600.0, durationSec = 0.1, laDb = 96.4, lcDb = 104.8, lzDb = 106.1, laeqDb = 96.1, lceqDb = 104.2,
                lafMaxDb = 97.0, lcPeakDb = 121.3, laeqTotalDb = 95.2, lcPeakMaxDb = 128.4, inputPeakDbfs = -9.0,
            ),
            history = history,
            laeq30Db = 97.3,
            laeqTotalDb = 95.2,
            lcPeakMaxDb = 128.4,
            status = LevelStatus.WARNING,
            blocks = listOf(
                AssessmentBlock(at(20, 0), 92.8, 122.0, 0.5),
                AssessmentBlock(at(20, 30), 96.9, 127.5, 1.0),
                AssessmentBlock(at(21, 0), 99.6, 128.4, 0.98),
                AssessmentBlock(at(21, 30), 97.3, 126.1, 0.4),
            ),
            loggedSeconds = 5_160,
            calibration = LevelCalibration(118.5, calibrated = true),
            gaps = listOf(LogGap(at(21, 8) + 12, at(21, 8) + 40)),
            missingSec = 0,
        )
    }

    // ---- Sub/top alignment ----

    /** RBJ biquad on a signal. */
    private fun biquad(x: DoubleArray, lowPass: Boolean, f: Double, q: Double): DoubleArray {
        val w = 2 * PI * f / fs
        val c = cos(w)
        val alpha = sin(w) / (2 * q)
        val a0 = 1 + alpha
        val (b0, b1, b2) = if (lowPass) Triple((1 - c) / 2, 1 - c, (1 - c) / 2) else Triple((1 + c) / 2, -(1 + c), (1 + c) / 2)
        val a1 = -2 * c / a0
        val a2 = (1 - alpha) / a0
        val y = DoubleArray(x.size)
        var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        for (i in x.indices) {
            val v = (b0 * x[i] + b1 * x1 + b2 * x2) / a0 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x[i]; y2 = y1; y1 = v
            y[i] = v
        }
        return y
    }

    private fun lr4(x: DoubleArray, lowPass: Boolean, f: Double) = biquad(biquad(x, lowPass, f, sqrt(0.5)), lowPass, f, sqrt(0.5))

    val alignSettings = AlignSettings(sweepSec = 2.0)

    val alignment: AlignmentResult by lazy {
        val analyzer = TimeAlignmentAnalyzer(alignSettings.sweep())
        val plan: TwoSweepPlan = analyzer.plan
        val (first, second) = plan.render()
        // Sub 90 Hz LR4, 4 ms further away than the top, which is 2 dB louder.
        val sub = lr4(DoubleArray(first.size) { first[it].toDouble() }, true, 90.0)
        val top = lr4(DoubleArray(second.size) { second[it].toDouble() }, false, 90.0)
        val subDelay = 192
        val random = Random(1)
        val latency = 9_000
        val recording = FloatArray(plan.recordSamples) { i ->
            val j = i - latency
            val s = if (j - subDelay in sub.indices) sub[j - subDelay] else 0.0
            val t = if (j in top.indices) 1.25 * top[j] else 0.0
            (s + t + 3e-5 * random.nextDouble(-1.0, 1.0)).toFloat()
        }
        analyzer.analyze(recording)
    }

    // ---- Feedback ----

    val feedback: FeedbackUiState by lazy {
        val settings = LiveSettings(fftSize = 8_192, averaging = 0.3)
        val analyzer = LiveSpectrumAnalyzer(settings)
        val finder = FeedbackFinder()
        val random = Random(8)
        var last: LiveSpectrum? = null
        var low = 0.0
        val block = FloatArray(480)
        val rings = listOf(Triple(312.0, 1.0, 0.01), Triple(2_480.0, 2.5, 0.006), Triple(1_180.0, 4.0, 0.02))
        var n = 0
        while (n < 6 * fs) {
            for (i in block.indices) {
                val t = (n + i).toDouble() / fs
                low = 0.97 * low + 0.03 * random.nextDouble(-1.0, 1.0)
                var v = 0.004 * random.nextDouble(-1.0, 1.0) + 0.05 * low
                for ((f, start, amp) in rings) if (t > start) v += amp * (1 - 0.5.pow((t - start) * 4)) * sin(2 * PI * f * t)
                block[i] = v.toFloat()
            }
            analyzer.process(block)?.let {
                last = it
                finder.process(it)
            }
            n += block.size
        }
        val s = last!!
        FeedbackUiState(running = true, frequencies = s.frequencies, levelDb = s.levelDb, candidates = finder.candidates, found = finder.found, latest = finder.found.maxByOrNull { it.lastSec })
    }

    // ---- Stepped measurement ----

    val stepped: SteppedUiState by lazy { steppedSeries(Int.MAX_VALUE) }

    /** The same series, cut short after five steps because the next one could not be measured. */
    val steppedInterrupted: SteppedUiState by lazy {
        steppedSeries(5).copy(
            error = "Step 6 (-9 dBFS) failed 3 times: the test signal was not received cleanly: too much noise, or the output drops out.",
            continueLevel = -9.0,
            canRemeasure = true,
        )
    }

    private fun steppedSeries(maxSteps: Int): SteppedUiState {
        val limits = listOf(StepLimit(StepMetric.COMPRESSION, 3.0), StepLimit(StepMetric.THD, 10.0), StepLimit(StepMetric.RUB_BUZZ_PEAK, dbToPercent(-40.0)))
        val settings = SteppedSettings(plan = StepPlan(startDbfs = -24.0, stopDbfs = 0.0, stepDb = 3.0, limits = limits), sweep = StepSweep(sweepSec = 1.0))
        val series = StepSeries(settings.plan, StepKind.SWEEP)
        val curves = ArrayList<StepCurves>()
        while (curves.size < maxSteps) {
            val level = series.nextLevel() ?: break
            val sweep = settings.sweep.sweepFor(level, SweepSettings(preSilenceSec = 0.2, postSilenceSec = 0.5))
            val plan = PlaybackPlan(sweep)
            val played = plan.render()
            val latency = 4_800
            // A speaker that limits softly: tanh, and a little less bass the louder it plays. From about
            // -8 dBFS a loose part ticks once per cycle (rub & buzz).
            val bass = 1.0 - 0.6 * (level + 24.0) / 24.0
            var low = 0.0
            var previous = 0.0
            val rec = FloatArray(plan.recordSamples) { i ->
                val j = i - latency
                if (j !in played.indices) return@FloatArray 0f
                val x = played[j].toDouble()
                low += 0.002 * (x - low)
                val tick = if (previous < 0.38 && x >= 0.38) 0.02 else 0.0
                previous = x
                (0.6 * tanh(2.2 * (x - (1 - bass) * 0.5 * low)) / 2.2 + tick).toFloat()
            }
            val measured = MeasurementAnalyzer(sweep).prepare(rec)
            val result = measured.evaluate()
            val point = series.add(SweepSteps.observe(result, timeSec = 0.0, splOffsetDb = 120.0, measured.noiseOnly(result)))
            curves += StepCurves(point.number, formatX(point.x, settings.plan.parameter), result.frequencies, result.fundamentalDb, result.thdDb, result.rubBuzz.frequencies, result.rubBuzz.rmsDb)
        }
        return SteppedUiState(settings = settings, summary = series.summary(), curves = curves, splCalibrated = true, canRemeasure = true)
    }

    // ---- Multitone distortion ----

    /**
     * A speaker whose force factor drops with excursion: the bass excursion modulates everything
     * above it (intermodulation), plus a little asymmetry (even orders). Played over a Bluetooth
     * link whose clock runs 35 ppm fast, recorded with background noise.
     */
    fun multitone(view: MultitoneView = MultitoneView.LEVELS): MultitoneUiState {
        val settings = MultitoneSettings(levelDbfs = -16.0)
        val signal = MultitoneSignal(settings)
        val playback = MultitonePlayback(signal)
        val played = playback.render()
        val x = DoubleArray(played.size) { played[it].toDouble() }
        val excursion = biquad(x, true, 90.0, 0.7).let { e -> DoubleArray(e.size) { 3.0 * e[it] } }
        val driven = DoubleArray(x.size) { i ->
            val e = excursion[i]
            x[i] * (1 - 0.35 * e * e) + 0.12 * e * x[i] + 0.02 * x[i] * x[i]
        }
        val speaker = biquad(biquad(driven, false, 55.0, 0.8), true, 16_000.0, 0.7)
        val output = FloatArray(speaker.size) { (0.4 * speaker[it]).toFloat() }
        val latency = 9_000
        val drifted = SincInterpolator.resample(output, 0.0, 1 + 35e-6, playback.recordSamples - latency)
        val random = Random(5)
        val recording = FloatArray(playback.recordSamples) { i ->
            val v = if (i >= latency) drifted[i - latency] else 0.0
            (v + 2e-5 * (random.nextDouble() - 0.5) * sqrt(12.0)).toFloat()
        }
        val result = MultitoneAnalyzer(signal).analyze(recording)
        return MultitoneUiState(settings = settings, result = result, createdAtMillis = 1_784_000_000_000, view = view)
    }

    // ---- Transfer function ----

    val transfer: TransferUiState by lazy {
        val f = LogGrid.create(20.0, 20_000.0, 24)
        val bump = EqFilter(FilterType.PEAK, 120.0, 6.0, 1.4)
        val dip = EqFilter(FilterType.PEAK, 2_500.0, -4.0, 2.0)
        val random = Random(2)
        val mag = DoubleArray(f.size) { i ->
            val x = f[i]
            bump.responseDb(x) + dip.responseDb(x) - 6 * (log10(x / 8_000).coerceAtLeast(0.0)) - 12 * (log10(45.0 / x).coerceAtLeast(0.0)) - 8 + random.nextDouble(-0.4, 0.4)
        }
        val phase = DoubleArray(f.size) { i -> ((-40 * log10(f[i] / 20) + 60 * sin(f[i] / 300)) + 180).mod(360.0) - 180 }
        val coherence = DoubleArray(f.size) { i -> if (f[i] < 30) 0.4 else (0.97 - 0.2 * (log10(f[i] / 6_000).coerceAtLeast(0.0))).coerceIn(0.0, 1.0) }
        TransferUiState(
            running = true, captureActive = true,
            delay = DelayEstimate(13_392, fs, 31.0),
            estimate = TransferEstimate(f, mag, phase, coherence, DelayEstimate(13_392, fs, 31.0), 142),
        )
    }

    // ---- RTA bands ----

    fun bands(fraction: Int): BandLevels {
        val settings = LiveSettings(averaging = 0.9)
        val analyzer = LiveSpectrumAnalyzer(settings)
        val random = Random(9)
        // Pink-ish noise: sum of low-passed noises, through a room with a bass bump.
        var a = 0.0; var b = 0.0; var c = 0.0
        val block = FloatArray(480)
        var last: LiveSpectrum? = null
        repeat(400) {
            for (i in block.indices) {
                val w = random.nextDouble(-1.0, 1.0)
                a = 0.997 * a + 0.03 * w
                b = 0.96 * b + 0.06 * w
                c = 0.6 * c + 0.12 * w
                block[i] = (0.12 * (a + b + c + 0.1 * w)).toFloat()
            }
            analyzer.process(block)?.let { last = it }
        }
        return analyzer.bandLevels(last!!, OctaveBands.create(fraction))
    }
}
