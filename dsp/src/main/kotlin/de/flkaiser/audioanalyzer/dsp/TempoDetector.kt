package de.flkaiser.audioanalyzer.dsp

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** A tempo reading of [TempoDetector.estimate]. */
data class TempoEstimate(
    val bpm: Double,
    /** 0 (noise) .. 1 (perfectly periodic). Readings below ~0.1 are guesses. */
    val confidence: Double,
)

/**
 * Estimates the tempo of an audio signal.
 *
 * 1. The signal runs through the user's [BandFilter] (high/low pass).
 * 2. Every ~5 ms the loudness is measured; rises in loudness ("onsets", like a drum hit) form
 *    the onset envelope.
 * 3. The autocorrelation of the last [windowSeconds] of that envelope shows which beat period
 *    repeats best. Harmonic weighting and a mild preference for tempos around 120 BPM resolve
 *    half/double tempo ambiguities.
 */
class TempoDetector(
    val sampleRate: Double,
    settings: TempoSettings = TempoSettings(),
    val windowSeconds: Double = 8.0,
    /** Minimum amount of audio before the first estimate. */
    val minSeconds: Double = 3.0,
) {
    /** Number of samples per envelope frame. */
    val hopSize: Int = max(1, (sampleRate / TARGET_ENVELOPE_RATE).roundToInt())

    val envelopeRate: Double get() = sampleRate / hopSize

    private val capacity = ceil(windowSeconds * envelopeRate).toInt()
    private val onsets = DoubleArray(capacity) // ring buffer
    private var written = 0 // total frames written

    private var hopEnergy = 0.0
    private var hopFill = 0
    private val hopEnergies = DoubleArray(ENERGY_HOPS)
    private var hopIndex = 0
    private var previousDb = Double.NEGATIVE_INFINITY

    private var onsetAverage = 0.0
    private var lastBeatFrame = Int.MIN_VALUE / 2
    private var scratch = DoubleArray(0)

    /** Loudness of the filtered signal of the last frame, in dB full scale. */
    var levelDb: Double = Double.NEGATIVE_INFINITY
        private set

    /** Total number of envelope frames analysed so far. */
    val framesProcessed: Int get() = written

    /** 0..1: how much of the audio needed for the first estimate has arrived. */
    val warmUp: Double get() = (written / (minSeconds * envelopeRate)).coerceIn(0.0, 1.0)

    private var filter: BandFilter

    /**
     * The filter and range settings. Changing the filter or noise gate restarts the analysis
     * because the old envelope was measured differently; the tempo range applies at once.
     */
    var settings: TempoSettings = settings.normalized()
        set(value) {
            val n = value.normalized()
            if (n == field) return
            val filterChanged = n.highPassHz != field.highPassHz || n.lowPassHz != field.lowPassHz || n.noiseGateDb != field.noiseGateDb
            field = n
            if (filterChanged) {
                filter = createFilter()
                reset()
            }
        }

    init {
        filter = createFilter()
    }

    private fun createFilter() = BandFilter(sampleRate, settings.highPassHz, settings.lowPassHz)

    fun reset() {
        filter.reset()
        written = 0
        hopEnergy = 0.0
        hopFill = 0
        hopEnergies.fill(0.0)
        hopIndex = 0
        previousDb = Double.NEGATIVE_INFINITY
        onsetAverage = 0.0
        lastBeatFrame = Int.MIN_VALUE / 2
        levelDb = Double.NEGATIVE_INFINITY
    }

    /**
     * Feeds [count] samples (−1..1) of [samples] from [offset]. Returns the number of beats (onset
     * peaks) detected in them, to flash a beat indicator.
     */
    fun addSamples(samples: FloatArray, offset: Int = 0, count: Int = samples.size - offset): Int {
        if (scratch.size < count) scratch = DoubleArray(count)
        for (i in 0 until count) scratch[i] = samples[offset + i].toDouble()
        return addFiltered(count)
    }

    fun addSamples(samples: DoubleArray): Int {
        if (scratch.size < samples.size) scratch = DoubleArray(samples.size)
        samples.copyInto(scratch)
        return addFiltered(samples.size)
    }

    private fun addFiltered(count: Int): Int {
        filter.processInPlace(scratch, 0, count)
        var beats = 0
        for (i in 0 until count) {
            val s = scratch[i]
            hopEnergy += s * s
            if (++hopFill == hopSize) {
                if (finishFrame(hopEnergy / hopSize)) beats++
                hopEnergy = 0.0
                hopFill = 0
            }
        }
        return beats
    }

    private fun finishFrame(meanSquare: Double): Boolean {
        // Level over a sliding window of ~20 ms: long enough for full periods of bass notes
        // (no ripple), short enough to keep the attack of a drum hit sharp.
        hopEnergies[hopIndex] = meanSquare
        hopIndex = (hopIndex + 1) % ENERGY_HOPS
        val energy = hopEnergies.sum() / ENERGY_HOPS
        levelDb = 10 * log10(energy + 1e-12)

        // Below the noise gate everything counts as silence. Working in dB makes the detection
        // independent of the input volume.
        val db = max(levelDb, settings.noiseGateDb)
        val onset = if (previousDb.isFinite()) max(0.0, db - previousDb) else 0.0
        previousDb = db

        onsets[written % capacity] = onset
        written++

        // Beat indicator: a clear peak over the recent average, at most once per fraction of the
        // fastest allowed beat.
        val refractory = (0.6 * 60 / settings.maxBpm * envelopeRate).roundToInt()
        val isBeat = onset > 1.5 && onset > 3 * onsetAverage && written - lastBeatFrame > refractory
        if (isBeat) lastBeatFrame = written
        onsetAverage += (onset - onsetAverage) / envelopeRate // ~1 s average
        return isBeat
    }

    /** The most recent [count] onset envelope values (dB rises), oldest first, padded with zeros. */
    fun recentEnvelope(count: Int): DoubleArray {
        val n = min(count, min(written, capacity))
        val out = DoubleArray(count)
        for (i in 0 until n) out[count - n + i] = onsets[(written - n + i) % capacity]
        return out
    }

    /** Current tempo estimate, or null if there is not enough (or no periodic) signal yet. */
    fun estimate(): TempoEstimate? {
        val n = min(written, capacity)
        if (n < minSeconds * envelopeRate) return null

        // Chronological copy, lightly smoothed so the autocorrelation peaks get wide enough for
        // sub-frame interpolation, then made zero-mean.
        val raw = DoubleArray(n) { onsets[(written - n + it) % capacity] }
        val x = DoubleArray(n)
        var mean = 0.0
        for (i in 0 until n) {
            var sum = 0.0
            var weight = 0.0
            for (k in KERNEL.indices) {
                val j = i + k - KERNEL.size / 2
                if (j < 0 || j >= n) continue
                sum += raw[j] * KERNEL[k]
                weight += KERNEL[k]
            }
            x[i] = sum / weight
            mean += x[i]
        }
        mean /= n
        for (i in 0 until n) x[i] -= mean

        val rate = envelopeRate
        val lagMin = max(2, floor(60 * rate / settings.maxBpm).toInt())
        val lagMax = min(n / 2, ceil(60 * rate / settings.minBpm).toInt())
        if (lagMax <= lagMin) return null
        val acfLength = min(n - 1, 2 * lagMax + 2)

        val r = DoubleArray(acfLength + 1)
        for (lag in 0..acfLength) {
            var sum = 0.0
            for (i in 0 until n - lag) sum += x[i] * x[i + lag]
            r[lag] = sum / (n - lag) // unbiased
        }
        if (r[0] <= 1e-9) return null // silence or a constant signal

        // Prefer tempos near 120 BPM (log-normal, 1.5 octaves wide), clamped into the range.
        val preferred = 120.0.coerceIn(settings.minBpm, settings.maxBpm)
        var bestLag = -1
        var bestScore = Double.NEGATIVE_INFINITY
        for (lag in lagMin..lagMax) {
            if (r[lag] <= 0) continue
            // Local maxima only: a beat period is a peak of the autocorrelation.
            if (r[lag] < r[lag - 1] || r[lag] < r[lag + 1]) continue
            val harmonic = if (2 * lag <= acfLength) max(0.0, r[2 * lag]) else 0.0
            val octaves = ln(60 * rate / lag / preferred) / LN2
            val prior = exp(-0.5 * (octaves / 1.5).pow(2))
            val score = (r[lag] + 0.5 * harmonic) * prior
            if (score > bestScore) {
                bestScore = score
                bestLag = lag
            }
        }
        if (bestLag < 0) return null

        // Parabolic interpolation around the peak for sub-frame precision.
        val a = r[bestLag - 1]
        val b = r[bestLag]
        val c = r[bestLag + 1]
        val denominator = a - 2 * b + c
        val offset = (if (abs(denominator) > 1e-12) 0.5 * (a - c) / denominator else 0.0).coerceIn(-0.5, 0.5)
        val bpm = (60 * rate / (bestLag + offset)).coerceIn(settings.minBpm, settings.maxBpm)
        return TempoEstimate(bpm, (b / r[0]).coerceIn(0.0, 1.0))
    }

    private companion object {
        const val TARGET_ENVELOPE_RATE = 200.0
        const val ENERGY_HOPS = 4
        val KERNEL = doubleArrayOf(1.0, 2.0, 3.0, 2.0, 1.0)
        val LN2 = ln(2.0)
    }
}

/** Stabilises the displayed tempo: the median of the last few confident estimates, so a single outlier does not make the number jump. */
class TempoSmoother(val size: Int = 5, val minConfidence: Double = 0.1) {
    private val values = ArrayDeque<Double>()

    val value: Double?
        get() {
            if (values.isEmpty()) return null
            val sorted = values.sorted()
            val mid = sorted.size / 2
            return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
        }

    /** Adds an estimate and returns the smoothed tempo. */
    fun add(estimate: TempoEstimate?): Double? {
        if (estimate != null && estimate.confidence >= minConfidence) {
            values.addLast(estimate.bpm)
            if (values.size > size) values.removeFirst()
        }
        return value
    }

    fun reset() = values.clear()
}
