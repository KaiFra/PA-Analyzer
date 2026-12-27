package de.flkaiser.audioanalyzer.dsp

import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.tanh
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Stepped measurements in rooms that aren't quiet: noise must neither stop a series nor hide a limit. */
class StepNoiseTest {
    private val fs = 48_000

    /** Room noise with an RMS of [db] dBFS: hiss, rumble below 100 Hz and mains hum. */
    private fun roomNoise(size: Int, db: Double, seed: Long): DoubleArray {
        val random = Random(seed)
        var rumble = 0.0
        val y = DoubleArray(size) { i ->
            rumble += 0.013 * (random.nextGaussian() - rumble)
            0.3 * random.nextGaussian() + 8.0 * rumble + 0.6 * sin(2 * PI * 50 * i / fs) + 0.3 * sin(2 * PI * 150 * i / fs + 1)
        }
        val gain = 10.0.pow(db / 20) / sqrt(y.sumOf { it * it } / size)
        return DoubleArray(size) { y[it] * gain }
    }

    /** A speaker that rolls off with 12 dB per octave below [hz]. */
    private fun highPass(x: DoubleArray, hz: Double): DoubleArray {
        val w = tan(PI * hz / fs)
        val k = 1 / (1 + sqrt(2.0) * w + w * w)
        val a1 = 2 * (w * w - 1) * k
        val a2 = (1 - sqrt(2.0) * w + w * w) * k
        var x1 = 0.0
        var x2 = 0.0
        var y1 = 0.0
        var y2 = 0.0
        return DoubleArray(x.size) { i ->
            val y = k * (x[i] - 2 * x1 + x2) - a1 * y1 - a2 * y2
            x2 = x1
            x1 = x[i]
            y2 = y1
            y1 = y
            y
        }
    }

    /** One sweep step at [level] in a room with [noiseDb] of noise; [disturb] changes the recording. */
    private fun sweep(
        level: Double,
        noiseDb: Double,
        seed: Long = 1,
        rollOffHz: Double = 100.0,
        disturb: (DoubleArray) -> Unit = {},
        speaker: (DoubleArray) -> DoubleArray = { it },
    ): StepObservation {
        val s = StepSweep().sweepFor(level, SweepSettings(preSilenceSec = 0.3, postSilenceSec = 0.8))
        val plan = PlaybackPlan(s)
        val played = plan.render()
        val heard = highPass(speaker(DoubleArray(played.size) { played[it].toDouble() }), rollOffHz)
        val recording = roomNoise(plan.recordSamples, noiseDb, seed)
        for (i in heard.indices) recording[i + LATENCY] += 0.3 * heard[i]
        disturb(recording)
        val measured = MeasurementAnalyzer(s).prepare(FloatArray(recording.size) { recording[it].coerceIn(-1.0, 1.0).toFloat() })
        val result = measured.evaluate()
        return SweepSteps.observe(result, 0.0, 120.0, measured.noiseOnly(result))
    }

    /** A door: a thump with a sharp edge, [sec] after the recording started. */
    private fun door(amplitude: Double, sec: Double): (DoubleArray) -> Unit = { y ->
        val random = Random(5)
        var low = 0.0
        for (i in 0 until fs / 3) {
            low += 0.02 * (random.nextGaussian() - low)
            y[(sec * fs).toInt() + i] += amplitude * exp(-i / (0.06 * fs)) * (8 * low + 0.3 * random.nextGaussian())
        }
    }

    private fun plan(vararg limits: StepLimit) = StepPlan(startDbfs = -30.0, stopDbfs = 0.0, stepDb = 3.0, fineSteps = false, limits = limits.toList())

