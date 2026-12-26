package de.flkaiser.audioanalyzer

import android.Manifest
import android.app.Application
import android.os.Looper
import de.flkaiser.audioanalyzer.ui.LiveMode
import de.flkaiser.audioanalyzer.ui.MeasurementViewModel
import de.flkaiser.audioanalyzer.ui.Page
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAudioRecord
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The live tools stop and start their input when the settings open and close. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LiveRestartTest {

    private val app: Application = RuntimeEnvironment.getApplication()
    private val looper = shadowOf(Looper.getMainLooper())

    @After
    fun release() = ShadowAudioRecord.clearSource()

    private fun settle() = repeat(30) {
        looper.idle()
        Thread.sleep(10)
    }

    @Test
    fun anInputThatStopsLateDoesNotMarkTheNextOneAsStopped() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val reading = CountDownLatch(1)
        val finishRead = CountDownLatch(1)
        // The first input hangs in its read, like a real one that waits for the next block; later ones deliver at once.
        var inputs = 0
        ShadowAudioRecord.setSourceProvider {
            val first = inputs++ == 0
            object : ShadowAudioRecord.AudioRecordSource {
                override fun readInFloatArray(audioData: FloatArray, offset: Int, size: Int, blocking: Boolean): Int {
                    if (first) {
                        reading.countDown()
                        finishRead.await(10, TimeUnit.SECONDS)
                    } else {
                        Thread.sleep(1)
                    }
                    return size
                }
            }
        }
        val vm = MeasurementViewModel(app)
        vm.selectLiveMode(LiveMode.BPM)
        vm.selectPage(Page.LIVE)
        settle()
        vm.setLiveVisible(true)
        assertTrue(vm.state.value.live.running)
        assertTrue(reading.await(10, TimeUnit.SECONDS))

        vm.setLiveVisible(false) // the settings open
        looper.idleFor(Duration.ofMillis(600)) // the input is told to stop
        vm.setLiveVisible(true) // the settings close
        finishRead.countDown()
        settle()

        assertNotNull("the new input delivers", vm.bpmFrames.value)
        assertTrue("running", vm.state.value.live.running)
        vm.setLiveVisible(false)
        looper.idleFor(Duration.ofMillis(600))
        settle()
    }
}
