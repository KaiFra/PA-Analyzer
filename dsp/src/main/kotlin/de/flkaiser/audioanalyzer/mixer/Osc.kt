package de.flkaiser.audioanalyzer.mixer

import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

/** An OSC 1.0 message with int, float and string arguments (all that digital mixers need). */
data class OscMessage(val address: String, val arguments: List<Any> = emptyList()) {

    init {
        require(address.startsWith("/")) { "OSC address must start with /" }
        for (a in arguments) require(a is Int || a is Float || a is String) { "Unsupported OSC argument $a" }
    }

    constructor(address: String, vararg arguments: Any) : this(address, arguments.toList())

    val typeTags: String
        get() = "," + arguments.joinToString("") {
            when (it) {
                is Int -> "i"
                is Float -> "f"
                else -> "s"
            }
        }

    fun encode(): ByteArray {
        val out = ByteArrayOutputStream()
        writeString(out, address)
        writeString(out, typeTags)
        val buffer = ByteBuffer.allocate(4)
        for (a in arguments) {
            when (a) {
                is Int -> out.write(buffer.clear().putInt(a).array())
                is Float -> out.write(buffer.clear().putFloat(a).array())
                is String -> writeString(out, a)
            }
        }
        return out.toByteArray()
    }

    override fun toString(): String = address + arguments.joinToString("") { " $it" }

    companion object {
        private fun writeString(out: ByteArrayOutputStream, s: String) {
            val bytes = s.toByteArray(StandardCharsets.UTF_8)
            out.write(bytes)
            // At least one NUL, padded to a multiple of four bytes.
            repeat(4 - bytes.size % 4) { out.write(0) }
        }

        fun decode(data: ByteArray, length: Int = data.size): OscMessage {
            val buffer = ByteBuffer.wrap(data, 0, length)
            val address = readString(buffer)
            if (!buffer.hasRemaining()) return OscMessage(address)
            val tags = readString(buffer)
            require(tags.startsWith(",")) { "Missing OSC type tags" }
            val args = tags.drop(1).map { tag ->
                when (tag) {
                    'i' -> buffer.getInt()
                    'f' -> buffer.getFloat()
                    's' -> readString(buffer)
                    else -> throw IllegalArgumentException("Unsupported OSC type '$tag'")
                }
            }
            return OscMessage(address, args)
        }

        private fun readString(buffer: ByteBuffer): String {
            val start = buffer.position()
            var end = start
            while (end < buffer.limit() && buffer.get(end) != 0.toByte()) end++
            require(end < buffer.limit()) { "Unterminated OSC string" }
            val s = String(buffer.array(), start, end - start, StandardCharsets.UTF_8)
            val padded = (end - start) + (4 - (end - start) % 4)
            buffer.position(minOf(buffer.limit(), start + padded))
            return s
        }
    }
}

/**
 * Sends OSC messages over UDP to a mixer and reads its replies. Blocking: call it off the main
 * thread.
 */
class OscClient(val host: String, val port: Int, private val timeoutMs: Int = 1_000) : AutoCloseable {

    private val socket = DatagramSocket().apply { soTimeout = timeoutMs }
    private val target = InetSocketAddress(InetAddress.getByName(host), port)

    fun send(message: OscMessage) {
        val bytes = message.encode()
        socket.send(DatagramPacket(bytes, bytes.size, target))
    }

    /** Sends [messages] with a short pause between them, as mixers drop bursts of UDP packets. */
    fun sendAll(messages: List<OscMessage>, pauseMs: Long = 2) {
        for (m in messages) {
            send(m)
            if (pauseMs > 0) Thread.sleep(pauseMs)
        }
    }

    /** Sends [message] and waits for a reply on the same address; null on timeout. */
    fun query(message: OscMessage, replyAddress: String = message.address, timeoutMs: Int = this.timeoutMs): OscMessage? {
        socket.soTimeout = timeoutMs
        send(message)
        val buffer = ByteArray(1_536)
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val packet = DatagramPacket(buffer, buffer.size)
            try {
                socket.receive(packet)
            } catch (_: SocketTimeoutException) {
                return null
            }
            val reply = runCatching { OscMessage.decode(packet.data, packet.length) }.getOrNull() ?: continue
            if (reply.address == replyAddress) return reply
        }
        return null
    }

    override fun close() = socket.close()
}
