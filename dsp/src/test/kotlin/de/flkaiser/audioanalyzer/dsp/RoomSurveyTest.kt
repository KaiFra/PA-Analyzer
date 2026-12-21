package de.flkaiser.audioanalyzer.dsp

import org.junit.Test
import kotlin.math.log10
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoomSurveyTest {

    private fun metrics(level: Double, rt: Double) = RoomMetrics(level, rt * 0.9, rt, rt * 1.02, 1.5, 3.0, 0.55, 52.0)

    private fun point(id: Int, x: Double, y: Double, level: Double, rt: Double = 1.0, label: String = "P$id") = RoomPoint(
        id = id,
        label = label,
        position = FloorPosition(x, y),
        tracked = id % 2 == 1,
        createdAtMillis = 1_700_000_000_000 + id,
        analysis = RoomAnalysis(
            broadband = metrics(level, rt),
            bands = mapOf(500 to metrics(level - 1, rt * 1.1), 1000 to metrics(level + 1, rt * 0.9), 4000 to metrics(level - 3, rt * 0.7)),
        ),
        irSnrDb = 61.5,
        lowFrequency = DoubleArray(RoomModes.GRID.size) { -20.0 + id + it * 0.01 },
    )

    @Test
    fun fileRoundTrip() {
        val survey = RoomSurvey("Hall, \"main\" floor", 1_700_000_000_000, listOf(point(1, 0.0, 0.0, -10.0), point(2, 3.25, -1.5, -14.0, label = "Back, left")), FloorPosition(1.0, -4.0))
        val text = RoomSurveyFile.write(survey)
        val read = RoomSurveyFile.read(text)
        assertEquals(survey.name, read.name)
        assertEquals(survey.createdAtMillis, read.createdAtMillis)
        assertEquals(survey.speaker, read.speaker)
        assertEquals(2, read.points.size)
        for ((a, b) in survey.points.zip(read.points)) {
            assertEquals(a.id, b.id)
            assertEquals(a.label, b.label)
            assertEquals(a.position, b.position)
            assertEquals(a.tracked, b.tracked)
            assertEquals(a.createdAtMillis, b.createdAtMillis)
            assertEquals(a.irSnrDb, b.irSnrDb, 1e-6)
            assertEquals(a.analysis.bands.keys, b.analysis.bands.keys)
            assertEquals(a.analysis.broadband.t20, b.analysis.broadband.t20, 1e-5)
            assertEquals(a.analysis.bands.getValue(4000).levelDb, b.analysis.bands.getValue(4000).levelDb, 1e-5)
            assertEquals(a.analysis.bands.getValue(500).d50, b.analysis.bands.getValue(500).d50, 1e-5)
            assertEquals(a.lowFrequency.size, b.lowFrequency.size)
            for (i in a.lowFrequency.indices) assertEquals(a.lowFrequency[i], b.lowFrequency[i], 1e-4)
        }
    }

    @Test
    fun missingValuesSurviveAsNaN() {
        val p = point(1, 0.0, 0.0, -10.0).let { it.copy(analysis = RoomAnalysis(RoomMetrics.EMPTY.copy(levelDb = -3.0), emptyMap()), lowFrequency = DoubleArray(0)) }
        val read = RoomSurveyFile.read(RoomSurveyFile.write(RoomSurvey("Empty", 0, listOf(p))))
        val m = read.points.single().analysis.broadband
        assertEquals(-3.0, m.levelDb, 1e-9)
        assertTrue(m.t30.isNaN() && m.c80.isNaN())
        assertNull(read.speaker)
        assertEquals(0, read.points.single().lowFrequency.size)
    }

    @Test
    fun rejectsOtherFiles() {
        assertFailsWith<MeasurementFileException> { RoomSurveyFile.read("# Audio Analyzer measurement\n# format=1\n") }
        assertFailsWith<MeasurementFileException> { RoomSurveyFile.read("# Audio Analyzer room survey\n# format=99\n") }
    }

    @Test
    fun csvSplitHonoursQuotes() {
        assertEquals(listOf("a", "b, c", "d \"e\"", ""), RoomSurveyFile.split("a,\"b, c\",\"d \"\"e\"\"\","))
    }

    @Test
    fun levelsAreShownRelativeToTheAverage() {
        val points = listOf(point(1, 0.0, 0.0, 0.0), point(2, 1.0, 0.0, 0.0), point(3, 2.0, 0.0, -100.0))
        val values = RoomQuantity.LEVEL.values(points, BandSelection.Overall)
        // Power average of 1, 1 and ~0 is 2/3: -1.76 dB.
        assertEquals(-10 * log10(2.0 / 3.0), values[0], 1e-6)
        assertEquals(values[0], values[1], 1e-9)
    }

    @Test
    fun overallTimesAreTheMidBandMean() {
        val p = point(1, 0.0, 0.0, -10.0, rt = 1.0)
        // T30 is 1.02 · rt: 500 Hz 1.1·1.02, 1 kHz 0.9·1.02.
        assertEquals(1.02, RoomQuantity.RT60.at(p, BandSelection.Overall), 1e-9)
        assertEquals(0.7 * 1.02, RoomQuantity.RT60.at(p, BandSelection.Octave(4000)), 1e-9)
        assertTrue(RoomQuantity.RT60.at(p, BandSelection.Octave(125)).isNaN())
        assertEquals(55.0, RoomQuantity.D50.at(p, BandSelection.Overall), 1e-9)
    }

    @Test
    fun toneSelectionUsesTheLowFrequencyResponse() {
        val p = point(2, 0.0, 0.0, -10.0)
        val tone = BandSelection.Tone(RoomModes.GRID[10])
        assertEquals(-20.0 + 2 + 0.1, RoomQuantity.LEVEL.at(p, tone), 1e-9)
        assertEquals(125, BandSelection.Tone(110.0).octave)
        assertEquals(63, BandSelection.Tone(45.0).octave)
        assertEquals("43 Hz", BandSelection.Tone(43.2).label)
        assertEquals("2 kHz", BandSelection.Octave(2000).label)
    }

    @Test
    fun editingPoints() {
        var s = RoomSurvey("Room", 0)
        assertEquals(1, s.nextId)
        s = s.withPoint(point(1, 0.0, 0.0, 0.0)).withPoint(point(4, 1.0, 1.0, 0.0))
        assertEquals(5, s.nextId)
        s = s.movePoint(1, FloorPosition(2.0, 2.0))
        assertEquals(FloorPosition(2.0, 2.0), s.points.first().position)
        assertEquals(false, s.points.first().tracked, "a moved point counts as placed by hand")
        s = s.withoutPoint(4)
        assertEquals(listOf(1), s.points.map { it.id })
    }

    @Test
    fun modesOfTheSurveyComeFromTheAveragedResponse() {
        fun withPeak(id: Int, peakIndex: Int) = point(id, 0.0, 0.0, 0.0).copy(
            lowFrequency = DoubleArray(RoomModes.GRID.size) { if (it == peakIndex) 0.0 else -12.0 },
        )
        val survey = RoomSurvey("Room", 0, listOf(withPeak(1, 30), withPeak(2, 30), withPeak(3, 60)))
        val modes = survey.modes()
        assertEquals(RoomModes.GRID[30], modes.first().frequencyHz, 0.5)
    }

    @Test
    fun roomSettingsLeaveTimeForTheDecay() {
        val s = RoomMeasurement.settings(SweepSettings(postSilenceSec = 1.5))
        assertEquals(3.0, s.postSilenceSec)
        assertEquals(5.0, RoomMeasurement.settings(SweepSettings(postSilenceSec = 5.0)).postSilenceSec)
        assertTrue(s.validate().isEmpty())
    }

    @Test
    fun pointFromASimulatedMeasurement() {
        val room = SimulatedRoom.impulseResponse(rt60 = 0.6, lengthSec = 1.2, reverbDb = 3.0)
        val settings = RoomMeasurement.settings(SweepSettings(durationSec = 2.0, levelDbfs = -12.0))
        val recording = SimulatedSystem.record(settings, noiseDbfs = -95.0, system = SimulatedRoom.convolving(room))
        val prepared = MeasurementAnalyzer(settings).prepare(recording)
        val p = RoomMeasurement.point(prepared, 3, "Front", FloorPosition(1.0, 2.0), tracked = true, createdAtMillis = 5)
        assertEquals(0.6, p.analysis.mid { it.t20 }, 0.06)
        assertEquals(RoomModes.GRID.size, p.lowFrequency.size)
        assertTrue(p.irSnrDb > 40, "SNR ${p.irSnrDb}")
        assertTrue(p.analysis.broadband.levelDb in -20.0..5.0, "level ${p.analysis.broadband.levelDb}")
    }

    @Test
    fun calibrationCorrectsTheBandLevels() {
        val room = SimulatedRoom.impulseResponse(rt60 = 0.4, lengthSec = 0.8)
        val settings = RoomMeasurement.settings(SweepSettings(durationSec = 2.0, levelDbfs = -12.0))
        val prepared = MeasurementAnalyzer(settings).prepare(SimulatedSystem.record(settings, system = SimulatedRoom.convolving(room)))
        val calibration = MicCalibration("+3 dB mic", doubleArrayOf(20.0, 20_000.0), doubleArrayOf(3.0, 3.0))
        val plain = RoomMeasurement.point(prepared, 1, "A", FloorPosition(0.0, 0.0), false, 0)
        val corrected = RoomMeasurement.point(prepared, 1, "A", FloorPosition(0.0, 0.0), false, 0, calibration)
        assertEquals(plain.analysis.bands.getValue(1000).levelDb - 3.0, corrected.analysis.bands.getValue(1000).levelDb, 1e-6)
        assertEquals(plain.analysis.broadband.levelDb - 3.0, corrected.analysis.broadband.levelDb, 1e-6)
        assertEquals(plain.lowFrequency[40] - 3.0, corrected.lowFrequency[40], 1e-6)
    }
}
