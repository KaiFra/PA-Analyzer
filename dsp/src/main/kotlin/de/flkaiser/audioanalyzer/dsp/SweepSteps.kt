package de.flkaiser.audioanalyzer.dsp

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
     *
     * [noise] is the same measurement with nothing but the background noise
     * ([PreparedMeasurement.noiseOnly]); without it, harmonic distortion counts as it is read.
     */
    fun observe(result: MeasurementResult, timeSec: Double, splOffsetDb: Double, noise: MeasurementResult? = null): StepObservation {
        val f = result.frequencies
        val mid = f.indices.filter { f[it] in StepSeries.LOW_HZ..StepSeries.HIGH_HZ && result.fundamentalDb[it].isFinite() }
            .ifEmpty { f.indices.filter { result.fundamentalDb[it].isFinite() } }
        val gain = if (mid.isEmpty()) Double.NaN else energyAverageDb(DoubleArray(mid.size) { result.fundamentalDb[mid[it]] })
        val level = result.settings.levelDbfs
        val metrics = HashMap<StepMetric, Double>()
        val certain = HashMap<StepMetric, Double>()
        metrics[StepMetric.OUTPUT_LEVEL] = level + gain + splOffsetDb

        // THD averaged over the range. If that is mostly noise, the part from frequencies clearly above it remains.
        val measured = f.indices.filter { !result.thdDb[it].isNaN() }
        fun average(db: DoubleArray, from: List<Int>) = 100.0 * sqrt(from.sumOf { 10.0.pow(db[it] / 10.0) } / measured.size)
        val thd = if (measured.isEmpty()) Double.NaN else average(result.thdDb, measured)
        metrics[StepMetric.THD] = thd
        if (noise != null && thd < StepSeries.NOISE_MARGIN * average(noise.thdDb, measured)) {
            certain[StepMetric.THD] = average(result.thdDb, measured.filter { result.thdDb[it] >= noise.thdDb[it] + SINGLE_FREQUENCY_DB })
        }

        fun worst(metric: StepMetric, db: DoubleArray, noiseDb: DoubleArray?, marginDb: Double) {
            val w = worstOf(db, noiseDb, marginDb)
            metrics[metric] = w.percent
            if (!w.certain) certain[metric] = 0.0
        }
        worst(StepMetric.THD_MAX, result.thdDb, noise?.thdDb, SINGLE_FREQUENCY_DB)
        for ((metric, order) in HARMONICS) {
            val h = result.harmonics.firstOrNull { it.order == order }
            if (h == null) metrics[metric] = Double.NaN
            else worst(metric, h.levelDb, noise?.harmonics?.firstOrNull { it.order == order }?.levelDb, SINGLE_FREQUENCY_DB)
        }
        val rb = result.rubBuzz
        worst(StepMetric.RUB_BUZZ, rb.rmsDb, rb.noiseFloorDb, NOISE_MARGIN_DB)
        worst(StepMetric.RUB_BUZZ_PEAK, rb.peakDb, rb.noiseFloorDb, NOISE_MARGIN_DB + NOISE_CREST_DB)
        return StepObservation(
            levelDbfs = level,
            timeSec = timeSec,
            frequencies = f,
            gainDb = result.fundamentalDb,
            metrics = metrics,
            certain = certain,
            inputPeakDbfs = result.inputPeakDbfs,
            snrDb = result.irSnrDb,
            excessNoiseDb = if (noise == null) Double.NaN else noise.irSnrDb - result.irSnrDb,
        )
    }

    /** The highest value over frequency in percent, and whether it is [certain] to be more than noise. */
    internal class Worst(val percent: Double, val certain: Boolean)

    /**
     * The highest of [db] among the frequencies at least [marginDb] above what the noise alone reads
     * there; the highest of all when there are none. A frequency with little signal (the bass below the
     * speaker's range) reads high from noise alone and must not hide one that really distorts. Where
     * [noiseDb] is unknown, the value counts.
     */
    internal fun worstOf(db: DoubleArray, noiseDb: DoubleArray?, marginDb: Double): Worst {
        fun highest(keep: (Int) -> Boolean) = db.indices.filter { db[it].isFinite() && keep(it) }.maxByOrNull { db[it] }
        val clear = highest { i -> noiseDb?.getOrNull(i)?.takeIf { it.isFinite() }?.let { db[i] >= it + marginDb } ?: true }
        val i = clear ?: highest { true }
        return Worst(if (i == null) Double.NaN else dbToPercent(db[i]), certain = clear != null)
    }

    private val HARMONICS = listOf(StepMetric.H2 to 2, StepMetric.H3 to 3, StepMetric.H4 to 4, StepMetric.H5 to 5)

    /**
     * Peaks of noise in a rub & buzz frame lie about this much above its RMS (the largest of some
     * thousand Gaussian samples), so a peak limit only counts clearly above what noise would read.
     */
    const val NOISE_CREST_DB = 12.0

    /** [StepSeries.NOISE_MARGIN] in dB. */
    internal val NOISE_MARGIN_DB = percentToDb(100.0 * StepSeries.NOISE_MARGIN)

    /**
     * The margin for harmonics at one single frequency. The noise in so narrow a band fluctuates by
     * several dB, and among some hundred frequencies one is always unlucky.
     */
    internal const val SINGLE_FREQUENCY_DB = 10.0
}
