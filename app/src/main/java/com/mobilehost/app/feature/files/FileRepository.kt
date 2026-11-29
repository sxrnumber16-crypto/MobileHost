package com.mobilehost.app.feature.files

import android.content.Context
import com.mobilehost.app.core.common.PathSecurity
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class FileItem(
    val name: String,
    val relativePath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMillis: Long
)

/**
 * All file operations for one project, confined to that project's
 * directory by canonical-path checks. Nothing here can reach another
 * project's files or MobileHost's private config.
 */
@Singleton
class FileRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun projectDir(projectId: String): File =
        File(File(context.filesDir, "projects"), projectId)

    fun list(projectId: String, relativeDir: String): Result<List<FileItem>> {
        val base = projectDir(projectId)
        val dir = if (relativeDir.isBlank() || relativeDir == ".") base
            else PathSecurity.resolveInside(base, relativeDir)
                ?: return Result.failure(SecurityException("Path escapes project"))
        if (!dir.exists()) return Result.success(emptyList())
        if (!dir.isDirectory) return Result.failure(IllegalArgumentException("Not a folder"))
        val items = dir.listFiles().orEmpty().map { file ->
            FileItem(
                name = file.name,
                relativePath = file.relativeTo(base).path,
                isDirectory = file.isDirectory,
                sizeBytes = if (file.isDirectory) 0 else file.length(),
                lastModifiedMillis = file.lastModified()
            )
        }.sortedWith(compareByDescending<FileItem> { it.isDirectory }.thenBy { it.name.lowercase() })
        return Result.success(items)
    }

    fun readText(projectId: String, relativePath: String, maxBytes: Int = 512 * 1024): Result<String> {
        val base = projectDir(projectId)
        val file = PathSecurity.resolveInside(base, relativePath)
            ?: return Result.failure(SecurityException("Path escapes project"))
        if (!file.isFile) return Result.failure(IllegalArgumentException("Not a file"))
        if (file.length() > maxBytes) {
            return Result.failure(IllegalArgumentException("File too large to edit here (${file.length()} bytes)"))
        }
        return Result.success(file.readText())
    }

    fun writeText(projectId: String, relativePath: String, content: String): Result<Unit> {
        val base = projectDir(projectId)
        val file = PathSecurity.resolveInside(base, relativePath)
            ?: return Result.failure(SecurityException("Path escapes project"))
        file.parentFile?.mkdirs()
        file.writeText(content)
        return Result.success(Unit)
    }

    fun createFolder(projectId: String, relativeDir: String, name: String): Result<Unit> {
        if (name.isBlank() || name.contains('/') || name.contains('\\') || name == "..") {
            return Result.failure(IllegalArgumentException("Invalid folder name"))
        }
        val base = projectDir(projectId)
        val parent = if (relativeDir.isBlank() || relativeDir == ".") base
            else PathSecurity.resolveInside(base, relativeDir)
                ?: return Result.failure(SecurityException("Path escapes project"))
        val target = File(parent, name)
        if (!PathSecurity.isInside(base, target)) {
            return Result.failure(SecurityException("Path escapes project"))
        }
        return if (target.mkdirs() || target.exists()) Result.success(Unit)
        else Result.failure(IllegalStateException("Could not create folder"))
    }

    fun createFile(projectId: String, relativeDir: String, name: String): Result<Unit> {
        if (name.isBlank() || name.contains('/') || name.contains('\\') || name == "..") {
            return Result.failure(IllegalArgumentException("Invalid file name"))
        }
        val base = projectDir(projectId)
        val parent = if (relativeDir.isBlank() || relativeDir == ".") base
            else PathSecurity.resolveInside(base, relativeDir)
                ?: return Result.failure(SecurityException("Path escapes project"))
        val target = File(parent, name)
        if (!PathSecurity.isInside(base, target)) {
            return Result.failure(SecurityException("Path escapes project"))
        }
        if (target.exists()) return Result.failure(IllegalArgumentException("Already exists"))
        target.createNewFile()
        return Result.success(Unit)
    }

    fun rename(projectId: String, relativePath: String, newName: String): Result<Unit> {
        if (newName.isBlank() || newName.contains('/') || newName.contains('\\')) {
            return Result.failure(IllegalArgumentException("Invalid name"))
        }
        val base = projectDir(projectId)
        val from = PathSecurity.resolveInside(base, relativePath)
            ?: return Result.failure(SecurityException("Path escapes project"))
        val to = File(from.parentFile, newName)
        if (!PathSecurity.isInside(base, to)) {
            return Result.failure(SecurityException("Path escapes project"))
        }
        return if (from.renameTo(to)) Result.success(Unit)
        else Result.failure(IllegalStateException("Rename failed"))
    }

    fun delete(projectId: String, relativePath: String): Result<Unit> {
        val base = projectDir(projectId)
        val target = PathSecurity.resolveInside(base, relativePath)
            ?: return Result.failure(SecurityException("Path escapes project"))
        if (target == base) return Result.failure(SecurityException("Cannot delete project root"))
        val ok = if (target.isDirectory) target.deleteRecursively() else target.delete()
        return if (ok) Result.success(Unit) else Result.failure(IllegalStateException("Delete failed"))
    }

    /**
     * Safe ZIP extraction (FR-034): the whole archive is validated
     * before a single byte is written — entry paths, symlinks, entry
     * count and total expanded size.
     */
    fun extractZip(projectId: String, zipFile: File, relativeDest: String): Result<Int> {
        val base = projectDir(projectId)
        val dest = if (relativeDest.isBlank() || relativeDest == ".") base
            else PathSecurity.resolveInside(base, relativeDest)
                ?: return Result.failure(SecurityException("Path escapes project"))

        var entryCount = 0
        var totalBytes = 0L
        ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
            var entry: ZipEntry? = zip.nextEntry
            while (entry != null) {
                val verdict = PathSecurity.validateZipEntry(entry)
                if (!verdict.ok) return Result.failure(SecurityException(verdict.reason))
                entryCount++
                if (!entry.isDirectory) totalBytes += entry.size
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        val shape = PathSecurity.validateArchiveShape(entryCount, totalBytes)
        if (!shape.ok) return Result.failure(SecurityException(shape.reason))

        var written = 0
        ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
            var entry: ZipEntry? = zip.nextEntry
            while (entry != null) {
                val target = PathSecurity.resolveInside(dest, entry.name)
                    ?: return Result.failure(SecurityException("Path escapes project: ${entry.name}"))
                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    target.outputStream().buffered().use { out -> zip.copyTo(out) }
                    written++
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return Result.success(written)
    }

    /** Compresses a project folder into a ZIP inside the project's config dir. */
    fun compressFolder(projectId: String, relativeDir: String, outputName: String): Result<File> {
        val base = projectDir(projectId)
        val source = if (relativeDir.isBlank() || relativeDir == ".") base
            else PathSecurity.resolveInside(base, relativeDir)
                ?: return Result.failure(SecurityException("Path escapes project"))
        val outFile = File(File(base, "config"), outputName)
        outFile.parentFile?.mkdirs()
        ZipOutputStream(outFile.outputStream().buffered()).use { zip ->
            source.walkTopDown().filter { it.isFile }.forEach { file ->
                val rel = file.relativeTo(source).path
                zip.putNextEntry(ZipEntry(rel))
                file.inputStream().buffered().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return Result.success(outFile)
    }
}
