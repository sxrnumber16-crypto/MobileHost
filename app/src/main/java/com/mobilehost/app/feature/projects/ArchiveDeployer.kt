package com.mobilehost.app.feature.projects

import android.content.Context
import com.mobilehost.app.core.common.PathSecurity
import com.mobilehost.app.core.database.ProjectEntity
import com.mobilehost.app.core.logging.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resolves what the user pasted into an archive URL (Phase 7 "Git
 * deployment", archive-based). A GitHub repository page URL becomes
 * the archive of its `main` branch — the only branch MobileHost
 * assumes, and the UI says so. A direct HTTPS `.zip` link is used
 * as-is. Anything else is rejected with the reason.
 */
object DeployUrls {

    private val githubRepo = Regex(
        """^https://github\.com/([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+?)(?:\.git)?/?$"""
    )

    fun resolve(input: String): Result<String> {
        val url = input.trim()
        if (url.isBlank()) {
            return Result.failure(IllegalArgumentException("Paste a URL first"))
        }
        githubRepo.matchEntire(url)?.let { match ->
            val (owner, repo) = match.destructured
            return Result.success(
                "https://github.com/$owner/$repo/archive/refs/heads/main.zip"
            )
        }
        if (url.startsWith("http://")) {
            return Result.failure(
                IllegalArgumentException("Only HTTPS URLs are supported")
            )
        }
        if (url.startsWith("https://") && url.endsWith(".zip", ignoreCase = true)) {
            return Result.success(url)
        }
        return Result.failure(
            IllegalArgumentException(
                "Paste a GitHub repository URL (https://github.com/owner/repo) " +
                    "or a direct HTTPS .zip link"
            )
        )
    }
}

/**
 * Downloads an archive over HTTPS and extracts it into a project's
 * document root, with exactly the ZIP safety validation the file
 * import uses (per-entry traversal rejection + whole-archive shape
 * limits, containment-checked targets). GitHub archives wrap every
 * file in a single top-level `<repo>-<branch>/` folder; when all
 * entries share one top-level folder it is stripped, so the site's
 * files land in the document root itself.
 */
@Singleton
class ArchiveDeployer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val projectRepository: ProjectRepository,
    private val logger: AppLogger
) {

    /**
     * Deploys [rawUrl] into [project]'s document root. [onProgress]
     * receives short truthful stage descriptions ("Downloading…",
     * "Extracting…"). Returns a human result message on success.
     */
    suspend fun deploy(
        project: ProjectEntity,
        rawUrl: String,
        onProgress: (String) -> Unit = {}
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val archiveUrl = DeployUrls.resolve(rawUrl).getOrThrow()
            val host = runCatching { URL(archiveUrl).host }.getOrDefault("?")
            val temp = File(
                context.cacheDir,
                "deploy_${project.id}_${System.currentTimeMillis()}.zip"
            )
            try {
                onProgress("Downloading archive from $host…")
                download(archiveUrl, temp)
                onProgress("Validating and extracting…")
                val count = extractStrippingTopFolder(
                    temp,
                    projectRepository.documentRoot(project)
                )
                logger.i(
                    TAG,
                    "Deployed $count files from $host into '${project.name}' " +
                        "document root"
                )
                "Deployed $count files from $host into the document root " +
                    "of “${project.name}”."
            } finally {
                temp.delete()
            }
        }
    }

    /** Streams the archive to [dest], refusing anything over [MAX_DOWNLOAD_BYTES]. */
    private fun download(archiveUrl: String, dest: File) {
        val connection = URL(archiveUrl).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = true
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("User-Agent", "MobileHost")
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Download failed: HTTP $code from ${connection.url.host}")
            }
            if (connection.contentLengthLong > MAX_DOWNLOAD_BYTES) {
                throw IllegalStateException(
                    "Archive is larger than the 50 MB deploy limit"
                )
            }
            connection.inputStream.buffered().use { input ->
                dest.outputStream().buffered().use { out ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_DOWNLOAD_BYTES) {
                            throw IllegalStateException(
                                "Archive is larger than the 50 MB deploy limit"
                            )
                        }
                        out.write(buffer, 0, read)
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Validates the whole archive first (same verdicts as
     * FileRepository.extractZip), then extracts it, stripping the
     * single shared top-level folder when there is one. Returns the
     * number of files written.
     */
    private fun extractStrippingTopFolder(zipFile: File, dest: File): Int {
        val names = mutableListOf<String>()
        var entryCount = 0
        var totalBytes = 0L
        ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
            var entry: ZipEntry? = zip.nextEntry
            while (entry != null) {
                val verdict = PathSecurity.validateZipEntry(entry)
                if (!verdict.ok) throw SecurityException(verdict.reason)
                entryCount++
                if (!entry.isDirectory) totalBytes += entry.size
                names += entry.name
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        val shape = PathSecurity.validateArchiveShape(entryCount, totalBytes)
        if (!shape.ok) throw SecurityException(shape.reason)

        // The strip prefix: one first path segment shared by every
        // entry, with at least one entry living below it.
        val prefix = names
            .map { it.substringBefore('/') }
            .distinct()
            .singleOrNull()
            ?.takeIf { top -> names.any { it.startsWith("$top/") && it.length > top.length + 1 } }
            ?.let { "$it/" }

        dest.mkdirs()
        var written = 0
        ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
            var entry: ZipEntry? = zip.nextEntry
            while (entry != null) {
                val stripped = if (prefix != null) entry.name.removePrefix(prefix) else entry.name
                if (stripped.isNotBlank()) {
                    val target = PathSecurity.resolveInside(dest, stripped)
                        ?: throw SecurityException("Path escapes project: ${entry.name}")
                    if (entry.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        target.outputStream().buffered().use { out -> zip.copyTo(out) }
                        written++
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return written
    }

    companion object {
        private const val TAG = "DEPLOY"
        const val MAX_DOWNLOAD_BYTES = 50L * 1024 * 1024
    }
}
