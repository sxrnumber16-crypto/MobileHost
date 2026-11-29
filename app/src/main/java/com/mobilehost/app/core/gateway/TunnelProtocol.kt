package com.mobilehost.app.core.gateway

import java.io.DataInput
import java.io.DataOutput
import java.io.EOFException

/**
 * MobileHost tunnel protocol (Phase 4) — the wire format between the
 * app and a self-hosted gateway (reference implementation:
 * gateway-server/gateway.py).
 *
 * Framing: every message is one frame — a 4-byte big-endian length
 * followed by that many bytes of UTF-8 JSON. The JSON object always
 * carries a "type" field:
 *
 * - "hello"        app → gateway: {token, client}
 * - "hello_ack"    gateway → app: handshake accepted
 * - "register"     app → gateway: {route, projectId}
 * - "register_ack" gateway → app: {route, publicUrl}
 * - "request"      gateway → app: {id, method, path, headers, body}
 *                  path is the full public path (/<route>/…); body is
 *                  base64, "" when empty
 * - "response"     app → gateway: {id, status, headers, body}
 * - "ping"/"pong"  keepalive, either direction
 *
 * After registering a route the gateway injects a "request" for
 * /<route>/[HEALTH_PATH_SUFFIX] (or the bare /[HEALTH_PATH_SUFFIX]);
 * only when that request has been answered is the route verified.
 *
 * This file is pure Kotlin/JVM — no Android imports, no sockets — so
 * the codec is fully unit-testable. The JSON reader/writer is a small
 * self-contained implementation: the project has no JSON library and
 * the protocol only needs flat objects with one nested string map.
 */
sealed interface TunnelMessage {
    data class Hello(val token: String, val clientName: String) : TunnelMessage
    data object HelloAck : TunnelMessage
    data class Register(val route: String, val projectId: String) : TunnelMessage
    data class RegisterAck(val route: String, val publicUrl: String) : TunnelMessage
    data class Request(
        val id: String,
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val bodyBase64: String
    ) : TunnelMessage

    data class Response(
        val id: String,
        val status: Int,
        val headers: Map<String, String>,
        val bodyBase64: String
    ) : TunnelMessage

    data object Ping : TunnelMessage
    data object Pong : TunnelMessage
}

class ProtocolException(message: String) : Exception(message)

object TunnelProtocol {

    /** Hard cap on one frame's payload; protects both peers from a hostile length prefix. */
    const val MAX_FRAME_BYTES: Int = 16 * 1024 * 1024

    /** Final path segment of the gateway's route health-check request. */
    const val HEALTH_PATH_SUFFIX: String = "__mobilehost_health"

    // ---- message <-> JSON ----

    fun messageToJson(message: TunnelMessage): String {
        val fields = LinkedHashMap<String, Any?>()
        when (message) {
            is TunnelMessage.Hello -> {
                fields["type"] = "hello"
                fields["token"] = message.token
                fields["client"] = message.clientName
            }
            TunnelMessage.HelloAck -> fields["type"] = "hello_ack"
            is TunnelMessage.Register -> {
                fields["type"] = "register"
                fields["route"] = message.route
                fields["projectId"] = message.projectId
            }
            is TunnelMessage.RegisterAck -> {
                fields["type"] = "register_ack"
                fields["route"] = message.route
                fields["publicUrl"] = message.publicUrl
            }
            is TunnelMessage.Request -> {
                fields["type"] = "request"
                fields["id"] = message.id
                fields["method"] = message.method
                fields["path"] = message.path
                fields["headers"] = message.headers
                fields["body"] = message.bodyBase64
            }
            is TunnelMessage.Response -> {
                fields["type"] = "response"
                fields["id"] = message.id
                fields["status"] = message.status
                fields["headers"] = message.headers
                fields["body"] = message.bodyBase64
            }
            TunnelMessage.Ping -> fields["type"] = "ping"
            TunnelMessage.Pong -> fields["type"] = "pong"
        }
        return MiniJson.stringify(fields)
    }

