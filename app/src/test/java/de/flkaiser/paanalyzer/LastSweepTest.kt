package de.flkaiser.paanalyzer

import de.flkaiser.paanalyzer.dsp.MaxLevelSettings
import de.flkaiser.paanalyzer.dsp.SweepSettings
import de.flkaiser.paanalyzer.settings.AppSettings
import de.flkaiser.paanalyzer.settings.LastSweep
import de.flkaiser.paanalyzer.settings.LastSweepCodec
import de.flkaiser.paanalyzer.settings.SettingsForm
import de.flkaiser.paanalyzer.tools.align.AlignSettings
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LastSweepTest {

    private val last = LastSweep("Frequency response", startHz = 30.0, endHz = 18_000.0, durationSec = 6.0, levelDbfs = -14.0)

    @Test
    fun codecRoundTrip() {
        assertEquals(last, LastSweepCodec.decode(LastSweepCodec.encode(last)))
        assertNull(LastSweepCodec.decode(emptyMap()))
        assertNull(LastSweepCodec.decode(LastSweepCodec.encode(last) + ("lastSweep.endHz" to "oops")))
    }

    @Test
    fun recordsTheSignalOfASweep() {
        val sweep = SweepSettings(startHz = 40.0, endHz = 16_000.0, durationSec = 2.0, levelDbfs = -20.0)
        assertEquals(LastSweep("Max level test", 40.0, 16_000.0, 2.0, -20.0), LastSweep.of("Max level test", sweep))
        assertEquals("30 Hz to 18 kHz, 6 s, -14 dBFS", last.summary)
        assertEquals("20 Hz to 20 kHz, 5.5 s, -12.5 dBFS", LastSweep("x", 20.0, 20_000.0, 5.5, -12.5).summary)
    }

    @Test
    fun frequencyResponseTakesTheSignalAndKeepsTheRest() {
        val form = SettingsForm.from(AppSettings()).copy(averages = "3")
        assertFalse(last.matches(form))
        val copied = last.applyTo(form)
        assertTrue(last.matches(copied))
        val sweep = copied.parse().settings!!.sweep
        assertEquals(30.0, sweep.startHz)
        assertEquals(18_000.0, sweep.endHz)
        assertEquals(6.0, sweep.durationSec)
        assertEquals(-14.0, sweep.levelDbfs)
        assertEquals(3, sweep.averages)
        // Same numbers written differently count as the same signal.
        assertTrue(last.matches(copied.copy(endHz = "18000.0", levelDbfs = "-14,0")))
    }

    @Test
    fun alignmentTakesLengthAndLevel() {
        val copied = last.applyTo(AlignSettings(subOnLeft = false, sweepSec = 3.0, levelDbfs = -20.0))
        assertEquals(AlignSettings(subOnLeft = false, sweepSec = 6.0, levelDbfs = -14.0), copied)
        // Clamped to what the settings offer.
        val long = LastSweep("x", 20.0, 20_000.0, 30.0, -60.0).applyTo(AlignSettings())
        assertEquals(AlignSettings.SWEEP_SEC_RANGE.endInclusive, long.sweepSec)
        assertEquals(AlignSettings.LEVEL_RANGE.start, long.levelDbfs)
    }

    @Test
    fun maxLevelTakesRangeAndLengthButNotTheLevel() {
        val base = MaxLevelSettings()
        val copied = last.applyTo(base)
        assertEquals(base.copy(startHz = 30.0, endHz = 18_000.0, sweepSec = 6.0), copied)
        assertEquals(base.startDbfs, copied.startDbfs)
        // A range the test can't use leaves the settings unchanged.
        val narrow = LastSweep("x", 500.0, 2_000.0, 3.0, -10.0)
        assertTrue(narrow.applyTo(base).validate().isEmpty())
    }

    @Test
    fun alignmentSweepUsesTheGlobalSampleRate() {
        assertEquals(96_000, AlignSettings().sweep(96_000).sampleRate)
        assertTrue(AlignSettings().sweep(44_100).validate().isEmpty())
    }
}
