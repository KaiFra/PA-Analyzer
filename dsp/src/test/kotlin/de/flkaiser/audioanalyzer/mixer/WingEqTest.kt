package de.flkaiser.audioanalyzer.mixer

import de.flkaiser.audioanalyzer.dsp.EqFilter
import de.flkaiser.audioanalyzer.dsp.FilterType
import de.flkaiser.audioanalyzer.dsp.HighPassSuggestion
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The mapping to the WING's bands, against the addresses and ranges of the "WING Remote Protocols" document. */
class WingEqTest {

    private fun bell(hz: Double, db: Double, q: Double = 2.0) = EqFilter(FilterType.PEAK, hz, db, q)

    private fun plan(target: MixerTarget, filters: List<EqFilter>, highPass: Double? = null) =
        MixerEq.plan(MixerModel.WING, target, filters, highPass?.let { HighPassSuggestion(it) })

    /** The values the mixer ends up with: the last message to an address wins. */
    private fun MixerEqPlan.values() = messages.associate { it.address to it.arguments.single() }

    @Test
    fun addressesAndNumbers() {
        val wing = MixerModel.WING
        assertEquals(2_223, wing.port)
        assertEquals("/ch/7", wing.prefix(MixerTarget.Channel(7)))
        assertEquals("/bus/12", wing.prefix(MixerTarget.Bus(12)))
        assertEquals("/main/2", wing.prefix(MixerTarget.Main(2)))
        assertEquals("Main 2", wing.label(MixerTarget.Main(2)))
        assertEquals(6, wing.bands(MixerTarget.Channel(1)))
        assertEquals(8, wing.bands(MixerTarget.Bus(1)))
        assertEquals(8, wing.bands(MixerTarget.Main(1)))
        assertNull(wing.validate(MixerTarget.Channel(40)))
        assertNull(wing.validate(MixerTarget.Main(4)))
        assertEquals("Main must be 1 to 4.", wing.validate(MixerTarget.Main(5)))
        assertTrue(wing.validate(MixerTarget.Channel(41)) != null)
    }

    @Test
    fun plainValuesInTheStandardEq() {
        val plan = plan(MixerTarget.Channel(3), listOf(bell(2_500.0, -4.5, 3.2), EqFilter(FilterType.LOW_SHELF, 100.0, 3.0), EqFilter(FilterType.HIGH_SHELF, 8_000.0, -2.0)))
        assertEquals(OscMessage("/ch/3/eq/mdl", "STD"), plan.eqModel)
        assertEquals(OscMessage("/ch/3/eq/on", 1), plan.messages.last())
        val v = plan.values()
        assertEquals(100f, v["/ch/3/eq/mix"])
        assertEquals(listOf<Any?>("SHV", 100f, 3f), listOf("leq", "lf", "lg").map { v["/ch/3/eq/$it"] })
        assertEquals(listOf<Any?>(2_500f, -4.5f, 3.2f), listOf("1f", "1g", "1q").map { v["/ch/3/eq/$it"] })
        assertEquals(listOf<Any?>("SHV", 8_000f, -2f), listOf("heq", "hf", "hg").map { v["/ch/3/eq/$it"] })
        // The other bands are flat; channels have four bells, no tilt, and keep their low cut.
        for (b in 2..4) assertEquals(0f, v["/ch/3/eq/${b}g"])
        assertTrue(v.keys.none { it.contains("/5") || it.endsWith("tilt") || it.contains("/flt/") })
        assertEquals(3, plan.bandsUsed)
        assertEquals(emptyList(), plan.notes)
    }

    @Test
    fun leftoverCutsBecomeFlatShelves() {
        val v = plan(MixerTarget.Main(1), listOf(bell(1_000.0, -3.0))).values()
        assertEquals(listOf<Any?>("SHV", 0f, "SHV", 0f, 0f), listOf("leq", "lg", "heq", "hg", "tilt").map { v["/main/1/eq/$it"] })
        for (b in 2..6) assertEquals(0f, v["/main/1/eq/${b}g"])
    }

    @Test
    fun highPassIsTheLowCutOfAChannel() {
        val plan = plan(MixerTarget.Channel(1), listOf(EqFilter(FilterType.LOW_SHELF, 90.0, 2.0)), highPass = 45.0)
        val v = plan.values()
        assertEquals(listOf<Any?>(45f, "24", 1), listOf("lcf", "lcs", "lc").map { v["/ch/1/flt/$it"] })
        assertEquals("SHV", v["/ch/1/eq/leq"])
        assertEquals(2f, v["/ch/1/eq/lg"])
        assertEquals(1, plan.bandsUsed)
        assertEquals(emptyList(), plan.notes)
    }

