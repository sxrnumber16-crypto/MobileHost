package com.mobilehost.app.gateway

import com.mobilehost.app.core.common.GatewayState
import com.mobilehost.app.core.gateway.TunnelMessage
import com.mobilehost.app.core.gateway.TunnelProtocol
import com.mobilehost.app.core.logging.AppLogger
import com.mobilehost.app.core.server.RestartPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/** One public route: /<name>/… on the gateway → a local project's port. */
data class GatewayRoute(
    val name: String,
    val projectId: String,
    val localPort: Int
)

/** Everything one tunnel connection needs. The token is never logged. */
data class GatewayConfig(
    val host: String,
    val port: Int,
    val token: String,
    val clientName: String,
    val routes: List<GatewayRoute>
)

/**
 * The Phase 4 manual-gateway client: one outbound TCP tunnel to a
 * self-hosted gateway (reference server: gateway-server/gateway.py),
 * speaking [TunnelProtocol].
 *
 * Honesty rules, enforced here:
 * - [GatewayState.Connected] is published only after the gateway's
 *   hello_ack really arrives.
 * - A route's public URL appears only when its register_ack arrives.
 * - A route counts as verified only after the gateway's health-check
 *   request for it has been received and answered through the tunnel.
 * - A lost tunnel is retried under the bounded [RestartPolicy]
 *   (3 attempts, 2s/5s/15s backoff) and then reported as
 *   [GatewayState.Error] — never silently "connected" again.
 *
 * Incoming public requests are forwarded over real HTTP to the
 * matching project's server on 127.0.0.1:<port>; if that site is not
 * running locally, the visitor gets a truthful 502.
 */
