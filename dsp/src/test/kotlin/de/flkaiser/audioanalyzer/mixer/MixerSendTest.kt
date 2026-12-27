package de.flkaiser.audioanalyzer.mixer

import de.flkaiser.audioanalyzer.dsp.EqFilter
import de.flkaiser.audioanalyzer.dsp.FilterType
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.SocketException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MixerSendTest {

    /**
     * A mixer that stores what it is sent and answers questions the way [model] does. All its
     * settings start at an old value. [accept] decides whether a setting arrives, [answers]
     * whether a question is answered.
     */
    private class FakeMixer(
        private val model: MixerModel,
        plan: MixerEqPlan,
        private val answers: (OscMessage) -> Boolean = { true },
        private val accept: (OscMessage) -> Boolean = { true },
    ) : AutoCloseable {
        private val socket = DatagramSocket(0)
        val port: Int get() = socket.localPort
        val writes = CopyOnWriteArrayList<OscMessage>()
        val values = ConcurrentHashMap<String, Any>()

        init {
            for (m in plan.all) {
                values[m.address] = when (val v = m.arguments.single()) {
                    is String -> "SOUL"
                    is Int -> 1 - v.coerceIn(0, 1)
                    else -> if (model == MixerModel.WING) 6f else 0.7f
                }
            }
            thread(isDaemon = true) {
                val buffer = ByteArray(1_536)
                try {
                    while (true) {
                        val p = DatagramPacket(buffer, buffer.size)
                        socket.receive(p)
                        val m = OscMessage.decode(p.data, p.length)
                        if (m.arguments.isNotEmpty()) {
                            writes += m
                            if (accept(m)) values[m.address] = m.arguments.single()
                        } else if (answers(m)) {
                            val bytes = reply(m).encode()
                            socket.send(DatagramPacket(bytes, bytes.size, p.socketAddress))
                        }
                    }
                } catch (_: SocketException) {
                    // Closed.
                }
            }
        }

        private fun reply(m: OscMessage): OscMessage {
            when (m.address) {
                "/?" -> return OscMessage("/?", "WING,192.168.1.71,FOH,wing-rack,NO_SERIAL,3.1.2")
                "/info" -> return OscMessage("/info", "V2.07", "FOH", "X32", "4.06")
                "/xinfo" -> return OscMessage("/xinfo", "192.168.1.1", "FOH", "XR18", "1.17")
            }
            val v = values.getValue(m.address)
            // The WING puts the text and the position 0..1 in front of numbers, and rounds to its steps.
            return if (model == MixerModel.WING && v is Float) OscMessage(m.address, "$v", 0.5f, v * 1.003f)
            else if (model == MixerModel.WING && v is Int) OscMessage(m.address, "$v", 1f, v)
            else OscMessage(m.address, v)
        }

        override fun close() = socket.close()
    }

    private val filters = listOf(EqFilter(FilterType.PEAK, 2_500.0, -4.0, 2.0), EqFilter(FilterType.LOW_SHELF, 100.0, 3.0))
    private val wingPlan = MixerEq.plan(MixerModel.WING, MixerTarget.Main(1), filters)

    private fun send(mixer: FakeMixer, model: MixerModel, plan: MixerEqPlan) =
        OscClient("127.0.0.1", mixer.port, timeoutMs = 300).use { MixerEq.send(it, model, plan) }

    @Test
    fun everySettingIsSentOnceAndConfirmed() {
        val names = mapOf(MixerModel.X32 to "FOH X32 4.06", MixerModel.X_AIR to "FOH XR18 1.17", MixerModel.WING to "FOH wing-rack 3.1.2")
        for (model in MixerModel.entries) {
            val plan = MixerEq.plan(model, MixerTarget.Main(), filters)
            FakeMixer(model, plan).use { mixer ->
                assertEquals(MixerSendResult(names.getValue(model), emptyList()), send(mixer, model, plan))
                assertEquals(plan.all, mixer.writes.toList())
            }
        }
    }

    @Test
    fun lostSettingsAreSentAgain() {
        val lost = mutableSetOf("/main/1/eq/lf", "/main/1/eq/1g")
        FakeMixer(MixerModel.WING, wingPlan, accept = { !lost.remove(it.address) }).use { mixer ->
            assertEquals(emptyList(), assertNotNull(send(mixer, MixerModel.WING, wingPlan)).missing)
            assertEquals(100f, mixer.values["/main/1/eq/lf"])
            assertEquals(-4f, mixer.values["/main/1/eq/1g"])
            assertEquals(wingPlan.all.size + 2, mixer.writes.size)
        }
    }

    @Test
    fun settingsThatKeepTheirOldValueAreReported() {
        for (model in MixerModel.entries) {
            val plan = MixerEq.plan(model, MixerTarget.Main(), filters)
            // One of each kind: the last float, the last whole number or text.
            for (refused in listOf(plan.messages.last { it.arguments.single() is Float }, plan.messages.last { it.arguments.single() !is Float })) {
                FakeMixer(model, plan, accept = { it.address != refused.address }).use { mixer ->
                    assertEquals(listOf(refused), assertNotNull(send(mixer, model, plan)).missing)
                }
            }
        }
    }

    @Test
    fun aGainOneStepOffIsNotConfirmed() {
        // The WING has steps of 0.1 dB, X32 and X Air of 0.25 dB; two of those are more than rounding.
        for ((model, step) in listOf(MixerModel.WING to 0.1f, MixerModel.X_AIR to 2f / 120)) {
            val plan = MixerEq.plan(model, MixerTarget.Main(), listOf(EqFilter(FilterType.PEAK, 1_000.0, -2.0, 2.0)))
            val gain = plan.messages.first { it.address.endsWith("1g") || it.address.endsWith("1/g") }
            FakeMixer(model, plan, accept = { it.address != gain.address }).use { mixer ->
                mixer.values[gain.address] = gain.arguments.single() as Float + step
                assertEquals(listOf(gain), assertNotNull(send(mixer, model, plan)).missing)
            }
        }
    }

    @Test
    fun theWingGetsNothingElseUntilItsStandardEqIsIn() {
        val model = assertNotNull(wingPlan.eqModel)
        var tries = 0
        FakeMixer(MixerModel.WING, wingPlan, accept = { it.address != model.address || ++tries == 2 }).use { mixer ->
            assertEquals(emptyList(), assertNotNull(send(mixer, MixerModel.WING, wingPlan)).missing)
            assertEquals(listOf(model, model) + wingPlan.messages, mixer.writes.toList())
        }
        FakeMixer(MixerModel.WING, wingPlan, accept = { it.address != model.address }).use { mixer ->
            assertEquals(wingPlan.all, assertNotNull(send(mixer, MixerModel.WING, wingPlan)).missing)
            assertEquals(setOf(model), mixer.writes.toSet())
        }
    }

    @Test
    fun nothingIsSentWhenNobodyAnswers() {
        FakeMixer(MixerModel.WING, wingPlan, answers = { false }).use { mixer ->
            assertNull(send(mixer, MixerModel.WING, wingPlan))
            assertEquals(0, mixer.writes.size)
        }
    }

    @Test
    fun aMixerThatDropsOutEndsTheCheckSoon() {
        FakeMixer(MixerModel.WING, wingPlan, answers = { it.address == "/?" || it.address.endsWith("mdl") }).use { mixer ->
            val start = System.nanoTime()
            assertEquals(wingPlan.messages, assertNotNull(send(mixer, MixerModel.WING, wingPlan)).missing)
            assertTrue((System.nanoTime() - start) / 1e9 < 4, "three unanswered questions of 0.5 s, not one per setting")
        }
    }

    @Test
    fun aSecondSendWaitsForTheFirst() {
        val other = MixerEq.plan(MixerModel.WING, MixerTarget.Main(1), listOf(EqFilter(FilterType.PEAK, 500.0, 2.0, 1.0)))
        val lost = mutableSetOf("/main/1/eq/lf")
        FakeMixer(MixerModel.WING, wingPlan, accept = { !lost.remove(it.address) }).use { mixer ->
            val first = thread { send(mixer, MixerModel.WING, wingPlan) }
            while (mixer.writes.isEmpty()) Thread.sleep(1)
            assertEquals(emptyList(), assertNotNull(send(mixer, MixerModel.WING, other)).missing)
            first.join(5_000)
            assertEquals(listOf<Any?>(500f, 2f, 1f), listOf("1f", "1g", "1q").map { mixer.values["/main/1/eq/$it"] })
            assertEquals(other.all, mixer.writes.takeLast(other.all.size))
        }
    }
}