    @Test
    fun highPassOnAMainTakesTheLowBandAndItsNeighbour() {
        val shelf = EqFilter(FilterType.LOW_SHELF, 90.0, 2.0)
        val plan = plan(MixerTarget.Main(1), listOf(shelf, bell(500.0, -3.0)), highPass = 45.0)
        val v = plan.values()
        assertEquals(listOf<Any?>("LR24", 45f), listOf("leq", "lf").map { v["/main/1/eq/$it"] })
        assertEquals(0f, v["/main/1/eq/1g"])
        assertEquals(-3f, v["/main/1/eq/2g"])
        assertEquals(3, plan.bandsUsed)
        assertTrue(plan.notes.any { it == "Left out, no band for it: 90 Hz low shelf +2.0 dB." }, plan.notes.toString())
        assertTrue(plan.notes.any { it.contains("Switch the high-pass off") })
        // Without the high-pass the shelf is sent.
        assertEquals(2f, plan(MixerTarget.Main(1), listOf(shelf)).values()["/main/1/eq/lg"])
        // Only the low cut of a channel ends at 2 kHz.
        assertTrue(plan(MixerTarget.Channel(1), emptyList(), highPass = 3_000.0).notes.any { it == "High-pass limited to 2000 Hz." })
        assertEquals(3_000f, plan(MixerTarget.Main(1), emptyList(), highPass = 3_000.0).values()["/main/1/eq/lf"])
    }

    @Test
    fun bellsSpillIntoTheLowAndHighBand() {
        val six = listOf(60.0, 200.0, 500.0, 1_000.0, 3_000.0, 9_000.0).map { bell(it, -3.0) }
        val v = plan(MixerTarget.Channel(1), six)
        assertEquals(emptyList(), v.notes)
        assertEquals(6, v.bandsUsed)
        val values = v.values()
        assertEquals(listOf<Any?>("PEQ", 60f, 200f, 3_000f, "PEQ", 9_000f), listOf("leq", "lf", "1f", "4f", "heq", "hf").map { values["/ch/1/eq/$it"] })
        // One too many goes to the low band, or to the high band when a shelf is there.
        val five = six.drop(1)
        val low = plan(MixerTarget.Channel(1), five).values()
        assertEquals(listOf<Any?>("PEQ", 200f, "SHV", 0f), listOf("leq", "lf", "heq", "hg").map { low["/ch/1/eq/$it"] })
        val high = plan(MixerTarget.Channel(1), five + EqFilter(FilterType.LOW_SHELF, 80.0, 2.0)).values()
        assertEquals(listOf<Any?>("SHV", 80f, 200f, "PEQ", 9_000f), listOf("leq", "lf", "1f", "heq", "hf").map { high["/ch/1/eq/$it"] })
    }

    @Test
    fun aBellOutsideTheRangeIsLimitedAndTheOthersStay() {
        val plan = plan(MixerTarget.Bus(1), listOf(bell(18.0, -10.0), bell(400.0, -4.0), bell(21_000.0, -5.0)))
        val v = plan.values()
        assertEquals(listOf<Any?>(20f, -10f, 400f, -4f, 20_000f, -5f), listOf("1f", "1g", "2f", "2g", "3f", "3g").map { v["/bus/1/eq/$it"] })
        assertEquals(listOf("18 Hz: limited to 20 Hz.", "21000 Hz: limited to 20000 Hz."), plan.notes)
    }

    @Test
    fun noBandComesAliveWithAnOldGain() {
        val plans = listOf(
            plan(MixerTarget.Main(1), emptyList()),
            plan(MixerTarget.Main(1), listOf(EqFilter(FilterType.LOW_SHELF, 90.0, 2.0), EqFilter(FilterType.HIGH_SHELF, 9_000.0, 2.0))),
            plan(MixerTarget.Main(1), emptyList(), highPass = 45.0),
        )
        for (p in plans) {
            val order = p.messages.map { it.address }
            for (band in listOf("l", "h")) assertTrue(order.indexOf("/main/1/eq/${band}g") in 0 until order.indexOf("/main/1/eq/${band}eq"), order.toString())
        }
    }

    @Test
    fun theWeakestAreLeftOutWhenTheBandsAreFull() {
        val plan = plan(MixerTarget.Channel(1), (1..8).map { bell(100.0 * it, -it.toDouble()) })
        assertEquals(6, plan.bandsUsed)
        assertEquals(listOf("Left out, no band for it: 100 Hz bell -1.0 dB, 200 Hz bell -2.0 dB."), plan.notes)
        assertEquals(-3f, plan.values()["/ch/1/eq/lg"])
        // A second low shelf has no band either, the stronger one is kept.
        val shelves = plan(MixerTarget.Bus(1), listOf(EqFilter(FilterType.LOW_SHELF, 80.0, 1.0), EqFilter(FilterType.LOW_SHELF, 120.0, -4.0)))
        assertEquals(-4f, shelves.values()["/bus/1/eq/lg"])
        assertEquals(1, shelves.notes.size)
    }

    @Test
    fun valuesStayInTheRangesOfTheMixer() {
        val plan = plan(MixerTarget.Bus(1), listOf(bell(1_000.0, -20.0, 14.0), EqFilter(FilterType.LOW_SHELF, 15.0, 1.0, 0.2)))
        val v = plan.values()
        assertEquals(listOf<Any?>(-15f, 10f, 20f, 0.442f), listOf("1g", "1q", "lf", "lq").map { v["/bus/1/eq/$it"] })
        assertEquals(3, plan.notes.size)
    }
}
