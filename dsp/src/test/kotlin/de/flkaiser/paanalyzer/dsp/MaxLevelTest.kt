package de.flkaiser.paanalyzer.dsp

import org.junit.Test
import kotlin.math.tanh
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MaxLevelTest {

    private val settings = MaxLevelSettings(startDbfs = -24.0, stopDbfs = 0.0, stepDb = 6.0, sweepSec = 1.5)
    private val base = SweepSettings(preSilenceSec = 0.3, postSilenceSec = 0.7)

    /** Runs the whole sequence through [system] and returns the analyzer. */
    private fun run(system: (DoubleArray) -> DoubleArray, stopEarly: Boolean = false): MaxLevelAnalyzer {
        val analyzer = MaxLevelAnalyzer(settings)
        for (level in settings.steps) {
            val s = settings.sweepFor(level, base)
            val recording = SimulatedSystem.record(s, noiseDbfs = -100.0, system = system)
            val step = analyzer.add(MeasurementAnalyzer(s).analyze(recording))
            if (stopEarly && analyzer.shouldStop(step)) break
        }
        return analyzer
    }

    @Test
    fun stepsRiseToTheStopLevel() {
        assertEquals(listOf(-24.0, -18.0, -12.0, -6.0, 0.0), settings.steps)
        assertEquals(listOf(-30.0, -27.0, -24.0), MaxLevelSettings(startDbfs = -30.0, stopDbfs = -22.0, stepDb = 3.0).steps)
        val sweep = settings.sweepFor(-12.0, base)
        assertEquals(-12.0, sweep.levelDbfs)
        assertEquals(40.0, sweep.startHz)
        assertEquals(1.5, sweep.durationSec)
        assertTrue(sweep.validate().isEmpty())
    }

    @Test
    fun invalidSettingsAreReported() {
        assertTrue(MaxLevelSettings().validate().isEmpty())
        assertTrue(MaxLevelSettings(stopDbfs = 3.0).validate().isNotEmpty())
        assertTrue(MaxLevelSettings(stepDb = 0.5).validate().isNotEmpty())
        assertTrue(MaxLevelSettings(startDbfs = -60.0, stepDb = 1.0).validate().isNotEmpty())
        assertTrue(MaxLevelSettings(thdLimitPercent = 20.0).validate().isNotEmpty())
    }

    @Test
    fun linearSystemIsCleanAllTheWay() {
        val analyzer = run(SimulatedSystem.memoryless { 0.5 * it })
        val result = analyzer.result()
        assertEquals(5, result.steps.size)
        for (s in result.steps) {
            assertEquals(0.0, s.compressionDb, 0.1)
            assertTrue(s.thdPercent < 0.5, "THD ${s.thdPercent}")
            assertFalse(s.clipped)
        }
        assertEquals(0.0, result.maxCleanDbfs)
        assertNull(result.compressionStartDbfs)
        assertNull(result.distortionStartDbfs)
        assertNull(result.limitedBy)
    }

    @Test
    fun softLimiterShowsCompressionAndDistortion() {
        // tanh(3x)/3: linear for quiet signals, about 3 dB down at full scale... and beyond.
        val analyzer = run(SimulatedSystem.memoryless { tanh(3 * it) / 3 })
        val result = analyzer.result()
        val steps = result.steps
        assertEquals(0.0, steps[0].compressionDb, 0.05)
        // Compression grows with the level.
        for (i in 1 until steps.size) assertTrue(steps[i].compressionDb >= steps[i - 1].compressionDb - 0.05)
        assertTrue(steps.last().compressionDb > 3.0, "compression ${steps.last().compressionDb}")
        assertTrue(steps.last().thdPercent > steps.first().thdPercent * 10)
        assertNotNull(result.compressionStartDbfs)
        assertNotNull(result.distortionStartDbfs)
        val clean = result.maxCleanDbfs!!
        assertTrue(clean < 0.0 && clean >= -18.0, "clean $clean")
        assertNotNull(result.limitedBy)
        // A memoryless limiter compresses all ranges alike.
        val last = steps.last()
        assertEquals(last.midCompressionDb, last.lowCompressionDb, 1.0)
        assertTrue(last.maxThdPercent >= last.thdPercent)
    }

    @Test
    fun sequenceStopsEarlyOnceBeyondTheLimits() {
        val analyzer = run(SimulatedSystem.memoryless { tanh(6 * it) / 6 }, stopEarly = true)
        assertTrue(analyzer.results.size < settings.steps.size, "ran ${analyzer.results.size} steps")
        assertTrue(analyzer.shouldStop(analyzer.results.last()))
    }

    @Test
    fun clippingMicrophoneStops() {
        val analyzer = run(SimulatedSystem.memoryless { 1.5 * it })
        val result = analyzer.result()
        assertTrue(result.steps.last().clipped)
        assertTrue(analyzer.shouldStop(result.steps.last()))
        assertEquals("Microphone clipping", result.limitedBy)
    }

    @Test
    fun percentConversion() {
        assertEquals(-20.0, MaxLevelAnalyzer.percentToDb(10.0), 1e-9)
        assertEquals(-40.0, MaxLevelAnalyzer.percentToDb(1.0), 1e-9)
    }
}
