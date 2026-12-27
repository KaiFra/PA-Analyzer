package de.flkaiser.audioanalyzer

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import de.flkaiser.audioanalyzer.data.CalibrationStore
import de.flkaiser.audioanalyzer.data.MeasurementDatabases
import de.flkaiser.audioanalyzer.data.MeasurementRepository
import de.flkaiser.audioanalyzer.dsp.MeasurementDocument
import de.flkaiser.audioanalyzer.dsp.MeasurementFile
import de.flkaiser.audioanalyzer.dsp.MeasurementResult
import de.flkaiser.audioanalyzer.dsp.MicCalibration
import de.flkaiser.audioanalyzer.dsp.Smoothing
import de.flkaiser.audioanalyzer.dsp.WavFile
import de.flkaiser.audioanalyzer.screenshots.DemoMeasurement
import de.flkaiser.audioanalyzer.ui.CalibrationChoices
import de.flkaiser.audioanalyzer.ui.MeasurementViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File

/** Saved measurements: importing files and analysing recordings again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MeasurementViewModelTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val looper = shadowOf(Looper.getMainLooper())
    private val dir = File(app.cacheDir, "shared").apply { mkdirs() }
    private val repository = MeasurementRepository(app)

    private val umik = MicCalibration("UMIK.txt", doubleArrayOf(20.0, 1_000.0, 20_000.0), doubleArrayOf(-6.0, 0.0, 3.0))
    private val other = MicCalibration("Other.txt", doubleArrayOf(20.0, 1_000.0, 20_000.0), doubleArrayOf(0.0, 0.0, 9.0))

    /** Files as the system's file picker hands them over: a uri with a display name. */
    private class Files(private val dir: File) : ContentProvider() {
        override fun onCreate() = true
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
            ParcelFileDescriptor.open(File(dir, uri.lastPathSegment!!), ParcelFileDescriptor.MODE_READ_ONLY)
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor =
            MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply { addRow(arrayOf(uri.lastPathSegment)) }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    }

    init {
        ShadowContentResolver.registerProviderInternal("files", Files(dir).also { it.attachInfo(app, android.content.pm.ProviderInfo().apply { authority = "files" }) })
        runBlocking { MeasurementDatabases.get(app).awaitReady() }
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000
        while (!condition()) {
            assertTrue("Timeout: $what", System.nanoTime() < end)
            Thread.sleep(5)
            looper.idle()
        }
    }

    /** Waits with the main thread running: the view model needs it to finish what it does with the database. */
    private fun <T> await(block: suspend () -> T): T {
        val result = CoroutineScope(Dispatchers.IO).async { block() }
        waitFor("the database") { result.isCompleted }
        return runBlocking { result.await() }
    }

    private fun csv(name: String, result: MeasurementResult = DemoMeasurement.result, file: String = "$name.csv"): Uri {
        File(dir, file).writeText(MeasurementFile.write(MeasurementDocument(name, 1_792_152_000_000, result)))
        return Uri.parse("content://files/$file")
    }

    private fun wav(name: String, samples: FloatArray): Uri {
        File(dir, "$name.wav").writeBytes(WavFile.write(samples, DemoMeasurement.settings.sampleRate))
        return Uri.parse("content://files/$name.wav")
    }

    private fun import(vm: MeasurementViewModel, vararg uris: Uri): String {
        vm.messageShown()
        vm.importFiles(uris.toList())
        waitFor("the message") { vm.state.value.message != null }
        return vm.state.value.message!!
    }

    private fun saved(id: String?) = await { repository.load(id!!) }.result
    private fun recording(id: String) = await { repository.loadRecording(id) }

    @Test
    fun severalMeasurementsAreImportedWithTheirOwnRecordings() {
        val vm = MeasurementViewModel(app)
        val a = FloatArray(4_800) { 0.1f }
        val b = FloatArray(4_800) { -0.2f }
        File(dir, "notes.pdf").writeText("%PDF")
        val message = import(vm, wav("B", b), csv("A"), wav("C", a), csv("B"), wav("A", a), csv("D"), Uri.parse("content://files/notes.pdf"))
        assertTrue(message, message.startsWith("Imported 3 measurements, 1 of them without recording. Left out: C.wav (no CSV file of this name), notes.pdf ("))
        val entries = repository.list().associateBy { it.name }
        assertEquals(setOf("A", "B", "D"), entries.keys)
        assertEquals(0.1f, recording(entries.getValue("A").id)!![0], 1e-4f)
        assertEquals(-0.2f, recording(entries.getValue("B").id)!![0], 1e-4f)
        assertNull(recording(entries.getValue("D").id))
        // The first one is shown.
        assertEquals("A", vm.state.value.current?.name)
        assertNotNull(vm.state.value.current?.recording)
    }

    @Test
    fun aSingleMeasurementSaysWhyItCantBeImported() {
        val vm = MeasurementViewModel(app)
        assertEquals("Imported “A”", import(vm, csv("A"), wav("A", FloatArray(4_800))))
        assertEquals("Imported “E” (without recording). Left out: A.wav (no CSV file of this name)", import(vm, csv("E"), wav("A", FloatArray(4_800))))
        File(dir, "x.csv").writeText("a,b\n1,2")
        val message = import(vm, Uri.parse("content://files/x.csv"))
        assertTrue(message, message.startsWith("Could not import the files: "))
        assertTrue(import(vm, wav("A", FloatArray(4_800))).contains("Choose the measurement's CSV file"))
        assertEquals(2, repository.list().size)
    }

    @Test
    fun aRecordingIsCorrectedAgainWithTheCalibrationItWasMeasuredWith() {
        CalibrationStore(app).save(other)
        val vm = MeasurementViewModel(app)
        import(vm, csv("Left", umik.apply(DemoMeasurement.result)), wav("Left", DemoMeasurement.recording))
        val current = vm.state.value.current!!
        val before = saved(current.savedId).fundamentalDb

        val choice = CalibrationChoices.of(current.result, vm.state.value.calibration).preselected!!
        vm.reanalyze(current.result.settings.analysis, choice.calibration)
        waitFor("the analysis") { !vm.state.value.reanalyzing && vm.state.value.current!!.result !== current.result }
        val again = vm.state.value.current!!
        assertEquals("UMIK.txt", again.result.calibration)
        assertArrayEquals("the same settings give the same curve, whatever is loaded now", before, again.result.fundamentalDb, 0.02)
        waitFor("the database") { saved(current.savedId).harmonics.isNotEmpty() && umik.sameAs(saved(current.savedId).calibrationCurve) }

        // Another one only on request.
        vm.reanalyze(current.result.settings.analysis.copy(smoothing = Smoothing.OCT_3), other)
        waitFor("the analysis") { !vm.state.value.reanalyzing && vm.state.value.current!!.result !== again.result }
        waitFor("the database") { saved(current.savedId).calibration == "Other.txt" }
        assertEquals(Smoothing.OCT_3, saved(current.savedId).settings.smoothing)
    }

    @Test
    fun aFileThatCanNotBeReadDoesNotStopTheOthers() {
        val vm = MeasurementViewModel(app)
        val message = import(vm, Uri.parse("content://files/offline.wav"), csv("A"), csv("offline"))
        assertTrue(message, message.startsWith("Imported 2 measurements, 2 of them without recording. Left out: offline.wav ("))
        // Every reason is named, also when nothing is left.
        File(dir, "x.csv").writeText("a,b\n1,2")
        val failed = import(vm, Uri.parse("content://files/x.csv"), Uri.parse("content://files/gone.csv"))
        assertTrue(failed, failed.startsWith("Could not import the files: gone.csv (") && "x.csv (" in failed)
    }

    @Test
    fun anAnalysisGoesToItsMeasurementWhateverIsOpenedMeanwhile() {
        val vm = MeasurementViewModel(app)
        import(vm, csv("Left"), wav("Left", DemoMeasurement.recording))
        val left = vm.state.value.current!!
        val right = await { repository.save(DemoMeasurement.result, "Right") }
        vm.reanalyze(left.result.settings.analysis.copy(smoothing = Smoothing.OCT_3), null)
        // Renamed, and another one opened while it runs.
        await { repository.rename(left.savedId!!, "Left 2 m") }
        vm.loadSaved(right.id)
        waitFor("the other one") { vm.state.value.current?.savedId == right.id }
        assertTrue("the analysis takes longer than that", vm.state.value.reanalyzing)
        waitFor("the analysis") { !vm.state.value.reanalyzing }
        waitFor("the database") { saved(left.savedId).settings.smoothing == Smoothing.OCT_3 }
        assertEquals(setOf("Left 2 m", "Right"), repository.list().map { it.name }.toSet())
        assertEquals("Right", vm.state.value.current?.name)
        assertEquals(DemoMeasurement.result.settings.smoothing, vm.state.value.current?.result?.settings?.smoothing)
    }

    @Test
    fun anAnalysisDoesNotReachAnotherDatabase() {
        val databases = MeasurementDatabases.get(app)
        val vm = MeasurementViewModel(app)
        import(vm, csv("Left"), wav("Left", DemoMeasurement.recording))
        val left = vm.state.value.current!!
        vm.reanalyze(left.result.settings.analysis.copy(smoothing = Smoothing.OCT_3), null)
        await { databases.create("Other") }
        val other = await { repository.save(DemoMeasurement.result, "Other") }
        assertEquals(left.savedId, other.id)
        vm.loadSaved(other.id)
        waitFor("the analysis") { !vm.state.value.reanalyzing && vm.state.value.current?.name == "Other" }
        repeat(20) { Thread.sleep(5); looper.idle() }
        assertEquals(listOf("Other"), repository.list().map { it.name })
        assertEquals(DemoMeasurement.result.settings.smoothing, saved(other.id).settings.smoothing)
        await { databases.deleteDatabase(databases.state.value.active!!.fileName) }
    }

    @Test
    fun calibrationChoices() {
        val plain = DemoMeasurement.result
        fun nameOnly(name: String) = MeasurementFile.read(
            MeasurementFile.write(MeasurementDocument("m", 1, umik.apply(plain))).lines().filterNot { it.startsWith("# calibration_curve=") }.joinToString("\n").replace("UMIK.txt", name),
        ).result
        fun labels(c: CalibrationChoices) = c.options.map { it.label }

        // Stored with the measurement: preselected, whatever is loaded.
        for (loaded in listOf(null, umik, other)) {
            val c = CalibrationChoices.of(umik.apply(plain), loaded)
            assertEquals(umik, c.preselected!!.calibration)
            assertNull(c.missing)
            assertEquals(loaded === other, "“Other.txt”, loaded now" in labels(c))
        }
        // Measured without one: stays without, but the loaded one can be applied.
        assertEquals(listOf("None, as before"), labels(CalibrationChoices.of(plain, null)))
        val without = CalibrationChoices.of(plain, umik)
        assertEquals(listOf("None, as before", "“UMIK.txt”, loaded now"), labels(without))
        assertNull(without.preselected!!.calibration)
        // An earlier version stored the name only: the loaded one if it has this name ...
        val same = CalibrationChoices.of(nameOnly("UMIK.txt"), umik)
        assertEquals(umik, same.preselected!!.calibration)
        assertEquals(listOf("“UMIK.txt”, as before", "None"), labels(same))
        // ... otherwise the user has to choose.
        val unknown = CalibrationChoices.of(nameOnly("Old.txt"), umik)
        assertNull(unknown.preselected)
        assertEquals("Old.txt", unknown.missing)
        assertEquals(listOf("“UMIK.txt”, loaded now", "None"), labels(unknown))
        assertFalse(unknown.options.any { it.label.contains("Old.txt") })
    }
}