    @Test
    fun noiseAloneReachesNoDistortionLimit() {
        val metrics = listOf(
            StepMetric.THD, StepMetric.THD_MAX, StepMetric.H2, StepMetric.H3, StepMetric.H4, StepMetric.H5, StepMetric.RUB_BUZZ, StepMetric.RUB_BUZZ_PEAK,
        )
        for (seed in 1L..4L) {
            val o = sweep(-30.0, noiseDb = -50.0, seed)
            // A perfectly linear speaker reads 10 % and more...
            assertTrue(o.metrics.getValue(StepMetric.THD) > 10.0, "THD ${o.metrics[StepMetric.THD]}")
            assertTrue(o.metrics.getValue(StepMetric.THD_MAX) > 30.0)
            // ...but none of it counts.
            for (m in metrics) assertTrue(o.certain(m) < 1.0, "$m ${o.certain(m)}")
            val series = StepSeries(plan(StepLimit(StepMetric.THD, 5.0), StepLimit(StepMetric.H2, 3.0), StepLimit(StepMetric.THD_MAX, 5.0)))
            val point = series.add(o)
            assertNull(series.stop)
            assertTrue(StepMetric.THD in point.inNoise)
            // Noise near a limit doesn't make the steps finer either.
            assertEquals(-28.0, StepSeries(series.plan.copy(stepDb = 2.0, fineSteps = true)).also { it.add(o) }.nextLevel())
        }
    }

    @Test
    fun theLimitIsFoundInNoiseWhereItIsInSilence() {
        val limit = 0.25
        val speaker: (DoubleArray) -> DoubleArray = { x -> DoubleArray(x.size) { limit * tanh(1.6 * x[it] / limit) / 1.6 } }
        fun firstOver(noiseDb: Double): Double? {
            val series = StepSeries(plan(StepLimit(StepMetric.THD, 10.0)).copy(startDbfs = -21.0))
            while (true) {
                val level = series.nextLevel() ?: break
                series.add(sweep(level, noiseDb, speaker = speaker))
            }
            return series.stop?.step?.levelDbfs
        }
        val quiet = assertNotNull(firstOver(-90.0))
        assertEquals(quiet, firstOver(-60.0))
    }

    @Test
    fun aRattleIsFoundAlthoughTheBassReadsHigherFromNoise() {
        // Ticks once per cycle from 200 to 800 Hz; the bass below 150 Hz comes out far too quiet for the noise.
        val sweep = ExpSweep.from(StepSweep().sweepFor(-12.0, SweepSettings(preSilenceSec = 0.3)))
        val from = ((0.3 + sweep.timeAt(200.0)) * fs).toInt()
        val to = ((0.3 + sweep.timeAt(800.0)) * fs).toInt()
        val rattle: (DoubleArray) -> DoubleArray = { x ->
            val y = x.copyOf()
            for (i in from until to) if (x[i - 1] < 0.1 && x[i] >= 0.1) y[i] += 0.03
            y
        }
        val clean = sweep(-12.0, noiseDb = -55.0, rollOffHz = 150.0)
        val rattling = sweep(-12.0, noiseDb = -55.0, rollOffHz = 150.0, speaker = rattle)
        val limit = StepLimit(StepMetric.RUB_BUZZ_PEAK, dbToPercent(-30.0))
        assertNull(StepSeries(plan(limit)).also { it.add(clean) }.stop)
        // The highest reading of the clean speaker, from noise, is above the rattle: it must not hide it.
        assertTrue(clean.metrics.getValue(StepMetric.RUB_BUZZ_PEAK) > rattling.metrics.getValue(StepMetric.RUB_BUZZ_PEAK))
        assertEquals(StepMetric.RUB_BUZZ_PEAK, StepSeries(plan(limit)).also { it.add(rattling) }.stop?.metric)
    }

