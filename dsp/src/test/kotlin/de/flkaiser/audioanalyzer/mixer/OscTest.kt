package de.flkaiser.audioanalyzer.mixer

import de.flkaiser.audioanalyzer.dsp.EqFilter
import de.flkaiser.audioanalyzer.dsp.FilterType
import de.flkaiser.audioanalyzer.dsp.HighPassSuggestion
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OscTest {

    @Test
    fun encodesLikeTheSpecification() {
        // "/ch/01/eq/1/g" with float 0.5.
        val bytes = OscMessage("/ch/01/eq/1/g", 0.5f).encode()
        val expected = "/ch/01/eq/1/g".toByteArray() + byteArrayOf(0, 0, 0) + ",f".toByteArray() + byteArrayOf(0, 0) + byteArrayOf(0x3f, 0, 0, 0)
        assertContentEquals(expected, bytes)
        assertEquals(0, bytes.size % 4)
    }

    @Test
    fun stringsAreNulTerminatedAndPadded() {
        val bytes = OscMessage("/abc").encode()
        // "/abc" needs a full word of NULs after it.
        assertEquals(8 + 4, bytes.size)
        assertEquals(0, bytes[4].toInt())
    }

    @Test
    fun roundTrip() {
        val m = OscMessage("/info", 42, 1.25f, "X32", "")
        val decoded = OscMessage.decode(m.encode())
        assertEquals(m, decoded)
        assertEquals(",ifss", decoded.typeTags)
        assertEquals("/info 42 1.25 X32 ", decoded.toString())
        assertEquals(OscMessage("/xinfo"), OscMessage.decode(OscMessage("/xinfo").encode()))
    }

    @Test
    fun rejectsBadInput() {
        assertTrue(runCatching { OscMessage("no-slash") }.isFailure)
        assertTrue(runCatching { OscMessage("/x", 1.0) }.isFailure) // Double is not an OSC 1.0 type here
        assertTrue(runCatching { OscMessage.decode("/abc".toByteArray()) }.isFailure)
    }

    @Test
    fun valueScalesMatchTheMixer() {
        assertEquals(0f, MixerEq.frequencyValue(20.0))
        assertEquals(1f, MixerEq.frequencyValue(20_000.0))
        assertEquals(1000.0, MixerEq.frequencyOf(MixerEq.frequencyValue(1000.0)), 1000.0 * 0.02)
        assertEquals(0.5f, MixerEq.gainValue(0.0))
        assertEquals(-6.0, MixerEq.gainOf(MixerEq.gainValue(-6.0)), 0.13)
        assertEquals(-15.0, MixerEq.gainOf(MixerEq.gainValue(-30.0)), 1e-6)
        assertEquals(0f, MixerEq.qValue(10.0))
        assertEquals(1f, MixerEq.qValue(0.3))
        assertEquals(2.0, MixerEq.qOf(MixerEq.qValue(2.0)), 0.1)
        assertEquals(0f, MixerEq.hpfValue(20.0))
        assertEquals(1f, MixerEq.hpfValue(400.0))
        // Values are quantized to the mixer's steps.
        val v = MixerEq.frequencyValue(1234.0) * 200
        assertEquals(Math.round(v).toFloat(), v, 1e-3f)
    }

    @Test
    fun addressesPerModelAndTarget() {
        assertEquals("/ch/05", MixerModel.X32.prefix(MixerTarget.Channel(5)))
        assertEquals("/bus/03", MixerModel.X32.prefix(MixerTarget.Bus(3)))
        assertEquals("/main/st", MixerModel.X32.prefix(MixerTarget.Main()))
        assertEquals("/bus/3", MixerModel.X_AIR.prefix(MixerTarget.Bus(3)))
        assertEquals("/lr", MixerModel.X_AIR.prefix(MixerTarget.Main()))
        val locale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            assertEquals("/ch/05", MixerModel.X32.prefix(MixerTarget.Channel(5)))
        } finally {
            Locale.setDefault(locale)
        }
        assertEquals(4, MixerModel.X_AIR.bands(MixerTarget.Channel(1)))
        assertEquals(6, MixerModel.X32.bands(MixerTarget.Main()))
        assertEquals(10_023, MixerModel.X32.port)
        assertEquals(10_024, MixerModel.X_AIR.port)
        assertTrue(MixerModel.X_AIR.validate(MixerTarget.Bus(7)) != null)
        assertNull(MixerModel.X32.validate(MixerTarget.Channel(32)))
        assertEquals("Main LR", MixerModel.X32.label(MixerTarget.Main()))
        assertTrue(MixerModel.X32.validate(MixerTarget.Main(2)) != null)
    }

    @Test
    fun planWritesBandsAndSwitchesTheEqOn() {
        val filters = listOf(
            EqFilter(FilterType.PEAK, 2_500.0, -4.0, 2.0),
            EqFilter(FilterType.LOW_SHELF, 100.0, 3.0),
        )
        val plan = MixerEq.plan(MixerModel.X32, MixerTarget.Main(), filters)
        val addresses = plan.messages.map { it.address }
        // Sorted by frequency: the shelf goes to band 1.
        assertEquals(OscMessage("/main/st/eq/1/type", MixerEqType.LOW_SHELF.value), plan.messages[0])
        assertEquals(OscMessage("/main/st/eq/2/type", MixerEqType.PEQ.value), plan.messages[4])
        assertEquals(MixerEq.gainValue(-4.0), plan.messages[6].arguments.single())
        // Bands 3..6 set flat, then EQ on.
        for (b in 3..6) {
            assertTrue("/main/st/eq/$b/g" in addresses)
            // A cut left over from before ignores the gain, so the type has to go too.
            // After the gain, so the band doesn't come alive with an old one.
            assertTrue(addresses.indexOf("/main/st/eq/$b/g") < plan.messages.indexOf(OscMessage("/main/st/eq/$b/type", MixerEqType.PEQ.value)))
        }
        assertEquals(OscMessage("/main/st/eq/on", 1), plan.messages.last())
        assertEquals(2, plan.bandsUsed)
        assertTrue(plan.notes.isEmpty())
    }

    @Test
    fun tooManyFiltersKeepTheStrongest() {
        val filters = (1..6).map { EqFilter(FilterType.PEAK, 100.0 * it, -it.toDouble(), 4.0) }
        val plan = MixerEq.plan(MixerModel.X_AIR, MixerTarget.Channel(1), filters)
        assertEquals(4, plan.bandsUsed)
        assertTrue(plan.notes.single().contains("2 weakest"))
        val gains = plan.messages.filter { it.address.endsWith("/g") }.map { MixerEq.gainOf(it.arguments.single() as Float) }
        assertEquals(listOf(-3.0, -4.0, -5.0, -6.0), gains.map { Math.round(it).toDouble() })
    }

    @Test
    fun highPassUsesThePreampOnChannelsAndBandOneElsewhere() {
        val ch = MixerEq.plan(MixerModel.X32, MixerTarget.Channel(2), emptyList(), HighPassSuggestion(80.0))
        assertEquals(OscMessage("/ch/02/preamp/hpon", 1), ch.messages[0])
        assertEquals("/ch/02/preamp/hpf", ch.messages[1].address)
        val main = MixerEq.plan(MixerModel.X_AIR, MixerTarget.Main(), listOf(EqFilter(FilterType.PEAK, 1000.0, -3.0, 4.0)), HighPassSuggestion(500.0))
        assertEquals(OscMessage("/lr/eq/1/type", MixerEqType.LOW_CUT.value), main.messages[0])
        assertEquals("/lr/eq/2/type", main.messages[4].address)
        assertEquals(2, main.bandsUsed)
        val limited = MixerEq.plan(MixerModel.X32, MixerTarget.Channel(1), emptyList(), HighPassSuggestion(600.0))
        assertTrue(limited.notes.any { it.contains("400") })
    }

    @Test
    fun extremeFiltersAreNoted() {
        val plan = MixerEq.plan(MixerModel.X32, MixerTarget.Bus(1), listOf(EqFilter(FilterType.PEAK, 3150.0, -18.0, 14.0)))
        assertEquals(2, plan.notes.size)
        assertTrue(runCatching { MixerEq.plan(MixerModel.X_AIR, MixerTarget.Channel(17), emptyList()) }.isFailure)
    }

    @Test
    fun clientTalksToAFakeMixer() {
        val server = DatagramSocket(0)
        val received = mutableListOf<OscMessage>()
        val t = thread {
            val buffer = ByteArray(1024)
            repeat(3) {
                val p = DatagramPacket(buffer, buffer.size)
                server.receive(p)
                val m = OscMessage.decode(p.data, p.length)
                synchronized(received) { received += m }
                if (m.address == "/info") {
                    val reply = OscMessage("/info", "V2.07", "FOH", "X32", "4.06").encode()
                    server.send(DatagramPacket(reply, reply.size, p.socketAddress))
                }
            }
        }
        OscClient("127.0.0.1", server.localPort).use { client ->
            client.sendAll(listOf(OscMessage("/ch/01/eq/on", 1), OscMessage("/ch/01/eq/1/g", 0.5f)))
            assertEquals("FOH X32 4.06", MixerEq.identify(client, MixerModel.X32))
        }
        t.join(2_000)
        server.close()
        assertEquals(listOf("/ch/01/eq/on", "/ch/01/eq/1/g", "/info"), received.map { it.address })
    }

    @Test
    fun silentMixerTimesOut() {
        val server = DatagramSocket(0)
        OscClient("127.0.0.1", server.localPort, timeoutMs = 200).use { client ->
            assertNull(client.query(OscMessage("/xinfo")))
        }
        server.close()
    }
}
