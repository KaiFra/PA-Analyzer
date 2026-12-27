package de.flkaiser.audioanalyzer.dsp

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

/** One second of the [LevelLog], measured with [microphone]. Levels include the log's correction K1. */
data class LogSecond(
    val epochSec: Long,
    val laeqDb: Double,
    val lceqDb: Double,
    val lafMaxDb: Double,
    val lcPeakDb: Double,
    val microphone: String = "",
) {
    fun shifted(db: Double) = copy(laeqDb = laeqDb + db, lceqDb = lceqDb + db, lafMaxDb = lafMaxDb + db, lcPeakDb = lcPeakDb + db)
}

/** Time without logged levels: from the first second missing to the first one logged again. */
data class LogGap(val startEpochSec: Long, val endEpochSec: Long) {
    val seconds: Long get() = endEpochSec - startEpochSec
}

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
 *
 * Thread-safe: the meter adds levels while the screen reads them. An export works on a [snapshot].
 */
class LevelLog(
    correctionDb: Double = 0.0,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    private val seconds = ArrayList<LogSecond>()

    /** K1; a change applies to the whole log, so all of it stands for the same place. */
    var correctionDb: Double = correctionDb
        @Synchronized get
        @Synchronized set(value) {
            val change = value - field
            field = value
            if (change != 0.0) seconds.replaceAll { it.shifted(change) }
        }

    // The second being filled, without K1.
    private var openSec = Long.MIN_VALUE
    private var openMicrophone = ""
    private var aEnergy = 0.0
    private var cEnergy = 0.0
    private var duration = 0.0
    private var aMax = Double.NEGATIVE_INFINITY
    private var cPeak = Double.NEGATIVE_INFINITY

    val entries: List<LogSecond> @Synchronized get() = ArrayList(seconds)

    val size: Int @Synchronized get() = seconds.size

    val isEmpty: Boolean get() = size == 0

    /** A copy of the closed seconds that no longer changes. */
    @Synchronized
    fun snapshot(): LevelLog = LevelLog(correctionDb, zone).also { it.seconds.addAll(seconds) }

    @Synchronized
    fun clear() {
        seconds.clear()
        openSec = Long.MIN_VALUE
        resetOpen()
    }

    /** Adds a meter reading of [microphone] that ended at [epochMillis] (wall clock). */
    @Synchronized
    fun add(reading: LevelReading, epochMillis: Long, microphone: String = "") {
        val sec = Math.floorDiv(epochMillis, 1000L)
        if (sec != openSec || microphone != openMicrophone) {
            flush()
            resetOpen()
            openSec = sec
            openMicrophone = microphone
        }
        val d = reading.durationSec
        aEnergy += d * 10.0.pow(reading.laeqDb / 10.0)
        cEnergy += d * 10.0.pow(reading.lceqDb / 10.0)
        duration += d
        aMax = max(aMax, reading.lafMaxDb)
        cPeak = max(cPeak, reading.lcPeakDb)
    }

    /**
     * Puts the second being filled into the log (also done automatically when the next second starts).
     * If the meter goes on within the same second, that second is replaced, not logged twice. A second in
     * which the microphone changed has an entry for each of them.
     */
    @Synchronized
    fun flush() {
        if (openSec == Long.MIN_VALUE || duration <= 0.0) return
        val last = seconds.lastOrNull()
        if (last?.epochSec == openSec && last.microphone == openMicrophone) seconds.removeAt(seconds.lastIndex)
        seconds += LogSecond(
            epochSec = openSec,
            laeqDb = 10.0 * log10(aEnergy / duration),
            lceqDb = 10.0 * log10(cEnergy / duration),
            lafMaxDb = aMax,
            lcPeakDb = cPeak,
            microphone = openMicrophone,
        ).shifted(correctionDb)
    }

    /**
     * The calibration of [microphone] changed by [db]: what it has logged so far is corrected too,
     * because its sensitivity was the same all along.
     */
    @Synchronized
    fun recalibrate(microphone: String, db: Double) {
        if (db == 0.0) return
        seconds.replaceAll { if (it.microphone == microphone) it.shifted(db) else it }
        if (openMicrophone == microphone) {
            val factor = 10.0.pow(db / 10.0)
            aEnergy *= factor
            cEnergy *= factor
            aMax += db
            cPeak += db
        }
    }

    /** The microphones the log was measured with, in the order of their first use. */
    @Synchronized
    fun microphones(): List<String> = seconds.map { it.microphone }.distinct()

    private fun resetOpen() {
        aEnergy = 0.0
        cEnergy = 0.0
        duration = 0.0
        aMax = Double.NEGATIVE_INFINITY
        cPeak = Double.NEGATIVE_INFINITY
    }

    /** LAeq over the last [windowSec] seconds before [nowEpochSec] (default: the newest second), as far as they were measured. */
    @Synchronized
    fun movingLaeq(windowSec: Int = BLOCK_SEC.toInt(), nowEpochSec: Long? = null): Double {
        val now = nowEpochSec ?: seconds.lastOrNull()?.epochSec ?: return Double.NaN
        val from = now - windowSec + 1
        var sum = 0.0
        var n = 0
        for (i in seconds.indices.reversed()) {
            val s = seconds[i]
            if (s.epochSec > now) continue
            if (s.epochSec < from) break
            sum += 10.0.pow(s.laeqDb / 10.0)
            n++
        }
        return if (n == 0) Double.NaN else 10.0 * log10(sum / n)
    }

    /** The times without levels since the log began, e.g. because another page was open. */
    @Synchronized
    fun gaps(): List<LogGap> {
        val out = ArrayList<LogGap>()
        for (i in 1 until seconds.size) {
            val missing = seconds[i].epochSec - seconds[i - 1].epochSec - 1
            if (missing >= MIN_GAP_SEC) out += LogGap(seconds[i - 1].epochSec + 1, seconds[i].epochSec)
        }
        return out
    }

    /** How many of the last [windowSec] seconds fall into [gaps]; the time before the log began does not count. */
    @Synchronized
    fun missingSec(windowSec: Int = BLOCK_SEC.toInt()): Long {
        val from = (seconds.lastOrNull() ?: return 0).epochSec - windowSec + 1
        return gaps().sumOf { max(0L, it.endEpochSec - max(it.startEpochSec, from)) }
    }

    /** LAeq over everything logged. */
    @Synchronized
    fun totalLaeq(): Double = energyAverageDb(DoubleArray(seconds.size) { seconds[it].laeqDb })

    @Synchronized
    fun maxLcPeak(): Double = seconds.maxOfOrNull { it.lcPeakDb } ?: Double.NaN

    /** The 30-minute blocks (full and half hour, local time) that hold logged seconds. */
    @Synchronized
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
    @Synchronized
    fun status(): LevelStatus {
        val laeq = movingLaeq()
        val peak = seconds.lastOrNull()?.let { last -> seconds.filter { it.epochSec > last.epochSec - BLOCK_SEC }.maxOf { it.lcPeakDb } }
        return statusOf(laeq, peak ?: Double.NaN)
    }

    @Synchronized
    fun toCsv(): String = buildString {
        val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(zone)
        append("# Audio Analyzer level log (DIN 15905-5)\n")
        append("# Correction K1: ").append(fmt(correctionDb)).append(" dB\n")
        append("time,LAeq_1s,LCeq_1s,LAFmax,LCpeak,LAeq_30min_moving\n")
        val energy = DoubleArray(seconds.size) { 10.0.pow(seconds[it].laeqDb / 10.0) }
        for ((i, s) in seconds.withIndex()) {
            // Added up anew for every row: a running sum would lose a quiet half hour after a loud one to
            // rounding. Backwards from the row like movingLaeq, so it is right after the clock was set back too.
            var sum = 0.0
            var n = 0
            for (j in i downTo 0) {
                val t = seconds[j].epochSec
                if (t > s.epochSec) continue
                if (t <= s.epochSec - BLOCK_SEC) break
                sum += energy[j]
                n++
            }
            val moving = 10.0 * log10(sum / n)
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
        val gaps = gaps()
        if (gaps.isNotEmpty()) {
            append("\n# Not logged\nstart,end,seconds\n")
            for (g in gaps) {
                append(time.format(Instant.ofEpochSecond(g.startEpochSec))).append(',')
                append(time.format(Instant.ofEpochSecond(g.endEpochSec))).append(',').append(g.seconds).append('\n')
            }
        }
    }

    private fun fmt(v: Double) = if (v.isFinite()) String.format(Locale.ROOT, "%.1f", v) else ""

    companion object {
        const val BLOCK_SEC = 1800L
        /** A single missing second is no gap: the clock and the audio blocks don't run in step. */
        const val MIN_GAP_SEC = 2L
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
