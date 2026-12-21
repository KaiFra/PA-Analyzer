package de.flkaiser.audioanalyzer.audio.upnp

import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL

/** Plays a URL on a [UpnpRenderer] through its AVTransport service (SOAP over HTTP). Blocking. */
class UpnpControl(private val renderer: UpnpRenderer) {

    fun setUri(url: String, title: String, mime: String) {
        call(
            "SetAVTransportURI",
            "<InstanceID>0</InstanceID><CurrentURI>${Soap.escape(url)}</CurrentURI>" +
                "<CurrentURIMetaData>${Soap.escape(Soap.didl(url, title, mime))}</CurrentURIMetaData>",
        )
    }

    fun play() {
        call("Play", "<InstanceID>0</InstanceID><Speed>1</Speed>")
    }

    fun stop() {
        call("Stop", "<InstanceID>0</InstanceID>")
    }

    /** CurrentTransportState: PLAYING, TRANSITIONING, STOPPED, PAUSED_PLAYBACK, NO_MEDIA_PRESENT. */
    fun transportState(): String? = Soap.value(call("GetTransportInfo", "<InstanceID>0</InstanceID>"), "CurrentTransportState")

    private fun call(action: String, arguments: String): String {
        val body = Soap.envelope(renderer.avTransportType, action, arguments).toByteArray(Charsets.UTF_8)
        val connection = URL(renderer.avTransportControlUrl).openConnection(Proxy.NO_PROXY) as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 3_000
            connection.readTimeout = 5_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
            connection.setRequestProperty("SOAPACTION", "\"${renderer.avTransportType}#$action\"")
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            val code = connection.responseCode
            val text = (if (code in 200..299) connection.inputStream else connection.errorStream)?.use { String(it.readBytes(), Charsets.UTF_8) }.orEmpty()
            if (code !in 200..299) {
                val detail = Soap.value(text, "errorDescription") ?: Soap.value(text, "errorCode")?.let { "error $it" } ?: "HTTP $code"
                throw IOException("${renderer.name} refused $action ($detail).")
            }
            return text
        } finally {
            connection.disconnect()
        }
    }
}

/** SOAP and DIDL-Lite text helpers, free of Android types for unit tests. */
object Soap {
    fun envelope(serviceType: String, action: String, arguments: String): String =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">" +
            "<s:Body><u:$action xmlns:u=\"$serviceType\">$arguments</u:$action></s:Body></s:Envelope>"

    fun didl(url: String, title: String, mime: String): String =
        "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
            "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
            "<item id=\"0\" parentID=\"-1\" restricted=\"1\"><dc:title>${escape(title)}</dc:title>" +
            "<upnp:class>object.item.audioItem.musicTrack</upnp:class>" +
            "<res protocolInfo=\"http-get:*:$mime:*\">${escape(url)}</res></item></DIDL-Lite>"

    fun escape(text: String): String = buildString(text.length) {
        for (c in text) when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&apos;")
            else -> append(c)
        }
    }

    /** Text of the first element named [name] (any prefix) in a SOAP response. */
    fun value(xml: String, name: String): String? =
        Regex("<(?:[A-Za-z0-9_]+:)?$name(?:\\s[^>]*)?>([^<]*)</(?:[A-Za-z0-9_]+:)?$name>").find(xml)?.groupValues?.get(1)?.trim()
}
