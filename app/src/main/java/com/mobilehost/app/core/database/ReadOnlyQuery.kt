package com.mobilehost.app.core.database

import java.util.Locale

/**
 * The guard behind the Database Manager's query box (Phase 6): only
 * a single read-only statement may run. Pure logic, no Android
 * imports, so the rules are fully unit-testable.
 *
 * A statement is allowed only when:
 * - after trimming, it starts with SELECT, WITH, PRAGMA or EXPLAIN
 *   (case-insensitive),
 * - it is a single statement: a ';' may appear only as the very last
 *   character, and
 * - it contains none of INSERT / UPDATE / DELETE / DROP / ALTER /
 *   CREATE / ATTACH / VACUUM as a whole word (so a column named
 *   `dropdown` is fine, a `DROP` keyword is not — including inside a
 *   WITH clause or a string literal; the guard is deliberately
 *   conservative).
 *
 * The manager also opens databases read-only, so this guard is the
 * second of two layers, not the only one.
 */
object ReadOnlyQuery {

    sealed interface Verdict {
        data object Allowed : Verdict
        data class Rejected(val reason: String) : Verdict
    }

    private val ALLOWED_PREFIXES = listOf("SELECT", "WITH", "PRAGMA", "EXPLAIN")
    private val FORBIDDEN_KEYWORDS =
        listOf("INSERT", "UPDATE", "DELETE", "DROP", "ALTER", "CREATE", "ATTACH", "VACUUM")

    fun check(sql: String): Verdict {
        val trimmed = sql.trim()
        if (trimmed.isEmpty()) return Verdict.Rejected("Query is empty")
        val core = if (trimmed.endsWith(";")) trimmed.dropLast(1).trimEnd() else trimmed
        if (core.isEmpty()) return Verdict.Rejected("Query is empty")
        if (core.contains(';')) {
            return Verdict.Rejected("Only a single statement is allowed")
        }
        val firstWord = core.takeWhile { it.isLetter() }.uppercase(Locale.US)
        if (firstWord !in ALLOWED_PREFIXES) {
            return Verdict.Rejected(
                "Only SELECT, WITH, PRAGMA and EXPLAIN statements are allowed"
            )
        }
        for (keyword in FORBIDDEN_KEYWORDS) {
            if (Regex("\\b$keyword\\b", RegexOption.IGNORE_CASE).containsMatchIn(core)) {
                return Verdict.Rejected(
                    "Keyword $keyword is not allowed in a read-only query"
                )
            }
        }
        return Verdict.Allowed
    }
}
