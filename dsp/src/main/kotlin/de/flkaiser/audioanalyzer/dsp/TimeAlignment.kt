package de.flkaiser.audioanalyzer.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Playback for time alignment of two sources (sub and top, or main and delay speaker): one
 * sweep on the first channel, then the same sweep on the second, in a single playback. Both
 * arrive through the same Bluetooth link, so its latency (which changes from connection to
 * connection) cancels out of the difference.
 */
class TwoSweepPlan(val settings: SweepSettings) {
    val plan = PlaybackPlan(settings.copy(averages = 1))
    val sweep: ExpSweep get() = plan.sweep
    val periodSamples: Int get() = plan.periodSamples
    val totalSamples: Int get() = 2 * plan.periodSamples
    val recordSamples: Int get() = totalSamples + plan.recordTailSamples

    /** Mono signals of the two channels: the first holds the sweep in the first period, the second in the second. */
    fun render(): Pair<FloatArray, FloatArray> {
        val mono = plan.render()
        val first = FloatArray(totalSamples)
        val second = FloatArray(totalSamples)
        mono.copyInto(first, 0)
        mono.copyInto(second, plan.periodSamples)
        return first to second
    }

    /** Interleaved stereo frames; [firstOnLeft] puts the first source on the left channel. */
    fun renderStereo(firstOnLeft: Boolean = true): FloatArray {
        val (first, second) = render()
        val left = if (firstOnLeft) first else second
        val right = if (firstOnLeft) second else first
        return FloatArray(2 * totalSamples) { if (it % 2 == 0) left[it / 2] else right[it / 2] }
    }
}

/** Which of the two sources a delay goes to. */
enum class AlignSource(val label: String) { FIRST("Sub"), SECOND("Top") }

data class AlignmentResult(
    /** Crossover (where both sources are equally loud) used for the alignment. */
    val crossoverHz: Double,
    /** True when [crossoverHz] was found in the measurement, false when it was given or assumed. */
    val crossoverDetected: Boolean,
    /** Arrival of the second source minus arrival of the first (impulse peaks), ms. Positive: the second arrives later. */
    val arrivalDifferenceMs: Double,
    /** Suggested delay, ≥ 0, for [delaySource]. */
    val delayMs: Double,
    val delaySource: AlignSource,
    /** True when the second source should be inverted relative to the first. */
    val invertSecond: Boolean,
    /** How well the two add up around the crossover, 0..1 (1 = perfectly in phase), as measured and as suggested. */
    val summationBefore: Double,
    val summationAfter: Double,
    /** Level of the sum at the crossover relative to the louder single source, before and after. */
    val crossoverGainBeforeDb: Double,
    val crossoverGainAfterDb: Double,
    val frequencies: DoubleArray,
    val firstDb: DoubleArray,
    val secondDb: DoubleArray,
    val sumBeforeDb: DoubleArray,
    val sumAfterDb: DoubleArray,
    /** Polarity of each impulse peak (+1 or −1), for information: a sub's peak is broad and not always conclusive. */
    val firstPeakSign: Int,
    val secondPeakSign: Int,
    val warnings: List<String>,
) {
    /** Delay as a distance at 343 m/s. */
    val delayMeters: Double get() = delayMs / 1000.0 * SPEED_OF_SOUND

    /** Delay to set on the first source (0 if the second one gets it). */
    val firstDelayMs: Double get() = if (delaySource == AlignSource.FIRST) delayMs else 0.0
    val secondDelayMs: Double get() = if (delaySource == AlignSource.SECOND) delayMs else 0.0

    companion object {
        const val SPEED_OF_SOUND = 343.0
    }
}

/**
 * Finds delay and polarity that make two sources (sub and top) add up best around their
 * crossover, from a recording of a [TwoSweepPlan].
 *
 * Both impulse responses are cut from the recording on the same time base and transformed with
 * the same window, so their phase difference is the acoustic one. The delay (in [maxDelayMs])
 * and polarity that maximize the summed energy over one octave around the crossover are
 * suggested; of several almost equally good delays (they repeat every period of the crossover
 * frequency) the one closest to the difference of the arrival times wins.
 */
