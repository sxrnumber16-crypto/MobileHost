package com.mobilehost.app.runtime

import android.content.Context
import android.os.Build
import com.mobilehost.app.core.common.PathSecurity
import com.mobilehost.app.core.database.SettingsDao
import com.mobilehost.app.core.logging.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Installs .mhpack runtime packages into app-private storage
 * (files/runtimes/<id>/). A package is accepted only when:
 * - its manifest parses and names a supported runtime,
 * - its ABI matches this device (or is "any"),
 * - the archive shape is within the project-wide limits,
 * - every entry is a safe relative path, and
 * - every extracted file's SHA-256 matches the manifest exactly
 *   (files the manifest does not list are rejected too).
 *
 * Installation says nothing about whether the runtime can execute:
 * the fresh install is INSTALLED_UNVERIFIED until RuntimeManager's
 * verification run really runs the binary (Android 10+ may still
 * refuse — that failure is reported, not hidden).
 */
@Singleton
class RuntimeInstaller @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsDao: SettingsDao,
    private val logger: AppLogger
) {

    fun runtimesRoot(): File = File(context.filesDir, "runtimes").apply { mkdirs() }

    fun installDir(id: String): File = File(runtimesRoot(), id)

    /**
     * Installs a package read from [input] (a content-resolver stream
     * for the user-picked file). Returns the manifest on success.
     */
    suspend fun install(input: InputStream): Result<RuntimeManifest> =
        withContext(Dispatchers.IO) {
            try {
                Result.success(doInstall(input))
            } catch (e: Exception) {
                logger.e(TAG, "Runtime package install rejected: ${e.message}")
                Result.failure(e)
            }
        }

    private suspend fun doInstall(input: InputStream): RuntimeManifest {
        val temp = File(context.cacheDir, "runtime_${System.currentTimeMillis()}.mhpack")
        try {
            temp.outputStream().use { output -> input.copyTo(output) }
            ZipFile(temp).use { zip ->
                val manifestEntry = zip.getEntry(MANIFEST_NAME)
                    ?: throw RuntimePackageException("$MANIFEST_NAME is missing at the package root")
                val manifest = RuntimePackage.parseManifest(
                    zip.getInputStream(manifestEntry).readBytes().toString(Charsets.UTF_8)
                )
                if (manifest.abi != "any" && manifest.abi !in Build.SUPPORTED_ABIS) {
                    throw RuntimePackageException(
                        "Package ABI '${manifest.abi}' does not match this device " +
                            "(${Build.SUPPORTED_ABIS.joinToString()})"
                    )
                }
                val entries = zip.entries().toList()
                val totalBytes = entries.filter { !it.isDirectory }
                    .sumOf { it.size.coerceAtLeast(0L) }
                PathSecurity.validateArchiveShape(entries.size, totalBytes).let { verdict ->
                    if (!verdict.ok) {
                        throw RuntimePackageException(verdict.reason ?: "Invalid archive")
                    }
                }
                entries.forEach { entry ->
                    PathSecurity.validateZipEntry(entry).let { verdict ->
                        if (!verdict.ok) {
                            throw RuntimePackageException(verdict.reason ?: "Invalid entry")
                        }
                    }
                    if (!entry.isDirectory) {
                        RuntimePackage.validateEntryPath(entry.name)?.let { problem ->
                            throw RuntimePackageException("Invalid entry '${entry.name}': $problem")
                        }
                    }
                }

                // Extract into a staging directory first: the package
                // only replaces the live install after every checksum
                // has been verified against the manifest.
                val staging = File(
                    runtimesRoot(),
                    ".staging-${manifest.id}-${System.currentTimeMillis()}"
                ).apply { mkdirs() }
                try {
                    entries.filter { !it.isDirectory && it.name != MANIFEST_NAME }
                        .forEach { entry ->
                            val target = PathSecurity.resolveInside(staging, entry.name)
                                ?: throw RuntimePackageException(
                                    "Entry escapes the install directory: ${entry.name}"
                                )
                            target.parentFile?.mkdirs()
                            zip.getInputStream(entry).use { entryInput ->
                                target.outputStream().use { entryInput.copyTo(it) }
                            }
                        }
                    val actualHashes = HashMap<String, String>()
                    staging.walkTopDown().filter { it.isFile }.forEach { file ->
                        val relative = file.relativeTo(staging).path
                            .replace(File.separatorChar, '/')
                        actualHashes[relative] = RuntimePackage.sha256Hex(file)
                    }
                    RuntimePackage.verifyChecksums(manifest, actualHashes)?.let { problem ->
                        throw RuntimePackageException(problem)
                    }
                    val destination = installDir(manifest.id)
                    if (destination.exists()) destination.deleteRecursively()
                    if (!staging.renameTo(destination)) {
                        staging.copyRecursively(destination, overwrite = true)
                        staging.deleteRecursively()
                    }
                    // Binaries must be executable before any run is
                    // attempted; whether Android still permits the
                    // exec is what verification finds out.
                    destination.walkTopDown().filter { it.isFile }.forEach { file ->
                        file.setReadable(true, true)
                        file.setExecutable(true, true)
                    }
                } finally {
                    if (staging.exists()) staging.deleteRecursively()
                }

                RuntimeSettings.saveInstall(settingsDao, manifest)
                logger.i(
                    TAG,
                    "Installed ${manifest.name} ${manifest.version} (${manifest.id}); " +
                        "status is INSTALLED_UNVERIFIED until a verification run passes"
                )
                return manifest
            }
        } finally {
            temp.delete()
        }
    }

    /** Removes an installed runtime and its recorded state. */
    suspend fun uninstall(id: String) {
        withContext(Dispatchers.IO) {
            installDir(id).deleteRecursively()
        }
        RuntimeSettings.clear(settingsDao, id)
        logger.i(TAG, "Removed runtime $id")
    }

    companion object {
        private const val TAG = "RuntimeInstaller"
        private const val MANIFEST_NAME = "manifest.json"
    }
}
