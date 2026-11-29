package com.mobilehost.app

import com.mobilehost.app.core.common.PathSecurity
import com.mobilehost.app.core.logging.AppLogger
import com.mobilehost.app.core.server.RequestPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Phase 8 hardening tests: hostile request paths against the static
 * server's resolution layer, and secret redaction in the log pipeline.
 *
 * The fixture deliberately plants a real `secret.txt` OUTSIDE the
 * document root, so a traversal bug would serve an actual file — the
 * assertions below check that no attack string ever resolves to Serve.
 */
class SecurityHardeningTest {

    /** Returns the document root; its parent holds the outside secret. */
    private fun makeSiteWithOutsideSecret(): File {
        val parent = Files.createTempDirectory("mobilehost-hardening").toFile()
        File(parent, "secret.txt").writeText("top secret")
        val root = File(parent, "site").apply { mkdirs() }
        File(root, "index.html").writeText("<h1>home</h1>")
        val sub = File(root, "sub").apply { mkdirs() }
        File(sub, "page.html").writeText("<p>page</p>")
        return root
    }

    // ---- Path traversal through RequestPath.resolve ----

    @Test
    fun `raw dot-dot traversal is forbidden`() {
        val root = makeSiteWithOutsideSecret()
        assertEquals(RequestPath.Resolution.Forbidden, RequestPath.resolve(root, "/../secret.txt"))
        assertEquals(RequestPath.Resolution.Forbidden, RequestPath.resolve(root, "/../../secret.txt"))
        assertEquals(RequestPath.Resolution.Forbidden, RequestPath.resolve(root, "/sub/../../secret.txt"))
        assertEquals(RequestPath.Resolution.Forbidden, RequestPath.resolve(root, ".."))
    }

    @Test
    fun `percent-encoded traversal is forbidden`() {
        val root = makeSiteWithOutsideSecret()
        assertEquals(RequestPath.Resolution.Forbidden, RequestPath.resolve(root, "/%2e%2e/secret.txt"))
        assertEquals(RequestPath.Resolution.Forbidden, RequestPath.resolve(root, "/%2e%2e%2fsecret.txt"))
        assertEquals(RequestPath.Resolution.Forbidden, RequestPath.resolve(root, "/..%2fsecret.txt"))
    }

    @Test
    fun `double-encoded traversal decodes once to a literal name and is not served`() {
        val root = makeSiteWithOutsideSecret()
        // Decoding happens exactly once: "%252e" -> "%2e", a literal
        // filename character sequence inside the root — never "..".
        val res = RequestPath.resolve(root, "/%252e%252e%252fsecret.txt")
        assertFalse(res is RequestPath.Resolution.Serve)
        assertEquals(RequestPath.Resolution.NotFound, res)
    }

    @Test
    fun `backslash traversal is never served`() {
        val root = makeSiteWithOutsideSecret()
        // On Android/Linux a backslash is a literal filename character,
        // not a separator, so this names a (nonexistent) file INSIDE the
        // root. The security property is that it is never served.
        val res = RequestPath.resolve(root, "/..\\secret.txt")
        assertFalse(res is RequestPath.Resolution.Serve)
        assertEquals(RequestPath.Resolution.NotFound, res)
        // The project-relative path guard rejects backslash forms outright.
        assertFalse(PathSecurity.isSafeRelativePath("..\\secret.txt"))
        assertFalse(PathSecurity.isSafeRelativePath("sub\\..\\secret.txt"))
    }

    @Test
    fun `absolute system path is treated as docroot-relative and not served`() {
        val root = makeSiteWithOutsideSecret()
        val res = RequestPath.resolve(root, "/etc/passwd")
        assertFalse(res is RequestPath.Resolution.Serve)
        assertEquals(RequestPath.Resolution.NotFound, res)
    }

    @Test
    fun `no attack string ever resolves to a served file`() {
        val root = makeSiteWithOutsideSecret()
        val attacks = listOf(
            "/../secret.txt", "/../../secret.txt", "/sub/../../secret.txt",
            "/%2e%2e/secret.txt", "/%2e%2e%2fsecret.txt", "/..%2fsecret.txt",
            "/%252e%252e%252fsecret.txt", "/..\\secret.txt", "/etc/passwd",
            "/....//secret.txt", "/.%2e/secret.txt"
        )
        for (target in attacks) {
            assertFalse(
                "attack target must not be served: $target",
                RequestPath.resolve(root, target) is RequestPath.Resolution.Serve
            )
        }
    }

    @Test
    fun `paths that stay inside the root are accepted`() {
        val root = makeSiteWithOutsideSecret()
        assertTrue(RequestPath.resolve(root, "/sub/page.html") is RequestPath.Resolution.Serve)
        assertTrue(RequestPath.resolve(root, "/") is RequestPath.Resolution.Serve)
        assertTrue(RequestPath.resolve(root, "/sub/../index.html") is RequestPath.Resolution.Serve)

        assertNotNull(PathSecurity.resolveInside(root, "sub/page.html"))
        assertNull(PathSecurity.resolveInside(root, "../secret.txt"))
        assertTrue(PathSecurity.isInside(root, File(root, "sub/page.html")))
        assertFalse(PathSecurity.isInside(root, File(root.parentFile, "secret.txt")))
        assertTrue(PathSecurity.isSafeRelativePath("sub/page.html"))
        assertFalse(PathSecurity.isSafeRelativePath("../secret.txt"))
    }

    // ---- Log redaction (AppLogger.redact) ----

    @Test
    fun `redaction hides token password secret and api key values`() {
        assertFalse(AppLogger.redact("token=abc123").contains("abc123"))
        assertFalse(AppLogger.redact("TOKEN: abc123").contains("abc123"))
        assertFalse(AppLogger.redact("password: hunter2").contains("hunter2"))
        assertFalse(AppLogger.redact("secret = s3cr3t-value").contains("s3cr3t-value"))
        assertFalse(AppLogger.redact("api_key=zzz999").contains("zzz999"))
        assertFalse(AppLogger.redact("apikey: zzz999").contains("zzz999"))
        assertTrue(AppLogger.redact("token=abc123").contains("•••"))
    }

    @Test
    fun `redaction hides authorization values and bearer tokens`() {
        assertFalse(AppLogger.redact("Authorization: plainvalue1").contains("plainvalue1"))
        // "Bearer" must not be swallowed as the Authorization value,
        // leaving the real token standing after it (the Phase 1 bug the
        // two-pattern design fixed).
        val bearer = AppLogger.redact("Authorization: Bearer tok123")
        assertFalse(bearer.contains("tok123"))
        assertTrue(bearer.contains("Bearer •••"))
        assertFalse(AppLogger.redact("token: Bearer abc123").contains("abc123"))
        assertFalse(
            AppLogger.redact("forwarding header Bearer abc.def.ghi now").contains("abc.def.ghi")
        )
    }

    @Test
    fun `redaction leaves ordinary log lines untouched`() {
        assertEquals(
            "Server started on port 8080",
            AppLogger.redact("Server started on port 8080")
        )
        assertEquals(
            "GET /index.html HTTP/1.1 200",
            AppLogger.redact("GET /index.html HTTP/1.1 200")
        )
    }
}
