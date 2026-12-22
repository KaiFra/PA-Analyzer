package de.flkaiser.audioanalyzer.dsp

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

/** One second of the [LevelLog]. Levels include the log's correction K1. */
data class LogSecond(val epochSec: Long, val laeqDb: Double, val lceqDb: Double, val lafMaxDb: Double, val lcPeakDb: Double)

/**
 * A 30-minute assessment block as DIN 15905-5 asks for: blocks start on the full and the half
 * hour (local time). [coverage] is the share of the 30 minutes that was measured.
 */
data class AssessmentBlock(val startEpochSec: Long, val laeqDb: Double, val lcPeakMaxDb: Double, val coverage: Double) {
    val endEpochSec: Long get() = startEpochSec + LevelLog.BLOCK_SEC
}

/** How the current levels compare with the limits of DIN 15905-5. */
enum class LevelStatus(val label: String) {
    OK("Below limits"),
    WARNING("Close to the limit"),
    EXCEEDED("Limit exceeded"),
}

/**
 * Level log for events after DIN 15905-5: collects the meter's readings into seconds, keeps the
 * moving 30-minute LAeq and the 30-minute assessment blocks, and exports CSV.
 *
 * The standard limits the rating level (LAeq over 30 minutes) to 99 dB(A) and the C-weighted
 * peak to 135 dB(C), at the loudest place the audience can reach. When measuring elsewhere (e.g.
 * at the mixing desk), [correctionDb] (K1) adds the difference between that place and the
 * measuring position, determined beforehand with pink noise.
 */
