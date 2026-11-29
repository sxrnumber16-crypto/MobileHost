package com.mobilehost.app

import com.mobilehost.app.core.database.ReadOnlyQuery
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for the Phase 6 read-only query guard. */
class ReadOnlyQueryTest {

    private fun assertAllowed(sql: String) {
        val verdict = ReadOnlyQuery.check(sql)
        assertTrue("Expected ALLOWED for: $sql — got $verdict", verdict is ReadOnlyQuery.Verdict.Allowed)
    }

    private fun assertRejected(sql: String) {
        val verdict = ReadOnlyQuery.check(sql)
        assertTrue(
            "Expected REJECTED for: $sql — got $verdict",
            verdict is ReadOnlyQuery.Verdict.Rejected
        )
    }

    @Test
    fun `plain selects are allowed`() {
        assertAllowed("SELECT * FROM users")
        assertAllowed("select id, name from users where id = 3")
        assertAllowed("  SELECT 1  ")
        assertAllowed("SELECT * FROM users;")
        assertAllowed("SELECT dropdown, created_at FROM t")
    }

    @Test
    fun `with pragma and explain are allowed`() {
        assertAllowed("WITH x AS (SELECT 1) SELECT * FROM x")
        assertAllowed("PRAGMA table_info(users)")
        assertAllowed("pragma journal_mode")
        assertAllowed("EXPLAIN SELECT * FROM users")
        assertAllowed("EXPLAIN QUERY PLAN SELECT * FROM users")
    }

    @Test
    fun `writes are rejected`() {
        assertRejected("UPDATE users SET name = 'x'")
        assertRejected("INSERT INTO users VALUES (1)")
        assertRejected("DELETE FROM users")
        assertRejected("DROP TABLE users")
        assertRejected("ALTER TABLE users ADD COLUMN x TEXT")
        assertRejected("CREATE TABLE x (id INTEGER)")
        assertRejected("VACUUM")
        assertRejected("ATTACH DATABASE 'other.db' AS other")
    }

    @Test
    fun `multi statement input is rejected`() {
        assertRejected("SELECT 1; SELECT 2")
        assertRejected("SELECT * FROM users; DROP TABLE users")
        assertRejected("SELECT 1;;")
        assertRejected("; SELECT 1")
    }

    @Test
    fun `select with an embedded forbidden keyword is rejected`() {
        assertRejected("SELECT * FROM t WHERE note = 'x' DROP")
        assertRejected("WITH x AS (SELECT 1) DELETE FROM t")
    }

    @Test
    fun `empty and non queries are rejected`() {
        assertRejected("")
        assertRejected("   ")
        assertRejected(";")
        assertRejected("users")
        assertRejected("(SELECT 1)")
    }
}
