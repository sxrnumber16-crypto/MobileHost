package com.mobilehost.app.core.server

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * A small, dependency-free HTTP/1.1 server for one project.
 *
 * Core behaviour (Phase 2): GET and HEAD only, no directory listing,
 * no scripting, one document root, canonical-path containment on
 * every request (see [RequestPath]). Connections are answered with
 * "Connection: close" — simple and robust for local hosting.
 *
 * Phase 5 adds two optional hooks, both null by default:
 * - [dynamicHandler] is consulted for requests that resolve to a
 *   real file in the document root (PHP CGI dispatch uses it). A
 *   null answer falls back to static serving; POST is admitted so
 *   dynamic handlers can receive form/API bodies.
 * - [requestHandler] replaces file resolution entirely (the
 *   Node/Python reverse proxy uses it): every well-formed request is
 *   handed over, whatever its path or method.
 * With both null the server behaves exactly as it did in Phase 2.
 *
 * Binds the wildcard address so the site is reachable at 127.0.0.1 and
 * on the local network (same Wi-Fi), which is the point of hosting from
 * the phone. Public internet access still requires the Phase 4 gateway.
 */
class StaticFileServer(
    private val port: Int,
    private val documentRoot: File,
    private val onAccessLog: (String) -> Unit = {},
    private val dynamicHandler: DynamicHandler? = null,
    private val requestHandler: DynamicHandler? = null
) {
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var running = false
    private var acceptThread: Thread? = null
    private val connectionPool = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "mobilehost-http-conn").apply { isDaemon = true }
    }
    private val requestsServed = AtomicLong(0)

    val isRunning: Boolean get() = running

    /** Wall-clock time of the successful [start], 0 if never started. */
    var startedAtMillis: Long = 0L
        private set

    /** Total requests handled since [start], including error replies. */
    val requestCount: Long get() = requestsServed.get()

    /**
     * Real liveness for the Phase 3 watchdog: the server socket must
     * still be open AND the accept thread must still be alive. Either
     * one gone means this instance serves nothing, whatever the flags
     * say.
     */
    fun isAlive(): Boolean {
        val socket = serverSocket ?: return false
        return running && !socket.isClosed && acceptThread?.isAlive == true
    }

    /** Binds and starts accepting. Throws if the port is unavailable. */
    fun start() {
        check(!running) { "Server already running on port $port" }
        val socket = ServerSocket(port)
        serverSocket = socket
        running = true
        startedAtMillis = System.currentTimeMillis()
        acceptThread = Thread({ acceptLoop(socket) }, "mobilehost-http-$port")
            .apply { isDaemon = true; start() }
    }

    fun stop() {
        running = false
        try {
            serverSocket?.close()
        } catch (_: Exception) {
            // Closing an already-closed socket is not an error here.
        }
        serverSocket = null
        acceptThread = null
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (running) {
            val client: Socket? = try {
                socket.accept()
            } catch (e: Exception) {
                // Socket closed by stop(), or a transient accept failure.
                null
            }
            if (client == null) {
                if (!running) break else continue
            }
            connectionPool.execute { handle(client) }
        }
    }

    private fun handle(client: Socket) {
        client.use { socket ->
            try {
                socket.soTimeout = 15_000
                val input = socket.getInputStream()
                val out = socket.getOutputStream()
                val head = readHead(input) ?: return
                // ISO-8859-1 keeps header bytes 1:1; request targets
                // are percent-decoded later, per component.
                val lines = String(head, Charsets.ISO_8859_1)
                    .split('\n')
                    .map { it.trimEnd('\r') }
                val requestLine = lines.firstOrNull()?.trim().orEmpty()
                if (requestLine.isBlank()) return
                requestsServed.incrementAndGet()
                val headers = LinkedHashMap<String, String>()
                for (line in lines.drop(1)) {
                    if (line.isBlank()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        headers[line.substring(0, colon).trim().lowercase(Locale.US)] =
                            line.substring(colon + 1).trim()
                    }
                }
                val parts = requestLine.split(' ')
                if (parts.size < 2) {
                    writeResponse(out, 400, "Bad Request", null, null, headOnly = false)
                    onAccessLog("BAD-REQUEST 400")
                    return
                }
                val method = parts[0].uppercase(Locale.US)
                val target = parts[1]
                val headOnly = method == "HEAD"
                val hasHooks = dynamicHandler != null || requestHandler != null
                if (!hasHooks && method != "GET" && method != "HEAD") {
                    writeResponse(out, 405, "Method Not Allowed", null, null, headOnly = false)
                    onAccessLog("$method $target 405")
                    return
                }
                // Bodies are only read when a hook can consume them;
                // the static path never looks at a request body.
                var body = ByteArray(0)
                if (hasHooks) {
                    val length = headers["content-length"]?.toIntOrNull() ?: 0
                    if (length > MAX_BODY_BYTES) {
                        writeResponse(out, 413, "Payload Too Large", null, null, headOnly)
                        onAccessLog("$method $target 413")
                        return
                    }
                    if (length > 0) body = readExactly(input, length)
                }
                val pathOnly = target.substringBefore('?').substringBefore('#')
                val query = target
                    .substringAfter('?', missingDelimiterValue = "")
                    .substringBefore('#')
                    .takeIf { target.contains('?') }

                val catchAll = requestHandler
                if (catchAll != null) {
                    val request = DynamicRequest(
                        method, target, pathOnly, query, headers, body, documentRoot
                    )
                    val response = try {
                        catchAll.handle(request)
                    } catch (e: Exception) {
                        onAccessLog("$method $target handler-error ${e.message}")
                        null
                    }
                    if (response != null) {
                        writeDynamicResponse(out, response, headOnly)
                        onAccessLog("$method $target ${response.status}")
                    } else {
                        writeResponse(out, 502, "Bad Gateway", null, null, headOnly)
                        onAccessLog("$method $target 502")
                    }
                    return
                }

                when (val resolution = RequestPath.resolve(documentRoot, target)) {
                    is RequestPath.Resolution.Serve -> {
                        val file = resolution.file
                        val handler = dynamicHandler
                        if (handler != null &&
                            (method == "GET" || method == "HEAD" || method == "POST")
                        ) {
                            val dynamic = try {
                                handler.handle(
                                    DynamicRequest(
                                        method, target, pathOnly, query, headers, body, file
                                    )
                                )
                            } catch (e: Exception) {
                                onAccessLog("$method $target dynamic-error ${e.message}")
                                null
                            }
                            if (dynamic != null) {
                                writeDynamicResponse(out, dynamic, headOnly)
                                onAccessLog("$method $target ${dynamic.status} (dynamic)")
                                return
                            }
                        }
                        if (method != "GET" && method != "HEAD") {
                            writeResponse(out, 405, "Method Not Allowed", null, null, headOnly)
                            onAccessLog("$method $target 405")
                            return
                        }
                        writeResponse(out, 200, "OK", file, MimeTypes.forFile(file), headOnly)
                        onAccessLog("$method $target 200 ${file.length()}B")
                    }
                    RequestPath.Resolution.NotFound -> {
                        writeResponse(out, 404, "Not Found", null, null, headOnly)
                        onAccessLog("$method $target 404")
                    }
                    RequestPath.Resolution.Forbidden -> {
                        writeResponse(out, 403, "Forbidden", null, null, headOnly)
                        onAccessLog("$method $target 403")
                    }
                }
            } catch (_: Exception) {
                // A broken client connection must never take the server down.
            }
        }
    }

    /**
     * Reads the request head (request line + headers) byte by byte
     * until the blank-line terminator. Byte-wise reading matters: a
     * buffered reader would swallow body bytes that a dynamic
     * handler still needs. Returns null on an empty stream.
     */
    private fun readHead(input: InputStream): ByteArray? {
        val buffer = ByteArrayOutputStream(2048)
        var prev = -1
        var crlfProgress = 0 // progress through the \r\n\r\n terminator
        while (buffer.size() < MAX_HEAD_BYTES) {
            val b = input.read()
            if (b < 0) break
            buffer.write(b)
            if (b == '\n'.code && prev == '\n'.code) break // LF-only terminator
            crlfProgress = when {
                (crlfProgress == 0 || crlfProgress == 2) && b == '\r'.code -> crlfProgress + 1
                (crlfProgress == 1 || crlfProgress == 3) && b == '\n'.code -> crlfProgress + 1
                b == '\r'.code -> 1
                else -> 0
            }
            if (crlfProgress == 4) break
            prev = b
        }
        val bytes = buffer.toByteArray()
        return if (bytes.isEmpty()) null else bytes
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

    private fun writeDynamicResponse(out: OutputStream, response: DynamicResponse, headOnly: Boolean) {
        val headers = buildString {
            append("HTTP/1.1 ${response.status} ${reasonPhrase(response.status)}\r\n")
            append("Content-Type: ${response.contentType ?: "text/html"}\r\n")
            append("Content-Length: ${response.body.size}\r\n")
            for ((name, value) in response.extraHeaders) {
                val lower = name.lowercase(Locale.US)
                if (lower == "content-length" || lower == "content-type" || lower == "connection") {
                    continue
                }
                append("$name: $value\r\n")
            }
            append("Connection: close\r\n")
            append("\r\n")
        }
        out.write(headers.toByteArray(Charsets.UTF_8))
        if (!headOnly) out.write(response.body)
        out.flush()
    }

    private fun reasonPhrase(status: Int): String = when (status) {
        200 -> "OK"
        201 -> "Created"
        204 -> "No Content"
        301 -> "Moved Permanently"
        302 -> "Found"
        304 -> "Not Modified"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        403 -> "Forbidden"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        500 -> "Internal Server Error"
        502 -> "Bad Gateway"
        504 -> "Gateway Timeout"
        else -> "Status"
    }

    private fun writeResponse(
        out: OutputStream,
        status: Int,
        reason: String,
        file: File?,
        mime: String?,
        headOnly: Boolean
    ) {
        val body: ByteArray? = if (file == null) {
            "$status $reason".toByteArray(Charsets.UTF_8)
        } else {
            null
        }
        val contentLength = file?.length() ?: (body?.size?.toLong() ?: 0L)
        val headers = buildString {
            append("HTTP/1.1 $status $reason\r\n")
            append("Content-Type: ${mime ?: "text/plain"}\r\n")
            append("Content-Length: $contentLength\r\n")
            if (file != null) {
                append("Last-Modified: ${httpDate(file.lastModified())}\r\n")
            }
            append("Connection: close\r\n")
            append("\r\n")
        }
        out.write(headers.toByteArray(Charsets.UTF_8))
        if (!headOnly) {
            if (file != null) {
                file.inputStream().use { input ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                    }
                }
            } else if (body != null) {
                out.write(body)
            }
        }
        out.flush()
    }

    private fun httpDate(millis: Long): String {
        val format = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
        format.timeZone = TimeZone.getTimeZone("GMT")
        return format.format(Date(millis))
    }

    companion object {
        /** Largest request head (request line + headers) accepted. */
        private const val MAX_HEAD_BYTES = 64 * 1024
        /** Largest request body handed to a dynamic handler. */
        private const val MAX_BODY_BYTES = 8 * 1024 * 1024
    }
}
