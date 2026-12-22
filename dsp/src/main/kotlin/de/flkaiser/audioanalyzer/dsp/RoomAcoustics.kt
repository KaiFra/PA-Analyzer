package de.flkaiser.audioanalyzer.dsp

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A measured impulse response; [peakIndex] is the sample of the direct sound's maximum. */
class ImpulseResponse(val samples: DoubleArray, val sampleRate: Int, val peakIndex: Int) {
    val durationSec: Double get() = samples.size.toDouble() / sampleRate
}

/**
 * Room acoustic parameters of one impulse response, broadband or in one octave band
 * (ISO 3382-1). Times are in seconds, ratios in dB; NaN where the decay was too short
 * or too noisy to evaluate.
 */
data class RoomMetrics(
    /** Mean power of the transfer function in the band, dB re full scale out / full scale in. */
    val levelDb: Double,
    /** Early decay time: 0 to -10 dB of the decay, extrapolated to 60 dB. */
    val edt: Double,
    /** Reverberation time from -5 to -25 dB, extrapolated to 60 dB. */
    val t20: Double,
    /** Reverberation time from -5 to -35 dB, extrapolated to 60 dB. */
    val t30: Double,
    /** Clarity for speech: early (0-50 ms) against late energy. */
    val c50: Double,
    /** Clarity for music: early (0-80 ms) against late energy. */
    val c80: Double,
    /** Definition: share of the energy in the first 50 ms, 0..1. */
    val d50: Double,
    /** Decay range between the peak and the noise floor of the impulse response. */
    val dynamicRangeDb: Double,
) {
    /** The best available reverberation time: T30, else T20 (NaN if neither). */
    val rt60: Double get() = if (!t30.isNaN()) t30 else t20

    companion object {
        val EMPTY = RoomMetrics(Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN)
    }
}

/** Results of one measuring position: broadband and per octave band. */
data class RoomAnalysis(
    val broadband: RoomMetrics,
    /** Octave band centre frequency to its metrics, for [RoomAcoustics.OCTAVE_BANDS] inside the measured range. */
    val bands: Map<Int, RoomMetrics>,
) {
    fun metrics(band: Int?): RoomMetrics? = if (band == null) broadband else bands[band]

    /** Mean of the 500 Hz and 1 kHz bands, the usual single-number value (e.g. "T30 mid"). */
    fun mid(value: (RoomMetrics) -> Double): Double {
        val values = listOfNotNull(bands[500], bands[1000]).map(value).filter { !it.isNaN() }
        return if (values.isEmpty()) Double.NaN else values.average()
    }
}

/**
 * Reverberation time and related parameters from an impulse response, after ISO 3382-1:
 * octave band filtering, noise floor detection and truncation (Lundeby), Schroeder
 * backward integration with compensation for the truncated tail, and line fits to the decay.
 */
object RoomAcoustics {

    /** Nominal octave band centres. */
    val OCTAVE_BANDS = listOf(63, 125, 250, 500, 1000, 2000, 4000, 8000)

    /** Bands averaged for the broadband level, one weight per octave (like pink noise). */
    private val LEVEL_BANDS = 125..8000

    /** Butterworth order of the octave band filters (IEC 61260 uses an equivalent of 3). */
    private const val FILTER_ORDER = 3

    /** Required distance between the lower end of a fit range and the noise floor. */
    private const val MIN_MARGIN_DB = 10.0

    /**
     * Analyses [ir] broadband and in every octave band between [lowHz] and [highHz]
     * (bands must lie fully inside, so that the sweep excited them).
     */
    fun analyze(ir: ImpulseResponse, lowHz: Double = 20.0, highHz: Double = 20_000.0): RoomAnalysis {
        val fs = ir.sampleRate.toDouble()
        val size = Fft.nextPowerOfTwo(2 * ir.samples.size)
        val fft = Fft(size)
        val re = DoubleArray(size)
        val im = DoubleArray(size)
        ir.samples.copyInto(re)
        fft.forward(re, im)

        val bands = linkedMapOf<Int, RoomMetrics>()
        for (center in OCTAVE_BANDS) {
            val c = exactCenter(center)
            if (c / sqrt(2.0) < lowHz || c * sqrt(2.0) > min(highHz, 0.45 * fs)) continue
            val (filtered, levelDb) = bandFilter(re, im, fft, fs, c, ir.samples.size)
            bands[center] = metrics(filtered, fs, ir.peakIndex).copy(levelDb = levelDb)
        }
        val levels = bands.filterKeys { it in LEVEL_BANDS }.values.map { it.levelDb }.filter { !it.isNaN() }
        val broadbandLevel = if (levels.isEmpty()) Double.NaN else powerToDb(levels.sumOf { 10.0.pow(it / 10.0) } / levels.size)
        val broadband = metrics(ir.samples, fs, ir.peakIndex).copy(levelDb = broadbandLevel)
        return RoomAnalysis(broadband, bands)
    }

