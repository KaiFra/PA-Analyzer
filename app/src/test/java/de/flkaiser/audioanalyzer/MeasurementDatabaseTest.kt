package de.flkaiser.audioanalyzer

import android.app.Application
import de.flkaiser.audioanalyzer.data.DatabaseFormatException
import de.flkaiser.audioanalyzer.data.MeasurementDatabase
import de.flkaiser.audioanalyzer.data.MeasurementDatabases
import de.flkaiser.audioanalyzer.data.MeasurementRepository
import de.flkaiser.audioanalyzer.data.MissingRecordException
import de.flkaiser.audioanalyzer.data.RoomRepository
import de.flkaiser.audioanalyzer.data.SaveTarget
import de.flkaiser.audioanalyzer.dsp.Attachment
import de.flkaiser.audioanalyzer.dsp.CurveRoleId
import de.flkaiser.audioanalyzer.dsp.FrequencyResponseRecords
import de.flkaiser.audioanalyzer.dsp.MeasurementDocument
import de.flkaiser.audioanalyzer.dsp.MeasurementFile
import de.flkaiser.audioanalyzer.dsp.MeasurementRecord
import de.flkaiser.audioanalyzer.dsp.MeasurementType
import de.flkaiser.audioanalyzer.dsp.Quantity
import de.flkaiser.audioanalyzer.dsp.ResultAxis
import de.flkaiser.audioanalyzer.dsp.ResultCurve
import de.flkaiser.audioanalyzer.dsp.ResultValue
import de.flkaiser.audioanalyzer.dsp.RoomSurveyFile
import de.flkaiser.audioanalyzer.dsp.SetupEntry
import de.flkaiser.audioanalyzer.dsp.WavFile
import de.flkaiser.audioanalyzer.screenshots.DemoMeasurement
import de.flkaiser.audioanalyzer.screenshots.DemoRoom
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MeasurementDatabaseTest {

    private val app: Application = RuntimeEnvironment.getApplication()
    private val dir = File(app.filesDir, "test-databases")

    private fun record(name: String = "Sub/top", recording: ByteArray? = null) = MeasurementRecord(
        type = MeasurementType.ALIGNMENT,
        name = name,
        createdAtMillis = 1_766_000_000_000,
        setup = listOf(SetupEntry("Sweep", "20 Hz-20 kHz, 3 s"), SetupEntry("Sub plays on", "left channel")),
        values = listOf(
            ResultValue("delay", "Delay", 2.345, "ms", decimals = 2),
            ResultValue.text("polarity", "Polarity of the Top", "Invert"),
            ResultValue("missing", "Not measured", Double.NaN, "dB"),
        ),
        curves = listOf(
            ResultCurve("sum_after", "Sum aligned", Quantity.LEVEL, doubleArrayOf(50.0, 100.0, 200.0), doubleArrayOf(90.0, Double.NaN, 88.5), CurveRoleId.AFTER, primary = true),
            ResultCurve("impedance", "Impedance", Quantity.of("impedance", "Impedance", "Ω", ResultAxis.FREQUENCY), doubleArrayOf(1.0), doubleArrayOf(8.0), step = 3),
        ),
        attachments = listOfNotNull(recording?.let { Attachment(Attachment.RECORDING, it) }),
        notes = "FOH, 1.2 m high",
    )

    @Test
    fun storesAndLoadsEverythingOfAMeasurement() {
        val db = MeasurementDatabase.create(File(dir, "a.aadb"), "Venue", "General")
        val objectId = db.objects().single().id
        // Larger than one stored piece (512 kB), to check that recordings are put together again.
        val recording = ByteArray(1_300_000) { (it % 251).toByte() }
        val id = db.insert(record(recording = recording), objectId)
        db.close()

        val again = MeasurementDatabase.open(File(dir, "a.aadb"))
        assertEquals("Venue", again.name)
        val info = again.records().single()
        assertEquals(id, info.id)
        assertEquals(MeasurementType.ALIGNMENT, info.type)
        assertEquals(setOf(Attachment.RECORDING), info.attachments)
        assertEquals("2.35 ms", info.values.first().format(java.util.Locale.ROOT))

        val r = again.load(id)
        assertEquals("Sub/top", r.name)
        assertEquals("FOH, 1.2 m high", r.notes)
        assertEquals(listOf("Sweep", "Sub plays on"), r.setup.map { it.label })
        assertEquals("Invert", r.value("polarity")!!.text)
        assertTrue(r.value("missing")!!.value.isNaN(), "NaN is stored as NULL and read back as NaN")
        val sum = r.curve("sum_after")!!
        assertEquals(Quantity.LEVEL, sum.quantity)
        assertEquals(CurveRoleId.AFTER, sum.role)
        assertTrue(sum.primary)
        assertTrue(sum.y[1].isNaN())
        val impedance = r.curve("impedance")!!
        assertEquals("Ω", impedance.quantity.unit, "quantities of newer versions keep label and unit")
        assertEquals(3, impedance.step)
        assertContentEquals(recording, r.attachment(Attachment.RECORDING))
        assertTrue(again.load(id, attachments = emptyList()).attachments.isEmpty())
        again.close()
    }

    @Test
    fun replaceKeepsObjectNotesAndRecording() {
        val db = MeasurementDatabase.create(File(dir, "b.aadb"), "B", "General")
        val obj = db.objects().single().id
        val id = db.insert(record(recording = byteArrayOf(1, 2, 3)), obj)
        db.replace(id, record(name = "Analysed again"))
        val r = db.load(id)
        assertEquals("Analysed again", r.name)
        assertEquals("FOH, 1.2 m high", r.notes)
        assertContentEquals(byteArrayOf(1, 2, 3), r.attachment(Attachment.RECORDING))
        assertEquals(2, r.curves.size, "curves are replaced, not added")
        db.delete(id)
        assertFailsWith<MissingRecordException> { db.replace(id, record()) }
        db.close()
    }

    @Test
    fun objectsGroupAndDeleteTheirMeasurements() {
        val db = MeasurementDatabase.create(File(dir, "c.aadb"), "C", "General")
        val general = db.objects().single().id
        val top = db.addObject("Top left")
        val a = db.insert(record("A"), general)
        val b = db.insert(record("B"), top)
        db.move(a, top)
        assertEquals(listOf(top, top), db.records().map { it.objectId })
        db.deleteObject(top)
        assertTrue(db.records().isEmpty())
        assertFailsWith<MissingRecordException> { db.load(b) }
        assertEquals(listOf("General"), db.objects().map { it.name })
        db.close()
    }

    @Test
    fun otherFilesAreRejected() {
        val text = File(dir.apply { mkdirs() }, "notes.aadb").apply { writeText("hello ".repeat(100)) }
        assertFailsWith<DatabaseFormatException> { MeasurementDatabase.open(text) }
        // An SQLite file of another app.
        val other = File(dir, "other.db")
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(other, null).use { it.execSQL("CREATE TABLE t (x INTEGER)") }
        assertFailsWith<DatabaseFormatException> { MeasurementDatabase.open(other) }
    }

    @Test
    fun earlierMeasurementsAndRoomsAreTakenOver() = runBlocking<Unit> {
        // Files as versions before databases wrote them.
        val old = File(app.filesDir, "measurements").apply { mkdirs() }
        val doc = MeasurementDocument("Left stack", 1_765_000_000_000, DemoMeasurement.result)
        File(old, "m-1765000000000.csv").writeText(MeasurementFile.write(doc))
        val wav = WavFile.write(FloatArray(4800) { 0.1f }, doc.result.settings.sampleRate)
        File(old, "m-1765000000000.wav").writeBytes(wav)
        File(app.filesDir, "rooms").apply { mkdirs() }.let { File(it, "room-1.csv").writeText(RoomSurveyFile.write(DemoRoom.survey)) }

        val databases = MeasurementDatabases.forTest(app, dir)
        val state = databases.awaitReady()
        val active = assertNotNull(state.active)
        assertEquals(MeasurementDatabases.DEFAULT_NAME, active.name)
        assertEquals(MeasurementDatabases.EARLIER_OBJECT, active.activeObject?.name)
        assertEquals(setOf(MeasurementType.FREQUENCY_RESPONSE, MeasurementType.ROOM_MAP), active.records.map { it.type }.toSet())

        val sweep = active.records.first { it.type == MeasurementType.FREQUENCY_RESPONSE }
        assertEquals("Left stack", sweep.name)
        assertContentEquals(wav, databases.attachment(sweep.id, Attachment.RECORDING))
        val back = FrequencyResponseRecords.document(databases.load(sweep.id))
        assertContentEquals(doc.result.fundamentalDb.map { MeasurementFile.num(it) }, back.result.fundamentalDb.map { MeasurementFile.num(it) })
        // The old files stay as a backup.
        assertTrue(File(old, "m-1765000000000.csv").exists())
    }

    @Test
    fun switchingCreatingAndDeletingDatabases() = runBlocking<Unit> {
        val databases = MeasurementDatabases.forTest(app, dir)
        val first = databases.awaitReady().active!!
        val (id, objectName) = databases.save(record(), SaveTarget(null, "Sub array"))
        assertEquals("Sub array", objectName)
        assertEquals(1, databases.state.value.active!!.records.size)

        databases.create("Tour 2027")
        val second = databases.state.value.active!!
        assertEquals("Tour 2027", second.name)
        assertTrue(second.records.isEmpty())
        assertEquals(2, databases.state.value.all.size)

        databases.switchTo(first.fileName)
        assertEquals(id, databases.state.value.active!!.records.single().id)

        // A shared copy opens as a database of its own.
        val copy = File(app.cacheDir, "copy.aadb")
        databases.exportTo(copy)
        databases.import(copy.inputStream())
        assertEquals(3, databases.state.value.all.size)
        assertEquals("Sub/top", databases.state.value.active!!.records.single().name)

        databases.deleteDatabase(databases.state.value.active!!.fileName)
        assertEquals(2, databases.state.value.all.size)
        assertNotNull(databases.state.value.active)
    }

    @Test
    fun repositoriesWorkOnTheOpenDatabase() = runBlocking<Unit> {
        val databases = MeasurementDatabases.get(app)
        databases.awaitReady()
        val repo = MeasurementRepository(app)
        val samples = FloatArray(2400) { (it % 100) / 100f }
        val result = DemoMeasurement.result
        val entry = repo.save(result, "FOH", 5L, samples)
        assertEquals(listOf("FOH"), repo.list().map { it.name })
        assertEquals(MeasurementDatabases.FIRST_OBJECT, repo.list().single().objectName)
        assertContentEquals(samples, repo.loadRecording(entry.id))
        repo.rename(entry.id, "FOH centre")
        assertEquals("FOH centre", repo.load(entry.id).name)

        val rooms = RoomRepository(app)
        val roomId = rooms.save(DemoRoom.survey, null)
        assertEquals(DemoRoom.survey.points.size, rooms.list().single().points)
        // Deleted on the database page while the room map still has it open: saved as a new one.
        databases.delete(listOf(roomId.toLong()))
        val again = rooms.save(DemoRoom.survey, roomId)
        assertTrue(again != roomId)
        assertNull(databases.state.value.active!!.records.firstOrNull { it.id.toString() == roomId })
    }
}
