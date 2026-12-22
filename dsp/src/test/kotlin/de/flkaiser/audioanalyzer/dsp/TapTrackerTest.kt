package de.flkaiser.audioanalyzer.dsp

import org.junit.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TapTrackerTest {

    private fun TapTracker.tapSteadily(count: Int, intervalMs: Int, startMs: Int = 0) {
        repeat(count) { tap((startMs + it * intervalMs).toDouble()) }
    }

    private fun assertClose(expected: Double, actual: Double?) =
        assertTrue(actual != null && abs(expected - actual) < 1e-9, "expected $expected, got $actual")

    @Test
    fun needsTwoTapsForATempo() {
        val t = TapTracker()
        assertNull(t.bpm)
        assertNull(t.recentBpm)
        t.tap(0.0)
        assertEquals(1, t.taps)
        assertNull(t.bpm)
        t.tap(500.0)
        assertClose(120.0, t.bpm)
    }

    @Test
    fun averagesASteadyBeat() {
        val t = TapTracker()
        t.tapSteadily(17, 469)
        assertEquals(17, t.taps)
        assertClose(60_000.0 / 469, t.bpm)
    }

    @Test
    fun averageEvensOutJitter() {
        val t = TapTracker()
        val offsets = listOf(0, 12, -15, 8, -5, 14, -10, 3, -7, 0)
        offsets.forEachIndexed { i, o -> t.tap((i * 500 + o).toDouble()) }
        assertClose(120.0, t.bpm)
    }

    @Test
    fun recentTempoFollowsChanges() {
        val t = TapTracker(recentTaps = 5)
        t.tapSteadily(10, 600)
        t.tapSteadily(5, 400, startMs = 9 * 600 + 400)
        assertClose(150.0, t.recentBpm)
        assertTrue(t.bpm!! < 120)
    }

    @Test
    fun tracksThePeak() {
        val t = TapTracker()
        t.tapSteadily(3, 400)
        t.tap(800.0 + 1000)
        assertClose(150.0, t.peakBpm)
        assertTrue(t.bpm!! < 150)
    }

    @Test
    fun ignoresDoubleTouches() {
        val t = TapTracker(minIntervalMs = 100.0)
        assertTrue(t.tap(0.0))
        assertFalse(t.tap(30.0))
        assertTrue(t.tap(500.0))
        assertEquals(2, t.taps)
        assertClose(120.0, t.bpm)
    }

    @Test
    fun resetKeepsTheSessionAsPrevious() {
        val t = TapTracker()
        t.tapSteadily(9, 500)
        t.reset()
        assertEquals(0, t.taps)
        assertNull(t.bpm)
        assertEquals(0.0, t.peakBpm)
        assertEquals(9, t.previousTaps)
        assertClose(120.0, t.previousBpm)
        assertClose(120.0, t.previousPeakBpm)
        t.reset() // an empty session keeps the last real one
        assertEquals(9, t.previousTaps)
    }

    @Test
    fun longPauseStartsANewSession() {
        val t = TapTracker(restartAfterMs = 3000.0)
        t.tapSteadily(5, 500)
        assertTrue(t.wouldRestart(2000.0 + 3001))
        assertFalse(t.wouldRestart(2000.0 + 2999))
        t.tap(10_000.0)
        assertEquals(1, t.taps)
        assertEquals(5, t.previousTaps)
        assertClose(120.0, t.previousBpm)
        t.tap(10_750.0)
        assertClose(80.0, t.bpm)
    }

    @Test
    fun slowTemposWithinTheLimitWork() {
        val t = TapTracker(restartAfterMs = 3000.0)
        t.tapSteadily(4, 2000)
        assertEquals(4, t.taps)
        assertClose(30.0, t.bpm)
    }

    @Test
    fun timeFromThePastStartsANewSession() {
        val t = TapTracker()
        t.tapSteadily(4, 500, startMs = 100_000)
        assertTrue(t.wouldRestart(1000.0))
        assertTrue(t.tap(1000.0))
        assertEquals(1, t.taps)
        assertEquals(4, t.previousTaps)
        t.tap(1500.0)
        assertClose(120.0, t.bpm)
    }

    @Test
    fun readingsAreASnapshotOfTheCurrentNumbers() {
        val t = TapTracker()
        assertEquals(TapReadings(), t.readings())
        t.tapSteadily(3, 500)
        val during = t.readings()
        assertEquals(3, during.taps)
        assertClose(120.0, during.bpm)
        assertClose(120.0, during.recentBpm)
        t.reset()
        // A new snapshot differs, so a UI holding it in state recomposes; the old one is unchanged.
        val after = t.readings()
        assertEquals(3, during.taps)
        assertEquals(0, after.taps)
        assertEquals(3, after.previousTaps)
        assertClose(120.0, after.previousBpm)
        assertTrue(during != after)
    }
}
