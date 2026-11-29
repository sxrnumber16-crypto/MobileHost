package com.mobilehost.app.core.server

import java.io.File

/** Extension-based MIME lookup for the static file server. */
object MimeTypes {

    private val byExtension = mapOf(
        "html" to "text/html",
        "htm" to "text/html",
        "css" to "text/css",
        "js" to "text/javascript",
        "mjs" to "text/javascript",
        "json" to "application/json",
        "xml" to "application/xml",
        "txt" to "text/plain",
        "md" to "text/plain",
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "gif" to "image/gif",
        "svg" to "image/svg+xml",
        "webp" to "image/webp",
        "ico" to "image/x-icon",
        "avif" to "image/avif",
        "woff" to "font/woff",
        "woff2" to "font/woff2",
        "ttf" to "font/ttf",
        "otf" to "font/otf",
        "pdf" to "application/pdf",
        "zip" to "application/zip",
        "mp4" to "video/mp4",
        "webm" to "video/webm",
        "mp3" to "audio/mpeg",
        "ogg" to "audio/ogg",
        "wav" to "audio/wav",
        "wasm" to "application/wasm"
    )

    fun forFile(file: File): String = forExtension(file.extension)

    fun forExtension(extension: String): String =
        byExtension[extension.lowercase()] ?: "application/octet-stream"
}
