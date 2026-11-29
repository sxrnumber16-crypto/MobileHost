package com.mobilehost.app.core.server

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale

/**
 * A tiny HTTP reverse proxy (Phase 5/6): forwards one request to an
 * app process on 127.0.0.1:<targetPort> — a Node.js or Python app
 * started by RuntimeManager — and returns its real response. Used as
 * the requestHandler of a [StaticFileServer], so the project's
 * public port is the proxy and the app itself stays on a private
 * offset port that only the proxy talks to.
 *
 * If the app process is not reachable the answer is a truthful 502
 * with the real connection error — the proxy never invents a
 * response on the app's behalf.
 */
class ProxyHandler(
    private val targetHost: String = "127.0.0.1",
    private val targetPort: Int,
    private val onLog: (String) -> Unit = {}
) {

    fun handle(request: DynamicRequest): DynamicResponse {
        return try {
            forward(request)
        } catch (e: Exception) {
            onLog("Proxy to $targetHost:$targetPort failed: ${e.message}")
            DynamicResponse.text(
                502,
                "Bad Gateway: the app process on port $targetPort is not reachable (${e.message})"
            )
        }
    }

    private fun forward(request: DynamicRequest): DynamicResponse {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(targetHost, targetPort), CONNECT_TIMEOUT_MILLIS)
            socket.soTimeout = READ_TIMEOUT_MILLIS
            val out = socket.getOutputStream()
            val head = buildString {
                append(request.method).append(' ').append(request.target).append(" HTTP/1.1\r\n")
                append("Host: $targetHost:$targetPort\r\n")
                for ((name, value) in request.headers) {
                    // Hop-by-hop and framing headers are rebuilt, not copied.
                    if (name in SKIP_REQUEST_HEADERS) continue
                    append(name).append(": ").append(value).append("\r\n")
                }
                append("Content-Length: ").append(request.body.size).append("\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(head.toByteArray(Charsets.ISO_8859_1))
            if (request.body.isNotEmpty()) out.write(request.body)
            out.flush()

            val input = socket.getInputStream()
            val statusLine = readLine(input)
                ?: return DynamicResponse.text(502, "Bad Gateway: empty response from app process")
            val status = statusLine.split(' ').getOrNull(1)?.toIntOrNull()
                ?: return DynamicResponse.text(502, "Bad Gateway: malformed response from app process")
            val headers = LinkedHashMap<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase(Locale.US)] =
                        line.substring(colon + 1).trim()
                }
            }
            val body = readBody(input, headers)
            val extra = headers.filterKeys {
                it != "content-type" && it != "content-length" &&
                    it != "transfer-encoding" && it != "connection"
            }
            return DynamicResponse(status, headers["content-type"], body, extra)
        }
    }

    private fun readBody(input: InputStream, headers: Map<String, String>): ByteArray {
        val transferEncoding = headers["transfer-encoding"]?.lowercase(Locale.US) ?: ""
        if ("chunked" in transferEncoding) return readChunked(input)
        val length = headers["content-length"]?.toIntOrNull()
        if (length != null) return readExactly(input, length.coerceAtLeast(0))
        // No length and not chunked: with "Connection: close" the
        // body runs to end of stream.
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(16 * 1024)
        while (true) {
            val read = input.read(chunk)
            if (read < 0) break
            buffer.write(chunk, 0, read)
            if (buffer.size() > MAX_BODY_BYTES) break
        }
        return buffer.toByteArray()
    }

    private fun readChunked(input: InputStream): ByteArray {
        val buffer = ByteArrayOutputStream()
        while (true) {
            val sizeLine = readLine(input) ?: break
            val size = sizeLine.substringBefore(';').trim().toIntOrNull(16) ?: break
            if (size <= 0) {
                // Trailer section: consume until the blank line.
                while (true) {
                    val trailer = readLine(input)
                    if (trailer.isNullOrEmpty()) break
                }
                break
            }
            buffer.write(readExactly(input, size))
            // Chunk data is followed by CRLF.
            readLine(input)
            if (buffer.size() > MAX_BODY_BYTES) break
        }
        return buffer.toByteArray()
    }

    /** Reads one CRLF/LF-terminated line as ISO-8859-1 (header bytes are 1:1). Null at clean EOF. */
    private fun readLine(input: InputStream): String? {
        val buffer = ByteArrayOutputStream()
        while (buffer.size() < MAX_LINE_BYTES) {
            val b = input.read()
            if (b < 0) return if (buffer.size() == 0) null else buffer.toString(Charsets.ISO_8859_1)
            if (b == '\n'.code) break
            buffer.write(b)
        }
        return buffer.toString(Charsets.ISO_8859_1).trimEnd('\r')
    }

    private fun readExactly(input: InputStream, count: Int): ByteArray {
        val buffer = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val read = input.read(buffer, offset, count - offset)
            if (read < 0) break
            offset += read
        }
        return if (offset == count) buffer else buffer.copyOf(offset)
    }

    companion object {
        private const val CONNECT_TIMEOUT_MILLIS = 5_000
        private const val READ_TIMEOUT_MILLIS = 30_000
        private const val MAX_BODY_BYTES = 32 * 1024 * 1024
        private const val MAX_LINE_BYTES = 64 * 1024
        private val SKIP_REQUEST_HEADERS = setOf(
            "host", "connection", "content-length", "transfer-encoding",
            "keep-alive", "proxy-connection", "te", "trailer", "upgrade"
        )
    }
}
