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

    /** Overwrites the second half of [file]'s pages, as a failing memory card would. */
    private fun damage(file: File) = java.io.RandomAccessFile(file, "rw").use { f ->
        val from = f.length() / 2 / 4096 * 4096
        f.seek(from)
        f.write(ByteArray((f.length() - from).toInt()) { 0x5a })
    }

    @Test
    fun aDamagedFileIsNotOpenedAndSavingGoesOn() = runBlocking<Unit> {
        val databases = MeasurementDatabases.forTest(app, dir)
        val first = databases.awaitReady().active!!
        databases.save(record(recording = ByteArray(200_000)))
        val copy = File(app.cacheDir, "damaged.aadb")
        databases.exportTo(copy)
        damage(copy)
        val message = assertFailsWith<DatabaseFormatException> { databases.import(copy.inputStream()) }.message
        assertEquals("The file is damaged.", message)
        assertEquals(first.fileName, databases.state.value.active!!.fileName)
        databases.save(record("Afterwards"))
        assertEquals(setOf("Sub/top", "Afterwards"), databases.state.value.active!!.records.map { it.name }.toSet())
        assertEquals(1, databases.state.value.all.size)
        assertTrue(databases.state.value.unreadable.isEmpty(), "the copy is removed again")
        assertEquals(1, dir.listFiles()!!.count { it.name.endsWith(".aadb") || it.name.endsWith(".tmp") })
    }

    @Test
    fun aDamagedDatabaseIsKeptAndListed() = runBlocking<Unit> {
        val databases = MeasurementDatabases.forTest(app, dir)
        val first = File(dir, databases.awaitReady().active!!.fileName)
        repeat(20) { databases.save(record("M$it")) }
        databases.create("Second")
        val second = File(dir, databases.state.value.active!!.fileName)
        damage(first)
        val bytes = first.readBytes()

        // Switching to it fails; the open one stays open.
        assertFailsWith<Exception> { databases.switchTo(first.name) }
        databases.save(record("Afterwards"))
        assertEquals("Second", databases.state.value.active!!.name)
        assertEquals(listOf(first.name), databases.state.value.unreadable.map { it.fileName })
        assertEquals(listOf("Second"), databases.state.value.all.map { it.name })
        assertContentEquals(bytes, first.readBytes(), "nothing was changed or deleted")

        // It was the open one at the last start: the app starts with another one.
        app.getSharedPreferences("databases", android.content.Context.MODE_PRIVATE).edit().putString("active", first.name).commit()
        val restarted = MeasurementDatabases.forTest(app, dir)
        assertEquals(second.name, restarted.awaitReady().active!!.fileName)
        assertEquals("The file is damaged.", restarted.state.value.unreadable.single().reason)
        val shared = File(app.cacheDir, "shared.aadb")
        restarted.exportUnreadable(first.name, shared)
        assertContentEquals(bytes, shared.readBytes())

        restarted.deleteDatabase(first.name)
        assertTrue(restarted.state.value.unreadable.isEmpty())
        assertEquals("Second", restarted.state.value.active!!.name)
    }

    @Test
    fun aDatabaseOfANewerVersionIsListed() = runBlocking<Unit> {
        val newer = File(dir, "db-1.aadb")
        MeasurementDatabase.create(newer, "Newer", "General").close()
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(newer, null).use { it.version = MeasurementDatabase.SCHEMA_VERSION + 1 }
        val state = MeasurementDatabases.forTest(app, dir).awaitReady()
        assertEquals(MeasurementDatabases.DEFAULT_NAME, state.active!!.name)
        assertEquals("The database was written by a newer version of the app.", state.unreadable.single().reason)
    }

    /** Overwrites the page a table or index starts with: the rest of the file stays readable. */
    private fun damage(file: File, table: String) {
        val db = android.database.sqlite.SQLiteDatabase.openDatabase(file.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
        val page = db.use { it.rawQuery("SELECT rootpage FROM sqlite_master WHERE name = ?", arrayOf(table)).use { c -> c.moveToFirst(); c.getLong(0) } }
        java.io.RandomAccessFile(file, "rw").use { f ->
            f.seek((page - 1) * 4096)
            f.write(ByteArray(4096) { 0x5a })
        }
    }

    @Test
    fun whatCanNotBeOpenedIsNotOfferedForSwitching() = runBlocking<Unit> {
        val databases = MeasurementDatabases.forTest(app, dir)
        val first = File(dir, databases.awaitReady().active!!.fileName)
        databases.save(record())
        databases.create("Second")
        assertEquals(2, databases.state.value.all.size)
        damage(first, "objects")
        assertFailsWith<DatabaseFormatException> { databases.switchTo(first.name) }
        assertEquals(listOf("Second"), databases.state.value.all.map { it.name })
        assertEquals(listOf(first.name), databases.state.value.unreadable.map { it.fileName })
    }

    @Test
    fun savingIntoADamagedDatabaseSaysWhatToDo() = runBlocking<Unit> {
        val databases = MeasurementDatabases.forTest(app, dir)
        val file = File(dir, databases.awaitReady().active!!.fileName)
        databases.save(record("Before", ByteArray(5_000)))
        damage(file, "attachments")
        val restarted = MeasurementDatabases.forTest(app, dir)
        assertEquals(listOf("Before"), restarted.awaitReady().active!!.records.map { it.name })
        val message = assertFailsWith<DatabaseFormatException> { restarted.save(record("After", ByteArray(5_000))) }.message!!
        assertTrue("go on in another database" in message, message)
        restarted.create("New")
        restarted.save(record("After", ByteArray(5_000)))
    }

    @Test
    fun withoutAnyDatabaseTheAppStartsAndSaysWhy() = runBlocking<Unit> {
        val damaged = File(dir.apply { mkdirs() }, "db-1.aadb").apply { writeText("x".repeat(500)) }
        try {
            // No new file can be created here, as with a full storage.
            assertTrue(dir.setWritable(false))
            val databases = MeasurementDatabases.forTest(app, dir)
            val state = databases.awaitReady()
            assertNull(state.active)
            assertNotNull(state.problem)
            assertEquals(listOf(damaged.name), state.unreadable.map { it.fileName })
            assertFailsWith<Exception> { databases.save(record()) }
            dir.setWritable(true)
            databases.retry()
            assertEquals(MeasurementDatabases.DEFAULT_NAME, databases.state.value.active!!.name)
            assertNull(databases.state.value.problem)
            assertEquals(listOf(damaged.name), databases.state.value.unreadable.map { it.fileName })
        } finally {
            dir.setWritable(true)
        }
    }

    @Test
    fun onlyADamagedFileIsCalledDamaged() {
        fun reason(e: Exception) = MeasurementDatabase.explain(e).message
        assertEquals("The file is damaged.", reason(android.database.sqlite.SQLiteDatabaseCorruptException("malformed")))
        val full = android.database.sqlite.SQLiteException("Failed to change locale", android.database.sqlite.SQLiteFullException("disk is full"))
        assertEquals("The phone's storage is full.", reason(full))
        assertEquals("The file could not be read (locked).", reason(android.database.sqlite.SQLiteDatabaseLockedException("locked")))
    }

    @Test
    fun anAnalysisIsNotWrittenIntoAnotherDatabase() = runBlocking<Unit> {
        val databases = MeasurementDatabases.forTest(app, dir)
        val first = databases.awaitReady().active!!.fileName
        val id = databases.save(record("First"))
        databases.create("Second")
        assertEquals(id, databases.save(record("Second")), "ids start anew in every database")
        assertFailsWith<MissingRecordException> { databases.replace(id, record("First again"), first) }
        assertEquals(listOf("Second"), databases.state.value.active!!.records.map { it.name })
    }

    /** Android 9 switches a second file for the latest changes on by itself; switching it off again would change every file. */
    @Test
    @Config(sdk = [28])
    fun openingADatabaseDoesNotChangeItsFile() = runBlocking<Unit> {
        val databases = MeasurementDatabases.forTest(app, dir)
        val first = File(dir, databases.awaitReady().active!!.fileName)
        databases.create("Second")
        assertTrue(first.setLastModified(1_700_000_000_000))
        databases.save(record())
        assertEquals(1_700_000_000_000, databases.state.value.all.first { it.fileName == first.name }.modifiedMillis)
    }

    /** Android 9 keeps the latest changes in a second file by itself. */
    @Test
    @Config(sdk = [28])
    fun aSharedFileIsComplete() = runBlocking<Unit> {
        val databases = MeasurementDatabases.forTest(app, dir)
        databases.awaitReady()
        repeat(3) { databases.save(record("M$it", ByteArray(5_000))) }
        val copy = File(app.cacheDir, "copy.aadb")
        databases.exportTo(copy)
        MeasurementDatabase.open(copy, check = true).use { db -> assertEquals(setOf("M0", "M1", "M2"), db.records().map { it.name }.toSet()) }
        assertEquals(emptyList(), dir.listFiles()!!.map { it.name }.filterNot { it.endsWith(".aadb") || it.endsWith("-journal") })
    }
}
