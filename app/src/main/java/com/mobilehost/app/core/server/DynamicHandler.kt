package com.mobilehost.app.core.server

import java.io.File

/**
 * The Phase 5 extension point of [StaticFileServer].
 *
 * A [DynamicHandler] is consulted for requests that resolve to a real
 * file inside the document root (dynamicHandler) or for every request
 * (requestHandler, used by the reverse proxy). Returning null means
 * "not mine" — the server falls back to its ordinary static behaviour.
 * With no handler installed the server behaves exactly as it did in
 * Phase 2: GET/HEAD static files only.
 */
data class DynamicRequest(
    val method: String,
    /** Raw request target, including any query string. */
    val target: String,
    /** Path portion of [target], still percent-encoded. */
    val path: String,
    /** Query string without the '?', or null when the target has none. */
    val query: String?,
    /** Request headers, keys lower-cased. */
    val headers: Map<String, String>,
    /** Request body (empty for bodyless requests). */
    val body: ByteArray,
    /** The resolved file for dynamicHandler requests; the document root for requestHandler ones. */
    val file: File
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DynamicRequest) return false
        return method == other.method && target == other.target && path == other.path &&
            query == other.query && headers == other.headers &&
            body.contentEquals(other.body) && file == other.file
    }

    override fun hashCode(): Int {
        var result = method.hashCode()
        result = 31 * result + target.hashCode()
        result = 31 * result + (query?.hashCode() ?: 0)
        result = 31 * result + body.contentHashCode()
        result = 31 * result + file.hashCode()
        return result
    }
}

/** A response produced by a [DynamicHandler] instead of a static file. */
data class DynamicResponse(
    val status: Int,
    /** Content-Type header value; the server defaults to text/html when null. */
    val contentType: String?,
    val body: ByteArray,
    /** Extra headers; Content-Type/Content-Length/Connection are managed by the server. */
    val extraHeaders: Map<String, String> = emptyMap()
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DynamicResponse) return false
        return status == other.status && contentType == other.contentType &&
            body.contentEquals(other.body) && extraHeaders == other.extraHeaders
    }

    override fun hashCode(): Int {
        var result = status
        result = 31 * result + (contentType?.hashCode() ?: 0)
        result = 31 * result + body.contentHashCode()
        return result
    }

    companion object {
        fun text(status: Int, message: String): DynamicResponse =
            DynamicResponse(status, "text/plain", message.toByteArray(Charsets.UTF_8))
    }
}

fun interface DynamicHandler {
    /** Returns the response to send, or null to let static serving handle it. */
    fun handle(request: DynamicRequest): DynamicResponse?
}
