package de.flkaiser.audioanalyzer.dsp

import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OctaveBandsTest {

    private val fs = 48_000

    private fun spectrumOf(signal: FloatArray, settings: LiveSettings = LiveSettings(averaging = 0.9)): Pair<LiveSpectrumAnalyzer, LiveSpectrum> {
        val analyzer = LiveSpectrumAnalyzer(settings)
        var last: LiveSpectrum? = null
        var i = 0
        while (i < signal.size) {
            val n = minOf(480, signal.size - i)
            analyzer.process(signal, i, n)?.let { last = it }
            i += n
        }
        return analyzer to last!!
    }

    @Test
    fun thirdOctaveBandsHaveTheNominalCentres() {
        val bands = OctaveBands.create(3)
        assertEquals(30, bands.size)
        assertEquals("25", bands.first().nominal)
        assertEquals("20k", bands.last().nominal)
        val k = bands.first { it.nominal == "1k" }
        assertEquals(1000.0, k.centerHz, 1e-9)
        assertEquals(1000.0 / 10.0.pow(0.05), k.lowHz, 1e-9)
        assertEquals(1000.0 * 10.0.pow(0.05), k.highHz, 1e-9)
        // Neighbours touch.
        for (i in 1 until bands.size) assertEquals(bands[i - 1].highHz, bands[i].lowHz, 1e-9)
        assertEquals(63.1, bands.first { it.nominal == "63" }.centerHz, 0.05)
    }

    @Test
    fun octaveBandsAreEveryThirdBand() {
        val bands = OctaveBands.create(1, 31.5, 16_000.0)
        assertEquals(listOf("31.5", "63", "125", "250", "500", "1k", "2k", "4k", "8k", "16k"), bands.map { it.nominal })
        val k = bands.first { it.nominal == "1k" }
        assertEquals(1000.0 / 10.0.pow(0.15), k.lowHz, 1e-9)
    }

    @Test
    fun rejectsOtherFractions() {
        runCatching { OctaveBands.create(6) }.let { assertTrue(it.isFailure) }
    }

    @Test
    fun windowNoiseBandwidths() {
        assertEquals(1.5, WindowFunction.HANN.noiseBandwidthBins, 1e-6)
        assertEquals(2.004, WindowFunction.BLACKMAN_HARRIS.noiseBandwidthBins, 0.01)
        assertEquals(3.77, WindowFunction.FLAT_TOP.noiseBandwidthBins, 0.03)
    }

    @Test
    fun sineShowsUpInItsBandWithItsLevel() {
        for (window in WindowFunction.entries) {
            val signal = FloatArray(3 * fs) { (0.5 * sin(2 * PI * 1000.0 * it / fs)).toFloat() }
            val (analyzer, spectrum) = spectrumOf(signal, LiveSettings(window = window, averaging = 0.9))
            val levels = analyzer.bandLevels(spectrum, OctaveBands.create(3))
            val i = levels.bands.indexOfFirst { it.nominal == "1k" }
            assertEquals(20 * log10(0.5), levels.levelDb[i], 0.1, "$window")
            assertTrue(levels.levelDb[i - 2] < levels.levelDb[i] - 40, "$window leaks")
            assertEquals(levels.levelDb[i], levels.totalDb, 0.1)
        }
    }

    @Test
    fun lowSineIsFoundInADecimatedBand() {
        val signal = FloatArray(2 * fs) { (0.1 * sin(2 * PI * 40.0 * it / fs)).toFloat() }
        val (analyzer, spectrum) = spectrumOf(signal)
        val levels = analyzer.bandLevels(spectrum, OctaveBands.create(3))
        val i = levels.bands.indexOfFirst { it.nominal == "40" }
        assertEquals(-20.0, levels.levelDb[i], 0.5)
    }

    @Test
    fun whiteNoiseBandsRiseThreeDecibelsPerOctave() {
        val random = Random(7)
        val sigma = 0.05
        val signal = FloatArray(4 * fs) { (sigma * random.nextGaussian()).toFloat() }
        val (analyzer, spectrum) = spectrumOf(signal, LiveSettings(averaging = 0.95))
        val levels = analyzer.bandLevels(spectrum, OctaveBands.create(3))
        // Expected band power of white noise: σ² · bandwidth / (fs/2); sine-referenced levels add 3 dB.
        for (nominal in listOf("250", "1k", "4k")) {
            val i = levels.bands.indexOfFirst { it.nominal == nominal }
            val band = levels.bands[i]
            val expected = 10 * log10(2 * sigma * sigma * (band.highHz - band.lowHz) / (fs / 2.0))
            assertEquals(expected, levels.levelDb[i], 1.0, nominal)
        }
        // The whole spectrum adds up to the signal power.
        val all = analyzer.bandLevels(spectrum, listOf(OctaveBand(sqrt(20.0 * 24_000), 20.0, 24_000.0, "all")))
        assertEquals(10 * log10(2 * sigma * sigma), all.levelDb[0], 0.5)
    }

    @Test
    fun bandsWithoutPointsAreInterpolated() {
        val frequencies = doubleArrayOf(100.0, 200.0, 400.0)
        val levels = doubleArrayOf(-20.0, -20.0, -20.0)
        val widths = doubleArrayOf(100.0, 100.0, 100.0)
        val band = OctaveBands.create(3).first { it.nominal == "125" }
        val result = OctaveBands.levels(listOf(band), frequencies, levels, widths, WindowFunction.HANN)
        val expected = -20.0 + 10 * log10((band.highHz - band.lowHz) / 100.0 / 1.5)
        assertEquals(expected, result.levelDb[0], 1e-9)
        val outside = OctaveBands.levels(OctaveBands.create(3, 20_000.0, 20_000.0), frequencies, levels, widths, WindowFunction.HANN)
        assertTrue(outside.levelDb[0].isNaN())
    }

    @Test
    fun weightingIsAddedAtTheCentres() {
        val bands = OctaveBands.create(1, 63.0, 1000.0)
        val flat = BandLevels(bands, DoubleArray(bands.size) { 80.0 })
        val a = flat.weighted(FrequencyWeighting.A)
        assertEquals(80.0 - 26.2, a.levelDb.first(), 0.1)
        assertEquals(80.0, a.levelDb.last(), 0.01)
        assertTrue(BandLevels(bands, DoubleArray(bands.size) { Double.NaN }).totalDb.isNaN())
    }
}
