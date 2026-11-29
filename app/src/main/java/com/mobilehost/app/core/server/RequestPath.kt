package com.mobilehost.app.core.server

import com.mobilehost.app.core.common.PathSecurity
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Maps a raw HTTP request target to a file inside one project's document
 * root — and nothing outside it. This is the Phase 2 enforcement point
 * for AT-006: only the document root is web-accessible; the project's
 * config/, logs/ and the rest of app storage can never be reached,
 * because resolution starts at the document root and every candidate is
 * canonical-path checked by [PathSecurity].
 */
object RequestPath {

    sealed interface Resolution {
        data class Serve(val file: File) : Resolution
        data object NotFound : Resolution
        data object Forbidden : Resolution
    }

    fun resolve(documentRoot: File, rawTarget: String): Resolution {
        val noQuery = rawTarget.substringBefore('?').substringBefore('#')
        val decoded = percentDecode(noQuery)
        val relative = decoded.trimStart('/')
        val base = relative.ifBlank { "index.html" }
        val target = PathSecurity.resolveInside(documentRoot, base)
            ?: return Resolution.Forbidden
        return when {
            target.isDirectory -> {
                val index = File(target, "index.html")
                if (index.isFile && PathSecurity.isInside(documentRoot, index)) {
                    Resolution.Serve(index)
                } else {
                    // No directory listing, ever.
                    Resolution.Forbidden
                }
            }
            target.isFile -> Resolution.Serve(target)
            else -> Resolution.NotFound
        }
    }

    /**
     * Percent-decodes a request path as UTF-8. Unlike URLDecoder this
     * does NOT turn '+' into a space — in a path, '+' is a literal plus.
     * Invalid escapes are left as literal text.
     */
    fun percentDecode(value: String): String {
        if (!value.contains('%')) return value
        val bytes = ByteArrayOutputStream(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '%' && i + 2 < value.length) {
                val hex = value.substring(i + 1, i + 3)
                val decoded = hex.toIntOrNull(16)
                if (decoded != null) {
                    bytes.write(decoded)
                    i += 3
                    continue
                }
            }
            bytes.write(c.toString().toByteArray(Charsets.UTF_8))
            i++
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }
}
