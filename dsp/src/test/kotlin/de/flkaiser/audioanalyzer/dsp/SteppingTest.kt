package de.flkaiser.audioanalyzer.dsp

import org.junit.Test
import kotlin.math.tanh
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SteppingTest {

    private val sweep = StepSweep(startHz = 40.0, endHz = 16_000.0, sweepSec = 1.5)
    private val base = SweepSettings(preSilenceSec = 0.3, postSilenceSec = 0.7)
    private val plan = StepPlan(startDbfs = -24.0, stopDbfs = 0.0, stepDb = 6.0, fineSteps = false)

    /** Runs the series through [system] like the app does: measure, add, ask for the next level. */
    private fun run(system: (DoubleArray) -> DoubleArray, plan: StepPlan = this.plan): StepSeries {
        val series = StepSeries(plan, StepKind.SWEEP)
        var time = 0.0
        while (true) {
            val level = series.nextLevel() ?: break
            val s = sweep.sweepFor(level, base)
            val recording = SimulatedSystem.record(s, noiseDbfs = -100.0, system = system)
            series.add(SweepSteps.observe(MeasurementAnalyzer(s).analyze(recording), time, splOffsetDb = 120.0))
            time += 3.0
        }
        return series
    }

    /** A step of a made-up measurement: flat response [gainDb], the given metrics. */
    private fun observation(level: Double, gainDb: Double, metrics: Map<StepMetric, Double> = emptyMap(), noise: Map<StepMetric, Double> = emptyMap(), peak: Double = -10.0) =
        StepObservation(level, 0.0, doubleArrayOf(100.0, 1_000.0, 5_000.0), DoubleArray(3) { gainDb }, metrics, noise, peak)

    @Test
    fun plannedLevelsRiseToTheStopLevel() {
        assertEquals(listOf(-24.0, -18.0, -12.0, -6.0, 0.0), plan.plannedLevels)
        // The stop level is always included.
        assertEquals(listOf(-30.0, -27.0, -24.0, -22.0), StepPlan(startDbfs = -30.0, stopDbfs = -22.0, stepDb = 3.0).plannedLevels)
        assertEquals(List(5) { -12.0 }, StepPlan(parameter = StepParameter.REPEAT, repeatLevelDbfs = -12.0, repeats = 5).plannedLevels)
        val s = sweep.sweepFor(-12.0, base)
        assertEquals(-12.0, s.levelDbfs)
        assertEquals(40.0, s.startHz)
        assertEquals(1.5, s.durationSec)
        assertTrue(s.validate().isEmpty())
    }

    @Test
    fun invalidPlansAreReported() {
        assertTrue(StepPlan().validate().isEmpty())
        assertTrue(StepPlan(stopDbfs = 3.0).validate().isNotEmpty())
        assertTrue(StepPlan(stepDb = 0.5).validate().isNotEmpty())
        assertTrue(StepPlan(startDbfs = -60.0, stepDb = 1.0).validate().isNotEmpty())
        // Multitone can't go to 0 dBFS (its peaks are higher than its level).
        assertTrue(StepPlan(stopDbfs = -6.0).validate(StepKind.MULTITONE, maxLevelDbfs = -12.0).isNotEmpty())
        assertTrue(StepPlan(stopDbfs = -12.0).validate(StepKind.MULTITONE, maxLevelDbfs = -12.0).isEmpty())
        // A series without any limit is refused: it would play to the end whatever happens.
        val noLimits = StepPlan(limits = StepLimit.DEFAULTS.map { it.copy(enabled = false) })
        assertTrue(noLimits.validate().isNotEmpty())
        // THD is a sweep limit; for the multitone only its own distortion counts.
        val thdOnly = StepPlan(limits = StepLimit.DEFAULTS.map { it.copy(enabled = it.metric == StepMetric.THD) })
        assertTrue(thdOnly.validate(StepKind.SWEEP).isEmpty())
        assertTrue(thdOnly.validate(StepKind.MULTITONE, -12.0).isNotEmpty())
        assertTrue(StepPlan(parameter = StepParameter.REPEAT, repeats = 1).validate().isNotEmpty())
        assertTrue(StepSweep().validate().isEmpty())
        assertTrue(StepSweep(sweepSec = 20.0).validate().isNotEmpty())
    }

    @Test
    fun linearSystemIsCleanAllTheWay() {
        val series = run(SimulatedSystem.memoryless { 0.5 * it })
        val summary = series.summary()
        assertEquals(5, summary.points.size)
        for (p in summary.points) {
            assertEquals(0.0, p[StepMetric.COMPRESSION], 0.1)
            assertTrue(p[StepMetric.THD] < 0.5, "THD ${p[StepMetric.THD]}")
            assertFalse(p.clipped)
        }
        assertTrue(summary.complete)
        assertNull(summary.stop)
        assertEquals(0.0, summary.lastClean!!.levelDbfs)
        assertTrue(summary.reached.isEmpty())
        // Gain 0.5 is -6 dB: the output level follows the drive 1:1.
        val out = summary.points.map { it[StepMetric.OUTPUT_LEVEL] }
        assertEquals(120.0 - 6.0 - 24.0, out.first(), 0.3)
        for (i in 1 until out.size) assertEquals(6.0, out[i] - out[i - 1], 0.2)
    }

    @Test
    fun softLimiterStopsBeforeTheLoudestStep() {
        // tanh(4x)/4: linear for quiet signals, compressing and distorting towards full scale.
        val series = run(SimulatedSystem.memoryless { tanh(4 * it) / 4 })
        val summary = series.summary()
        val pts = summary.points
        assertEquals(0.0, pts[0][StepMetric.COMPRESSION], 0.05)
        for (i in 1 until pts.size) assertTrue(pts[i][StepMetric.COMPRESSION] >= pts[i - 1][StepMetric.COMPRESSION] - 0.05)
        // Stopped at a limit, so the loudest planned step was never played.
        val stop = assertNotNull(summary.stop)
        assertTrue(pts.size < plan.plannedLevels.size, "played ${pts.size} steps")
        assertEquals(pts.last(), stop.step)
        assertTrue(stop.metric == StepMetric.COMPRESSION || stop.metric == StepMetric.THD)
        assertFalse(summary.complete)
        val clean = assertNotNull(summary.lastClean)
        assertTrue(clean.levelDbfs < stop.step.levelDbfs)
        // The crossing lies between the last clean step and the one that stopped.
        val at = assertNotNull(summary.reached[stop.metric])
        assertTrue(at > clean.levelDbfs && at <= stop.step.levelDbfs, "reached at $at")
        // A memoryless limiter compresses all ranges alike.
        val last = pts.last()
        assertEquals(last.midCompressionDb, last.lowCompressionDb, 1.0)
        assertTrue(last[StepMetric.THD_MAX] >= last[StepMetric.THD])
    }

    @Test
    fun fineStepsHalveTheStepNearALimit() {
        val series = StepSeries(StepPlan(startDbfs = -30.0, stopDbfs = 0.0, stepDb = 6.0, fineSteps = true, limits = listOf(StepLimit(StepMetric.COMPRESSION, 2.0))))
        assertEquals(-30.0, series.nextLevel())
        series.add(observation(-30.0, 0.0))
        assertEquals(-24.0, series.nextLevel())
        // 1 dB compression is half the limit: from here on 3 dB steps.
        series.add(observation(-24.0, -1.0))
        assertEquals(-21.0, series.nextLevel())
        series.add(observation(-21.0, -1.5))
        assertEquals(-18.0, series.nextLevel())
        series.add(observation(-18.0, -2.5))
        assertNull(series.nextLevel())
        assertEquals(StepMetric.COMPRESSION, series.stop?.metric)
        assertEquals(2.5, series.stop!!.value, 1e-9)
        // 2 dB lies halfway between -21 (1.5 dB) and -18 (2.5 dB).
        assertEquals(-19.5, series.summary().reached[StepMetric.COMPRESSION]!!, 1e-9)
        assertEquals(-21.0, series.summary().lastClean!!.levelDbfs)
    }

    @Test
    fun outputLevelTargetIsApproachedInSmallerSteps() {
        val plan = StepPlan(startDbfs = -30.0, stopDbfs = 0.0, stepDb = 6.0, limits = listOf(StepLimit(StepMetric.OUTPUT_LEVEL, 100.0)))
        val series = StepSeries(plan)
        fun add(level: Double) = series.add(observation(level, 0.0, mapOf(StepMetric.OUTPUT_LEVEL to level + 120.0)))
        add(series.nextLevel()!!) // 90
        assertEquals(-24.0, series.nextLevel()) // 96: the next full step would pass 100
        add(-24.0)
        assertEquals(-21.0, series.nextLevel())
        add(-21.0) // 99
        add(series.nextLevel()!!) // -18: 102, over the target
        assertEquals(StepMetric.OUTPUT_LEVEL, series.stop?.metric)
        assertEquals(-20.0, series.summary().reached[StepMetric.OUTPUT_LEVEL]!!, 1e-9)
    }

    @Test
    fun distortionWithinTheNoiseDoesNotStop() {
        val plan = StepPlan(startDbfs = -40.0, stopDbfs = -20.0, stepDb = 10.0, fineSteps = false, limits = listOf(StepLimit(StepMetric.MULTITONE_DISTORTION, 5.0)))
        val series = StepSeries(plan, StepKind.MULTITONE)
        // 6 % reads over the limit, but the noise alone would read 4 %: not clearly distortion.
        val quiet = series.add(observation(-40.0, 0.0, mapOf(StepMetric.MULTITONE_DISTORTION to 6.0), mapOf(StepMetric.MULTITONE_DISTORTION to 4.0)))
        assertTrue(StepMetric.MULTITONE_DISTORTION in quiet.inNoise)
        assertNull(series.stop)
        series.add(observation(-30.0, 0.0, mapOf(StepMetric.MULTITONE_DISTORTION to 2.0), mapOf(StepMetric.MULTITONE_DISTORTION to 0.4)))
        assertNull(series.stop)
        series.add(observation(-20.0, 0.0, mapOf(StepMetric.MULTITONE_DISTORTION to 8.0), mapOf(StepMetric.MULTITONE_DISTORTION to 0.1)))
        assertEquals(StepMetric.MULTITONE_DISTORTION, series.stop?.metric)
        // The noisy first step is not where the limit was reached.
        assertEquals(-30.0, series.summary().lastClean!!.levelDbfs)
        assertEquals(-30.0 + 10.0 * 3.0 / 6.0, series.summary().reached[StepMetric.MULTITONE_DISTORTION]!!, 1e-9)
    }

    @Test
    fun limitsOfOtherMeasurementsAreIgnored() {
        // THD is not a multitone number: a THD value never stops a multitone series.
        val series = StepSeries(StepPlan(fineSteps = false, limits = listOf(StepLimit(StepMetric.THD, 1.0), StepLimit(StepMetric.MULTITONE_DISTORTION, 10.0))), StepKind.MULTITONE)
        series.add(observation(-30.0, 0.0, mapOf(StepMetric.THD to 50.0)))
        assertNull(series.stop)
        assertEquals(-27.0, series.nextLevel())
    }

    @Test
    fun repeatRunsAtOneLevelOverTime() {
        val plan = StepPlan(parameter = StepParameter.REPEAT, repeatLevelDbfs = -10.0, repeats = 4, pauseSec = 30.0, limits = listOf(StepLimit(StepMetric.COMPRESSION, 2.0)))
        val series = StepSeries(plan)
        // The coil heats up: the response sinks run by run.
        val gains = listOf(0.0, -0.5, -1.0, -1.4)
        for ((i, g) in gains.withIndex()) {
            assertEquals(-10.0, series.nextLevel())
            series.add(StepObservation(-10.0, i * 32.0, doubleArrayOf(100.0, 1_000.0), doubleArrayOf(g, g), emptyMap(), inputPeakDbfs = -6.0))
        }
        assertNull(series.nextLevel())
        val summary = series.summary()
        assertTrue(summary.complete)
        assertEquals(listOf(0.0, 32.0, 64.0, 96.0), summary.points.map { it.x })
        assertEquals(1.4, summary.points.last()[StepMetric.COMPRESSION], 1e-9)
        assertEquals("96 s", formatX(96.0, StepParameter.REPEAT))
    }

    @Test
    fun clippingMicrophoneStops() {
        val series = run(SimulatedSystem.memoryless { 1.5 * it }, plan.copy(limits = listOf(StepLimit(StepMetric.OUTPUT_LEVEL, 135.0))))
        val summary = series.summary()
        assertTrue(summary.points.last().clipped)
        assertNull(summary.stop!!.metric)
        assertTrue(summary.stop!!.describe(StepParameter.LEVEL).startsWith("Microphone clipped"))
        assertNull(series.nextLevel())
    }

    @Test
    fun theSeriesNeverRunsAway() {
        val series = StepSeries(StepPlan(startDbfs = -60.0, stopDbfs = 0.0, stepDb = 1.0, limits = listOf(StepLimit(StepMetric.COMPRESSION, 6.0))))
        var n = 0
        while (true) {
            val level = series.nextLevel() ?: break
            series.add(observation(level, 0.0))
            n++
        }
        assertEquals(StepPlan.MAX_STEPS, n)
    }
}