class TimeAlignmentAnalyzer(
    val settings: SweepSettings,
    val maxDelayMs: Double = 20.0,
    /** Crossover to align at; null finds it where the two magnitude responses cross. */
    val crossoverHz: Double? = null,
) {
    val plan = TwoSweepPlan(settings)
    private val sweep = plan.sweep
    private val fs = settings.sampleRate.toDouble()

    fun analyze(recording: FloatArray): AlignmentResult {
        val errors = settings.validate()
        if (errors.isNotEmpty()) throw MeasurementException(errors.first())
        if (recording.size < plan.totalSamples) {
            throw MeasurementException("Recording is too short (${recording.size} of ${plan.totalSamples} samples).")
        }
        val pre = plan.plan.preSamples
        val period = plan.periodSamples

        // Common time base: where the first sweep arrives (coarse), from the first period plus tail.
        val coarseLength = min(recording.size, period + plan.plan.recordTailSamples)
        val coarseSize = Fft.nextPowerOfTwo(coarseLength)
        val coarse = Deconvolver(sweep, coarseSize).impulseResponse(recording, 0, coarseLength)
        // The tail of this stretch already holds the start of the second sweep, whose (sharper)
        // response must not be taken for the first: only arrivals within the first period count.
        for (i in period until coarseSize - pre) coarse[i] = 0.0
        var arrival = Deconvolver.findPeak(coarse)
        if (arrival > coarseLength) arrival -= coarseSize
        // The second source may arrive earlier than the first: start early enough for both.
        val earliest = (maxDelayMs / 1000.0 * fs + EARLY_MARGIN_SEC * fs).roundToInt()
        val start0 = arrival.roundToInt() - pre - earliest

        val size = Fft.nextPowerOfTwo(period)
        val deconvolver = Deconvolver(sweep, size)
        val ir1 = deconvolver.impulseResponse(recording, start0, period)
        val ir2 = deconvolver.impulseResponse(recording, start0 + period, period)
        val p1 = Deconvolver.findPeak(ir1)
        val p2 = Deconvolver.findPeak(ir2)
        val arrivalDifferenceMs = (p2 - p1) / fs * 1000.0

        // Same window on both, starting before the earlier arrival.
        val windowStart = (min(p1, p2) - PRE_WINDOW_SEC * fs).roundToInt()
        val windowLength = (WINDOW_SEC * fs).roundToInt()
        val spectrumSize = Fft.nextPowerOfTwo(max(windowLength, MIN_SPECTRUM))
        val (re1, im1) = windowedSpectrum(ir1, windowStart, windowLength, spectrumSize)
        val (re2, im2) = windowedSpectrum(ir2, windowStart, windowLength, spectrumSize)
        val binHz = fs / spectrumSize

        val frequencies = LogGrid.create(max(settings.startHz, 20.0), min(settings.endHz, 20_000.0), POINTS_PER_OCTAVE)
        val h1 = ComplexCurve.sample(re1, im1, binHz, frequencies)
        val h2 = ComplexCurve.sample(re2, im2, binHz, frequencies)
        val smooth1 = smoothedDb(re1, im1, binHz, frequencies)
        val smooth2 = smoothedDb(re2, im2, binHz, frequencies)

        val warnings = mutableListOf<String>()
        val detected = crossoverHz == null
        val fc = crossoverHz ?: findCrossover(frequencies, smooth1, smooth2) ?: run {
            warnings += "No crossover found between ${CROSSOVER_MIN_HZ.toInt()} and ${CROSSOVER_MAX_HZ.toInt()} Hz; aligned at $DEFAULT_CROSSOVER_HZ Hz. Check that the sub plays first and the top second."
            DEFAULT_CROSSOVER_HZ
        }
        val crossoverFound = detected && warnings.isEmpty()

        // Optimization band: one octave around the crossover.
        val band = frequencies.indices.filter { frequencies[it] >= fc / BAND_HALF && frequencies[it] <= fc * BAND_HALF }
        require(band.isNotEmpty()) { "Crossover $fc Hz outside the measured range" }
        val maxDelay = maxDelayMs / 1000.0
        val steps = (2 * maxDelay / DELAY_STEP_SEC).roundToInt()
        val scores = Array(2) { DoubleArray(steps + 1) }
        for (p in 0..1) {
            val sign = if (p == 0) 1.0 else -1.0
            for (s in 0..steps) scores[p][s] = summation(h1, h2, band, frequencies, -maxDelay + s * DELAY_STEP_SEC, sign)
        }
        val best = scores.maxOf { it.max() }
        // Candidates: local maxima within the tolerance of the best; take the one closest to the arrival difference.
        // A later second source (positive difference) needs the delay on the first one (negative tau).
        val target = -arrivalDifferenceMs / 1000.0
        var chosenTau = 0.0
        var chosenSign = 1.0
        var chosenDistance = Double.MAX_VALUE
        for (p in 0..1) for (s in 0..steps) {
            val v = scores[p][s]
            if (v < best - CANDIDATE_TOLERANCE) continue
            if ((s > 0 && scores[p][s - 1] > v) || (s < steps && scores[p][s + 1] > v)) continue
            val tau = -maxDelay + s * DELAY_STEP_SEC
            val distance = abs(tau - target)
            if (distance < chosenDistance) {
                chosenDistance = distance
                chosenTau = tau
                chosenSign = if (p == 0) 1.0 else -1.0
            }
        }
        val before = summation(h1, h2, band, frequencies, 0.0, 1.0)
        val after = summation(h1, h2, band, frequencies, chosenTau, chosenSign)

        val sumBefore = smoothedSumDb(re1, im1, re2, im2, binHz, frequencies, 0.0, 1.0)
        val sumAfter = smoothedSumDb(re1, im1, re2, im2, binHz, frequencies, chosenTau, chosenSign)
        val fcIndex = nearestIndex(frequencies, fc)
        val louder = max(smooth1[fcIndex], smooth2[fcIndex])

        if (abs(chosenTau) >= maxDelay - 2 * DELAY_STEP_SEC) {
            warnings += "The best delay is at the end of the search range (±${maxDelayMs.roundToInt()} ms); the sources may be too far apart."
        }
        val level1 = band.maxOf { smooth1[it] }
        val level2 = band.maxOf { smooth2[it] }
        if (abs(level1 - level2) > LEVEL_MISMATCH_DB) {
            warnings += "One source is ${abs(level1 - level2).roundToInt()} dB louder around the crossover; the result may be unreliable."
        }

        return AlignmentResult(
            crossoverHz = fc,
            crossoverDetected = crossoverFound,
            arrivalDifferenceMs = arrivalDifferenceMs,
            // tau > 0 delays the second source; tau < 0 means the first one needs the delay.
            delayMs = abs(chosenTau) * 1000.0,
            delaySource = if (chosenTau >= 0) AlignSource.SECOND else AlignSource.FIRST,
            invertSecond = chosenSign < 0,
            summationBefore = before,
            summationAfter = after,
            crossoverGainBeforeDb = sumBefore[fcIndex] - louder,
            crossoverGainAfterDb = sumAfter[fcIndex] - louder,
            frequencies = frequencies,
            firstDb = smooth1,
            secondDb = smooth2,
            sumBeforeDb = sumBefore,
            sumAfterDb = sumAfter,
            firstPeakSign = peakSign(ir1, p1),
            secondPeakSign = peakSign(ir2, p2),
            warnings = warnings,
        )
    }

    private fun peakSign(ir: DoubleArray, peak: Double): Int = if (ir[Math.floorMod(peak.roundToInt(), ir.size)] >= 0) 1 else -1

    /** Spectrum of [length] samples of the circular [ir] from [start], with short raised-cosine fades. */
    private fun windowedSpectrum(ir: DoubleArray, start: Int, length: Int, size: Int): Pair<DoubleArray, DoubleArray> {
        val re = DoubleArray(size)
        val im = DoubleArray(size)
        val fadeIn = max(1, (FADE_IN_SEC * fs).roundToInt())
        val fadeOut = max(1, length / 4)
        for (i in 0 until length) {
            var g = 1.0
            if (i < fadeIn) g = 0.5 * (1 - cos(PI * i / fadeIn))
            val fromEnd = length - 1 - i
            if (fromEnd < fadeOut) g *= 0.5 * (1 - cos(PI * fromEnd / fadeOut))
            re[i] = ir[Math.floorMod(start + i, ir.size)] * g
        }
        Fft(size).forward(re, im)
        return re to im
    }

    private fun smoothedDb(re: DoubleArray, im: DoubleArray, binHz: Double, frequencies: DoubleArray): DoubleArray {
        val power = DoubleArray(re.size / 2 + 1) { re[it] * re[it] + im[it] * im[it] }
        val spectrum = PowerSpectrum(power, binHz)
        return DoubleArray(frequencies.size) { spectrum.dbAt(frequencies[it], SMOOTHING) }
    }

    private fun smoothedSumDb(
        re1: DoubleArray, im1: DoubleArray, re2: DoubleArray, im2: DoubleArray,
        binHz: Double, frequencies: DoubleArray, tau: Double, sign: Double,
    ): DoubleArray {
        val n = re1.size / 2 + 1
        val power = DoubleArray(n) { k ->
            val w = 2 * PI * k * binHz * tau
            val c = cos(w)
            val s = -sin(w)
            val r = re1[k] + sign * (re2[k] * c - im2[k] * s)
            val i = im1[k] + sign * (re2[k] * s + im2[k] * c)
            r * r + i * i
        }
        val spectrum = PowerSpectrum(power, binHz)
        return DoubleArray(frequencies.size) { spectrum.dbAt(frequencies[it], SMOOTHING) }
    }

    companion object {
        const val POINTS_PER_OCTAVE = 48
        const val CROSSOVER_MIN_HZ = 30.0
        const val CROSSOVER_MAX_HZ = 500.0
        const val DEFAULT_CROSSOVER_HZ = 100.0
        private const val SMOOTHING = 6
        private const val EARLY_MARGIN_SEC = 0.01
        private const val PRE_WINDOW_SEC = 0.02
        private const val WINDOW_SEC = 0.25
        private const val FADE_IN_SEC = 0.002
        private const val MIN_SPECTRUM = 65_536
        private const val DELAY_STEP_SEC = 0.00002
        private const val CANDIDATE_TOLERANCE = 0.02
        private const val LEVEL_MISMATCH_DB = 15.0
        private val BAND_HALF = 2.0.pow(0.5)

        /**
         * Where the first curve (sub) falls below the second (top), between [CROSSOVER_MIN_HZ] and
         * [CROSSOVER_MAX_HZ]. Of several crossings the loudest wins (crossings in the noise are quieter).
         */
        fun findCrossover(frequencies: DoubleArray, firstDb: DoubleArray, secondDb: DoubleArray): Double? {
            var best: Double? = null
            var bestLevel = Double.NEGATIVE_INFINITY
            for (i in 1 until frequencies.size) {
                if (frequencies[i] < CROSSOVER_MIN_HZ || frequencies[i - 1] > CROSSOVER_MAX_HZ) continue
                val d0 = firstDb[i - 1] - secondDb[i - 1]
                val d1 = firstDb[i] - secondDb[i]
                if (d0 >= 0 && d1 < 0) {
                    val t = d0 / (d0 - d1)
                    val f = frequencies[i - 1] * (frequencies[i] / frequencies[i - 1]).pow(t)
                    val level = firstDb[i - 1] + t * (firstDb[i] - firstDb[i - 1])
                    if (level > bestLevel) {
                        bestLevel = level
                        best = f
                    }
                }
            }
            return best
        }

        /**
         * Summation efficiency Σ|H1 + s·H2·e^(−jωτ)|² / Σ(|H1| + |H2|)² over [band]: 1 when the two
         * are in phase everywhere, 0 when they cancel.
         */
        internal fun summation(h1: ComplexCurve, h2: ComplexCurve, band: List<Int>, frequencies: DoubleArray, tau: Double, sign: Double): Double {
            var num = 0.0
            var den = 0.0
            for (k in band) {
                val w = 2 * PI * frequencies[k] * tau
                val c = cos(w)
                val s = -sin(w)
                val r2 = h2.re[k] * c - h2.im[k] * s
                val i2 = h2.re[k] * s + h2.im[k] * c
                val r = h1.re[k] + sign * r2
                val i = h1.im[k] + sign * i2
                num += r * r + i * i
                val m = hypot(h1.re[k], h1.im[k]) + hypot(h2.re[k], h2.im[k])
                den += m * m
            }
            return if (den == 0.0) 0.0 else num / den
        }

        private fun nearestIndex(xs: DoubleArray, x: Double): Int {
            var best = 0
            for (i in xs.indices) if (abs(ln(xs[i] / x)) < abs(ln(xs[best] / x))) best = i
            return best
        }
    }
}

/** A complex frequency response sampled at given frequencies. */
class ComplexCurve(val re: DoubleArray, val im: DoubleArray) {
    fun magnitudeDb(i: Int): Double = 10.0 * log10(max(re[i] * re[i] + im[i] * im[i], 1e-30))

    companion object {
        /** Complex values at [frequencies], linearly interpolated between the FFT bins. */
        fun sample(re: DoubleArray, im: DoubleArray, binHz: Double, frequencies: DoubleArray): ComplexCurve {
            val last = re.size / 2
            val outRe = DoubleArray(frequencies.size)
            val outIm = DoubleArray(frequencies.size)
            for ((i, f) in frequencies.withIndex()) {
                val pos = (f / binHz).coerceIn(0.0, last - 1.0)
                val k = pos.toInt()
                val t = pos - k
                outRe[i] = re[k] * (1 - t) + re[k + 1] * t
                outIm[i] = im[k] * (1 - t) + im[k + 1] * t
            }
            return ComplexCurve(outRe, outIm)
        }
    }
}
