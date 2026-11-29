package com.mobilehost.app.core.server

import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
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
 * A small, dependency-free HTTP/1.1 static file server for one project.
 *
 * Deliberately narrow: GET and HEAD only, no directory listing, no
 * scripting, one document root, canonical-path containment on every
 * request (see [RequestPath]). Connections are answered with
 * "Connection: close" — simple and robust for local hosting; keep-alive
 * is a later optimisation, not a correctness feature.
 *
 * Binds the wildcard address so the site is reachable at 127.0.0.1 and
 * on the local network (same Wi-Fi), which is the point of hosting from
 * the phone. Public internet access still requires the Phase 4 gateway.
 */
class StaticFileServer(
    private val port: Int,
    private val documentRoot: File,
    private val onAccessLog: (String) -> Unit = {}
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
                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                val requestLine = reader.readLine()
                if (requestLine.isNullOrBlank()) return
                requestsServed.incrementAndGet()
                // Drain headers (bounded); static serving needs none of them.
                var headerLines = 0
                while (headerLines < 100) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    headerLines++
                }
                val parts = requestLine.split(' ')
                if (parts.size < 2) {
                    writeResponse(socket.getOutputStream(), 400, "Bad Request", null, null, headOnly = false)
                    onAccessLog("BAD-REQUEST 400")
                    return
                }
                val method = parts[0].uppercase(Locale.US)
                val target = parts[1]
                if (method != "GET" && method != "HEAD") {
                    writeResponse(socket.getOutputStream(), 405, "Method Not Allowed", null, null, headOnly = false)
                    onAccessLog("$method $target 405")
                    return
                }
                val headOnly = method == "HEAD"
                when (val resolution = RequestPath.resolve(documentRoot, target)) {
                    is RequestPath.Resolution.Serve -> {
                        val file = resolution.file
                        writeResponse(
                            socket.getOutputStream(), 200, "OK",
                            file, MimeTypes.forFile(file), headOnly
                        )
                        onAccessLog("$method $target 200 ${file.length()}B")
                    }
                    RequestPath.Resolution.NotFound -> {
                        writeResponse(socket.getOutputStream(), 404, "Not Found", null, null, headOnly)
                        onAccessLog("$method $target 404")
                    }
                    RequestPath.Resolution.Forbidden -> {
                        writeResponse(socket.getOutputStream(), 403, "Forbidden", null, null, headOnly)
                        onAccessLog("$method $target 403")
                    }
                }
            } catch (_: Exception) {
                // A broken client connection must never take the server down.
            }
        }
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
}
