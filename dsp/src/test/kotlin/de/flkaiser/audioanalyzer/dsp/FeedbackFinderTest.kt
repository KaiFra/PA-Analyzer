package de.flkaiser.audioanalyzer.dsp

import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FeedbackFinderTest {

    private val frequencies = LogGrid.create(20.0, 20_000.0, 96)
    private val random = Random(11)

    /** A noisy, flat background spectrum at −80 dB with tones added as (frequency, level). */
    private fun frame(vararg tones: Pair<Double, Double>): DoubleArray {
        val db = DoubleArray(frequencies.size) { -80.0 + 3 * random.nextGaussian() }
        for ((f, level) in tones) {
            for (i in frequencies.indices) {
                val octaves = abs(kotlin.math.log2(frequencies[i] / f))
                // Narrow peak: falls 30 dB within 1/48 octave.
                val v = level - 30 * octaves * 48
                if (v > db[i]) db[i] = v
            }
        }
        return db
    }

    private fun FeedbackFinder.run(seconds: Double, startSec: Double = 0.0, tones: (Double) -> Array<Pair<Double, Double>>): List<RingingFrequency> {
        val out = mutableListOf<RingingFrequency>()
        var t = startSec
        while (t < startSec + seconds - 1e-9) {
            t += 0.05
            out += process(frequencies, frame(*tones(t)), t)
        }
        return out
    }

    @Test
    fun steadyPeakIsFoundAfterTheHoldTime() {
        val finder = FeedbackFinder()
        val started = finder.run(1.0) { arrayOf(1234.0 to -40.0) }
        assertEquals(1, started.size)
        val r = finder.found.single()
        assertEquals(1234.0, r.frequencyHz, 1234.0 * 0.01)
        assertEquals(6.0, r.depthDb)
        assertEquals(1, r.count)
        assertTrue(r.firstSec <= 0.06)
        assertTrue(r.lastSec in 0.3..0.45, "${r.lastSec}")
        assertTrue(r.prominenceDb > 30)
        assertEquals("D♯6", r.note!!.name)
    }

    @Test
    fun risingPeakIsFound() {
        val finder = FeedbackFinder()
        finder.run(1.0) { t -> arrayOf(800.0 to (-70.0 + 30 * t)) }
        assertEquals(1, finder.found.size)
        assertTrue(finder.candidates.single().growthDbPerSec > 10)
    }

    @Test
    fun shortBurstsAndDecaysAreIgnored() {
        val finder = FeedbackFinder()
        // A 0.15 s blip at 2 kHz and a struck note at 500 Hz that decays at 40 dB/s.
        finder.run(1.0) { t ->
            buildList {
                if (t in 0.2..0.35) add(2000.0 to -30.0)
                add(500.0 to (-20.0 - 40 * t))
            }.toTypedArray()
        }
        assertTrue(finder.found.isEmpty(), finder.found.toString())
    }

    @Test
    fun glidingToneIsIgnored() {
        val finder = FeedbackFinder()
        // A slide by a semitone every 50 ms never stays at one frequency.
        finder.run(1.0) { t -> arrayOf(300.0 * 2.0.pow(t / 0.05 / 12) to -30.0) }
        assertTrue(finder.found.isEmpty())
    }

    @Test
    fun broadBumpIsNoFeedback() {
        val finder = FeedbackFinder()
        // A wide bump (1 octave) is not prominent against its ±1/3-octave median.
        val wide = DoubleArray(frequencies.size) { i -> -80.0 + 20 * kotlin.math.exp(-kotlin.math.log2(frequencies[i] / 1000.0).pow(2) / 0.5) }
        var t = 0.0
        repeat(20) { t += 0.05; finder.process(frequencies, wide, t) }
        assertTrue(finder.found.isEmpty())
    }

    @Test
    fun quietPeaksAreIgnored() {
        val finder = FeedbackFinder(FeedbackSettings(minLevelDb = -50.0))
        finder.run(1.0) { arrayOf(1000.0 to -60.0) }
        assertTrue(finder.found.isEmpty())
    }

    @Test
    fun ringingAgainDeepensTheNotch() {
        val finder = FeedbackFinder()
        finder.run(1.0) { arrayOf(2500.0 to -40.0) }
        finder.run(0.5, startSec = 1.0) { arrayOf() }
        finder.run(1.0, startSec = 1.5) { arrayOf(2510.0 to -35.0) }
        finder.run(0.5, startSec = 2.5) { arrayOf() }
        finder.run(1.0, startSec = 3.0) { arrayOf(2505.0 to -35.0) }
        val r = finder.found.single()
        assertEquals(3, r.count)
        assertEquals(12.0, r.depthDb)
        assertEquals(-35.0, r.maxLevelDb, 4.0)
        // And not deeper than the maximum.
        finder.run(0.5, startSec = 4.0) { arrayOf() }
        finder.run(1.0, startSec = 4.5) { arrayOf(2505.0 to -35.0) }
        assertEquals(12.0, finder.found.single().depthDb)
    }

    @Test
    fun severalFrequenciesGiveSortedNotches() {
        val finder = FeedbackFinder(FeedbackSettings(notchQ = 8.0))
        finder.run(1.0) { arrayOf(3150.0 to -40.0, 630.0 to -30.0, 160.0 to -45.0) }
        assertEquals(3, finder.found.size)
        val notches = finder.notches()
        assertEquals(listOf(160.0, 630.0, 3150.0), notches.map { FeedbackFinder.displayFrequency(it.frequencyHz) })
        for (n in notches) {
            assertEquals(FilterType.PEAK, n.type)
            assertEquals(-6.0, n.gainDb)
            assertEquals(8.0, n.q)
        }
        // Limited: the loudest wins.
        assertEquals(listOf(630.0), finder.notches(1).map { FeedbackFinder.displayFrequency(it.frequencyHz) })
        finder.remove(630.0)
        assertEquals(2, finder.found.size)
        finder.clear()
        assertTrue(finder.found.isEmpty() && finder.candidates.isEmpty())
    }

    @Test
    fun worksOnTheLiveAnalyzer() {
        val fs = 48_000
        val analyzer = LiveSpectrumAnalyzer(LiveSettings(fftSize = 8_192, averaging = 0.3))
        val finder = FeedbackFinder()
        val noise = Random(3)
        // Pink-ish background noise, then a 1.7 kHz tone that builds up like feedback.
        val signal = FloatArray(3 * fs) { i ->
            val t = i.toDouble() / fs
            val tone = if (t > 1.0) 0.001 * 10.0.pow((t - 1.0) * 1.0) * sin(2 * PI * 1700.0 * t) else 0.0
            (0.01 * noise.nextGaussian() + tone).toFloat()
        }
        var i = 0
        while (i < signal.size) {
            analyzer.process(signal, i, 480)?.let { finder.process(it) }
            i += 480
        }
        val r = finder.found.single()
        assertEquals(1700.0, r.frequencyHz, 10.0)
        assertTrue(r.firstSec > 1.0)
    }

    @Test
    fun displayFrequencyKeepsThreeDigits() {
        assertEquals(1230.0, FeedbackFinder.displayFrequency(1234.0), 1e-9)
        assertEquals(98.7, FeedbackFinder.displayFrequency(98.66), 1e-9)
        assertEquals(12500.0, FeedbackFinder.displayFrequency(12_480.0), 1e-9)
    }

    @Test
    fun invalidSettingsAreRejected() {
        assertTrue(FeedbackSettings(prominenceDb = 2.0).validate().isNotEmpty())
        assertTrue(FeedbackSettings(maxDepthDb = 3.0).validate().isNotEmpty())
        assertTrue(FeedbackSettings().validate().isEmpty())
        assertTrue(runCatching { FeedbackFinder(FeedbackSettings(notchQ = 100.0)) }.isFailure)
    }

    @Test
    fun aRestartedInputBeginsAtTimeZeroAgain() {
        val finder = FeedbackFinder()
        finder.run(1.0, startSec = 60.0) { arrayOf(1000.0 to -40.0) }
        finder.run(0.2, startSec = 61.0) { arrayOf(1000.0 to -40.0, 3000.0 to -40.0) }
        assertEquals(1, finder.found.size)
        // 3 kHz was not reported yet and still rings; 1 kHz was and must not count again.
        finder.run(1.0, startSec = 0.0) { arrayOf(1000.0 to -40.0, 3000.0 to -40.0) }
        assertEquals(listOf(1, 1), finder.found.map { it.count })
        // Once it has died away, it counts again.
        finder.run(0.5, startSec = 1.0) { arrayOf(3000.0 to -40.0) }
        finder.run(1.0, startSec = 1.5) { arrayOf(1000.0 to -40.0, 3000.0 to -40.0) }
        assertEquals(listOf(2, 1), finder.found.map { it.count })
    }
}
