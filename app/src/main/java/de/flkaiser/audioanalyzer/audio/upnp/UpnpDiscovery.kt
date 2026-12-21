package de.flkaiser.audioanalyzer.audio.upnp

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.Proxy
import java.net.SocketTimeoutException
import java.net.URL

/**
 * Finds UPnP/DLNA media renderers in the local network with SSDP (multicast M-SEARCH on
 * 239.255.255.250:1900), then reads each device description for its name and AVTransport service.
 */
class UpnpDiscovery(private val context: Context) {

    suspend fun search(timeoutMs: Int = 3_000): List<UpnpRenderer> = withContext(Dispatchers.IO) {
        val locations = ssdpLocations(timeoutMs)
        coroutineScope {
            locations.map { location -> async { runCatching { describe(location) }.getOrNull() } }.awaitAll()
        }.filterNotNull().distinctBy { it.udn }.sortedBy { it.name.lowercase() }
    }

    private fun ssdpLocations(timeoutMs: Int): Set<String> {
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        val lock = wifi?.createMulticastLock("audioanalyzer-ssdp")?.apply { setReferenceCounted(false); acquire() }
        val found = LinkedHashSet<String>()
        try {
            MulticastSocket(null as java.net.SocketAddress?).use { socket ->
                socket.reuseAddress = true
                socket.bind(java.net.InetSocketAddress(0))
                socket.timeToLive = 4
                val group = InetAddress.getByName(Ssdp.ADDRESS)
                for (round in 0 until 2) {
                    for (target in Ssdp.SEARCH_TARGETS) {
                        val bytes = Ssdp.searchRequest(target).toByteArray(Charsets.US_ASCII)
                        socket.send(DatagramPacket(bytes, bytes.size, group, Ssdp.PORT))
                    }
                    if (round == 0) Thread.sleep(150)
                }
                val buffer = ByteArray(4_096)
                val deadline = System.currentTimeMillis() + timeoutMs
                while (true) {
                    val left = deadline - System.currentTimeMillis()
                    if (left <= 0) break
                    socket.soTimeout = left.toInt().coerceAtLeast(1)
                    val packet = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(packet)
                    } catch (e: SocketTimeoutException) {
                        break
                    }
                    Ssdp.location(String(packet.data, 0, packet.length, Charsets.UTF_8))?.let(found::add)
                }
            }
        } finally {
            runCatching { lock?.release() }
        }
        return found
    }

    private fun describe(location: String): UpnpRenderer? {
        val connection = URL(location).openConnection(Proxy.NO_PROXY) as HttpURLConnection
        connection.connectTimeout = 2_000
        connection.readTimeout = 3_000
        return try {
            if (connection.responseCode != 200) null
            else UpnpRenderer.parse(connection.inputStream.use { it.readBytes() }, location)
        } finally {
            connection.disconnect()
        }
    }
}

/** SSDP messages, kept free of Android types for unit tests. */
object Ssdp {
    const val ADDRESS = "239.255.255.250"
    const val PORT = 1900

    val SEARCH_TARGETS = listOf(
        "urn:schemas-upnp-org:device:MediaRenderer:1",
        "urn:schemas-upnp-org:service:AVTransport:1",
    )

    fun searchRequest(target: String, mx: Int = 2): String =
        "M-SEARCH * HTTP/1.1\r\n" +
            "HOST: $ADDRESS:$PORT\r\n" +
            "MAN: \"ssdp:discover\"\r\n" +
            "MX: $mx\r\n" +
            "ST: $target\r\n" +
            "USER-AGENT: Android UPnP/1.1 AudioAnalyzer/1.0\r\n\r\n"

    /** LOCATION header of an SSDP response (header names are case-insensitive), null if absent. */
    fun location(response: String): String? {
        val lines = response.split("\r\n", "\n")
        if (lines.firstOrNull()?.startsWith("HTTP/1.1 200", ignoreCase = true) != true &&
            lines.firstOrNull()?.startsWith("NOTIFY", ignoreCase = true) != true
        ) return null
        return lines.drop(1).firstNotNullOfOrNull { line ->
            val colon = line.indexOf(':')
            if (colon > 0 && line.substring(0, colon).trim().equals("LOCATION", ignoreCase = true)) {
                line.substring(colon + 1).trim().takeIf { it.startsWith("http://", ignoreCase = true) }
            } else null
        }
    }
}
