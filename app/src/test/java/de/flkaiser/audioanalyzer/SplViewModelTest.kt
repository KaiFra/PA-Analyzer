package de.flkaiser.audioanalyzer

import android.Manifest
import android.app.Application
import android.media.AudioDeviceInfo
import android.media.AudioRecord
import android.os.Looper
import de.flkaiser.audioanalyzer.audio.AudioSetup
import de.flkaiser.audioanalyzer.audio.DeviceOption
import de.flkaiser.audioanalyzer.audio.MicSource
import de.flkaiser.audioanalyzer.dsp.LevelCalibration
import de.flkaiser.audioanalyzer.tools.ToolPrefs
import de.flkaiser.audioanalyzer.tools.spl.LevelCalibrations
import de.flkaiser.audioanalyzer.tools.spl.SplViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAudioRecord
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin

/** The sound level meter with a simulated microphone that hears a 1 kHz tone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SplViewModelTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val looper = shadowOf(Looper.getMainLooper())

    /** Peak amplitude the microphone delivers; full scale is 1. */
    @Volatile private var amplitude = 0.01

    /** What the next read of the given input (0 for the first opened) returns; null for the tone. */
    @Volatile private var read: (Int) -> Int? = { null }
    private var inputs = 0

    private val builtIn = AudioSetup(input = DeviceOption(1, AudioDeviceInfo.TYPE_BUILTIN_MIC, "Phone"))
    private val usb = AudioSetup(input = DeviceOption(2, AudioDeviceInfo.TYPE_USB_DEVICE, "UMIK-1"))

    private lateinit var vm: SplViewModel

    @Before
    fun microphone() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        // The provider is asked at every read; each microphone opened gets one source.
        val sources = ConcurrentHashMap<AudioRecord, ShadowAudioRecord.AudioRecordSource>()
        ShadowAudioRecord.setSourceProvider { record -> sources.computeIfAbsent(record) { tone(inputs++) } }
        vm = SplViewModel(app)
        vm.audio = builtIn
    }

    private fun tone(number: Int) = object : ShadowAudioRecord.AudioRecordSource {
        private var n = 0L
        override fun readInFloatArray(audioData: FloatArray, offset: Int, size: Int, blocking: Boolean): Int {
            read(number)?.let { return it }
            Thread.sleep(1) // ten times real time
            for (i in 0 until size) audioData[offset + i] = (amplitude * sin(2 * PI * 1000 * n++ / 48_000)).toFloat()
            return size
        }
    }

    @After
    fun release() {
        vm.setVisible(false)
        until("the microphone is closed") { !vm.state.value.running }
        ShadowAudioRecord.clearSource()
    }

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 20_000_000_000
        while (!condition()) {
            assertTrue("Timeout: $what", System.nanoTime() < end)
            looper.idle()
            Thread.sleep(5)
        }
    }

    private fun levelOf(amplitude: Double, offset: Double = LevelCalibration.DEFAULT_OFFSET_DB) = 20 * log10(amplitude) + offset

    private fun waitForLevel(db: Double) = until("a level of $db dB, now ${vm.state.value.reading?.laDb}") {
        vm.state.value.let { it.settled && Math.abs(it.reading!!.laDb - db) < 0.2 }
    }

    @Test
    fun calibratesToTheLevelHeardInTheSettings() {
        vm.setVisible(true)
        waitForLevel(levelOf(0.01))
        until("logged") { vm.state.value.loggedSeconds >= 1 }

        // The settings open and the calibrator goes on: 30 dB louder.
        vm.setVisible(false)
        until("stopped") { !vm.state.value.running }
        assertNull("no level while the microphone is off", vm.state.value.reading)
        vm.calibrateTo(94.0)
        assertFalse("nothing to calibrate to", vm.state.value.calibration.calibrated)

        amplitude = 0.316228
        vm.setVisible(true, logging = false)
        waitForLevel(levelOf(0.316228))
        val logged = vm.state.value.loggedSeconds
        vm.calibrateTo(94.0)
        vm.calibrateTo(94.0) // a second tap must not add the difference again
        assertEquals(104.0, vm.state.value.calibration.offsetDb, 0.2)
        assertTrue(vm.state.value.calibration.calibrated)
        waitForLevel(94.0)
        Thread.sleep(1200)
        looper.idle()
        assertEquals("the settings don't log", logged, vm.state.value.loggedSeconds)

        // What was logged before the calibration is corrected too: 120 dB full scale was a guess, 104 dB is right.
        until("the log is corrected") { Math.abs(vm.state.value.laeqTotalDb - levelOf(0.01, 104.0)) < 0.5 }
    }

    @Test
    fun theLevelBeforeTheSettingsOpenedIsNotCalibratedTo() {
        vm.setVisible(true)
        waitForLevel(levelOf(0.01))
        // The settings open at once, but their microphone delivers late.
        val delivers = CountDownLatch(1)
        read = { number -> if (number > 0) delivers.await(20, TimeUnit.SECONDS); null }
        vm.setVisible(false)
        vm.setVisible(true, logging = false)
        repeat(20) {
            looper.idle()
            Thread.sleep(5)
        }
        assertNull(vm.state.value.reading)
        vm.calibrateTo(94.0)
        assertFalse(vm.state.value.calibration.calibrated)
        delivers.countDown()
        waitForLevel(levelOf(0.01))
    }

    @Test
    fun anotherMicrophoneTakesOverAfterAnError() {
        vm.audio = usb
        read = { number -> if (number == 0) AudioRecord.ERROR_DEAD_OBJECT else null }
        vm.setVisible(true)
        until("the error is shown") { vm.state.value.error != null && !vm.state.value.running }
        vm.audio = builtIn // unplugged: the app switches to the phone's microphone
        waitForLevel(levelOf(0.01))
        assertNull(vm.state.value.error)
        assertTrue(vm.state.value.running)
    }

    @Test
    fun theLateErrorOfTheOldMicrophoneIsNotShown() {
        vm.audio = usb
        val reading = CountDownLatch(1)
        val unplugged = CountDownLatch(1)
        read = { number ->
            if (number > 0) null else {
                reading.countDown()
                unplugged.await(20, TimeUnit.SECONDS)
                AudioRecord.ERROR_DEAD_OBJECT
            }
        }
        vm.setVisible(true)
        assertTrue(reading.await(10, TimeUnit.SECONDS))
        vm.audio = builtIn
        unplugged.countDown()
        waitForLevel(levelOf(0.01))
        repeat(20) {
            looper.idle()
            Thread.sleep(5)
        }
        assertNull(vm.state.value.error)
        assertTrue(vm.state.value.running)
    }

    @Test
    fun everyMicrophoneHasItsOwnCalibration() {
        vm.setVisible(true)
        waitForLevel(levelOf(0.01))
        vm.calibrateTo(70.0)
        waitForLevel(70.0)

        vm.audio = usb
        assertFalse("another microphone is not calibrated", vm.state.value.calibration.calibrated)
        waitForLevel(levelOf(0.01))
        vm.setFullScale(130.0)
        waitForLevel(levelOf(0.01, 130.0))

        vm.audio = usb.copy(micSource = MicSource.CAMCORDER)
        assertFalse("other processing is not calibrated", vm.state.value.calibration.calibrated)

        vm.audio = builtIn.copy(input = builtIn.input!!.copy(id = 77)) // Android gave it a new id
        assertEquals(110.0, vm.state.value.calibration.offsetDb, 0.3)
        waitForLevel(70.0)
        vm.resetCalibration()
        assertFalse(vm.state.value.calibration.calibrated)

        // The next start and the stepped measurement find the same.
        val stored = LevelCalibrations(ToolPrefs(app))
        assertEquals(LevelCalibration(130.0, calibrated = true), stored[usb.microphoneKey(false)])
        assertFalse(stored[builtIn.microphoneKey(false)].calibrated)
        assertEquals(130.0, SplViewModel(app).also { it.audio = usb }.state.value.calibration.offsetDb, 1e-9)
    }

    @Test
    fun automaticProcessingIsTheSameAsWhatItStandsFor() {
        assertEquals(usb.microphoneKey(true), usb.copy(micSource = MicSource.UNPROCESSED).microphoneKey(true))
        assertEquals(usb.microphoneKey(false), usb.copy(micSource = MicSource.VOICE_RECOGNITION).microphoneKey(false))
        assertTrue(usb.microphoneKey(true) != usb.microphoneKey(false))
    }

    @Test
    fun aPauseShowsAsAGapInTheLog() {
        vm.setVisible(true)
        until("logged") { vm.state.value.loggedSeconds >= 1 }
        assertTrue(vm.state.value.gaps.isEmpty())
        vm.setVisible(false) // the display turns off
        until("stopped") { !vm.state.value.running }
        Thread.sleep(3_200)
        vm.setVisible(true)
        until("logged again") { vm.state.value.gaps.isNotEmpty() }
        assertTrue("${vm.state.value.missingSec} s", vm.state.value.missingSec in 2..4)
        val csv = runBlocking { vm.logCsv() }
        assertNotNull(csv)
        assertTrue(csv!!.contains("# Not logged"))

        vm.clearLog()
        assertEquals(0, vm.state.value.loggedSeconds)
        assertTrue(vm.state.value.gaps.isEmpty())
        assertNull(runBlocking { vm.logCsv() })
    }
}
