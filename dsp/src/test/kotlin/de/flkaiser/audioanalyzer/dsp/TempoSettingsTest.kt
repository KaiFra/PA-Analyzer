package de.flkaiser.audioanalyzer.dsp

import de.flkaiser.audioanalyzer.dsp.TempoSignals.rms
import de.flkaiser.audioanalyzer.dsp.TempoSignals.sine
import de.flkaiser.audioanalyzer.dsp.TempoSignals.whiteNoise
import org.junit.Test
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TempoSettingsTest {

    private val fs = 44_100.0

    private fun db(gain: Double) = 20 * log10(gain)

    private fun assertClose(expected: Double, actual: Double, tolerance: Double) =
        assertTrue(abs(expected - actual) <= tolerance, "expected $expected ± $tolerance, got $actual")

    private fun filteredRms(filter: BandFilter, signal: DoubleArray): Double {
        val copy = signal.copyOf()
        filter.processInPlace(copy)
        return rms(copy, skip = (0.2 * fs).roundToInt()) // skip the settling
    }

    @Test
    fun defaultsFocusOnKickAndBass() {
        assertTrue(TempoFilterPreset.KICK_BASS.matches(TempoSettings()))
        assertEquals(TempoSettings(), TempoSettings().normalized())
    }

    @Test
    fun normalizedClampsValues() {
        val n = TempoSettings(highPassHz = 1.0, lowPassHz = 1e6, minBpm = 1.0, maxBpm = 1000.0, noiseGateDb = 10.0).normalized()
        assertEquals(TempoSettings.HIGH_PASS_MIN, n.highPassHz)
        assertEquals(TempoSettings.LOW_PASS_MAX, n.lowPassHz)
        assertEquals(TempoSettings.BPM_LIMIT_MIN, n.minBpm)
        assertEquals(TempoSettings.BPM_LIMIT_MAX, n.maxBpm)
        assertEquals(TempoSettings.NOISE_GATE_MAX, n.noiseGateDb)
    }

    @Test
    fun normalizedKeepsHighPassBelowLowPass() {
        val n = TempoSettings(highPassHz = 3000.0, lowPassHz = 1000.0).normalized()
        assertTrue(n.highPassHz!! < n.lowPassHz!!)
        assertEquals(3000.0, n.highPassHz)
    }

    @Test
    fun normalizedSwapsReversedRangeAndKeepsAnOctave() {
        val swapped = TempoSettings(minBpm = 180.0, maxBpm = 90.0).normalized()
        assertEquals(90.0, swapped.minBpm)
        assertEquals(180.0, swapped.maxBpm)
        val narrow = TempoSettings(minBpm = 120.0, maxBpm = 130.0).normalized()
        assertEquals(120.0, narrow.minBpm)
        assertEquals(240.0, narrow.maxBpm)
        val top = TempoSettings(minBpm = 250.0, maxBpm = 300.0).normalized()
        assertEquals(300.0, top.maxBpm)
        assertEquals(150.0, top.minBpm)
    }

    @Test
    fun presetsOnlyChangeTheFilters() {
        val custom = TempoSettings(minBpm = 90.0, maxBpm = 190.0, noiseGateDb = -40.0)
        val hats = TempoFilterPreset.HI_HATS.applyTo(custom)
        assertEquals(5000.0, hats.highPassHz)
        assertNull(hats.lowPassHz)
        assertEquals(90.0, hats.minBpm)
        assertEquals(-40.0, hats.noiseGateDb)
        assertEquals(TempoFilterPreset.HI_HATS, TempoFilterPreset.of(hats))
        assertEquals(TempoFilterPreset.FULL_RANGE, TempoFilterPreset.of(TempoSettings(lowPassHz = null)))
    }

    @Test
    fun sectionsAreMinus3dBAtTheCutoff() {
        val lp = BandFilter.Section.lowPass(fs, 1000.0)
        assertClose(-3.01, db(lp.magnitudeAt(fs, 1000.0)), 0.05)
        assertClose(1.0, lp.magnitudeAt(fs, 1.0), 1e-3)
        assertTrue(db(lp.magnitudeAt(fs, 10_000.0)) < -35)
        val hp = BandFilter.Section.highPass(fs, 1000.0)
        assertClose(-3.01, db(hp.magnitudeAt(fs, 1000.0)), 0.05)
        assertTrue(hp.magnitudeAt(fs, 1.0) < 1e-5)
    }

    @Test
    fun sectionStaysStableWithInvalidCutoffs() {
        for (cutoff in listOf(0.0, -5.0, 22_050.0, 1e6)) {
            val lp = BandFilter.Section.lowPass(fs, cutoff)
            val hp = BandFilter.Section.highPass(fs, cutoff)
            for (s in whiteNoise(0.5)) {
                assertTrue(lp.process(s).isFinite() && hp.process(s).isFinite())
            }
        }
    }

    @Test
    fun withoutCutoffsPassesTheSignalUnchanged() {
        val signal = whiteNoise(0.1)
        val copy = signal.copyOf()
        BandFilter(fs, null, null).processInPlace(copy)
        assertContentEquals(signal, copy)
    }

    @Test
    fun lowPassKeepsBassAndRemovesTreble() {
        val filter = BandFilter(fs, null, 200.0)
        assertClose(1.0, filteredRms(filter, sine(60.0, 1.0)) / rms(sine(60.0, 1.0)), 0.02)
        filter.reset()
        assertTrue(db(filteredRms(filter, sine(2000.0, 1.0)) / rms(sine(2000.0, 1.0))) < -70)
    }

    @Test
    fun highPassKeepsTrebleAndRemovesBass() {
        val filter = BandFilter(fs, 2000.0, null)
        assertClose(1.0, filteredRms(filter, sine(8000.0, 1.0)) / rms(sine(8000.0, 1.0)), 0.02)
        filter.reset()
        assertTrue(db(filteredRms(filter, sine(100.0, 1.0)) / rms(sine(100.0, 1.0))) < -90)
    }

    @Test
    fun fourthOrderButterworthSlopes() {
        val lp = BandFilter(fs, null, 1000.0)
        assertClose(-3.01, db(lp.magnitudeAt(1000.0)), 0.05)
        assertClose(-24.1, db(lp.magnitudeAt(2000.0)), 0.5)
        val hp = BandFilter(fs, 1000.0, null)
        assertClose(-3.01, db(hp.magnitudeAt(1000.0)), 0.05)
        assertClose(-24.1, db(hp.magnitudeAt(500.0)), 0.5)
        val band = BandFilter(fs, 300.0, 3000.0)
        assertClose(1.0, band.magnitudeAt(1000.0), 0.02)
        assertTrue(db(band.magnitudeAt(50.0)) < -55)
        assertTrue(db(band.magnitudeAt(15_000.0)) < -50)
    }
}
