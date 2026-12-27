package de.flkaiser.audioanalyzer.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Distortion of one harmonic order relative to the fundamental, per excitation frequency. */
class HarmonicCurve(val order: Int, val levelDb: DoubleArray)

class MeasurementResult(
    val settings: SweepSettings,
    /** Excitation frequencies (log grid) shared by the fundamental and distortion curves. */
    val frequencies: DoubleArray,
    /** Magnitude of the transfer function, dB re full-scale out / full-scale in. */
    val fundamentalDb: DoubleArray,
    /** Total harmonic distortion (orders 2..maxHarmonic) in dB re fundamental; NaN where not measurable. */
    val thdDb: DoubleArray,
    val harmonics: List<HarmonicCurve>,
    val rubBuzz: RubBuzzResult,
    /** Arrival time of the sweep relative to the start of playback (includes Bluetooth latency). */
    val delayMs: Double,
    val inputPeakDbfs: Double,
    /** Peak of the impulse response relative to the noise after it. */
    val irSnrDb: Double,
    val warnings: List<String>,
    /** Name of the microphone calibration applied to the curves, null if none. */
    val calibration: String? = null,
    /** The calibration itself, so a later analysis can apply the same; null if none, or if only its name is known (files of earlier versions). */
    val calibrationCurve: MicCalibration? = null,
    /** Why the curves mean nothing, null if they do (the [warnings] say it too). */
    val problem: SweepProblem? = null,
)

/** What makes a recording useless. Kept with a fresh measurement only, not in its file. */
enum class SweepProblem {
    /** Nothing in the recording stands out like a sweep does: no output, or far below the noise. */
    NO_SWEEP,

    /** The recording ended before the sweep did. */
    CUT_OFF,
}

class MeasurementException(message: String) : Exception(message)

/**
 * A recording after the expensive part of the analysis (alignment, deconvolution,
 * averaging). [evaluate] turns it into results and can be called again with other
 * [AnalysisSettings] without measuring or deconvolving again.
 */
