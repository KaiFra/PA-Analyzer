package de.flkaiser.audioanalyzer.dsp

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

data class FeedbackSettings(
    /** How far a peak must stand above its surroundings (median of ±1/3 octave), dB. */
    val prominenceDb: Double = 15.0,
    /** How long a peak must stay (at the same frequency) before it counts as feedback. */
    val holdSec: Double = 0.3,
    /** Quieter peaks are ignored, dBFS. */
    val minLevelDb: Double = -75.0,
    val minHz: Double = 50.0,
    val maxHz: Double = 16_000.0,
    /** Depth of a new notch; each time the same frequency rings again it gets [stepDb] deeper, up to [maxDepthDb]. */
    val firstDepthDb: Double = 6.0,
    val stepDb: Double = 3.0,
    val maxDepthDb: Double = 12.0,
    /** Q of the suggested notches (10 ≈ 1/7 octave, the narrowest many mixers offer). */
    val notchQ: Double = 10.0,
) {
    fun validate(): List<String> = buildList {
        if (prominenceDb !in 6.0..40.0) add("Prominence must be between 6 and 40 dB.")
        if (holdSec !in 0.05..5.0) add("Hold time must be between 0.05 and 5 s.")
        if (!(minHz > 0 && maxHz > minHz)) add("Invalid frequency range.")
        if (firstDepthDb <= 0 || maxDepthDb < firstDepthDb || stepDb < 0) add("Invalid notch depths.")
        if (notchQ !in 0.5..50.0) add("Notch Q must be between 0.5 and 50.")
    }
}

/** A peak being watched: it may turn into feedback if it stays. */
data class FeedbackCandidate(
    val frequencyHz: Double,
    val levelDb: Double,
    val prominenceDb: Double,
    /** How long it has been there, seconds. */
    val ageSec: Double,
    /** Level change per second since it appeared (positive: building up). */
    val growthDbPerSec: Double,
)

/** A frequency that rang (fed back), with its suggested notch. */
data class RingingFrequency(
    val frequencyHz: Double,
    val maxLevelDb: Double,
    val prominenceDb: Double,
    /** How often it rang (each time after it had died away). */
    val count: Int,
    val depthDb: Double,
    val firstSec: Double,
    val lastSec: Double,
) {
    val note: MusicalNote? get() = MusicalNote.of(frequencyHz)

    fun notch(q: Double): EqFilter = EqFilter(FilterType.PEAK, frequencyHz, -depthDb, q)
}

/**
 * Finds feedback while ringing out monitors or main speakers: narrow peaks that stand far above their
 * surroundings and stay at one frequency. Feed it the live analyzer's spectra; the frequencies
 * it [found] come with notch suggestions that get deeper when a frequency rings again.
 *
 * Music also has sustained narrow tones, so it works best with an open microphone and no
 * programme, raising the gain step by step.
 */
class FeedbackFinder(settings: FeedbackSettings = FeedbackSettings()) {

    /** Can be changed while running; what was found is kept. */
    var settings: FeedbackSettings = settings
        set(value) {
            val errors = value.validate()
            require(errors.isEmpty()) { errors.first() }
            field = value
        }

    init {
        val errors = settings.validate()
        require(errors.isEmpty()) { errors.first() }
    }

    private class Track(
        var frequencyHz: Double,
        var startSec: Double,
        val startLevel: Double,
        var levelDb: Double,
        var prominenceDb: Double,
        var lastSec: Double,
        var reported: Boolean = false,
    )

    private val tracks = ArrayList<Track>()
    private val ringing = ArrayList<RingingFrequency>()

    /** Frequencies that rang, ascending. */
    val found: List<RingingFrequency> get() = ringing.sortedBy { it.frequencyHz }

    var candidates: List<FeedbackCandidate> = emptyList()
        private set

    fun clear() {
        tracks.clear()
        ringing.clear()
        candidates = emptyList()
    }

    fun remove(frequencyHz: Double) {
        ringing.removeAll { sameFrequency(it.frequencyHz, frequencyHz) }
    }

    /** Notch filters for everything found, the deepest first, at most [maxFilters]. */
    fun notches(maxFilters: Int = Int.MAX_VALUE): List<EqFilter> =
        ringing.sortedWith(compareByDescending<RingingFrequency> { it.depthDb }.thenByDescending { it.maxLevelDb })
            .take(maxFilters)
            .map { it.notch(settings.notchQ) }
            .sortedBy { it.frequencyHz }

    /**
     * Processes one spectrum. Returns the frequencies that started ringing with this spectrum
     * (usually none).
     */
    fun process(spectrum: LiveSpectrum): List<RingingFrequency> = process(spectrum.frequencies, spectrum.levelDb, spectrum.timeSec)

