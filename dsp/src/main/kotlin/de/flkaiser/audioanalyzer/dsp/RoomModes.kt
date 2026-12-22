package de.flkaiser.audioanalyzer.dsp

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** A resonance of the room: a peak in the low-frequency response. */
data class RoomMode(val frequencyHz: Double, val prominenceDb: Double)

/**
 * Room modes (standing waves) from the low-frequency response. Every point keeps its
 * response on a shared grid ([GRID]), so the level at a mode's frequency can be drawn
 * as a map: standing waves show up as loud and quiet zones a few metres apart.
 */
object RoomModes {

    const val MIN_HZ = 20.0
    const val MAX_HZ = 300.0
    const val POINTS_PER_OCTAVE = 24

    /** Shared frequency grid of the stored low-frequency responses. */
    val GRID: DoubleArray = LogGrid.create(MIN_HZ, MAX_HZ, POINTS_PER_OCTAVE)

    /** The response of [frequencies]/[db] resampled to [GRID] (NaN outside the measured range). */
    fun lowFrequencyResponse(frequencies: DoubleArray, db: DoubleArray): DoubleArray = DoubleArray(GRID.size) { i ->
        val f = GRID[i]
        if (frequencies.isEmpty() || f < frequencies.first() * 0.999 || f > frequencies.last() * 1.001) Double.NaN
        else interpolateLog(frequencies, db, f)
    }

    /** Level of a response on [GRID] at [frequencyHz], linearly interpolated on the log axis. */
    fun levelAt(response: DoubleArray, frequencyHz: Double): Double {
        if (response.size != GRID.size) return Double.NaN
        return interpolateLog(GRID, response, frequencyHz.coerceIn(MIN_HZ, MAX_HZ))
    }

    /**
     * Power average of several responses on [GRID] (NaN entries are skipped), the room's
     * typical low-frequency response.
     */
    fun average(responses: List<DoubleArray>): DoubleArray = DoubleArray(GRID.size) { i ->
        val values = responses.mapNotNull { r -> r.getOrNull(i)?.takeIf { !it.isNaN() } }
        if (values.isEmpty()) Double.NaN else powerToDb(values.sumOf { 10.0.pow(it / 10.0) } / values.size)
    }

    /**
     * Peaks of [response] (on [GRID]) that stand out by at least [minProminenceDb] from the
     * lowest level within half an octave on both sides, strongest first, at most [max].
     */
    fun find(response: DoubleArray, minProminenceDb: Double = 6.0, max: Int = 6): List<RoomMode> {
        val half = POINTS_PER_OCTAVE / 2
        val modes = mutableListOf<RoomMode>()
        for (i in 1 until response.size - 1) {
            val v = response[i]
            if (v.isNaN() || !(v >= response[i - 1] && v > response[i + 1])) continue
            val left = (max(0, i - half) until i).map { response[it] }.filter { !it.isNaN() }
            val right = (i + 1..min(response.size - 1, i + half)).map { response[it] }.filter { !it.isNaN() }
            if (left.isEmpty() || right.isEmpty()) continue
            // Not a peak if a higher level follows within the range (a shoulder of a bigger peak).
            if (left.any { it > v } || right.any { it > v }) continue
            val prominence = v - max(left.min(), right.min())
            if (prominence >= minProminenceDb) modes += RoomMode(refine(response, i), prominence)
        }
        return modes.sortedByDescending { it.prominenceDb }.take(max)
    }

    /** Parabolic interpolation of the peak position on the log-frequency grid. */
    private fun refine(r: DoubleArray, i: Int): Double {
        val a = r[i - 1]
        val b = r[i]
        val c = r[i + 1]
        val d = a - 2 * b + c
        val delta = if (d < 0) (0.5 * (a - c) / d).coerceIn(-0.5, 0.5) else 0.0
        return MIN_HZ * (MAX_HZ / MIN_HZ).pow((i + delta) / (GRID.size - 1))
    }

    private fun interpolateLog(xs: DoubleArray, ys: DoubleArray, x: Double): Double {
        if (x <= xs.first()) return ys.first()
        if (x >= xs.last()) return ys.last()
        var lo = 0
        var hi = xs.size - 1
        while (hi - lo > 1) {
            val mid = (lo + hi) / 2
            if (xs[mid] <= x) lo = mid else hi = mid
        }
        val t = ln(x / xs[lo]) / ln(xs[hi] / xs[lo])
        return ys[lo] + t * (ys[hi] - ys[lo])
    }

    /** Rounds a mode frequency for display: 1 Hz steps. */
    fun label(frequencyHz: Double): String = "${frequencyHz.roundToInt()} Hz"
}