    @Test
    fun theWorstValueIsTheOneAboveItsOwnNoise() {
        val db = doubleArrayOf(-10.0, -25.0, -40.0, Double.NaN)
        val worst = SweepSteps.worstOf(db, doubleArrayOf(-12.0, -45.0, -50.0, -60.0), marginDb = 6.0)
        assertEquals(dbToPercent(-25.0), worst.percent, 1e-9)
        assertTrue(worst.certain)
        // All in the noise: the highest is shown, but it doesn't count.
        val noise = SweepSteps.worstOf(db, doubleArrayOf(-12.0, -26.0, -41.0, -60.0), marginDb = 6.0)
        assertEquals(dbToPercent(-10.0), noise.percent, 1e-9)
        assertFalse(noise.certain)
        // Unknown noise: the value counts.
        assertTrue(SweepSteps.worstOf(db, null, 6.0).certain)
        assertTrue(SweepSteps.worstOf(db, DoubleArray(4) { Double.NaN }, 6.0).certain)
    }

    @Test
    fun aDoorOrADropoutIsRecognisedAndAnOrdinaryStepIsNot() {
        val limits = plan(StepLimit(StepMetric.RUB_BUZZ_PEAK, dbToPercent(-30.0)), StepLimit(StepMetric.THD, 10.0))
        val series = StepSeries(limits)
        assertFalse(series.disturbed(1, sweep(-15.0, -65.0)))
        assertTrue(series.disturbed(1, sweep(-15.0, -65.0, disturb = door(0.1, 1.2))))
        series.add(sweep(-15.0, -65.0))
        assertFalse(series.disturbed(2, sweep(-12.0, -65.0, seed = 2)))
        assertTrue(series.disturbed(2, sweep(-12.0, -65.0, seed = 2, disturb = door(0.1, 1.2))))
        // A quieter one, seen because it reaches a limit.
        val quiet = sweep(-12.0, -65.0, seed = 2, disturb = door(0.03, 1.2))
        assertNotNull(StepSeries(limits).also { it.add(quiet) }.stop)
        assertTrue(series.disturbed(2, quiet))
        // A tenth of a second is missing.
        val dropout = sweep(-12.0, -65.0, seed = 2, disturb = { y -> y.fill(0.0, (1.4 * fs).toInt(), (1.5 * fs).toInt()) })
        assertTrue(series.disturbed(2, dropout))
    }

    @Test
    fun aRealLimitIsNotTakenForADisturbance() {
        val speaker: (DoubleArray) -> DoubleArray = { x -> DoubleArray(x.size) { 0.25 * tanh(4 * x[it]) } }
        val series = StepSeries(plan(StepLimit(StepMetric.THD, 10.0), StepLimit(StepMetric.COMPRESSION, 3.0)).copy(startDbfs = -24.0))
        while (true) {
            val level = series.nextLevel() ?: break
            val number = series.points.size + 1
            val o = sweep(level, -65.0, seed = number.toLong(), speaker = speaker)
            assertFalse(series.disturbed(number, o), "step $number")
            series.add(o)
        }
        assertNotNull(series.stop)
    }

    private fun step(snrDb: Double, gainDb: Double = 0.0, level: Double = -27.0) =
        StepObservation(level, 0.0, doubleArrayOf(100.0, 1_000.0, 5_000.0), DoubleArray(3) { gainDb }, emptyMap(), inputPeakDbfs = -20.0, snrDb = snrDb, excessNoiseDb = 20.0)

    @Test
    fun aDisturbedStepIsMeasuredAgainUntilItIsCleanOrStaysTheSame() {
        val series = StepSeries(plan(StepLimit(StepMetric.COMPRESSION, 3.0)))
        series.add(StepObservation(-30.0, 0.0, doubleArrayOf(100.0, 1_000.0, 5_000.0), DoubleArray(3), emptyMap(), inputPeakDbfs = -20.0, snrDb = 60.0))
        fun tries() = StepTries<StepObservation>(series, 2) { it }
        // Undisturbed: taken at once.
        val good = step(61.0)
        assertSame(good, tries().add(good))
        // A burst, then a clean one.
        val burst = step(40.0)
        with(tries()) {
            assertNull(add(burst))
            assertSame(good, add(good))
        }
        // It got louder and stays so: the second try confirms the first, the better one is kept.
        val again = step(41.0)
        with(tries()) {
            assertNull(add(burst))
            assertSame(again, add(again))
        }
        // Different every time: the caller takes the best after the last try.
        val third = step(47.0)
        with(tries()) {
            assertNull(best)
            assertNull(add(burst))
            assertNull(add(third))
            assertNull(add(step(30.0)))
            assertSame(third, best)
        }
        // A measurement without a noise estimate is never repeated.
        val unknown = step(Double.NaN)
        assertSame(unknown, tries().add(unknown))
    }

