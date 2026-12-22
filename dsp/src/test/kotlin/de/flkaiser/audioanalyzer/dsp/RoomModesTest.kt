package de.flkaiser.audioanalyzer.dsp

import org.junit.Test
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RoomModesTest {

    /** A flat response with resonance peaks (second-order resonator magnitude) on top. */
    private fun response(vararg peaks: Pair<Double, Double>, q: Double = 8.0): DoubleArray = DoubleArray(RoomModes.GRID.size) { i ->
        val f = RoomModes.GRID[i]
        var p = 1.0
        for ((f0, gainDb) in peaks) {
            val g = 10.0.pow(gainDb / 20.0) - 1.0
            val x = q * (f / f0 - f0 / f)
            p += g * g / (1 + x * x) + 2 * g / (1 + x * x)
        }
        10.0 * log10(p)
    }

    @Test
    fun gridSpansTwentyToThreeHundredHertz() {
        assertEquals(20.0, RoomModes.GRID.first(), 1e-9)
        assertEquals(300.0, RoomModes.GRID.last(), 1e-9)
        val octaves = ln(300.0 / 20.0) / ln(2.0)
        assertEquals(Math.round(octaves * 24).toInt() + 1, RoomModes.GRID.size)
    }

    @Test
    fun findsModesStrongestFirst() {
        val modes = RoomModes.find(response(43.0 to 12.0, 87.0 to 9.0, 130.0 to 3.0))
        assertEquals(2, modes.size, "the 3 dB bump is below the threshold: $modes")
        assertTrue(abs(modes[0].frequencyHz - 43.0) < 1.0, "first mode at ${modes[0].frequencyHz}")
        assertTrue(abs(modes[1].frequencyHz - 87.0) < 1.5, "second mode at ${modes[1].frequencyHz}")
        assertTrue(modes[0].prominenceDb > modes[1].prominenceDb)
        assertTrue(modes[0].prominenceDb in 8.0..12.5, "prominence ${modes[0].prominenceDb}")
    }

    @Test
    fun aFlatResponseHasNoModes() {
        assertTrue(RoomModes.find(DoubleArray(RoomModes.GRID.size) { -10.0 }).isEmpty())
    }

    @Test
    fun aSlopeIsNotAMode() {
        assertTrue(RoomModes.find(DoubleArray(RoomModes.GRID.size) { -20.0 + it * 0.3 }).isEmpty())
    }

    @Test
    fun resamplesToTheGrid() {
        val f = LogGrid.create(20.0, 20_000.0, 48)
        val db = DoubleArray(f.size) { 20 * log10(f[it] / 100.0) }
        val r = RoomModes.lowFrequencyResponse(f, db)
        assertEquals(RoomModes.GRID.size, r.size)
        for (i in r.indices) assertEquals(20 * log10(RoomModes.GRID[i] / 100.0), r[i], 0.05)
        assertEquals(0.0, RoomModes.levelAt(r, 100.0), 0.05)
    }

    @Test
    fun frequenciesOutsideTheMeasurementAreUnknown() {
        val f = LogGrid.create(50.0, 20_000.0, 48)
        val r = RoomModes.lowFrequencyResponse(f, DoubleArray(f.size) { 0.0 })
        assertTrue(r.first().isNaN())
        assertEquals(0.0, r.last(), 1e-9)
    }

    @Test
    fun averageIsAPowerAverage() {
        val a = DoubleArray(RoomModes.GRID.size) { 0.0 }
        val b = DoubleArray(RoomModes.GRID.size) { -100.0 }
        val avg = RoomModes.average(listOf(a, b))
        assertEquals(10 * log10(0.5), avg[10], 1e-6)
    }
}
