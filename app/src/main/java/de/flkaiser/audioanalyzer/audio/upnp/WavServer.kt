package de.flkaiser.audioanalyzer.audio.upnp

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.OutputStream
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import kotlin.concurrent.thread
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Serves one WAV file over HTTP on the phone, so a network renderer can fetch the test signal.
 * Supports GET, HEAD and byte ranges, which some renderers use to probe or seek.
 */
class WavServer(private val wav: ByteArray, bindAddress: InetAddress) : Closeable {

    private val server = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(bindAddress, 0)) }
    private val path = "/audioanalyzer-${Random.nextInt(1_000_000, 9_999_999)}.wav"

    val url: String = "http://${hostLiteral(bindAddress)}:${server.localPort}$path"

    @Volatile
    var requests = 0
        private set

    init {
        thread(name = "wav-server", isDaemon = true) {
            while (!server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (e: SocketException) {
                    break
                }
                thread(name = "wav-client", isDaemon = true) { serve(socket) }
            }
        }
    }

    private fun serve(socket: Socket) = socket.use {
        runCatching {
            socket.soTimeout = 10_000
            val input = BufferedInputStream(socket.getInputStream())
            val request = HttpRequest.read(input) ?: return@runCatching
            requests++
            val out = socket.getOutputStream()
            if (request.method != "GET" && request.method != "HEAD") return@runCatching respond(out, "405 Method Not Allowed", emptyMap(), null)
            if (request.path.substringBefore('?') != path) return@runCatching respond(out, "404 Not Found", emptyMap(), null)
            val range = HttpRequest.range(request.headers["range"], wav.size)
            val headers = linkedMapOf(
                "Content-Type" to MIME,
                "Accept-Ranges" to "bytes",
                "transferMode.dlna.org" to "Streaming",
                "contentFeatures.dlna.org" to "DLNA.ORG_OP=01;DLNA.ORG_FLAGS=01700000000000000000000000000000",
            )
            if (range == null) {
                headers["Content-Length"] = wav.size.toString()
                respond(out, "200 OK", headers, if (request.method == "GET") 0 until wav.size else null)
            } else {
                headers["Content-Length"] = (range.last - range.first + 1).toString()
                headers["Content-Range"] = "bytes ${range.first}-${range.last}/${wav.size}"
                respond(out, "206 Partial Content", headers, if (request.method == "GET") range else null)
            }
        }
    }

    private fun respond(out: OutputStream, status: String, headers: Map<String, String>, body: IntRange?) {
        val head = buildString {
            append("HTTP/1.1 ").append(status).append("\r\n")
            for ((k, v) in headers) append(k).append(": ").append(v).append("\r\n")
            if ("Content-Length" !in headers) append("Content-Length: 0\r\n")
            append("Server: AudioAnalyzer\r\nConnection: close\r\n\r\n")
        }
        out.write(head.toByteArray(Charsets.US_ASCII))
        if (body != null && !body.isEmpty()) out.write(wav, body.first, body.last - body.first + 1)
        out.flush()
    }

    override fun close() {
        runCatching { server.close() }
    }

    companion object {
        const val MIME = "audio/wav"

        /** The phone's address on the network that reaches [host] (no packet is sent). */
        fun localAddressFor(host: String): InetAddress = DatagramSocket().use { socket ->
            socket.connect(InetAddress.getByName(host), 1900)
            socket.localAddress.takeUnless { it.isAnyLocalAddress } ?: throw java.io.IOException("No network route to $host.")
        }

        private fun hostLiteral(address: InetAddress): String =
            address.hostAddress.orEmpty().substringBefore('%').let { if (':' in it) "[$it]" else it }
    }
}

/** Minimal HTTP request parsing for [WavServer]. */
internal data class HttpRequest(val method: String, val path: String, val headers: Map<String, String>) {
    companion object {
        fun read(input: BufferedInputStream): HttpRequest? {
            val lines = mutableListOf<String>()
            val line = StringBuilder()
            var total = 0
            while (true) {
                val b = input.read()
                if (b < 0 || ++total > 16_384) return null
                if (b == '\n'.code) {
                    val text = line.toString().trimEnd('\r')
                    if (text.isEmpty()) break
                    lines += text
                    line.clear()
                } else {
                    line.append(b.toChar())
                }
            }
            val parts = lines.firstOrNull()?.split(' ') ?: return null
            if (parts.size < 2) return null
            val headers = lines.drop(1).mapNotNull { h ->
                val i = h.indexOf(':')
                if (i <= 0) null else h.substring(0, i).trim().lowercase() to h.substring(i + 1).trim()
            }.toMap()
            return HttpRequest(parts[0].uppercase(), parts[1], headers)
        }

        /** Byte range of a "bytes=a-b", "bytes=a-" or "bytes=-n" header, clamped to [size]; null for the whole file. */
        fun range(header: String?, size: Int): IntRange? {
            val spec = header?.trim()?.removePrefix("bytes=")?.substringBefore(',')?.trim() ?: return null
            if (spec == header.trim() || size == 0) return null
            val dash = spec.indexOf('-')
            if (dash < 0) return null
            val a = spec.substring(0, dash).trim()
            val b = spec.substring(dash + 1).trim()
            return when {
                a.isEmpty() && b.isNotEmpty() -> b.toLongOrNull()?.let { n -> (size - n.coerceAtMost(size.toLong()).toInt()) until size }
                a.isNotEmpty() -> {
                    val start = a.toLongOrNull() ?: return null
                    if (start >= size) return null
                    val end = b.toLongOrNull()?.coerceAtMost(size - 1L) ?: (size - 1L)
                    if (end < start) null else start.toInt()..end.toInt()
                }
                else -> null
            }
        }
    }
}

/** 16-bit PCM WAV encoding of interleaved stereo float frames. */
object Wav {
    fun stereo16(frames: FloatArray, sampleRate: Int, leadFrames: Int = 0, trailFrames: Int = 0): ByteArray {
        val count = frames.size / 2 + leadFrames + trailFrames
        val dataBytes = count * 4
        val out = ByteArray(44 + dataBytes)
        fun int(at: Int, v: Int) { out[at] = v.toByte(); out[at + 1] = (v shr 8).toByte(); out[at + 2] = (v shr 16).toByte(); out[at + 3] = (v shr 24).toByte() }
        fun short(at: Int, v: Int) { out[at] = v.toByte(); out[at + 1] = (v shr 8).toByte() }
        "RIFF".toByteArray().copyInto(out, 0)
        int(4, 36 + dataBytes)
        "WAVEfmt ".toByteArray().copyInto(out, 8)
        int(16, 16)
        short(20, 1)
        short(22, 2)
        int(24, sampleRate)
        int(28, sampleRate * 4)
        short(32, 4)
        short(34, 16)
        "data".toByteArray().copyInto(out, 36)
        int(40, dataBytes)
        // TPDF dither keeps quiet parts of the sweep free of quantization distortion.
        val random = Random(1)
        var at = 44 + leadFrames * 4
        for (v in frames) {
            val dither = random.nextFloat() - random.nextFloat()
            val s = (v.coerceIn(-1f, 1f) * 32_767f + dither).roundToInt().coerceIn(-32_768, 32_767)
            short(at, s)
            at += 2
        }
        return out
    }
}
