package com.easydev.companion

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.sqlite.SQLiteConfig
import org.sqlite.SQLiteDataSource
import java.io.File
import java.sql.Connection
import java.sql.Statement
import java.util.UUID

data class UserRow(
    val id: Long, val email: String, val name: String?, val passwordHash: String,
    val createdAt: Long, val googleSub: String? = null, val banned: Boolean = false, val premium: Boolean = false,
)
data class ApiKeyRow(
    val id: Long, val userId: Long, val name: String, val prefix: String,
    val createdAt: Long, val lastUsedAt: Long?, val revoked: Boolean,
)
data class UsageRow(
    val id: Long, val userId: Long, val kind: String, val alias: String?, val provider: String?,
    val model: String?, val promptTokens: Long, val completionTokens: Long, val totalTokens: Long,
    val status: String, val createdAt: Long,
)
data class ProviderKeyRow(
    val id: Long, val userId: Long, val provider: String, val label: String, val baseUrl: String?,
    val keyEncrypted: String?, val masked: String, val status: String, val statusDetail: String?,
    val lastCheckedAt: Long?, val createdAt: Long, val updatedAt: Long,
    val model: String? = null, val authMethod: String = "api_key",
)
data class MediaRow(
    val id: String, val userId: Long, val filename: String, val mime: String, val kind: String,
    val size: Long, val path: String, val createdAt: Long,
)
data class ChatSessionRow(
    val id: String, val userId: Long, val title: String, val model: String?,
    val createdAt: Long, val updatedAt: Long, val shared: Boolean = false,
    val forkedFrom: String? = null, val messageCount: Int = 0,
)
data class CustomCatalogRow(
    val id: Long, val userId: Long, val kind: String, val mode: String,
    val name: String, val description: String, val detail: String,
    val enabled: Boolean, val createdAt: Long, val updatedAt: Long,
)
data class ChatMessageRow(
    val id: Long, val sessionId: String, val role: String, val content: String, val createdAt: Long,
)
data class OAuthLoginFlowRow(
    val state: String, val provider: String, val codeVerifier: String,
    val createdAt: Long, val expiresAt: Long, val userId: Long?, val exchangeHash: String?,
    val client: String = "web",
)
data class OAuthStateRow(
    val state: String, val userId: Long, val provider: String,
    val codeVerifier: String, val createdAt: Long, val expiresAt: Long,
)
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

    /** Internal: Team.kt shares this pool (its tables live in the same DB). */
    internal fun <T> withConn(block: (Connection) -> T): T = dataSource.connection.use(block)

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

            val userCols = tableColumns(conn, "users")
            if ("google_sub" !in userCols) st.execute("ALTER TABLE users ADD COLUMN google_sub TEXT")
            if ("banned" !in userCols) st.execute("ALTER TABLE users ADD COLUMN banned INTEGER NOT NULL DEFAULT 0")
            if ("premium" !in userCols) st.execute("ALTER TABLE users ADD COLUMN premium INTEGER NOT NULL DEFAULT 0")
            st.execute("CREATE UNIQUE INDEX IF NOT EXISTS idx_users_google_sub ON users(google_sub) WHERE google_sub IS NOT NULL")
            if ("github_id" !in userCols) st.execute("ALTER TABLE users ADD COLUMN github_id TEXT")
            st.execute("CREATE UNIQUE INDEX IF NOT EXISTS idx_users_github_id ON users(github_id) WHERE github_id IS NOT NULL")
            st.execute(
                """CREATE TABLE IF NOT EXISTS api_keys(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                    name TEXT NOT NULL,
                    key_hash TEXT NOT NULL UNIQUE,
                    prefix TEXT NOT NULL,
                    created_at INTEGER NOT NULL,
                    last_used_at INTEGER,
                    revoked INTEGER NOT NULL DEFAULT 0)"""
            )
            st.execute(
                """CREATE TABLE IF NOT EXISTS usage_records(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                    kind TEXT NOT NULL DEFAULT 'chat',
                    alias TEXT, provider TEXT, model TEXT,
                    prompt_tokens INTEGER NOT NULL DEFAULT 0,
                    completion_tokens INTEGER NOT NULL DEFAULT 0,
                    total_tokens INTEGER NOT NULL DEFAULT 0,
                    status TEXT NOT NULL DEFAULT 'ok',
                    created_at INTEGER NOT NULL)"""
            )
            st.execute(
                """CREATE TABLE IF NOT EXISTS provider_keys(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                    provider TEXT NOT NULL,
                    label TEXT NOT NULL DEFAULT '',
                    base_url TEXT,
                    key_encrypted TEXT,
                    masked TEXT NOT NULL DEFAULT '',
                    status TEXT NOT NULL DEFAULT 'unknown',
                    status_detail TEXT,
                    last_checked_at INTEGER,
                    created_at INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL)"""
            )
            st.execute(
                """CREATE TABLE IF NOT EXISTS oauth_states(
                    state TEXT PRIMARY KEY,
                    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                    provider TEXT NOT NULL,
                    code_verifier TEXT NOT NULL,
                    created_at INTEGER NOT NULL,
                    expires_at INTEGER NOT NULL)"""
            )
            st.execute(
                """CREATE TABLE IF NOT EXISTS media_files(
                    id TEXT PRIMARY KEY,
                    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                    filename TEXT NOT NULL, mime TEXT NOT NULL, kind TEXT NOT NULL,
                    size INTEGER NOT NULL, path TEXT NOT NULL, created_at INTEGER NOT NULL)"""
            )
            st.execute("CREATE INDEX IF NOT EXISTS idx_api_keys_user ON api_keys(user_id)")
            st.execute("CREATE INDEX IF NOT EXISTS idx_usage_user_time ON usage_records(user_id, created_at DESC)")
            st.execute("CREATE INDEX IF NOT EXISTS idx_provider_keys_user ON provider_keys(user_id)")
            st.execute("CREATE INDEX IF NOT EXISTS idx_media_user_time ON media_files(user_id, created_at DESC)")
            st.execute("CREATE INDEX IF NOT EXISTS idx_refresh_tokens_user ON refresh_tokens(user_id)")
            st.execute("CREATE INDEX IF NOT EXISTS idx_refresh_tokens_family ON refresh_tokens(family_id)")
            st.execute("CREATE INDEX IF NOT EXISTS idx_servers_user ON servers(user_id)")
            st.execute("CREATE INDEX IF NOT EXISTS idx_audit_user_time ON audit_log(user_id, created_at DESC)")
            val providerCols = tableColumns(conn, "provider_keys")
            if ("model" !in providerCols) st.execute("ALTER TABLE provider_keys ADD COLUMN model TEXT")
            if ("auth_method" !in providerCols)
                st.execute("ALTER TABLE provider_keys ADD COLUMN auth_method TEXT NOT NULL DEFAULT 'api_key'")
            // Companion-side chat sessions (share/export/fork/undo), user
            // settings (organized JSON sections) and unauthenticated OAuth
            // login flows (state -> one-time exchange code, hashed at rest).
            st.execute(
                """CREATE TABLE IF NOT EXISTS chat_sessions(
                    id TEXT PRIMARY KEY,
                    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                    title TEXT NOT NULL DEFAULT '',
                    model TEXT,
                    share_hash TEXT,
                    forked_from TEXT,
                    created_at INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL)"""
            )
            st.execute(
                """CREATE TABLE IF NOT EXISTS chat_messages(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    session_id TEXT NOT NULL REFERENCES chat_sessions(id) ON DELETE CASCADE,
                    role TEXT NOT NULL,
                    content TEXT NOT NULL,
                    created_at INTEGER NOT NULL)"""
            )
            st.execute(
                """CREATE TABLE IF NOT EXISTS user_settings(
                    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                    section TEXT NOT NULL,
                    json TEXT NOT NULL,
                    updated_at INTEGER NOT NULL,
                    PRIMARY KEY(user_id, section))"""
            )
            st.execute(
                """CREATE TABLE IF NOT EXISTS oauth_login_flows(
                    state TEXT PRIMARY KEY,
                    provider TEXT NOT NULL,
                    code_verifier TEXT NOT NULL,
                    created_at INTEGER NOT NULL,
                    expires_at INTEGER NOT NULL,
                    user_id INTEGER REFERENCES users(id) ON DELETE CASCADE,
                    exchange_hash TEXT)"""
            )
            st.execute("CREATE INDEX IF NOT EXISTS idx_chat_sessions_user ON chat_sessions(user_id, updated_at DESC)")
            st.execute("CREATE INDEX IF NOT EXISTS idx_chat_messages_session ON chat_messages(session_id, id)")
            st.execute("CREATE UNIQUE INDEX IF NOT EXISTS idx_chat_sessions_share ON chat_sessions(share_hash) WHERE share_hash IS NOT NULL")
            st.execute("CREATE INDEX IF NOT EXISTS idx_oauth_login_exchange ON oauth_login_flows(exchange_hash)")
            if ("client" !in tableColumns(conn, "oauth_login_flows")) {
                st.execute("ALTER TABLE oauth_login_flows ADD COLUMN client TEXT NOT NULL DEFAULT 'web'")
            }
            st.execute(
                """CREATE TABLE IF NOT EXISTS user_catalog_items(
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                    kind TEXT NOT NULL, mode TEXT NOT NULL DEFAULT 'both',
                    name TEXT NOT NULL, description TEXT NOT NULL DEFAULT '',
                    detail TEXT NOT NULL DEFAULT '',
                    enabled INTEGER NOT NULL DEFAULT 1,
                    created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)"""
            )
            st.execute("CREATE INDEX IF NOT EXISTS idx_user_catalog ON user_catalog_items(user_id, kind, id)")
            // Ownership of coding sessions on the SHARED hosted easydev
            // server: upstream sessions are global, so the proxy records
            // who created each one and only ever shows/lets through the
            // owner's. Without this a brand-new account saw every other
            // account's coding sessions.
            st.execute(
                """CREATE TABLE IF NOT EXISTS coding_session_owners(
                    upstream_url TEXT NOT NULL,
                    session_id TEXT NOT NULL,
                    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                    created_at INTEGER NOT NULL,
                    PRIMARY KEY(upstream_url, session_id))"""
            )
            st.execute("CREATE INDEX IF NOT EXISTS idx_coding_owners_user ON coding_session_owners(upstream_url, user_id)")
            // Team (bots/channels/triggers/approvals/engines/apps): schema
            // lives in Team.kt so this file stays the core store.
            teamMigrate(conn)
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
        conn.prepareStatement("SELECT id,email,name,password_hash,created_at,google_sub,banned,premium FROM users WHERE email=?").use { ps ->
            ps.setString(1, email)
            ps.executeQuery().use { rs ->
                if (rs.next()) userRow(rs) else null
            }
        }
    }

    fun userById(id: Long): UserRow? = withConn { conn ->
        conn.prepareStatement("SELECT id,email,name,password_hash,created_at,google_sub,banned,premium FROM users WHERE id=?").use { ps ->
            ps.setLong(1, id)
            ps.executeQuery().use { rs ->
                if (rs.next()) userRow(rs) else null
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

    private fun userRow(rs: java.sql.ResultSet) = UserRow(
        rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(5),
        rs.getString(6), rs.getInt(7) != 0, rs.getInt(8) != 0,
    )

    fun userByGoogleSub(sub: String): UserRow? = withConn { conn ->
        conn.prepareStatement(
            "SELECT id,email,name,password_hash,created_at,google_sub,banned,premium FROM users WHERE google_sub=?"
        ).use { ps ->
            ps.setString(1, sub)
            ps.executeQuery().use { rs -> if (rs.next()) userRow(rs) else null }
        }
    }

    fun linkGoogleSub(userId: Long, sub: String, name: String?) = withConn { conn ->
        conn.prepareStatement(
            "UPDATE users SET google_sub=?, name=COALESCE(name, ?) WHERE id=?"
        ).use { ps ->
            ps.setString(1, sub); ps.setString(2, name); ps.setLong(3, userId); ps.executeUpdate()
        }
        Unit
    }

    fun userByGithubId(githubId: String): UserRow? = withConn { conn ->
        conn.prepareStatement(
            "SELECT id,email,name,password_hash,created_at,google_sub,banned,premium FROM users WHERE github_id=?"
        ).use { ps ->
            ps.setString(1, githubId)
            ps.executeQuery().use { rs -> if (rs.next()) userRow(rs) else null }
        }
    }

    fun linkGithubId(userId: Long, githubId: String, name: String?) = withConn { conn ->
        conn.prepareStatement(
            "UPDATE users SET github_id=?, name=COALESCE(name, ?) WHERE id=?"
        ).use { ps ->
            ps.setString(1, githubId); ps.setString(2, name); ps.setLong(3, userId); ps.executeUpdate()
        }
        Unit
    }

    fun setBanned(userId: Long, banned: Boolean): Boolean = withConn { conn ->
        conn.prepareStatement("UPDATE users SET banned=? WHERE id=?").use { ps ->
            ps.setInt(1, if (banned) 1 else 0); ps.setLong(2, userId); ps.executeUpdate() > 0
        }
    }

    fun setPremium(userId: Long, premium: Boolean): Boolean = withConn { conn ->
        conn.prepareStatement("UPDATE users SET premium=? WHERE id=?").use { ps ->
            ps.setInt(1, if (premium) 1 else 0); ps.setLong(2, userId); ps.executeUpdate() > 0
        }
    }

    /** userId -> (requests, totalTokens) since [sinceMs], for the admin panel. */
    fun usageByUserSince(sinceMs: Long): Map<Long, Pair<Long, Long>> = withConn { conn ->
        conn.prepareStatement(
            """SELECT user_id, COUNT(*), COALESCE(SUM(total_tokens),0) FROM usage_records
               WHERE created_at>=? AND status='ok' GROUP BY user_id"""
        ).use { ps ->
            ps.setLong(1, sinceMs)
            ps.executeQuery().use { rs ->
                buildMap { while (rs.next()) put(rs.getLong(1), rs.getLong(2) to rs.getLong(3)) }
            }
        }
    }

    fun deleteUser(userId: Long): Boolean = withConn { conn ->
        // audit_log.user_id has ON DELETE CASCADE too; media file paths are
        // collected by the caller before this runs.
        conn.prepareStatement("DELETE FROM users WHERE id=?").use { ps ->
            ps.setLong(1, userId); ps.executeUpdate() > 0
        }
    }

    fun listUsers(limit: Int = 200): List<UserRow> = withConn { conn ->
        conn.prepareStatement(
            "SELECT id,email,name,password_hash,created_at,google_sub,banned,premium FROM users ORDER BY id LIMIT ?"
        ).use { ps ->
            ps.setInt(1, limit.coerceIn(1, 1000))
            ps.executeQuery().use { rs -> buildList { while (rs.next()) add(userRow(rs)) } }
        }
    }

    fun countUsers(): Long = withConn { conn ->
        conn.createStatement().use { st ->
            st.executeQuery("SELECT COUNT(*) FROM users").use { rs -> rs.next(); rs.getLong(1) }
        }
    }

    // ---- personal API keys (hashed at rest, shown once) ----
    fun createApiKey(userId: Long, name: String, keyHash: String, prefix: String): ApiKeyRow = withConn { conn ->
        val now = System.currentTimeMillis()
        conn.prepareStatement(
            "INSERT INTO api_keys(user_id,name,key_hash,prefix,created_at) VALUES(?,?,?,?,?)",
            Statement.RETURN_GENERATED_KEYS,
        ).use { ps ->
            ps.setLong(1, userId); ps.setString(2, name); ps.setString(3, keyHash)
            ps.setString(4, prefix); ps.setLong(5, now); ps.executeUpdate()
            ps.generatedKeys.use { rs -> rs.next(); ApiKeyRow(rs.getLong(1), userId, name, prefix, now, null, false) }
        }
    }

    fun listApiKeys(userId: Long): List<ApiKeyRow> = withConn { conn ->
        conn.prepareStatement(
            "SELECT id,user_id,name,prefix,created_at,last_used_at,revoked FROM api_keys WHERE user_id=? ORDER BY id DESC"
        ).use { ps ->
            ps.setLong(1, userId)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(ApiKeyRow(
                        rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getLong(5),
                        rs.getLong(6).takeIf { !rs.wasNull() }, rs.getInt(7) != 0,
                    ))
                }
            }
        }
    }

    fun revokeApiKey(userId: Long, id: Long): Boolean = withConn { conn ->
        conn.prepareStatement("UPDATE api_keys SET revoked=1 WHERE user_id=? AND id=? AND revoked=0").use { ps ->
            ps.setLong(1, userId); ps.setLong(2, id); ps.executeUpdate() > 0
        }
    }

    /** Resolves a live API key hash to its user id and stamps last_used_at. */
    fun apiKeyUser(keyHash: String): Long? = withConn { conn ->
        val found = conn.prepareStatement(
            "SELECT id,user_id FROM api_keys WHERE key_hash=? AND revoked=0"
        ).use { ps ->
            ps.setString(1, keyHash)
            ps.executeQuery().use { rs -> if (rs.next()) rs.getLong(1) to rs.getLong(2) else null }
        } ?: return@withConn null
        conn.prepareStatement("UPDATE api_keys SET last_used_at=? WHERE id=?").use { ps ->
            ps.setLong(1, System.currentTimeMillis()); ps.setLong(2, found.first); ps.executeUpdate()
        }
        found.second
    }

    // ---- Zen usage ----
    fun recordUsage(
        userId: Long, kind: String, alias: String?, provider: String?, model: String?,
        promptTokens: Long, completionTokens: Long, status: String = "ok",
    ) = withConn { conn ->
        conn.prepareStatement(
            """INSERT INTO usage_records(user_id,kind,alias,provider,model,prompt_tokens,completion_tokens,total_tokens,status,created_at)
               VALUES(?,?,?,?,?,?,?,?,?,?)"""
        ).use { ps ->
            ps.setLong(1, userId); ps.setString(2, kind); ps.setString(3, alias)
            ps.setString(4, provider); ps.setString(5, model)
            ps.setLong(6, promptTokens); ps.setLong(7, completionTokens)
            ps.setLong(8, promptTokens + completionTokens); ps.setString(9, status)
            ps.setLong(10, System.currentTimeMillis()); ps.executeUpdate()
        }
        Unit
    }

    fun usageSince(userId: Long, sinceMs: Long): Triple<Long, Long, Long> = withConn { conn ->
        conn.prepareStatement(
            """SELECT COUNT(*), COALESCE(SUM(prompt_tokens),0), COALESCE(SUM(completion_tokens),0)
               FROM usage_records WHERE user_id=? AND created_at>=? AND status='ok'"""
        ).use { ps ->
            ps.setLong(1, userId); ps.setLong(2, sinceMs)
            ps.executeQuery().use { rs -> rs.next(); Triple(rs.getLong(1), rs.getLong(2), rs.getLong(3)) }
        }
    }

    fun totalUsageSince(sinceMs: Long): Triple<Long, Long, Long> = withConn { conn ->
        conn.prepareStatement(
            """SELECT COUNT(*), COALESCE(SUM(prompt_tokens),0), COALESCE(SUM(completion_tokens),0)
               FROM usage_records WHERE created_at>=? AND status='ok'"""
        ).use { ps ->
            ps.setLong(1, sinceMs)
            ps.executeQuery().use { rs -> rs.next(); Triple(rs.getLong(1), rs.getLong(2), rs.getLong(3)) }
        }
    }

    fun recentUsage(userId: Long, limit: Int = 50): List<UsageRow> = withConn { conn ->
        conn.prepareStatement(
            """SELECT id,user_id,kind,alias,provider,model,prompt_tokens,completion_tokens,total_tokens,status,created_at
               FROM usage_records WHERE user_id=? ORDER BY id DESC LIMIT ?"""
        ).use { ps ->
            ps.setLong(1, userId); ps.setInt(2, limit.coerceIn(1, 200))
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(UsageRow(
                        rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5),
                        rs.getString(6), rs.getLong(7), rs.getLong(8), rs.getLong(9), rs.getString(10), rs.getLong(11),
                    ))
                }
            }
        }
    }

    // ---- Connect AI provider keys (AES-GCM encrypted) ----
    private fun providerKeyRow(rs: java.sql.ResultSet) = ProviderKeyRow(
        rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4) ?: "", rs.getString(5),
        rs.getString(6), rs.getString(7) ?: "", rs.getString(8) ?: "unknown", rs.getString(9),
        rs.getLong(10).takeIf { !rs.wasNull() }, rs.getLong(11), rs.getLong(12),
        rs.getString(13), rs.getString(14) ?: "api_key",
    )

    private val providerKeyCols =
        "id,user_id,provider,label,base_url,key_encrypted,masked,status,status_detail,last_checked_at,created_at,updated_at,model,auth_method"

    fun createProviderKey(
        userId: Long, provider: String, label: String, baseUrl: String?,
        keyEncrypted: String?, masked: String, status: String, statusDetail: String?,
        model: String? = null, authMethod: String = "api_key",
    ): ProviderKeyRow = withConn { conn ->
        val now = System.currentTimeMillis()
        conn.prepareStatement(
            """INSERT INTO provider_keys(user_id,provider,label,base_url,key_encrypted,masked,status,status_detail,last_checked_at,created_at,updated_at,model,auth_method)
               VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)""",
            Statement.RETURN_GENERATED_KEYS,
        ).use { ps ->
            ps.setLong(1, userId); ps.setString(2, provider); ps.setString(3, label)
            ps.setString(4, baseUrl); ps.setString(5, keyEncrypted); ps.setString(6, masked)
            ps.setString(7, status); ps.setString(8, statusDetail); ps.setLong(9, now)
            ps.setLong(10, now); ps.setLong(11, now); ps.setString(12, model)
            ps.setString(13, authMethod); ps.executeUpdate()
            ps.generatedKeys.use { rs ->
                rs.next()
                ProviderKeyRow(rs.getLong(1), userId, provider, label, baseUrl, keyEncrypted, masked, status, statusDetail, now, now, now, model, authMethod)
            }
        }
    }

    fun listProviderKeys(userId: Long): List<ProviderKeyRow> = withConn { conn ->
        conn.prepareStatement("SELECT $providerKeyCols FROM provider_keys WHERE user_id=? ORDER BY id").use { ps ->
            ps.setLong(1, userId)
            ps.executeQuery().use { rs -> buildList { while (rs.next()) add(providerKeyRow(rs)) } }
        }
    }

    fun providerKeyById(userId: Long, id: Long): ProviderKeyRow? = withConn { conn ->
        conn.prepareStatement("SELECT $providerKeyCols FROM provider_keys WHERE user_id=? AND id=?").use { ps ->
            ps.setLong(1, userId); ps.setLong(2, id)
            ps.executeQuery().use { rs -> if (rs.next()) providerKeyRow(rs) else null }
        }
    }

    fun updateProviderKey(
        userId: Long, id: Long, label: String, baseUrl: String?,
        keyEncrypted: String?, masked: String?, status: String, statusDetail: String?,
        model: String? = null,
    ): ProviderKeyRow? = withConn { conn ->
        val now = System.currentTimeMillis()
        val sql = if (keyEncrypted != null)
            "UPDATE provider_keys SET label=?,base_url=?,key_encrypted=?,masked=?,status=?,status_detail=?,last_checked_at=?,updated_at=?,model=? WHERE user_id=? AND id=?"
        else
            "UPDATE provider_keys SET label=?,base_url=?,status=?,status_detail=?,last_checked_at=?,updated_at=?,model=? WHERE user_id=? AND id=?"
        val updated = conn.prepareStatement(sql).use { ps ->
            var i = 1
            ps.setString(i++, label); ps.setString(i++, baseUrl)
            if (keyEncrypted != null) { ps.setString(i++, keyEncrypted); ps.setString(i++, masked ?: "") }
            ps.setString(i++, status); ps.setString(i++, statusDetail)
            ps.setLong(i++, now); ps.setLong(i++, now); ps.setString(i++, model)
            ps.setLong(i++, userId); ps.setLong(i, id)
            ps.executeUpdate()
        }
        if (updated == 0) null else conn.prepareStatement(
            "SELECT $providerKeyCols FROM provider_keys WHERE user_id=? AND id=?"
        ).use { ps ->
            ps.setLong(1, userId); ps.setLong(2, id)
            ps.executeQuery().use { rs -> if (rs.next()) providerKeyRow(rs) else null }
        }
    }

    fun setProviderKeyStatus(userId: Long, id: Long, status: String, detail: String?) = withConn { conn ->
        conn.prepareStatement(
            "UPDATE provider_keys SET status=?,status_detail=?,last_checked_at=?,updated_at=? WHERE user_id=? AND id=?"
        ).use { ps ->
            val now = System.currentTimeMillis()
            ps.setString(1, status); ps.setString(2, detail); ps.setLong(3, now)
            ps.setLong(4, now); ps.setLong(5, userId); ps.setLong(6, id); ps.executeUpdate()
        }
        Unit
    }

    fun deleteProviderKey(userId: Long, id: Long): Boolean = withConn { conn ->
        conn.prepareStatement("DELETE FROM provider_keys WHERE user_id=? AND id=?").use { ps ->
            ps.setLong(1, userId); ps.setLong(2, id); ps.executeUpdate() > 0
        }
    }

    // ---- OAuth PKCE states ----
    fun saveOAuthState(state: String, userId: Long, provider: String, verifier: String, ttlMs: Long) = withConn { conn ->
        val now = System.currentTimeMillis()
        conn.prepareStatement(
            "INSERT INTO oauth_states(state,user_id,provider,code_verifier,created_at,expires_at) VALUES(?,?,?,?,?,?)"
        ).use { ps ->
            ps.setString(1, state); ps.setLong(2, userId); ps.setString(3, provider)
            ps.setString(4, verifier); ps.setLong(5, now); ps.setLong(6, now + ttlMs); ps.executeUpdate()
        }
        Unit
    }

    /** Consumes (deletes) a state; returns it only if present and unexpired. */
    fun consumeOAuthState(state: String): OAuthStateRow? = withConn { conn ->
        val row = conn.prepareStatement(
            "SELECT state,user_id,provider,code_verifier,created_at,expires_at FROM oauth_states WHERE state=?"
        ).use { ps ->
            ps.setString(1, state)
            ps.executeQuery().use { rs ->
                if (rs.next()) OAuthStateRow(rs.getString(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getLong(5), rs.getLong(6)) else null
            }
        }
        if (row != null) conn.prepareStatement("DELETE FROM oauth_states WHERE state=?").use { ps ->
            ps.setString(1, state); ps.executeUpdate()
        }
        if (row == null || row.expiresAt < System.currentTimeMillis()) null else row
    }

    // ---- media ----
    fun saveMedia(id: String, userId: Long, filename: String, mime: String, kind: String, size: Long, path: String) =
        withConn { conn ->
            conn.prepareStatement(
                "INSERT INTO media_files(id,user_id,filename,mime,kind,size,path,created_at) VALUES(?,?,?,?,?,?,?,?)"
            ).use { ps ->
                ps.setString(1, id); ps.setLong(2, userId); ps.setString(3, filename)
                ps.setString(4, mime); ps.setString(5, kind); ps.setLong(6, size)
                ps.setString(7, path); ps.setLong(8, System.currentTimeMillis()); ps.executeUpdate()
            }
            Unit
        }

    fun mediaPathsForUser(userId: Long): List<String> = withConn { conn ->
        conn.prepareStatement("SELECT path FROM media_files WHERE user_id=?").use { ps ->
            ps.setLong(1, userId)
            ps.executeQuery().use { rs -> buildList { while (rs.next()) add(rs.getString(1)) } }
        }
    }

    /** Deletes media rows older than [cutoffMs]; returns their file paths. */
    fun pruneMedia(cutoffMs: Long): List<String> = withConn { conn ->
        val paths = conn.prepareStatement("SELECT path FROM media_files WHERE created_at<?").use { ps ->
            ps.setLong(1, cutoffMs)
            ps.executeQuery().use { rs -> buildList { while (rs.next()) add(rs.getString(1)) } }
        }
        if (paths.isNotEmpty()) conn.prepareStatement("DELETE FROM media_files WHERE created_at<?").use { ps ->
            ps.setLong(1, cutoffMs); ps.executeUpdate()
        }
        paths
    }

    // ---- media rows (list/get/delete for the media library endpoints) ----
    private fun mediaRow(rs: java.sql.ResultSet) = MediaRow(
        rs.getString(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5),
        rs.getLong(6), rs.getString(7), rs.getLong(8),
    )

    fun mediaById(userId: Long, id: String): MediaRow? = withConn { conn ->
        conn.prepareStatement(
            "SELECT id,user_id,filename,mime,kind,size,path,created_at FROM media_files WHERE user_id=? AND id=?"
        ).use { ps ->
            ps.setLong(1, userId); ps.setString(2, id)
            ps.executeQuery().use { rs -> if (rs.next()) mediaRow(rs) else null }
        }
    }

    fun listMedia(userId: Long, limit: Int = 50): List<MediaRow> = withConn { conn ->
        conn.prepareStatement(
            "SELECT id,user_id,filename,mime,kind,size,path,created_at FROM media_files WHERE user_id=? ORDER BY created_at DESC LIMIT ?"
        ).use { ps ->
            ps.setLong(1, userId); ps.setInt(2, limit.coerceIn(1, 200))
            ps.executeQuery().use { rs -> buildList { while (rs.next()) add(mediaRow(rs)) } }
        }
    }

    /** Deletes the row; returns its file path (caller removes the file), or null. */
    fun deleteMedia(userId: Long, id: String): String? = withConn { conn ->
        val path = conn.prepareStatement("SELECT path FROM media_files WHERE user_id=? AND id=?").use { ps ->
            ps.setLong(1, userId); ps.setString(2, id)
            ps.executeQuery().use { rs -> if (rs.next()) rs.getString(1) else null }
        } ?: return@withConn null
        conn.prepareStatement("DELETE FROM media_files WHERE user_id=? AND id=?").use { ps ->
            ps.setLong(1, userId); ps.setString(2, id); ps.executeUpdate()
        }
        path
    }

    // ---- coding-session ownership (shared hosted server isolation) ----
    fun codingSessionOwner(upstreamUrl: String, sessionId: String): Long? = withConn { conn ->
        conn.prepareStatement(
            "SELECT user_id FROM coding_session_owners WHERE upstream_url=? AND session_id=?"
        ).use { ps ->
            ps.setString(1, upstreamUrl); ps.setString(2, sessionId)
            ps.executeQuery().use { rs -> if (rs.next()) rs.getLong(1) else null }
        }
    }

    fun recordCodingSessionOwner(upstreamUrl: String, sessionId: String, userId: Long) {
        withConn { conn ->
            conn.prepareStatement(
                "INSERT OR IGNORE INTO coding_session_owners(upstream_url,session_id,user_id,created_at) VALUES(?,?,?,?)"
            ).use { ps ->
                ps.setString(1, upstreamUrl); ps.setString(2, sessionId)
                ps.setLong(3, userId); ps.setLong(4, System.currentTimeMillis())
                ps.executeUpdate()
            }
        }
    }

    fun ownedCodingSessionIds(upstreamUrl: String, userId: Long): Set<String> = withConn { conn ->
        conn.prepareStatement(
            "SELECT session_id FROM coding_session_owners WHERE upstream_url=? AND user_id=?"
        ).use { ps ->
            ps.setString(1, upstreamUrl); ps.setLong(2, userId)
            ps.executeQuery().use { rs -> buildSet { while (rs.next()) add(rs.getString(1)) } }
        }
    }

    fun deleteCodingSessionOwner(upstreamUrl: String, sessionId: String, userId: Long) {
        withConn { conn ->
            conn.prepareStatement(
                "DELETE FROM coding_session_owners WHERE upstream_url=? AND session_id=? AND user_id=?"
            ).use { ps ->
                ps.setString(1, upstreamUrl); ps.setString(2, sessionId); ps.setLong(3, userId)
                ps.executeUpdate()
            }
        }
    }

    // ---- companion chat sessions (share/export/fork/undo) ----
    private fun chatSessionRow(rs: java.sql.ResultSet) = ChatSessionRow(
        rs.getString(1), rs.getLong(2), rs.getString(3) ?: "", rs.getString(4),
        rs.getLong(5), rs.getLong(6), rs.getString(7) != null, rs.getString(8), rs.getInt(9),
    )

    private val chatSessionCols =
        "s.id,s.user_id,s.title,s.model,s.created_at,s.updated_at,s.share_hash,s.forked_from," +
            "(SELECT COUNT(*) FROM chat_messages m WHERE m.session_id=s.id)"

    fun createChatSession(
        userId: Long, title: String, model: String?, forkedFrom: String? = null,
    ): ChatSessionRow = withConn { conn ->
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        conn.prepareStatement(
            "INSERT INTO chat_sessions(id,user_id,title,model,forked_from,created_at,updated_at) VALUES(?,?,?,?,?,?,?)"
        ).use { ps ->
            ps.setString(1, id); ps.setLong(2, userId); ps.setString(3, title)
            ps.setString(4, model); ps.setString(5, forkedFrom)
            ps.setLong(6, now); ps.setLong(7, now); ps.executeUpdate()
        }
        ChatSessionRow(id, userId, title, model, now, now, false, forkedFrom, 0)
    }

    fun listChatSessions(userId: Long, limit: Int = 100): List<ChatSessionRow> = withConn { conn ->
        conn.prepareStatement(
            "SELECT $chatSessionCols FROM chat_sessions s WHERE s.user_id=? ORDER BY s.updated_at DESC LIMIT ?"
        ).use { ps ->
            ps.setLong(1, userId); ps.setInt(2, limit.coerceIn(1, 500))
            ps.executeQuery().use { rs -> buildList { while (rs.next()) add(chatSessionRow(rs)) } }
        }
    }

    fun chatSessionById(userId: Long, id: String): ChatSessionRow? = withConn { conn ->
        conn.prepareStatement(
            "SELECT $chatSessionCols FROM chat_sessions s WHERE s.user_id=? AND s.id=?"
        ).use { ps ->
            ps.setLong(1, userId); ps.setString(2, id)
            ps.executeQuery().use { rs -> if (rs.next()) chatSessionRow(rs) else null }
        }
    }

    fun chatSessionByShareHash(shareHash: String): ChatSessionRow? = withConn { conn ->
        conn.prepareStatement(
            "SELECT $chatSessionCols FROM chat_sessions s WHERE s.share_hash=?"
        ).use { ps ->
            ps.setString(1, shareHash)
            ps.executeQuery().use { rs -> if (rs.next()) chatSessionRow(rs) else null }
        }
    }

    fun updateChatSession(userId: Long, id: String, title: String?, model: String?): ChatSessionRow? =
        withConn { conn ->
            val updated = conn.prepareStatement(
                """UPDATE chat_sessions SET title=COALESCE(?,title), model=COALESCE(?,model), updated_at=?
                   WHERE user_id=? AND id=?"""
            ).use { ps ->
                ps.setString(1, title); ps.setString(2, model)
                ps.setLong(3, System.currentTimeMillis()); ps.setLong(4, userId); ps.setString(5, id)
                ps.executeUpdate()
            }
            if (updated == 0) null else conn.prepareStatement(
                "SELECT $chatSessionCols FROM chat_sessions s WHERE s.user_id=? AND s.id=?"
            ).use { ps ->
                ps.setLong(1, userId); ps.setString(2, id)
                ps.executeQuery().use { rs -> if (rs.next()) chatSessionRow(rs) else null }
            }
        }

    fun deleteChatSession(userId: Long, id: String): Boolean = withConn { conn ->
        conn.prepareStatement("DELETE FROM chat_sessions WHERE user_id=? AND id=?").use { ps ->
            ps.setLong(1, userId); ps.setString(2, id); ps.executeUpdate() > 0
        }
    }

    fun setChatShareHash(userId: Long, id: String, shareHash: String?): Boolean = withConn { conn ->
        conn.prepareStatement(
            "UPDATE chat_sessions SET share_hash=?, updated_at=? WHERE user_id=? AND id=?"
        ).use { ps ->
            ps.setString(1, shareHash); ps.setLong(2, System.currentTimeMillis())
            ps.setLong(3, userId); ps.setString(4, id); ps.executeUpdate() > 0
        }
    }

    fun listChatMessages(sessionId: String, limit: Int = 1000): List<ChatMessageRow> = withConn { conn ->
        conn.prepareStatement(
            "SELECT id,session_id,role,content,created_at FROM chat_messages WHERE session_id=? ORDER BY id LIMIT ?"
        ).use { ps ->
            ps.setString(1, sessionId); ps.setInt(2, limit.coerceIn(1, 5000))
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(ChatMessageRow(
                        rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(5),
                    ))
                }
            }
        }
    }

    fun appendChatMessage(sessionId: String, role: String, content: String): ChatMessageRow =
        withConn { conn ->
            val now = System.currentTimeMillis()
            val id = conn.prepareStatement(
                "INSERT INTO chat_messages(session_id,role,content,created_at) VALUES(?,?,?,?)",
                Statement.RETURN_GENERATED_KEYS,
            ).use { ps ->
                ps.setString(1, sessionId); ps.setString(2, role); ps.setString(3, content)
                ps.setLong(4, now); ps.executeUpdate()
                ps.generatedKeys.use { rs -> rs.next(); rs.getLong(1) }
            }
            conn.prepareStatement("UPDATE chat_sessions SET updated_at=? WHERE id=?").use { ps ->
                ps.setLong(1, now); ps.setString(2, sessionId); ps.executeUpdate()
            }
            ChatMessageRow(id, sessionId, role, content, now)
        }

    /** Removes the newest [count] messages; returns how many were removed. */
    fun deleteLastChatMessages(sessionId: String, count: Int): Int = withConn { conn ->
        val ids = conn.prepareStatement(
            "SELECT id FROM chat_messages WHERE session_id=? ORDER BY id DESC LIMIT ?"
        ).use { ps ->
            ps.setString(1, sessionId); ps.setInt(2, count.coerceIn(1, 500))
            ps.executeQuery().use { rs -> buildList { while (rs.next()) add(rs.getLong(1)) } }
        }
        if (ids.isEmpty()) return@withConn 0
        val placeholders = ids.joinToString(",") { "?" }
        val removed = conn.prepareStatement(
            "DELETE FROM chat_messages WHERE session_id=? AND id IN ($placeholders)"
        ).use { ps ->
            ps.setString(1, sessionId)
            ids.forEachIndexed { index, mid -> ps.setLong(index + 2, mid) }
            ps.executeUpdate()
        }
        conn.prepareStatement("UPDATE chat_sessions SET updated_at=? WHERE id=?").use { ps ->
            ps.setLong(1, System.currentTimeMillis()); ps.setString(2, sessionId); ps.executeUpdate()
        }
        removed
    }

    // ---- organized user settings (one JSON object per section) ----
    fun userSettings(userId: Long): Map<String, String> = withConn { conn ->
        conn.prepareStatement("SELECT section,json FROM user_settings WHERE user_id=?").use { ps ->
            ps.setLong(1, userId)
            ps.executeQuery().use { rs ->
                buildMap { while (rs.next()) put(rs.getString(1), rs.getString(2)) }
            }
        }
    }

    fun saveUserSetting(userId: Long, section: String, json: String) = withConn { conn ->
        conn.prepareStatement(
            """INSERT INTO user_settings(user_id,section,json,updated_at) VALUES(?,?,?,?)
               ON CONFLICT(user_id,section) DO UPDATE SET json=excluded.json, updated_at=excluded.updated_at"""
        ).use { ps ->
            ps.setLong(1, userId); ps.setString(2, section); ps.setString(3, json)
            ps.setLong(4, System.currentTimeMillis()); ps.executeUpdate()
        }
        Unit
    }

    // ---- custom skills / MCP servers (per user, both app modes) ----
    fun customCatalog(userId: Long, kind: String): List<CustomCatalogRow> = withConn { conn ->
        conn.prepareStatement(
            "SELECT id,user_id,kind,mode,name,description,detail,enabled,created_at,updated_at FROM user_catalog_items WHERE user_id=? AND kind=? ORDER BY id"
        ).use { ps ->
            ps.setLong(1, userId); ps.setString(2, kind)
            ps.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) add(CustomCatalogRow(
                        rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getString(7),
                        rs.getInt(8) != 0, rs.getLong(9), rs.getLong(10),
                    ))
                }
            }
        }
    }

    fun addCustomCatalog(
        userId: Long, kind: String, mode: String, name: String,
        description: String, detail: String,
    ): CustomCatalogRow = withConn { conn ->
        val now = System.currentTimeMillis()
        val id = conn.prepareStatement(
            "INSERT INTO user_catalog_items(user_id,kind,mode,name,description,detail,enabled,created_at,updated_at) VALUES(?,?,?,?,?,?,1,?,?)",
            Statement.RETURN_GENERATED_KEYS,
        ).use { ps ->
            ps.setLong(1, userId); ps.setString(2, kind); ps.setString(3, mode)
            ps.setString(4, name); ps.setString(5, description); ps.setString(6, detail)
            ps.setLong(7, now); ps.setLong(8, now); ps.executeUpdate()
            ps.generatedKeys.use { rs -> if (rs.next()) rs.getLong(1) else 0L }
        }
        CustomCatalogRow(id, userId, kind, mode, name, description, detail, true, now, now)
    }

    fun setCustomCatalogEnabled(userId: Long, kind: String, id: Long, enabled: Boolean): Boolean =
        withConn { conn ->
            conn.prepareStatement(
                "UPDATE user_catalog_items SET enabled=?, updated_at=? WHERE user_id=? AND kind=? AND id=?"
            ).use { ps ->
                ps.setInt(1, if (enabled) 1 else 0); ps.setLong(2, System.currentTimeMillis())
                ps.setLong(3, userId); ps.setString(4, kind); ps.setLong(5, id)
                ps.executeUpdate() > 0
            }
        }

    fun deleteCustomCatalog(userId: Long, kind: String, id: Long): Boolean = withConn { conn ->
        conn.prepareStatement(
            "DELETE FROM user_catalog_items WHERE user_id=? AND kind=? AND id=?"
        ).use { ps ->
            ps.setLong(1, userId); ps.setString(2, kind); ps.setLong(3, id)
            ps.executeUpdate() > 0
        }
    }

    // ---- unauthenticated OAuth login flows (Google/GitHub sign-in) ----
    fun saveOAuthLoginFlow(state: String, provider: String, verifier: String, ttlMs: Long, client: String = "web") =
        withConn { conn ->
            val now = System.currentTimeMillis()
            conn.prepareStatement(
                "INSERT INTO oauth_login_flows(state,provider,code_verifier,created_at,expires_at,client) VALUES(?,?,?,?,?,?)"
            ).use { ps ->
                ps.setString(1, state); ps.setString(2, provider); ps.setString(3, verifier)
                ps.setLong(4, now); ps.setLong(5, now + ttlMs); ps.setString(6, client); ps.executeUpdate()
            }
            Unit
        }

    /** Consumes a login state (single use, unexpired only). */
    fun consumeOAuthLoginFlow(state: String): OAuthLoginFlowRow? = withConn { conn ->
        val row = conn.prepareStatement(
            "SELECT state,provider,code_verifier,created_at,expires_at,user_id,exchange_hash,client FROM oauth_login_flows WHERE state=?"
        ).use { ps ->
            ps.setString(1, state)
            ps.executeQuery().use { rs ->
                if (rs.next()) OAuthLoginFlowRow(
                    rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getLong(5),
                    rs.getLong(6).takeIf { !rs.wasNull() }, rs.getString(7), rs.getString(8) ?: "web",
                ) else null
            }
        }
        if (row != null) conn.prepareStatement("DELETE FROM oauth_login_flows WHERE state=?").use { ps ->
            ps.setString(1, state); ps.executeUpdate()
        }
        if (row == null || row.expiresAt < System.currentTimeMillis()) null else row
    }

    /** After a successful callback: park a one-time exchange code (hashed) for the client. */
    fun saveOAuthExchange(exchangeHash: String, provider: String, userId: Long, ttlMs: Long) =
        withConn { conn ->
            val now = System.currentTimeMillis()
            conn.prepareStatement(
                """INSERT INTO oauth_login_flows(state,provider,code_verifier,created_at,expires_at,user_id,exchange_hash)
                   VALUES(?,?,?,?,?,?,?)"""
            ).use { ps ->
                ps.setString(1, "exchange:$exchangeHash"); ps.setString(2, provider); ps.setString(3, "")
                ps.setLong(4, now); ps.setLong(5, now + ttlMs); ps.setLong(6, userId)
                ps.setString(7, exchangeHash); ps.executeUpdate()
            }
            Unit
        }

    /** Redeems a one-time exchange code hash -> user id (deleted on use). */
    fun consumeOAuthExchange(exchangeHash: String): Long? = withConn { conn ->
        val row = conn.prepareStatement(
            "SELECT user_id,expires_at FROM oauth_login_flows WHERE exchange_hash=?"
        ).use { ps ->
            ps.setString(1, exchangeHash)
            ps.executeQuery().use { rs ->
                if (rs.next()) rs.getLong(1).takeIf { !rs.wasNull() } to rs.getLong(2) else null
            }
        }
        if (row != null) conn.prepareStatement("DELETE FROM oauth_login_flows WHERE exchange_hash=?").use { ps ->
            ps.setString(1, exchangeHash); ps.executeUpdate()
        }
        if (row == null || row.second < System.currentTimeMillis()) null else row.first
    }
}
