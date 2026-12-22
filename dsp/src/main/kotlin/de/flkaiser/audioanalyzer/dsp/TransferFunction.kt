package de.flkaiser.audioanalyzer.dsp

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** Delay between two signals, as found by [DelayFinder]. */
data class DelayEstimate(
    /** How many samples the measurement lags the reference. */
    val samples: Int,
    val sampleRate: Int,
    /** Height of the correlation peak over the rest of the correlation (in dB); below 20 dB it is a guess (noise alone reaches about 14 dB). */
    val confidenceDb: Double,
) {
    val ms: Double get() = samples * 1000.0 / sampleRate
    val reliable: Boolean get() = confidenceDb >= DelayFinder.RELIABLE_DB
}

/**
 * Finds how far a measurement (microphone) lags its reference (the audio sent to the speaker) with
 * the phase transform cross-correlation (GCC-PHAT): every frequency gets the same weight, so it
 * also works with music, whose bass would otherwise dominate.
 */
object DelayFinder {
    const val RELIABLE_DB = 20.0

    /**
     * @param reference and [measurement] cover the same time span (same start, same length)
     * @param maxDelaySamples the measurement may lag the reference by 0..this
     */
    fun find(reference: FloatArray, measurement: FloatArray, sampleRate: Int, maxDelaySamples: Int): DelayEstimate {
        val n = min(reference.size, measurement.size)
        require(n >= 64) { "Need at least 64 samples" }
        val size = Fft.nextPowerOfTwo(2 * n)
        val fft = Fft(size)
        val xr = DoubleArray(size)
        val xi = DoubleArray(size)
        val yr = DoubleArray(size)
        val yi = DoubleArray(size)
        for (i in 0 until n) {
            xr[i] = reference[i].toDouble()
            yr[i] = measurement[i].toDouble()
        }
        fft.forward(xr, xi)
        fft.forward(yr, yi)
        // Y · conj(X) / |Y · conj(X)|
        for (k in 0 until size) {
            val r = yr[k] * xr[k] + yi[k] * xi[k]
            val i = yi[k] * xr[k] - yr[k] * xi[k]
            val m = hypot(r, i)
            if (m > 1e-20) {
                xr[k] = r / m
                xi[k] = i / m
            } else {
                xr[k] = 0.0
                xi[k] = 0.0
            }
        }
        fft.inverse(xr, xi)
        val maxLag = min(maxDelaySamples, n - 1)
        var best = 0
        for (lag in 0..maxLag) if (xr[lag] > xr[best]) best = lag
        var sum = 0.0
        var count = 0
        for (lag in 0..maxLag) if (kotlin.math.abs(lag - best) > 2) {
            sum += xr[lag] * xr[lag]
            count++
        }
        val rms = sqrt(sum / max(1, count))
        val confidence = 20 * log10(max(xr[best], 1e-20) / max(rms, 1e-20))
        return DelayEstimate(best, sampleRate, confidence)
    }
}

/** One estimate of the live transfer function. */
class TransferEstimate(
    val frequencies: DoubleArray,
    /** Magnitude of measurement / reference, dB (smoothed). */
    val magnitudeDb: DoubleArray,
    /** Phase in degrees (−180..180), after removing the delay. */
    val phaseDeg: DoubleArray,
    /** Coherence 0..1: how much of the measurement is explained by the reference. */
    val coherence: DoubleArray,
    val delay: DelayEstimate?,
    /** Number of blocks averaged so far. */
    val blocks: Int,
) {
    /** Magnitude with points of low coherence blanked (NaN), as plotted. */
    fun magnitudeWhereCoherent(minCoherence: Double = MIN_COHERENCE): DoubleArray =
        DoubleArray(frequencies.size) { if (coherence[it] >= minCoherence) magnitudeDb[it] else Double.NaN }

    /** Magnitude normalized to its average in 200 Hz..2 kHz, for the EQ suggestion. */
    fun normalizedMagnitude(minCoherence: Double = MIN_COHERENCE): DoubleArray {
        val shown = magnitudeWhereCoherent(minCoherence)
        val mid = frequencies.indices.filter { frequencies[it] in 200.0..2_000.0 && shown[it].isFinite() }
        val offset = if (mid.isEmpty()) 0.0 else mid.sumOf { shown[it] } / mid.size
        return DoubleArray(shown.size) { shown[it] - offset }
    }

    companion object {
        const val MIN_COHERENCE = 0.6
    }
}

