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
        return StepObservation(
            levelDbfs = levelDbfs,
            timeSec = timeSec,
            frequencies = result.frequencies,
            gainDb = result.fundamentalDb,
            metrics = mapOf(
                StepMetric.MULTITONE_DISTORTION to result.totalDistortionPercent,
                StepMetric.OUTPUT_LEVEL to result.levelDbfs + SINE_PEAK_DB + gain + splOffsetDb,
            ),
            noiseLimits = mapOf(StepMetric.MULTITONE_DISTORTION to result.noiseLimitPercent),
            inputPeakDbfs = result.inputPeakDbfs,
        )
    }

    /** Peak over RMS of a sine, dB. */
    private val SINE_PEAK_DB = 20.0 * log10(kotlin.math.sqrt(2.0))
}
