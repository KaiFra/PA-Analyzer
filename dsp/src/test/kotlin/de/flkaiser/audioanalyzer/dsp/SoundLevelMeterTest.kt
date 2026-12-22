package de.flkaiser.audioanalyzer.dsp

import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SoundLevelMeterTest {

    private val fs = 48_000

    private fun tone(frequency: Double, amplitude: Double, seconds: Double) =
        FloatArray((seconds * fs).toInt()) { (amplitude * sin(2 * PI * frequency * it / fs)).toFloat() }

    private fun SoundLevelMeter.feed(signal: FloatArray): List<LevelReading> {
        val out = mutableListOf<LevelReading>()
        var i = 0
        while (i < signal.size) {
            val n = minOf(480, signal.size - i)
            out += process(signal, i, n)
            i += n
        }
        return out
    }

    @Test
    fun fullScaleSineReadsTheCalibrationOffset() {
        val meter = SoundLevelMeter(fs, LevelCalibration(offsetDb = 120.0))
        val last = meter.feed(tone(1000.0, 1.0, 2.0)).last()
        assertEquals(120.0, last.laDb, 0.05)
        assertEquals(120.0, last.lcDb, 0.05)
        assertEquals(120.0, last.lzDb, 0.05)
        assertEquals(120.0, last.laeqDb, 0.05)
        assertEquals(0.0, last.inputPeakDbfs, 0.01)
    }

    @Test
    fun levelFollowsAmplitude() {
        val meter = SoundLevelMeter(fs, LevelCalibration(offsetDb = 100.0))
        val last = meter.feed(tone(1000.0, 0.01, 2.0)).last()
        assertEquals(60.0, last.laeqDb, 0.05)
    }

    @Test
    fun aWeightingAttenuatesLowFrequencies() {
        val meter = SoundLevelMeter(fs, LevelCalibration(offsetDb = 100.0))
        val last = meter.feed(tone(100.0, 0.1, 3.0)).last()
        assertEquals(80.0 + FrequencyWeighting.A.analogDb(100.0), last.laeqDb, 0.3)
        assertEquals(80.0 + FrequencyWeighting.C.analogDb(100.0), last.lceqDb, 0.2)
        assertEquals(80.0, last.lzDb, 0.3)
    }

    @Test
    fun readingsComeEveryInterval() {
        val meter = SoundLevelMeter(fs, intervalMs = 125)
        val readings = meter.feed(tone(1000.0, 0.1, 1.0))
        assertEquals(8, readings.size)
        for (r in readings) assertEquals(0.125, r.durationSec, 1e-9)
        assertEquals(1.0, readings.last().timeSec, 1e-9)
    }

    @Test
    fun fastRespondsQuickerThanSlow() {
        // 0.2 s tone burst after silence: Fast nearly reaches the steady level, Slow stays far below.
        val burst = FloatArray(fs) + tone(1000.0, 1.0, 0.2)
        val fast = SoundLevelMeter(fs, LevelCalibration(100.0), TimeWeighting.FAST, intervalMs = 50).feed(burst).maxOf { it.lafMaxDb }
        val slow = SoundLevelMeter(fs, LevelCalibration(100.0), TimeWeighting.SLOW, intervalMs = 50).feed(burst).maxOf { it.lafMaxDb }
        assertTrue(fast > 99.0, "fast $fast")
        assertEquals(100.0 + 10 * log10(1 - kotlin.math.exp(-0.2)), slow, 0.3)
    }

    @Test
    fun fastDecaysWithThirtyFiveDecibelsPerSecond() {
        // IEC 61672-1: Fast decays at about 34.7 dB/s, Slow at 4.3 dB/s.
        val signal = tone(1000.0, 1.0, 1.0) + FloatArray(fs / 2)
        val readings = SoundLevelMeter(fs, LevelCalibration(100.0), TimeWeighting.FAST, intervalMs = 100).feed(signal)
        val atEnd = readings.first { it.timeSec >= 1.0 - 1e-9 }.laDb
        val later = readings.first { it.timeSec >= 1.2 - 1e-9 }.laDb
        assertEquals(34.7 * 0.2, atEnd - later, 0.3)
    }

    @Test
    fun cPeakOfASineReadsLikeItsLevel() {
        // Levels are referred to a sine, so a sine's C peak reads the same as its level.
        val meter = SoundLevelMeter(fs, LevelCalibration(offsetDb = 100.0))
        val last = meter.feed(tone(1000.0, 0.5, 1.0)).last()
        assertEquals(100.0 + 20 * log10(0.5), last.lcPeakDb, 0.1)
        // The onset transient of the filter may overshoot a little; the maximum keeps it.
        assertTrue(last.lcPeakMaxDb >= last.lcPeakDb && last.lcPeakMaxDb < last.lcPeakDb + 1.0)
    }

    @Test
    fun totalLeqIsTheEnergyAverage() {
        val meter = SoundLevelMeter(fs, LevelCalibration(100.0))
        val signal = tone(1000.0, 1.0, 1.0) + tone(1000.0, 0.1, 1.0)
        val last = meter.feed(signal).last()
        val expected = 10 * log10((10.0.pow(10.0) + 10.0.pow(8.0)) / 2)
        assertEquals(expected, last.laeqTotalDb, 0.1)
        meter.resetTotals()
        assertEquals(80.0, meter.feed(tone(1000.0, 0.1, 1.0)).last().laeqTotalDb, 0.1)
    }

    @Test
    fun pinkishNoiseLevelsAreConsistent() {
        val random = Random(3)
        val noise = FloatArray(2 * fs) { (0.1 * random.nextGaussian()).toFloat() }
        val r = SoundLevelMeter(fs, LevelCalibration(100.0)).feed(noise).last()
        // White noise: Z = 20·log10(0.1·√2) + 100; A and C weightings take energy away.
        assertEquals(100.0 + 20 * log10(0.1 * kotlin.math.sqrt(2.0)), r.lzDb, 0.5)
        assertTrue(r.laDb < r.lzDb && r.lcDb < r.lzDb)
    }

    @Test
    fun calibrationShiftsToTheReference() {
        val cal = LevelCalibration(120.0)
        val calibrated = cal.calibratedTo(currentReadingDb = 90.0, referenceDb = 94.0)
        assertEquals(124.0, calibrated.offsetDb, 1e-12)
        assertTrue(calibrated.calibrated)
        assertEquals(124.0, calibrated.levelOfPeak(1.0), 1e-9)
        assertEquals(94.0, calibrated.levelOfMeanSquare(0.5 * 10.0.pow(-30.0 / 10)), 1e-9)
    }

    @Test
    fun energyAverageIgnoresMissingValues() {
        assertEquals(10 * log10((1e9 + 1e7) / 2), energyAverageDb(doubleArrayOf(90.0, 70.0, Double.NaN)), 1e-9)
        assertEquals(10 * log10((3 * 1e9 + 1e7) / 4), energyAverageDb(doubleArrayOf(90.0, 70.0), doubleArrayOf(3.0, 1.0)), 1e-9)
        assertTrue(energyAverageDb(doubleArrayOf()).isNaN())
    }
}
