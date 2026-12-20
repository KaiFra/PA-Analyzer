package de.flkaiser.paanalyzer.dsp

import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

/**
 * Settings of the maximum level test: sweeps from [startDbfs] to [stopDbfs] in steps of
 * [stepDb]. The test stops early once compression or distortion pass the stop limits, so
 * speakers are not driven further than needed.
 */
data class MaxLevelSettings(
    val startDbfs: Double = -30.0,
    val stopDbfs: Double = 0.0,
    val stepDb: Double = 3.0,
    val startHz: Double = 40.0,
    val endHz: Double = 16_000.0,
    val sweepSec: Double = 2.0,
    /** Compression (level lost against a linear rise) where it counts as starting, dB. */
    val compressionLimitDb: Double = 1.0,
    /** Distortion (THD) where it counts as starting, percent. */
    val thdLimitPercent: Double = 3.0,
    /** Stop the sequence beyond these. */
    val stopCompressionDb: Double = 3.0,
    val stopThdPercent: Double = 10.0,
) {
    val steps: List<Double>
        get() {
            val n = floor((stopDbfs - startDbfs) / stepDb + 1e-9).toInt()
            return (0..n).map { startDbfs + it * stepDb }
        }

    fun validate(): List<String> = buildList {
        if (startDbfs < SweepSettings.MIN_LEVEL_DBFS || stopDbfs > 0.0 || stopDbfs <= startDbfs) add("Levels must rise from at least ${SweepSettings.MIN_LEVEL_DBFS.toInt()} to at most 0 dBFS.")
        if (stepDb !in 1.0..10.0) add("Step must be between 1 and 10 dB.")
        if (steps.size > MAX_STEPS) add("At most $MAX_STEPS steps.")
        if (!(startHz > 0 && endHz > startHz * 4)) add("Invalid frequency range.")
        if (compressionLimitDb <= 0 || stopCompressionDb < compressionLimitDb) add("Invalid compression limits.")
        if (thdLimitPercent <= 0 || stopThdPercent < thdLimitPercent) add("Invalid distortion limits.")
    }

    /** Sweep settings of one step, based on [base] (sample rate, silences, analysis). */
    fun sweepFor(levelDbfs: Double, base: SweepSettings = SweepSettings()): SweepSettings = base.copy(
        startHz = startHz,
        endHz = endHz,
        durationSec = sweepSec,
        levelDbfs = levelDbfs,
        averages = 1,
        smoothing = Smoothing.OCT_6,
    )

    companion object {
        const val MAX_STEPS = 16

        /** Ranges offered in the settings. */
        val START_HZ_RANGE = 20.0..200.0
        val END_HZ_RANGE = 2_000.0..20_000.0
        val SWEEP_SEC_RANGE = 1.0..10.0
    }
}

/** Results of one level step. Compression is relative to the first (quietest) step. */
data class LevelStep(
    val levelDbfs: Double,
    /** Average level of the response in the band (relative to the input level), dB. */
    val responseDb: Double,
    /** Level lost against a linear rise, over the whole band and in three ranges (low < 200 Hz, mid, high > 2 kHz). */
    val compressionDb: Double,
    val lowCompressionDb: Double,
    val midCompressionDb: Double,
    val highCompressionDb: Double,
    /** Average and worst THD in the band, percent. */
    val thdPercent: Double,
    val maxThdPercent: Double,
    val maxThdHz: Double,
    val inputPeakDbfs: Double,
    val clipped: Boolean,
)

data class MaxLevelResult(
    val steps: List<LevelStep>,
    /** Highest step without compression and distortion beyond the limits, null if already the first is beyond. */
    val maxCleanDbfs: Double?,
    /** First step where compression or distortion passed its limit, null if none did. */
    val compressionStartDbfs: Double?,
    val distortionStartDbfs: Double?,
    /** What limits first. */
    val limitedBy: String?,
)