@Singleton
class GatewayClient @Inject constructor(
    private val logger: AppLogger
) {
    private val _state = MutableStateFlow<GatewayState>(GatewayState.Disconnected)
    val state: StateFlow<GatewayState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var sessionJob: Job? = null

    @Volatile private var currentSocket: Socket? = null

    /** One live tunnel connection: its write side plus its config. */
    private class Session(
        val config: GatewayConfig,
        private val output: DataOutputStream
    ) {
        private val writeLock = Any()

        /** Frame writes are serialised — several coroutines share the tunnel. */
        fun send(message: TunnelMessage) {
            synchronized(writeLock) {
                TunnelProtocol.writeFrame(output, message)
                output.flush()
            }
        }
    }

    fun connect(config: GatewayConfig) {
        if (sessionJob?.isActive == true) {
            logger.w(TAG, "Gateway connect ignored — a connection attempt is already running")
            return
        }
        sessionJob = scope.launch {
            val policy = RestartPolicy()
            _state.value = GatewayState.Connecting
            logger.i(TAG, "Connecting to gateway ${config.host}:${config.port}…")
            var cause = "connection failed"
            while (isActive) {
                try {
                    runSession(config)
                    cause = "gateway closed the tunnel"
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    cause = e.message ?: e.javaClass.simpleName
                }
                if (!isActive) break
                val delayMillis = policy.nextRestartDelayMillis()
                if (delayMillis == null) {
                    _state.value = GatewayState.Error(
                        "Connection to ${config.host}:${config.port} lost ($cause); " +
                            "gave up after ${RestartPolicy.MAX_RESTARTS} reconnect attempts"
                    )
                    logger.e(TAG, "Gateway reconnect budget exhausted ($cause)")
                    break
                }
                _state.value = GatewayState.Reconnecting(policy.restartsUsed)
                logger.w(
                    TAG,
                    "Gateway connection lost ($cause); reconnect attempt " +
                        "${policy.restartsUsed} in ${delayMillis}ms"
                )
                delay(delayMillis)
            }
        }
    }

    fun disconnect() {
        sessionJob?.cancel()
        sessionJob = null
        // Closing the socket is what unblocks a read parked in runSession.
        closeCurrentSocket()
        _state.value = GatewayState.Disconnected
        logger.i(TAG, "Gateway disconnected by user")
    }

    /**
     * One tunnel session: handshake, route registration, then the
     * read loop. Returns only via exception (any close — clean or
     * not — is a loss the caller may retry).
     */
    private suspend fun runSession(config: GatewayConfig) {
        val socket = Socket()
        currentSocket = socket
        try {
            socket.connect(InetSocketAddress(config.host, config.port), CONNECT_TIMEOUT_MILLIS)
            socket.soTimeout = HANDSHAKE_TIMEOUT_MILLIS
            val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
            val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
            val session = Session(config, output)

            session.send(TunnelMessage.Hello(config.token, config.clientName))
            awaitHelloAck(session, input)
            // A disconnect() that landed during the handshake must not
            // leave a stale Connected state behind.
            if (!coroutineContext.isActive) throw CancellationException("Disconnected during handshake")
            socket.soTimeout = READ_TIMEOUT_MILLIS

            _state.value = GatewayState.Connected(endpoint = "${config.host}:${config.port}")
            logger.i(TAG, "Gateway handshake verified — tunnel is up")

            config.routes.forEach { route ->
                session.send(TunnelMessage.Register(route.name, route.projectId))
                logger.i(TAG, "Registering route '${route.name}' → local port ${route.localPort}")
            }

            val keepalive = scope.launch {
                while (isActive) {
                    delay(PING_INTERVAL_MILLIS)
                    runCatching { session.send(TunnelMessage.Ping) }
                        .onFailure { return@launch }
                }
            }
            try {
                readLoop(session, input)
            } finally {
                keepalive.cancel()
            }
        } finally {
            if (currentSocket === socket) currentSocket = null
            runCatching { socket.close() }
        }
    }

    private fun awaitHelloAck(session: Session, input: DataInputStream) {
        while (true) {
            val payload = TunnelProtocol.readFrame(input)
                ?: throw IOException("Gateway closed the connection during the handshake")
            when (val message = TunnelProtocol.decodePayload(payload)) {
                TunnelMessage.HelloAck -> return
                TunnelMessage.Ping -> session.send(TunnelMessage.Pong)
                else -> throw IOException("Unexpected message during handshake: $message")
            }
        }
    }

    private fun readLoop(session: Session, input: DataInputStream) {
        while (true) {
            val payload = TunnelProtocol.readFrame(input)
                ?: throw IOException("Gateway closed the tunnel")
            when (val message = TunnelProtocol.decodePayload(payload)) {
                TunnelMessage.Ping -> session.send(TunnelMessage.Pong)
                TunnelMessage.Pong -> Unit // keepalive answer; nothing to record
                is TunnelMessage.RegisterAck -> onRegisterAck(message)
                is TunnelMessage.Request -> {
                    // Forwarding can block on the local site; keep the
                    // read loop (and ping/pong) moving.
                    scope.launch { handleRequest(session, message) }
                }
                else -> logger.w(TAG, "Ignoring unexpected tunnel message: $message")
            }
        }
    }

    private fun onRegisterAck(message: TunnelMessage.RegisterAck) {
        updateConnected { connected ->
            connected.copy(
                publicRoutes = connected.publicRoutes + (message.route to message.publicUrl)
            )
        }
        logger.i(TAG, "Route '${message.route}' is public at ${message.publicUrl} (health check pending)")
    }

    private fun updateConnected(transform: (GatewayState.Connected) -> GatewayState.Connected) {
        val current = _state.value
        if (current is GatewayState.Connected) _state.value = transform(current)
    }

    // ---- public request handling ----

    private fun handleRequest(session: Session, request: TunnelMessage.Request) {
        val response = try {
            routeAndServe(session.config, request)
        } catch (e: Exception) {
            logger.w(TAG, "Tunnel request ${request.method} ${request.path} failed: ${e.message}")
            TunnelMessage.Response(
                id = request.id,
                status = 502,
                headers = mapOf("Content-Type" to "text/plain"),
                bodyBase64 = base64("This site is temporarily unavailable.".toByteArray(Charsets.UTF_8))
            )
        }
        runCatching { session.send(response) }
            .onFailure { logger.w(TAG, "Could not answer tunnel request ${request.id}: ${it.message}") }
    }

    private fun routeAndServe(config: GatewayConfig, request: TunnelMessage.Request): TunnelMessage.Response {
        val pathOnly = request.path.substringBefore('?')
        val query = request.path.substringAfter('?', missingDelimiterValue = "")
        val segments = pathOnly.trimStart('/').split('/')
        val routeName = segments.firstOrNull().orEmpty()
        val restPath = "/" + segments.drop(1).joinToString("/")

        // Gateway health check: the round-trip itself is the proof, so
        // it is answered here and never forwarded to the local site.
        if (restPath == "/${TunnelProtocol.HEALTH_PATH_SUFFIX}" ||
            pathOnly == "/${TunnelProtocol.HEALTH_PATH_SUFFIX}"
        ) {
            val route = config.routes.firstOrNull { it.name == routeName }
            updateConnected { connected ->
                connected.copy(
                    verifiedRoutes = if (route != null) {
                        connected.verifiedRoutes + route.name
                    } else {
                        connected.verifiedRoutes
                    },
                    healthConfirmed = true
                )
            }
            logger.i(TAG, "Gateway health check answered for route '${route?.name ?: "(tunnel)"}' — route verified")
            return TunnelMessage.Response(
                id = request.id,
                status = 200,
                headers = mapOf("Content-Type" to "text/plain"),
                bodyBase64 = base64("ok".toByteArray(Charsets.UTF_8))
            )
        }

        val route = config.routes.firstOrNull { it.name == routeName }
            ?: return TunnelMessage.Response(
                id = request.id,
                status = 502,
                headers = mapOf("Content-Type" to "text/plain"),
                bodyBase64 = base64("Unknown route.".toByteArray(Charsets.UTF_8))
            )
        val forwardPath = if (query.isEmpty()) restPath else "$restPath?$query"
        return forwardToLocal(route, request, forwardPath)
    }

    /**
     * Speaks real HTTP/1.1 to the project's local server over a raw
     * socket and converts the reply into a tunnel response. The local
     * servers always answer with Content-Length and Connection: close;
     * anything else (chunked, oversized) is refused with a 502 rather
     * than silently mangled.
     */
    private fun forwardToLocal(
        route: GatewayRoute,
        request: TunnelMessage.Request,
        path: String
    ): TunnelMessage.Response {
        val body = runCatching { Base64.getDecoder().decode(request.bodyBase64) }
            .getOrDefault(ByteArray(0))
        Socket().use { socket ->
            socket.connect(InetSocketAddress(LOCAL_HOST, route.localPort), CONNECT_TIMEOUT_MILLIS)
            socket.soTimeout = LOCAL_READ_TIMEOUT_MILLIS
            val out = BufferedOutputStream(socket.getOutputStream())
            val head = StringBuilder()
            head.append(request.method).append(' ').append(path).append(" HTTP/1.1\r\n")
            for ((name, value) in request.headers) {
                val lower = name.lowercase()
                if (lower == "host" || lower == "connection" || lower == "content-length") continue
                head.append(name).append(": ").append(value).append("\r\n")
            }
            head.append("Host: ").append(LOCAL_HOST).append(':').append(route.localPort).append("\r\n")
            head.append("Content-Length: ").append(body.size).append("\r\n")
            head.append("Connection: close\r\n\r\n")
            out.write(head.toString().toByteArray(Charsets.ISO_8859_1))
            out.write(body)
            out.flush()

            val input = BufferedInputStream(socket.getInputStream())
            val headerBytes = readHeaderBlock(input)
            val headerText = String(headerBytes, Charsets.ISO_8859_1)
            val lines = headerText.split("\r\n")
            val status = lines.firstOrNull()
                ?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: 502
            val headers = LinkedHashMap<String, String>()
            for (line in lines.drop(1)) {
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim()] = line.substring(colon + 1).trim()
                }
            }
            val transferEncoding = headers.keys.firstOrNull { it.equals("Transfer-Encoding", true) }
            if (transferEncoding != null &&
                headers[transferEncoding]?.lowercase()?.contains("chunked") == true
            ) {
                return TunnelMessage.Response(
                    id = request.id,
                    status = 502,
                    headers = mapOf("Content-Type" to "text/plain"),
                    bodyBase64 = base64(
                        "Local server used chunked transfer encoding, which the tunnel does not relay."
                            .toByteArray(Charsets.UTF_8)
                    )
                )
            }
            val contentLength = headers.entries
                .firstOrNull { it.key.equals("Content-Length", true) }?.value?.toLongOrNull()
            if (contentLength != null && contentLength > MAX_BODY_BYTES) {
                return TunnelMessage.Response(
                    id = request.id,
                    status = 502,
                    headers = mapOf("Content-Type" to "text/plain"),
                    bodyBase64 = base64("Local response is too large for the tunnel.".toByteArray(Charsets.UTF_8))
                )
            }
            val responseBody = if (contentLength != null) {
                readExactly(input, contentLength.toInt())
            } else {
                readToEnd(input)
            }
            // Content-Length is rewritten to the body actually read —
            // a local stream that ended early must not over-promise.
            val responseHeaders = headers.filterKeys {
                !it.equals("Connection", true) && !it.equals("Transfer-Encoding", true) &&
                    !it.equals("Content-Length", true)
            } + ("Content-Length" to responseBody.size.toString())
            logger.d(TAG, "Tunnel ${request.method} ${request.path} → local :${route.localPort} → $status")
            return TunnelMessage.Response(
                id = request.id,
                status = status,
                headers = responseHeaders,
                bodyBase64 = base64(responseBody)
            )
        }
    }

    /** Reads until the blank line that ends an HTTP header block (capped). */
    private fun readHeaderBlock(input: BufferedInputStream): ByteArray {
        val out = ByteArrayOutputStream()
        var matched = 0 // progress through "\r\n\r\n"
        val terminator = intArrayOf('\r'.code, '\n'.code, '\r'.code, '\n'.code)
        while (true) {
            val b = input.read()
            if (b == -1) break
            out.write(b)
            matched = if (b == terminator[matched]) matched + 1 else if (b == '\r'.code) 1 else 0
            if (matched == 4) break
            if (out.size() > MAX_HEADER_BYTES) throw IOException("Local response headers too large")
        }
        return out.toByteArray()
    }

    private fun readExactly(input: BufferedInputStream, count: Int): ByteArray {
        val out = ByteArray(count)
        var read = 0
        while (read < count) {
            val n = input.read(out, read, count - read)
            if (n == -1) break
            read += n
        }
        return if (read == count) out else out.copyOf(read)
    }

    private fun readToEnd(input: BufferedInputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(chunk)
            if (n == -1) break
            out.write(chunk, 0, n)
            if (out.size() > MAX_BODY_BYTES) throw IOException("Local response too large for the tunnel")
        }
        return out.toByteArray()
    }

    private fun closeCurrentSocket() {
        runCatching { currentSocket?.close() }
        currentSocket = null
    }

    private fun base64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    companion object {
        private const val TAG = "GatewayClient"
        private const val LOCAL_HOST = "127.0.0.1"
        private const val CONNECT_TIMEOUT_MILLIS = 10_000
        private const val HANDSHAKE_TIMEOUT_MILLIS = 15_000
        private const val READ_TIMEOUT_MILLIS = 90_000
        private const val LOCAL_READ_TIMEOUT_MILLIS = 30_000
        private const val PING_INTERVAL_MILLIS = 30_000L
        private const val MAX_HEADER_BYTES = 64 * 1024

        /** Base64 inflates by 4/3; 8 MB of body stays well inside the 16 MB frame cap. */
        private const val MAX_BODY_BYTES = 8 * 1024 * 1024
    }
}
