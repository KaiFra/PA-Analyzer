package de.flkaiser.audioanalyzer.dsp

import de.flkaiser.audioanalyzer.dsp.TempoSignals.drumLoop
import de.flkaiser.audioanalyzer.dsp.TempoSignals.sine
import de.flkaiser.audioanalyzer.dsp.TempoSignals.whiteNoise
import org.junit.Test
import kotlin.math.abs
import kotlin.math.min
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TempoDetectorTest {

    /** Feeds [signal] in chunks like the audio input does, as float samples. */
    private fun feed(detector: TempoDetector, signal: DoubleArray, chunk: Int = 2048): Int {
        val floats = FloatArray(signal.size) { signal[it].toFloat() }
        var beats = 0
        var i = 0
        while (i < floats.size) {
            val n = min(chunk, floats.size - i)
            beats += detector.addSamples(floats, i, n)
            i += n
        }
        return beats
    }

    private fun mix(a: DoubleArray, b: DoubleArray) = DoubleArray(min(a.size, b.size)) { a[it] + b[it] }

    private fun detector(settings: TempoSettings = TempoSettings(), rate: Double = 44_100.0) = TempoDetector(rate, settings)

    private fun assertClose(expected: Double, actual: Double, tolerance: Double) =
        assertTrue(abs(expected - actual) <= tolerance, "expected $expected ± $tolerance, got $actual")

    @Test
    fun detectsDrumLoopsAcrossTheRange() {
        for (bpm in listOf(65.0, 87.5, 100.0, 118.0, 124.0, 128.0, 140.0, 160.0, 174.0)) {
            val d = detector()
            feed(d, drumLoop(bpm, 10.0, hatLevel = 0.4))
            val estimate = assertNotNull(d.estimate(), "no estimate at $bpm BPM")
            assertClose(bpm, estimate.bpm, 0.3)
            assertTrue(estimate.confidence > 0.5, "confidence ${estimate.confidence} at $bpm BPM")
        }
    }

    @Test
    fun worksAt48kHz() {
        val d = detector(rate = 48_000.0)
        feed(d, drumLoop(132.0, 10.0, sampleRate = 48_000.0))
        assertClose(132.0, d.estimate()!!.bpm, 0.3)
    }

    @Test
    fun resultDoesNotDependOnTheChunkSize() {
        val signal = drumLoop(111.0, 8.0)
        val a = detector()
        val b = detector()
        feed(a, signal, chunk = 333)
        feed(b, signal, chunk = 8192)
        assertClose(b.estimate()!!.bpm, a.estimate()!!.bpm, 1e-9)
    }

    @Test
    fun isIndependentOfTheInputVolume() {
        val loud = detector()
        val quiet = detector()
        feed(loud, drumLoop(123.0, 8.0, kickLevel = 0.9, noiseLevel = 0.01))
        feed(quiet, drumLoop(123.0, 8.0, kickLevel = 0.009, noiseLevel = 0.0001))
        assertClose(loud.estimate()!!.bpm, quiet.estimate()!!.bpm, 0.2)
    }

    @Test
    fun copesWithBackgroundNoise() {
        val d = detector()
        feed(d, drumLoop(126.0, 10.0, noiseLevel = 0.5))
        val estimate = d.estimate()!!
        assertClose(126.0, estimate.bpm, 0.5)
        assertTrue(estimate.confidence > 0.3)
    }

    @Test
    fun needsAFewSecondsBeforeTheFirstEstimate() {
        val d = detector()
        feed(d, drumLoop(120.0, 2.0))
        assertNull(d.estimate())
        assertTrue(d.warmUp < 1.0)
        feed(d, drumLoop(120.0, 2.0))
        assertNotNull(d.estimate())
        assertEquals(1.0, d.warmUp)
    }

    @Test
    fun silenceGivesNothing() {
        val d = detector()
        feed(d, DoubleArray(44_100 * 6))
        assertNull(d.estimate())
    }

    @Test
    fun noiseHasLowConfidence() {
        val d = detector(TempoSettings(highPassHz = null, lowPassHz = null))
        feed(d, whiteNoise(8.0))
        val estimate = d.estimate()
        assertTrue(estimate == null || estimate.confidence < TempoSmoother().minConfidence, "$estimate")
    }

    @Test
    fun steadyToneIsNotABeat() {
        val d = detector()
        feed(d, sine(80.0, 8.0))
        val estimate = d.estimate()
        assertTrue(estimate == null || estimate.confidence < 0.1, "$estimate")
    }

    @Test
    fun noiseGateIgnoresQuietSignals() {
        val d = detector(TempoSettings(noiseGateDb = -30.0))
        // Kick peaks at about -50 dBFS, well below the gate.
        feed(d, drumLoop(120.0, 8.0, kickLevel = 0.003, noiseLevel = 0.0))
        assertNull(d.estimate())
        assertTrue(d.levelDb < -30)
    }

    @Test
    fun filtersPickTheInstrument() {
        val kick = drumLoop(100.0, 10.0, noiseLevel = 0.0)
        val hats = drumLoop(150.0, 10.0, kickLevel = 0.0, hatLevel = 0.6, offBeatHatsPerBeat = 1.0, noiseLevel = 0.0)
        val song = mix(kick, hats)

        val bass = detector(TempoFilterPreset.KICK_BASS.applyTo(TempoSettings()))
        feed(bass, song)
        assertClose(100.0, bass.estimate()!!.bpm, 0.3)

        val treble = detector(TempoFilterPreset.HI_HATS.applyTo(TempoSettings()))
        feed(treble, song)
        assertClose(150.0, treble.estimate()!!.bpm, 0.3)
    }

    @Test
    fun tempoRangeResolvesHalfOrDoubleTempo() {
        val signal = drumLoop(190.0, 10.0)
        val wide = detector()
        feed(wide, signal)
        // Ambiguous: with the default range half tempo is preferred.
        assertClose(95.0, wide.estimate()!!.bpm, 0.3)

        val fast = detector(TempoSettings(minBpm = 120.0, maxBpm = 240.0))
        feed(fast, signal)
        assertClose(190.0, fast.estimate()!!.bpm, 0.5)
    }

    @Test
    fun followsATempoChange() {
        val d = detector()
        feed(d, drumLoop(100.0, 8.0))
        assertClose(100.0, d.estimate()!!.bpm, 0.3)
        feed(d, drumLoop(135.0, 8.0))
        assertClose(135.0, d.estimate()!!.bpm, 0.3)
    }

    @Test
    fun reportsOneBeatPerKick() {
        val beats = feed(detector(), drumLoop(120.0, 10.0, noiseLevel = 0.01))
        assertTrue(beats in 18..21, "$beats beats")
    }

    @Test
    fun changingTheFilterRestartsTheAnalysis() {
        val d = detector()
        feed(d, drumLoop(120.0, 6.0))
        assertNotNull(d.estimate())

        d.settings = d.settings.copy(maxBpm = 180.0) // range only: keeps the data
        assertNotNull(d.estimate())

        d.settings = TempoFilterPreset.FULL_RANGE.applyTo(d.settings)
        assertEquals(0, d.framesProcessed)
        assertNull(d.estimate())
    }

    @Test
    fun recentEnvelopePadsWithZeros() {
        val d = detector()
        feed(d, drumLoop(120.0, 0.5))
        val envelope = d.recentEnvelope(400)
        assertEquals(400, envelope.size)
        assertTrue(envelope.take(250).all { it == 0.0 })
        assertTrue(envelope.any { it > 0 })
    }

    @Test
    fun smootherTakesTheMedianAndIgnoresOutliers() {
        val s = TempoSmoother(size = 5)
        for (bpm in listOf(120.0, 121.0, 60.0, 119.0, 120.5)) s.add(TempoEstimate(bpm, 0.8))
        assertEquals(120.0, s.value)
    }

    @Test
    fun smootherIgnoresLowConfidence() {
        val s = TempoSmoother(minConfidence = 0.2)
        assertNull(s.add(TempoEstimate(100.0, 0.1)))
        assertNull(s.add(null))
        assertEquals(128.0, s.add(TempoEstimate(128.0, 0.5)))
        assertEquals(128.0, s.add(TempoEstimate(90.0, 0.05)))
    }

    @Test
    fun smootherSwitchesOnceANewTempoDominates() {
        val s = TempoSmoother(size = 5)
        repeat(5) { s.add(TempoEstimate(100.0, 0.9)) }
        s.add(TempoEstimate(140.0, 0.9))
        s.add(TempoEstimate(140.0, 0.9))
        assertEquals(100.0, s.value)
        s.add(TempoEstimate(140.0, 0.9))
        assertEquals(140.0, s.value)
        s.reset()
        assertNull(s.value)
    }
}
