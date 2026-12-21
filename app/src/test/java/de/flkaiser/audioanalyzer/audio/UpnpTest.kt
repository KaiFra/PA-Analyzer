package de.flkaiser.audioanalyzer.audio

import de.flkaiser.audioanalyzer.audio.upnp.HttpRequest
import de.flkaiser.audioanalyzer.audio.upnp.Soap
import de.flkaiser.audioanalyzer.audio.upnp.Ssdp
import de.flkaiser.audioanalyzer.audio.upnp.UpnpControl
import de.flkaiser.audioanalyzer.audio.upnp.UpnpRenderer
import de.flkaiser.audioanalyzer.audio.upnp.Wav
import de.flkaiser.audioanalyzer.audio.upnp.WavServer
import java.net.ServerSocket
import kotlin.concurrent.thread
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Proxy
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class UpnpTest {

    private val receiver = """
        <?xml version="1.0"?>
        <root xmlns="urn:schemas-upnp-org:device-1-0">
          <specVersion><major>1</major><minor>0</minor></specVersion>
          <device>
            <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
            <friendlyName>Living room AVR</friendlyName>
            <manufacturer>Acme</manufacturer>
            <modelName>AVR-1</modelName>
            <UDN>uuid:1234</UDN>
            <serviceList>
              <service>
                <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                <controlURL>/rc/control</controlURL>
              </service>
              <service>
                <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                <controlURL>/avt/control</controlURL>
              </service>
            </serviceList>
          </device>
        </root>
    """.trimIndent()

    /** Like Sonos: the renderer is an embedded device, control URLs are relative without a slash. */
    private val nested = """
        <?xml version="1.0"?>
        <root xmlns="urn:schemas-upnp-org:device-1-0">
          <URLBase>http://192.168.1.50:1400/</URLBase>
          <device>
            <deviceType>urn:schemas-upnp-org:device:ZonePlayer:1</deviceType>
            <friendlyName>Kitchen</friendlyName>
            <UDN>uuid:RINCON_1</UDN>
            <deviceList>
              <device>
                <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
                <friendlyName>Kitchen - Media Renderer</friendlyName>
                <UDN>uuid:RINCON_1_MR</UDN>
                <serviceList>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:AVTransport:2</serviceType>
                    <controlURL>MediaRenderer/AVTransport/Control</controlURL>
                  </service>
                </serviceList>
              </device>
            </deviceList>
          </device>
        </root>
    """.trimIndent()

    @Test
    fun parsesRendererDescription() {
        val r = UpnpRenderer.parse(receiver.toByteArray(), "http://192.168.1.20:49152/desc.xml")!!
        assertEquals("Living room AVR", r.name)
        assertEquals("uuid:1234", r.udn)
        assertEquals("urn:schemas-upnp-org:service:AVTransport:1", r.avTransportType)
        assertEquals("http://192.168.1.20:49152/avt/control", r.avTransportControlUrl)
        assertEquals("192.168.1.20", r.host)
        assertTrue(r.optionId < 0)
    }

    @Test
    fun parsesEmbeddedRendererWithUrlBase() {
        val r = UpnpRenderer.parse(nested.toByteArray(), "http://192.168.1.50:1400/xml/device_description.xml")!!
        assertEquals("Kitchen", r.name)
        assertEquals("uuid:RINCON_1_MR", r.udn)
        assertEquals("urn:schemas-upnp-org:service:AVTransport:2", r.avTransportType)
        assertEquals("http://192.168.1.50:1400/MediaRenderer/AVTransport/Control", r.avTransportControlUrl)
    }

    @Test
    fun ignoresDevicesWithoutAvTransport() {
        val server = receiver.replace("AVTransport", "ContentDirectory")
        assertNull(UpnpRenderer.parse(server.toByteArray(), "http://192.168.1.20/desc.xml"))
        assertNull(UpnpRenderer.parse("not xml".toByteArray(), "http://192.168.1.20/desc.xml"))
    }

    @Test
    fun readsSsdpLocation() {
        val response = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nlocation: http://192.168.1.20:49152/desc.xml\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n"
        assertEquals("http://192.168.1.20:49152/desc.xml", Ssdp.location(response))
        assertNull(Ssdp.location("M-SEARCH * HTTP/1.1\r\nLOCATION: http://x/\r\n\r\n"))
        val request = Ssdp.searchRequest(Ssdp.SEARCH_TARGETS[0])
        assertTrue(request.startsWith("M-SEARCH * HTTP/1.1\r\n") && request.endsWith("\r\n\r\n"))
        assertTrue("MAN: \"ssdp:discover\"" in request)
    }

    @Test
    fun soapHelpers() {
        val reply = "<s:Envelope><s:Body><u:GetTransportInfoResponse xmlns:u=\"x\"><CurrentTransportState>PLAYING</CurrentTransportState></u:GetTransportInfoResponse></s:Body></s:Envelope>"
        assertEquals("PLAYING", Soap.value(reply, "CurrentTransportState"))
        assertEquals("a&amp;b &lt;c&gt;", Soap.escape("a&b <c>"))
        val didl = Soap.didl("http://h/a.wav?x=1&y=2", "T", "audio/wav")
        assertTrue("http-get:*:audio/wav:*" in didl && "x=1&amp;y=2" in didl)
        assertTrue("<u:Play xmlns:u=\"urn:schemas-upnp-org:service:AVTransport:1\">" in Soap.envelope("urn:schemas-upnp-org:service:AVTransport:1", "Play", ""))
    }

    @Test
    fun parsesByteRanges() {
        assertNull(HttpRequest.range(null, 100))
        assertEquals(0..99, HttpRequest.range("bytes=0-", 100))
        assertEquals(10..19, HttpRequest.range("bytes=10-19", 100))
        assertEquals(90..99, HttpRequest.range("bytes=-10", 100))
        assertEquals(50..99, HttpRequest.range("bytes=50-500", 100))
        assertNull(HttpRequest.range("bytes=200-", 100))
    }

    @Test
    fun writesWavWithLeadingSilence() {
        val frames = floatArrayOf(1f, -1f, 0.5f, 0f)
        val wav = Wav.stereo16(frames, 48_000, leadFrames = 3, trailFrames = 1)
        val b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals("WAVE", String(wav, 8, 4))
        assertEquals(2, b.getShort(22).toInt())
        assertEquals(48_000, b.getInt(24))
        assertEquals(16, b.getShort(34).toInt())
        assertEquals((2 + 3 + 1) * 4, b.getInt(40))
        assertEquals(44 + 24, wav.size)
        for (i in 0 until 6) assertEquals(0, b.getShort(44 + 2 * i).toInt())
        assertTrue(b.getShort(44 + 12).toInt() >= 32_766)
        assertTrue(b.getShort(44 + 14).toInt() <= -32_766)
    }

    @Test
    fun networkRenderersJoinTheOutputs() {
        val r = UpnpRenderer.parse(receiver.toByteArray(), "http://192.168.1.20:49152/desc.xml")!!
        val speaker = DeviceOption(1, android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Phone")
        val outputs = DeviceSelection.visibleOutputs(listOf(speaker), listOf(r))
        assertEquals(2, outputs.size)
        val net = outputs.last()
        assertTrue(net.isNetwork && net.isWireless && !net.isBluetooth)
        assertEquals("Living room AVR (network, UPnP)", net.label)
        // Never chosen automatically, but kept once chosen.
        assertNull(DeviceSelection.chooseOutput(outputs, null))
        assertEquals(net, DeviceSelection.chooseOutput(outputs, net.id))
        assertFalse(speaker.isWireless)
    }

    @Test
    fun serverServesWholeFileAndRanges() {
        val wav = Wav.stereo16(FloatArray(2_000) { (it % 7) / 7f }, 48_000)
        WavServer(wav, InetAddress.getLoopbackAddress()).use { server ->
            val whole = URL(server.url).openConnection(Proxy.NO_PROXY) as HttpURLConnection
            assertEquals(200, whole.responseCode)
            assertEquals("audio/wav", whole.contentType)
            assertTrue(wav.contentEquals(whole.inputStream.readBytes()))
            val part = URL(server.url).openConnection(Proxy.NO_PROXY) as HttpURLConnection
            part.setRequestProperty("Range", "bytes=100-199")
            assertEquals(206, part.responseCode)
            assertTrue(wav.copyOfRange(100, 200).contentEquals(part.inputStream.readBytes()))
            val missing = URL(server.url.substringBeforeLast('/') + "/other.wav").openConnection(Proxy.NO_PROXY) as HttpURLConnection
            assertEquals(404, missing.responseCode)
            assertEquals(3, server.requests)
        }
    }

    @Test
    fun controlSendsSoapActions() {
        val actions = mutableListOf<String>()
        var uri = ""
        val http = ServerSocket(0, 10, InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            while (!http.isClosed) {
                val socket = runCatching { http.accept() }.getOrNull() ?: break
                socket.use {
                    val input = socket.getInputStream().bufferedReader()
                    val headers = generateSequence { input.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                    val action = headers.first { it.startsWith("SOAPACTION", ignoreCase = true) }.substringAfter(':').trim().trim('"').substringAfter('#')
                    val length = headers.first { it.startsWith("Content-Length", ignoreCase = true) }.substringAfter(':').trim().toInt()
                    val body = CharArray(length).also { buf -> var n = 0; while (n < length) n += input.read(buf, n, length - n) }.concatToString()
                    synchronized(actions) { actions += action }
                    if (action == "SetAVTransportURI") uri = Soap.value(body, "CurrentURI").orEmpty()
                    val reply = if (action == "GetTransportInfo") "<CurrentTransportState>PLAYING</CurrentTransportState>" else ""
                    val bytes = "<s:Envelope><s:Body><u:${action}Response>$reply</u:${action}Response></s:Body></s:Envelope>".toByteArray()
                    val out = socket.getOutputStream()
                    out.write("HTTP/1.1 200 OK\r\nContent-Type: text/xml\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    out.write(bytes)
                    out.flush()
                }
            }
        }
        try {
            val base = "http://127.0.0.1:${http.localPort}"
            val renderer = UpnpRenderer("uuid:x", "Test", "$base/desc.xml", "urn:schemas-upnp-org:service:AVTransport:1", "$base/avt")
            val control = UpnpControl(renderer)
            control.setUri("http://phone/a.wav?x=1&y=2", "Test signal", "audio/wav")
            control.play()
            assertEquals("PLAYING", control.transportState())
            control.stop()
            assertEquals(listOf("SetAVTransportURI", "Play", "GetTransportInfo", "Stop"), actions)
            assertEquals("http://phone/a.wav?x=1&amp;y=2", uri)
        } finally {
            http.close()
        }
    }
}
