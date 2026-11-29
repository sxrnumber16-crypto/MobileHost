package com.mobilehost.app

import com.mobilehost.app.runtime.RuntimePackage
import com.mobilehost.app.runtime.RuntimePackageException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Unit tests for the Phase 5 .mhpack manifest + checksum rules. */
class RuntimePackageTest {

    private val phpSha = RuntimePackage.sha256Hex("fake-php-binary".toByteArray())
    private val libSha = RuntimePackage.sha256Hex("fake-lib".toByteArray())

    private fun manifestJson(
        id: String = "php",
        entry: String = "bin/php",
        files: String = """{ "bin/php": "$phpSha", "lib/libphp.so": "$libSha" }"""
    ): String = """
        {
          "id": "$id",
          "name": "PHP",
          "version": "8.3.0",
          "abi": "arm64-v8a",
          "entry": "$entry",
          "verifyArgs": ["--version"],
          "files": $files
        }
    """.trimIndent()

    @Test
    fun `sha256 matches the known abc vector`() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            RuntimePackage.sha256Hex("abc".toByteArray(Charsets.UTF_8))
        )
    }

    @Test
    fun `valid manifest parses`() {
        val manifest = RuntimePackage.parseManifest(manifestJson())
        assertEquals("php", manifest.id)
        assertEquals("PHP", manifest.name)
        assertEquals("8.3.0", manifest.version)
        assertEquals("arm64-v8a", manifest.abi)
        assertEquals("bin/php", manifest.entry)
        assertEquals(listOf("--version"), manifest.verifyArgs)
        assertEquals(phpSha, manifest.files["bin/php"])
        assertEquals(libSha, manifest.files["lib/libphp.so"])
    }

    @Test
    fun `verify args default to --version`() {
        val json = manifestJson().replace("\"verifyArgs\": [\"--version\"],", "")
        val manifest = RuntimePackage.parseManifest(json)
        assertEquals(listOf("--version"), manifest.verifyArgs)
    }

    @Test
    fun `traversal entry is rejected`() {
        try {
            RuntimePackage.parseManifest(manifestJson(entry = "../bin/php"))
            fail("Traversal entry must be rejected")
        } catch (expected: RuntimePackageException) {
            assertTrue(expected.message!!.contains("entry", ignoreCase = true))
        }
    }

    @Test
    fun `absolute entry is rejected`() {
        try {
            RuntimePackage.parseManifest(manifestJson(entry = "/system/bin/php"))
            fail("Absolute entry must be rejected")
        } catch (expected: RuntimePackageException) {
            assertNotNull(expected.message)
        }
    }

    @Test
    fun `traversal file key is rejected`() {
        val files = """{ "bin/php": "$phpSha", "../escape.so": "$libSha" }"""
        try {
            RuntimePackage.parseManifest(manifestJson(files = files))
            fail("Traversal file key must be rejected")
        } catch (expected: RuntimePackageException) {
            assertNotNull(expected.message)
        }
    }

    @Test
    fun `entry not listed in files is rejected`() {
        val files = """{ "lib/libphp.so": "$libSha" }"""
        try {
            RuntimePackage.parseManifest(manifestJson(files = files))
            fail("Entry missing from files must be rejected")
        } catch (expected: RuntimePackageException) {
            assertTrue(expected.message!!.contains("not listed"))
        }
    }

    @Test
    fun `unsupported runtime id is rejected`() {
        try {
            RuntimePackage.parseManifest(manifestJson(id = "ruby"))
            fail("Unsupported runtime id must be rejected")
        } catch (expected: RuntimePackageException) {
            assertNotNull(expected.message)
        }
    }

    @Test
    fun `matching checksums verify`() {
        val manifest = RuntimePackage.parseManifest(manifestJson())
        val actual = mapOf("bin/php" to phpSha, "lib/libphp.so" to libSha)
        assertNull(RuntimePackage.verifyChecksums(manifest, actual))
    }

    @Test
    fun `checksum mismatch is rejected`() {
        val manifest = RuntimePackage.parseManifest(manifestJson())
        val actual = mapOf(
            "bin/php" to RuntimePackage.sha256Hex("tampered".toByteArray()),
            "lib/libphp.so" to libSha
        )
        val problem = RuntimePackage.verifyChecksums(manifest, actual)
        assertNotNull(problem)
        assertTrue(problem!!.contains("Checksum mismatch"))
        assertTrue(problem.contains("bin/php"))
    }

    @Test
    fun `missing file is rejected`() {
        val manifest = RuntimePackage.parseManifest(manifestJson())
        val problem = RuntimePackage.verifyChecksums(manifest, mapOf("bin/php" to phpSha))
        assertNotNull(problem)
        assertTrue(problem!!.contains("missing"))
    }

    @Test
    fun `unlisted extra file is rejected`() {
        val manifest = RuntimePackage.parseManifest(manifestJson())
        val actual = mapOf(
            "bin/php" to phpSha,
            "lib/libphp.so" to libSha,
            "bin/backdoor" to phpSha
        )
        val problem = RuntimePackage.verifyChecksums(manifest, actual)
        assertNotNull(problem)
        assertTrue(problem!!.contains("does not list"))
    }

    @Test
    fun `entry path validator accepts nested relative paths and rejects escapes`() {
        assertNull(RuntimePackage.validateEntryPath("bin/php"))
        assertNull(RuntimePackage.validateEntryPath("lib/arm64/libphp.so"))
        assertNotNull(RuntimePackage.validateEntryPath("../php"))
        assertNotNull(RuntimePackage.validateEntryPath("bin/../../php"))
        assertNotNull(RuntimePackage.validateEntryPath("/bin/php"))
        assertNotNull(RuntimePackage.validateEntryPath("bin\\php"))
        assertNotNull(RuntimePackage.validateEntryPath(""))
    }
}
