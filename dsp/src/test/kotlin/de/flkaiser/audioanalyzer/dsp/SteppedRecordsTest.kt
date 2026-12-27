package de.flkaiser.audioanalyzer.dsp

import org.junit.Test
import kotlin.math.tanh
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SteppedRecordsTest {

    private val sweep = StepSweep(startHz = 40.0, endHz = 16_000.0, sweepSec = 1.0)
    private val base = SweepSettings(preSilenceSec = 0.2, postSilenceSec = 0.5)

    /** A series of sweeps through a soft limiter, as the app would run it. */
    private fun series(plan: StepPlan): Pair<StepSeries, List<MeasurementResult>> {
        val series = StepSeries(plan, StepKind.SWEEP)
        val results = ArrayList<MeasurementResult>()
        var t = 0.0
        while (true) {
            val level = series.nextLevel() ?: break
            val s = sweep.sweepFor(level, base)
            val r = MeasurementAnalyzer(s).analyze(SimulatedSystem.record(s, noiseDbfs = -100.0, system = SimulatedSystem.memoryless { tanh(4 * it) / 4 }))
            results += r
            series.add(SweepSteps.observe(r, t, 120.0))
            t += 30.0
        }
        return series to results
    }

    @Test
    fun levelSeriesIsOneRecordWithSummaryAndStepCurves() {
        val plan = StepPlan(startDbfs = -24.0, stopDbfs = 0.0, stepDb = 6.0, fineSteps = false)
        val (series, results) = series(plan)
        val summary = series.summary()
        val steps = results.mapIndexed { i, r -> StepData.sweep(r, "Top L, step ${i + 1}", 1_000L) }
        val record = SteppedRecords.from(summary, plan, StepKind.SWEEP, steps, "Top L", 1_000L, listOf(SetupEntry("Sample rate", "48000 Hz")))

        assertEquals(MeasurementType.STEPPED, record.type)
        assertEquals(MeasurementType.STEPPED, MeasurementType.of("stepped"))
        val compression = assertNotNull(record.curve("compression"))
        assertEquals(ResultAxis.DRIVE_LEVEL, compression.quantity.axis)
        assertContentEquals(summary.points.map { it.levelDbfs }.toDoubleArray(), compression.x)
        assertEquals(0, compression.step)
        assertTrue(compression.primary)
        assertEquals(Quantity.DISTORTION_PER_STEP, record.curve("thd")!!.quantity)

        // Each step: response and THD over frequency, numbered from 1, never drawn by default.
        val n = summary.points.size
        for (i in 1..n) {
            val fundamental = assertNotNull(record.curve("step$i.fundamental"))
            assertEquals(i, fundamental.step)
            assertEquals(Quantity.LEVEL, fundamental.quantity)
            assertTrue(!fundamental.primary)
            assertEquals(Quantity.DISTORTION, record.curve("step$i.thd")!!.quantity)
            // The data file opens as a frequency response again.
            val doc = MeasurementFile.read(record.attachment(SteppedRecords.stepFile(i))!!.toString(Charsets.UTF_8))
            assertEquals(results[i - 1].settings.levelDbfs, doc.result.settings.levelDbfs)
        }
        assertEquals("step01.csv", SteppedRecords.stepFile(1))
        assertEquals(n.toDouble(), record.value("steps")!!.value)
        assertEquals(summary.lastClean!!.levelDbfs, record.value("max_clean")!!.value)
        assertTrue(record.value("stopped_by")!!.text!!.startsWith(summary.stop!!.metric!!.label))
        assertNotNull(record.value("reached_${summary.stop!!.metric!!.name.lowercase()}"))
        assertTrue(record.setup.any { it.label == "Stepping" && it.value.startsWith("Level -24.0 to 0.0 dBFS") })
        assertTrue(record.setup.any { it.label == "Sample rate" })
    }

    @Test
    fun repeatedRunsRunOverTime() {
        val plan = StepPlan(parameter = StepParameter.REPEAT, repeatLevelDbfs = -20.0, repeats = 3, pauseSec = 30.0)
        val (series, results) = series(plan)
        val record = SteppedRecords.from(series.summary(), plan, StepKind.SWEEP, results.map { StepData.sweep(it, "x", 0L) }, "Heat", 0L, emptyList())
        val compression = record.curve("compression")!!
        assertEquals(Quantity.COMPRESSION_OVER_TIME, compression.quantity)
        assertEquals(ResultAxis.TIME, compression.quantity.axis)
        assertContentEquals(doubleArrayOf(0.0, 30.0, 60.0), compression.x)
        assertEquals("All steps measured, no limit reached", record.value("stopped_by")!!.text)
        assertNotNull(record.value("final_compression"))
        assertEquals(null, record.value("max_clean"))
    }

    @Test
    fun aSeriesThatBrokeOffIsNotSavedAsComplete() {
        val plan = StepPlan(startDbfs = -30.0, stopDbfs = -12.0, stepDb = 6.0, fineSteps = false)
        val series = StepSeries(plan)
        val s = sweep.sweepFor(-30.0, base)
        val r = MeasurementAnalyzer(s).analyze(SimulatedSystem.record(s, noiseDbfs = -100.0, system = SimulatedSystem.memoryless { 0.5 * it }))
        series.add(SweepSteps.observe(r, 0.0, 120.0))
        fun ending(interrupted: String?) =
            SteppedRecords.from(series.summary(), plan, StepKind.SWEEP, listOf(StepData.sweep(r, "x", 0L)), "Cut", 0L, emptyList(), interrupted).value("stopped_by")!!.text
        assertEquals("Ended early after 1 step: stopped by hand", ending("stopped by hand"))
        assertEquals("Ended early after 1 step", ending(null))
    }
}
