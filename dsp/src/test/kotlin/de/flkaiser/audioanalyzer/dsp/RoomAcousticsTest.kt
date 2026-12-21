package de.flkaiser.audioanalyzer.dsp

import org.junit.Test
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.sqrt
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RoomAcousticsTest {

    private fun assertNear(expected: Double, actual: Double, relative: Double, what: String) {
        assertTrue(abs(actual - expected) <= relative * expected, "$what: expected $expected ± ${relative * 100}%, was $actual")
    }

    @Test
    fun octaveBandFilterIsHalfPowerAtTheBandEdges() {
        val c = 1000.0
        assertEquals(1.0, RoomAcoustics.bandPower(c, c), 1e-12)
        assertEquals(0.5, RoomAcoustics.bandPower(c * sqrt(2.0), c), 1e-12)
        assertEquals(0.5, RoomAcoustics.bandPower(c / sqrt(2.0), c), 1e-12)
        assertTrue(RoomAcoustics.bandPower(2 * c, c) < 0.02, "one octave away is at least 17 dB down")
    }

    @Test
    fun exactCentresAreBaseTwo() {
        assertEquals(62.5, RoomAcoustics.exactCenter(63), 1e-9)
        assertEquals(125.0, RoomAcoustics.exactCenter(125), 1e-9)
        assertEquals(8000.0, RoomAcoustics.exactCenter(8000), 1e-9)
    }

    @Test
    fun aPerfectImpulseHasZeroDbInEveryBand() {
        val h = DoubleArray(48_000).also { it[100] = 1.0 }
        val analysis = RoomAcoustics.analyze(ImpulseResponse(h, 48_000, 100))
        assertEquals(RoomAcoustics.OCTAVE_BANDS, analysis.bands.keys.toList())
        for ((band, m) in analysis.bands) assertEquals(0.0, m.levelDb, 0.3, "level at $band Hz")
        assertEquals(0.0, analysis.broadband.levelDb, 0.3)
    }

    @Test
    fun levelFollowsTheGain() {
        val h = DoubleArray(48_000).also { it[100] = 0.5 }
        val analysis = RoomAcoustics.analyze(ImpulseResponse(h, 48_000, 100))
        assertEquals(-6.02, analysis.broadband.levelDb, 0.3)
        assertEquals(-6.02, analysis.bands.getValue(1000).levelDb, 0.3)
    }

    @Test
    fun bandsOutsideTheSweptRangeAreLeftOut() {
        val h = DoubleArray(48_000).also { it[100] = 1.0 }
        val analysis = RoomAcoustics.analyze(ImpulseResponse(h, 48_000, 100), lowHz = 100.0, highHz = 5_000.0)
        assertEquals(listOf(250, 500, 1000, 2000), analysis.bands.keys.toList())
    }

    @Test
    fun reverberationTimeOfAnExponentialDecay() {
        for (rt in listOf(0.4, 1.0, 2.5)) {
            val ir = SimulatedRoom.impulseResponse(rt60 = rt, lengthSec = 2.0 * rt + 0.5, reverbDb = 20.0)
            val m = RoomAcoustics.analyze(ir).broadband
            assertNear(rt, m.t20, 0.05, "T20 for RT $rt")
            assertNear(rt, m.t30, 0.05, "T30 for RT $rt")
            assertNear(rt, m.edt, 0.1, "EDT for RT $rt")
        }
    }

    @Test
    fun noiseFloorIsDetectedAndCompensated() {
        // The tail meets a noise floor 55 dB below the direct sound after about half a second.
        val ir = SimulatedRoom.impulseResponse(rt60 = 1.2, lengthSec = 3.0, noiseDb = -75.0, reverbDb = 0.0)
        val m = RoomAcoustics.analyze(ir).broadband
        assertNear(1.2, m.t20, 0.06, "T20 with noise")
        assertNear(1.2, m.t30, 0.08, "T30 with noise")
        assertTrue(m.dynamicRangeDb in 35.0..70.0, "dynamic range ${m.dynamicRangeDb}")

        // Without truncation the noise would flatten the end of the decay curve.
        val energy = DoubleArray(ir.samples.size) { ir.samples[it] * ir.samples[it] }
        val naive = RoomAcoustics.schroeder(energy, ir.peakIndex, truncation = null)
        val slope = RoomAcoustics.decaySlope(naive, -5.0, -35.0)
        val naiveT30 = if (slope == null) Double.POSITIVE_INFINITY else -60.0 / slope / 48_000
        assertTrue(abs(naiveT30 - 1.2) > abs(m.t30 - 1.2), "Lundeby beats plain integration ($naiveT30 vs ${m.t30})")
    }

    @Test
    fun tooLittleDynamicRangeGivesNoT30() {
        val ir = SimulatedRoom.impulseResponse(rt60 = 1.0, lengthSec = 2.0, noiseDb = -45.0)
        val m = RoomAcoustics.analyze(ir).broadband
        assertTrue(m.t30.isNaN(), "T30 needs 35 dB + margin, was ${m.t30}")
    }

    @Test
    fun pureNoiseGivesNoDecay() {
        val random = java.util.Random(3)
        val h = DoubleArray(48_000) { random.nextGaussian() * 1e-3 }
        val m = RoomAcoustics.analyze(ImpulseResponse(h, 48_000, 10)).broadband
        assertTrue(m.t20.isNaN() || m.t20 < 0.05, "no reverberation in white noise, was ${m.t20}")
    }

    @Test
    fun differentReverberationPerBand() {
        val rts = mapOf(125 to 2.0, 250 to 1.6, 500 to 1.2, 1000 to 1.0, 2000 to 0.8, 4000 to 0.6)
        // A diffuse decay fluctuates by some percent between realizations, so average three.
        // Octave filters overlap: a band's late decay picks up some of its slower neighbour.
        val analyses = (1L..3L).map { RoomAcoustics.analyze(SimulatedRoom.withBands(rts, lengthSec = 4.5, reverbDb = 20.0, seed = it)) }
        for ((band, rt) in rts) {
            assertNear(rt, analyses.map { it.bands.getValue(band).t30 }.average(), 0.12, "T30 at $band Hz")
            assertNear(rt, analyses.map { it.bands.getValue(band).t20 }.average(), 0.15, "T20 at $band Hz")
        }
        assertNear(1.1, analyses.map { a -> a.mid { it.t30 } }.average(), 0.12, "T30 mid")
    }

    @Test
    fun clarityAndDefinitionOfAnExponentialDecay() {
        val rt = 1.0
        val ir = SimulatedRoom.impulseResponse(rt60 = rt, lengthSec = 2.5, reverbDb = 40.0, directMs = 1.0)
        val m = RoomAcoustics.analyze(ir).broadband
        // Energy decays as e^(-k t) with k = 6 ln 10 / RT.
        val k = 6.0 * ln(10.0) / rt
        val c80 = 10.0 * log10((1 - exp(-k * 0.08)) / exp(-k * 0.08))
        val c50 = 10.0 * log10((1 - exp(-k * 0.05)) / exp(-k * 0.05))
        assertEquals(c80, m.c80, 0.5)
        assertEquals(c50, m.c50, 0.5)
        assertEquals(1 - exp(-k * 0.05), m.d50, 0.03)
    }

    @Test
    fun strongDirectSoundShortensTheEarlyDecayAndRaisesClarity() {
        val dry = RoomAcoustics.analyze(SimulatedRoom.impulseResponse(rt60 = 1.0, reverbDb = -10.0)).broadband
        val wet = RoomAcoustics.analyze(SimulatedRoom.impulseResponse(rt60 = 1.0, reverbDb = 10.0)).broadband
        assertTrue(dry.edt < wet.edt, "EDT near the speaker ${dry.edt} < far away ${wet.edt}")
        assertTrue(dry.c80 > wet.c80 + 5, "C80 near ${dry.c80} far ${wet.c80}")
        assertNear(1.0, dry.t30, 0.1, "T30 doesn't depend on the direct sound")
    }

    @Test
    fun reverberationFromASweepMeasurement() {
        val rt = 0.8
        val fs = 48_000
        val room = SimulatedRoom.impulseResponse(rt60 = rt, fs = fs, lengthSec = 1.6, reverbDb = 5.0)
        val settings = SweepSettings(durationSec = 3.0, postSilenceSec = 2.0, levelDbfs = -12.0)
        val recording = SimulatedSystem.record(settings, noiseDbfs = -90.0, system = SimulatedRoom.convolving(room))
        val ir = MeasurementAnalyzer(settings).prepare(recording).impulseResponse()
        val analysis = RoomAcoustics.analyze(ir, settings.startHz, settings.endHz)
        assertNear(rt, analysis.mid { it.t20 }, 0.08, "T20 mid")
        assertNear(rt, analysis.bands.getValue(4000).t20, 0.1, "T20 at 4 kHz")
        assertTrue(ir.durationSec > 2.0, "IR long enough for the decay: ${ir.durationSec}")
    }
}
