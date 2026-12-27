package de.flkaiser.audioanalyzer

import android.Manifest
import android.app.Application
import android.media.AudioRecord
import android.media.AudioTrack
import android.os.Looper
import de.flkaiser.audioanalyzer.audio.AudioSetup
import de.flkaiser.audioanalyzer.dsp.PlaybackPlan
import de.flkaiser.audioanalyzer.dsp.StepLimit
import de.flkaiser.audioanalyzer.dsp.StepMetric
import de.flkaiser.audioanalyzer.dsp.StepParameter
import de.flkaiser.audioanalyzer.dsp.StepPlan
import de.flkaiser.audioanalyzer.dsp.StepSweep
import de.flkaiser.audioanalyzer.dsp.SweepSettings
import de.flkaiser.audioanalyzer.tools.steps.SteppedSettings
import de.flkaiser.audioanalyzer.tools.steps.SteppedViewModel
import de.flkaiser.audioanalyzer.tools.steps.stopText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAudioRecord
import org.robolectric.shadows.ShadowAudioTrack
import java.util.Collections
import java.util.Random
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** The stepped measurement with a simulated speaker and microphone: what is played comes back at half the level. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [SteppedViewModelTest.Output::class])
class SteppedViewModelTest {
    /** An output that takes everything at once (Robolectric's own takes no float samples). */
    @Implements(AudioTrack::class)
    class Output : ShadowAudioTrack() {
        @Implementation
        @Suppress("unused", "UNUSED_PARAMETER")
        protected fun write(audioData: FloatArray, offsetInFloats: Int, sizeInFloats: Int, writeMode: Int): Int = sizeInFloats
    }

    private val app: Application = RuntimeEnvironment.getApplication()
    private val looper = shadowOf(Looper.getMainLooper())
    private lateinit var vm: SteppedViewModel

    /** Changes recording number n (0 for the first); set before the series starts. */
    @Volatile private var disturb: (Int, FloatArray) -> Unit = { _, _ -> }

    /** The recording that waits, like a real one, until the test has done something with it. */
    @Volatile private var holdAt = -1

    /** Levels played, one per recording. */
    private val played = Collections.synchronizedList(ArrayList<Double>())

    private val settings = SteppedSettings(
        plan = StepPlan(startDbfs = -30.0, stopDbfs = -18.0, stepDb = 6.0, fineSteps = false, limits = listOf(StepLimit(StepMetric.THD, 10.0))),
        sweep = StepSweep(sweepSec = 1.0),
    )

