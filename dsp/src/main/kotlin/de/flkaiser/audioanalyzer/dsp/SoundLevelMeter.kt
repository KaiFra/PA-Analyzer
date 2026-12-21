package de.flkaiser.audioanalyzer.dsp

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/** Exponential time weighting of a sound level meter (IEC 61672-1). */
enum class TimeWeighting(val label: String, val tauSec: Double) {
    FAST("Fast", 0.125),
    SLOW("Slow", 1.0),
}

/**
 * Maps digital levels to sound pressure levels. [offsetDb] is the SPL that a full-scale sine
 * (0 dBFS in the live analyzer's convention) would produce, so a sine with peak amplitude a reads
 * 20·log10(a) + offsetDb. Phones typically reach 0 dBFS somewhere around 110 to 125 dB SPL.
 */
data class LevelCalibration(val offsetDb: Double = DEFAULT_OFFSET_DB, val calibrated: Boolean = false) {

    /** Level in dB for a mean square value of the (−1..1) signal. */
    fun levelOfMeanSquare(meanSquare: Double): Double = 10.0 * log10(max(2.0 * meanSquare, MS_FLOOR)) + offsetDb

    /** Level in dB for a peak amplitude. */
    fun levelOfPeak(amplitude: Double): Double = 20.0 * log10(max(abs(amplitude), 1e-10)) + offsetDb

    /**
     * Calibrates so the meter, which currently reads [currentReadingDb] with this calibration,
     * would read [referenceDb] (from a calibrator or a reference meter) instead.
     */
    fun calibratedTo(currentReadingDb: Double, referenceDb: Double): LevelCalibration =
        LevelCalibration(offsetDb + (referenceDb - currentReadingDb), calibrated = true)

    companion object {
        /** A rough guess for an uncalibrated phone microphone. */
        const val DEFAULT_OFFSET_DB = 120.0
        private const val MS_FLOOR = 1e-14
    }
}

/** One reading of the [SoundLevelMeter], all in dB re 20 µPa (or dBFS + offset when uncalibrated). */
data class LevelReading(
    /** End of the reading's interval, seconds since the meter started. */
    val timeSec: Double,
    /** Length of the interval that [laeqDb], [lceqDb], [lafMaxDb] and [lcPeakDb] cover. */
    val durationSec: Double,
    /** Time-weighted A level at the end of the interval (LAF or LAS). */
    val laDb: Double,
    /** Time-weighted C level at the end of the interval. */
    val lcDb: Double,
    /** Time-weighted Z (unweighted) level at the end of the interval. */
    val lzDb: Double,
    /** Equivalent A level of the interval. */
    val laeqDb: Double,
    /** Equivalent C level of the interval. */
    val lceqDb: Double,
    /** Maximum time-weighted A level within the interval. */
    val lafMaxDb: Double,
    /** C-weighted peak level within the interval. */
    val lcPeakDb: Double,
    /** Equivalent A level since the meter was started or reset. */
    val laeqTotalDb: Double,
    /** Highest C peak since the meter was started or reset. */
    val lcPeakMaxDb: Double,
    /** Largest input sample in the interval, dBFS (0 = clipping). */
    val inputPeakDbfs: Double,
)

/**
 * A sound level meter on an audio stream: A, C and Z weighting, Fast or Slow time weighting,
 * equivalent levels (Leq) and C-weighted peak. Every [intervalMs] [process] returns a
 * [LevelReading].
 *
 * Not thread-safe: call it from one thread.
 */