    /** Parses one frame payload back into a [TunnelMessage]. */
    fun messageFromJson(json: String): TunnelMessage {
        val root = MiniJson.parse(json)
        val obj = root as? Map<*, *>
            ?: throw ProtocolException("Tunnel message is not a JSON object")
        fun stringField(name: String): String =
            obj[name] as? String ?: throw ProtocolException("Missing string field '$name'")
        fun headersField(): Map<String, String> {
            val raw = obj["headers"] as? Map<*, *> ?: return emptyMap()
            val out = LinkedHashMap<String, String>()
            for ((k, v) in raw) {
                if (k is String && v is String) out[k] = v
            }
            return out
        }
        return when (val type = obj["type"] as? String) {
            "hello" -> TunnelMessage.Hello(stringField("token"), stringField("client"))
            "hello_ack" -> TunnelMessage.HelloAck
            "register" -> TunnelMessage.Register(stringField("route"), stringField("projectId"))
            "register_ack" -> TunnelMessage.RegisterAck(stringField("route"), stringField("publicUrl"))
            "request" -> TunnelMessage.Request(
                id = stringField("id"),
                method = stringField("method"),
                path = stringField("path"),
                headers = headersField(),
                bodyBase64 = obj["body"] as? String ?: ""
            )
            "response" -> TunnelMessage.Response(
                id = stringField("id"),
                status = (obj["status"] as? Number)?.toInt()
                    ?: throw ProtocolException("Missing numeric field 'status'"),
                headers = headersField(),
                bodyBase64 = obj["body"] as? String ?: ""
            )
            "ping" -> TunnelMessage.Ping
            "pong" -> TunnelMessage.Pong
            else -> throw ProtocolException("Unknown tunnel message type: $type")
        }
    }

    // ---- framing ----

    /** Encodes a message as one complete frame (length prefix + JSON payload). */
    fun encodeFrame(message: TunnelMessage): ByteArray =
        encodePayload(messageToJson(message).toByteArray(Charsets.UTF_8))

    /** Wraps raw payload bytes in a length-prefixed frame. */
    fun encodePayload(payload: ByteArray): ByteArray {
        if (payload.size > MAX_FRAME_BYTES) {
            throw ProtocolException("Frame payload too large: ${payload.size} bytes")
        }
        val out = ByteArray(4 + payload.size)
        out[0] = (payload.size ushr 24).toByte()
        out[1] = (payload.size ushr 16).toByte()
        out[2] = (payload.size ushr 8).toByte()
        out[3] = payload.size.toByte()
        payload.copyInto(out, destinationOffset = 4)
        return out
    }

    /** Decodes one frame payload into a message. */
    fun decodePayload(payload: ByteArray): TunnelMessage =
        messageFromJson(String(payload, Charsets.UTF_8))

    /** Writes one frame to a stream. Callers must serialise writes per connection. */
    fun writeFrame(output: DataOutput, message: TunnelMessage) {
        output.write(encodeFrame(message))
    }

    /**
     * Reads one frame from a stream. Returns null on a clean EOF
     * before the first length byte (peer closed politely); throws
     * [EOFException] on a truncated frame and [ProtocolException] on
     * an oversized length prefix.
     */
    fun readFrame(input: DataInput): ByteArray? {
        val first = try {
            input.readUnsignedByte()
        } catch (e: EOFException) {
            return null
        }
        val header = ByteArray(4)
        header[0] = first.toByte()
        input.readFully(header, 1, 3)
        val length = lengthFromHeader(header, 0)
        val payload = ByteArray(length)
        input.readFully(payload)
        return payload
    }

    internal fun lengthFromHeader(bytes: ByteArray, offset: Int): Int {
        val length = ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
        if (length < 0 || length > MAX_FRAME_BYTES) {
            throw ProtocolException("Invalid frame length: $length")
        }
        return length
    }
}

/**
 * Incremental frame decoder for chunk-oriented readers: feed bytes as
 * they arrive, get back every complete frame payload. Throws
 * [ProtocolException] on an oversized length prefix.
 */
class FrameDecoder {
    private var buffer = ByteArray(0)

    fun feed(chunk: ByteArray): List<ByteArray> {
        if (chunk.isNotEmpty()) buffer = buffer + chunk
        val frames = mutableListOf<ByteArray>()
        var offset = 0
        while (buffer.size - offset >= 4) {
            val length = TunnelProtocol.lengthFromHeader(buffer, offset)
            if (buffer.size - offset - 4 < length) break
            frames += buffer.copyOfRange(offset + 4, offset + 4 + length)
            offset += 4 + length
        }
        if (offset > 0) buffer = buffer.copyOfRange(offset, buffer.size)
        return frames
    }

    /** Bytes buffered for an incomplete frame (0 when frame-aligned). */
    val pendingBytes: Int get() = buffer.size
}

/**
 * Minimal JSON reader/writer covering exactly what the tunnel
 * protocol needs: objects, arrays, strings (with escapes), numbers,
 * booleans and null. Numbers parse as [Double]; integral numbers
 * write without a decimal point.
 */