class PreparedMeasurement internal constructor(
    /** The settings the recording was made with. */
    val settings: SweepSettings,
    val recording: FloatArray,
    private val ir: DoubleArray,
    private val peak: Double,
    /** Start of each repetition in the recording and the sweep arrival within it. */
    private val segments: List<Pair<Int, Double>>,
    private val inputPeak: Float,
    private val delaySamples: Double,
) {
    private val plan = PlaybackPlan(settings)
    private val sweep = plan.sweep
    private val fs = settings.sampleRate.toDouble()

    val inputPeakDbfs: Double = 20.0 * log10(max(inputPeak.toDouble(), 1e-10))
    val delayMs: Double = delaySamples / fs * 1000.0

    fun evaluate(analysis: AnalysisSettings = settings.analysis, progress: (Double) -> Unit = {}): MeasurementResult {
        val s = settings.withAnalysis(analysis)
        val errors = s.validate()
        if (errors.isNotEmpty()) throw MeasurementException(errors.first())

        // Harmonic analysis.
        val spectra = HarmonicAnalyzer(sweep, s.irWindowMs, s.maxHarmonic).analyze(ir, peak)
        val fraction = s.smoothing.fraction
        val frequencies = LogGrid.create(s.startHz, s.endHz, MeasurementAnalyzer.POINTS_PER_OCTAVE)
        val fundamentalPower = DoubleArray(frequencies.size) { spectra[0].powerAt(frequencies[it], fraction) }
        // Harmonics are only valid below the sweep's fade-out: there the deconvolution divides by the
        // faded sweep, but the harmonic was excited at full level by a lower frequency.
        val limitHz = min(s.endHz / HARMONIC_TOP_MARGIN, MAX_HARMONIC_FRACTION * fs)
        val harmonics = (2..s.maxHarmonic).map { k ->
            HarmonicCurve(k, DoubleArray(frequencies.size) { i ->
                val f = k * frequencies[i]
                if (f > limitHz) Double.NaN
                else powerToDb(spectra[k - 1].powerAt(f, fraction) / max(fundamentalPower[i], POWER_FLOOR))
            })
        }
        val thdDb = DoubleArray(frequencies.size) { i ->
            if (2 * frequencies[i] > limitHz) return@DoubleArray Double.NaN
            var sum = 0.0
            for (curve in harmonics) {
                val db = curve.levelDb[i]
                if (!db.isNaN()) sum += Math.pow(10.0, db / 10.0)
            }
            powerToDb(sum)
        }
        progress(0.3)

        // Rub & buzz on the time signal of each repetition.
        val rubBuzz = RubBuzzAnalyzer(sweep, s.rubBuzzStartOrder).Accumulator()
        for ((r, segment) in segments.withIndex()) {
            val (start, arrival) = segment
            val samples = DoubleArray(plan.periodSamples) {
                val src = start + it
                if (src in recording.indices) recording[src].toDouble() else 0.0
            }
            rubBuzz.add(samples, arrival, noiseEnd = (arrival - NOISE_GUARD_SEC * fs).toInt())
            progress(0.3 + 0.65 * (r + 1) / segments.size)
        }

        // Diagnostics.
        val warnings = mutableListOf<String>()
        val noise = impulseNoise(ir, s.irWindowMs)
        val peakValue = abs(ir[Math.floorMod(peak.roundToInt(), ir.size)])
        val irSnrDb = if (noise == null) Double.NaN else ratioDb(peakValue, noise.rms)
        // With pure noise the "peak" is just the largest noise sample, barely above the rest.
        val peakProminenceDb = if (noise == null) Double.NaN else ratioDb(peakValue, noise.max)
        if (inputPeak >= CLIP_LEVEL) {
            warnings += "Input clipped (peak %.1f dBFS). Lower the volume or move the microphone further away.".format(inputPeakDbfs)
        } else if (inputPeakDbfs < LOW_INPUT_DBFS) {
            warnings += "Very low input level (peak %.1f dBFS). Increase the volume or move the microphone closer.".format(inputPeakDbfs)
        }
        if (!irSnrDb.isNaN()) {
            if (peakProminenceDb < NO_SIGNAL_PROMINENCE_DB) {
                warnings += "No sweep detected in the recording. Check that the Bluetooth speaker is connected and audible."
            } else if (irSnrDb < LOW_SNR_DB) {
                warnings += "Low signal-to-noise ratio (%.0f dB); results may be unreliable.".format(irSnrDb)
            }
        }
        val delaySec = delaySamples / fs
        if (delaySec > PlaybackPlan.RECORD_TAIL_SEC - 0.2) {
            warnings += "Sound arrived %.0f ms after playback started; the end of the recording may be cut off.".format(delaySec * 1000)
        }
        if (delaySec < -0.5 * s.preSilenceSec) {
            warnings += "Recording started after playback; the background noise estimate is incomplete."
        }
        progress(1.0)

        return MeasurementResult(
            settings = s,
            frequencies = frequencies,
            fundamentalDb = DoubleArray(frequencies.size) { powerToDb(fundamentalPower[it]) },
            thdDb = thdDb,
            harmonics = harmonics,
            rubBuzz = rubBuzz.result(),
            delayMs = delayMs,
            inputPeakDbfs = inputPeakDbfs,
            irSnrDb = irSnrDb,
            warnings = warnings,
            problem = when {
                // Without a sweep the arrival time is that of some noise peak, so this comes first.
                peakProminenceDb < NO_SIGNAL_PROMINENCE_DB -> SweepProblem.NO_SWEEP
                firstArrival + sweep.length > recording.size -> SweepProblem.CUT_OFF
                else -> null
            },
        )
    }

    /** Where the first sweep arrives in the recording. */
    private val firstArrival: Double get() = segments.first().let { (start, arrival) -> start + arrival }

    /**
     * What [result] (from [evaluate]) would read from the background noise alone, i.e. with a perfectly
     * linear speaker: its harmonics and THD relative to the same fundamental, and in
     * [irSnrDb][MeasurementResult.irSnrDb] the signal-to-noise ratio the noise would allow. The noise is
     * the silence before the first sweep and after the last one, each repeated to the length of the
     * recording and sent through the same analysis. Null if there is no silence long enough.
     *
     * Somebody talking until the sweep starts, or again once it is over, must not hide what the speaker
     * does during the sweep. So per frequency the lowest of three readings counts: the two silences, and
     * the end of the sweep's own impulse response. That one has heard only what was there during the
     * sweep, but also the room's decay, so it can't do alone.
     */
    fun noiseOnly(result: MeasurementResult): MeasurementResult? {
        val s = result.settings
        val analyzer = HarmonicAnalyzer(sweep, s.irWindowMs, s.maxHarmonic)
        val lastEnd = segments.last().let { (start, arrival) -> start + arrival } + sweep.length
        val silences = listOfNotNull(
            silence((NOISE_SKIP_SEC * fs).toInt(), (firstArrival - NOISE_GUARD_SEC * fs).toInt()),
            silence((lastEnd + NOISE_DECAY_SEC * fs).toInt(), recording.size),
        ).map { silenceResponse(it) }
        if (silences.isEmpty()) return null
        val room = max(0.0, plan.postSamples - s.irWindowMs / 1000.0 * fs)
        val places = silences.map { ir -> List(NOISE_PLACES) { analyzer.analyze(ir, peak + room * it / NOISE_PLACES) } }
        val tail = peak + (s.irWindowMs / 1000.0 + 0.05) * fs

        // A narrow band of so short a silence can read far too low by chance; its neighbours can't all.
        fun reading(f: Double, power: (Double, Int) -> Double) = max(power(f, s.smoothing.fraction), power(f, 1))
        val f = result.frequencies
        val harmonics = result.harmonics.map { h ->
            // Noise is the same all along its impulse response: the average over several places fluctuates less.
            // Averaged sweeps have averaged the noise in their own impulse response already.
            val readings: List<(Double) -> Double> = places.map { spectra ->
                { hz: Double -> reading(hz) { x, fraction -> spectra.sumOf { it[h.order - 1].powerAt(x, fraction) } / NOISE_PLACES } / settings.averages }
            } + listOfNotNull(analyzer.noise(ir, tail, peak + plan.postSamples, h.order, NOISE_PLACES)).map { power -> { hz: Double -> reading(hz, power) } }
            HarmonicCurve(h.order, DoubleArray(f.size) { i ->
                if (h.levelDb[i].isNaN()) Double.NaN else powerToDb(readings.minOf { it(h.order * f[i]) }) - result.fundamentalDb[i]
            })
        }
        val thd = DoubleArray(f.size) { i ->
            if (result.thdDb[i].isNaN()) Double.NaN
            else powerToDb(harmonics.sumOf { h -> h.levelDb[i].let { if (it.isNaN()) 0.0 else Math.pow(10.0, it / 10.0) } })
        }
        val noiseRms = silences.mapNotNull { impulseNoise(it, s.irWindowMs)?.rms }.minOrNull()
        val peakValue = abs(ir[Math.floorMod(peak.roundToInt(), ir.size)])
        return MeasurementResult(
            settings = s,
            frequencies = f,
            fundamentalDb = result.fundamentalDb,
            thdDb = thd,
            harmonics = harmonics,
            rubBuzz = RubBuzzResult.EMPTY,
            delayMs = delayMs,
            inputPeakDbfs = inputPeakDbfs,
            irSnrDb = if (noiseRms == null) Double.NaN else ratioDb(peakValue, noiseRms / sqrt(settings.averages.toDouble())),
            warnings = emptyList(),
        )
    }

    /** The recording from sample [from] to [to], at most its last [NOISE_MAX_SEC]; null if too short. */
    private fun silence(from: Int, to: Int): FloatArray? {
        val end = min(recording.size, to)
        val start = max(from, end - (NOISE_MAX_SEC * fs).toInt())
        return if (end - start < NOISE_MIN_SEC * fs) null else recording.copyOfRange(start, end)
    }

    /** The impulse response of a recording that holds nothing but [silence]. */
    private fun silenceResponse(silence: FloatArray): DoubleArray {
        // Forwards and backwards in turn, so there are no jumps where the pieces meet.
        val repeated = FloatArray(plan.periodSamples) {
            val p = it % (2 * silence.size)
            silence[if (p < silence.size) p else 2 * silence.size - 1 - p]
        }
        return Deconvolver(sweep, ir.size).impulseResponse(repeated, 0, repeated.size)
    }

    /**
     * The linear (fundamental) impulse response, starting [preMs] before its peak and
     * ending where the harmonic responses, which wrap around to the end of the circular
     * buffer, would begin. Used for room acoustics (reverberation time, clarity).
     */
    fun impulseResponse(preMs: Double = 5.0): ImpulseResponse {
        val n = ir.size
        val pre = (preMs / 1000.0 * fs).roundToInt()
        val start = peak.roundToInt() - pre
        // Harmonic k sits L·ln(k) before the peak, at most one sweep length: stop a little earlier.
        val clean = (n - (sweep.durationSec + HARMONIC_GUARD_SEC) * fs).toInt() + pre
        val length = clean.coerceIn(pre + 1, n)
        return ImpulseResponse(DoubleArray(length) { ir[Math.floorMod(start + it, n)] }, settings.sampleRate, pre)
    }

    private class ImpulseNoise(val rms: Double, val max: Double)

    /** Noise statistics of the impulse response [ir] between the linear response's tail and the wrapped harmonics. */
    private fun impulseNoise(ir: DoubleArray, irWindowMs: Double): ImpulseNoise? {
        val n = ir.size
        val from = (peak + (irWindowMs / 1000.0 + 0.05) * fs).toInt()
        val to = (peak + n - (sweep.durationSec + 0.05) * fs).toInt()
        if (to - from < 0.02 * fs) return null
        var sum = 0.0
        var largest = 0.0
        for (i in from until to) {
            val v = ir[Math.floorMod(i, n)]
            sum += v * v
            largest = max(largest, abs(v))
        }
        return ImpulseNoise(sqrt(sum / (to - from)), largest)
    }

    private fun ratioDb(a: Double, b: Double) = 20.0 * log10(max(a, 1e-15) / max(b, 1e-15))

    private companion object {
        const val MAX_HARMONIC_FRACTION = 0.45
        /** 1/6 octave: the 1/12-octave fade-out plus room for smoothing. */
        val HARMONIC_TOP_MARGIN = Math.pow(2.0, 1.0 / 6.0)
        const val NOISE_GUARD_SEC = 0.02

        /** The silences used by [noiseOnly]: at most this much each, without the microphone's start and the room's decay. */
        const val NOISE_MAX_SEC = 1.0
        const val NOISE_MIN_SEC = 0.1
        const val NOISE_SKIP_SEC = 0.05
        const val NOISE_DECAY_SEC = 1.0
        const val NOISE_PLACES = 4
        const val HARMONIC_GUARD_SEC = 0.05
        const val CLIP_LEVEL = 0.99f
        const val LOW_INPUT_DBFS = -60.0
        const val NO_SIGNAL_PROMINENCE_DB = 6.0
        const val LOW_SNR_DB = 25.0
    }
}