    /** Base-two exact centre frequency of a nominal octave band (1000 · 2^n). */
    fun exactCenter(nominal: Int): Double = 1000.0 * 2.0.pow((ln(nominal / 1000.0) / ln(2.0)).roundToInt().toDouble())

    /**
     * Zero-phase octave band filter with the magnitude of a Butterworth band-pass.
     * Returns the filtered signal and the band level: the mean of |H|² weighted with the
     * filter, taken from the spectrum so that filter ringing cut off at the start doesn't count.
     */
    private fun bandFilter(
        re: DoubleArray, im: DoubleArray, fft: Fft, fs: Double, center: Double, length: Int,
    ): Pair<DoubleArray, Double> {
        val n = re.size
        val fr = DoubleArray(n)
        val fi = DoubleArray(n)
        val binHz = fs / n
        var weight = 0.0
        var power = 0.0
        for (k in 0..n / 2) {
            val g2 = bandPower(k * binHz, center)
            weight += g2
            power += g2 * (re[k] * re[k] + im[k] * im[k])
            val g = sqrt(g2)
            fr[k] = re[k] * g
            fi[k] = im[k] * g
            if (k in 1 until n / 2) {
                fr[n - k] = re[n - k] * g
                fi[n - k] = im[n - k] * g
            }
        }
        fft.inverse(fr, fi)
        return fr.copyOf(length) to powerToDb(power / max(weight, POWER_FLOOR))
    }

    /** |H(f)|² of a Butterworth octave band-pass around [center]. */
    fun bandPower(f: Double, center: Double): Double {
        if (f <= 0.0) return 0.0
        val q = (f / center - center / f) / (sqrt(2.0) - 1.0 / sqrt(2.0))
        return 1.0 / (1.0 + q.pow(2 * FILTER_ORDER))
    }

    /**
     * Decay and clarity parameters of one (band-filtered) impulse response; the level is
     * the mean |H|² over the whole band (Parseval), which [analyze] replaces for octave bands.
     */
    fun metrics(h: DoubleArray, fs: Double, peakIndex: Int): RoomMetrics {
        val energy = DoubleArray(h.size) { h[it] * h[it] }
        val total = energy.sum()
        if (total <= 0.0) return RoomMetrics.EMPTY
        val levelDb = powerToDb(total)

        val onset = onset(energy, peakIndex)
        // Without a decay above a noise floor there is nothing to evaluate.
        val truncation = Lundeby.find(energy, fs, onset) ?: return RoomMetrics.EMPTY.copy(levelDb = levelDb)
        val edc = schroeder(energy, onset, truncation)
        val range = truncation.dynamicRangeDb

        // ISO 3382-1: the decay must start this far above the noise floor (range + 10 dB).
        fun fit(from: Double, to: Double): Double {
            if (range < -to + MIN_MARGIN_DB) return Double.NaN
            val slope = decaySlope(edc, from, to) ?: return Double.NaN
            return -60.0 / slope / fs
        }

        fun early(ms: Double) = energy.sumRange(onset, min(energy.size, onset + (ms / 1000.0 * fs).roundToInt()))
        val e50 = early(50.0)
        val e80 = early(80.0)
        val decayTotal = energy.sumRange(onset, truncation.end) + truncation.tailEnergy
        return RoomMetrics(
            levelDb = levelDb,
            edt = fit(0.0, -10.0),
            t20 = fit(-5.0, -25.0),
            t30 = fit(-5.0, -35.0),
            c50 = ratioDb(e50, decayTotal - e50),
            c80 = ratioDb(e80, decayTotal - e80),
            d50 = if (decayTotal > 0) e50 / decayTotal else Double.NaN,
            dynamicRangeDb = range,
        )
    }

