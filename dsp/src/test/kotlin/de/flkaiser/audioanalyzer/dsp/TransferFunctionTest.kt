package de.flkaiser.audioanalyzer.dsp

import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TransferFunctionTest {

    private val fs = 48_000

    /** Music-like test signal: pink-ish noise (white noise through a gentle low-pass) with level changes. */
    private fun programme(seconds: Double, seed: Long = 1): FloatArray {
        val random = Random(seed)
        var lp = 0.0
        return FloatArray((seconds * fs).toInt()) { i ->
            lp = 0.9 * lp + 0.1 * random.nextGaussian()
            val envelope = 0.5 + 0.4 * kotlin.math.sin(i / 2000.0)
            (0.2 * envelope * (lp + 0.3 * random.nextGaussian())).toFloat()
        }
    }

    private fun Biquad.section() = TestFilters.Section(b0, b1, b2, a1, a2)

    /** The "room": an EQ bump, a gain and a delay, plus microphone noise. */
    private fun throughPa(x: FloatArray, delay: Int, filter: EqFilter? = null, gain: Double = 0.5, noise: Double = 1e-4): FloatArray {
        var y = DoubleArray(x.size) { x[it].toDouble() * gain }
        if (filter != null) y = Biquad.of(filter, fs.toDouble()).section().run(y)
        val random = Random(99)
        return FloatArray(x.size) { i -> ((if (i >= delay) y[i - delay] else 0.0) + noise * random.nextGaussian()).toFloat() }
    }

    /** Feeds both streams in 10 ms blocks; the reference arrives a little earlier than the microphone, as on the phone. */
    private fun feed(tf: LiveTransferFunction, ref: FloatArray, mic: FloatArray, from: Int = 0, to: Int = ref.size) {
        var i = from
        while (i < to) {
            val n = minOf(480, to - i)
            tf.addReference(ref, i, n)
            tf.addMeasurement(mic, i, n)
            i += n
        }
    }

    @Test
    fun delayFinderFindsTheLag() {
        val x = programme(2.0)
        for (lag in listOf(0, 1, 4_321, 20_000)) {
            val y = throughPa(x, lag)
            val d = DelayFinder.find(x, y, fs, 30_000)
            assertEquals(lag, d.samples)
            assertTrue(d.reliable, "confidence ${d.confidenceDb}")
            assertEquals(lag * 1000.0 / fs, d.ms, 1e-9)
        }
    }

    @Test
    fun delayFinderWorksThroughAnEqAndWithBass() {
        val x = programme(2.0)
        val y = throughPa(x, 7_777, EqFilter(FilterType.LOW_SHELF, 120.0, 12.0))
        assertEquals(7_777, DelayFinder.find(x, y, fs, 30_000).samples)
    }

    @Test
    fun unrelatedSignalsAreUnreliable() {
        val d = DelayFinder.find(programme(2.0, seed = 1), programme(2.0, seed = 2), fs, 30_000)
        assertTrue(!d.reliable, "confidence ${d.confidenceDb}")
    }

    @Test
    fun measuresAFlatPaAsFlat() {
        val x = programme(8.0)
        val y = throughPa(x, 9_600)
        val tf = LiveTransferFunction(fs)
        feed(tf, x, y, 0, 4 * fs)
        assertNull(tf.estimate())
        val d = assertNotNull(tf.findDelay())
        assertEquals(9_600, d.samples)
        feed(tf, x, y, 4 * fs, x.size)
        val e = assertNotNull(tf.estimate())
        assertTrue(e.blocks > 10)
        for (i in e.frequencies.indices) {
            val f = e.frequencies[i]
            if (f < 50 || f > 15_000) continue
            assertEquals(20 * kotlin.math.log10(0.5), e.magnitudeDb[i], 0.5, "at $f Hz")
            assertEquals(0.0, e.phaseDeg[i], 10.0, "phase at $f Hz")
            assertTrue(e.coherence[i] > 0.95, "coherence ${e.coherence[i]} at $f Hz")
        }
        // Normalized to the mid range: 0 dB.
        val normalized = e.normalizedMagnitude()
        val k = e.frequencies.indexOfFirst { it > 1000 }
        assertEquals(0.0, normalized[k], 0.3)
    }

    @Test
    fun measuresAnEqBump() {
        val bump = EqFilter(FilterType.PEAK, 1_000.0, 6.0, 1.0)
        val x = programme(8.0)
        val y = throughPa(x, 3_000, bump, gain = 1.0)
        val tf = LiveTransferFunction(fs)
        feed(tf, x, y, 0, 4 * fs)
        tf.findDelay()
        feed(tf, x, y, 4 * fs, x.size)
        val e = tf.estimate()!!
        for (f in listOf(100.0, 500.0, 1_000.0, 2_000.0, 8_000.0)) {
            val i = e.frequencies.indices.minBy { abs(e.frequencies[it] - f) }
            assertEquals(bump.responseDb(e.frequencies[i], fs.toDouble()), e.magnitudeDb[i], 0.6, "at $f Hz")
        }
    }

    @Test
    fun noiseLowersTheCoherence() {
        val x = programme(8.0)
        val y = throughPa(x, 1_000, gain = 0.01, noise = 0.01)
        val tf = LiveTransferFunction(fs)
        tf.setDelay(1_000)
        feed(tf, x, y)
        val e = tf.estimate()!!
        val mid = e.frequencies.indices.filter { e.frequencies[it] in 500.0..5_000.0 }
        assertTrue(mid.map { e.coherence[it] }.average() < 0.8)
        assertTrue(e.magnitudeWhereCoherent(0.99).count { it.isNaN() } > 0)
    }

    @Test
    fun manualDelayIsClampedAndResets() {
        val tf = LiveTransferFunction(fs, maxDelaySec = 0.5)
        tf.setDelay(1_000_000)
        assertEquals(24_000, tf.delay!!.samples)
        assertTrue(tf.delay!!.reliable)
        val x = programme(2.0)
        feed(tf, x, x)
        assertNotNull(tf.estimate())
        tf.reset()
        assertNull(tf.estimate())
    }

    @Test
    fun noBlocksWithoutDelay() {
        val tf = LiveTransferFunction(fs)
        val x = programme(1.0)
        feed(tf, x, x)
        assertNull(tf.estimate())
        assertNull(LiveTransferFunction(fs).findDelay())
    }

    @Test
    fun rejectsInvalidSizes() {
        assertTrue(runCatching { LiveTransferFunction(fs, fftSize = 1000) }.isFailure)
        assertTrue(runCatching { LiveTransferFunction(fs, averaging = 1.5) }.isFailure)
        assertEquals(0.99, LiveTransferFunction(fs).apply { averaging = 2.0 }.averaging)
    }
}
