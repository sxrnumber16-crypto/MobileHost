package com.mobilehost.app

import com.mobilehost.app.core.gateway.FrameDecoder
import com.mobilehost.app.core.gateway.ProtocolException
import com.mobilehost.app.core.gateway.TunnelMessage
import com.mobilehost.app.core.gateway.TunnelProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException

/** Unit tests for the Phase 4 tunnel protocol codec (pure JVM). */
class TunnelProtocolTest {

    @Test
    fun `frame encode then stream read round-trips the payload`() {
        val message = TunnelMessage.Register(route = "blog", projectId = "p_123")
        val bytes = ByteArrayOutputStream()
        TunnelProtocol.writeFrame(DataOutputStream(bytes), message)

        val input = DataInputStream(ByteArrayInputStream(bytes.toByteArray()))
        val payload = TunnelProtocol.readFrame(input)
        assertTrue(payload != null)
        assertEquals(message, TunnelProtocol.decodePayload(payload!!))
        // Stream is now at a clean EOF: a further read reports null.
        assertEquals(null, TunnelProtocol.readFrame(input))
    }

    @Test
    fun `frame decoder reassembles a frame fed in pieces`() {
        val message = TunnelMessage.HelloAck
        val frame = TunnelProtocol.encodeFrame(message)
        val decoder = FrameDecoder()
        val emitted = mutableListOf<ByteArray>()
        // Feed one byte at a time: nothing may be emitted early.
        frame.forEachIndexed { index, byte ->
            val out = decoder.feed(byteArrayOf(byte))
            if (index < frame.lastIndex) {
                assertTrue("emitted early at byte $index", out.isEmpty())
            } else {
                emitted += out
            }
        }
        assertEquals(1, emitted.size)
        assertEquals(message, TunnelProtocol.decodePayload(emitted[0]))
        assertEquals(0, decoder.pendingBytes)
    }

    @Test
    fun `frame decoder splits two frames fed in one chunk`() {
        val first = TunnelMessage.Ping
        val second = TunnelMessage.Pong
        val chunk = TunnelProtocol.encodeFrame(first) + TunnelProtocol.encodeFrame(second)
        val frames = FrameDecoder().feed(chunk)
        assertEquals(2, frames.size)
        assertEquals(first, TunnelProtocol.decodePayload(frames[0]))
        assertEquals(second, TunnelProtocol.decodePayload(frames[1]))
    }

    @Test
    fun `hello message round-trips through JSON`() {
        val message = TunnelMessage.Hello(token = "s3cret \"quoted\" \\ token", clientName = "Pixel 8")
        val json = TunnelProtocol.messageToJson(message)
        assertEquals(message, TunnelProtocol.messageFromJson(json))
    }

    @Test
    fun `request message round-trips through JSON with headers and body`() {
        val message = TunnelMessage.Request(
            id = "req-42",
            method = "POST",
            path = "/blog/submit?x=1&y=ü",
            headers = mapOf(
                "Content-Type" to "application/x-www-form-urlencoded",
                "X-Test" to "välue with spaces"
            ),
            bodyBase64 = "aGVsbG8="
        )
        val roundTripped = TunnelProtocol.messageFromJson(TunnelProtocol.messageToJson(message))
        assertEquals(message, roundTripped)
    }

    @Test
    fun `response message round-trips through JSON`() {
        val message = TunnelMessage.Response(
            id = "req-42",
            status = 404,
            headers = mapOf("Content-Type" to "text/html", "Content-Length" to "9"),
            bodyBase64 = "bm90IGZvdW5k"
        )
        val roundTripped = TunnelProtocol.messageFromJson(TunnelProtocol.messageToJson(message))
        assertEquals(message, roundTripped)
    }

    @Test
    fun `register ack round-trips through JSON`() {
        val message = TunnelMessage.RegisterAck(
            route = "blog",
            publicUrl = "https://gw.example.com/blog/"
        )
        assertEquals(
            message,
            TunnelProtocol.messageFromJson(TunnelProtocol.messageToJson(message))
        )
    }

    @Test
    fun `oversized payload is rejected on encode`() {
        val huge = ByteArray(TunnelProtocol.MAX_FRAME_BYTES + 1)
        assertThrows(ProtocolException::class.java) {
            TunnelProtocol.encodePayload(huge)
        }
    }

    @Test
    fun `oversized length prefix is rejected by the decoder`() {
        val decoder = FrameDecoder()
        val bogusHeader = byteArrayOf(0x7F, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
        assertThrows(ProtocolException::class.java) {
            decoder.feed(bogusHeader)
        }
    }

    @Test
    fun `oversized length prefix is rejected by the stream reader`() {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply {
            writeInt(TunnelProtocol.MAX_FRAME_BYTES + 1)
            flush()
        }
        assertThrows(ProtocolException::class.java) {
            TunnelProtocol.readFrame(DataInputStream(ByteArrayInputStream(bytes.toByteArray())))
        }
    }

    @Test
    fun `truncated frame throws instead of returning partial data`() {
        val frame = TunnelProtocol.encodeFrame(TunnelMessage.Ping)
        val truncated = frame.copyOf(frame.size - 1)
        try {
            TunnelProtocol.readFrame(DataInputStream(ByteArrayInputStream(truncated)))
            fail("expected EOFException for a truncated frame")
        } catch (expected: EOFException) {
            // truth: a cut-off frame is an error, never a short message
        }
    }

    @Test
    fun `malformed JSON and unknown types are rejected`() {
        assertThrows(ProtocolException::class.java) {
            TunnelProtocol.messageFromJson("{not json")
        }
        assertThrows(ProtocolException::class.java) {
            TunnelProtocol.messageFromJson("""{"type":"teleport"}""")
        }
        assertThrows(ProtocolException::class.java) {
            TunnelProtocol.messageFromJson("""{"type":"hello"}""")
        }
    }
}
