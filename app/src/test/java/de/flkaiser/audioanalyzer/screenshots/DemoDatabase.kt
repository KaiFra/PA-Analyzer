package de.flkaiser.audioanalyzer.screenshots

import de.flkaiser.audioanalyzer.data.ActiveDatabase
import de.flkaiser.audioanalyzer.data.DatabaseSummary
import de.flkaiser.audioanalyzer.data.DatabasesState
import de.flkaiser.audioanalyzer.data.DbObject
import de.flkaiser.audioanalyzer.data.RecordInfo
import de.flkaiser.audioanalyzer.dsp.AlignmentRecords
import de.flkaiser.audioanalyzer.dsp.AlignmentResult
import de.flkaiser.audioanalyzer.dsp.AlignSource
import de.flkaiser.audioanalyzer.dsp.CurveRoleId
import de.flkaiser.audioanalyzer.dsp.FrequencyResponseRecords
import de.flkaiser.audioanalyzer.dsp.MeasurementDocument
import de.flkaiser.audioanalyzer.dsp.MeasurementRecord
import de.flkaiser.audioanalyzer.dsp.MeasurementResult
import de.flkaiser.audioanalyzer.dsp.MeasurementType
import de.flkaiser.audioanalyzer.dsp.Quantity
import de.flkaiser.audioanalyzer.dsp.RecordComparison
import de.flkaiser.audioanalyzer.dsp.ResultCurve
import de.flkaiser.audioanalyzer.dsp.ResultValue
import de.flkaiser.audioanalyzer.dsp.RoomRecords
import de.flkaiser.audioanalyzer.dsp.SetupEntry
import de.flkaiser.audioanalyzer.ui.ComparisonState
import de.flkaiser.audioanalyzer.ui.DatabaseUiState
import de.flkaiser.audioanalyzer.ui.OpenRecord
import kotlin.math.ln

/** A database of a venue with measurements of several tools, for the screenshots of the database pages. */
object DemoDatabase {
    private const val T = 1_792_152_000_000L
    private const val MINUTE = 60_000L

    private fun shifted(r: MeasurementResult, db: (Double) -> Double) = MeasurementResult(
        r.settings, r.frequencies, DoubleArray(r.frequencies.size) { r.fundamentalDb[it] + db(r.frequencies[it]) },
        DoubleArray(r.thdDb.size) { r.thdDb[it] - 4.0 }, r.harmonics, r.rubBuzz, r.delayMs, r.inputPeakDbfs, r.irSnrDb, emptyList(), r.calibration,
    )

    val left: MeasurementRecord by lazy {
        FrequencyResponseRecords.from(MeasurementDocument("Top left, FOH", T, DemoMeasurement.result))
    }

    /** The right top: 2 dB quieter and with less of the presence bump. */
    val right: MeasurementRecord by lazy {
        val r = shifted(DemoMeasurement.result) { f -> -2.0 - 2.5 * kotlin.math.exp(-ln(f / 2_500.0).let { it * it } / 0.3) }
        FrequencyResponseRecords.from(MeasurementDocument("Top right, FOH", T + 6 * MINUTE, r))
    }

    /** The speakers measured with music: around 0 dB, a little smoother. */
    val transfer: MeasurementRecord by lazy {
        val f = DemoMeasurement.result.frequencies
        val y = DemoMeasurement.result.fundamentalDb
        val mid = f.indices.filter { f[it] in 200.0..2_000.0 }.map { y[it] }.average()
        MeasurementRecord(
            MeasurementType.TRANSFER_FUNCTION, "Show, song 3", T + 95 * MINUTE,
            setup = listOf(SetupEntry("FFT size", "16384 points"), SetupEntry("Smoothing", "1/6 octave")),
            values = listOf(ResultValue("delay", "Delay", 24.31, "ms", decimals = 2), ResultValue("blocks", "Blocks averaged", 412.0, decimals = 0)),
            curves = listOf(
                ResultCurve("magnitude", "Magnitude", Quantity.LEVEL, f, DoubleArray(f.size) { y[it] - mid + 1.5 * kotlin.math.sin(it / 9.0) }, CurveRoleId.MEASURED, primary = true),
                ResultCurve("phase", "Phase", Quantity.PHASE, f, DoubleArray(f.size) { (-40.0 * ln(f[it] / 1000.0)).coerceIn(-170.0, 170.0) }, CurveRoleId.PHASE, primary = true),
            ),
        )
    }

    val alignment: MeasurementRecord by lazy {
        val f = DemoMeasurement.result.frequencies
        val sub = DoubleArray(f.size) { 92.0 - 24.0 * kotlin.math.max(0.0, ln(f[it] / 90.0) / ln(2.0)) }
        val top = DoubleArray(f.size) { 92.0 - 24.0 * kotlin.math.max(0.0, ln(90.0 / f[it]) / ln(2.0)) }
        val result = AlignmentResult(
            crossoverHz = 90.0, crossoverDetected = true, arrivalDifferenceMs = -3.1, delayMs = 3.1, delaySource = AlignSource.SECOND,
            invertSecond = false, summationBefore = 0.62, summationAfter = 0.97, crossoverGainBeforeDb = 2.1, crossoverGainAfterDb = 5.8,
            frequencies = f, firstDb = sub, secondDb = top,
            sumBeforeDb = DoubleArray(f.size) { maxOf(sub[it], top[it]) + 1.0 }, sumAfterDb = DoubleArray(f.size) { maxOf(sub[it], top[it]) + 3.0 },
            firstPeakSign = 1, secondPeakSign = 1, warnings = emptyList(),
        )
        AlignmentRecords.from(result, "Sub array to tops", T + 20 * MINUTE, listOf(SetupEntry("Sub plays on", "left channel")))
    }

    val room: MeasurementRecord by lazy { RoomRecords.from(DemoRoom.survey).copy(name = "Hall, empty") }

    private val objects = listOf(
        DbObject(1, "Tops", "", T),
        DbObject(2, "Subs", "", T + 1),
        DbObject(3, "Hall", "Stage left, 12 points", T + 2),
    )

    private fun info(id: Long, objectId: Long, r: MeasurementRecord) =
        RecordInfo(id, objectId, r.type, r.name, r.createdAtMillis, r.notes, r.values, emptySet())

    val active: ActiveDatabase by lazy {
        ActiveDatabase(
            fileName = "db-1.aadb",
            name = "Stadthalle, 21 Dec",
            objects = objects,
            records = listOf(info(5, 3, transfer), info(4, 3, room), info(3, 2, alignment), info(2, 1, right), info(1, 1, left)),
            activeObjectId = 1,
        )
    }

    private val databases by lazy {
        DatabasesState(active, listOf(DatabaseSummary("db-1.aadb", active.name, 5, T), DatabaseSummary("db-0.aadb", "My measurements", 23, T - 86_400_000L)))
    }

    fun list(): DatabaseUiState = DatabaseUiState(databases = databases, selection = listOf(1, 2, 5))

    fun record(): DatabaseUiState = DatabaseUiState(databases = databases, record = OpenRecord(1, left), recordQuantity = Quantity.LEVEL, recordHidden = setOf("thd_level"))

    fun comparison(): DatabaseUiState {
        val records = listOf(left, right, transfer)
        return DatabaseUiState(
            databases = databases,
            comparison = ComparisonState(listOf(1, 2, 5), records, Quantity.LEVEL, RecordComparison.defaultCurves(records, Quantity.LEVEL), alignLevels = true),
        )
    }
}
