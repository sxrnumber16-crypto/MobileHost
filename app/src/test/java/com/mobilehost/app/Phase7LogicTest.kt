package com.mobilehost.app

import com.mobilehost.app.core.common.InputValidation
import com.mobilehost.app.feature.projects.DeployUrls
import com.mobilehost.app.feature.projects.ProjectEnvSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for the Phase 7 pure logic: deploy URL resolution, env names, env JSON. */
class Phase7LogicTest {

    @Test
    fun `github repo url becomes main branch archive`() {
        assertEquals(
            "https://github.com/octocat/hello-world/archive/refs/heads/main.zip",
            DeployUrls.resolve("https://github.com/octocat/hello-world").getOrThrow()
        )
        assertEquals(
            "https://github.com/octocat/hello-world/archive/refs/heads/main.zip",
            DeployUrls.resolve("https://github.com/octocat/hello-world/").getOrThrow()
        )
        assertEquals(
            "https://github.com/octocat/hello-world/archive/refs/heads/main.zip",
            DeployUrls.resolve("  https://github.com/octocat/hello-world.git  ").getOrThrow()
        )
    }

    @Test
    fun `direct https zip url is used as-is`() {
        val url = "https://example.com/site.zip"
        assertEquals(url, DeployUrls.resolve(url).getOrThrow())
    }

    @Test
    fun `non archive urls are rejected`() {
        assertTrue(DeployUrls.resolve("").isFailure)
        assertTrue(DeployUrls.resolve("http://example.com/site.zip").isFailure)
        assertTrue(DeployUrls.resolve("https://example.com/page.html").isFailure)
        assertTrue(DeployUrls.resolve("https://github.com/octocat").isFailure)
        assertTrue(DeployUrls.resolve("ftp://example.com/site.zip").isFailure)
    }

    @Test
    fun `env var names follow shell convention`() {
        assertTrue(InputValidation.isValidEnvName("PORT"))
        assertTrue(InputValidation.isValidEnvName("_private"))
        assertTrue(InputValidation.isValidEnvName("Api_Key2"))
        assertFalse(InputValidation.isValidEnvName("2FAST"))
        assertFalse(InputValidation.isValidEnvName("HAS-DASH"))
        assertFalse(InputValidation.isValidEnvName("HAS SPACE"))
        assertFalse(InputValidation.isValidEnvName(""))
    }

    @Test
    fun `env map survives a json round trip`() {
        val vars = mapOf("API_KEY" to "s3cr3t", "EMPTY" to "", "UNICODE" to "héllo")
        val decoded = ProjectEnvSettings.decodeValue(
            com.mobilehost.app.core.gateway.MiniJson.stringify(vars)
        )
        assertEquals(vars, decoded)
    }
}
