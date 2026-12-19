package de.flkaiser.paanalyzer.dsp

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HeatmapTest {

    private fun sample(x: Double, y: Double, v: Double) = HeatSample(FloorPosition(x, y), v)

    @Test
    fun boundsAddAMarginAndSnapToWholeMetres() {
        val b = FloorBounds.around(listOf(FloorPosition(0.3, 0.2), FloorPosition(6.4, 3.7)))
        assertEquals(FloorBounds(-1.0, -1.0, 8.0, 5.0), b)
    }

    @Test
    fun smallSurveysGetAMinimumSize() {
        val b = FloorBounds.around(listOf(FloorPosition(1.0, 1.0)))
        assertEquals(4.0, b.width, 1e-9)
        assertEquals(4.0, b.height, 1e-9)
        val empty = FloorBounds.around(emptyList())
        assertEquals(4.0, empty.width, 1e-9)
    }

    @Test
    fun gridCoversTheBounds() {
        val grid = Heatmap.interpolate(listOf(sample(0.0, 0.0, 1.0)), FloorBounds(0.0, 0.0, 2.0, 1.0), cellSize = 0.25)
        assertEquals(8, grid.columns)
        assertEquals(4, grid.rows)
        assertEquals(FloorPosition(0.125, 0.125), grid.center(0, 0))
    }

    @Test
    fun interpolationPassesThroughTheMeasuredValues() {
        val samples = listOf(sample(0.5, 0.5, 10.0), sample(3.5, 0.5, 20.0), sample(2.5, 3.5, 30.0))
        val grid = Heatmap.interpolate(samples, FloorBounds(0.0, 0.0, 4.0, 4.0), cellSize = 1.0)
        assertEquals(10.0, grid.value(0, 0), 1e-9)
        assertEquals(20.0, grid.value(3, 0), 1e-9)
        assertEquals(30.0, grid.value(2, 3), 1e-9)
        assertEquals(true, grid.value(1, 1) in 10.0..30.0)
    }

    @Test
    fun interpolatedValuesStayWithinTheMeasuredRange() {
        val samples = listOf(sample(0.0, 0.0, -3.0), sample(5.0, 0.0, 4.0), sample(0.0, 5.0, 1.0), sample(5.0, 5.0, -1.0))
        val grid = Heatmap.interpolate(samples, FloorBounds(-2.0, -2.0, 7.0, 7.0), cellSize = 0.5)
        for (v in grid.values) assertTrue(v in -3.0..4.0, "value $v")
    }

    @Test
    fun midpointBetweenTwoPointsIsTheirMean() {
        val samples = listOf(sample(0.0, 0.0, 0.0), sample(2.0, 0.0, 6.0))
        val grid = Heatmap.interpolate(samples, FloorBounds(0.5, -0.5, 1.5, 0.5), cellSize = 1.0)
        assertEquals(3.0, grid.value(0, 0), 1e-9)
    }

    @Test
    fun theMapFadesOutAwayFromThePoints() {
        val grid = Heatmap.interpolate(listOf(sample(0.0, 0.0, 1.0)), FloorBounds(0.0, -0.5, 10.0, 0.5), cellSize = 1.0, reach = 4.0)
        assertEquals(1.0, grid.alpha(0, 0), 1e-9) // 0.5 m away
        assertEquals(1.0, grid.alpha(1, 0), 1e-9) // 1.5 m
        assertEquals(0.75, grid.alpha(2, 0), 1e-9) // 2.5 m: a quarter of the fade
        assertEquals(0.0, grid.alpha(5, 0), 1e-9) // 5.5 m
    }

    @Test
    fun reachFollowsThePointSpacing() {
        assertEquals(2.0, Heatmap.reach(listOf(FloorPosition(0.0, 0.0))), 1e-9)
        val wide = (0 until 4).map { FloorPosition(it * 3.0, 0.0) }
        assertEquals(4.5, Heatmap.reach(wide), 1e-9)
        val dense = (0 until 4).map { FloorPosition(it * 0.5, 0.0) }
        assertEquals(2.0, Heatmap.reach(dense), 1e-9)
    }

    @Test
    fun missingValuesAreIgnored() {
        val grid = Heatmap.interpolate(listOf(sample(0.0, 0.0, Double.NaN), sample(1.0, 0.0, 5.0)), FloorBounds(-1.0, -1.0, 2.0, 1.0), cellSize = 0.5)
        for (v in grid.values) assertEquals(5.0, v, 1e-9)
        val none = Heatmap.interpolate(listOf(sample(0.0, 0.0, Double.NaN)), FloorBounds(-1.0, -1.0, 1.0, 1.0))
        assertTrue(none.values.all { it.isNaN() })
        assertTrue(none.alpha.all { it == 0.0 })
    }

    @Test
    fun colourRangeHasAMinimumSpan() {
        assertEquals(-2.0..4.0, Heatmap.range(listOf(-2.0, 1.0, 4.0, Double.NaN), minSpan = 1.0))
        assertEquals(0.5..1.5, Heatmap.range(listOf(1.0, 1.0), minSpan = 1.0))
        assertNull(Heatmap.range(listOf(Double.NaN), minSpan = 1.0))
    }
}
