package de.flkaiser.audioanalyzer

import de.flkaiser.audioanalyzer.dsp.StepKind
import de.flkaiser.audioanalyzer.dsp.StepParameter
import de.flkaiser.audioanalyzer.dsp.StepPlan
import de.flkaiser.audioanalyzer.dsp.StepSweep
import de.flkaiser.audioanalyzer.tools.steps.SteppedSettings
import de.flkaiser.audioanalyzer.tools.steps.thinLabels
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SteppedTest {

    /** Labels 30 px wide, 10 px per dB. */
    private fun kept(values: List<Double>) =
        thinLabels(values.map { it to it }, { (it * 10).toFloat() }, { 30f }, gap = 4f).map { it.first }

    @Test
    fun axisLabelsThatWouldTouchAreLeftOut() {
        // 6 dB apart: all fit.
        assertEquals(listOf(-24.0, -18.0, -12.0, -6.0, 0.0), kept(listOf(-24.0, -18.0, -12.0, -6.0, 0.0)))
        // The finer steps near the limit (-14, -12) would overlap; the stop level always stays.
        assertEquals(listOf(-20.0, -16.0, -12.0), kept(listOf(-20.0, -18.0, -16.0, -14.0, -12.0)))
        assertEquals(listOf(-24.0, -18.0, -14.0), kept(listOf(-24.0, -18.0, -15.0, -14.0)))
        // A label just before the stop level gives way to it.
        assertEquals(listOf(-24.0, -15.0), kept(listOf(-24.0, -18.0, -16.0, -15.0)))
        assertEquals(listOf(-3.0), kept(listOf(-3.0)))
    }

    @Test
    fun aSeriesGoesOnOnlyWithTheSameSignal() {
        val s = SteppedSettings(plan = StepPlan(startDbfs = -30.0, stopDbfs = -6.0, stepDb = 3.0), sweep = StepSweep(sweepSec = 2.0))
        // Limits, stop level and step size may change.
        assertTrue(s.canContinue(s.copy(plan = s.plan.copy(stopDbfs = 0.0, stepDb = 2.0))))
        assertTrue(s.canContinue(s.copy(multitone = s.multitone.copy(levelDbfs = -20.0))))
        // The multitone's signal doesn't matter for a sweep.
        assertTrue(s.canContinue(s.copy(multitone = s.multitone.copy(periodSec = 2.7))))
        // Another signal would mix two measurements in one series.
        assertFalse(s.canContinue(s.copy(sweep = s.sweep.copy(sweepSec = 4.0))))
        assertFalse(s.canContinue(s.copy(kind = StepKind.MULTITONE)))
        assertFalse(s.canContinue(s.copy(plan = s.plan.copy(parameter = StepParameter.REPEAT))))
    }
}
