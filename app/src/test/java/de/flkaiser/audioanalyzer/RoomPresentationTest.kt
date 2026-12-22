package de.flkaiser.audioanalyzer

import de.flkaiser.audioanalyzer.dsp.BandSelection
import de.flkaiser.audioanalyzer.dsp.FloorPosition
import de.flkaiser.audioanalyzer.dsp.RoomAnalysis
import de.flkaiser.audioanalyzer.dsp.RoomMetrics
import de.flkaiser.audioanalyzer.dsp.RoomModes
import de.flkaiser.audioanalyzer.dsp.RoomPoint
import de.flkaiser.audioanalyzer.dsp.RoomQuantity
import de.flkaiser.audioanalyzer.dsp.RoomSurvey
import de.flkaiser.audioanalyzer.dsp.SweepSettings
import de.flkaiser.audioanalyzer.room.TrackingStatus
import de.flkaiser.audioanalyzer.ui.PlanTransform
import de.flkaiser.audioanalyzer.ui.RoomPresentation
import de.flkaiser.audioanalyzer.ui.RoomSweep
import de.flkaiser.audioanalyzer.ui.ColorScales
import de.flkaiser.audioanalyzer.ui.colorScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import de.flkaiser.audioanalyzer.dsp.FloorBounds
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoomPresentationTest {

    private fun metrics(level: Double, rt: Double) = RoomMetrics(level, rt, rt, rt, 2.0, 4.0, 0.6, 55.0)

    private fun point(id: Int, x: Double, y: Double, level: Double, bands: Map<Int, RoomMetrics> = mapOf(500 to metrics(level, 1.0), 1000 to metrics(level, 0.8))) =
        RoomPoint(id, "P$id", FloorPosition(x, y), true, 0, RoomAnalysis(metrics(level, 0.9), bands))

    @Test
    fun formatsValuesWithUnits() {
        assertEquals("+1.5 dB", RoomPresentation.format(RoomQuantity.LEVEL, 1.49))
        assertEquals("-3.0 dB", RoomPresentation.format(RoomQuantity.C80, -3.0))
        assertEquals("0.82 s", RoomPresentation.format(RoomQuantity.RT60, 0.8213))
        assertEquals("55 %", RoomPresentation.format(RoomQuantity.D50, 55.2))
        assertEquals("–", RoomPresentation.format(RoomQuantity.EDT, Double.NaN))
    }

    @Test
    fun bandOptionsListOnlyMeasuredBands() {
        val survey = RoomSurvey("R", 0, listOf(point(1, 0.0, 0.0, -10.0)))
        val options = RoomPresentation.bandOptions(survey, RoomQuantity.RT60)
        assertEquals(listOf(BandSelection.Overall, BandSelection.Octave(500), BandSelection.Octave(1000)), options)
    }

    @Test
    fun levelBandOptionsIncludeRoomModes() {
        val withMode = point(1, 0.0, 0.0, -10.0).copy(lowFrequency = DoubleArray(RoomModes.GRID.size) { if (it == 40) 0.0 else -15.0 })
        val survey = RoomSurvey("R", 0, listOf(withMode))
        val tones = RoomPresentation.bandOptions(survey, RoomQuantity.LEVEL).filterIsInstance<BandSelection.Tone>()
        assertEquals(1, tones.size)
        assertEquals(RoomModes.GRID[40], tones.single().frequencyHz, 0.5)
        assertTrue(RoomPresentation.bandOptions(survey, RoomQuantity.C80).none { it is BandSelection.Tone })
    }

    @Test
    fun mapShowsLevelsRelativeToTheAverage() {
        val survey = RoomSurvey("R", 0, listOf(point(1, 0.0, 0.0, -10.0), point(2, 4.0, 0.0, -10.0)))
        val map = RoomPresentation.map(survey, RoomQuantity.LEVEL, BandSelection.Overall, phone = null)
        assertEquals(listOf("+0.0 dB", "+0.0 dB"), map.points.map { it.valueText })
        // Equal values: the colour range is widened to the minimum span around them.
        assertEquals(-3.0, map.range!!.start, 1e-9)
        assertEquals(3.0, map.range!!.endInclusive, 1e-9)
        assertTrue(map.grid != null)
    }

    @Test
    fun mapBoundsIncludeThePhone() {
        val survey = RoomSurvey("R", 0, listOf(point(1, 0.0, 0.0, -10.0)))
        val map = RoomPresentation.map(survey, RoomQuantity.RT60, BandSelection.Overall, phone = FloorPosition(10.0, 0.0))
        assertTrue(map.bounds.maxX >= 11.0)
    }

    @Test
    fun emptySurveyHasNoHeatmap() {
        val map = RoomPresentation.map(RoomSurvey("R", 0), RoomQuantity.LEVEL, BandSelection.Overall, phone = null)
        assertNull(map.grid)
        assertNull(map.range)
        assertTrue(map.points.isEmpty())
    }

    @Test
    fun trackingTextExplainsProblems() {
        assertEquals("Tracking: x 1.2 m, y -3.4 m", RoomPresentation.trackingText(TrackingStatus.Tracking(FloorPosition(1.23, -3.4), 0.0, -1.0)))
        assertEquals("Too dark", RoomPresentation.trackingText(TrackingStatus.Lost("Too dark", null)))
    }

    @Test
    fun planTransformRoundTrips() {
        val t = PlanTransform(FloorBounds(-2.0, -1.0, 2.0, 1.0), Size(400f, 400f))
        // 4 m wide into 400 px: 100 px per metre, centred vertically (200 px tall plan in 400 px).
        assertEquals(100f, t.scale)
        assertEquals(Offset(0f, 100f), t.toCanvas(FloorPosition(-2.0, -1.0)))
        val back = t.toFloor(Offset(250f, 230f))
        assertEquals(0.5, back.x, 1e-6)
        assertEquals(0.3, back.y, 1e-6)
    }

    @Test
    fun heatColorsRunFromDarkToYellow() {
        assertEquals(Color(0xFF440154), ColorScales.TIME.at(0.0))
        assertEquals(Color(0xFFFDE725), ColorScales.TIME.at(1.0))
        assertEquals(ColorScales.TIME.at(1.0), ColorScales.TIME.at(7.0))
        // Levels use the waterfall's scale, everything else viridis.
        assertEquals(ColorScales.LEVEL, RoomQuantity.LEVEL.colorScale())
        assertEquals(ColorScales.TIME, RoomQuantity.RT60.colorScale())
    }

    @Test
    fun roomSweepOverridesOnlyWhatIsSet() {
        val base = SweepSettings(durationSec = 5.0, levelDbfs = -20.0)
        assertEquals(base, RoomSweep().applyTo(base))
        val s = RoomSweep(durationSec = 10.0).applyTo(base)
        assertEquals(10.0, s.durationSec)
        assertEquals(-20.0, s.levelDbfs)
        assertEquals(-6.0, RoomSweep(levelDbfs = -6.0).applyTo(base).levelDbfs)
    }
}
