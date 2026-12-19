package de.flkaiser.paanalyzer.dsp

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Rectangle on the floor plan in metres. */
data class FloorBounds(val minX: Double, val minY: Double, val maxX: Double, val maxY: Double) {
    val width: Double get() = maxX - minX
    val height: Double get() = maxY - minY

    companion object {
        /**
         * Bounds around [positions] with [margin] on every side, at least [minSize] wide and
         * high (centred), and snapped outwards to whole metres so the grid lines stay put.
         */
        fun around(positions: List<FloorPosition>, margin: Double = 1.0, minSize: Double = 4.0): FloorBounds {
            if (positions.isEmpty()) return FloorBounds(-minSize / 2, -minSize / 2, minSize / 2, minSize / 2)
            var x0 = positions.minOf { it.x } - margin
            var x1 = positions.maxOf { it.x } + margin
            var y0 = positions.minOf { it.y } - margin
            var y1 = positions.maxOf { it.y } + margin
            if (x1 - x0 < minSize) { val c = (x0 + x1) / 2; x0 = c - minSize / 2; x1 = c + minSize / 2 }
            if (y1 - y0 < minSize) { val c = (y0 + y1) / 2; y0 = c - minSize / 2; y1 = c + minSize / 2 }
            return FloorBounds(floor(x0), floor(y0), ceil(x1), ceil(y1))
        }
    }
}

/** A measured value at a position. */
data class HeatSample(val position: FloorPosition, val value: Double)

/**
 * Values on a regular grid over [bounds]: cell (c, r) covers x from minX + c·cell.
 * [alpha] (0..1) fades the map out away from the measured points, so it doesn't pretend
 * to know the room where nobody measured.
 */
class HeatmapGrid(
    val bounds: FloorBounds,
    val columns: Int,
    val rows: Int,
    val values: DoubleArray,
    val alpha: DoubleArray,
) {
    val cellWidth: Double get() = bounds.width / columns
    val cellHeight: Double get() = bounds.height / rows

    fun value(column: Int, row: Int): Double = values[row * columns + column]
    fun alpha(column: Int, row: Int): Double = alpha[row * columns + column]

    /** Centre of a cell in metres. */
    fun center(column: Int, row: Int) =
        FloorPosition(bounds.minX + (column + 0.5) * cellWidth, bounds.minY + (row + 0.5) * cellHeight)
}

/** Interpolation of scattered measuring points to a map. */
object Heatmap {

    /**
     * Inverse distance weighting (Shepard) with exponent [power]: every cell is the weighted mean
     * of all points, weight 1/d^power, so the map passes through the measured values and
     * never leaves their range. Points with a NaN value are ignored.
     *
     * The opacity is 1 up to [reach]/2 from the nearest point and falls to 0 at [reach];
     * by default the reach adapts to the spacing of the points (at least 2 m).
     */
    fun interpolate(
        samples: List<HeatSample>,
        bounds: FloorBounds,
        cellSize: Double = 0.1,
        power: Double = 2.0,
        reach: Double = reach(samples.filter { !it.value.isNaN() }.map { it.position }),
    ): HeatmapGrid {
        require(cellSize > 0.0)
        val valid = samples.filter { !it.value.isNaN() }
        val columns = max(1, ceil(bounds.width / cellSize - 1e-9).toInt())
        val rows = max(1, ceil(bounds.height / cellSize - 1e-9).toInt())
        val values = DoubleArray(columns * rows) { Double.NaN }
        val alpha = DoubleArray(columns * rows)
        val grid = HeatmapGrid(bounds, columns, rows, values, alpha)
        if (valid.isEmpty()) return grid
        for (r in 0 until rows) {
            for (c in 0 until columns) {
                val p = grid.center(c, r)
                var weightSum = 0.0
                var valueSum = 0.0
                var nearest = Double.MAX_VALUE
                var exact = Double.NaN
                for (s in valid) {
                    val d = p.distanceTo(s.position)
                    nearest = min(nearest, d)
                    if (d < 1e-9) { exact = s.value; break }
                    val w = 1.0 / d.pow(power)
                    weightSum += w
                    valueSum += w * s.value
                }
                val i = r * columns + c
                values[i] = if (!exact.isNaN()) exact else valueSum / weightSum
                alpha[i] = fade(nearest, reach)
            }
        }
        return grid
    }

    /** 1.5 × the median distance from each point to its nearest neighbour, at least 2 m. */
    fun reach(positions: List<FloorPosition>): Double {
        if (positions.size < 2) return MIN_REACH
        val nearest = positions.map { p -> positions.filter { it !== p }.minOf { it.distanceTo(p) } }.sorted()
        return max(MIN_REACH, 1.5 * nearest[nearest.size / 2])
    }

    private fun fade(distance: Double, reach: Double): Double = when {
        distance <= reach / 2 -> 1.0
        distance >= reach -> 0.0
        else -> 1.0 - (distance - reach / 2) / (reach / 2)
    }

    /**
     * Colour scale range for [values]: their min and max, widened to at least [minSpan]
     * around the middle (so 0.1 dB of difference doesn't fill the whole palette).
     */
    fun range(values: List<Double>, minSpan: Double): ClosedFloatingPointRange<Double>? {
        val valid = values.filter { !it.isNaN() && !it.isInfinite() }
        if (valid.isEmpty()) return null
        var lo = valid.min()
        var hi = valid.max()
        if (hi - lo < minSpan) {
            val c = (lo + hi) / 2
            lo = c - minSpan / 2
            hi = c + minSpan / 2
        }
        return lo..hi
    }

    private const val MIN_REACH = 2.0
}
