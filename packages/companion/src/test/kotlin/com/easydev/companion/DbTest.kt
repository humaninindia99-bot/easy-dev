package com.easydev.companion

import java.io.File
import java.nio.file.Files
import java.sql.DriverManager
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DbTest {
    private fun tempDb(poolSize: Int = 4): Pair<Db, File> {
        val dir = Files.createTempDirectory("companion-db-test").toFile()
        val file = File(dir, "test.db")
        return Db(file.absolutePath, poolSize = poolSize, busyTimeoutMs = 5_000) to file
    }

    @Test fun poolHandlesConcurrentReadersAndWriters() {
        val (db, _) = tempDb(poolSize = 4)
        db.use {
            val user = db.createUser("pool@test.co", "Pool", "hash")!!
            val pool = Executors.newFixedThreadPool(16)
            try {
                val futures = (1..64).map { i ->
                    pool.submit(Callable {
                        db.createServer(user.id, "srv-$i", "http://127.0.0.1:4096", null)
                        db.listServers(user.id)
                        db.audit(user.id, "test_event", detail = "i=$i")
                        assertNotNull(db.healthCheck())
                        i
                    })
                }
                futures.forEach { it.get(30, TimeUnit.SECONDS) }
            } finally {
                pool.shutdownNow()
            }
            assertEquals(64, db.listServers(user.id).size)
            assertEquals(64, db.listAudit(user.id, limit = 200).size)
            val stats = db.poolStats()
            assertNotNull(stats)
            assertTrue(stats.totalConnections <= 4, "pool must stay bounded, was ${stats.totalConnections}")
        }
    }

    @Test fun refreshRotationReuseDetectionRevokesFamily() {
        val (db, _) = tempDb()
        db.use {
            val user = db.createUser("reuse@test.co", null, "hash")!!
            val expiry = System.currentTimeMillis() + 60_000
            db.saveRefreshToken(user.id, hashToken("token-1"), expiry, familyId = "family-1")

            val rotated = db.rotateRefreshToken(hashToken("token-1"), hashToken("token-2"), expiry)
            assertTrue(rotated is RotateResult.Rotated)
            assertEquals("family-1", rotated.familyId)

            // Presenting the rotated-out token again = reuse -> family revoked.
            val reuse = db.rotateRefreshToken(hashToken("token-1"), hashToken("token-x"), expiry)
            assertTrue(reuse is RotateResult.ReuseDetected)

            // The legitimately rotated successor is dead too.
            val successor = db.rotateRefreshToken(hashToken("token-2"), hashToken("token-3"), expiry)
            assertTrue(successor is RotateResult.Invalid)

            // Other families of the same user are unaffected.
            db.saveRefreshToken(user.id, hashToken("other-1"), expiry, familyId = "family-2")
            assertTrue(db.rotateRefreshToken(hashToken("other-1"), hashToken("other-2"), expiry) is RotateResult.Rotated)
        }
    }

    @Test fun refreshReuseLeewayAllowsClientRetry() {
        val (db, _) = tempDb()
        db.use {
            val user = db.createUser("leeway@test.co", null, "hash")!!
            val expiry = System.currentTimeMillis() + 60_000
            db.saveRefreshToken(user.id, hashToken("token-1"), expiry, familyId = "family-1")
            assertTrue(db.rotateRefreshToken(hashToken("token-1"), hashToken("token-2"), expiry) is RotateResult.Rotated)
            // Retry with the old token inside the leeway window: fresh token, no revocation.
            val retry = db.rotateRefreshToken(
                hashToken("token-1"), hashToken("token-2b"), expiry, reuseLeewayMs = 60_000,
            )
            assertTrue(retry is RotateResult.Rotated)
            // Original successor still works.
            assertTrue(db.rotateRefreshToken(hashToken("token-2"), hashToken("token-3"), expiry) is RotateResult.Rotated)
        }
    }

    @Test fun concurrentRotationOfSameTokenHasExactlyOneWinner() {
        val (db, _) = tempDb(poolSize = 8)
        db.use {
            val user = db.createUser("race@test.co", null, "hash")!!
            val expiry = System.currentTimeMillis() + 60_000
            db.saveRefreshToken(user.id, hashToken("token-1"), expiry, familyId = "family-1")
            val pool = Executors.newFixedThreadPool(8)
            try {
                val futures = (1..8).map { i ->
                    pool.submit(Callable {
                        db.rotateRefreshToken(hashToken("token-1"), hashToken("token-new-$i"), expiry)
                    })
                }
                val results = futures.map { it.get(30, TimeUnit.SECONDS) }
                assertEquals(1, results.count { it is RotateResult.Rotated }, "exactly one rotation may win: $results")
            } finally {
                pool.shutdownNow()
            }
        }
    }

    @Test fun expiredAndUnknownRefreshTokens() {
        val (db, _) = tempDb()
        db.use {
            val user = db.createUser("exp@test.co", null, "hash")!!
            db.saveRefreshToken(user.id, hashToken("old"), System.currentTimeMillis() - 1_000, familyId = "f")
            assertTrue(
                db.rotateRefreshToken(hashToken("old"), hashToken("new"), System.currentTimeMillis() + 60_000)
                    is RotateResult.Expired
            )
            assertTrue(
                db.rotateRefreshToken(hashToken("nope"), hashToken("new"), System.currentTimeMillis() + 60_000)
                    is RotateResult.Invalid
            )
            assertNull(db.refreshTokenUser(hashToken("old")))
        }
    }

    @Test fun legacyDatabaseIsMigratedAndLegacyTokensRotate() {
        val dir = Files.createTempDirectory("companion-legacy-test").toFile()
        val file = File(dir, "legacy.db")
        // Pre-hardening schema: no family/audit columns or tables.
        DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").use { conn ->
            conn.createStatement().use { st ->
                st.execute(
                    """CREATE TABLE users(id INTEGER PRIMARY KEY AUTOINCREMENT, email TEXT NOT NULL UNIQUE,
                       name TEXT, password_hash TEXT NOT NULL, created_at INTEGER NOT NULL)"""
                )
                st.execute(
                    """CREATE TABLE refresh_tokens(id INTEGER PRIMARY KEY AUTOINCREMENT,
                       user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                       token_hash TEXT NOT NULL UNIQUE, expires_at INTEGER NOT NULL,
                       revoked INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL)"""
                )
                st.execute(
                    """CREATE TABLE servers(id INTEGER PRIMARY KEY AUTOINCREMENT,
                       user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                       name TEXT NOT NULL, url TEXT NOT NULL, token_encrypted TEXT,
                       created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)"""
                )
                st.execute("INSERT INTO users(email,name,password_hash,created_at) VALUES('legacy@test.co','L','hash',1)")
                st.execute(
                    "INSERT INTO refresh_tokens(user_id,token_hash,expires_at,created_at) VALUES(1,'${hashToken("legacy-token")}',${System.currentTimeMillis() + 60_000},1)"
                )
            }
        }
        Db(file.absolutePath).use { db ->
            val expiry = System.currentTimeMillis() + 60_000
            val rotated = db.rotateRefreshToken(hashToken("legacy-token"), hashToken("legacy-token-2"), expiry)
            assertTrue(rotated is RotateResult.Rotated, "legacy token must rotate after migration: $rotated")
            // Reuse of the legacy token is detected too (family assigned at rotation).
            assertTrue(
                db.rotateRefreshToken(hashToken("legacy-token"), hashToken("x"), expiry)
                    is RotateResult.ReuseDetected
            )
            db.audit(1, "login")
            assertEquals(1, db.listAudit(1).size)
            assertNotNull(db.healthCheck())
        }
    }

    @Test fun auditSessionsAndPrune() {
        val (db, file) = tempDb()
        db.use {
            val user = db.createUser("audit@test.co", null, "hash")!!
            val expiry = System.currentTimeMillis() + 60_000
            db.saveRefreshToken(user.id, hashToken("a1"), expiry, familyId = "fam-a", ip = "1.2.3.4", userAgent = "app/1")
            db.saveRefreshToken(user.id, hashToken("b1"), expiry, familyId = "fam-b")

            val sessions = db.listSessions(user.id)
            assertEquals(setOf("fam-a", "fam-b"), sessions.map { it.familyId }.toSet())
            assertEquals("1.2.3.4", sessions.first { it.familyId == "fam-a" }.ip)

            assertTrue(db.revokeSession(user.id, "fam-a"))
            assertEquals(listOf("fam-b"), db.listSessions(user.id).map { it.familyId })
            assertNull(db.refreshTokenUser(hashToken("a1")))

            db.audit(user.id, "login", ip = "1.2.3.4")
            db.audit(user.id, "logout")
            val events = db.listAudit(user.id)
            assertEquals(listOf("logout", "login"), events.map { it.event }) // newest first
            assertEquals(1, db.listAudit(user.id, limit = 1).size)
            assertEquals(listOf("login"), db.listAudit(user.id, limit = 1, offset = 1).map { it.event })

            // Backdate one row beyond retention and prune.
            DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").use { conn ->
                conn.createStatement().use { st ->
                    st.execute("UPDATE audit_log SET created_at=1 WHERE event='login'")
                }
            }
            assertEquals(1, db.pruneAudit(180))
            assertEquals(listOf("logout"), db.listAudit(user.id).map { it.event })

            assertEquals(1, db.revokeAllRefreshTokens(user.id))
            assertTrue(db.listSessions(user.id).isEmpty())
        }
    }
}
