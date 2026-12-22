package de.flkaiser.audioanalyzer

import de.flkaiser.audioanalyzer.dsp.TempoSettings
import de.flkaiser.audioanalyzer.settings.TempoSettingsCodec
import de.flkaiser.audioanalyzer.ui.BpmMethod
import de.flkaiser.audioanalyzer.ui.LiveMode
import de.flkaiser.audioanalyzer.ui.describeTempoFilter
import de.flkaiser.audioanalyzer.ui.formatBpm
import org.junit.Test
import kotlin.test.assertEquals

class TempoSettingsCodecTest {

    @Test
    fun roundTripKeepsDisabledFilters() {
        val s = TempoSettings(highPassHz = 120.0, lowPassHz = null, minBpm = 80.0, maxBpm = 180.0, noiseGateDb = -50.0)
        val values = TempoSettingsCodec.encode(s, LiveMode.BPM, BpmMethod.TAP)
        assertEquals(s, TempoSettingsCodec.decodeSettings(values))
        assertEquals(LiveMode.BPM, TempoSettingsCodec.decodeMode(values))
        assertEquals(BpmMethod.TAP, TempoSettingsCodec.decodeMethod(values))
        val off = TempoSettings(highPassHz = null, lowPassHz = null)
        assertEquals(off, TempoSettingsCodec.decodeSettings(TempoSettingsCodec.encode(off, LiveMode.SPECTRUM, BpmMethod.LISTEN)))
    }

    @Test
    fun invalidValuesFallBackToDefaults() {
        assertEquals(TempoSettings(), TempoSettingsCodec.decodeSettings(emptyMap()))
        assertEquals(TempoSettings(), TempoSettingsCodec.decodeSettings(mapOf("bpm.lowPassHz" to "x", "bpm.minBpm" to "NaN")))
        assertEquals(LiveMode.SPECTRUM, TempoSettingsCodec.decodeMode(mapOf("live.mode" to "RADIO")))
        assertEquals(BpmMethod.LISTEN, TempoSettingsCodec.decodeMethod(emptyMap()))
        // Stored values are brought back into range.
        assertEquals(TempoSettings.BPM_LIMIT_MAX, TempoSettingsCodec.decodeSettings(mapOf("bpm.maxBpm" to "999")).maxBpm)
    }

    @Test
    fun filterSummary() {
        assertEquals("Kick & bass · below 200 Hz · 60-200 BPM", describeTempoFilter(TempoSettings()))
        assertEquals("1.5 kHz - 12 kHz · 90-180 BPM", describeTempoFilter(TempoSettings(1500.0, 12_000.0, 90.0, 180.0)))
        assertEquals("Hi-hats · above 5.0 kHz · 60-200 BPM", describeTempoFilter(TempoSettings(highPassHz = 5000.0, lowPassHz = null)))
        assertEquals("127.5", formatBpm(127.49))
        assertEquals("-", formatBpm(null))
    }
}
