package com.easydev.companion

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.sqlite.SQLiteConfig
import org.sqlite.SQLiteDataSource
import java.io.File
import java.sql.Connection
import java.sql.Statement
import java.util.UUID

data class UserRow(val id: Long, val email: String, val name: String?, val passwordHash: String, val createdAt: Long)
data class ServerRow(
    val id: Long, val userId: Long, val name: String, val url: String,
    val tokenEncrypted: String?, val createdAt: Long, val updatedAt: Long,
)
data class AuditRow(
    val id: Long, val userId: Long?, val event: String,
    val ip: String?, val userAgent: String?, val detail: String?, val createdAt: Long,
)
data class SessionRow(
    val familyId: String, val createdAt: Long, val expiresAt: Long,
    val ip: String?, val userAgent: String?,
)

/** Outcome of an atomic refresh-token rotation attempt. */
sealed interface RotateResult {
    data class Rotated(val userId: Long, val familyId: String) : RotateResult
    /** A previously rotated token was presented again: family revoked. */
    data class ReuseDetected(val userId: Long) : RotateResult
    data object Invalid : RotateResult
    data object Expired : RotateResult
}

/**
 * SQLite via a bounded HikariCP pool. WAL mode lets readers run concurrently
 * while writers serialize on the SQLite write lock (busy_timeout absorbs
 * contention instead of failing with SQLITE_BUSY). Every connection gets
 * foreign_keys=ON, busy_timeout and synchronous=NORMAL via SQLiteConfig.
 */
