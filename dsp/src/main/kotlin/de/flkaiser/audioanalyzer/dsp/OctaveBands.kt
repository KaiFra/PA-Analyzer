package de.flkaiser.audioanalyzer.dsp

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

/** One fractional-octave band: exact centre and edges (base-10 system of IEC 61260-1) and its nominal label. */
data class OctaveBand(val centerHz: Double, val lowHz: Double, val highHz: Double, val nominal: String)

/** Levels of a set of [bands], in the unit of the spectrum they came from. NaN where a band holds no data. */
class BandLevels(val bands: List<OctaveBand>, val levelDb: DoubleArray) {
    init {
        require(bands.size == levelDb.size)
    }

    /** Energetic sum of all bands (NaN bands are skipped). */
    val totalDb: Double
        get() {
            var sum = 0.0
            var any = false
            for (l in levelDb) if (l.isFinite()) {
                sum += 10.0.pow(l / 10.0)
                any = true
            }
            return if (any) 10.0 * log10(sum) else Double.NaN
        }

    /** Adds a weighting (e.g. A) at each band centre. */
    fun weighted(weighting: FrequencyWeighting): BandLevels =
        BandLevels(bands, DoubleArray(bands.size) { levelDb[it] + weighting.analogDb(bands[it].centerHz) })
}

/**
 * Octave and 1/3-octave bands after IEC 61260-1 (base-10: G = 10^(3/10), centres 1000·G^(n/b)),
 * and band levels from a live spectrum.
 */
object OctaveBands {

    private val THIRD_NOMINAL = listOf(
        "10", "12.5", "16", "20", "25", "31.5", "40", "50", "63", "80", "100", "125", "160", "200", "250", "315", "400", "500",
        "630", "800", "1k", "1.25k", "1.6k", "2k", "2.5k", "3.15k", "4k", "5k", "6.3k", "8k", "10k", "12.5k", "16k", "20k",
    )

    /** Index of 1 kHz in [THIRD_NOMINAL]. */
    private const val KHZ_INDEX = 20

    /**
     * Bands of 1/[fraction] octave (1 or 3) whose centres lie in [minHz]..[maxHz] (nominal values,
     * e.g. 25 Hz to 20 kHz).
     */
    fun create(fraction: Int = 3, minHz: Double = 25.0, maxHz: Double = 20_000.0): List<OctaveBand> {
        require(fraction == 1 || fraction == 3) { "Only octave and 1/3-octave bands are supported" }
        val g = 10.0.pow(0.3)
        val out = ArrayList<OctaveBand>()
        for (third in -KHZ_INDEX until THIRD_NOMINAL.size - KHZ_INDEX) {
            if (fraction == 1 && Math.floorMod(third, 3) != 0) continue
            val center = 1000.0 * g.pow(third / 3.0)
            // Compare with a little slack so nominal limits (e.g. 25 Hz for 25.12 Hz) include their band.
            if (center < minHz / 1.06 || center > maxHz * 1.06) continue
            val half = g.pow(1.0 / (2.0 * fraction))
            out += OctaveBand(center, center / half, center * half, THIRD_NOMINAL[third + KHZ_INDEX])
        }
        return out
    }

    /**
     * Band levels from a (sine-calibrated) live spectrum: the power of the points inside each band
     * is summed and divided by the window's noise bandwidth, so broadband noise reads its true band
     * power. Points may come from several FFT resolutions; each covers the bins of its own band.
     * Bands without a point (narrow low bands at coarse resolution) take the interpolated
     * level of the nearest point, scaled by the ratio of band width to bin width.
     *
     * @param binWidths width in Hz of the FFT bin behind each point
     */
    fun levels(
        bands: List<OctaveBand>,
        frequencies: DoubleArray,
        levelDb: DoubleArray,
        binWidths: DoubleArray,
        window: WindowFunction,
    ): BandLevels {
        require(frequencies.size == levelDb.size && frequencies.size == binWidths.size)
        val enbw = window.noiseBandwidthBins
        val out = DoubleArray(bands.size) { Double.NaN }
        for ((b, band) in bands.withIndex()) {
            var sum = 0.0
            var count = 0
            var from = frequencies.binarySearch(band.lowHz).let { if (it < 0) -it - 1 else it }
            while (from < frequencies.size && frequencies[from] < band.highHz) {
                if (levelDb[from].isFinite()) {
                    sum += 10.0.pow(levelDb[from] / 10.0)
                    count++
                }
                from++
            }
            out[b] = when {
                count > 0 -> 10.0 * log10(max(sum / enbw, 1e-30))
                frequencies.isEmpty() || band.highHz < frequencies.first() || band.lowHz > frequencies.last() -> Double.NaN
                else -> {
                    val i = nearest(frequencies, band.centerHz)
                    levelDb[i] + 10.0 * log10((band.highHz - band.lowHz) / binWidths[i] / enbw)
                }
            }
        }
        return BandLevels(bands, out)
    }

    private fun nearest(xs: DoubleArray, x: Double): Int {
        var i = xs.binarySearch(x)
        if (i >= 0) return i
        i = -i - 1
        if (i == 0) return 0
        if (i == xs.size) return xs.lastIndex
        return if (x / xs[i - 1] < xs[i] / x) i - 1 else i
    }
}
