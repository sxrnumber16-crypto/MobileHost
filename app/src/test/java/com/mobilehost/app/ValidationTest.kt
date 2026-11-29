package com.mobilehost.app

import com.mobilehost.app.core.common.InputValidation
import com.mobilehost.app.core.common.PathSecurity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry

/** Unit tests for the security-critical validation layer (PRD Part 11). */
class ValidationTest {

    @Test
    fun `path traversal is rejected`() {
        val base = File("/tmp/mobilehost-test/projects/p1")
        assertNull(PathSecurity.resolveInside(base, "../p2/secret.txt"))
        assertNull(PathSecurity.resolveInside(base, "public/../../secret"))
        assertTrue(PathSecurity.resolveInside(base, "public/index.html") != null)
    }

    @Test
    fun `zip entries with traversal are rejected`() {
        val bad = ZipEntry("../evil.php")
        assertFalse(PathSecurity.validateZipEntry(bad).ok)
        val abs = ZipEntry("/etc/passwd")
        assertFalse(PathSecurity.validateZipEntry(abs).ok)
        val good = ZipEntry("site/index.html")
        assertTrue(PathSecurity.validateZipEntry(good).ok)
    }

    @Test
    fun `archive shape limits are enforced`() {
        assertFalse(PathSecurity.validateArchiveShape(20_000, 1_000).ok)
        assertFalse(PathSecurity.validateArchiveShape(10, 5L * 1024 * 1024 * 1024).ok)
        assertTrue(PathSecurity.validateArchiveShape(100, 1_000_000).ok)
    }

    @Test
    fun `ports are validated`() {
        assertFalse(InputValidation.isValidPort(80))
        assertFalse(InputValidation.isValidPort(70_000))
        assertTrue(InputValidation.isValidPort(8080))
    }

    @Test
    fun `hostnames are validated`() {
        assertTrue(InputValidation.isValidHostname("blog.example.com"))
        assertTrue(InputValidation.isValidHostname("example.com"))
        assertFalse(InputValidation.isValidHostname("bad host!"))
        assertFalse(InputValidation.isValidHostname("-bad.com"))
        assertFalse(InputValidation.isValidHostname(""))
    }

    @Test
    fun `project names reject path characters`() {
        assertTrue(InputValidation.isValidProjectName("My Site 1"))
        assertFalse(InputValidation.isValidProjectName("a/b"))
        assertFalse(InputValidation.isValidProjectName(""))
    }

    @Test
    fun `secret redaction hides values`() {
        val redacted = com.mobilehost.app.core.logging.AppLogger.redact(
            "connecting with token=abc123 and Authorization: Bearer xyz"
        )
        assertFalse(redacted.contains("abc123"))
        assertFalse(redacted.contains("xyz"))
        assertEquals(true, redacted.contains("•••"))
    }
}