    @Test
    fun aRecordingWithoutTheSweepIsUseless() {
        val s = StepSweep().sweepFor(-20.0, SweepSettings(preSilenceSec = 0.3, postSilenceSec = 0.8))
        val plan = PlaybackPlan(s)
        fun result(latency: Int, gain: Double): MeasurementResult {
            val played = plan.render()
            val y = roomNoise(plan.recordSamples, -60.0, 3)
            for (i in played.indices) if (i + latency < y.size) y[i + latency] += gain * played[i]
            return MeasurementAnalyzer(s).analyze(FloatArray(y.size) { y[it].toFloat() })
        }
        assertNull(result(LATENCY, 0.3).problem)
        assertEquals(SweepProblem.NO_SWEEP, result(LATENCY, 0.0).problem)
        // Arrives so late that its end is missing.
        assertEquals(SweepProblem.CUT_OFF, result((3.6 * fs).toInt(), 0.3).problem)
        // Late, but complete.
        assertNull(result((2.4 * fs).toInt(), 0.3).problem)
    }

    private val multitone = MultitoneSettings(periodSec = 0.7, averages = 2, tonesPerOctave = 3, crestFactorDb = 12.0)

    private fun multitone(level: Double, noiseDb: Double, seed: Long = 1, disturb: (DoubleArray) -> Unit = {}, speaker: (DoubleArray) -> DoubleArray = { it }): StepObservation {
        val signal = MultitoneSignal(multitone.copy(levelDbfs = level))
        val playback = MultitonePlayback(signal)
        val played = playback.render()
        val heard = highPass(speaker(DoubleArray(played.size) { played[it].toDouble() }), 100.0)
        val recording = roomNoise(playback.recordSamples, noiseDb, seed)
        for (i in heard.indices) recording[i + LATENCY] += 0.3 * heard[i]
        disturb(recording)
        return MultitoneSteps.observe(MultitoneAnalyzer(signal).analyze(FloatArray(recording.size) { recording[it].toFloat() }), level, 0.0, 120.0)
    }

    @Test
    fun aMultitoneInNoiseReachesNoLimitButADisturbanceIsSeen() {
        val quiet = multitone(-36.0, noiseDb = -55.0)
        assertTrue(quiet.metrics.getValue(StepMetric.MULTITONE_DISTORTION_MAX) > 10.0)
        assertTrue(quiet.certain(StepMetric.MULTITONE_DISTORTION_MAX) < 1.0)
        assertTrue(quiet.certain(StepMetric.MULTITONE_DISTORTION) < 1.0)
        val series = StepSeries(plan(StepLimit(StepMetric.MULTITONE_DISTORTION, 10.0)), StepKind.MULTITONE)
        assertFalse(series.disturbed(1, quiet))
        series.add(quiet)
        assertNull(series.stop)
        assertFalse(series.disturbed(2, multitone(-33.0, -55.0, seed = 2)))
        // Both in the tone's analysed periods: it starts after the silence (2 s) and the first period.
        assertTrue(series.disturbed(2, multitone(-33.0, -55.0, seed = 2, disturb = door(0.3, 3.2))))
        assertTrue(series.disturbed(2, multitone(-33.0, -55.0, seed = 2, disturb = { y -> y.fill(0.0, (3.2 * fs).toInt(), (3.4 * fs).toInt()) })))
    }

    private companion object {
        const val LATENCY = 4_800
    }
}