    /** Start of the direct sound: where the energy first rises to 20 dB below its maximum (ISO 3382-1, A.3.4). */
    fun onset(energy: DoubleArray, peakIndex: Int): Int {
        var peak = 0.0
        for (v in energy) peak = max(peak, v)
        val first = energy.indexOfFirst { it >= 0.01 * peak }.coerceAtLeast(0)
        return min(first, peakIndex.coerceIn(0, max(0, energy.size - 1)))
    }

    /**
     * Energy decay curve in dB (0 dB at the onset), by backward integration from the
     * truncation point. The energy that the noise hides after the truncation point is
     * added from the fitted exponential decay (ISO 3382-1, 5.3.3 method b).
     */
    fun schroeder(energy: DoubleArray, onset: Int, truncation: Lundeby.Result?): DoubleArray {
        val end = truncation?.end ?: energy.size
        val tail = truncation?.tailEnergy ?: 0.0
        val edc = DoubleArray(end - onset)
        var sum = tail
        for (i in end - 1 downTo onset) {
            sum += energy[i]
            edc[i - onset] = sum
        }
        val first = edc.firstOrNull() ?: return edc
        for (i in edc.indices) edc[i] = 10.0 * log10(max(edc[i] / first, 1e-300))
        return edc
    }

    /**
     * Least-squares slope (dB per sample) of the decay curve between the levels [fromDb]
     * and [toDb], or null if the curve doesn't reach [toDb] (not enough dynamic range).
     */
    fun decaySlope(edc: DoubleArray, fromDb: Double, toDb: Double): Double? {
        val start = edc.indexOfFirst { it <= fromDb }
        if (start < 0) return null
        var end = -1
        for (i in start until edc.size) if (edc[i] <= toDb) { end = i; break }
        if (end < 0) return null
        // A decay that drops within a few samples (strong direct sound) has no curve to fit.
        if (end - start < 3) return (edc[end] - edc[start]) / max(1, end - start)
        return linearFit(start, end + 1) { edc[it] }.slope
    }

    private fun ratioDb(a: Double, b: Double) = if (a <= 0.0 || b <= 0.0) Double.NaN else 10.0 * log10(a / b)

    private fun DoubleArray.sumRange(from: Int, to: Int): Double {
        var s = 0.0
        for (i in max(0, from) until min(size, to)) s += this[i]
        return s
    }

    class Line(val slope: Double, val intercept: Double)

    /** Least-squares line through (i, y(i)) for i in [from, to). */
    fun linearFit(from: Int, to: Int, y: (Int) -> Double): Line {
        val n = (to - from).toDouble()
        var sx = 0.0
        var sy = 0.0
        var sxx = 0.0
        var sxy = 0.0
        for (i in from until to) {
            val x = i.toDouble()
            val v = y(i)
            sx += x
            sy += v
            sxx += x * x
            sxy += x * v
        }
        val denominator = n * sxx - sx * sx
        val slope = if (denominator == 0.0) 0.0 else (n * sxy - sx * sy) / denominator
        return Line(slope, (sy - slope * sx) / n)
    }

    /**
     * Noise floor and truncation point of a decay after Lundeby et al. (1995):
     * iterates between a noise estimate behind the decay and a line fit to the decay
     * until the crossing point of both settles.
     */
    object Lundeby {

        class Result(
            /** First sample after the usable decay. */
            val end: Int,
            /** Energy of the fitted decay after [end], added to the Schroeder integral. */
            val tailEnergy: Double,
            /** Peak of the smoothed envelope above the noise floor. */
            val dynamicRangeDb: Double,
            /** Noise floor, dB re the envelope's peak. */
            val noiseDb: Double,
        )

        private const val MAX_ITERATIONS = 6

