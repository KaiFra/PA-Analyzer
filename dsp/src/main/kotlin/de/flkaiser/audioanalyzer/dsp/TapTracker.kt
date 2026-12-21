package de.flkaiser.audioanalyzer.dsp

/**
 * Turns a series of taps into a tempo.
 *
 * The main reading is the average tempo since the first tap of the current session, like a
 * classic tap-tempo button: the longer you tap, the more precise it gets. A session ends with
 * [reset] or automatically when the user pauses for longer than [restartAfterMs]; its numbers
 * stay available as "previous" values. Times are in milliseconds from any monotonic clock.
 */
class TapTracker(
    /** A pause longer than this starts a new session on the next tap. */
    val restartAfterMs: Double = 3_000.0,
    /** Taps closer together than this are treated as one (e.g. a double touch). */
    val minIntervalMs: Double = 100.0,
    /** Number of taps used for [recentBpm]. */
    val recentTaps: Int = 5,
) {
    init {
        require(recentTaps >= 2)
    }

    private val times = ArrayList<Double>()

    /** Taps in the current session. */
    val taps: Int get() = times.size

    /** Highest average tempo reached in this session. */
    var peakBpm: Double = 0.0
        private set

    var previousTaps: Int = 0
        private set
    var previousBpm: Double? = null
        private set
    var previousPeakBpm: Double = 0.0
        private set

    /** Average tempo since the first tap, or null before the second tap. */
    val bpm: Double?
        get() = if (times.size < 2) null else bpmOver(times.first(), times.last(), times.size - 1)

    /** Tempo over the last [recentTaps] taps; follows tempo changes quickly. */
    val recentBpm: Double?
        get() {
            if (times.size < 2) return null
            val first = if (times.size > recentTaps) times.size - recentTaps else 0
            return bpmOver(times[first], times.last(), times.size - 1 - first)
        }

    /** Whether a tap at [timeMs] would start a new session. */
    fun wouldRestart(timeMs: Double): Boolean {
        if (times.isEmpty()) return false
        val sinceLast = timeMs - times.last()
        return sinceLast < 0 || sinceLast > restartAfterMs
    }

    /** Registers a tap. Returns false if it was ignored as a duplicate. */
    fun tap(timeMs: Double): Boolean {
        if (times.isNotEmpty()) {
            val sinceLast = timeMs - times.last()
            // A time from the past means the time source changed: start over instead of guessing.
            if (sinceLast < 0 || sinceLast > restartAfterMs) {
                reset()
            } else if (sinceLast < minIntervalMs) {
                return false
            }
        }
        times += timeMs
        bpm?.let { if (it > peakBpm) peakBpm = it }
        return true
    }

    /** Ends the current session. Its values become the "previous" values, unless it had no taps. */
    fun reset() {
        if (times.isNotEmpty()) {
            previousTaps = times.size
            previousBpm = bpm
            previousPeakBpm = peakBpm
        }
        times.clear()
        peakBpm = 0.0
    }

    /** An immutable copy of the current numbers, for UIs that only redraw when a value changes. */
    fun readings(): TapReadings = TapReadings(
        taps = taps,
        bpm = bpm,
        recentBpm = recentBpm,
        peakBpm = peakBpm,
        previousTaps = previousTaps,
        previousBpm = previousBpm,
        previousPeakBpm = previousPeakBpm,
    )

    private fun bpmOver(fromMs: Double, toMs: Double, intervals: Int): Double {
        val span = toMs - fromMs
        return if (span <= 0) 0.0 else intervals * 60_000.0 / span
    }
}

/** A snapshot of a [TapTracker]'s numbers. */
data class TapReadings(
    val taps: Int = 0,
    val bpm: Double? = null,
    val recentBpm: Double? = null,
    val peakBpm: Double = 0.0,
    val previousTaps: Int = 0,
    val previousBpm: Double? = null,
    val previousPeakBpm: Double = 0.0,
)
