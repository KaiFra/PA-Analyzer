package de.flkaiser.audioanalyzer.dsp

import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/** The sweep of a stepped measurement; its level comes from the step. */
data class StepSweep(
    val startHz: Double = 40.0,
    val endHz: Double = 16_000.0,
    val sweepSec: Double = 2.0,
) {
    fun validate(): List<String> = buildList {
        if (startHz !in START_HZ_RANGE || endHz !in END_HZ_RANGE || endHz < startHz * SweepSettings.MIN_SPAN_RATIO) add("Invalid frequency range.")
        if (sweepSec !in SWEEP_SEC_RANGE) add("Sweep length must be between ${SWEEP_SEC_RANGE.start.toInt()} and ${SWEEP_SEC_RANGE.endInclusive.toInt()} s.")
    }

    /** Sweep settings of one step at [levelDbfs], based on [base] (sample rate, silences). */
    fun sweepFor(levelDbfs: Double, base: SweepSettings = SweepSettings()): SweepSettings = base.copy(
        startHz = startHz,
        endHz = endHz,
        durationSec = sweepSec,
        levelDbfs = levelDbfs,
        averages = 1,
        smoothing = Smoothing.OCT_6,
    )

    companion object {
        /** Ranges offered in the settings. */
        val START_HZ_RANGE = 20.0..200.0
        val END_HZ_RANGE = 2_000.0..20_000.0
        val SWEEP_SEC_RANGE = 1.0..10.0
    }
}

/** Turns one sweep measurement into a step of a [StepSeries]. */
object SweepSteps {
    /**
     * [splOffsetDb] maps the microphone to sound pressure: the SPL of a full-scale sine (the sound
     * level meter's calibration). The output level is the sine level at the microphone, energy
     * average from 200 Hz to 2 kHz, as the sound level meter would show it while the sweep passes.
     */
    fun observe(result: MeasurementResult, timeSec: Double, splOffsetDb: Double): StepObservation {
        val f = result.frequencies
        var sum = 0.0
        var n = 0
        var worst = Double.NEGATIVE_INFINITY
        for (i in f.indices) {
            val t = result.thdDb[i]
            if (t.isNaN()) continue
            sum += 10.0.pow(t / 10.0)
            n++
            worst = max(worst, t)
        }
        val mid = f.indices.filter { f[it] in StepSeries.LOW_HZ..StepSeries.HIGH_HZ && result.fundamentalDb[it].isFinite() }
            .ifEmpty { f.indices.filter { result.fundamentalDb[it].isFinite() } }
        val gain = if (mid.isEmpty()) Double.NaN else energyAverageDb(DoubleArray(mid.size) { result.fundamentalDb[mid[it]] })
        val level = result.settings.levelDbfs
        val metrics = HashMap<StepMetric, Double>()
        metrics[StepMetric.THD] = if (n == 0) Double.NaN else 100.0 * sqrt(sum / n)
        metrics[StepMetric.THD_MAX] = if (n == 0) Double.NaN else dbToPercent(worst)
        for ((metric, order) in HARMONICS) {
            metrics[metric] = result.harmonics.firstOrNull { it.order == order }?.let { h -> worstPercent(h.levelDb) } ?: Double.NaN
        }
        metrics[StepMetric.OUTPUT_LEVEL] = level + gain + splOffsetDb
        // Rub & buzz: the frame with the most residual, and what the noise alone reads there.
        val noise = HashMap<StepMetric, Double>()
        val rb = result.rubBuzz
        val rms = worstIndex(rb.rmsDb)
        metrics[StepMetric.RUB_BUZZ] = rms?.let { dbToPercent(rb.rmsDb[it]) } ?: Double.NaN
        rms?.let { i -> rb.noiseFloorDb.getOrNull(i)?.takeIf { it.isFinite() }?.let { noise[StepMetric.RUB_BUZZ] = dbToPercent(it) } }
        val peak = worstIndex(rb.peakDb)
        metrics[StepMetric.RUB_BUZZ_PEAK] = peak?.let { dbToPercent(rb.peakDb[it]) } ?: Double.NaN
        peak?.let { i ->
            rb.noiseFloorDb.getOrNull(i)?.takeIf { it.isFinite() }?.let { noise[StepMetric.RUB_BUZZ_PEAK] = dbToPercent(it + NOISE_CREST_DB) }
        }
        return StepObservation(
            levelDbfs = level,
            timeSec = timeSec,
            frequencies = f,
            gainDb = result.fundamentalDb,
            metrics = metrics,
            noiseLimits = noise,
            inputPeakDbfs = result.inputPeakDbfs,
        )
    }

    private val HARMONICS = listOf(StepMetric.H2 to 2, StepMetric.H3 to 3, StepMetric.H4 to 4, StepMetric.H5 to 5)

    /**
     * Peaks of noise in a rub & buzz frame lie about this much above its RMS (the largest of some
     * thousand Gaussian samples), so a peak limit only counts clearly above what noise would read.
     */
    const val NOISE_CREST_DB = 12.0

    private fun worstIndex(db: DoubleArray): Int? = db.indices.filter { db[it].isFinite() }.maxByOrNull { db[it] }

    private fun worstPercent(db: DoubleArray): Double = worstIndex(db)?.let { dbToPercent(db[it]) } ?: Double.NaN

}
