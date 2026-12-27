package de.flkaiser.audioanalyzer.dsp

import org.junit.Test
import kotlin.math.tanh
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MultitoneStepsTest {

    private val base = MultitoneSettings(periodSec = 0.7, averages = 2, tonesPerOctave = 3, crestFactorDb = 12.0)

    /** Plays the multitone at [level] through [system] (with some latency and noise) and analyses it. */
    private fun measure(level: Double, system: (Double) -> Double): MultitoneResult {
        val signal = MultitoneSignal(base.copy(levelDbfs = level))
        val playback = MultitonePlayback(signal)
        val played = playback.render()
        val random = java.util.Random(3)
        val recording = FloatArray(playback.recordSamples) { i ->
            val j = i - 2_400
            val v = if (j in played.indices) system(played[j].toDouble()) else 0.0
            (v + 1e-5 * random.nextGaussian()).toFloat()
        }
        return MultitoneAnalyzer(signal).analyze(recording)
    }

    @Test
    fun linearSystemGivesFlatStepsAndOutputLevelFollowsTheDrive() {
        val quiet = MultitoneSteps.observe(measure(-30.0) { 0.5 * it }, -30.0, 0.0, splOffsetDb = 120.0)
        val loud = MultitoneSteps.observe(measure(-18.0) { 0.5 * it }, -18.0, 5.0, splOffsetDb = 120.0)
        assertEquals(12.0, loud.metrics.getValue(StepMetric.OUTPUT_LEVEL) - quiet.metrics.getValue(StepMetric.OUTPUT_LEVEL), 0.3)
        // Gain 0.5 (-6 dB), RMS -30 dBFS: the sine-referenced level is 3 dB above the RMS.
        assertEquals(120.0 - 30.0 - 6.0 + 3.0, quiet.metrics.getValue(StepMetric.OUTPUT_LEVEL), 0.5)
        assertTrue(quiet.metrics.getValue(StepMetric.MULTITONE_DISTORTION) < 1.0)
        // Nothing but noise between the tones.
        assertTrue(quiet.certain(StepMetric.MULTITONE_DISTORTION) < 0.1 * quiet.metrics.getValue(StepMetric.MULTITONE_DISTORTION))
    }

    @Test
    fun seriesStopsAtTheDistortionLimit() {
        val plan = StepPlan(
            startDbfs = -36.0, stopDbfs = -12.0, stepDb = 6.0, fineSteps = false,
            limits = listOf(StepLimit(StepMetric.MULTITONE_DISTORTION, 5.0), StepLimit(StepMetric.COMPRESSION, 6.0)),
        )
        assertTrue(plan.validate(StepKind.MULTITONE, maxLevelDbfs = -base.crestFactorDb).isEmpty())
        val series = StepSeries(plan, StepKind.MULTITONE)
        while (true) {
            val level = series.nextLevel() ?: break
            series.add(MultitoneSteps.observe(measure(level) { tanh(3 * it) / 3 }, level, 0.0, 120.0))
        }
        val stop = assertNotNull(series.stop)
        assertEquals(StepMetric.MULTITONE_DISTORTION, stop.metric)
        assertTrue(series.points.size >= 2, "stopped after ${series.points.size} steps")
        // The distortion rises with the level, and the response compresses.
        val d = series.points.map { it[StepMetric.MULTITONE_DISTORTION] }
        assertTrue(d.last() > d.first())
        assertTrue(series.points.last()[StepMetric.COMPRESSION] > 0.0)
    }
}
