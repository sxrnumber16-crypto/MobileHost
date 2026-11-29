package com.mobilehost.app

import com.mobilehost.app.core.server.MimeTypes
import com.mobilehost.app.core.server.RequestPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Unit tests for the Phase 2 static engine's path + MIME layer. */
class ServerPathTest {

    private fun makeSite(): File {
        val root = Files.createTempDirectory("mobilehost-site").toFile()
        File(root, "index.html").writeText("<h1>home</h1>")
        val sub = File(root, "sub").apply { mkdirs() }
        File(sub, "index.html").writeText("<h1>sub</h1>")
        File(sub, "page.html").writeText("<p>page</p>")
        File(root, "empty-dir").mkdirs()
        return root
    }

    @Test
    fun `mime types resolve by extension`() {
        assertEquals("text/html", MimeTypes.forExtension("html"))
        assertEquals("text/css", MimeTypes.forExtension("CSS"))
        assertEquals("image/png", MimeTypes.forExtension("png"))
        assertEquals("application/octet-stream", MimeTypes.forExtension("bin"))
    }

    @Test
    fun `percent decoding keeps plus literal and decodes utf8`() {
        assertEquals("a b", RequestPath.percentDecode("a%20b"))
        assertEquals("a+b", RequestPath.percentDecode("a+b"))
        assertEquals("..", RequestPath.percentDecode("%2e%2e"))
        assertEquals("é", RequestPath.percentDecode("%C3%A9"))
        assertEquals("%zz", RequestPath.percentDecode("%zz"))
    }

    @Test
    fun `root and directory requests serve index html`() {
        val root = makeSite()
        val home = RequestPath.resolve(root, "/")
        assertTrue(home is RequestPath.Resolution.Serve)
        assertEquals("index.html", (home as RequestPath.Resolution.Serve).file.name)

        val sub = RequestPath.resolve(root, "/sub")
        assertTrue(sub is RequestPath.Resolution.Serve)
        assertEquals(File(root, "sub/index.html").canonicalPath,
            (sub as RequestPath.Resolution.Serve).file.canonicalPath)
    }

    @Test
    fun `files serve and missing files are not found`() {
        val root = makeSite()
        assertTrue(RequestPath.resolve(root, "/sub/page.html") is RequestPath.Resolution.Serve)
        assertTrue(RequestPath.resolve(root, "/sub/page.html?v=2") is RequestPath.Resolution.Serve)
        assertEquals(RequestPath.Resolution.NotFound, RequestPath.resolve(root, "/nope.txt"))
    }

    @Test
    fun `traversal is forbidden in raw and encoded forms`() {
        val root = makeSite()
        assertEquals(RequestPath.Resolution.Forbidden, RequestPath.resolve(root, "/../secret.txt"))
        assertEquals(RequestPath.Resolution.Forbidden, RequestPath.resolve(root, "/%2e%2e/secret.txt"))
        assertEquals(RequestPath.Resolution.Forbidden, RequestPath.resolve(root, "/sub/../../secret.txt"))
    }

    @Test
    fun `directory without index is forbidden (no listing)`() {
        val root = makeSite()
        assertEquals(RequestPath.Resolution.Forbidden, RequestPath.resolve(root, "/empty-dir"))
        assertEquals(RequestPath.Resolution.Forbidden, RequestPath.resolve(root, "/empty-dir/"))
    }
}
