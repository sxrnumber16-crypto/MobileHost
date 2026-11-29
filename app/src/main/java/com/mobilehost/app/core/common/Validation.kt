package com.mobilehost.app.core.common

import java.io.File
import java.util.zip.ZipEntry

/**
 * Path and archive safety. Every file operation and every ZIP entry in
 * MobileHost passes through here (PRD FR-027, FR-034; SECURITY_MODEL).
 */
object PathSecurity {

    /** True when [child] stays inside [base] after canonicalisation. */
    fun isInside(base: File, child: File): Boolean {
        val basePath = base.canonicalPath
        val childPath = child.canonicalPath
        return childPath == basePath || childPath.startsWith(basePath + File.separator)
    }

    /** Resolves [relative] under [base], or null when it would escape. */
    fun resolveInside(base: File, relative: String): File? {
        if (relative.isBlank()) return null
        val target = File(base, relative)
        return if (isInside(base, target)) target else null
    }

    /** A project-relative path must not be absolute or contain traversal. */
    fun isSafeRelativePath(path: String): Boolean {
        if (path.isBlank() || path.startsWith("/") || path.startsWith("\\")) return false
        if (path.contains('\\')) return false
        val parts = path.split('/')
        return parts.none { it == ".." || it.isEmpty() } || path == "."
    }

    data class ZipVerdict(val ok: Boolean, val reason: String? = null)

    /**
     * Validates one ZIP entry before extraction: no absolute paths, no
     * traversal, bounded entry size.
     */
    fun validateZipEntry(
        entry: ZipEntry,
        maxEntryBytes: Long = 200L * 1024 * 1024
    ): ZipVerdict {
        val name = entry.name
        if (name.isBlank()) return ZipVerdict(false, "Blank entry name")
        if (name.startsWith("/") || name.startsWith("\\")) {
            return ZipVerdict(false, "Absolute path entry: $name")
        }
        if (name.split('/', '\\').any { it == ".." }) {
            return ZipVerdict(false, "Path traversal entry: $name")
        }
        // Note: ZipEntry exposes no external-attributes API on Android, so
        // symlink entries cannot be detected here. Extraction writes entry
        // bytes as regular files and containment-checks every target path
        // (FileRepository), so a symlink entry cannot create a link or
        // escape the project folder.
        if (!entry.isDirectory && entry.size > maxEntryBytes) {
            return ZipVerdict(false, "Entry too large: $name")
        }
        return ZipVerdict(true)
    }

    /** Validates a whole archive's shape before anything is extracted. */
    fun validateArchiveShape(
        entryCount: Int,
        totalExpandedBytes: Long,
        maxEntries: Int = 10_000,
        maxTotalBytes: Long = 1024L * 1024 * 1024
    ): ZipVerdict {
        if (entryCount > maxEntries) return ZipVerdict(false, "Too many entries: $entryCount")
        if (totalExpandedBytes > maxTotalBytes) {
            return ZipVerdict(false, "Expanded size too large: $totalExpandedBytes")
        }
        return ZipVerdict(true)
    }
}

/** Input validation for user-controlled values (ports, hostnames, names). */
object InputValidation {
    fun isValidPort(port: Int): Boolean = port in 1024..65535

    fun isValidHostname(hostname: String): Boolean {
        if (hostname.isBlank() || hostname.length > 253) return false
        val label = Regex("^[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?$")
        return hostname.split('.').all { label.matches(it) }
    }

    fun isValidProjectName(name: String): Boolean =
        name.isNotBlank() && name.length <= 60 && name.none { it in "/\\:*?\"<>|" }

    /**
     * A gateway route name becomes the first public URL path segment
     * (/route/…), so it is restricted to lowercase letters, digits and
     * hyphens, 1–32 chars, never starting or ending with a hyphen.
     */
    fun isValidRouteName(route: String): Boolean =
        Regex("^[a-z0-9]([a-z0-9-]{0,30}[a-z0-9])?$").matches(route)

    /**
     * Environment variable names follow the POSIX shell convention —
     * a letter or underscore, then letters, digits or underscores —
     * so a name saved here is valid for PHP CGI and for Node/Python
     * process environments alike.
     */
    fun isValidEnvName(name: String): Boolean =
        Regex("^[A-Za-z_][A-Za-z0-9_]*$").matches(name)
}
