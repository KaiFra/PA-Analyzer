package de.flkaiser.paanalyzer.dsp

import org.junit.Test
import java.util.Locale
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MeasurementRecordTest {

    private val settings = SweepSettings(durationSec = 3.0, maxHarmonic = 3, levelDbfs = -12.0, averages = 2)

    private fun result(level: Double = 0.0, calibration: String? = "MyMic.txt") = MeasurementResult(
        settings = settings,
        frequencies = doubleArrayOf(100.0, 500.0, 1_000.0, 10_000.0),
        fundamentalDb = doubleArrayOf(80.0 + level, 85.0 + level, 86.0 + level, 82.0 + level),
        thdDb = doubleArrayOf(-30.0, -40.0, -46.0206, Double.NaN),
        harmonics = listOf(HarmonicCurve(2, doubleArrayOf(-32.0, -42.0, -48.0, Double.NaN)), HarmonicCurve(3, doubleArrayOf(-35.0, -45.0, -52.0, Double.NaN))),
        rubBuzz = RubBuzzResult(doubleArrayOf(100.0, 200.0), doubleArrayOf(-80.0, -50.0), doubleArrayOf(-70.0, -35.0), doubleArrayOf(11.0, 20.0), doubleArrayOf(-85.0, Double.NaN)),
        delayMs = 12.5,
        inputPeakDbfs = -9.0,
        irSnrDb = 70.0,
        warnings = listOf("Low signal-to-noise ratio"),
        calibration = calibration,
    )

    private val doc = MeasurementDocument("Top left", 1_760_000_000_000, result())

    @Test
    fun frequencyResponseRecordKeepsEverythingToOpenItAgain() {
        val wav = WavFile.write(FloatArray(100) { it / 100f }, 48_000)
        val record = FrequencyResponseRecords.from(doc, wav)
        assertEquals(MeasurementType.FREQUENCY_RESPONSE, record.type)
        assertEquals("Top left", record.name)
        assertContentEquals(wav, record.attachment(Attachment.RECORDING))

        val back = FrequencyResponseRecords.document(record.copy(name = "Renamed"))
        assertEquals("Renamed", back.name, "the record's name wins over the one in the data file")
        assertEquals(doc.createdAtMillis, back.createdAtMillis)
        assertEquals(settings, back.result.settings)
        assertContentEquals(doc.result.fundamentalDb, back.result.fundamentalDb)
        assertEquals("MyMic.txt", back.result.calibration)
    }

    @Test
    fun frequencyResponseCurvesAndValues() {
        val record = FrequencyResponseRecords.from(doc)
        val fundamental = assertNotNull(record.curve("fundamental"))
        assertEquals(Quantity.LEVEL, fundamental.quantity)
        assertTrue(fundamental.primary)
        assertContentEquals(doc.result.fundamentalDb, fundamental.y)
        // THD is kept relative (to compare across levels) and at its absolute level (as on the results page).
        assertContentEquals(doc.result.thdDb, record.curve("thd")!!.y)
        assertEquals(86.0 - 46.0206, record.curve("thd_level")!!.y[2], 1e-9)
        assertEquals(Quantity.DISTORTION, record.curve("h2")!!.quantity)
        assertEquals(Quantity.RUB_BUZZ, record.curve("rb_rms")!!.quantity)
        assertEquals(12.5, record.value("delay")!!.value)
        assertEquals("Low signal-to-noise ratio", record.value("warning1")!!.text)
        assertEquals("MyMic.txt", record.setup.first { it.label == "Microphone calibration" }.value)
        assertNull(record.attachment(Attachment.RECORDING))
    }

    @Test
    fun roomRecordAveragesThePointsPerBand() {
        fun point(id: Int, rt: Double, level: Double) = RoomPoint(
            id = id, label = "P$id", position = FloorPosition(id.toDouble(), 0.0), tracked = true, createdAtMillis = 1L,
            analysis = RoomAnalysis(
                broadband = RoomMetrics(level, rt, rt, rt, 2.0, 4.0, 0.5, 50.0),
                bands = mapOf(
                    500 to RoomMetrics(level, rt, rt, rt, 2.0, 4.0, 0.5, 50.0),
                    1000 to RoomMetrics(level, rt, rt, rt, 2.0, 4.0, 0.5, 50.0),
                ),
            ),
            lowFrequency = DoubleArray(RoomModes.GRID.size) { -20.0 },
        )
        val survey = RoomSurvey("Hall", 5L, listOf(point(1, 1.0, -10.0), point(2, 2.0, -16.0)))
        val record = RoomRecords.from(survey)
        val rt60 = record.curve("rt60")!!
        assertContentEquals(doubleArrayOf(500.0, 1000.0), rt60.x)
        assertEquals(1.5, rt60.y[0], 1e-9)
        assertEquals(1.5, record.value("rt60_mid")!!.value, 1e-9)
        assertEquals(6.0, record.value("level_spread")!!.value, 1e-9)
        assertEquals(2.0, record.value("points")!!.value)
        assertEquals(Quantity.LEVEL, record.curve("low_frequency")!!.quantity)
        val back = RoomRecords.survey(record.copy(name = "Hall 2"))
        assertEquals("Hall 2", back.name)
        assertEquals(2, back.points.size)
    }

    @Test
    fun maxLevelCurvesRunOverTheDriveLevel() {
        val steps = listOf(-30.0, -27.0, -24.0).mapIndexed { i, l ->
            LevelStep(l, -5.0 - i * 0.5, i * 0.5, 0.0, i * 0.5, i * 1.0, 1.0 + i, 2.0 + i, 1000.0, -20.0 + i, false)
        }
        val result = MaxLevelResult(steps, maxCleanDbfs = -27.0, compressionStartDbfs = -24.0, distortionStartDbfs = null, limitedBy = "Compression")
        val record = MaxLevelRecords.from(result, MaxLevelSettings(), "Max", 1L, 48_000)
        val compression = record.curve("compression")!!
        assertEquals(ResultAxis.DRIVE_LEVEL, compression.quantity.axis)
        assertContentEquals(doubleArrayOf(-30.0, -27.0, -24.0), compression.x)
        assertEquals(-24.0 - 6.0, record.curve("output")!!.y[2], 1e-9)
        assertEquals("Compression", record.value("limited_by")!!.text)
        assertTrue(record.value("distortion_start")!!.value.isNaN())
    }

    @Test
    fun valuesFormatWithTheirUnit() {
        assertEquals("2.35 ms", ResultValue("d", "Delay", 2.345, "ms", decimals = 2).format(Locale.ROOT))
        assertEquals("-", ResultValue("d", "Delay", Double.NaN, "ms").format(Locale.ROOT))
        assertEquals("Invert", ResultValue.text("p", "Polarity", "Invert").format(Locale.ROOT))
        assertEquals("3", ResultValue("n", "Points", 3.0, decimals = 0).format(Locale.ROOT))
    }

    @Test
    fun curveDataKeepsNaNAndExtremes() {
        val values = doubleArrayOf(0.0, -1.5, Double.NaN, 1e-300, 123456.789, Double.NEGATIVE_INFINITY)
        val back = CurveData.decode(CurveData.encode(values))
        assertEquals(values.size, back.size)
        for (i in values.indices) assertEquals(values[i].toBits(), back[i].toBits())
    }

    @Test
    fun unknownTypesAndQuantitiesSurvive() {
        val type = MeasurementType.of("future_tool")
        assertEquals("future_tool", type.id)
        assertEquals("Future tool", type.label)
        val q = Quantity.of("impedance", "Impedance", "Ω")
        assertEquals("Ω", q.unit)
        assertEquals(Quantity.LEVEL, Quantity.of("level"))
    }

    @Test
    fun comparisonOffersTheSharedQuantitiesFirst() {
        val sweep = FrequencyResponseRecords.from(doc)
        val louder = FrequencyResponseRecords.from(MeasurementDocument("Louder", 2L, result(level = 6.0)))
        val transfer = MeasurementRecord(
            MeasurementType.TRANSFER_FUNCTION, "TF", 3L,
            curves = listOf(
                ResultCurve("magnitude", "Magnitude", Quantity.LEVEL, doubleArrayOf(100.0, 1000.0), doubleArrayOf(-3.0, 0.0), CurveRoleId.MEASURED, primary = true),
                ResultCurve("phase", "Phase", Quantity.PHASE, doubleArrayOf(100.0, 1000.0), doubleArrayOf(10.0, 0.0), CurveRoleId.PHASE, primary = true),
            ),
        )
        val records = listOf(sweep, louder, transfer)
        assertEquals(Quantity.LEVEL, RecordComparison.quantities(records).first())
        assertEquals(
            setOf("0:fundamental", "1:fundamental", "2:magnitude"),
            RecordComparison.defaultCurves(records, Quantity.LEVEL),
        )
        assertEquals(setOf("0:thd", "1:thd"), RecordComparison.defaultCurves(records, Quantity.DISTORTION))

        val offsets = RecordComparison.levelOffsets(records)
        assertEquals(0.0, offsets[0], 1e-9)
        assertEquals(-6.0, offsets[1], 1e-9)
        // The transfer function's mid level (200 Hz-2 kHz: only the 1 kHz point, 0 dB) goes to the sweep's (85.5 dB median).
        assertEquals(PositionAverage.midLevel(sweep.curve("fundamental")!!.x, sweep.curve("fundamental")!!.y), offsets[2], 1e-9)
    }

    @Test
    fun comparisonTableMatchesValuesAndMarksDifferences() {
        val a = FrequencyResponseRecords.from(doc)
        val b = FrequencyResponseRecords.from(MeasurementDocument("B", 2L, result(calibration = null)))
        val rows = RecordComparison.valueRows(listOf(a, b))
        val delay = rows.first { it.label == "Delay" }
        assertEquals(listOf("12.5 ms", "12.5 ms"), delay.cells.map { it?.replace(',', '.') })
        assertFalse(delay.differs)
        val setup = RecordComparison.setupRows(listOf(a, b))
        val calibration = setup.first { it.label == "Microphone calibration" }
        assertEquals(listOf("MyMic.txt", "none"), calibration.cells)
        assertTrue(calibration.differs)
    }

    @Test
    fun csvExportHasOneTablePerCurve() {
        val csv = RecordCsv.write(FrequencyResponseRecords.from(doc)).lines()
        assertEquals("# type=frequency_response", csv[1])
        val h = csv.indexOf("frequency_hz,fundamental_db")
        assertTrue(h > 0)
        assertEquals("100,80", csv[h + 1])
        assertTrue("frequency_hz,thd_db" in csv)
    }
}
