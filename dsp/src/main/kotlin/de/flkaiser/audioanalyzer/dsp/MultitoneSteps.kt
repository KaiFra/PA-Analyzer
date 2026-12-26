package de.flkaiser.audioanalyzer.dsp

import kotlin.math.log10

/** Turns one multitone measurement into a step of a [StepSeries]. */
object MultitoneSteps {
    /**
     * [levelDbfs] is the level the step asked for (the series steps from it). [splOffsetDb] is the SPL
     * of a full-scale sine (the sound level meter's calibration). The output level is the level of the
     * whole multitone at the microphone: its RMS level plus the energy average of the response over all
     * tones, plus 3 dB because the calibration refers to a sine's peak.
     */
    fun observe(result: MultitoneResult, levelDbfs: Double, timeSec: Double, splOffsetDb: Double): StepObservation {
        val gain = energyAverageDb(result.fundamentalDb)
        // The tone with the most distortion around it, and what the noise alone reads there.
        val rel = result.relativeDistortionDb
        val worst = rel.indices.filter { rel[it].isFinite() }.maxByOrNull { rel[it] }
        val noise = buildMap {
            put(StepMetric.MULTITONE_DISTORTION, result.noiseLimitPercent)
            worst?.let { i -> result.relativeNoiseDb[i].takeIf { it.isFinite() }?.let { put(StepMetric.MULTITONE_DISTORTION_MAX, dbToPercent(it)) } }
        }
        return StepObservation(
            levelDbfs = levelDbfs,
            timeSec = timeSec,
            frequencies = result.frequencies,
            gainDb = result.fundamentalDb,
            metrics = mapOf(
                StepMetric.MULTITONE_DISTORTION to result.totalDistortionPercent,
                StepMetric.MULTITONE_DISTORTION_MAX to (worst?.let { dbToPercent(rel[it]) } ?: Double.NaN),
                StepMetric.OUTPUT_LEVEL to result.levelDbfs + SINE_PEAK_DB + gain + splOffsetDb,
            ),
            noiseLimits = noise,
            inputPeakDbfs = result.inputPeakDbfs,
        )
    }

    /** Peak over RMS of a sine, dB. */
    private val SINE_PEAK_DB = 20.0 * log10(kotlin.math.sqrt(2.0))
}