        /** Returns null when no decay above the noise can be found. */
        fun find(energy: DoubleArray, fs: Double, onset: Int): Result? {
            val n = energy.size - onset
            if (n < fs * 0.05) return null

            // 1. Envelope with 10 ms blocks, in dB re its maximum.
            var block = max(1, (0.01 * fs).roundToInt())
            var env = envelope(energy, onset, block)
            val envPeak = env.max()
            if (envPeak <= 0.0) return null

            // 2. Noise from the last 10 % of the response.
            fun noiseFrom(fromSample: Int): Double {
                val from = (onset + fromSample).coerceIn(onset, energy.size - 1)
                var s = 0.0
                for (i in from until energy.size) s += energy[i]
                return s / (energy.size - from)
            }
            var noise = noiseFrom((0.9 * n).toInt())
            val peakDb = 10.0 * log10(envPeak)
            val dynamicRange = peakDb - 10.0 * log10(max(noise, 1e-300))
            if (dynamicRange < 15.0) return null

            // 3. First line fit from the peak down to 10 dB above the noise.
            fun dbOf(v: Double) = 10.0 * log10(max(v, 1e-300))
            var envDb = DoubleArray(env.size) { dbOf(env[it]) }
            val peakBlock = envDb.indices.maxBy { envDb[it] }
            var stop = (peakBlock until envDb.size).firstOrNull { envDb[it] < dbOf(noise) + 10.0 } ?: envDb.size
            if (stop - peakBlock < 3) return null
            var line = linearFit(peakBlock, stop) { envDb[it] }
            // Slope in dB per sample and intercept in dB at sample 0 (relative to the onset).
            var slope = line.slope / block
            var intercept = line.intercept - line.slope * 0.5
            var cross = crossing(intercept, slope, dbOf(noise), n)

            // 4. Iterate: finer blocks, noise from behind the crossing, fit to the part above the noise.
            repeat(MAX_ITERATIONS) {
                if (slope >= 0.0) return null
                val samplesPer10Db = (-10.0 / slope)
                block = max(1, (samplesPer10Db / 5.0).roundToInt())
                env = envelope(energy, onset, block)
                envDb = DoubleArray(env.size) { dbOf(env[it]) }
                // Noise: from 5 dB beyond the crossing (in decay time), at least the last 10 %.
                val noiseStart = min((cross - 5.0 / slope).toInt(), (0.9 * n).toInt())
                noise = noiseFrom(noiseStart)
                val noiseDb = dbOf(noise)
                // Fit from 5 dB above the noise up to 25 dB above it (or the peak).
                val topDb = min(noiseDb + 25.0, envDb.max())
                val first = envDb.indexOfFirst { it <= topDb }.coerceAtLeast(0)
                stop = (first until envDb.size).firstOrNull { envDb[it] < noiseDb + 5.0 } ?: envDb.size
                if (stop - first < 2) return@repeat
                line = linearFit(first, stop) { envDb[it] }
                val newSlope = line.slope / block
                if (newSlope >= 0.0) return null
                slope = newSlope
                intercept = line.intercept - line.slope * 0.5
                val newCross = crossing(intercept, slope, noiseDb, n)
                val settled = abs(newCross - cross) < 0.01 * fs
                cross = newCross
                if (settled) return@repeat
            }

            val end = onset + cross.toInt().coerceIn(1, n)
            // Energy of the decay line beyond the crossing: E(t) = 10^((a + b t)/10) per sample.
            val k = -slope * ln(10.0) / 10.0
            val eCross = 10.0.pow((intercept + slope * cross) / 10.0)
            val tail = eCross * exp(-k) / (1.0 - exp(-k))
            return Result(end, tail, peakDb - dbOf(noise), dbOf(noise) - peakDb)
        }

        private fun crossing(intercept: Double, slope: Double, noiseDb: Double, n: Int): Double =
            if (slope >= 0.0) n.toDouble() else ((noiseDb - intercept) / slope).coerceIn(1.0, n.toDouble())

        /** Mean energy per sample in blocks of [block] samples, starting at [onset]. */
        private fun envelope(energy: DoubleArray, onset: Int, block: Int): DoubleArray {
            val count = max(1, (energy.size - onset) / block)
            return DoubleArray(count) { b ->
                var s = 0.0
                val from = onset + b * block
                for (i in from until min(energy.size, from + block)) s += energy[i]
                s / block
            }
        }
    }
}