/**
 * Dual-channel FFT ("transfer function") of a reference (what goes to the speaker, e.g. the phone's
 * own audio) and the microphone, so a speaker can be tuned with music instead of sweeps.
 *
 * Feed both streams with [addReference] and [addMeasurement] as they arrive; find their delay
 * with [findDelay] (or set it); then [estimate] returns the averaged transfer function H1 =
 * Sxy/Sxx and the coherence, smoothed to 1/[smoothing] octave.
 *
 * Not thread-safe: call it from one thread.
 */
class LiveTransferFunction(
    val sampleRate: Int = 48_000,
    val fftSize: Int = 16_384,
    /** Exponential averaging of the block spectra: weight of the old average (0 = none). */
    averaging: Double = 0.9,
    val smoothing: Int = 6,
    val pointsPerOctave: Int = 24,
    val maxDelaySec: Double = 1.0,
) {
    init {
        require(fftSize in 1_024..65_536 && fftSize and (fftSize - 1) == 0) { "FFT size must be a power of two in 1024..65536" }
        require(averaging in 0.0..0.99)
    }

    var averaging: Double = averaging
        set(value) {
            field = value.coerceIn(0.0, 0.99)
        }

    private val hop = fftSize / 2
    private val bufferSize = Fft.nextPowerOfTwo(max((maxDelaySec * sampleRate).toInt() + 2 * fftSize, 4 * fftSize) + DELAY_SEARCH)
    private val mask = bufferSize - 1
    private val ref = FloatArray(bufferSize)
    private val meas = FloatArray(bufferSize)
    private var refCount = 0L
    private var measCount = 0L
    private var nextBlockEnd = fftSize.toLong()

    private val window = WindowFunction.HANN.create(fftSize)
    private val fft = Fft(fftSize)
    private val bins = fftSize / 2 + 1
    private val sxx = DoubleArray(bins)
    private val syy = DoubleArray(bins)
    private val sxyRe = DoubleArray(bins)
    private val sxyIm = DoubleArray(bins)
    private var blocks = 0

    val frequencies: DoubleArray = LogGrid.create(20.0, min(20_000.0, sampleRate * 0.45), pointsPerOctave)

    var delay: DelayEstimate? = null
        private set

    /** Sets the delay by hand (samples the measurement lags the reference) and restarts the average. */
    fun setDelay(samples: Int) {
        delay = DelayEstimate(samples.coerceIn(0, (maxDelaySec * sampleRate).toInt()), sampleRate, Double.POSITIVE_INFINITY)
        reset()
    }

    /** Clears the average (keeps the delay). */
    fun reset() {
        sxx.fill(0.0)
        syy.fill(0.0)
        sxyRe.fill(0.0)
        sxyIm.fill(0.0)
        blocks = 0
        nextBlockEnd = measCount + fftSize
    }

    fun addReference(samples: FloatArray, offset: Int = 0, length: Int = samples.size - offset) {
        for (i in offset until offset + length) ref[((refCount + i - offset) and mask.toLong()).toInt()] = samples[i]
        refCount += length
    }

    /** Adds microphone samples; returns true when a new block was averaged. */
    fun addMeasurement(samples: FloatArray, offset: Int = 0, length: Int = samples.size - offset): Boolean {
        for (i in offset until offset + length) meas[((measCount + i - offset) and mask.toLong()).toInt()] = samples[i]
        measCount += length
        return processBlocks()
    }

    /**
     * Searches the delay in the last [seconds] of both streams and restarts the average with it.
     * Returns null while there is not enough audio yet.
     */
    fun findDelay(seconds: Double = 3.0): DelayEstimate? {
        val maxLag = (maxDelaySec * sampleRate).toInt()
        val n = min((seconds * sampleRate).toInt() + maxLag, bufferSize - fftSize)
        val end = min(refCount, measCount)
        if (end < n) return null
        val x = FloatArray(n) { ref[((end - n + it) and mask.toLong()).toInt()] }
        val y = FloatArray(n) { meas[((end - n + it) and mask.toLong()).toInt()] }
        val found = DelayFinder.find(x, y, sampleRate, maxLag)
        delay = found
        reset()
        return found
    }

    private fun processBlocks(): Boolean {
        val d = delay?.samples ?: return false
        var any = false
        // A block of the measurement ending at nextBlockEnd needs the reference up to nextBlockEnd − d.
        while (measCount >= nextBlockEnd && refCount >= nextBlockEnd - d) {
            if (nextBlockEnd - fftSize < measCount - bufferSize || nextBlockEnd - d - fftSize < refCount - bufferSize) {
                // Fell behind the ring buffer (should not happen with regular calls): skip ahead.
                nextBlockEnd = measCount
                continue
            }
            accumulate(nextBlockEnd - fftSize, nextBlockEnd - d - fftSize)
            nextBlockEnd += hop
            any = true
        }
        return any
    }

    private val xr = DoubleArray(fftSize)
    private val xi = DoubleArray(fftSize)
    private val yr = DoubleArray(fftSize)
    private val yi = DoubleArray(fftSize)

    private fun accumulate(measStart: Long, refStart: Long) {
        if (refStart < 0) return
        for (i in 0 until fftSize) {
            xr[i] = ref[((refStart + i) and mask.toLong()).toInt()] * window[i]
            yr[i] = meas[((measStart + i) and mask.toLong()).toInt()] * window[i]
            xi[i] = 0.0
            yi[i] = 0.0
        }
        fft.forward(xr, xi)
        fft.forward(yr, yi)
        val a = if (blocks == 0) 0.0 else averaging
        for (k in 0 until bins) {
            sxx[k] = a * sxx[k] + (1 - a) * (xr[k] * xr[k] + xi[k] * xi[k])
            syy[k] = a * syy[k] + (1 - a) * (yr[k] * yr[k] + yi[k] * yi[k])
            // Y · conj(X)
            sxyRe[k] = a * sxyRe[k] + (1 - a) * (yr[k] * xr[k] + yi[k] * xi[k])
            sxyIm[k] = a * sxyIm[k] + (1 - a) * (yi[k] * xr[k] - yr[k] * xi[k])
        }
        blocks++
    }

    /** The current estimate, null before the first block. */
    fun estimate(): TransferEstimate? {
        if (blocks == 0) return null
        val binHz = sampleRate.toDouble() / fftSize
        val half = 2.0.pow(1.0 / (2.0 * smoothing))
        val n = frequencies.size
        val mag = DoubleArray(n)
        val phase = DoubleArray(n)
        val coh = DoubleArray(n)
        for ((i, f) in frequencies.withIndex()) {
            var lo = (f / half / binHz).toInt()
            var hi = (f * half / binHz).toInt() + 1
            lo = lo.coerceIn(1, bins - 1)
            hi = hi.coerceIn(lo, bins - 1)
            var x = 0.0
            var y = 0.0
            var cr = 0.0
            var ci = 0.0
            for (k in lo..hi) {
                x += sxx[k]
                y += syy[k]
                cr += sxyRe[k]
                ci += sxyIm[k]
            }
            mag[i] = 20 * log10(max(hypot(cr, ci), 1e-30) / max(x, 1e-30))
            phase[i] = atan2(ci, cr) * 180 / PI
            coh[i] = if (x > 0 && y > 0) ((cr * cr + ci * ci) / (x * y)).coerceIn(0.0, 1.0) else 0.0
        }
        return TransferEstimate(frequencies, mag, phase, coh, delay, blocks)
    }

    companion object {
        private const val DELAY_SEARCH = 3 * 48_000
    }
}