internal object MiniJson {

    fun stringify(value: Any?): String {
        val sb = StringBuilder()
        writeValue(sb, value)
        return sb.toString()
    }

    private fun writeValue(sb: StringBuilder, value: Any?) {
        when (value) {
            null -> sb.append("null")
            is String -> writeString(sb, value)
            is Boolean -> sb.append(if (value) "true" else "false")
            is Int, is Long -> sb.append(value.toString())
            is Number -> {
                val d = value.toDouble()
                if (d.isFinite() && d == Math.floor(d) && Math.abs(d) < 1e15) {
                    sb.append(d.toLong().toString())
                } else {
                    sb.append(d.toString())
                }
            }
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) sb.append(',')
                    first = false
                    writeString(sb, k.toString())
                    sb.append(':')
                    writeValue(sb, v)
                }
                sb.append('}')
            }
            is List<*> -> {
                sb.append('[')
                value.forEachIndexed { i, v ->
                    if (i > 0) sb.append(',')
                    writeValue(sb, v)
                }
                sb.append(']')
            }
            else -> throw ProtocolException("Cannot encode as JSON: ${value.javaClass}")
        }
    }

    private fun writeString(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> {
                    if (c < ' ') {
                        sb.append(String.format("\\u%04x", c.code))
                    } else {
                        sb.append(c)
                    }
                }
            }
        }
        sb.append('"')
    }

    fun parse(text: String): Any? {
        val parser = Parser(text)
        val value = parser.readValue()
        parser.skipWhitespace()
        if (!parser.atEnd()) throw ProtocolException("Trailing characters after JSON value")
        return value
    }

    private class Parser(private val text: String) {
        private var pos = 0

        fun atEnd(): Boolean = pos >= text.length

        fun skipWhitespace() {
            while (pos < text.length && text[pos] in " \t\r\n") pos++
        }

        fun readValue(): Any? {
            skipWhitespace()
            if (atEnd()) throw ProtocolException("Unexpected end of JSON")
            return when (text[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> readLiteral("true", true)
                'f' -> readLiteral("false", false)
                'n' -> readLiteral("null", null)
                else -> readNumber()
            }
        }

        private fun readObject(): Map<String, Any?> {
            expect('{')
            val out = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (tryConsume('}')) return out
            while (true) {
                skipWhitespace()
                val key = readString()
                skipWhitespace()
                expect(':')
                out[key] = readValue()
                skipWhitespace()
                if (tryConsume('}')) return out
                expect(',')
            }
        }

        private fun readArray(): List<Any?> {
            expect('[')
            val out = mutableListOf<Any?>()
            skipWhitespace()
            if (tryConsume(']')) return out
            while (true) {
                out += readValue()
                skipWhitespace()
                if (tryConsume(']')) return out
                expect(',')
            }
        }

        private fun readString(): String {
            expect('"')
            val sb = StringBuilder()
            while (true) {
                if (atEnd()) throw ProtocolException("Unterminated JSON string")
                val c = text[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (atEnd()) throw ProtocolException("Unterminated JSON escape")
                        when (val e = text[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'u' -> {
                                if (pos + 4 > text.length) {
                                    throw ProtocolException("Truncated \\u escape")
                                }
                                val hex = text.substring(pos, pos + 4)
                                pos += 4
                                val code = hex.toIntOrNull(16)
                                    ?: throw ProtocolException("Invalid \\u escape: $hex")
                                sb.append(code.toChar())
                            }
                            else -> throw ProtocolException("Invalid JSON escape: \\$e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun readNumber(): Double {
            val start = pos
            if (pos < text.length && text[pos] == '-') pos++
            while (pos < text.length && text[pos] in "0123456789.eE+-") pos++
            val raw = text.substring(start, pos)
            return raw.toDoubleOrNull()
                ?: throw ProtocolException("Invalid JSON number: '$raw'")
        }

        private fun readLiteral(word: String, value: Any?): Any? {
            if (!text.regionMatches(pos, word, 0, word.length)) {
                throw ProtocolException("Invalid JSON literal at $pos")
            }
            pos += word.length
            return value
        }

        private fun expect(c: Char) {
            if (atEnd() || text[pos] != c) throw ProtocolException("Expected '$c' at $pos")
            pos++
        }

        private fun tryConsume(c: Char): Boolean {
            if (!atEnd() && text[pos] == c) {
                pos++
                return true
            }
            return false
        }
    }
}
