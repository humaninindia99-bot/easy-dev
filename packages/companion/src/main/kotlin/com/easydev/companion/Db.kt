package com.easydev.companion

import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.Statement

data class UserRow(val id: Long, val email: String, val name: String?, val passwordHash: String, val createdAt: Long)
data class ServerRow(
    val id: Long, val userId: Long, val name: String, val url: String,
    val tokenEncrypted: String?, val createdAt: Long, val updatedAt: Long,
)

/** SQLite via JDBC. One synchronized connection: simple and safe for this scale. */
class Db(dbPath: String) : AutoCloseable {
    private val conn: Connection

    init {
        File(dbPath).parentFile?.mkdirs()
        Class.forName("org.sqlite.JDBC")
        conn = DriverManager.getConnection("jdbc:sqlite:$dbPath")
        synchronized(conn) {
            conn.createStatement().use { st ->
                st.execute("PRAGMA journal_mode=WAL")
                st.execute("PRAGMA foreign_keys=ON")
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
            }
        }
    }

    override fun close() = synchronized(conn) { conn.close() }

    fun createUser(email: String, name: String?, passwordHash: String): UserRow? = synchronized(conn) {
        val now = System.currentTimeMillis()
        conn.prepareStatement(
            "INSERT INTO users(email,name,password_hash,created_at) VALUES(?,?,?,?)",
            Statement.RETURN_GENERATED_KEYS,
        ).use { ps ->
            ps.setString(1, email); ps.setString(2, name); ps.setString(3, passwordHash); ps.setLong(4, now)
            try { ps.executeUpdate() } catch (e: Exception) {
                if (e.message?.contains("UNIQUE") == true) return null
                throw e
            }
            ps.generatedKeys.use { rs -> if (rs.next()) UserRow(rs.getLong(1), email, name, passwordHash, now) else null }
        }
    }

    fun userByEmail(email: String): UserRow? = synchronized(conn) {
        conn.prepareStatement("SELECT id,email,name,password_hash,created_at FROM users WHERE email=?").use { ps ->
            ps.setString(1, email)
            ps.executeQuery().use { rs ->
                if (rs.next()) UserRow(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(5)) else null
            }
        }
    }

    fun userById(id: Long): UserRow? = synchronized(conn) {
        conn.prepareStatement("SELECT id,email,name,password_hash,created_at FROM users WHERE id=?").use { ps ->
            ps.setLong(1, id)
            ps.executeQuery().use { rs ->
                if (rs.next()) UserRow(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(5)) else null
            }
        }
    }

    fun saveRefreshToken(userId: Long, tokenHash: String, expiresAt: Long) = synchronized(conn) {
        conn.prepareStatement(
            "INSERT INTO refresh_tokens(user_id,token_hash,expires_at,created_at) VALUES(?,?,?,?)"
        ).use { ps ->
            ps.setLong(1, userId); ps.setString(2, tokenHash); ps.setLong(3, expiresAt)
            ps.setLong(4, System.currentTimeMillis()); ps.executeUpdate()
        }
        Unit
    }

    /** Returns userId for a live refresh token, or null. */
    fun refreshTokenUser(tokenHash: String): Long? = synchronized(conn) {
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

    fun revokeRefreshToken(tokenHash: String) = synchronized(conn) {
        conn.prepareStatement("UPDATE refresh_tokens SET revoked=1 WHERE token_hash=?").use { ps ->
            ps.setString(1, tokenHash); ps.executeUpdate()
        }
        Unit
    }

    fun revokeAllRefreshTokens(userId: Long) = synchronized(conn) {
        conn.prepareStatement("UPDATE refresh_tokens SET revoked=1 WHERE user_id=?").use { ps ->
            ps.setLong(1, userId); ps.executeUpdate()
        }
        Unit
    }

    private fun serverRow(rs: java.sql.ResultSet) = ServerRow(
        rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4),
        rs.getString(5), rs.getLong(6), rs.getLong(7),
    )

    fun createServer(userId: Long, name: String, url: String, tokenEncrypted: String?): ServerRow = synchronized(conn) {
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

    fun listServers(userId: Long): List<ServerRow> = synchronized(conn) {
        conn.prepareStatement(
            "SELECT id,user_id,name,url,token_encrypted,created_at,updated_at FROM servers WHERE user_id=? ORDER BY id"
        ).use { ps ->
            ps.setLong(1, userId)
            ps.executeQuery().use { rs -> buildList { while (rs.next()) add(serverRow(rs)) } }
        }
    }

    fun serverById(userId: Long, id: Long): ServerRow? = synchronized(conn) {
        conn.prepareStatement(
            "SELECT id,user_id,name,url,token_encrypted,created_at,updated_at FROM servers WHERE user_id=? AND id=?"
        ).use { ps ->
            ps.setLong(1, userId); ps.setLong(2, id)
            ps.executeQuery().use { rs -> if (rs.next()) serverRow(rs) else null }
        }
    }

    /** tokenEncrypted null + keepToken true leaves the stored token untouched. */
    fun updateServer(userId: Long, id: Long, name: String, url: String, tokenEncrypted: String?, keepToken: Boolean): ServerRow? =
        synchronized(conn) {
            val sql = if (keepToken)
                "UPDATE servers SET name=?,url=?,updated_at=? WHERE user_id=? AND id=?"
            else
                "UPDATE servers SET name=?,url=?,token_encrypted=?,updated_at=? WHERE user_id=? AND id=?"
            conn.prepareStatement(sql).use { ps ->
                var i = 1
                ps.setString(i++, name); ps.setString(i++, url)
                if (!keepToken) ps.setString(i++, tokenEncrypted)
                ps.setLong(i++, System.currentTimeMillis()); ps.setLong(i++, userId); ps.setLong(i, id)
                if (ps.executeUpdate() == 0) return null
            }
            serverById(userId, id)
        }

    fun deleteServer(userId: Long, id: Long): Boolean = synchronized(conn) {
        conn.prepareStatement("DELETE FROM servers WHERE user_id=? AND id=?").use { ps ->
            ps.setLong(1, userId); ps.setLong(2, id); ps.executeUpdate() > 0
        }
    }
}