    @Before
    fun speakerAndMicrophone() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        // The provider is asked at every read; each microphone opened gets one source.
        val sources = ConcurrentHashMap<AudioRecord, ShadowAudioRecord.AudioRecordSource>()
        ShadowAudioRecord.setSourceProvider { record -> sources.computeIfAbsent(record) { recording() } }
        vm = SteppedViewModel(app)
        vm.audio = AudioSetup()
        vm.updateSettings(settings)
        assertEquals(settings, vm.state.value.settings)
    }

    /** What the microphone hears while the step now playing is played. */
    private fun recording() = object : ShadowAudioRecord.AudioRecordSource {
        private val number = played.size
        private val recording: FloatArray
        private var position = 0

        init {
            val level = vm.state.value.currentLevel!!
            played += level
            val plan = PlaybackPlan(settings.sweep.sweepFor(level, SweepSettings(preSilenceSec = 0.3, postSilenceSec = 0.8)))
            val random = Random(number.toLong())
            recording = FloatArray(plan.recordSamples) { (1e-4 * random.nextGaussian()).toFloat() }
            plan.render().forEachIndexed { i, v -> recording[i + 4_800] += v / 2 }
            disturb(number, recording)
        }

        override fun readInFloatArray(audioData: FloatArray, offset: Int, size: Int, blocking: Boolean): Int {
            if (number == holdAt) Thread.sleep(5)
            val waiting = number == holdAt && position + size > recording.size / 2
            for (i in 0 until size) audioData[offset + i] = if (waiting) 0f else recording.getOrElse(position + i) { 0f }
            if (waiting) return 0
            position += size
            return size
        }
    }

    @After
    fun release() {
        vm.stop()
        until("the series ends") { !vm.state.value.running }
        ShadowAudioRecord.clearSource()
    }

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 30_000_000_000
        while (!condition()) {
            assertTrue("Timeout: $what", System.nanoTime() < end)
            looper.idleFor(100, TimeUnit.MILLISECONDS) // the pause before a step is measured again
            Thread.sleep(5)
        }
    }

    private fun runToTheEnd() {
        vm.start()
        until("the series ends") { !vm.state.value.running }
    }

    @Test
    fun aCleanSeriesPlaysEveryStepOnce() {
        runToTheEnd()
        val s = vm.state.value
        assertNull(s.error)
        assertEquals(listOf(-30.0, -24.0, -18.0), played)
        assertTrue(s.summary!!.complete)
        assertNull(s.interrupted)
        assertNull(s.continueLevel)
        assertEquals("All steps measured, no limit reached", stopText(s))
    }

    @Test
    fun leavingTheToolStopsTheSeriesAndContinueGoesOn() {
        holdAt = 1
        vm.start()
        until("the second step plays") { played.size == 2 }
        vm.leave()
        until("the series ends") { !vm.state.value.running }
        val s = vm.state.value
        assertEquals(listOf(-30.0, -24.0), played)
        assertEquals(1, s.summary!!.points.size)
        assertEquals("Ended early after 1 step: the tool was left", stopText(s))
        assertEquals(-24.0, s.continueLevel!!, 0.0)
        // Nothing runs, nothing to stop: the reason stays.
        vm.stop()
        assertEquals("the tool was left", vm.state.value.interrupted)

        holdAt = -1
        vm.resume()
        until("the series ends") { !vm.state.value.running }
        assertEquals(listOf(-30.0, -24.0, -24.0, -18.0), played)
        assertTrue(vm.state.value.summary!!.complete)
        assertNull(vm.state.value.interrupted)
    }

    @Test
    fun aStepMeasuredAgainDoesNotMakeABrokenOffSeriesComplete() {
        holdAt = 2
        vm.start()
        until("the third step plays") { played.size == 3 }
        vm.stop()
        until("the series ends") { !vm.state.value.running }
        vm.remeasure(1)
        until("the step is measured again") { !vm.state.value.running && played.size == 4 }
        assertEquals("Ended early after 2 steps: stopped by hand", stopText(vm.state.value))
    }

    @Test
    fun aSilentMicrophoneEndsTheSeriesAtOnce() {
        disturb = { n, y -> if (n == 1) y.fill(0f) }
        runToTheEnd()
        assertEquals(listOf(-30.0, -24.0), played)
        assertTrue(vm.state.value.error!!, vm.state.value.error!!.startsWith("The microphone delivers only silence."))
        assertEquals(1, vm.state.value.summary!!.points.size)
        assertEquals(-24.0, vm.state.value.continueLevel!!, 0.0)
    }

    @Test
    fun withoutASweepInTheRecordingTheSeriesGetsNoLouder() {
        disturb = { _, y ->
            val random = Random(9)
            for (i in y.indices) y[i] = (1e-4 * random.nextGaussian()).toFloat()
        }
        runToTheEnd()
        assertEquals(listOf(-30.0, -30.0, -30.0), played)
        assertTrue(vm.state.value.error!!, vm.state.value.error!!.startsWith("Step 1 (-30 dBFS) failed 3 times: no sweep in the recording."))
        assertNull(vm.state.value.summary)
    }

    @Test
    fun aNoiseBurstIsMeasuredAgainInsteadOfEndingTheSeries() {
        disturb = { n, y ->
            val random = Random(7)
            if (n == 1) for (i in 40_000 until 52_000) y[i] += (0.05 * random.nextGaussian()).toFloat()
        }
        runToTheEnd()
        assertEquals(listOf(-30.0, -24.0, -24.0, -18.0), played)
        val s = vm.state.value
        assertTrue(s.summary!!.complete)
        assertTrue(s.summary!!.points.all { it[StepMetric.THD] < 1.0 })
    }

    @Test
    fun theSettingsOfARunningSeriesAreLocked() {
        holdAt = 0
        vm.start()
        until("the first step plays") { played.size == 1 }
        vm.updateSettings(settings.copy(plan = settings.plan.copy(stopDbfs = -12.0)))
        assertEquals(settings, vm.state.value.settings)
    }

    @Test
    fun theFinishedSeriesKeepsItsSettings() {
        runToTheEnd()
        // Up to a higher level: offered, but the finished series stays what it was until it goes on.
        val higher = settings.copy(plan = settings.plan.copy(stopDbfs = -15.0, stepDb = 3.0))
        vm.updateSettings(higher)
        with(vm.state.value) {
            assertEquals(higher, this.settings)
            assertEquals(-15.0, continueLevel!!, 0.0)
            assertEquals(this@SteppedViewModelTest.settings, measured)
            assertTrue(summary!!.complete)
        }
        // Another limit is checked at once.
        vm.updateSettings(higher.copy(plan = higher.plan.withLimit(StepLimit(StepMetric.OUTPUT_LEVEL, 90.0))))
        assertEquals(StepMetric.OUTPUT_LEVEL, vm.state.value.summary!!.stop!!.metric)
        assertNull(vm.state.value.continueLevel)
        // Settings of another series change nothing about this one.
        vm.updateSettings(settings.copy(plan = settings.plan.copy(parameter = StepParameter.REPEAT)))
        with(vm.state.value) {
            assertEquals(StepParameter.LEVEL, measured.plan.parameter)
            assertEquals(StepParameter.LEVEL, summary!!.parameter)
            assertEquals(StepMetric.OUTPUT_LEVEL, summary!!.stop!!.metric)
            assertNull(continueLevel)
            assertTrue(canRemeasure)
        }
        // Back to the higher level, and on.
        vm.updateSettings(higher)
        vm.resume()
        until("the series ends") { !vm.state.value.running }
        assertEquals(listOf(-30.0, -24.0, -18.0, -15.0), played)
        assertEquals(-15.0, vm.state.value.measured.plan.stopDbfs, 0.0)
        assertTrue(vm.state.value.summary!!.complete)
        assertFalse(vm.state.value.running)
    }
}