class LevelLog(
    var correctionDb: Double = 0.0,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    private val seconds = ArrayList<LogSecond>()

    // The second being filled.
    private var openSec = Long.MIN_VALUE
    private var aEnergy = 0.0
    private var cEnergy = 0.0
    private var duration = 0.0
    private var aMax = Double.NEGATIVE_INFINITY
    private var cPeak = Double.NEGATIVE_INFINITY

    val entries: List<LogSecond> get() = seconds

    val isEmpty: Boolean get() = seconds.isEmpty()

    fun clear() {
        seconds.clear()
        openSec = Long.MIN_VALUE
        resetOpen()
    }

    /** Adds a meter reading that ended at [epochMillis] (wall clock). */
    fun add(reading: LevelReading, epochMillis: Long) {
        val sec = Math.floorDiv(epochMillis, 1000L)
        if (sec != openSec) {
            flush()
            openSec = sec
        }
        val d = reading.durationSec
        aEnergy += d * 10.0.pow(reading.laeqDb / 10.0)
        cEnergy += d * 10.0.pow(reading.lceqDb / 10.0)
        duration += d
        aMax = max(aMax, reading.lafMaxDb)
        cPeak = max(cPeak, reading.lcPeakDb)
    }

    /** Closes the second being filled (also done automatically when the next second starts). */
    fun flush() {
        if (openSec != Long.MIN_VALUE && duration > 0.0) {
            val k = correctionDb
            seconds += LogSecond(
                epochSec = openSec,
                laeqDb = 10.0 * log10(aEnergy / duration) + k,
                lceqDb = 10.0 * log10(cEnergy / duration) + k,
                lafMaxDb = aMax + k,
                lcPeakDb = cPeak + k,
            )
        }
        resetOpen()
    }

    private fun resetOpen() {
        aEnergy = 0.0
        cEnergy = 0.0
        duration = 0.0
        aMax = Double.NEGATIVE_INFINITY
        cPeak = Double.NEGATIVE_INFINITY
    }

    /** LAeq over the last [windowSec] seconds before [nowEpochSec] (default: the newest second). */
    fun movingLaeq(windowSec: Int = BLOCK_SEC.toInt(), nowEpochSec: Long? = seconds.lastOrNull()?.epochSec): Double {
        if (nowEpochSec == null) return Double.NaN
        val from = nowEpochSec - windowSec + 1
        var sum = 0.0
        var n = 0
        for (i in seconds.indices.reversed()) {
            val s = seconds[i]
            if (s.epochSec > nowEpochSec) continue
            if (s.epochSec < from) break
            sum += 10.0.pow(s.laeqDb / 10.0)
            n++
        }
        return if (n == 0) Double.NaN else 10.0 * log10(sum / n)
    }

    /** LAeq over everything logged. */
    fun totalLaeq(): Double = energyAverageDb(DoubleArray(seconds.size) { seconds[it].laeqDb })

    fun maxLcPeak(): Double = seconds.maxOfOrNull { it.lcPeakDb } ?: Double.NaN

    /** The 30-minute blocks (full and half hour, local time) that hold logged seconds. */
    fun blocks(): List<AssessmentBlock> {
        val out = ArrayList<AssessmentBlock>()
        var start = Long.MIN_VALUE
        var sum = 0.0
        var n = 0
        var peak = Double.NEGATIVE_INFINITY
        fun close() {
            if (n > 0) out += AssessmentBlock(start, 10.0 * log10(sum / n), peak, n.toDouble() / BLOCK_SEC)
        }
        for (s in seconds) {
            val blockStart = blockStartOf(s.epochSec)
            if (blockStart != start) {
                close()
                start = blockStart
                sum = 0.0
                n = 0
                peak = Double.NEGATIVE_INFINITY
            }
            sum += 10.0.pow(s.laeqDb / 10.0)
            n++
            peak = max(peak, s.lcPeakDb)
        }
        close()
        return out
    }

    /** Start of the 30-minute block holding [epochSec]: the previous full or half hour in [zone]. */
    fun blockStartOf(epochSec: Long): Long {
        val offset = zone.rules.getOffset(Instant.ofEpochSecond(epochSec)).totalSeconds
        val local = epochSec + offset
        return local - Math.floorMod(local, BLOCK_SEC) - offset
    }

    /** Status of the moving 30-minute LAeq and the highest peak against the DIN 15905-5 limits. */
    fun status(): LevelStatus {
        val laeq = movingLaeq()
        val peak = seconds.lastOrNull()?.let { last -> seconds.filter { it.epochSec > last.epochSec - BLOCK_SEC }.maxOf { it.lcPeakDb } }
        return statusOf(laeq, peak ?: Double.NaN)
    }

    fun toCsv(): String = buildString {
        val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(zone)
        append("# Audio Analyzer level log (DIN 15905-5)\n")
        append("# Correction K1: ").append(fmt(correctionDb)).append(" dB\n")
        append("time,LAeq_1s,LCeq_1s,LAFmax,LCpeak,LAeq_30min_moving\n")
        for ((i, s) in seconds.withIndex()) {
            // Moving value without a second pass: only computed for the row itself.
            val moving = movingLaeqAt(i)
            append(time.format(Instant.ofEpochSecond(s.epochSec))).append(',')
            append(fmt(s.laeqDb)).append(',').append(fmt(s.lceqDb)).append(',')
            append(fmt(s.lafMaxDb)).append(',').append(fmt(s.lcPeakDb)).append(',')
            append(fmt(moving)).append('\n')
        }
        val blocks = blocks()
        if (blocks.isNotEmpty()) {
            append("\n# 30-minute blocks\nstart,end,LAeq_30min,LCpeak_max,coverage_percent\n")
            for (b in blocks) {
                append(time.format(Instant.ofEpochSecond(b.startEpochSec))).append(',')
                append(time.format(Instant.ofEpochSecond(b.endEpochSec))).append(',')
                append(fmt(b.laeqDb)).append(',').append(fmt(b.lcPeakMaxDb)).append(',')
                append(String.format(Locale.ROOT, "%.0f", b.coverage * 100)).append('\n')
            }
        }
    }

    private fun movingLaeqAt(index: Int): Double = movingLaeq(nowEpochSec = seconds[index].epochSec)

    private fun fmt(v: Double) = if (v.isFinite()) String.format(Locale.ROOT, "%.1f", v) else ""

    companion object {
        const val BLOCK_SEC = 1800L
        /** DIN 15905-5: rating level LAr = LAeq,30min. */
        const val LAEQ_LIMIT_DB = 99.0
        /** DIN 15905-5: C-weighted peak. */
        const val LCPEAK_LIMIT_DB = 135.0
        /** Warn this far below the limits. */
        const val WARNING_MARGIN_DB = 3.0

        fun statusOf(laeq30Db: Double, lcPeakDb: Double): LevelStatus = when {
            laeq30Db > LAEQ_LIMIT_DB || lcPeakDb > LCPEAK_LIMIT_DB -> LevelStatus.EXCEEDED
            laeq30Db > LAEQ_LIMIT_DB - WARNING_MARGIN_DB || lcPeakDb > LCPEAK_LIMIT_DB - WARNING_MARGIN_DB -> LevelStatus.WARNING
            else -> LevelStatus.OK
        }
    }
}