class SoundLevelMeter(
    val sampleRate: Int,
    var calibration: LevelCalibration = LevelCalibration(),
    timeWeighting: TimeWeighting = TimeWeighting.FAST,
    val intervalMs: Int = 100,
) {
    init {
        require(sampleRate > 0) { "Invalid sample rate $sampleRate" }
        require(intervalMs in 10..10_000) { "The interval must be between 10 ms and 10 s" }
    }

    private val fs = sampleRate.toDouble()
    private val aFilter = FrequencyWeighting.A.filter(fs)
    private val cFilter = FrequencyWeighting.C.filter(fs)
    private val samplesPerReading = max(1, (fs * intervalMs / 1000.0).roundToInt())

    var timeWeighting: TimeWeighting = timeWeighting
        set(value) {
            field = value
            decay = exp(-1.0 / (value.tauSec * fs))
        }
    private var decay = exp(-1.0 / (timeWeighting.tauSec * fs))

    // Time-weighted mean squares.
    private var aMs = 0.0
    private var cMs = 0.0
    private var zMs = 0.0

    // Interval accumulators.
    private var count = 0
    private var aSum = 0.0
    private var cSum = 0.0
    private var aMaxMs = 0.0
    private var cPeak = 0.0
    private var inputPeak = 0.0

    // Totals since reset.
    private var totalSamples = 0L
    private var totalASum = 0.0
    private var totalCPeak = 0.0
    private var streamSamples = 0L

    /** Clears the totals (Leq since start, peak hold). The time-weighted levels keep running. */
    fun resetTotals() {
        totalSamples = 0
        totalASum = 0.0
        totalCPeak = 0.0
    }

    /** Adds samples (−1..1); returns the readings completed during them (usually none or one). */
    fun process(samples: FloatArray, offset: Int = 0, length: Int = samples.size - offset): List<LevelReading> {
        var out: MutableList<LevelReading>? = null
        val k = 1.0 - decay
        for (i in offset until offset + length) {
            val x = samples[i].toDouble()
            val a = aFilter.process(x)
            val c = cFilter.process(x)
            val a2 = a * a
            val c2 = c * c
            aMs += k * (a2 - aMs)
            cMs += k * (c2 - cMs)
            zMs += k * (x * x - zMs)
            aSum += a2
            cSum += c2
            if (aMs > aMaxMs) aMaxMs = aMs
            val ac = abs(c)
            if (ac > cPeak) cPeak = ac
            val ax = abs(x)
            if (ax > inputPeak) inputPeak = ax
            streamSamples++
            if (++count >= samplesPerReading) {
                (out ?: mutableListOf<LevelReading>().also { out = it }) += reading()
            }
        }
        return out ?: emptyList()
    }

    private fun reading(): LevelReading {
        totalSamples += count
        totalASum += aSum
        if (cPeak > totalCPeak) totalCPeak = cPeak
        val cal = calibration
        val r = LevelReading(
            timeSec = streamSamples / fs,
            durationSec = count / fs,
            laDb = cal.levelOfMeanSquare(aMs),
            lcDb = cal.levelOfMeanSquare(cMs),
            lzDb = cal.levelOfMeanSquare(zMs),
            laeqDb = cal.levelOfMeanSquare(aSum / count),
            lceqDb = cal.levelOfMeanSquare(cSum / count),
            lafMaxDb = cal.levelOfMeanSquare(aMaxMs),
            lcPeakDb = cal.levelOfPeak(cPeak),
            laeqTotalDb = cal.levelOfMeanSquare(totalASum / totalSamples),
            lcPeakMaxDb = cal.levelOfPeak(totalCPeak),
            inputPeakDbfs = 20.0 * log10(max(inputPeak, 1e-10)),
        )
        count = 0
        aSum = 0.0
        cSum = 0.0
        aMaxMs = 0.0
        cPeak = 0.0
        inputPeak = 0.0
        return r
    }
}

/** Energetic mean of levels in dB, weighted by [durations] (equal weights when null). */
fun energyAverageDb(levels: DoubleArray, durations: DoubleArray? = null): Double {
    require(durations == null || durations.size == levels.size)
    var sum = 0.0
    var weight = 0.0
    for (i in levels.indices) {
        if (!levels[i].isFinite()) continue
        val w = durations?.get(i) ?: 1.0
        sum += w * 10.0.pow(levels[i] / 10.0)
        weight += w
    }
    return if (weight == 0.0) Double.NaN else 10.0 * log10(sum / weight)
}
