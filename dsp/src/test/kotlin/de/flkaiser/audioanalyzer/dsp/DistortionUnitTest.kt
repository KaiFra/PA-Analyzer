package de.flkaiser.audioanalyzer.dsp

import org.junit.Test
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DistortionUnitTest {

    @Test
    fun percentAndDbConvertBothWays() {
        assertEquals(-20.0, percentToDb(10.0), 1e-9)
        assertEquals(-40.0, percentToDb(1.0), 1e-9)
        assertTrue(percentToDb(0.0).isInfinite())
        for (u in DistortionUnit.entries) assertEquals(3.0, u.toPercent(u.fromPercent(3.0)), 1e-9)
        assertEquals(-60.0, DistortionUnit.DB.fromDb(-60.0))
        assertEquals(0.1, DistortionUnit.PERCENT.fromDb(-60.0), 1e-12)
    }

    @Test
    fun formatsInTheChosenUnit() {
        assertEquals("-20.0 dB", DistortionUnit.DB.format(10.0, Locale.ROOT))
        assertEquals("10 %", DistortionUnit.PERCENT.format(10.0, Locale.ROOT))
        assertEquals("2.5 %", DistortionUnit.PERCENT.format(2.5, Locale.ROOT))
        assertEquals("0.25 %", DistortionUnit.PERCENT.format(0.25, Locale.ROOT))
        assertEquals("-32,0 dB", DistortionUnit.DB.formatDb(-32.0, Locale.GERMANY))
        assertEquals("-", DistortionUnit.DB.format(Double.NaN, Locale.ROOT))
        assertEquals("-", DistortionUnit.DB.format(0.0, Locale.ROOT))
    }

    @Test
    fun percentAxisLabelsAreShort() {
        assertEquals("10", DistortionUnit.axisPercent(-20.0, Locale.ROOT))
        assertEquals("1", DistortionUnit.axisPercent(-40.0, Locale.ROOT))
        assertEquals("3.2", DistortionUnit.axisPercent(-30.0, Locale.ROOT))
        assertEquals("0.1", DistortionUnit.axisPercent(-60.0, Locale.ROOT))
        assertEquals("0.32", DistortionUnit.axisPercent(-50.0, Locale.ROOT))
        assertEquals("100", DistortionUnit.axisPercent(0.0, Locale.ROOT))
    }

    @Test
    fun recordValuesOfDistortionFollowTheUnit() {
        val thd = ResultValue("thd_mid", "THD 200 Hz-2 kHz", 1.0, "%", decimals = 2)
        assertEquals("1.00 %", thd.format(Locale.ROOT))
        assertEquals("-40.0 dB", thd.format(Locale.ROOT, DistortionUnit.DB))
        // Other percentages (D50, summation) stay percent.
        val d50 = ResultValue("d50_mid", "D50", 60.0, "%", decimals = 0)
        assertEquals("60 %", d50.format(Locale.ROOT, DistortionUnit.DB))
        assertTrue(Quantity.DISTORTION_PER_STEP.isDistortionRatio)
        assertTrue(!Quantity.DISTORTION.isDistortionRatio)
    }
}
