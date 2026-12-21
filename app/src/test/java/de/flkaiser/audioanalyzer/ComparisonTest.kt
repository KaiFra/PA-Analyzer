package de.flkaiser.audioanalyzer

import de.flkaiser.audioanalyzer.dsp.MeasurementResult
import de.flkaiser.audioanalyzer.dsp.RubBuzzResult
import de.flkaiser.audioanalyzer.dsp.SweepSettings
import de.flkaiser.audioanalyzer.ui.ChartPalette
import de.flkaiser.audioanalyzer.ui.Compare
import de.flkaiser.audioanalyzer.ui.CurveRole
import de.flkaiser.audioanalyzer.ui.Comparison
import de.flkaiser.audioanalyzer.ui.CurveKind
import de.flkaiser.audioanalyzer.ui.Curves
import org.junit.Test
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class ComparisonTest {

    private val f = doubleArrayOf(100.0, 300.0, 1_000.0, 3_000.0)

    private fun result(vararg db: Double, thd: Double = -40.0) = MeasurementResult(
        settings = SweepSettings(),
        frequencies = f,
        fundamentalDb = db,
        thdDb = DoubleArray(db.size) { thd },
        harmonics = emptyList(),
        rubBuzz = RubBuzzResult.EMPTY,
        delayMs = 0.0,
        inputPeakDbfs = -10.0,
        irSnrDb = 60.0,
        warnings = emptyList(),
    )

    private val current = result(-10.0, -10.0, -10.0, -10.0)
    private val quieter = Comparison("b.csv", "After EQ", result(-15.0, -20.0, -20.0, -25.0), 0)

    @Test
    fun drawsFundamentalAndThdAtAbsoluteLevel() {
        val curves = Compare.curves(quieter, current, align = false)
        assertEquals(listOf(CurveKind.FUNDAMENTAL, CurveKind.DISTORTION), curves.map { it.kind })
        assertEquals(-20.0, curves[0].absoluteDb[1])
        assertEquals(-60.0, curves[1].absoluteDb[1])
        assertEquals(-40.0, curves[1].relativeDb!![1])
        // Ids don't clash with the current measurement's curves.
        kotlin.test.assertTrue(curves.none { it.id == Curves.FUNDAMENTAL || it.id == Curves.THD })
    }

    @Test
    fun alignsToTheMidBandLevelOfTheCurrentMeasurement() {
        // Mid band 200 Hz – 2 kHz: 300 Hz and 1 kHz, median -20 dB vs -10 dB.
        assertEquals(10.0, Compare.alignOffset(current, quieter.result), 1e-9)
        val aligned = Compare.curves(quieter, current, align = true)
        assertEquals(listOf(-5.0, -10.0, -10.0, -15.0), aligned[0].absoluteDb.toList())
    }

    @Test
    fun readoutShowsLevelAndDifference() {
        val curves = Compare.curves(quieter, current, align = false)
        val reference = Curves.build(current).first { it.id == Curves.FUNDAMENTAL }
        assertEquals("-20.0 dB (-10.0)", Compare.readout(curves[0], reference, 1_000.0, Locale.US))
        assertEquals("-20.0 dB", Compare.readout(curves[0], null, 1_000.0, Locale.US))
        assertNull(Compare.readout(curves[0], reference, 10_000.0, Locale.US))
    }

    @Test
    fun everyComparedMeasurementHasItsOwnColour() {
        for (palette in listOf(ChartPalette.Light, ChartPalette.Dark)) {
            val colors = (0 until Compare.MAX).map { Compare.color(Comparison("m$it", "m$it", current, it), palette) }
            assertEquals(Compare.MAX, colors.toSet().size)
            // Never the open measurement's fundamental or THD colour.
            assertFalse(palette.color(CurveRole.MEASURED) in colors)
            assertFalse(palette.color(CurveRole.THD) in colors)
        }
    }
}
