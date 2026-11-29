package com.mobilehost.app.runtime

import com.mobilehost.app.core.common.PathSecurity
import com.mobilehost.app.core.gateway.MiniJson
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** A .mhpack manifest or content problem. The message is shown to the user verbatim. */
class RuntimePackageException(message: String) : Exception(message)

/**
 * One runtime package manifest (the `manifest.json` at the root of a
 * .mhpack ZIP):
 *
 * {
 *   "id": "php" | "node" | "python",
 *   "name": "PHP",
 *   "version": "8.3.x",
 *   "abi": "arm64-v8a" | "armeabi-v7a" | "x86_64" | "any",
 *   "entry": "bin/php",
 *   "verifyArgs": ["--version"],
 *   "files": { "bin/php": "<sha256 hex>", "lib/...": "<sha256 hex>" }
 * }
 *
 * `entry` is the main binary, relative to the package root, and must
 * itself be listed in `files`. `files` must list every file in the
 * package (except manifest.json itself) with the SHA-256 of its
 * contents — installation rejects anything unlisted, missing or
 * mismatched, so what runs is exactly what the manifest describes.
 *
 * This file is pure Kotlin/JVM (the project's MiniJson codec is the
 * only project dependency) so parsing and checksum verification are
 * fully unit-testable.
 */
data class RuntimeManifest(
    val id: String,
    val name: String,
    val version: String,
    val abi: String,
    val entry: String,
    val verifyArgs: List<String>,
    val files: Map<String, String>
)

object RuntimePackage {

    val SUPPORTED_IDS: Set<String> = setOf(RuntimeIds.PHP, RuntimeIds.NODE, RuntimeIds.PYTHON)
    val SUPPORTED_ABIS: Set<String> = setOf("arm64-v8a", "armeabi-v7a", "x86_64", "any")
    private val SHA256_HEX = Regex("^[0-9a-fA-F]{64}$")

    /** Parses and structurally validates a manifest. Throws [RuntimePackageException]. */
    fun parseManifest(json: String): RuntimeManifest {
        val root = try {
            MiniJson.parse(json)
        } catch (e: Exception) {
            throw RuntimePackageException("manifest.json is not valid JSON: ${e.message}")
        }
        val obj = root as? Map<*, *>
            ?: throw RuntimePackageException("manifest.json must be a JSON object")

        fun stringField(name: String): String? = obj[name] as? String

        val id = stringField("id")?.trim()?.lowercase()
            ?: throw RuntimePackageException("manifest.json is missing string field 'id'")
        if (id !in SUPPORTED_IDS) {
            throw RuntimePackageException("Unsupported runtime id '$id' (expected one of $SUPPORTED_IDS)")
        }
        val version = stringField("version")?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw RuntimePackageException("manifest.json is missing a non-empty 'version'")
        val name = stringField("name")?.trim()?.takeIf { it.isNotEmpty() } ?: id
        val abi = stringField("abi")?.trim()?.lowercase()
            ?: throw RuntimePackageException("manifest.json is missing string field 'abi'")
        if (abi !in SUPPORTED_ABIS) {
            throw RuntimePackageException("Unsupported abi '$abi' (expected one of $SUPPORTED_ABIS)")
        }
        val entry = stringField("entry")?.trim()
            ?: throw RuntimePackageException("manifest.json is missing string field 'entry'")
        validateEntryPath(entry)?.let {
            throw RuntimePackageException("Invalid entry path '$entry': $it")
        }
        if (entry == "manifest.json") {
            throw RuntimePackageException("Entry must not be manifest.json itself")
        }
        val verifyArgs = when (val raw = obj["verifyArgs"]) {
            null -> listOf("--version")
            is List<*> -> {
                if (raw.isEmpty() || raw.any { it !is String || it.isBlank() }) {
                    throw RuntimePackageException("'verifyArgs' must be a non-empty array of strings")
                }
                raw.filterIsInstance<String>()
            }
            else -> throw RuntimePackageException("'verifyArgs' must be an array of strings")
        }
        val filesRaw = obj["files"] as? Map<*, *>
            ?: throw RuntimePackageException("manifest.json is missing object field 'files'")
        if (filesRaw.isEmpty()) {
            throw RuntimePackageException("'files' must list at least the entry file")
        }
        val files = LinkedHashMap<String, String>()
        for ((key, value) in filesRaw) {
            val path = key as? String
                ?: throw RuntimePackageException("'files' keys must be strings")
            validateEntryPath(path)?.let {
                throw RuntimePackageException("Invalid file path '$path' in manifest: $it")
            }
            val hash = value as? String
                ?: throw RuntimePackageException("Hash for '$path' must be a string")
            if (!SHA256_HEX.matches(hash)) {
                throw RuntimePackageException("Hash for '$path' is not a SHA-256 hex digest")
            }
            files[path] = hash.lowercase()
        }
        if (entry !in files) {
            throw RuntimePackageException("Entry '$entry' is not listed in 'files'")
        }
        return RuntimeManifest(id, name, version, abi, entry, verifyArgs, files)
    }

    /**
     * Validates one package-relative path (a manifest file key or a
     * ZIP entry name): it must be a safe relative path — no absolute
     * paths, no traversal, no backslashes. Returns the problem, or
     * null when the path is safe.
     */
    fun validateEntryPath(path: String): String? {
        if (path.isBlank()) return "path is blank"
        if (path.startsWith("/") || path.startsWith("\\")) return "absolute paths are not allowed"
        if (path.contains('\\')) return "backslashes are not allowed"
        if (!PathSecurity.isSafeRelativePath(path)) return "path traversal is not allowed"
        return null
    }

    /**
     * Compares the manifest's expected hashes with the hashes of what
     * was actually found in the package. Returns the first problem —
     * a listed file missing, a checksum mismatch, or a package file
     * the manifest does not list — or null when everything matches.
     */
    fun verifyChecksums(manifest: RuntimeManifest, actualHashes: Map<String, String>): String? {
        for ((path, expected) in manifest.files) {
            val actual = actualHashes[path]
                ?: return "File listed in the manifest is missing from the package: $path"
            if (!actual.equals(expected, ignoreCase = true)) {
                return "Checksum mismatch for $path (manifest $expected, package $actual)"
            }
        }
        for (path in actualHashes.keys) {
            if (path !in manifest.files) {
                return "Package contains a file the manifest does not list: $path"
            }
        }
        return null
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input -> digestStream(digest, input) }
        return digest.digest().toHex()
    }

    /** Feeds a whole stream into [digest]; returns the number of bytes read. */
    fun digestStream(digest: MessageDigest, input: InputStream): Long {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
            total += read
        }
        return total
    }

    fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
