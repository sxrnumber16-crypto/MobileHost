package com.mobilehost.app.core.server

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Executes PHP scripts through a real PHP binary, CGI style
 * (Phase 5). One process per request: the script runs with
 * CGI environment variables (REQUEST_METHOD, SCRIPT_FILENAME,
 * QUERY_STRING, CONTENT_TYPE / CONTENT_LENGTH, SERVER_PROTOCOL …),
 * the request body is fed on stdin, and the CGI response — an
 * optional header block (`Status:`, `Content-Type:` …) followed by
 * the body — is parsed from stdout.
 *
 * This class only ever runs when the PHP runtime package has passed
 * a real verification run (see runtime/RuntimeManager); ServerManager
 * decides that. If the process cannot be started at all — Android's
 * exec restrictions are the usual reason — the failure is returned
 * as a truthful 500 carrying the real error message, never hidden.
 */
class PhpCgiHandler(
    private val phpBinary: File,
    private val documentRoot: File,
    /** The project's own environment variables (Phase 7), merged in first. */
    private val extraEnv: Map<String, String> = emptyMap(),
    private val onLog: (String) -> Unit = {}
) {

    /** Parsed CGI output: status, content type, extra headers, body. */
    data class CgiResult(
        val status: Int,
        val contentType: String?,
        val extraHeaders: Map<String, String>,
        val body: ByteArray
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is CgiResult) return false
            return status == other.status && contentType == other.contentType &&
                extraHeaders == other.extraHeaders && body.contentEquals(other.body)
        }

        override fun hashCode(): Int {
            var result = status
            result = 31 * result + (contentType?.hashCode() ?: 0)
            result = 31 * result + body.contentHashCode()
            return result
        }
    }

    fun handle(request: DynamicRequest): DynamicResponse {
        val script = request.file
        val env = buildMap {
            // Project variables first: the CGI variables below are
            // authoritative for the request and win any name clash.
            putAll(extraEnv)
            put("REQUEST_METHOD", request.method)
            put("SCRIPT_FILENAME", script.absolutePath)
            put("SCRIPT_NAME", "/" + script.relativeTo(documentRoot).path.replace(File.separatorChar, '/'))
            put("DOCUMENT_ROOT", documentRoot.absolutePath)
            put("QUERY_STRING", request.query ?: "")
            put("REQUEST_URI", request.target)
            put("SERVER_PROTOCOL", "HTTP/1.1")
            put("SERVER_SOFTWARE", "MobileHost")
            put("GATEWAY_INTERFACE", "CGI/1.1")
            // php-cgi refuses to run without this (its force-redirect guard).
            put("REDIRECT_STATUS", "200")
            put("REMOTE_ADDR", "127.0.0.1")
            request.headers["content-type"]?.let { put("CONTENT_TYPE", it) }
            if (request.body.isNotEmpty() || request.headers.containsKey("content-length")) {
                put("CONTENT_LENGTH", request.body.size.toString())
            }
            request.headers["host"]?.let { put("HTTP_HOST", it) }
        }
        return try {
            val result = execute(script, env, request.body)
            DynamicResponse(result.status, result.contentType, result.body, result.extraHeaders)
        } catch (e: Exception) {
            onLog("PHP execution failed for ${script.name}: ${e.message}")
            DynamicResponse.text(500, "PHP execution failed: ${e.message}")
        }
    }

    private fun execute(script: File, env: Map<String, String>, body: ByteArray): CgiResult {
        val process = ProcessBuilder(phpBinary.absolutePath, script.absolutePath)
            .directory(script.parentFile ?: documentRoot)
            .apply { environment().putAll(env) }
            .start()
        // stdin, stdout and stderr are pumped on separate threads: a
        // script that fills one pipe while we block on another would
        // otherwise deadlock the request.
        val stdout = ByteArrayOutputStream()
        val stderr = ByteArrayOutputStream()
        val outThread = thread(start = true, name = "php-cgi-out") {
            runCatching { process.inputStream.use { it.copyTo(stdout) } }
        }
        val errThread = thread(start = true, name = "php-cgi-err") {
            runCatching { process.errorStream.use { it.copyTo(stderr) } }
        }
        val inThread = thread(start = true, name = "php-cgi-in") {
            runCatching {
                process.outputStream.use { out ->
                    if (body.isNotEmpty()) out.write(body)
                    out.flush()
                }
            }
        }
        val finished = process.waitFor(EXEC_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            outThread.join(500)
            throw IllegalStateException("PHP script timed out after ${EXEC_TIMEOUT_SECONDS}s")
        }
        outThread.join(1_000)
        errThread.join(500)
        inThread.join(500)
        val errors = stderr.toString(Charsets.UTF_8).trim()
        if (errors.isNotEmpty()) {
            onLog("PHP stderr (${script.name}): ${errors.take(500)}")
        }
        val exit = process.exitValue()
        if (exit != 0 && stdout.size() == 0) {
            throw IllegalStateException(
                "PHP exited with code $exit" + if (errors.isNotEmpty()) ": ${errors.take(500)}" else ""
            )
        }
        return parseCgiResponse(stdout.toByteArray())
    }

    companion object {
        const val EXEC_TIMEOUT_SECONDS = 20L

        /**
         * Splits raw CGI output into headers and body. Output with no
         * recognisable header block (plain CLI-style output) is
         * returned whole as a 200 text/html body.
         */
        fun parseCgiResponse(raw: ByteArray): CgiResult {
            val split = findHeaderSplit(raw)
            if (split != null) {
                val headText = String(raw, 0, split.first, Charsets.ISO_8859_1)
                var status = 200
                var contentType: String? = null
                val extra = LinkedHashMap<String, String>()
                var sawHeader = false
                for (line in headText.split('\n')) {
                    val clean = line.trimEnd('\r')
                    if (clean.isBlank()) continue
                    val colon = clean.indexOf(':')
                    if (colon <= 0) continue
                    sawHeader = true
                    val name = clean.substring(0, colon).trim()
                    val value = clean.substring(colon + 1).trim()
                    when (name.lowercase()) {
                        "status" -> status = value.takeWhile { it.isDigit() }.toIntOrNull() ?: 200
                        "content-type" -> contentType = value
                        "content-length" -> Unit // recomputed by the server
                        else -> extra[name] = value
                    }
                }
                if (sawHeader) {
                    return CgiResult(
                        status = status,
                        contentType = contentType ?: "text/html",
                        extraHeaders = extra,
                        body = raw.copyOfRange(split.second, raw.size)
                    )
                }
            }
            return CgiResult(200, "text/html", emptyMap(), raw)
        }

        /** (header byte count, body start offset) for a \r\n\r\n or \n\n split, or null. */
        private fun findHeaderSplit(raw: ByteArray): Pair<Int, Int>? {
            var i = 0
            while (i + 3 < raw.size + 1 && i + 1 < raw.size) {
                if (i + 3 < raw.size &&
                    raw[i] == '\r'.code.toByte() && raw[i + 1] == '\n'.code.toByte() &&
                    raw[i + 2] == '\r'.code.toByte() && raw[i + 3] == '\n'.code.toByte()
                ) {
                    return i to i + 4
                }
                if (raw[i] == '\n'.code.toByte() && raw[i + 1] == '\n'.code.toByte()) {
                    return i to i + 2
                }
                i++
            }
            return null
        }
    }
}
