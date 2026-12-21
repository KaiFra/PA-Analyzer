package de.flkaiser.audioanalyzer.audio.upnp

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.net.URL
import javax.xml.parsers.DocumentBuilderFactory

/**
 * A UPnP/DLNA media renderer on the network (AV receiver, network streamer, smart speaker, TV)
 * that can play a file from a URL. Found by [UpnpDiscovery].
 */
data class UpnpRenderer(
    /** Unique device name (uuid:...), stable across restarts of the device. */
    val udn: String,
    val name: String,
    /** URL of the device description; its host is the renderer's address. */
    val location: String,
    val avTransportType: String,
    val avTransportControlUrl: String,
    val manufacturer: String = "",
    val model: String = "",
) {
    val host: String get() = URL(location).host

    /** Stable id for the device list. Negative, so it never collides with Android's audio device ids. */
    val optionId: Int get() = -1 - (udn.hashCode() and 0x3fffffff)

    companion object {
        /**
         * Parses a device description and returns the renderer it contains, or null if no device
         * in it offers an AVTransport service. [location] is the URL the description came from.
         */
        fun parse(xml: ByteArray, location: String): UpnpRenderer? {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { isExpandEntityReferences = false }
            }
            val doc = runCatching { factory.newDocumentBuilder().parse(ByteArrayInputStream(xml)) }.getOrNull() ?: return null
            val root = doc.documentElement
            val base = root.child("URLBase")?.textContent?.trim()?.takeIf { it.isNotEmpty() } ?: location
            val rootDevice = root.child("device") ?: return null
            val service = root.descendants("service").firstOrNull { it.child("serviceType")?.textContent?.contains(":service:AVTransport:") == true }
                ?: return null
            val control = service.child("controlURL")?.textContent?.trim().orEmpty()
            if (control.isEmpty()) return null
            // The service belongs to the nearest enclosing device (Sonos and others nest the renderer).
            var owner: Node? = service.parentNode
            while (owner != null && (owner as? Element)?.localName() != "device") owner = owner.parentNode
            val device = owner as? Element ?: rootDevice
            val name = rootDevice.text("friendlyName").ifEmpty { device.text("friendlyName") }.ifEmpty { URL(location).host }
            return UpnpRenderer(
                udn = device.text("UDN").ifEmpty { rootDevice.text("UDN") }.ifEmpty { location },
                name = name,
                location = location,
                avTransportType = service.text("serviceType"),
                avTransportControlUrl = runCatching { URL(URL(base), control).toString() }.getOrElse { return null },
                manufacturer = rootDevice.text("manufacturer"),
                model = rootDevice.text("modelName"),
            )
        }

        private fun Element.localName(): String = localName ?: nodeName.substringAfter(':')

        private fun Element.child(name: String): Element? {
            var n = firstChild
            while (n != null) {
                if (n is Element && n.localName() == name) return n
                n = n.nextSibling
            }
            return null
        }

        private fun Element.text(name: String): String = child(name)?.textContent?.trim().orEmpty()

        private fun Element.descendants(name: String): List<Element> {
            val list = getElementsByTagNameNS("*", name)
            return (0 until list.length).mapNotNull { list.item(it) as? Element }
        }
    }
}