    fun process(frequencies: DoubleArray, levelDb: DoubleArray, timeSec: Double): List<RingingFrequency> {
        restartIfNew(timeSec)
        val peaks = findPeaks(frequencies, levelDb)
        val existing = tracks.size
        val seen = BooleanArray(existing)
        for (p in peaks) {
            val i = (0 until existing).firstOrNull { !seen[it] && sameFrequency(tracks[it].frequencyHz, p.frequencyHz) }
            if (i == null) {
                tracks += Track(p.frequencyHz, timeSec, p.levelDb, p.levelDb, p.prominenceDb, timeSec)
            } else {
                seen[i] = true
                val t = tracks[i]
                t.frequencyHz = p.frequencyHz
                t.levelDb = p.levelDb
                t.prominenceDb = p.prominenceDb
                t.lastSec = timeSec
            }
        }
        // A track survives a short gap (one missed spectrum), then it is gone.
        tracks.removeAll { timeSec - it.lastSec > GAP_SEC }

        val started = mutableListOf<RingingFrequency>()
        for (t in tracks) {
            if (t.reported || t.lastSec != timeSec || timeSec - t.startSec < settings.holdSec) continue
            // Steady or building up; a decaying peak (a struck note, a resonance after a hit) is no feedback.
            val growth = (t.levelDb - t.startLevel) / max(timeSec - t.startSec, 1e-6)
            if (growth < -DECAY_LIMIT_DB_PER_SEC) continue
            t.reported = true
            started += register(t, timeSec)
        }
        candidates = tracks.filter { it.lastSec == timeSec }.map {
            val age = timeSec - it.startSec
            FeedbackCandidate(it.frequencyHz, it.levelDb, it.prominenceDb, age, if (age > 0) (it.levelDb - it.startLevel) / age else 0.0)
        }
        return started
    }

    /**
     * The input was restarted and its time begins at 0 again: peaks being watched start anew. What rang
     * before the restart is not counted again while it goes on.
     */
    private fun restartIfNew(timeSec: Double) {
        if (tracks.none { it.lastSec > timeSec }) return
        tracks.removeAll { !it.reported }
        for (t in tracks) {
            t.startSec = timeSec
            t.lastSec = timeSec
        }
    }

    private fun register(t: Track, timeSec: Double): RingingFrequency {
        val existing = ringing.indexOfFirst { sameFrequency(it.frequencyHz, t.frequencyHz) }
        val entry = if (existing < 0) {
            RingingFrequency(t.frequencyHz, t.levelDb, t.prominenceDb, 1, settings.firstDepthDb, t.startSec, timeSec)
        } else {
            val old = ringing.removeAt(existing)
            old.copy(
                maxLevelDb = max(old.maxLevelDb, t.levelDb),
                prominenceDb = max(old.prominenceDb, t.prominenceDb),
                count = old.count + 1,
                depthDb = min(settings.maxDepthDb, old.depthDb + settings.stepDb),
                lastSec = timeSec,
            )
        }
        ringing += entry
        return entry
    }

    private class Peak(val frequencyHz: Double, val levelDb: Double, val prominenceDb: Double)

    /** Local maxima that stand [FeedbackSettings.prominenceDb] above the median of their ±1/3-octave surroundings. */
    private fun findPeaks(f: DoubleArray, db: DoubleArray): List<Peak> {
        val out = ArrayList<Peak>()
        val scratch = DoubleArray(f.size)
        val wide = 2.0.pow(1.0 / 3.0)
        val narrow = 2.0.pow(1.0 / 24.0)
        var lo = 0
        var hi = 0
        for (i in 1 until f.size - 1) {
            val v = db[i]
            if (f[i] < settings.minHz || f[i] > settings.maxHz || v < settings.minLevelDb) continue
            if (v < db[i - 1] || v <= db[i + 1]) continue
            while (lo < i && f[lo] < f[i] / wide) lo++
            if (hi < i) hi = i
            while (hi < f.size - 1 && f[hi + 1] <= f[i] * wide) hi++
            var n = 0
            for (j in lo..hi) if (f[j] < f[i] / narrow || f[j] > f[i] * narrow) scratch[n++] = db[j]
            if (n < MIN_NEIGHBOURS) continue
            val median = median(scratch, n)
            val prominence = v - median
            if (prominence >= settings.prominenceDb) out += Peak(f[i], v, prominence)
        }
        // Several maxima of one peak (e.g. at band joins of the multi-resolution FFT): keep the strongest.
        out.sortByDescending { it.levelDb }
        val kept = ArrayList<Peak>()
        for (p in out) if (kept.none { sameFrequency(it.frequencyHz, p.frequencyHz) }) kept += p
        return kept
    }

    private fun median(values: DoubleArray, n: Int): Double {
        java.util.Arrays.sort(values, 0, n)
        return if (n % 2 == 1) values[n / 2] else 0.5 * (values[n / 2 - 1] + values[n / 2])
    }

    companion object {
        /** Peaks closer than 1/24 octave are the same frequency. */
        private val SAME = ln(2.0) / 24.0
        private const val GAP_SEC = 0.12
        private const val DECAY_LIMIT_DB_PER_SEC = 10.0
        private const val MIN_NEIGHBOURS = 6

        fun sameFrequency(a: Double, b: Double): Boolean = abs(ln(a / b)) <= SAME

        /** Rounds a notch frequency the way it would be typed into a mixer (3 significant digits). */
        fun displayFrequency(hz: Double): Double {
            if (hz <= 0) return hz
            val digits = kotlin.math.floor(kotlin.math.log10(hz)).toInt() - 2
            val scale = 10.0.pow(digits)
            return (hz / scale).roundToInt() * scale
        }
    }
}
