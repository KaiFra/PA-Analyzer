package de.flkaiser.audioanalyzer.dsp

import de.flkaiser.audioanalyzer.dsp.TestFilters.then
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.pow
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TimeAlignmentTest {

    private val settings = SweepSettings(durationSec = 3.0, preSilenceSec = 0.3, postSilenceSec = 0.7)
    private val fs = settings.sampleRate.toDouble()

    /**
     * Records the two-sweep playback through a simulated room: the first channel through [sub],
     * the second through [top], plus [latency] samples of Bluetooth delay and some noise.
     */
    private fun record(
        sub: (DoubleArray) -> DoubleArray,
        top: (DoubleArray) -> DoubleArray,
        latency: Int = 9_000,
        noiseDbfs: Double = -90.0,
    ): FloatArray {
        val plan = TwoSweepPlan(settings)
        val (first, second) = plan.render()
        val a = sub(DoubleArray(first.size) { first[it].toDouble() })
        val b = top(DoubleArray(second.size) { second[it].toDouble() })
        val random = Random(5)
        val noise = 10.0.pow(noiseDbfs / 20)
        return FloatArray(plan.recordSamples) { i ->
            val j = i - latency
            val v = if (j in a.indices) a[j] + b[j] else 0.0
            (v + noise * random.nextGaussian()).toFloat()
        }
    }

    @Test
    fun planPlaysOneSweepPerChannel() {
        val plan = TwoSweepPlan(settings)
        val (first, second) = plan.render()
        assertEquals(plan.totalSamples, first.size)
        val half = plan.periodSamples
        assertTrue(first.take(half).any { it != 0f } && first.drop(half).all { it == 0f })
        assertTrue(second.take(half).all { it == 0f } && second.drop(half).any { it != 0f })
        val stereo = plan.renderStereo(firstOnLeft = false)
        assertEquals(2 * plan.totalSamples, stereo.size)
        for (i in 0 until plan.totalSamples step 997) {
            assertEquals(second[i], stereo[2 * i])
            assertEquals(first[i], stereo[2 * i + 1])
        }
    }

    @Test
    fun alignedLr4NeedsNothing() {
        val r = TimeAlignmentAnalyzer(settings).analyze(record(TestFilters.lr4(true, 100.0, fs), TestFilters.lr4(false, 100.0, fs)))
        assertEquals(100.0, r.crossoverHz, 3.0)
        assertTrue(r.crossoverDetected)
        assertFalse(r.invertSecond)
        assertTrue(r.delayMs < 0.1, "delay ${r.delayMs}")
        assertTrue(r.summationBefore > 0.95 && r.summationAfter >= r.summationBefore - 1e-9)
        // Each LR4 half is −6 dB at the crossover; in phase they add up to +6 dB over either one.
        assertEquals(6.0, r.crossoverGainAfterDb, 0.5)
        assertTrue(r.warnings.isEmpty(), r.warnings.toString())
    }

    @Test
    fun earlyTopGetsDelayed() {
        // The sub is 3 ms late (e.g. further away): the top should wait for it.
        val lateSub = TestFilters.lr4(true, 90.0, fs) then TestFilters.delay(144)
        val r = TimeAlignmentAnalyzer(settings).analyze(record(lateSub, TestFilters.lr4(false, 90.0, fs)))
        assertEquals(AlignSource.SECOND, r.delaySource)
        assertEquals(3.0, r.delayMs, 0.1)
        assertFalse(r.invertSecond)
        assertTrue(r.arrivalDifferenceMs < 0, "top arrives first: ${r.arrivalDifferenceMs}")
        assertTrue(r.summationAfter > r.summationBefore)
        assertTrue(r.crossoverGainAfterDb > r.crossoverGainBeforeDb)
        assertEquals(3.0 / 1000 * 343, r.delayMeters, 0.05)
        assertEquals(0.0, r.firstDelayMs)
        assertEquals(r.delayMs, r.secondDelayMs)
    }

    @Test
    fun lateTopDelaysTheSub() {
        val lateTop = TestFilters.lr4(false, 120.0, fs) then TestFilters.delay(96)
        val r = TimeAlignmentAnalyzer(settings).analyze(record(TestFilters.lr4(true, 120.0, fs), lateTop))
        assertEquals(AlignSource.FIRST, r.delaySource)
        assertEquals(2.0, r.delayMs, 0.1)
        assertFalse(r.invertSecond)
        // The sub's impulse peak is late by its low-pass group delay, so the peaks alone would mislead here.
        assertTrue(r.arrivalDifferenceMs < 0)
    }

    @Test
    fun lr2NeedsInvertedPolarity() {
        val r = TimeAlignmentAnalyzer(settings).analyze(record(TestFilters.lr2(true, 100.0, fs), TestFilters.lr2(false, 100.0, fs)))
        assertTrue(r.invertSecond)
        assertTrue(r.delayMs < 0.2, "delay ${r.delayMs}")
        assertTrue(r.summationBefore < 0.3, "before ${r.summationBefore}")
        assertTrue(r.summationAfter > 0.9, "after ${r.summationAfter}")
        assertTrue(r.crossoverGainBeforeDb < -10)
    }

    @Test
    fun invertedTopIsDetected() {
        val inverted = TestFilters.lr4(false, 100.0, fs) then TestFilters.gain(-1.0)
        val r = TimeAlignmentAnalyzer(settings).analyze(record(TestFilters.lr4(true, 100.0, fs), inverted))
        assertTrue(r.invertSecond)
        assertTrue(r.delayMs < 0.2)
        assertEquals(-1, r.secondPeakSign)
    }

    @Test
    fun bluetoothLatencyDoesNotMatter() {
        val sub = TestFilters.lr4(true, 100.0, fs) then TestFilters.delay(100)
        val top = TestFilters.lr4(false, 100.0, fs)
        val a = TimeAlignmentAnalyzer(settings).analyze(record(sub, top, latency = 4_000))
        val b = TimeAlignmentAnalyzer(settings).analyze(record(sub, top, latency = 17_000))
        assertEquals(a.delayMs, b.delayMs, 0.05)
        assertEquals(a.invertSecond, b.invertSecond)
        assertEquals(100 / fs * 1000, a.delayMs, 0.1)
    }

    @Test
    fun givenCrossoverIsUsed() {
        val r = TimeAlignmentAnalyzer(settings, crossoverHz = 80.0).analyze(record(TestFilters.lr4(true, 100.0, fs), TestFilters.lr4(false, 100.0, fs)))
        assertEquals(80.0, r.crossoverHz)
        assertFalse(r.crossoverDetected)
    }

    @Test
    fun missingSubGivesAWarning() {
        val silent = TestFilters.gain(0.0)
        val r = TimeAlignmentAnalyzer(settings).analyze(record(silent, TestFilters.lr4(false, 100.0, fs), noiseDbfs = -80.0))
        assertTrue(r.warnings.isNotEmpty())
    }

    @Test
    fun crossoverDetectionPicksTheLoudestCrossing() {
        val f = doubleArrayOf(40.0, 60.0, 80.0, 100.0, 120.0, 300.0, 400.0)
        val sub = doubleArrayOf(-60.0, -61.0, 0.0, -3.0, -10.0, -40.0, -45.0)
        val top = doubleArrayOf(-61.0, -59.0, -10.0, -3.5, 0.0, 0.0, 0.0)
        val fc = TimeAlignmentAnalyzer.findCrossover(f, sub, top)!!
        assertTrue(fc in 100.0..120.0, "fc $fc")
        assertEquals(null, TimeAlignmentAnalyzer.findCrossover(f, top.map { it - 100 }.toDoubleArray(), top))
    }

    @Test
    fun tooShortRecordingIsRejected() {
        val e = runCatching { TimeAlignmentAnalyzer(settings).analyze(FloatArray(1000)) }.exceptionOrNull()
        assertTrue(e is MeasurementException)
    }

    @Test
    fun summationIsOneForIdenticalAndZeroForOpposite() {
        val f = doubleArrayOf(100.0, 110.0)
        val h = ComplexCurve(doubleArrayOf(1.0, 0.5), doubleArrayOf(0.0, 0.5))
        assertEquals(1.0, TimeAlignmentAnalyzer.summation(h, h, listOf(0, 1), f, 0.0, 1.0), 1e-12)
        assertEquals(0.0, TimeAlignmentAnalyzer.summation(h, h, listOf(0, 1), f, 0.0, -1.0), 1e-12)
        // Half a period at 100 Hz turns the sum into a cancellation.
        assertTrue(abs(TimeAlignmentAnalyzer.summation(h, h, listOf(0), f, 0.005, 1.0)) < 1e-12)
    }
}
