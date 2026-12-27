package de.flkaiser.audioanalyzer

import de.flkaiser.audioanalyzer.dsp.EqFilter
import de.flkaiser.audioanalyzer.dsp.FilterType
import de.flkaiser.audioanalyzer.mixer.MixerEq
import de.flkaiser.audioanalyzer.mixer.MixerModel
import de.flkaiser.audioanalyzer.mixer.MixerSendResult
import de.flkaiser.audioanalyzer.mixer.MixerTarget
import de.flkaiser.audioanalyzer.tools.mixer.MixerConnection
import de.flkaiser.audioanalyzer.tools.mixer.sendReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the dialog says after sending: only confirmed settings count as sent. */
class MixerSendReportTest {

    private val wing = MixerConnection(MixerModel.WING, "10.0.0.5", MixerConnection.MAIN, number = 7, main = 2)
    private val plan = MixerEq.plan(wing.model, wing.target, listOf(EqFilter(FilterType.PEAK, 1_000.0, -3.0, 2.0)))

    @Test
    fun onlyConfirmedSettingsAreASuccess() {
        assertEquals("No answer from 10.0.0.5:2223. Nothing was sent." to false, sendReport(null, plan, wing))
        val (done, ok) = sendReport(MixerSendResult("FOH wing-rack", emptyList()), plan, wing)
        assertTrue(ok)
        assertEquals("Main 2 of FOH wing-rack confirmed all ${plan.all.size} settings.", done)
        val (partly, partlyOk) = sendReport(MixerSendResult("FOH wing-rack", plan.all.take(1)), plan, wing)
        assertFalse(partlyOk)
        assertTrue(partly, partly.contains("did not confirm 1 of ${plan.all.size} settings: eq/mdl."))
    }

    @Test
    fun onlyTheWingHasNumberedMains() {
        assertEquals(MixerTarget.Main(2), wing.target)
        assertTrue(wing.numbered)
        assertEquals(MixerTarget.Main(3), wing.withTargetNumber(3).target)
        // The number of a bus or channel is not the number of a main.
        val bus = wing.copy(targetKind = MixerConnection.BUS)
        assertEquals(MixerTarget.Bus(7), bus.target)
        assertEquals(MixerTarget.Main(2), bus.withTargetNumber(12).copy(targetKind = MixerConnection.MAIN).target)
        val xAir = MixerConnection(MixerModel.X_AIR, number = 9, main = 3)
        assertEquals(MixerTarget.Main(), xAir.target)
        assertFalse(xAir.numbered)
    }
}