/**
 * Turns a recording of the [PlaybackPlan] into frequency response, harmonic
 * distortion and rub & buzz.
 */
class MeasurementAnalyzer(val settings: SweepSettings) {

    val plan = PlaybackPlan(settings)
    private val sweep = plan.sweep

    fun analyze(recording: FloatArray, progress: (Double) -> Unit = {}): MeasurementResult =
        prepare(recording) { progress(0.85 * it) }.evaluate(settings.analysis) { progress(0.85 + 0.15 * it) }

    /** Aligns, deconvolves and averages the recording: the slow part, independent of [AnalysisSettings]. */
    fun prepare(recording: FloatArray, progress: (Double) -> Unit = {}): PreparedMeasurement {
        val errors = settings.validate()
        if (errors.isNotEmpty()) throw MeasurementException(errors.first())
        if (recording.size < plan.totalSamples) {
            throw MeasurementException("Recording is too short (${recording.size} of ${plan.totalSamples} samples).")
        }

        var inputPeak = 0f
        for (v in recording) inputPeak = max(inputPeak, abs(v))

        // 1. Coarse alignment: where does the first sweep arrive in the recording?
        val coarseLength = min(recording.size, plan.periodSamples + plan.recordTailSamples)
        val coarseSize = Fft.nextPowerOfTwo(coarseLength)
        val coarse = Deconvolver(sweep, coarseSize)
        var firstArrival = Deconvolver.findPeak(coarse.impulseResponse(recording, 0, coarseLength))
        if (firstArrival > coarseLength) firstArrival -= coarseSize
        val delaySamples = firstArrival - plan.preSamples
        progress(0.2)

        // 2. Per repetition: deconvolve, align to the first repetition, average complex spectra.
        val size = Fft.nextPowerOfTwo(plan.periodSamples)
        val deconvolver = Deconvolver(sweep, size)
        val sumRe = DoubleArray(size)
        val sumIm = DoubleArray(size)
        val segments = mutableListOf<Pair<Int, Double>>()
        var referencePeak = Double.NaN
        val repetitions = settings.averages
        for (r in 0 until repetitions) {
            val start = firstArrival.roundToInt() - plan.preSamples + r * plan.periodSamples
            val (re, im) = deconvolver.transferSpectrum(recording, start, plan.periodSamples)
            val peak = Deconvolver.findPeak(deconvolver.toImpulseResponse(re.copyOf(), im.copyOf()))
            if (r == 0) referencePeak = peak
            shift(re, im, peak - referencePeak)
            for (k in 0 until size) {
                sumRe[k] += re[k]
                sumIm[k] += im[k]
            }
            segments += start to peak
            progress(0.2 + 0.8 * (r + 1) / repetitions)
        }
        for (k in 0 until size) {
            sumRe[k] /= repetitions
            sumIm[k] /= repetitions
        }
        val ir = deconvolver.toImpulseResponse(sumRe, sumIm)
        return PreparedMeasurement(settings, recording, ir, Deconvolver.findPeak(ir), segments, inputPeak, delaySamples)
    }

    /** Advances a full complex spectrum by [samples] (fractional) samples. */
    private fun shift(re: DoubleArray, im: DoubleArray, samples: Double) {
        if (samples == 0.0) return
        val n = re.size
        for (k in 0 until n) {
            val signed = if (k <= n / 2) k else k - n
            val phase = 2.0 * PI * signed * samples / n
            val c = cos(phase)
            val s = sin(phase)
            val r = re[k] * c - im[k] * s
            val i = re[k] * s + im[k] * c
            re[k] = r
            im[k] = i
        }
        // Keep the Nyquist bin real.
        im[n / 2] = 0.0
    }

    companion object {
        const val POINTS_PER_OCTAVE = 48
    }
}