class Db(
    dbPath: String,
    poolSize: Int = 8,
    busyTimeoutMs: Int = 5_000,
) : AutoCloseable {
    private val dataSource: HikariDataSource

    init {
        File(dbPath).parentFile?.mkdirs()
        Class.forName("org.sqlite.JDBC")
        val sqliteConfig = SQLiteConfig().apply {
            setJournalMode(SQLiteConfig.JournalMode.WAL)
            setSynchronous(SQLiteConfig.SynchronousMode.NORMAL)
            enforceForeignKeys(true)
            setBusyTimeout(busyTimeoutMs)
            setCacheSize(-16_000) // ~16 MB page cache per connection
            setPragma(SQLiteConfig.Pragma.TEMP_STORE, "MEMORY")
        }
        val sqliteDs = SQLiteDataSource(sqliteConfig).apply { url = "jdbc:sqlite:$dbPath" }
        dataSource = HikariDataSource(HikariConfig().apply {
            this.dataSource = sqliteDs
            poolName = "easydev-companion-db"
            maximumPoolSize = poolSize.coerceIn(1, 64)
            minimumIdle = 1
            connectionTimeout = 10_000
            idleTimeout = 300_000
            maxLifetime = 1_800_000
            leakDetectionThreshold = 30_000
            connectionTestQuery = "SELECT 1"
        })
        migrate()
    }

    override fun close() = dataSource.close()

    private fun <T> withConn(block: (Connection) -> T): T = dataSource.connection.use(block)

    private fun migrate() = withConn { conn ->
        conn.createStatement().use { st ->
            st.execute(
                """CREATE TABLE IF NOT EXISTS users(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    email TEXT NOT NULL UNIQUE,
                    name TEXT,
                    password_hash TEXT NOT NULL,
                    created_at INTEGER NOT NULL)"""
            )
            st.execute(
                """CREATE TABLE IF NOT EXISTS refresh_tokens(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                    token_hash TEXT NOT NULL UNIQUE,
                    expires_at INTEGER NOT NULL,
                    revoked INTEGER NOT NULL DEFAULT 0,
                    created_at INTEGER NOT NULL)"""
            )
            st.execute(
                """CREATE TABLE IF NOT EXISTS servers(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                    name TEXT NOT NULL,
                    url TEXT NOT NULL,
                    token_encrypted TEXT,
                    created_at INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL)"""
            )
            st.execute(
                """CREATE TABLE IF NOT EXISTS audit_log(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    user_id INTEGER REFERENCES users(id) ON DELETE CASCADE,
                    event TEXT NOT NULL,
                    ip TEXT,
                    user_agent TEXT,
                    detail TEXT,
                    created_at INTEGER NOT NULL)"""
            )
            // Additive migrations for pre-existing databases.
            val tokenCols = tableColumns(conn, "refresh_tokens")
            if ("family_id" !in tokenCols) st.execute("ALTER TABLE refresh_tokens ADD COLUMN family_id TEXT")
            if ("replaced_by" !in tokenCols) st.execute("ALTER TABLE refresh_tokens ADD COLUMN replaced_by INTEGER")
            if ("revoked_at" !in tokenCols) st.execute("ALTER TABLE refresh_tokens ADD COLUMN revoked_at INTEGER")
            if ("revoke_reason" !in tokenCols) st.execute("ALTER TABLE refresh_tokens ADD COLUMN revoke_reason TEXT")
            if ("ip" !in tokenCols) st.execute("ALTER TABLE refresh_tokens ADD COLUMN ip TEXT")
            if ("user_agent" !in tokenCols) st.execute("ALTER TABLE refresh_tokens ADD COLUMN user_agent TEXT")

            st.execute("CREATE INDEX IF NOT EXISTS idx_refresh_tokens_user ON refresh_tokens(user_id)")
            st.execute("CREATE INDEX IF NOT EXISTS idx_refresh_tokens_family ON refresh_tokens(family_id)")
            st.execute("CREATE INDEX IF NOT EXISTS idx_servers_user ON servers(user_id)")
            st.execute("CREATE INDEX IF NOT EXISTS idx_audit_user_time ON audit_log(user_id, created_at DESC)")
        }
    }

    private fun tableColumns(conn: Connection, table: String): Set<String> =
        conn.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info($table)").use { rs ->
                buildSet { while (rs.next()) add(rs.getString(2)) }
            }
        }

    /** Cheap liveness probe; returns latency ms, or null if the DB is unreachable. */
    fun healthCheck(): Long? {
        val started = System.nanoTime()
        return try {
            withConn { conn ->
                conn.createStatement().use { st ->
                    st.executeQuery("SELECT 1").use { rs -> if (rs.next()) (System.nanoTime() - started) / 1_000_000 else null }
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    fun poolStats(): DbPoolSnapshot? = runCatching {
        val mx = dataSource.hikariPoolMXBean
        DbPoolSnapshot(mx.activeConnections, mx.idleConnections, mx.totalConnections, mx.threadsAwaitingConnection)
    }.getOrNull()

    // ---- users ----
    fun createUser(email: String, name: String?, passwordHash: String): UserRow? = withConn { conn ->
        val now = System.currentTimeMillis()
        conn.prepareStatement(
            "INSERT INTO users(email,name,password_hash,created_at) VALUES(?,?,?,?)",
            Statement.RETURN_GENERATED_KEYS,
        ).use { ps ->
            ps.setString(1, email); ps.setString(2, name); ps.setString(3, passwordHash); ps.setLong(4, now)
            try { ps.executeUpdate() } catch (e: Exception) {
                if (e.message?.contains("UNIQUE") == true) return@withConn null
                throw e
            }
            ps.generatedKeys.use { rs -> if (rs.next()) UserRow(rs.getLong(1), email, name, passwordHash, now) else null }
        }
    }

    fun userByEmail(email: String): UserRow? = withConn { conn ->
        conn.prepareStatement("SELECT id,email,name,password_hash,created_at FROM users WHERE email=?").use { ps ->
            ps.setString(1, email)
            ps.executeQuery().use { rs ->
                if (rs.next()) UserRow(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(5)) else null
            }
        }
    }

    fun userById(id: Long): UserRow? = withConn { conn ->
        conn.prepareStatement("SELECT id,email,name,password_hash,created_at FROM users WHERE id=?").use { ps ->
            ps.setLong(1, id)
            ps.executeQuery().use { rs ->
                if (rs.next()) UserRow(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(5)) else null
            }
        }
    }

    // ---- refresh tokens (rotating, family-scoped, reuse detection) ----

    /** Stores a new refresh token; returns its row id. [familyId] groups one login/device. */
    fun saveRefreshToken(
        userId: Long, tokenHash: String, expiresAt: Long,
        familyId: String = UUID.randomUUID().toString(),
        ip: String? = null, userAgent: String? = null,
    ): Long = withConn { conn -> insertRefreshToken(conn, userId, tokenHash, expiresAt, familyId, ip, userAgent) }

    private fun insertRefreshToken(
        conn: Connection, userId: Long, tokenHash: String, expiresAt: Long,
        familyId: String, ip: String?, userAgent: String?,
    ): Long {
        conn.prepareStatement(
            "INSERT INTO refresh_tokens(user_id,token_hash,expires_at,created_at,family_id,ip,user_agent) VALUES(?,?,?,?,?,?,?)",
            Statement.RETURN_GENERATED_KEYS,
        ).use { ps ->
            ps.setLong(1, userId); ps.setString(2, tokenHash); ps.setLong(3, expiresAt)
            ps.setLong(4, System.currentTimeMillis()); ps.setString(5, familyId)
            ps.setString(6, ip); ps.setString(7, userAgent)
            ps.executeUpdate()
            ps.generatedKeys.use { rs -> rs.next(); return rs.getLong(1) }
        }
    }

    /**
     * Atomically rotates [oldTokenHash] to [newTokenHash].
     *
     * The claim is a single conditional UPDATE, so concurrent refreshes with
     * the same token cannot both succeed. Presenting an already-rotated token
     * (past [reuseLeewayMs]) is treated as token theft: the entire family is
     * revoked, including the legitimately rotated successor.
     */
    fun rotateRefreshToken(
        oldTokenHash: String, newTokenHash: String, newExpiresAt: Long,
        ip: String? = null, userAgent: String? = null, reuseLeewayMs: Long = 0,
    ): RotateResult = withConn { conn ->
        val now = System.currentTimeMillis()
        val newFamily = UUID.randomUUID().toString()
        conn.autoCommit = false
        try {
            // Claim: only succeeds for a live token. Legacy rows (family NULL)
            // get a family assigned here so reuse detection covers them too.
            val claimed = conn.prepareStatement(
                """UPDATE refresh_tokens
                   SET revoked=1, revoke_reason='rotated', revoked_at=?, family_id=COALESCE(family_id, ?)
                   WHERE token_hash=? AND revoked=0 AND expires_at>=?"""
            ).use { ps ->
                ps.setLong(1, now); ps.setString(2, newFamily); ps.setString(3, oldTokenHash); ps.setLong(4, now)
                ps.executeUpdate()
            }
            if (claimed == 1) {
                val (oldId, userId, familyId) = conn.prepareStatement(
                    "SELECT id,user_id,family_id FROM refresh_tokens WHERE token_hash=?"
                ).use { ps ->
                    ps.setString(1, oldTokenHash)
                    ps.executeQuery().use { rs -> rs.next(); Triple(rs.getLong(1), rs.getLong(2), rs.getString(3)) }
                }
                val newId = insertRefreshToken(conn, userId, newTokenHash, newExpiresAt, familyId, ip, userAgent)
                conn.prepareStatement("UPDATE refresh_tokens SET replaced_by=? WHERE id=?").use { ps ->
                    ps.setLong(1, newId); ps.setLong(2, oldId); ps.executeUpdate()
                }
                conn.commit()
                return@withConn RotateResult.Rotated(userId, familyId)
            }
            conn.rollback()
        } catch (e: Exception) {
            runCatching { conn.rollback() }
            throw e
        } finally {
            // Back to autocommit before classifying: a read-then-write inside
            // one deferred transaction can fail with SQLITE_BUSY_SNAPSHOT
            // when another connection writes in between. The classification
            // writes below are single statements, atomic on their own.
            runCatching { conn.autoCommit = true }
        }

        // Classify the failure (autocommit reads/writes from here on).
        run {

            data class Row(val userId: Long, val expiresAt: Long, val revoked: Int,
                           val reason: String?, val revokedAt: Long?, val familyId: String?)
            val row = conn.prepareStatement(
                "SELECT user_id,expires_at,revoked,revoke_reason,revoked_at,family_id FROM refresh_tokens WHERE token_hash=?"
            ).use { ps ->
                ps.setString(1, oldTokenHash)
                ps.executeQuery().use { rs ->
                    if (!rs.next()) null else Row(
                        rs.getLong(1), rs.getLong(2), rs.getInt(3), rs.getString(4),
                        rs.getLong(5).takeIf { !rs.wasNull() }, rs.getString(6),
                    )
                }
            } ?: return@withConn RotateResult.Invalid

            when {
                row.revoked == 0 && row.expiresAt < now -> RotateResult.Expired
                row.revoked != 0 && row.reason == "rotated" && row.familyId != null -> {
                    val withinLeeway = reuseLeewayMs > 0 && row.revokedAt != null &&
                        now - row.revokedAt <= reuseLeewayMs
                    if (withinLeeway) {
                        // Client retry after a dropped response: issue a fresh
                        // token in the same family instead of nuking the session.
                        insertRefreshToken(conn, row.userId, newTokenHash, newExpiresAt, row.familyId, ip, userAgent)
                        RotateResult.Rotated(row.userId, row.familyId)
                    } else {
                        conn.prepareStatement(
                            """UPDATE refresh_tokens SET revoked=1, revoke_reason='reuse_detected', revoked_at=?
                               WHERE family_id=? AND revoked=0"""
                        ).use { ps ->
                            ps.setLong(1, now); ps.setString(2, row.familyId); ps.executeUpdate()
                        }
                        RotateResult.ReuseDetected(row.userId)
                    }
                }
                row.expiresAt < now -> RotateResult.Expired
                else -> RotateResult.Invalid
            }
        }
    }

    /** Returns userId for a live refresh token, or null. (Read-only check.) */
    fun refreshTokenUser(tokenHash: String): Long? = withConn { conn ->
        conn.prepareStatement(
            "SELECT user_id,expires_at,revoked FROM refresh_tokens WHERE token_hash=?"
        ).use { ps ->
            ps.setString(1, tokenHash)
            ps.executeQuery().use { rs ->
                if (!rs.next()) null
                else if (rs.getInt(3) != 0 || rs.getLong(2) < System.currentTimeMillis()) null
                else rs.getLong(1)
            }
        }
    }

    fun revokeRefreshToken(tokenHash: String, reason: String = "logout") = withConn { conn ->
        conn.prepareStatement(
            "UPDATE refresh_tokens SET revoked=1, revoke_reason=?, revoked_at=? WHERE token_hash=? AND revoked=0"
        ).use { ps ->
            ps.setString(1, reason); ps.setLong(2, System.currentTimeMillis()); ps.setString(3, tokenHash)
            ps.executeUpdate()
        }
        Unit
    }

    /** Revokes every live refresh token of the user (all devices). Returns count. */
    fun revokeAllRefreshTokens(userId: Long, reason: String = "logout_all"): Int = withConn { conn ->
        conn.prepareStatement(
            "UPDATE refresh_tokens SET revoked=1, revoke_reason=?, revoked_at=? WHERE user_id=? AND revoked=0"
        ).use { ps ->
            ps.setString(1, reason); ps.setLong(2, System.currentTimeMillis()); ps.setLong(3, userId)
            ps.executeUpdate()
        }
    }

    /** Active sessions = token families with at least one live token. */
    fun listSessions(userId: Long): List<SessionRow> = withConn { conn ->
        conn.prepareStatement(
            """SELECT family_id, MIN(created_at), MAX(expires_at),
                      (SELECT ip FROM refresh_tokens t2 WHERE t2.family_id=t.family_id ORDER BY t2.id DESC LIMIT 1),
                      (SELECT user_agent FROM refresh_tokens t2 WHERE t2.family_id=t.family_id ORDER BY t2.id DESC LIMIT 1)
               FROM refresh_tokens t
               WHERE user_id=? AND family_id IS NOT NULL AND revoked=0 AND expires_at>=?
               GROUP BY family_id ORDER BY MIN(created_at) DESC"""
        ).use { ps ->
            ps.setLong(1, userId); ps.setLong(2, System.currentTimeMillis())
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(
                        SessionRow(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getString(4), rs.getString(5))
                    )
                }
            }
        }
    }

    /** Revokes one session family owned by the user. Returns true if any token was live. */
    fun revokeSession(userId: Long, familyId: String): Boolean = withConn { conn ->
        conn.prepareStatement(
            """UPDATE refresh_tokens SET revoked=1, revoke_reason='session_revoked', revoked_at=?
               WHERE user_id=? AND family_id=? AND revoked=0"""
        ).use { ps ->
            ps.setLong(1, System.currentTimeMillis()); ps.setLong(2, userId); ps.setString(3, familyId)
            ps.executeUpdate() > 0
        }
    }

    // ---- audit log ----
    fun audit(userId: Long?, event: String, ip: String? = null, userAgent: String? = null, detail: String? = null) =
        withConn { conn ->
            conn.prepareStatement(
                "INSERT INTO audit_log(user_id,event,ip,user_agent,detail,created_at) VALUES(?,?,?,?,?,?)"
            ).use { ps ->
                if (userId == null) ps.setObject(1, null) else ps.setLong(1, userId)
                ps.setString(2, event); ps.setString(3, ip)
                ps.setString(4, userAgent?.take(200)); ps.setString(5, detail?.take(500))
                ps.setLong(6, System.currentTimeMillis())
                ps.executeUpdate()
            }
            Unit
        }

    fun listAudit(userId: Long, limit: Int = 50, offset: Int = 0): List<AuditRow> = withConn { conn ->
        conn.prepareStatement(
            """SELECT id,user_id,event,ip,user_agent,detail,created_at FROM audit_log
               WHERE user_id=? ORDER BY id DESC LIMIT ? OFFSET ?"""
        ).use { ps ->
            ps.setLong(1, userId); ps.setInt(2, limit.coerceIn(1, 200)); ps.setInt(3, offset.coerceAtLeast(0))
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(
                        AuditRow(
                            rs.getLong(1), rs.getLong(2).takeIf { !rs.wasNull() }, rs.getString(3),
                            rs.getString(4), rs.getString(5), rs.getString(6), rs.getLong(7),
                        )
                    )
                }
            }
        }
    }

    /** Deletes audit rows older than [retentionDays]; returns rows removed. */
    fun pruneAudit(retentionDays: Long): Int = withConn { conn ->
        val cutoff = System.currentTimeMillis() - retentionDays * 24 * 3600 * 1000
        conn.prepareStatement("DELETE FROM audit_log WHERE created_at<?").use { ps ->
            ps.setLong(1, cutoff); ps.executeUpdate()
        }
    }

    // ---- servers ----
    private fun serverRow(rs: java.sql.ResultSet) = ServerRow(
        rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4),
        rs.getString(5), rs.getLong(6), rs.getLong(7),
    )

    fun createServer(userId: Long, name: String, url: String, tokenEncrypted: String?): ServerRow = withConn { conn ->
        val now = System.currentTimeMillis()
        conn.prepareStatement(
            "INSERT INTO servers(user_id,name,url,token_encrypted,created_at,updated_at) VALUES(?,?,?,?,?,?)",
            Statement.RETURN_GENERATED_KEYS,
        ).use { ps ->
            ps.setLong(1, userId); ps.setString(2, name); ps.setString(3, url)
            ps.setString(4, tokenEncrypted); ps.setLong(5, now); ps.setLong(6, now)
            ps.executeUpdate()
            ps.generatedKeys.use { rs -> rs.next(); ServerRow(rs.getLong(1), userId, name, url, tokenEncrypted, now, now) }
        }
    }

    fun listServers(userId: Long): List<ServerRow> = withConn { conn ->
        conn.prepareStatement(
            "SELECT id,user_id,name,url,token_encrypted,created_at,updated_at FROM servers WHERE user_id=? ORDER BY id"
        ).use { ps ->
            ps.setLong(1, userId)
            ps.executeQuery().use { rs -> buildList { while (rs.next()) add(serverRow(rs)) } }
        }
    }

    private fun serverById(conn: Connection, userId: Long, id: Long): ServerRow? =
        conn.prepareStatement(
            "SELECT id,user_id,name,url,token_encrypted,created_at,updated_at FROM servers WHERE user_id=? AND id=?"
        ).use { ps ->
            ps.setLong(1, userId); ps.setLong(2, id)
            ps.executeQuery().use { rs -> if (rs.next()) serverRow(rs) else null }
        }

    fun serverById(userId: Long, id: Long): ServerRow? = withConn { conn -> serverById(conn, userId, id) }

    /** tokenEncrypted null + keepToken true leaves the stored token untouched. */
    fun updateServer(userId: Long, id: Long, name: String, url: String, tokenEncrypted: String?, keepToken: Boolean): ServerRow? =
        withConn { conn ->
            val sql = if (keepToken)
                "UPDATE servers SET name=?,url=?,updated_at=? WHERE user_id=? AND id=?"
            else
                "UPDATE servers SET name=?,url=?,token_encrypted=?,updated_at=? WHERE user_id=? AND id=?"
            val updated = conn.prepareStatement(sql).use { ps ->
                var i = 1
                ps.setString(i++, name); ps.setString(i++, url)
                if (!keepToken) ps.setString(i++, tokenEncrypted)
                ps.setLong(i++, System.currentTimeMillis()); ps.setLong(i++, userId); ps.setLong(i, id)
                ps.executeUpdate()
            }
            if (updated == 0) null else serverById(conn, userId, id)
        }

    fun deleteServer(userId: Long, id: Long): Boolean = withConn { conn ->
        conn.prepareStatement("DELETE FROM servers WHERE user_id=? AND id=?").use { ps ->
            ps.setLong(1, userId); ps.setLong(2, id); ps.executeUpdate() > 0
        }
    }
}