/**
 * Evaluates the maximum level test: measurements of the same sweep at rising levels show where
 * the system starts to compress (the response stops rising with the input) or to distort.
 */
class MaxLevelAnalyzer(val settings: MaxLevelSettings) {

    private val steps = ArrayList<LevelStep>()
    private var reference: DoubleArray? = null

    val results: List<LevelStep> get() = steps

    /** Adds the measurement of the next step and returns its evaluation. */
    fun add(result: MeasurementResult): LevelStep {
        val f = result.frequencies
        val inBand = f.indices.filter { f[it] >= settings.startHz && f[it] <= settings.endHz }
        val ref = reference ?: result.fundamentalDb.copyOf().also { reference = it }
        fun compression(range: List<Int>): Double {
            if (range.isEmpty()) return Double.NaN
            // Median of the per-frequency loss: robust against noise in single points.
            val losses = range.map { ref[it] - result.fundamentalDb[it] }.sorted()
            return losses[losses.size / 2]
        }
        val low = inBand.filter { f[it] < LOW_HZ }
        val high = inBand.filter { f[it] > HIGH_HZ }
        val mid = inBand.filter { f[it] in LOW_HZ..HIGH_HZ }
        var sum = 0.0
        var n = 0
        var worst = Double.NEGATIVE_INFINITY
        var worstHz = Double.NaN
        for (i in inBand) {
            val t = result.thdDb[i]
            if (t.isNaN()) continue
            sum += 10.0.pow(t / 10.0)
            n++
            if (t > worst) {
                worst = t
                worstHz = f[i]
            }
        }
        val step = LevelStep(
            levelDbfs = result.settings.levelDbfs,
            responseDb = energyAverageDb(DoubleArray(inBand.size) { result.fundamentalDb[inBand[it]] }),
            compressionDb = compression(inBand),
            lowCompressionDb = compression(low),
            midCompressionDb = compression(mid),
            highCompressionDb = compression(high),
            thdPercent = if (n == 0) Double.NaN else 100.0 * kotlin.math.sqrt(sum / n),
            maxThdPercent = if (n == 0) Double.NaN else 100.0 * 10.0.pow(worst / 20.0),
            maxThdHz = worstHz,
            inputPeakDbfs = result.inputPeakDbfs,
            clipped = result.inputPeakDbfs > CLIP_DBFS,
        )
        steps += step
        return step
    }

    /** True when the sequence should end after [step]: beyond the stop limits, or the microphone clipped. */
    fun shouldStop(step: LevelStep): Boolean =
        step.clipped || step.compressionDb >= settings.stopCompressionDb || step.thdPercent >= settings.stopThdPercent

    fun result(): MaxLevelResult {
        val compressionStart = steps.firstOrNull { it.compressionDb >= settings.compressionLimitDb }?.levelDbfs
        val distortionStart = steps.firstOrNull { it.thdPercent >= settings.thdLimitPercent }?.levelDbfs
        val firstBad = listOfNotNull(compressionStart, distortionStart, steps.firstOrNull { it.clipped }?.levelDbfs).minOrNull()
        val clean = steps.lastOrNull { firstBad == null || it.levelDbfs < firstBad }?.levelDbfs
        val limitedBy = when {
            firstBad == null -> null
            steps.first { it.levelDbfs == firstBad }.clipped -> "Microphone clipping"
            compressionStart == firstBad && distortionStart == firstBad -> "Compression and distortion"
            compressionStart == firstBad -> "Compression"
            else -> "Distortion"
        }
        return MaxLevelResult(steps.toList(), clean, compressionStart, distortionStart, limitedBy)
    }

    companion object {
        const val LOW_HZ = 200.0
        const val HIGH_HZ = 2_000.0
        const val CLIP_DBFS = -0.5

        fun percentToDb(percent: Double): Double = 20.0 * log10(max(percent, 1e-9) / 100.0)
    }
}
