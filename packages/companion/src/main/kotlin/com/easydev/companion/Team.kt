package com.easydev.companion

import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.request.header
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.slf4j.LoggerFactory
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.sql.Connection
import java.sql.ResultSet
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private val teamLog = LoggerFactory.getLogger("easydev-team")

/**
 * Easy Dev Team: per-user bots (persona + model/engine + approval level +
 * optional server computer), group channels with auto/lead/mention
 * responders, scheduled/webhook triggers, human approvals for shell/file
 * actions, pluggable engines (Zen / OpenAI-compatible / CLI / ACP), an apps
 * catalog, per-bot memory, search and markdown export/import.
 *
 * Original implementation for Easy Dev. Isolation: every row carries
 * user_id and every query is scoped by it; the only public route is the
 * webhook hook, guarded by a per-trigger secret (stored hashed, shown once
 * at creation). Engine/app keys are AES-GCM encrypted with the existing
 * Connect AI crypto (encryptToken/decryptToken) and never returned.
 * Bot chat runs through the existing Zen provider pool (own connected keys
 * first, pooled fallback, local Ollama last) with Zen quota accounting.
 */

private val TEAM_ZONE: ZoneId = ZoneId.of("Asia/Tehran")
private const val TEAM_MAX_CONTENT = 32_000
private const val TEAM_MAX_WRITE_BYTES = 256 * 1024
private const val TEAM_RESULT_CHARS = 8_000

internal fun teamMigrate(conn: Connection) {
    conn.createStatement().use { st ->
        st.execute(
            """CREATE TABLE IF NOT EXISTS team_bots(
                id TEXT PRIMARY KEY,
                user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                name TEXT NOT NULL, emoji TEXT NOT NULL DEFAULT 'bot',
                role TEXT NOT NULL DEFAULT '', personality TEXT NOT NULL DEFAULT '',
                instructions TEXT NOT NULL DEFAULT '', model TEXT NOT NULL DEFAULT 'auto',
                engine TEXT NOT NULL DEFAULT 'zen', engine_id TEXT,
                approval_level TEXT NOT NULL DEFAULT 'ask',
                computer TEXT NOT NULL DEFAULT 'server', voice TEXT NOT NULL DEFAULT '',
                memory_enabled INTEGER NOT NULL DEFAULT 1, memory TEXT NOT NULL DEFAULT '',
                pinned INTEGER NOT NULL DEFAULT 0, unread INTEGER NOT NULL DEFAULT 0,
                hidden INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)"""
        )
        st.execute(
            """CREATE TABLE IF NOT EXISTS team_channels(
                id TEXT PRIMARY KEY,
                user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                name TEXT NOT NULL, instructions TEXT NOT NULL DEFAULT '',
                member_ids TEXT NOT NULL DEFAULT '[]',
                responder TEXT NOT NULL DEFAULT 'auto', lead_bot_id TEXT,
                created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)"""
        )
        st.execute(
            """CREATE TABLE IF NOT EXISTS team_messages(
                id TEXT PRIMARY KEY,
                user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                bot_id TEXT REFERENCES team_bots(id) ON DELETE CASCADE,
                channel_id TEXT REFERENCES team_channels(id) ON DELETE CASCADE,
                role TEXT NOT NULL, content TEXT NOT NULL,
                author_bot_id TEXT, created_at INTEGER NOT NULL)"""
        )
        st.execute(
            """CREATE TABLE IF NOT EXISTS team_triggers(
                id TEXT PRIMARY KEY,
                user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                bot_id TEXT NOT NULL REFERENCES team_bots(id) ON DELETE CASCADE,
                name TEXT NOT NULL, kind TEXT NOT NULL DEFAULT 'schedule',
                prompt TEXT NOT NULL DEFAULT '', interval_minutes INTEGER,
                weekdays TEXT NOT NULL DEFAULT '[]', time TEXT,
                enabled INTEGER NOT NULL DEFAULT 1,
                next_run_at INTEGER, last_run_at INTEGER, secret_hash TEXT,
                created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)"""
        )
        st.execute(
            """CREATE TABLE IF NOT EXISTS team_runs(
                id TEXT PRIMARY KEY,
                user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                trigger_id TEXT REFERENCES team_triggers(id) ON DELETE CASCADE,
                bot_id TEXT, status TEXT NOT NULL DEFAULT 'running',
                output TEXT, error TEXT,
                started_at INTEGER NOT NULL, finished_at INTEGER,
                created_at INTEGER NOT NULL)"""
        )
        st.execute(
            """CREATE TABLE IF NOT EXISTS team_approvals(
                id TEXT PRIMARY KEY,
                user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                bot_id TEXT NOT NULL REFERENCES team_bots(id) ON DELETE CASCADE,
                kind TEXT NOT NULL, command TEXT, path TEXT, content TEXT,
                status TEXT NOT NULL DEFAULT 'pending', result TEXT,
                created_at INTEGER NOT NULL, decided_at INTEGER)"""
        )
        st.execute(
            """CREATE TABLE IF NOT EXISTS team_engines(
                id TEXT PRIMARY KEY,
                user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                name TEXT NOT NULL, kind TEXT NOT NULL DEFAULT 'zen',
                endpoint TEXT, model TEXT, command TEXT,
                args TEXT NOT NULL DEFAULT '[]', key_encrypted TEXT,
                enabled INTEGER NOT NULL DEFAULT 1,
                created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)"""
        )
        st.execute(
            """CREATE TABLE IF NOT EXISTS team_app_configs(
                user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                app_id TEXT NOT NULL, config_encrypted TEXT NOT NULL,
                created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL,
                PRIMARY KEY(user_id, app_id))"""
        )
        st.execute(
            """CREATE TABLE IF NOT EXISTS team_seeded(
                user_id INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
                seeded_at INTEGER NOT NULL)"""
        )
        st.execute("CREATE INDEX IF NOT EXISTS idx_team_bots_user ON team_bots(user_id, pinned DESC, updated_at DESC)")
        st.execute("CREATE INDEX IF NOT EXISTS idx_team_channels_user ON team_channels(user_id, updated_at DESC)")
        st.execute("CREATE INDEX IF NOT EXISTS idx_team_messages_bot ON team_messages(bot_id, created_at, id)")
        st.execute("CREATE INDEX IF NOT EXISTS idx_team_messages_channel ON team_messages(channel_id, created_at, id)")
        st.execute("CREATE INDEX IF NOT EXISTS idx_team_messages_user ON team_messages(user_id, created_at DESC)")
        st.execute("CREATE INDEX IF NOT EXISTS idx_team_triggers_user ON team_triggers(user_id, created_at)")
        st.execute("CREATE INDEX IF NOT EXISTS idx_team_triggers_due ON team_triggers(enabled, next_run_at)")
        st.execute("CREATE INDEX IF NOT EXISTS idx_team_runs_user ON team_runs(user_id, created_at DESC)")
        st.execute("CREATE INDEX IF NOT EXISTS idx_team_approvals_user ON team_approvals(user_id, status, created_at DESC)")
        st.execute("CREATE INDEX IF NOT EXISTS idx_team_engines_user ON team_engines(user_id, created_at)")
    }
}

// ---- rows ----

data class TeamBotRow(
    val id: String, val userId: Long, val name: String, val emoji: String, val role: String,
    val personality: String, val instructions: String, val model: String, val engine: String,
    val engineId: String?, val approvalLevel: String, val computer: String, val voice: String,
    val memoryEnabled: Boolean, val memory: String, val pinned: Boolean, val unread: Int,
    val hidden: Boolean, val createdAt: Long, val updatedAt: Long,
    val lastMessage: String? = null, val lastMessageAt: Long? = null,
)
data class TeamChannelRow(
    val id: String, val userId: Long, val name: String, val instructions: String,
    val memberIds: List<String>, val responder: String, val leadBotId: String?,
    val createdAt: Long, val updatedAt: Long,
    val lastMessage: String? = null, val lastMessageAt: Long? = null,
)
data class TeamMessageRow(
    val id: String, val userId: Long, val botId: String?, val channelId: String?,
    val role: String, val content: String, val authorBotId: String?, val createdAt: Long,
)
data class TeamTriggerRow(
    val id: String, val userId: Long, val botId: String, val name: String, val kind: String,
    val prompt: String, val intervalMinutes: Int?, val weekdays: List<Int>, val time: String?,
    val enabled: Boolean, val nextRunAt: Long?, val lastRunAt: Long?, val secretHash: String?,
    val createdAt: Long, val updatedAt: Long,
)
data class TeamRunRow(
    val id: String, val userId: Long, val triggerId: String?, val botId: String?,
    val status: String, val output: String?, val error: String?,
    val startedAt: Long, val finishedAt: Long?, val createdAt: Long,
)
data class TeamApprovalRow(
    val id: String, val userId: Long, val botId: String, val kind: String,
    val command: String?, val path: String?, val content: String?,
    val status: String, val result: String?, val createdAt: Long, val decidedAt: Long?,
)
data class TeamEngineRow(
    val id: String, val userId: Long, val name: String, val kind: String,
    val endpoint: String?, val model: String?, val command: String?, val args: List<String>,
    val keyEncrypted: String?, val enabled: Boolean, val createdAt: Long, val updatedAt: Long,
)

private fun ResultSet.longOrNull(col: String): Long? = getLong(col).takeIf { !wasNull() }
private fun ResultSet.intOrNull(col: String): Int? = getInt(col).takeIf { !wasNull() }

private fun parseStringList(json: String?): List<String> =
    runCatching {
        (Json.parseToJsonElement(json ?: "[]") as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
    }.getOrDefault(emptyList())

private fun parseIntList(json: String?): List<Int> =
    runCatching {
        (Json.parseToJsonElement(json ?: "[]") as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.intOrNull } ?: emptyList()
    }.getOrDefault(emptyList())

private fun stringListJson(list: List<String>): String =
    buildJsonArray { list.forEach { add(JsonPrimitive(it)) } }.toString()

private fun intListJson(list: List<Int>): String =
    buildJsonArray { list.forEach { add(JsonPrimitive(it)) } }.toString()

private fun botRow(rs: ResultSet) = TeamBotRow(
    rs.getString("id"), rs.getLong("user_id"), rs.getString("name"), rs.getString("emoji"),
    rs.getString("role"), rs.getString("personality"), rs.getString("instructions"),
    rs.getString("model"), rs.getString("engine"), rs.getString("engine_id"),
    rs.getString("approval_level"), rs.getString("computer"), rs.getString("voice"),
    rs.getInt("memory_enabled") != 0, rs.getString("memory"), rs.getInt("pinned") != 0,
    rs.getInt("unread"), rs.getInt("hidden") != 0, rs.getLong("created_at"), rs.getLong("updated_at"),
)
private fun channelRow(rs: ResultSet) = TeamChannelRow(
    rs.getString("id"), rs.getLong("user_id"), rs.getString("name"), rs.getString("instructions"),
    parseStringList(rs.getString("member_ids")), rs.getString("responder"), rs.getString("lead_bot_id"),
    rs.getLong("created_at"), rs.getLong("updated_at"),
)
private fun messageRow(rs: ResultSet) = TeamMessageRow(
    rs.getString("id"), rs.getLong("user_id"), rs.getString("bot_id"), rs.getString("channel_id"),
    rs.getString("role"), rs.getString("content"), rs.getString("author_bot_id"), rs.getLong("created_at"),
)
private fun triggerRow(rs: ResultSet) = TeamTriggerRow(
    rs.getString("id"), rs.getLong("user_id"), rs.getString("bot_id"), rs.getString("name"),
    rs.getString("kind"), rs.getString("prompt"), rs.intOrNull("interval_minutes"),
    parseIntList(rs.getString("weekdays")), rs.getString("time"), rs.getInt("enabled") != 0,
    rs.longOrNull("next_run_at"), rs.longOrNull("last_run_at"), rs.getString("secret_hash"),
    rs.getLong("created_at"), rs.getLong("updated_at"),
)
private fun runRow(rs: ResultSet) = TeamRunRow(
    rs.getString("id"), rs.getLong("user_id"), rs.getString("trigger_id"), rs.getString("bot_id"),
    rs.getString("status"), rs.getString("output"), rs.getString("error"),
    rs.getLong("started_at"), rs.longOrNull("finished_at"), rs.getLong("created_at"),
)
private fun approvalRow(rs: ResultSet) = TeamApprovalRow(
    rs.getString("id"), rs.getLong("user_id"), rs.getString("bot_id"), rs.getString("kind"),
    rs.getString("command"), rs.getString("path"), rs.getString("content"),
    rs.getString("status"), rs.getString("result"), rs.getLong("created_at"), rs.longOrNull("decided_at"),
)
private fun engineRow(rs: ResultSet) = TeamEngineRow(
    rs.getString("id"), rs.getLong("user_id"), rs.getString("name"), rs.getString("kind"),
    rs.getString("endpoint"), rs.getString("model"), rs.getString("command"),
    parseStringList(rs.getString("args")), rs.getString("key_encrypted"),
    rs.getInt("enabled") != 0, rs.getLong("created_at"), rs.getLong("updated_at"),
)

// ---- JSON out ----

private fun JsonObjectBuilderPutNullableLong(b: kotlinx.serialization.json.JsonObjectBuilder, k: String, v: Long?) {
    if (v == null) b.put(k, JsonPrimitive(null as Long?)) else b.put(k, v)
}
private fun putNullableStr(b: kotlinx.serialization.json.JsonObjectBuilder, k: String, v: String?) {
    if (v == null) b.put(k, JsonPrimitive(null as String?)) else b.put(k, v)
}

fun TeamBotRow.toJson(): JsonObject = buildJsonObject {
    put("id", id); put("name", name); put("emoji", emoji); put("role", role)
    put("personality", personality); put("instructions", instructions); put("model", model)
    put("engine", engine); putNullableStr(this, "engineId", engineId)
    put("approvalLevel", approvalLevel); put("computer", computer); put("voice", voice)
    put("memoryEnabled", memoryEnabled); put("memory", memory)
    put("pinned", pinned); put("unread", unread); put("hidden", hidden)
    put("createdAt", createdAt); put("updatedAt", updatedAt)
    putNullableStr(this, "lastMessage", lastMessage)
    JsonObjectBuilderPutNullableLong(this, "lastMessageAt", lastMessageAt)
}
fun TeamChannelRow.toJson(): JsonObject = buildJsonObject {
    put("id", id); put("name", name); put("instructions", instructions)
    putJsonArray("memberIds") { memberIds.forEach { add(JsonPrimitive(it)) } }
    put("responder", responder); putNullableStr(this, "leadBotId", leadBotId)
    put("createdAt", createdAt); put("updatedAt", updatedAt)
    putNullableStr(this, "lastMessage", lastMessage)
    JsonObjectBuilderPutNullableLong(this, "lastMessageAt", lastMessageAt)
}
fun TeamMessageRow.toJson(authorName: String? = null): JsonObject = buildJsonObject {
    put("id", id); putNullableStr(this, "botId", botId); putNullableStr(this, "channelId", channelId)
    put("role", role); put("content", content)
    putNullableStr(this, "authorBotId", authorBotId); putNullableStr(this, "authorName", authorName)
    put("createdAt", createdAt)
}
fun TeamTriggerRow.toJson(webhookSecret: String? = null): JsonObject = buildJsonObject {
    put("id", id); put("botId", botId); put("name", name); put("kind", kind); put("prompt", prompt)
    if (intervalMinutes == null) put("intervalMinutes", JsonPrimitive(null as Int?)) else put("intervalMinutes", intervalMinutes)
    putJsonArray("weekdays") { weekdays.forEach { add(JsonPrimitive(it)) } }
    putNullableStr(this, "time", time); put("enabled", enabled)
    JsonObjectBuilderPutNullableLong(this, "nextRunAt", nextRunAt)
    JsonObjectBuilderPutNullableLong(this, "lastRunAt", lastRunAt)
    put("hasWebhookSecret", secretHash != null)
    if (webhookSecret != null) put("webhookSecret", webhookSecret)
    put("createdAt", createdAt); put("updatedAt", updatedAt)
}
fun TeamRunRow.toJson(): JsonObject = buildJsonObject {
    put("id", id); putNullableStr(this, "triggerId", triggerId); putNullableStr(this, "botId", botId)
    put("status", status); putNullableStr(this, "output", output); putNullableStr(this, "error", error)
    put("startedAt", startedAt); JsonObjectBuilderPutNullableLong(this, "finishedAt", finishedAt)
    put("createdAt", createdAt)
}
fun TeamApprovalRow.toJson(): JsonObject = buildJsonObject {
    put("id", id); put("botId", botId); put("kind", kind)
    putNullableStr(this, "command", command); putNullableStr(this, "path", path)
    putNullableStr(this, "content", content); put("status", status)
    putNullableStr(this, "result", result); put("createdAt", createdAt)
    JsonObjectBuilderPutNullableLong(this, "decidedAt", decidedAt)
}
fun TeamEngineRow.toJson(): JsonObject = buildJsonObject {
    put("id", id); put("name", name); put("kind", kind)
    putNullableStr(this, "endpoint", endpoint); putNullableStr(this, "model", model)
    putNullableStr(this, "command", command)
    putJsonArray("args") { args.forEach { add(JsonPrimitive(it)) } }
    put("enabled", enabled); put("hasKey", keyEncrypted != null)
    put("createdAt", createdAt); put("updatedAt", updatedAt)
}

// ---- JSON in helpers ----

private fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
private fun JsonObject.has(key: String): Boolean = containsKey(key) && this[key] !is kotlinx.serialization.json.JsonNull
private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
private fun JsonObject.strList(key: String): List<String>? = when (val v = this[key]) {
    is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    is JsonPrimitive -> v.contentOrNull?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
    else -> null
}
private fun JsonObject.intList(key: String): List<Int>? = when (val v = this[key]) {
    is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.intOrNull }
    is JsonPrimitive -> v.contentOrNull?.split(",")?.mapNotNull { it.trim().toIntOrNull() }
    else -> null
}

private class TeamValidation(message: String) : Exception(message)

private fun requireEnum(value: String, allowed: Set<String>, field: String): String =
    value.lowercase().takeIf { it in allowed }
        ?: throw TeamValidation("$field must be one of ${allowed.joinToString("|")}")

private fun cleanStr(value: String?, max: Int, field: String): String {
    val v = value?.trim().orEmpty()
    if (v.length > max) throw TeamValidation("$field too long (max $max chars)")
    return v
}

// ---- store (all queries user-scoped) ----

private class TeamStore(private val db: Db) {
    private fun <T> conn(block: (Connection) -> T): T = db.withConn(block)

    private fun <T> query(sql: String, vararg params: Any?, map: (ResultSet) -> T): List<T> = conn { c ->
        c.prepareStatement(sql).use { ps ->
            params.forEachIndexed { i, p ->
                when (p) {
                    is Long -> ps.setLong(i + 1, p)
                    is Int -> ps.setInt(i + 1, p)
                    is String -> ps.setString(i + 1, p)
                    null -> ps.setObject(i + 1, null)
                    else -> ps.setString(i + 1, p.toString())
                }
            }
            ps.executeQuery().use { rs -> buildList { while (rs.next()) add(map(rs)) } }
        }
    }
    private fun update(sql: String, vararg params: Any?): Int = conn { c ->
        c.prepareStatement(sql).use { ps ->
            params.forEachIndexed { i, p ->
                when (p) {
                    is Long -> ps.setLong(i + 1, p)
                    is Int -> ps.setInt(i + 1, p)
                    is String -> ps.setString(i + 1, p)
                    null -> ps.setObject(i + 1, null)
                    else -> ps.setString(i + 1, p.toString())
                }
            }
            ps.executeUpdate()
        }
    }

    // bots
    fun bots(userId: Long): List<TeamBotRow> {
        val rows = query(
            "SELECT * FROM team_bots WHERE user_id=? ORDER BY pinned DESC, updated_at DESC, created_at",
            userId,
        ) { botRow(it) }
        if (rows.isEmpty()) return rows
        val last = query(
            """SELECT bot_id, content, created_at FROM team_messages
               WHERE user_id=? AND bot_id IS NOT NULL ORDER BY created_at DESC, id DESC""",
            userId,
        ) { Triple(it.getString(1), it.getString(2), it.getLong(3)) }
            .groupBy { it.first }.mapValues { it.value.first() }
        return rows.map { b ->
            last[b.id]?.let { b.copy(lastMessage = it.second.take(200), lastMessageAt = it.third) } ?: b
        }
    }
    fun bot(userId: Long, id: String): TeamBotRow? =
        query("SELECT * FROM team_bots WHERE user_id=? AND id=?", userId, id) { botRow(it) }.firstOrNull()
    fun insertBot(b: TeamBotRow) {
        update(
            """INSERT INTO team_bots(id,user_id,name,emoji,role,personality,instructions,model,engine,engine_id,
               approval_level,computer,voice,memory_enabled,memory,pinned,unread,hidden,created_at,updated_at)
               VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
            b.id, b.userId, b.name, b.emoji, b.role, b.personality, b.instructions, b.model, b.engine,
            b.engineId, b.approvalLevel, b.computer, b.voice, if (b.memoryEnabled) 1 else 0, b.memory,
            if (b.pinned) 1 else 0, b.unread, if (b.hidden) 1 else 0, b.createdAt, b.updatedAt,
        )
    }
    fun updateBot(b: TeamBotRow): Boolean = update(
        """UPDATE team_bots SET name=?,emoji=?,role=?,personality=?,instructions=?,model=?,engine=?,engine_id=?,
           approval_level=?,computer=?,voice=?,memory_enabled=?,memory=?,pinned=?,unread=?,hidden=?,updated_at=?
           WHERE user_id=? AND id=?""",
        b.name, b.emoji, b.role, b.personality, b.instructions, b.model, b.engine, b.engineId,
        b.approvalLevel, b.computer, b.voice, if (b.memoryEnabled) 1 else 0, b.memory,
        if (b.pinned) 1 else 0, b.unread, if (b.hidden) 1 else 0, b.updatedAt, b.userId, b.id,
    ) > 0
    fun deleteBot(userId: Long, id: String): Boolean =
        update("DELETE FROM team_bots WHERE user_id=? AND id=?", userId, id) > 0
    fun touchBot(userId: Long, id: String, unreadDelta: Int = 0, clearUnread: Boolean = false) {
        when {
            clearUnread -> update(
                "UPDATE team_bots SET unread=0, updated_at=? WHERE user_id=? AND id=?",
                System.currentTimeMillis(), userId, id,
            )
            unreadDelta != 0 -> update(
                "UPDATE team_bots SET unread=MAX(0,unread+?), updated_at=? WHERE user_id=? AND id=?",
                unreadDelta, System.currentTimeMillis(), userId, id,
            )
            else -> update(
                "UPDATE team_bots SET updated_at=? WHERE user_id=? AND id=?",
                System.currentTimeMillis(), userId, id,
            )
        }
    }
    fun isSeeded(userId: Long): Boolean =
        query("SELECT user_id FROM team_seeded WHERE user_id=?", userId) { it.getLong(1) }.isNotEmpty()
    fun markSeeded(userId: Long) {
        update("INSERT OR IGNORE INTO team_seeded(user_id,seeded_at) VALUES(?,?)", userId, System.currentTimeMillis())
    }

    // channels
    fun channels(userId: Long): List<TeamChannelRow> {
        val rows = query(
            "SELECT * FROM team_channels WHERE user_id=? ORDER BY updated_at DESC, created_at", userId,
        ) { channelRow(it) }
        if (rows.isEmpty()) return rows
        val last = query(
            """SELECT channel_id, content, created_at FROM team_messages
               WHERE user_id=? AND channel_id IS NOT NULL ORDER BY created_at DESC, id DESC""",
            userId,
        ) { Triple(it.getString(1), it.getString(2), it.getLong(3)) }
            .groupBy { it.first }.mapValues { it.value.first() }
        return rows.map { ch ->
            last[ch.id]?.let { ch.copy(lastMessage = it.second.take(200), lastMessageAt = it.third) } ?: ch
        }
    }
    fun channel(userId: Long, id: String): TeamChannelRow? =
        query("SELECT * FROM team_channels WHERE user_id=? AND id=?", userId, id) { channelRow(it) }.firstOrNull()
    fun insertChannel(ch: TeamChannelRow) {
        update(
            """INSERT INTO team_channels(id,user_id,name,instructions,member_ids,responder,lead_bot_id,created_at,updated_at)
               VALUES(?,?,?,?,?,?,?,?,?)""",
            ch.id, ch.userId, ch.name, ch.instructions, stringListJson(ch.memberIds), ch.responder,
            ch.leadBotId, ch.createdAt, ch.updatedAt,
        )
    }
    fun updateChannel(ch: TeamChannelRow): Boolean = update(
        """UPDATE team_channels SET name=?,instructions=?,member_ids=?,responder=?,lead_bot_id=?,updated_at=?
           WHERE user_id=? AND id=?""",
        ch.name, ch.instructions, stringListJson(ch.memberIds), ch.responder, ch.leadBotId,
        ch.updatedAt, ch.userId, ch.id,
    ) > 0
    fun deleteChannel(userId: Long, id: String): Boolean =
        update("DELETE FROM team_channels WHERE user_id=? AND id=?", userId, id) > 0
    /** Drop a deleted bot from every channel membership/lead of the user. */
    fun scrubBotFromChannels(userId: Long, botId: String) {
        channels(userId).forEach { ch ->
            if (botId in ch.memberIds || ch.leadBotId == botId) {
                val members = ch.memberIds - botId
                updateChannel(
                    ch.copy(
                        memberIds = members,
                        leadBotId = ch.leadBotId?.takeIf { it != botId && it in members } ?: members.firstOrNull(),
                        updatedAt = System.currentTimeMillis(),
                    )
                )
            }
        }
    }

    // messages
    fun insertMessage(m: TeamMessageRow) {
        update(
            """INSERT INTO team_messages(id,user_id,bot_id,channel_id,role,content,author_bot_id,created_at)
               VALUES(?,?,?,?,?,?,?,?)""",
            m.id, m.userId, m.botId, m.channelId, m.role, m.content, m.authorBotId, m.createdAt,
        )
    }
    fun botMessages(userId: Long, botId: String, limit: Int = 200): List<TeamMessageRow> =
        query(
            """SELECT * FROM (SELECT * FROM team_messages WHERE user_id=? AND bot_id=?
               ORDER BY created_at DESC, id DESC LIMIT ?) ORDER BY created_at, id""",
            userId, botId, limit,
        ) { messageRow(it) }
    fun channelMessages(userId: Long, channelId: String, limit: Int = 200): List<TeamMessageRow> =
        query(
            """SELECT * FROM (SELECT * FROM team_messages WHERE user_id=? AND channel_id=?
               ORDER BY created_at DESC, id DESC LIMIT ?) ORDER BY created_at, id""",
            userId, channelId, limit,
        ) { messageRow(it) }

    // triggers / runs
    fun triggers(userId: Long): List<TeamTriggerRow> =
        query("SELECT * FROM team_triggers WHERE user_id=? ORDER BY created_at", userId) { triggerRow(it) }
    fun trigger(userId: Long, id: String): TeamTriggerRow? =
        query("SELECT * FROM team_triggers WHERE user_id=? AND id=?", userId, id) { triggerRow(it) }.firstOrNull()
    fun triggerById(id: String): TeamTriggerRow? =
        query("SELECT * FROM team_triggers WHERE id=?", id) { triggerRow(it) }.firstOrNull()
    fun insertTrigger(t: TeamTriggerRow) {
        update(
            """INSERT INTO team_triggers(id,user_id,bot_id,name,kind,prompt,interval_minutes,weekdays,time,
               enabled,next_run_at,last_run_at,secret_hash,created_at,updated_at)
               VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
            t.id, t.userId, t.botId, t.name, t.kind, t.prompt, t.intervalMinutes, intListJson(t.weekdays),
            t.time, if (t.enabled) 1 else 0, t.nextRunAt, t.lastRunAt, t.secretHash, t.createdAt, t.updatedAt,
        )
    }
    fun updateTrigger(t: TeamTriggerRow): Boolean = update(
        """UPDATE team_triggers SET bot_id=?,name=?,kind=?,prompt=?,interval_minutes=?,weekdays=?,time=?,
           enabled=?,next_run_at=?,last_run_at=?,updated_at=? WHERE user_id=? AND id=?""",
        t.botId, t.name, t.kind, t.prompt, t.intervalMinutes, intListJson(t.weekdays), t.time,
        if (t.enabled) 1 else 0, t.nextRunAt, t.lastRunAt, t.updatedAt, t.userId, t.id,
    ) > 0
    fun deleteTrigger(userId: Long, id: String): Boolean =
        update("DELETE FROM team_triggers WHERE user_id=? AND id=?", userId, id) > 0
    fun setTriggerSecret(userId: Long, id: String, secretHash: String) {
        update("UPDATE team_triggers SET secret_hash=? WHERE user_id=? AND id=?", secretHash, userId, id)
    }
    fun dueTriggers(now: Long, limit: Int = 50): List<TeamTriggerRow> =
        query(
            """SELECT * FROM team_triggers WHERE enabled=1 AND kind='schedule'
               AND next_run_at IS NOT NULL AND next_run_at<=? ORDER BY next_run_at LIMIT ?""",
            now, limit,
        ) { triggerRow(it) }
    /** Atomically claim a due trigger: advance next_run_at only if unchanged. */
    fun claimTrigger(id: String, expectedNext: Long, newNext: Long?, now: Long): Boolean = update(
        "UPDATE team_triggers SET next_run_at=?, last_run_at=?, updated_at=? WHERE id=? AND next_run_at=? AND enabled=1",
        newNext, now, now, id, expectedNext,
    ) > 0
    fun markTriggerRan(userId: Long, id: String, now: Long, newNext: Long?) {
        update(
            "UPDATE team_triggers SET last_run_at=?, next_run_at=?, updated_at=? WHERE user_id=? AND id=?",
            now, newNext, now, userId, id,
        )
    }
    fun insertRun(r: TeamRunRow) {
        update(
            """INSERT INTO team_runs(id,user_id,trigger_id,bot_id,status,output,error,started_at,finished_at,created_at)
               VALUES(?,?,?,?,?,?,?,?,?,?)""",
            r.id, r.userId, r.triggerId, r.botId, r.status, r.output, r.error, r.startedAt, r.finishedAt, r.createdAt,
        )
    }
    fun finishRun(id: String, status: String, output: String?, error: String?) {
        update(
            "UPDATE team_runs SET status=?, output=?, error=?, finished_at=? WHERE id=?",
            status, output?.take(TEAM_RESULT_CHARS), error?.take(2000), System.currentTimeMillis(), id,
        )
    }
    fun runs(userId: Long, limit: Int = 50): List<TeamRunRow> =
        query("SELECT * FROM team_runs WHERE user_id=? ORDER BY created_at DESC LIMIT ?", userId, limit) { runRow(it) }

    // approvals
    fun approvals(userId: Long, limit: Int = 100): List<TeamApprovalRow> =
        query(
            """SELECT * FROM team_approvals WHERE user_id=?
               ORDER BY (status='pending') DESC, created_at DESC LIMIT ?""",
            userId, limit,
        ) { approvalRow(it) }
    fun approval(userId: Long, id: String): TeamApprovalRow? =
        query("SELECT * FROM team_approvals WHERE user_id=? AND id=?", userId, id) { approvalRow(it) }.firstOrNull()
    fun insertApproval(a: TeamApprovalRow) {
        update(
            """INSERT INTO team_approvals(id,user_id,bot_id,kind,command,path,content,status,result,created_at,decided_at)
               VALUES(?,?,?,?,?,?,?,?,?,?,?)""",
            a.id, a.userId, a.botId, a.kind, a.command, a.path, a.content, a.status, a.result,
            a.createdAt, a.decidedAt,
        )
    }
    fun decideApproval(userId: Long, id: String, status: String, result: String?): Boolean = update(
        """UPDATE team_approvals SET status=?, result=?, decided_at=?
           WHERE user_id=? AND id=? AND status='pending'""",
        status, result?.take(TEAM_RESULT_CHARS), System.currentTimeMillis(), userId, id,
    ) > 0
    fun finishApproval(userId: Long, id: String, status: String, result: String?) {
        update(
            "UPDATE team_approvals SET status=?, result=? WHERE user_id=? AND id=?",
            status, result?.take(TEAM_RESULT_CHARS), userId, id,
        )
    }

    // engines
    fun engines(userId: Long): List<TeamEngineRow> =
        query("SELECT * FROM team_engines WHERE user_id=? ORDER BY created_at", userId) { engineRow(it) }
    fun engine(userId: Long, id: String): TeamEngineRow? =
        query("SELECT * FROM team_engines WHERE user_id=? AND id=?", userId, id) { engineRow(it) }.firstOrNull()
    fun insertEngine(e: TeamEngineRow) {
        update(
            """INSERT INTO team_engines(id,user_id,name,kind,endpoint,model,command,args,key_encrypted,enabled,created_at,updated_at)
               VALUES(?,?,?,?,?,?,?,?,?,?,?,?)""",
            e.id, e.userId, e.name, e.kind, e.endpoint, e.model, e.command, stringListJson(e.args),
            e.keyEncrypted, if (e.enabled) 1 else 0, e.createdAt, e.updatedAt,
        )
    }
    fun updateEngine(e: TeamEngineRow): Boolean = update(
        """UPDATE team_engines SET name=?,kind=?,endpoint=?,model=?,command=?,args=?,key_encrypted=?,enabled=?,updated_at=?
           WHERE user_id=? AND id=?""",
        e.name, e.kind, e.endpoint, e.model, e.command, stringListJson(e.args), e.keyEncrypted,
        if (e.enabled) 1 else 0, e.updatedAt, e.userId, e.id,
    ) > 0
    fun deleteEngine(userId: Long, id: String): Boolean =
        update("DELETE FROM team_engines WHERE user_id=? AND id=?", userId, id) > 0

    // apps
    fun appConfigs(userId: Long): Map<String, Long> =
        query("SELECT app_id, updated_at FROM team_app_configs WHERE user_id=?", userId) {
            it.getString(1) to it.getLong(2)
        }.toMap()
    fun saveAppConfig(userId: Long, appId: String, encrypted: String) {
        val now = System.currentTimeMillis()
        update(
            """INSERT INTO team_app_configs(user_id,app_id,config_encrypted,created_at,updated_at) VALUES(?,?,?,?,?)
               ON CONFLICT(user_id,app_id) DO UPDATE SET config_encrypted=excluded.config_encrypted, updated_at=excluded.updated_at""",
            userId, appId, encrypted, now, now,
        )
    }
    fun deleteAppConfig(userId: Long, appId: String): Boolean =
        update("DELETE FROM team_app_configs WHERE user_id=? AND app_id=?", userId, appId) > 0

    // search
    fun searchMessages(userId: Long, like: String, limit: Int = 30): List<TeamMessageRow> =
        query(
            """SELECT * FROM team_messages WHERE user_id=? AND content LIKE ? ESCAPE '\'
               ORDER BY created_at DESC LIMIT ?""",
            userId, like, limit,
        ) { messageRow(it) }
}

// ---- scheduling (weekdays ISO 1=Mon..7=Sun, time HH:mm Asia/Tehran) ----

internal fun parseTeamTime(raw: String?): LocalTime? {
    val t = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val m = Regex("""^([01]\d|2[0-3]):([0-5]\d)$""").matchEntire(t) ?: return null
    return LocalTime.of(m.groupValues[1].toInt(), m.groupValues[2].toInt())
}

/** Next run after [fromMs]; null for webhook/app_event or unscheduled. Pure. */
internal fun nextTeamRunAt(
    kind: String, intervalMinutes: Int?, weekdays: List<Int>, time: String?, fromMs: Long,
): Long? {
    if (kind != "schedule") return null
    val at = parseTeamTime(time)
    if (at != null) {
        val days = weekdays.filter { it in 1..7 }.toSet().ifEmpty { (1..7).toSet() }
        var date: LocalDate = Instant.ofEpochMilli(fromMs).atZone(TEAM_ZONE).toLocalDate()
        repeat(8) {
            if (date.dayOfWeek.value in days) {
                val candidate = ZonedDateTime.of(date, at, TEAM_ZONE).toInstant().toEpochMilli()
                if (candidate > fromMs) return candidate
            }
            date = date.plusDays(1)
        }
        return null
    }
    val interval = intervalMinutes?.takeIf { it in 1..(60 * 24 * 31) } ?: return null
    return fromMs + interval * 60_000L
}

// ---- sandbox / computer ----

private fun teamWorkspaceRoot(deps: ZenDeps): File {
    deps.config.env["TEAM_WORKSPACE_DIR"]?.takeIf { it.isNotBlank() }?.let { return File(it) }
    val dbParent = File(deps.config.dbPath).absoluteFile.parentFile ?: File(".")
    return File(dbParent, "team-workspaces")
}
private fun botSandbox(deps: ZenDeps, userId: Long, botId: String): File =
    File(File(teamWorkspaceRoot(deps), userId.toString()), botId).canonicalFile

/** Resolve [rel] inside [sandbox]; null on traversal/absolute escape. */
internal fun resolveSandboxPath(sandbox: File, rel: String): File? {
    val clean = rel.trim().removePrefix("./")
    if (clean.isBlank() || clean.length > 500 || clean.startsWith("/") || clean.startsWith("\\")) return null
    val target = File(sandbox, clean).canonicalFile
    val root = sandbox.canonicalFile
    return target.takeIf { it.path == root.path || it.path.startsWith(root.path + File.separator) }
}

private fun sandboxFiles(sandbox: File): List<JsonObject> {
    if (!sandbox.isDirectory) return emptyList()
    val out = mutableListOf<JsonObject>()
    fun walk(dir: File, depth: Int) {
        if (depth > 3 || out.size >= 200) return
        dir.listFiles()?.sortedBy { it.name }?.forEach { f ->
            if (out.size >= 200) return
            if (f.name.startsWith(".")) return@forEach
            out += buildJsonObject {
                put("name", f.name)
                put("path", f.relativeTo(sandbox).path)
                put("isDirectory", f.isDirectory)
                put("size", if (f.isFile) f.length() else 0L)
                put("modifiedAt", f.lastModified())
            }
            if (f.isDirectory) walk(f, depth + 1)
        }
    }
    walk(sandbox, 0)
    return out
}

// ---- completion (Zen pool / own OpenAI engine / CLI engine) ----

private sealed interface TeamCompletion {
    data class Ok(val text: String) : TeamCompletion
    data class Err(val message: String) : TeamCompletion
}

private fun extractChatContent(text: String): String? {
    val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
    val choice = (root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
    val message = choice["message"] as? JsonObject ?: return null
    return when (val c = message["content"]) {
        is JsonPrimitive -> c.contentOrNull
        is JsonArray -> c.mapNotNull {
            ((it as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull
        }.joinToString("").takeIf { it.isNotBlank() }
        else -> null
    }
}
private fun extractUsage(text: String): Pair<Long, Long>? {
    val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
    val usage = root["usage"] as? JsonObject ?: return null
    return ((usage["prompt_tokens"] as? JsonPrimitive)?.longOrNull ?: 0L) to
        ((usage["completion_tokens"] as? JsonPrimitive)?.longOrNull ?: 0L)
}

private class TeamService(private val deps: ZenDeps) {
    val store = TeamStore(deps.db)
    private val config get() = deps.config
    /** Trigger ids currently executing (overlap guard, this instance). */
    val runningTriggers: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun seedIfNeeded(userId: Long) {
        if (store.isSeeded(userId)) return
        store.markSeeded(userId)
        if (store.bots(userId).isNotEmpty()) return
        val now = System.currentTimeMillis()
        val seeds = listOf(
            Triple("Chief of Staff", "compass", "هماهنگ‌کننده و مدیر کارها"),
            Triple("Coder", "code", "برنامه‌نویس و رفع باگ"),
            Triple("Researcher", "search", "تحقیق و جمع‌بندی منابع"),
            Triple("Writer", "pen", "نویسنده و ویراستار"),
        )
        val instructions = mapOf(
            "Chief of Staff" to "کارها را اولویت‌بندی کن، برنامه‌ی قدم‌به‌قدم بده و اگر لازم بود بگو کدام عضو تیم بهتر انجامش می‌دهد. کوتاه و عملی جواب بده.",
            "Coder" to "کد تمیز و قابل اجرا بنویس، اول علت باگ را پیدا کن بعد اصلاحش کن و تست/نحوه‌ی اجرا را بگو.",
            "Researcher" to "دقیق و مستند جواب بده، بین واقعیت و حدس فرق بگذار و جمع‌بندی کوتاه اول پاسخ بیاور.",
            "Writer" to "متن روان و خوش‌خوان بنویس؛ لحن را با درخواست کاربر تنظیم کن و نسخه‌ی نهایی را آماده‌ی استفاده بده.",
        )
        val models = mapOf(
            "Chief of Staff" to "auto", "Coder" to "easydev-free-code",
            "Researcher" to "easydev-free-reasoning", "Writer" to "easydev-free-fast",
        )
        seeds.forEachIndexed { i, (name, emoji, role) ->
            store.insertBot(
                TeamBotRow(
                    id = UUID.randomUUID().toString(), userId = userId, name = name, emoji = emoji,
                    role = role, personality = "گرم، مستقیم و فارسی‌دوست؛ به زبان کاربر جواب بده (پیش‌فرض فارسی).",
                    instructions = instructions[name] ?: "", model = models[name] ?: "auto",
                    engine = "zen", engineId = null, approvalLevel = "ask", computer = "server",
                    voice = "", memoryEnabled = true, memory = "", pinned = i == 0, unread = 0,
                    hidden = false, createdAt = now + i, updatedAt = now + i,
                )
            )
        }
    }

    private fun systemPrompt(bot: TeamBotRow, extra: String?): String = buildString {
        appendLine("You are \"${bot.name}\"${if (bot.role.isNotBlank()) " (${bot.role})" else ""}, a member of the user's Easy Dev team.")
        if (bot.personality.isNotBlank()) appendLine("Personality: ${bot.personality}")
        if (bot.instructions.isNotBlank()) appendLine("Instructions: ${bot.instructions}")
        if (bot.voice.isNotBlank()) appendLine("Voice/tone: ${bot.voice}")
        if (bot.memoryEnabled && bot.memory.isNotBlank()) {
            appendLine("Your long-term memory (use it, don't recite it):")
            appendLine(bot.memory.takeLast(4000))
        }
        appendLine("Reply in the user's language; default to Persian (فارسی) when ambiguous. Be helpful and concise unless asked for detail.")
        appendLine("If the user asks you to run a shell command or write a file, tell them to use /run <command> or /write <path> so it goes through approvals; never claim you executed something you did not.")
        if (!extra.isNullOrBlank()) appendLine(extra)
    }

    private fun quotaError(user: UserRow): String? {
        if (!config.zenEnabled) return "Zen gateway is disabled on this server (ZEN_ENABLED=false)"
        if (user.banned) return "account is banned"
        if (user.premium) return null
        val decision = deps.rateLimiter.tryAcquire("zen:user:${user.id}", config.zenQuotaRequestsPerMinute)
        if (!decision.allowed) return "Zen quota: max ${config.zenQuotaRequestsPerMinute} requests/minute, retry shortly"
        val (_, prompt, completion) = deps.db.usageSince(user.id, startOfUtcDayMs())
        if (prompt + completion >= config.zenQuotaTokensPerDay)
            return "Zen quota: daily token limit (${config.zenQuotaTokensPerDay}) reached, resets at UTC midnight"
        return null
    }

    /** One OpenAI-compatible call; returns content or null (try next candidate). */
    private suspend fun callOpenAi(
        baseUrl: String, model: String, key: String?, providerId: String,
        messages: List<Pair<String, String>>, timeoutMs: Long,
    ): Pair<String, Pair<Long, Long>?>? {
        val url = if (baseUrl.endsWith("/chat/completions")) baseUrl
            else baseUrl.trimEnd('/') + "/chat/completions"
        val payload = buildJsonObject {
            put("model", model); put("stream", false)
            putJsonArray("messages") {
                messages.forEach { (role, content) ->
                    add(buildJsonObject { put("role", role); put("content", content) })
                }
            }
        }
        return try {
            val resp = deps.client.post(url) {
                timeout {
                    connectTimeoutMillis = 10_000
                    requestTimeoutMillis = timeoutMs
                    socketTimeoutMillis = timeoutMs
                }
                header(HttpHeaders.ContentType, "application/json")
                header(HttpHeaders.Accept, "application/json")
                key?.takeIf { it.isNotBlank() }?.let { header(HttpHeaders.Authorization, "Bearer $it") }
                if (providerId == "anthropic") {
                    key?.takeIf { it.isNotBlank() }?.let { header("x-api-key", it) }
                    header("anthropic-version", "2023-06-01")
                }
                if (providerId == "openrouter") {
                    header("HTTP-Referer", config.publicBaseUrl ?: "https://easydev.local")
                    header("X-Title", "Easy Dev Team")
                }
                setBody(payload.toString())
            }
            val text = resp.bodyAsText()
            if (resp.status.value !in 200..299) {
                teamLog.info("team candidate failed provider={} model={} status={}", providerId, model, resp.status.value)
                null
            } else {
                extractChatContent(text)?.takeIf { it.isNotBlank() }?.let { it to extractUsage(text) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            teamLog.info("team candidate error provider={} model={} error={}", providerId, model, e.javaClass.simpleName)
            null
        }
    }

    suspend fun complete(
        user: UserRow, bot: TeamBotRow, extraSystem: String?,
        history: List<Pair<String, String>>, userText: String,
    ): TeamCompletion {
        val messages = listOf("system" to systemPrompt(bot, extraSystem)) +
            history.takeLast(20) + listOf("user" to userText)
        val engineRow = bot.engineId?.let { io { store.engine(user.id, it) } }
        if (bot.engineId != null && engineRow == null)
            return TeamCompletion.Err("موتور انتخاب‌شده پیدا نشد؛ از تنظیمات بات موتور دیگری انتخاب کن.")
        if (engineRow != null && !engineRow.enabled)
            return TeamCompletion.Err("موتور «${engineRow.name}» غیرفعال است.")
        val kind = (engineRow?.kind ?: bot.engine).lowercase()
        return when (kind) {
            "openai" -> {
                val endpoint = engineRow?.endpoint?.takeIf { it.isNotBlank() }
                    ?: return TeamCompletion.Err("برای موتور OpenAI باید یک Engine با endpoint بسازی و به بات وصلش کنی.")
                val model = engineRow.model?.takeIf { it.isNotBlank() } ?: bot.model.takeIf { it.isNotBlank() }
                    ?: return TeamCompletion.Err("مدل موتور OpenAI مشخص نیست.")
                val key = engineRow.keyEncrypted?.let {
                    runCatching { decryptToken(it, config.encryptionKey) }.getOrNull()
                }
                val result = callOpenAi(endpoint, model, key, "openai", messages, 60_000)
                if (result == null) TeamCompletion.Err("موتور «${engineRow.name}» جواب نداد (endpoint/کلید/مدل را بررسی کن).")
                else TeamCompletion.Ok(result.first)
            }
            "cli" -> completeViaCli(user, bot, engineRow, messages)
            "acp" -> TeamCompletion.Err(
                "موتور ACP هنوز به‌صورت کامل پیاده نشده؛ فعلاً Zen یا OpenAI یا CLI را انتخاب کن."
            )
            else -> completeViaZen(user, bot, engineRow, messages)
        }
    }

    private suspend fun completeViaZen(
        user: UserRow, bot: TeamBotRow, engineRow: TeamEngineRow?,
        messages: List<Pair<String, String>>,
    ): TeamCompletion {
        io { quotaError(user) }?.let { return TeamCompletion.Err(it) }
        val requested = engineRow?.model?.takeIf { it.isNotBlank() }
            ?: bot.model.takeIf { it.isNotBlank() } ?: "auto"
        val userKeys = userProviderKeys(deps, user.id)
        val short = aliasShort(requested)
        val localModels = deps.discovery.models()
        val localAliases = resolveLocalAliases(localModels)
        val localForAlias = when (short) {
            "code", "reasoning" -> localAliases.code
            "vision" -> localAliases.vision ?: localAliases.general
            else -> localAliases.general
        }
        val candidates: List<Candidate> = when {
            requested.startsWith("local/") -> listOfNotNull(
                deps.localCandidate(requested.removePrefix("local/").takeIf { it in localModels } ?: localForAlias)
            )
            deps.demoOffline -> listOfNotNull(deps.localCandidate(localForAlias))
            short != null -> deps.pool.candidatesFor(if (short == "auto") "fast" else short, userKeys)
                .filter { !(it.providerId == "ollama" && !it.ownKey) } +
                listOfNotNull(deps.localCandidate(localForAlias))
            else -> deps.pool.candidatesForModel(requested, userKeys)
                .ifEmpty { deps.pool.candidatesFor("fast", userKeys) } +
                listOfNotNull(deps.localCandidate(localForAlias))
        }.distinctBy { Triple(it.providerId, it.model, it.local) }
        if (candidates.isEmpty())
            return TeamCompletion.Err("هیچ ارائه‌دهنده‌ای برای مدل «$requested» تنظیم نشده (Zen/Connect AI را بررسی کن).")
        val promptChars = messages.sumOf { it.second.length }
        for (candidate in candidates) {
            var queueHeld = false
            if (candidate.local) {
                queueHeld = deps.localQueue.acquire(waitMs = 30_000)
                if (!queueHeld) continue
            }
            try {
                val result = callOpenAi(
                    candidate.baseUrl, candidate.model, candidate.key, candidate.providerId,
                    messages, if (candidate.local) 300_000 else deps.candidateTimeoutMs,
                )
                if (result != null) {
                    val usage = result.second
                    io {
                        deps.db.recordUsage(
                            user.id, "chat", requested, candidate.providerId, candidate.model,
                            usage?.first ?: (promptChars / 4).toLong().coerceAtLeast(1),
                            usage?.second ?: (result.first.length / 4).toLong().coerceAtLeast(1),
                        )
                    }
                    return TeamCompletion.Ok(result.first)
                }
            } finally {
                if (queueHeld) deps.localQueue.release()
            }
        }
        io { deps.db.recordUsage(user.id, "chat", requested, null, null, 0, 0, status = "error") }
        return TeamCompletion.Err("همه‌ی ارائه‌دهنده‌های Zen برای «$requested» خطا دادند؛ کمی بعد دوباره تلاش کن.")
    }

    private suspend fun completeViaCli(
        user: UserRow, bot: TeamBotRow, engineRow: TeamEngineRow?,
        messages: List<Pair<String, String>>,
    ): TeamCompletion {
        val command = engineRow?.command?.takeIf { it.isNotBlank() }
            ?: return TeamCompletion.Err("برای موتور CLI باید یک Engine با command بسازی.")
        if (bot.approvalLevel != "full")
            return TeamCompletion.Err("موتور CLI فقط با سطح تأیید «full» اجرا می‌شود (اجرای برنامه روی سرور است).")
        if (!terminalEnabled(config.env))
            return TeamCompletion.Err("اجرای برنامه روی سرور غیرفعال است (TERMINAL_ENABLED=false).")
        val prompt = messages.joinToString("\n\n") { (role, content) -> "[$role]\n$content" }
        return withContext(Dispatchers.IO) {
            try {
                val sandbox = botSandbox(deps, user.id, bot.id).apply { mkdirs() }
                val proc = ProcessBuilder(listOf(command) + (engineRow.args))
                    .directory(sandbox)
                    .apply {
                        environment().clear()
                        environment()["PATH"] = config.env["PATH"] ?: System.getenv("PATH")
                            ?: "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
                        environment()["HOME"] = sandbox.absolutePath
                        environment()["LANG"] = "C.UTF-8"
                    }
                    .redirectErrorStream(true)
                    .start()
                val out = StringBuilder()
                val reader = Thread {
                    proc.inputStream.bufferedReader().forEachLine { line ->
                        synchronized(out) { if (out.length < TEAM_RESULT_CHARS * 2) out.appendLine(line) }
                    }
                }.apply { isDaemon = true; start() }
                proc.outputStream.use { it.write(prompt.toByteArray(Charsets.UTF_8)) }
                val finished = proc.waitFor(60, TimeUnit.SECONDS)
                if (!finished) {
                    runCatching { proc.descendants().forEach { it.destroyForcibly() } }
                    proc.destroyForcibly()
                    return@withContext TeamCompletion.Err("موتور CLI در ۶۰ ثانیه جواب نداد و متوقف شد.")
                }
                reader.join(2_000)
                val text = synchronized(out) { out.toString() }.trim()
                if (text.isBlank()) TeamCompletion.Err("موتور CLI خروجی نداد (exit=${proc.exitValue()}).")
                else TeamCompletion.Ok(text.take(TEAM_RESULT_CHARS * 2))
            } catch (e: Exception) {
                TeamCompletion.Err("اجرای موتور CLI نشد: ${e.javaClass.simpleName}")
            }
        }
    }

    /** Append a compact exchange summary to bot memory (when enabled). */
    fun appendMemorySummary(bot: TeamBotRow, userText: String, assistantText: String) {
        if (!bot.memoryEnabled) return
        val date = Instant.now().atZone(TEAM_ZONE).toLocalDate().toString()
        val line = "- [$date] کاربر: ${userText.replace("\n", " ").take(160)} → ${bot.name}: " +
            assistantText.replace("\n", " ").take(160)
        val fresh = store.bot(bot.userId, bot.id) ?: return
        val memory = (fresh.memory.trimEnd() + "\n" + line).trim().takeLast(20_000)
        store.updateBot(fresh.copy(memory = memory, updatedAt = System.currentTimeMillis()))
    }

    fun newMessage(
        userId: Long, botId: String?, channelId: String?, role: String,
        content: String, authorBotId: String? = null,
    ): TeamMessageRow {
        val m = TeamMessageRow(
            UUID.randomUUID().toString(), userId, botId, channelId, role,
            content.take(TEAM_MAX_CONTENT * 2), authorBotId, System.currentTimeMillis(),
        )
        store.insertMessage(m)
        return m
    }

    /** Execute an approved action in the bot sandbox; returns result text. */
    suspend fun executeApproval(user: UserRow, bot: TeamBotRow, approval: TeamApprovalRow): String {
        val sandbox = botSandbox(deps, user.id, bot.id).apply { mkdirs() }
        return when (approval.kind) {
            "write" -> {
                val path = approval.path ?: throw TeamValidation("path is required")
                val target = resolveSandboxPath(sandbox, path)
                    ?: throw TeamValidation("path escapes the bot workspace")
                val bytes = (approval.content ?: "").toByteArray(Charsets.UTF_8)
                if (bytes.size > TEAM_MAX_WRITE_BYTES) throw TeamValidation("content too large")
                withContext(Dispatchers.IO) {
                    target.parentFile?.mkdirs()
                    target.writeBytes(bytes)
                }
                "فایل `${target.relativeTo(sandbox).path}` نوشته شد (${bytes.size} بایت)."
            }
            else -> { // run | terminal
                if (!terminalEnabled(config.env))
                    throw TeamValidation("terminal is disabled (TERMINAL_ENABLED=false)")
                val command = approval.command?.takeIf { it.isNotBlank() }
                    ?: throw TeamValidation("command is required")
                val result = runTerminalCommand(sandbox, command, 30_000, config.env)
                buildString {
                    appendLine("```")
                    append((result.stdout + result.stderr).take(TEAM_RESULT_CHARS - 200))
                    appendLine("```")
                    append("exit=${result.exitCode ?: "timeout"} · ${result.durationMs}ms")
                    if (result.timedOut) append(" · timed out")
                    if (result.truncated) append(" · output truncated")
                }
            }
        }
    }

    /** Run one trigger now (manual/webhook/scheduler). Null if already running. */
    suspend fun runTrigger(trigger: TeamTriggerRow, extraPrompt: String? = null): TeamRunRow? {
        if (!runningTriggers.add(trigger.id)) return null
        val now = System.currentTimeMillis()
        val run = TeamRunRow(
            UUID.randomUUID().toString(), trigger.userId, trigger.id, trigger.botId,
            "running", null, null, now, null, now,
        )
        try {
            io { store.insertRun(run) }
            val user = io { deps.db.userById(trigger.userId) }
            val bot = io { store.bot(trigger.userId, trigger.botId) }
            if (user == null || bot == null) {
                io { store.finishRun(run.id, "failed", null, "bot or user not found") }
                return run.copy(status = "failed", error = "bot or user not found", finishedAt = System.currentTimeMillis())
            }
            val prompt = buildString {
                append(trigger.prompt)
                if (!extraPrompt.isNullOrBlank()) {
                    if (isNotEmpty()) append("\n\n")
                    append(extraPrompt.take(4000))
                }
            }.ifBlank { "وظیفه‌ی زمان‌بندی‌شده «${trigger.name}» را انجام بده و نتیجه را گزارش کن." }
            io { newMessage(user.id, bot.id, null, "user", "⏰ ${trigger.name}\n$prompt") }
            val history = io { store.botMessages(user.id, bot.id, 20) }
                .dropLast(1).map { it.role to it.content }
            val completion = complete(
                user, bot,
                "This is an automated routine run (\"${trigger.name}\"). Do the task and report the result directly.",
                history, prompt,
            )
            return when (completion) {
                is TeamCompletion.Ok -> {
                    io {
                        newMessage(user.id, bot.id, null, "assistant", completion.text, authorBotId = bot.id)
                        store.touchBot(user.id, bot.id, unreadDelta = 1)
                        store.finishRun(run.id, "completed", completion.text, null)
                    }
                    run.copy(status = "completed", output = completion.text.take(TEAM_RESULT_CHARS), finishedAt = System.currentTimeMillis())
                }
                is TeamCompletion.Err -> {
                    io {
                        newMessage(user.id, bot.id, null, "assistant", "خطا: ${completion.message}", authorBotId = bot.id)
                        store.touchBot(user.id, bot.id, unreadDelta = 1)
                        store.finishRun(run.id, "failed", null, completion.message)
                    }
                    run.copy(status = "failed", error = completion.message, finishedAt = System.currentTimeMillis())
                }
            }
        } finally {
            runningTriggers.remove(trigger.id)
        }
    }
}

// ---- apps catalog ----

private data class TeamAppDef(
    val id: String, val name: String, val emoji: String, val description: String,
    val authType: String, val oauthProvider: String? = null,
)
private val TEAM_APPS = listOf(
    TeamAppDef("gmail", "Gmail", "mail", "خواندن و ارسال ایمیل با حساب گوگل", "oauth", "google"),
    TeamAppDef("slack", "Slack", "chat", "پیام و کانال‌های Slack با Bot Token", "api_key"),
    TeamAppDef("github", "GitHub", "git", "ریپو، ایشو و PR با OAuth یا توکن", "oauth", "github"),
    TeamAppDef("notion", "Notion", "file", "صفحه‌ها و دیتابیس‌های Notion با Integration Token", "api_key"),
    TeamAppDef("linear", "Linear", "layers", "ایشوها و پروژه‌های Linear با API Key", "api_key"),
    TeamAppDef("composio", "Composio", "puzzle", "اتصال به ابزارهای Composio با API Key", "api_key"),
    TeamAppDef("mcp", "MCP", "plug", "سرور MCP سفارشی (URL یا دستور)", "url"),
)

private fun teamAppsJson(deps: ZenDeps, service: TeamService, user: UserRow): List<JsonObject> {
    val configs = service.store.appConfigs(user.id)
    val providerRows = deps.db.listProviderKeys(user.id).filter { it.status == "connected" }
    val mcpItems = deps.db.customCatalog(user.id, "mcp").filter { it.enabled }
    return TEAM_APPS.map { app ->
        var connected = false
        var status = "not_connected"
        var source: String? = null
        var note: String? = null
        when {
            app.id in configs -> { connected = true; status = "connected"; source = "team" }
            app.id == "github" && providerRows.any { it.provider == "github" } -> {
                connected = true; status = "connected"; source = "connect_ai"
                note = "GitHub linked via Connect AI (Models token / OAuth)."
            }
            app.id == "gmail" && (user.googleSub != null || providerRows.any { it.provider in setOf("google", "gemini") }) -> {
                status = "oauth_required"; source = "connect_ai"
                note = "Google account is linked, but Gmail scopes were not granted yet; connect Gmail to grant them."
            }
            app.id == "mcp" && mcpItems.isNotEmpty() -> {
                connected = true; status = "connected"; source = "custom_mcp"
                note = "${mcpItems.size} custom MCP server(s) configured."
            }
            app.oauthProvider != null -> status = "oauth_required"
        }
        buildJsonObject {
            put("id", app.id); put("name", app.name); put("emoji", app.emoji)
            put("description", app.description); put("authType", app.authType)
            put("connected", connected); put("status", status)
            putNullableStr(this, "source", source); putNullableStr(this, "note", note)
            put("oauthConfigured", app.oauthProvider?.let { oauthConfigured(deps.config, it) } ?: false)
            configs[app.id]?.let { put("connectedAt", it) }
        }
    }
}

// ---- input parsing (create/patch/import share validation) ----

private fun botFromBody(
    service: TeamService, userId: Long, body: JsonObject, existing: TeamBotRow?,
): TeamBotRow {
    val now = System.currentTimeMillis()
    fun str(key: String, current: String, max: Int): String =
        if (body.has(key)) cleanStr(body.str(key), max, key) else current
    val name = str("name", existing?.name ?: "", 80)
    if (name.isBlank()) throw TeamValidation("name is required")
    val engineId = when {
        body.containsKey("engineId") -> body.str("engineId")?.trim()?.takeIf { it.isNotEmpty() }
        else -> existing?.engineId
    }
    if (engineId != null && service.store.engine(userId, engineId) == null)
        throw TeamValidation("engineId not found")
    val unread = body.int("unread") ?: existing?.unread ?: 0
    if (unread !in 0..100_000) throw TeamValidation("unread out of range")
    return TeamBotRow(
        id = existing?.id ?: UUID.randomUUID().toString(), userId = userId, name = name,
        emoji = str("emoji", existing?.emoji ?: "bot", 16).ifBlank { "bot" },
        role = str("role", existing?.role ?: "", 200),
        personality = str("personality", existing?.personality ?: "", 8000),
        instructions = str("instructions", existing?.instructions ?: "", 8000),
        model = str("model", existing?.model ?: "auto", 200).ifBlank { "auto" },
        engine = if (body.has("engine")) requireEnum(body.str("engine") ?: "", setOf("zen", "openai", "acp", "cli"), "engine")
            else existing?.engine ?: "zen",
        engineId = engineId,
        approvalLevel = if (body.has("approvalLevel"))
            requireEnum(body.str("approvalLevel") ?: "", setOf("ask", "auto", "full"), "approvalLevel")
            else existing?.approvalLevel ?: "ask",
        computer = if (body.has("computer"))
            requireEnum(body.str("computer") ?: "", setOf("server", "none", "local"), "computer")
            else existing?.computer ?: "server",
        voice = str("voice", existing?.voice ?: "", 80),
        memoryEnabled = body.bool("memoryEnabled") ?: existing?.memoryEnabled ?: true,
        memory = if (body.has("memory")) cleanStr(body.str("memory"), 20_000, "memory") else existing?.memory ?: "",
        pinned = body.bool("pinned") ?: existing?.pinned ?: false,
        unread = unread,
        hidden = body.bool("hidden") ?: existing?.hidden ?: false,
        createdAt = existing?.createdAt ?: now, updatedAt = now,
    )
}

private fun channelFromBody(
    service: TeamService, userId: Long, body: JsonObject, existing: TeamChannelRow?,
): TeamChannelRow {
    val now = System.currentTimeMillis()
    val name = if (body.has("name")) cleanStr(body.str("name"), 80, "name") else existing?.name ?: ""
    if (name.isBlank()) throw TeamValidation("name is required")
    val memberIds = (body.strList("memberIds") ?: existing?.memberIds ?: emptyList()).distinct()
    if (memberIds.size > 50) throw TeamValidation("too many members (max 50)")
    val botIds = service.store.bots(userId).map { it.id }.toSet()
    val unknown = memberIds.filter { it !in botIds }
    if (unknown.isNotEmpty()) throw TeamValidation("memberIds contains unknown bots")
    val leadBotId = when {
        body.containsKey("leadBotId") -> body.str("leadBotId")?.trim()?.takeIf { it.isNotEmpty() }
        else -> existing?.leadBotId
    }
    if (leadBotId != null && leadBotId !in memberIds)
        throw TeamValidation("leadBotId must be a channel member")
    return TeamChannelRow(
        id = existing?.id ?: UUID.randomUUID().toString(), userId = userId, name = name,
        instructions = if (body.has("instructions")) cleanStr(body.str("instructions"), 8000, "instructions")
            else existing?.instructions ?: "",
        memberIds = memberIds,
        responder = if (body.has("responder"))
            requireEnum(body.str("responder") ?: "", setOf("auto", "lead", "mention"), "responder")
            else existing?.responder ?: "auto",
        leadBotId = leadBotId ?: memberIds.firstOrNull(),
        createdAt = existing?.createdAt ?: now, updatedAt = now,
    )
}

private fun triggerFromBody(
    service: TeamService, userId: Long, body: JsonObject, existing: TeamTriggerRow?,
    forcePaused: Boolean = false,
): TeamTriggerRow {
    val now = System.currentTimeMillis()
    val name = if (body.has("name")) cleanStr(body.str("name"), 120, "name") else existing?.name ?: ""
    if (name.isBlank()) throw TeamValidation("name is required")
    val botId = if (body.has("botId")) body.str("botId")?.trim().orEmpty() else existing?.botId ?: ""
    if (botId.isBlank() || service.store.bot(userId, botId) == null)
        throw TeamValidation("botId must reference one of your bots")
    val kind = if (body.has("kind"))
        requireEnum(body.str("kind") ?: "", setOf("schedule", "webhook", "app_event"), "kind")
        else existing?.kind ?: "schedule"
    val interval = when {
        body.containsKey("intervalMinutes") -> body.int("intervalMinutes")
        else -> existing?.intervalMinutes
    }
    if (interval != null && interval !in 1..(60 * 24 * 31))
        throw TeamValidation("intervalMinutes must be 1..${60 * 24 * 31}")
    val weekdays = (body.intList("weekdays") ?: existing?.weekdays ?: emptyList()).distinct().sorted()
    if (weekdays.any { it !in 1..7 }) throw TeamValidation("weekdays must be ISO 1 (Mon) .. 7 (Sun)")
    val time = when {
        body.containsKey("time") -> body.str("time")?.trim()?.takeIf { it.isNotEmpty() }
        else -> existing?.time
    }
    if (time != null && parseTeamTime(time) == null)
        throw TeamValidation("time must be HH:mm (24h, Asia/Tehran)")
    if (kind == "schedule" && interval == null && time == null)
        throw TeamValidation("schedule triggers need intervalMinutes or time (+weekdays)")
    val enabled = if (forcePaused) false else body.bool("enabled") ?: existing?.enabled ?: true
    return TeamTriggerRow(
        id = existing?.id ?: UUID.randomUUID().toString(), userId = userId, botId = botId,
        name = name, kind = kind,
        prompt = if (body.has("prompt")) cleanStr(body.str("prompt"), 8000, "prompt") else existing?.prompt ?: "",
        intervalMinutes = interval, weekdays = weekdays, time = time, enabled = enabled,
        nextRunAt = if (enabled) nextTeamRunAt(kind, interval, weekdays, time, now) else null,
        lastRunAt = existing?.lastRunAt, secretHash = existing?.secretHash,
        createdAt = existing?.createdAt ?: now, updatedAt = now,
    )
}

private fun validEngineEndpoint(raw: String?): String? {
    val url = raw?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: return null
    if (url.length > 500) throw TeamValidation("endpoint too long")
    val uri = runCatching { URI(url) }.getOrNull() ?: throw TeamValidation("endpoint is not a valid URL")
    val host = uri.host?.lowercase() ?: throw TeamValidation("endpoint must have a host")
    if (uri.userInfo != null) throw TeamValidation("endpoint must not contain credentials")
    val loopback = host == "localhost" || host == "127.0.0.1" || host == "::1"
    if (uri.scheme == "http" && !loopback) throw TeamValidation("endpoint must be https (http only for localhost)")
    if (uri.scheme != "http" && uri.scheme != "https") throw TeamValidation("endpoint must be http(s)")
    // Block literal private/link-local IPs (SSRF); DNS names are the user's
    // own configured endpoint, same trust level as Connect AI custom base URLs.
    val octets = host.split(".").mapNotNull { it.toIntOrNull() }
    if (octets.size == 4 && !loopback) {
        val (a, b) = octets[0] to octets[1]
        if (a == 10 || a == 0 || (a == 172 && b in 16..31) || (a == 192 && b == 168) ||
            (a == 169 && b == 254) || a >= 224
        ) throw TeamValidation("endpoint host is a private/reserved IP")
    }
    return url
}

private fun engineFromBody(
    deps: ZenDeps, userId: Long, body: JsonObject, existing: TeamEngineRow?,
): TeamEngineRow {
    val now = System.currentTimeMillis()
    val name = if (body.has("name")) cleanStr(body.str("name"), 80, "name") else existing?.name ?: ""
    if (name.isBlank()) throw TeamValidation("name is required")
    val kind = if (body.has("kind"))
        requireEnum(body.str("kind") ?: "", setOf("zen", "openai", "acp", "cli"), "kind")
        else existing?.kind ?: "zen"
    val endpoint = when {
        body.containsKey("endpoint") -> validEngineEndpoint(body.str("endpoint"))
        else -> existing?.endpoint
    }
    if (kind == "openai" && endpoint == null) throw TeamValidation("openai engines need an endpoint")
    val command = when {
        body.containsKey("command") -> cleanStr(body.str("command"), 500, "command").takeIf { it.isNotEmpty() }
        else -> existing?.command
    }
    if ((kind == "cli" || kind == "acp") && command == null)
        throw TeamValidation("$kind engines need a command")
    val args = body.strList("args") ?: existing?.args ?: emptyList()
    if (args.size > 32 || args.any { it.length > 500 }) throw TeamValidation("args too large")
    // apiKey: absent = keep, "" = clear, value = replace (encrypted, never returned)
    val keyRaw = body.str("apiKey") ?: body.str("key")
    val keyEncrypted = when {
        keyRaw == null -> existing?.keyEncrypted
        keyRaw.isBlank() -> null
        else -> {
            if (keyRaw.length > 2000) throw TeamValidation("apiKey too long")
            encryptToken(keyRaw.trim(), deps.config.encryptionKey)
        }
    }
    return TeamEngineRow(
        id = existing?.id ?: UUID.randomUUID().toString(), userId = userId, name = name, kind = kind,
        endpoint = endpoint,
        model = when {
            body.containsKey("model") -> cleanStr(body.str("model"), 200, "model").takeIf { it.isNotEmpty() }
            else -> existing?.model
        },
        command = command, args = args, keyEncrypted = keyEncrypted,
        enabled = body.bool("enabled") ?: existing?.enabled ?: true,
        createdAt = existing?.createdAt ?: now, updatedAt = now,
    )
}

// ---- channel responder picking ----

private val TEAM_KEYWORDS: List<Pair<List<String>, List<String>>> = listOf(
    listOf("کد", "برنامه", "باگ", "code", "bug", "debug", "api", "فانکشن", "اسکریپت") to listOf("coder", "برنامه", "کد"),
    listOf("تحقیق", "منبع", "research", "بررسی", "مقایسه", "آمار") to listOf("research", "تحقیق"),
    listOf("بنویس", "متن", "write", "ویرایش", "کپشن", "مقاله", "شعر") to listOf("writer", "نویسنده", "متن"),
    listOf("برنامه‌ریزی", "اولویت", "plan", "هماهنگ", "کارها", "تصمیم") to listOf("chief", "هماهنگ", "مدیر"),
)

internal fun pickChannelResponder(
    channel: TeamChannelRow, members: List<TeamBotRow>, content: String,
): TeamBotRow? {
    if (members.isEmpty()) return null
    val lower = content.lowercase()
    // Explicit @Name mention wins in every mode.
    members.firstOrNull { lower.contains("@" + it.name.lowercase()) }?.let { return it }
    val lead = members.firstOrNull { it.id == channel.leadBotId } ?: members.first()
    return when (channel.responder) {
        "mention" -> null
        "lead" -> lead
        else -> { // auto: keyword overlap with name/role/instructions, lead breaks ties
            val tokens = lower.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 2 }.toSet()
            fun score(bot: TeamBotRow): Int {
                val hay = "${bot.name} ${bot.role} ${bot.personality} ${bot.instructions}".lowercase()
                var s = tokens.count { it in hay }
                for ((triggers, targets) in TEAM_KEYWORDS) {
                    if (triggers.any { it in lower } && targets.any { it in hay }) s += 3
                }
                if (bot.id == lead.id) s += 1
                return s
            }
            members.maxByOrNull { score(it) } ?: lead
        }
    }
}

// ---- export / import (markdown, no secrets) ----

private fun teamExportMarkdown(service: TeamService, userId: Long): String {
    val bots = service.store.bots(userId)
    val botName = bots.associate { it.id to it.name }
    return buildString {
        appendLine("# Easy Dev Team")
        appendLine()
        appendLine("<!-- Exported from Easy Dev Team. Secrets/keys are never included; routines import paused. -->")
        for (bot in bots) {
            appendLine()
            appendLine("## Bot: ${bot.name}")
            appendLine("- icon: ${bot.emoji}")
            appendLine("- role: ${bot.role}")
            appendLine("- model: ${bot.model}")
            appendLine("- engine: ${bot.engine}")
            appendLine("- approvalLevel: ${bot.approvalLevel}")
            appendLine("- computer: ${bot.computer}")
            appendLine("- voice: ${bot.voice}")
            appendLine("- memoryEnabled: ${bot.memoryEnabled}")
            appendLine("- pinned: ${bot.pinned}")
            appendLine("- hidden: ${bot.hidden}")
            appendLine()
            appendLine("### Personality")
            appendLine(bot.personality)
            appendLine()
            appendLine("### Instructions")
            appendLine(bot.instructions)
            if (bot.memory.isNotBlank()) {
                appendLine()
                appendLine("### Memory")
                appendLine(bot.memory)
            }
        }
        for (engine in service.store.engines(userId)) {
            appendLine()
            appendLine("## Engine: ${engine.name}")
            appendLine("- kind: ${engine.kind}")
            engine.endpoint?.let { appendLine("- endpoint: $it") }
            engine.model?.let { appendLine("- model: $it") }
            engine.command?.let { appendLine("- command: $it") }
            if (engine.args.isNotEmpty()) appendLine("- args: ${engine.args.joinToString(", ")}")
            appendLine("- enabled: ${engine.enabled}")
        }
        for (channel in service.store.channels(userId)) {
            appendLine()
            appendLine("## Channel: ${channel.name}")
            appendLine("- responder: ${channel.responder}")
            channel.leadBotId?.let { botName[it]?.let { n -> appendLine("- lead: $n") } }
            appendLine("- members: ${channel.memberIds.mapNotNull { botName[it] }.joinToString(", ")}")
            appendLine()
            appendLine("### Instructions")
            appendLine(channel.instructions)
        }
        for (trigger in service.store.triggers(userId)) {
            appendLine()
            appendLine("## Routine: ${trigger.name}")
            botName[trigger.botId]?.let { appendLine("- bot: $it") }
            appendLine("- kind: ${trigger.kind}")
            trigger.intervalMinutes?.let { appendLine("- intervalMinutes: $it") }
            if (trigger.weekdays.isNotEmpty()) appendLine("- weekdays: ${trigger.weekdays.joinToString(",")}")
            trigger.time?.let { appendLine("- time: $it") }
            appendLine()
            appendLine("### Prompt")
            appendLine(trigger.prompt)
        }
    }
}

internal data class ImportSection(
    val type: String, val title: String,
    val fields: Map<String, String>, val blocks: Map<String, String>,
)

/** Parse our export format; also simple YAML-ish bot lists as a fallback. */
internal fun parseTeamImport(markdown: String): List<ImportSection> {
    val sections = mutableListOf<ImportSection>()
    var type: String? = null
    var title = ""
    var fields = linkedMapOf<String, String>()
    var blocks = linkedMapOf<String, String>()
    var blockName: String? = null
    var blockText = StringBuilder()
    fun flushBlock() {
        blockName?.let { blocks[it.lowercase()] = blockText.toString().trim() }
        blockName = null; blockText = StringBuilder()
    }
    fun flushSection() {
        flushBlock()
        type?.let { sections += ImportSection(it, title, fields.toMap(), blocks.toMap()) }
        type = null; fields = linkedMapOf(); blocks = linkedMapOf()
    }
    for (line in markdown.lines()) {
        val sectionMatch = Regex("""^##\s+(Bot|Channel|Routine|Trigger|Engine)\s*:\s*(.+)$""", RegexOption.IGNORE_CASE)
            .matchEntire(line.trim())
        val blockMatch = Regex("""^###\s+(.+)$""").matchEntire(line.trim())
        val fieldMatch = Regex("""^-\s+([A-Za-z][\w]*)\s*:\s*(.*)$""").matchEntire(line.trim())
        when {
            sectionMatch != null -> {
                flushSection()
                type = sectionMatch.groupValues[1].lowercase()
                title = sectionMatch.groupValues[2].trim()
            }
            type != null && blockMatch != null -> {
                flushBlock()
                blockName = blockMatch.groupValues[1].trim()
            }
            type != null && blockName == null && fieldMatch != null ->
                fields[fieldMatch.groupValues[1]] = fieldMatch.groupValues[2].trim()
            type != null && blockName != null -> blockText.appendLine(line)
        }
    }
    flushSection()
    if (sections.isNotEmpty()) return sections
    // YAML-ish fallback: list items like
    //   - name: Foo
    //     role: helper
    //     instructions: do things
    val bots = mutableListOf<ImportSection>()
    var current: LinkedHashMap<String, String>? = null
    fun flushYaml() {
        current?.let { f ->
            val name = f["name"]?.takeIf { it.isNotBlank() } ?: return@let
            bots += ImportSection("bot", name, f.toMap(), emptyMap())
        }
        current = null
    }
    for (line in markdown.lines()) {
        val item = Regex("""^-\s+name\s*:\s*(.+)$""").matchEntire(line.trim())
        val kv = Regex("""^([A-Za-z][\w]*)\s*:\s*(.*)$""").matchEntire(line.trim())
        when {
            item != null -> { flushYaml(); current = linkedMapOf("name" to item.groupValues[1].trim().trim('"', '\'')) }
            current != null && kv != null ->
                current!![kv.groupValues[1]] = kv.groupValues[2].trim().trim('"', '\'')
            line.trim() == "---" -> flushYaml()
        }
    }
    flushYaml()
    return bots
}

// ---- routes ----

fun Route.teamRoutes(deps: ZenDeps) {
    val config = deps.config
    val service = TeamService(deps)
    val store = service.store

    // Scheduler: due schedule-triggers run in the background; overlap is
    // skipped via claim (next_run_at advance) + the in-flight set.
    val schedulerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val intervalMs = config.env["TEAM_SCHEDULER_INTERVAL_MS"]?.toLongOrNull()?.coerceIn(200, 300_000) ?: 15_000L
    if (config.env["TEAM_SCHEDULER_ENABLED"]?.lowercase() !in setOf("false", "0", "no", "off")) {
        schedulerScope.launch {
            while (isActive) {
                runCatching {
                    val now = System.currentTimeMillis()
                    for (trigger in store.dueTriggers(now)) {
                        val expected = trigger.nextRunAt ?: continue
                        val newNext = nextTeamRunAt(
                            trigger.kind, trigger.intervalMinutes, trigger.weekdays, trigger.time, now,
                        )
                        if (store.claimTrigger(trigger.id, expected, newNext, now)) {
                            launch {
                                runCatching { service.runTrigger(trigger.copy(nextRunAt = newNext, lastRunAt = now)) }
                                    .onFailure { teamLog.warn("scheduled trigger {} failed: {}", trigger.id, it.message) }
                            }
                        }
                    }
                }.onFailure { teamLog.warn("team scheduler tick failed: {}", it.message) }
                delay(intervalMs)
            }
        }
    }
    environment?.monitor?.subscribe(ApplicationStopped) { schedulerScope.cancel() }

    suspend fun ApplicationCall.requireTeamUser(): UserRow? {
        val uid = userId()
        val user = uid?.let { io { deps.db.userById(it) } }
        if (user == null) {
            respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized: send a JWT access token")
            return null
        }
        if (user.banned) {
            respondError(HttpStatusCode.Forbidden, "banned", "account is banned")
            return null
        }
        return user
    }
    suspend fun ApplicationCall.jsonBody(required: Boolean = true): JsonObject? {
        val raw = runCatching { receiveText() }.getOrNull().orEmpty()
        if (raw.isBlank()) {
            if (required) {
                respondError(HttpStatusCode.BadRequest, "bad_request", "expected JSON object body")
                return null
            }
            return JsonObject(emptyMap())
        }
        val parsed = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()
        if (parsed == null) respondError(HttpStatusCode.BadRequest, "bad_request", "expected JSON object body")
        return parsed
    }
    suspend fun ApplicationCall.respondJson(obj: JsonObject, status: HttpStatusCode = HttpStatusCode.OK) =
        respondText(obj.toString(), ContentType.Application.Json, status)
    suspend fun ApplicationCall.validationError(e: TeamValidation) =
        respondError(HttpStatusCode.BadRequest, "validation_error", e.message ?: "invalid input")
    suspend fun ApplicationCall.notFound(what: String) =
        respondError(HttpStatusCode.NotFound, "${what}_not_found", "$what not found")

    fun bootstrap(user: UserRow): JsonObject = buildJsonObject {
        putJsonArray("bots") { store.bots(user.id).forEach { add(it.toJson()) } }
        putJsonArray("channels") { store.channels(user.id).forEach { add(it.toJson()) } }
        putJsonArray("triggers") { store.triggers(user.id).forEach { add(it.toJson()) } }
        putJsonArray("runs") { store.runs(user.id).forEach { add(it.toJson()) } }
        putJsonArray("approvals") { store.approvals(user.id).forEach { add(it.toJson()) } }
        putJsonArray("engines") { store.engines(user.id).forEach { add(it.toJson()) } }
        putJsonArray("apps") { teamAppsJson(deps, service, user).forEach { add(it) } }
    }

    /** Shared bot-chat: plain message -> model; /run & /write -> approval flow. */
    suspend fun botChat(user: UserRow, bot: TeamBotRow, content: String): JsonObject {
        val userMsg = io { service.newMessage(user.id, bot.id, null, "user", content) }
        val trimmed = content.trim()
        val action: Triple<String, String?, String?>? = when {
            trimmed.startsWith("/run ") || trimmed == "/run" ->
                Triple("run", trimmed.removePrefix("/run").trim(), null)
            trimmed.startsWith("/write ") -> {
                val firstLine = trimmed.lineSequence().first()
                val path = firstLine.removePrefix("/write").trim()
                val fileContent = trimmed.substring(firstLine.length).removePrefix("\n")
                Triple("write", path, fileContent)
            }
            else -> null
        }
        if (action != null) {
            val (kind, arg, fileContent) = action
            if (kind == "run" && arg.isNullOrBlank()) throw TeamValidation("usage: /run <command>")
            if (kind == "write") {
                if (arg.isNullOrBlank()) throw TeamValidation("usage: /write <path>\\n<content>")
                val sandbox = botSandbox(deps, user.id, bot.id)
                if (resolveSandboxPath(sandbox, arg) == null)
                    throw TeamValidation("path escapes the bot workspace")
                if ((fileContent ?: "").toByteArray(Charsets.UTF_8).size > TEAM_MAX_WRITE_BYTES)
                    throw TeamValidation("content too large (max $TEAM_MAX_WRITE_BYTES bytes)")
            }
            if (bot.computer != "server") {
                val note = io {
                    service.newMessage(
                        user.id, bot.id, null, "assistant",
                        "کامپیوتر این بات روی «${bot.computer}» است؛ برای اجرا computer را روی server بگذار.",
                        authorBotId = bot.id,
                    )
                }
                return buildJsonObject {
                    putJsonArray("messages") { add(userMsg.toJson()); add(note.toJson(bot.name)) }
                }
            }
            val approval = TeamApprovalRow(
                UUID.randomUUID().toString(), user.id, bot.id, kind,
                command = if (kind == "run") arg else null,
                path = if (kind == "write") arg else null,
                content = if (kind == "write") fileContent else null,
                status = "pending", result = null,
                createdAt = System.currentTimeMillis(), decidedAt = null,
            )
            if (bot.approvalLevel == "full") {
                val result = runCatching { service.executeApproval(user, bot, approval) }
                    .getOrElse { "اجرا نشد: ${it.message}" }
                val done = approval.copy(status = "executed", result = result, decidedAt = System.currentTimeMillis())
                val assistant = io {
                    store.insertApproval(done)
                    service.newMessage(user.id, bot.id, null, "assistant", result, authorBotId = bot.id)
                }
                return buildJsonObject {
                    putJsonArray("messages") { add(userMsg.toJson()); add(assistant.toJson(bot.name)) }
                    put("approval", done.toJson())
                }
            }
            val assistant = io {
                store.insertApproval(approval)
                service.newMessage(
                    user.id, bot.id, null, "assistant",
                    "برای اجرا نیاز به تأیید توست: " +
                        if (kind == "run") "`${arg?.take(200)}`" else "نوشتن فایل `${arg}`",
                    authorBotId = bot.id,
                )
            }
            return buildJsonObject {
                putJsonArray("messages") { add(userMsg.toJson()); add(assistant.toJson(bot.name)) }
                put("approval", approval.toJson())
            }
        }
        val history = io { store.botMessages(user.id, bot.id, 21) }
            .dropLast(1).map { it.role to it.content }
        val completion = service.complete(user, bot, null, history, content)
        val (text, error) = when (completion) {
            is TeamCompletion.Ok -> completion.text to null
            is TeamCompletion.Err -> "خطا: ${completion.message}" to completion.message
        }
        val assistant = io {
            val m = service.newMessage(user.id, bot.id, null, "assistant", text, authorBotId = bot.id)
            store.touchBot(user.id, bot.id, clearUnread = true)
            if (error == null) service.appendMemorySummary(bot, content, text)
            m
        }
        return buildJsonObject {
            putJsonArray("messages") { add(userMsg.toJson()); add(assistant.toJson(bot.name)) }
            error?.let { put("error", it) }
        }
    }

    // Public webhook hook (secret-guarded, no JWT).
    post("/team/hooks/{id}") {
        val id = call.parameters["id"].orEmpty()
        val trigger = io { store.triggerById(id) }
        val secret = call.request.header("X-EasyDev-Secret")?.trim().orEmpty()
        val ok = trigger != null && trigger.kind == "webhook" && trigger.secretHash != null &&
            secret.isNotEmpty() && MessageDigest.isEqual(
                hashToken(secret).toByteArray(), trigger.secretHash.toByteArray(),
            )
        if (!ok) return@post call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "invalid webhook secret")
        trigger!!
        if (!trigger.enabled)
            return@post call.respondError(HttpStatusCode.Conflict, "trigger_disabled", "trigger is paused")
        val raw = runCatching { call.receiveText() }.getOrNull().orEmpty()
        val extra = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()?.let { obj ->
            obj.str("prompt") ?: obj.str("message") ?: obj.str("text")
        } ?: raw.takeIf { it.isNotBlank() }
        io { store.markTriggerRan(trigger.userId, trigger.id, System.currentTimeMillis(), trigger.nextRunAt) }
        val run = service.runTrigger(trigger, extra)
            ?: return@post call.respondError(HttpStatusCode.Conflict, "trigger_running", "trigger is already running")
        call.respondJson(buildJsonObject {
            put("ok", run.status == "completed"); put("run", run.toJson())
        })
    }

    authenticate("auth-jwt") {
        get("/team") {
            val user = call.requireTeamUser() ?: return@get
            io { service.seedIfNeeded(user.id) }
            call.respondJson(io { bootstrap(user) })
        }

        // ---- bots CRUD ----
        post("/team/bots") {
            val user = call.requireTeamUser() ?: return@post
            val body = call.jsonBody() ?: return@post
            try {
                val bot = io {
                    service.seedIfNeeded(user.id)
                    botFromBody(service, user.id, body, null).also { store.insertBot(it) }
                }
                call.respondJson(bot.toJson(), HttpStatusCode.Created)
            } catch (e: TeamValidation) { call.validationError(e) }
        }
        get("/team/bots/{id}") {
            val user = call.requireTeamUser() ?: return@get
            val bot = io { store.bots(user.id).firstOrNull { it.id == call.parameters["id"] } }
                ?: return@get call.notFound("bot")
            call.respondJson(bot.toJson())
        }
        patch("/team/bots/{id}") {
            val user = call.requireTeamUser() ?: return@patch
            val existing = io { store.bot(user.id, call.parameters["id"].orEmpty()) }
                ?: return@patch call.notFound("bot")
            val body = call.jsonBody() ?: return@patch
            try {
                val bot = io { botFromBody(service, user.id, body, existing).also { store.updateBot(it) } }
                call.respondJson(bot.toJson())
            } catch (e: TeamValidation) { call.validationError(e) }
        }
        delete("/team/bots/{id}") {
            val user = call.requireTeamUser() ?: return@delete
            val id = call.parameters["id"].orEmpty()
            val deleted = io {
                val ok = store.deleteBot(user.id, id)
                if (ok) store.scrubBotFromChannels(user.id, id)
                ok
            }
            if (!deleted) return@delete call.notFound("bot")
            call.respondJson(buildJsonObject { put("ok", true) })
        }
        post("/team/bots/{id}/duplicate") {
            val user = call.requireTeamUser() ?: return@post
            val existing = io { store.bot(user.id, call.parameters["id"].orEmpty()) }
                ?: return@post call.notFound("bot")
            val now = System.currentTimeMillis()
            val copy = existing.copy(
                id = UUID.randomUUID().toString(), name = (existing.name + " (کپی)").take(80),
                pinned = false, unread = 0, createdAt = now, updatedAt = now,
                lastMessage = null, lastMessageAt = null,
            )
            io { store.insertBot(copy) }
            call.respondJson(copy.toJson(), HttpStatusCode.Created)
        }
        get("/team/bots/{id}/messages") {
            val user = call.requireTeamUser() ?: return@get
            val bot = io { store.bot(user.id, call.parameters["id"].orEmpty()) }
                ?: return@get call.notFound("bot")
            val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 500) ?: 200
            val messages = io {
                store.touchBot(user.id, bot.id, clearUnread = true)
                store.botMessages(user.id, bot.id, limit)
            }
            call.respondJson(buildJsonObject {
                putJsonArray("messages") {
                    messages.forEach { add(it.toJson(if (it.authorBotId == bot.id) bot.name else null)) }
                }
            })
        }
        post("/team/bots/{id}/messages") {
            val user = call.requireTeamUser() ?: return@post
            val bot = io { store.bot(user.id, call.parameters["id"].orEmpty()) }
                ?: return@post call.notFound("bot")
            val body = call.jsonBody() ?: return@post
            val content = body.str("content")?.takeIf { it.isNotBlank() }
                ?: return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "content is required")
            if (content.length > TEAM_MAX_CONTENT)
                return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "content too long")
            try {
                call.respondJson(botChat(user, bot, content))
            } catch (e: TeamValidation) { call.validationError(e) }
        }
        get("/team/bots/{id}/memory") {
            val user = call.requireTeamUser() ?: return@get
            val bot = io { store.bot(user.id, call.parameters["id"].orEmpty()) }
                ?: return@get call.notFound("bot")
            call.respondJson(buildJsonObject {
                put("botId", bot.id); put("memory", bot.memory); put("memoryEnabled", bot.memoryEnabled)
            })
        }
        put("/team/bots/{id}/memory") {
            val user = call.requireTeamUser() ?: return@put
            val bot = io { store.bot(user.id, call.parameters["id"].orEmpty()) }
                ?: return@put call.notFound("bot")
            val body = call.jsonBody() ?: return@put
            val memory = body.str("memory")
                ?: return@put call.respondError(HttpStatusCode.BadRequest, "validation_error", "memory is required")
            if (memory.length > 20_000)
                return@put call.respondError(HttpStatusCode.BadRequest, "validation_error", "memory too long (max 20000)")
            val updated = bot.copy(
                memory = memory,
                memoryEnabled = body.bool("memoryEnabled") ?: bot.memoryEnabled,
                updatedAt = System.currentTimeMillis(),
            )
            io { store.updateBot(updated) }
            call.respondJson(buildJsonObject {
                put("botId", bot.id); put("memory", updated.memory); put("memoryEnabled", updated.memoryEnabled)
            })
        }

        // ---- computer ----
        get("/team/bots/{id}/computer") {
            val user = call.requireTeamUser() ?: return@get
            val bot = io { store.bot(user.id, call.parameters["id"].orEmpty()) }
                ?: return@get call.notFound("bot")
            val sandbox = botSandbox(deps, user.id, bot.id)
            call.respondJson(buildJsonObject {
                put("botId", bot.id); put("computer", bot.computer)
                put("status", when (bot.computer) {
                    "server" -> "ready"
                    "local" -> "unavailable"
                    else -> "disabled"
                })
                put("workspace", "team-workspaces/${user.id}/${bot.id}")
                put("approvalLevel", bot.approvalLevel)
                putJsonArray("files") {
                    if (bot.computer == "server") sandboxFiles(sandbox).forEach { add(it) }
                }
                if (bot.computer == "local")
                    put("note", "Local computer companion is not connected; server computer is available.")
            })
        }
        post("/team/bots/{id}/computer/terminal") {
            val user = call.requireTeamUser() ?: return@post
            val bot = io { store.bot(user.id, call.parameters["id"].orEmpty()) }
                ?: return@post call.notFound("bot")
            val body = call.jsonBody() ?: return@post
            val command = body.str("command")?.takeIf { it.isNotBlank() }
                ?: return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "command is required")
            if (command.length > 16_384)
                return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "command too long")
            if (bot.computer != "server")
                return@post call.respondError(
                    HttpStatusCode.Conflict, "computer_unavailable",
                    "bot computer is '${bot.computer}'; set computer=server to run commands",
                )
            if (!terminalEnabled(config.env))
                return@post call.respondError(
                    HttpStatusCode.ServiceUnavailable, "terminal_disabled",
                    "terminal is disabled (TERMINAL_ENABLED=false)",
                )
            if (bot.approvalLevel != "full") {
                val approval = TeamApprovalRow(
                    UUID.randomUUID().toString(), user.id, bot.id, "terminal", command, null, null,
                    "pending", null, System.currentTimeMillis(), null,
                )
                io { store.insertApproval(approval) }
                return@post call.respondJson(buildJsonObject {
                    put("requiresApproval", true); put("approval", approval.toJson())
                }, HttpStatusCode.Accepted)
            }
            val sandbox = botSandbox(deps, user.id, bot.id).apply { mkdirs() }
            val result = runTerminalCommand(sandbox, command, 30_000, config.env)
            audit(deps.db, user.id, "team_terminal", call, config, detail = "bot=${bot.id} exit=${result.exitCode}")
            call.respondJson(buildJsonObject {
                put("ok", !result.timedOut && result.exitCode == 0)
                if (result.exitCode == null) put("exitCode", JsonPrimitive(null as Int?))
                else put("exitCode", result.exitCode)
                put("stdout", result.stdout); put("stderr", result.stderr)
                put("output", result.stdout + result.stderr)
                put("durationMs", result.durationMs); put("timedOut", result.timedOut)
                put("truncated", result.truncated)
            })
        }

        // ---- channels ----
        post("/team/channels") {
            val user = call.requireTeamUser() ?: return@post
            val body = call.jsonBody() ?: return@post
            try {
                val channel = io { channelFromBody(service, user.id, body, null).also { store.insertChannel(it) } }
                call.respondJson(channel.toJson(), HttpStatusCode.Created)
            } catch (e: TeamValidation) { call.validationError(e) }
        }
        get("/team/channels/{id}") {
            val user = call.requireTeamUser() ?: return@get
            val channel = io { store.channels(user.id).firstOrNull { it.id == call.parameters["id"] } }
                ?: return@get call.notFound("channel")
            call.respondJson(channel.toJson())
        }
        patch("/team/channels/{id}") {
            val user = call.requireTeamUser() ?: return@patch
            val existing = io { store.channel(user.id, call.parameters["id"].orEmpty()) }
                ?: return@patch call.notFound("channel")
            val body = call.jsonBody() ?: return@patch
            try {
                val channel = io { channelFromBody(service, user.id, body, existing).also { store.updateChannel(it) } }
                call.respondJson(channel.toJson())
            } catch (e: TeamValidation) { call.validationError(e) }
        }
        delete("/team/channels/{id}") {
            val user = call.requireTeamUser() ?: return@delete
            if (!io { store.deleteChannel(user.id, call.parameters["id"].orEmpty()) })
                return@delete call.notFound("channel")
            call.respondJson(buildJsonObject { put("ok", true) })
        }
        get("/team/channels/{id}/messages") {
            val user = call.requireTeamUser() ?: return@get
            val channel = io { store.channel(user.id, call.parameters["id"].orEmpty()) }
                ?: return@get call.notFound("channel")
            val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 500) ?: 200
            val (messages, names) = io {
                store.channelMessages(user.id, channel.id, limit) to
                    store.bots(user.id).associate { it.id to it.name }
            }
            call.respondJson(buildJsonObject {
                putJsonArray("messages") { messages.forEach { add(it.toJson(it.authorBotId?.let { a -> names[a] })) } }
            })
        }
        post("/team/channels/{id}/messages") {
            val user = call.requireTeamUser() ?: return@post
            val channel = io { store.channel(user.id, call.parameters["id"].orEmpty()) }
                ?: return@post call.notFound("channel")
            val body = call.jsonBody() ?: return@post
            val content = body.str("content")?.takeIf { it.isNotBlank() }
                ?: return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "content is required")
            if (content.length > TEAM_MAX_CONTENT)
                return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "content too long")
            val members = io { store.bots(user.id).filter { it.id in channel.memberIds } }
            val responder = pickChannelResponder(channel, members, content)
            val userMsg = io {
                service.newMessage(user.id, null, channel.id, "user", content).also {
                    store.updateChannel(channel.copy(updatedAt = System.currentTimeMillis()))
                }
            }
            if (responder == null) {
                return@post call.respondJson(buildJsonObject {
                    putJsonArray("messages") { add(userMsg.toJson()) }
                    put("responderBotId", JsonPrimitive(null as String?))
                    put("note", if (members.isEmpty()) "کانال عضوی ندارد." else "در حالت mention با @Name بات را صدا بزن.")
                })
            }
            val names = members.associate { it.id to it.name }
            val history = io { store.channelMessages(user.id, channel.id, 21) }.dropLast(1).map { m ->
                val who = when {
                    m.role == "user" -> "user"
                    m.authorBotId != null -> "assistant (${names[m.authorBotId] ?: "bot"})"
                    else -> m.role
                }
                (if (m.role == "assistant") "assistant" else "user") to
                    if (m.role == "user") m.content else "[$who] ${m.content}"
            }
            val extra = buildString {
                appendLine("You are answering in the team channel \"${channel.name}\" with: ${members.joinToString(", ") { it.name }}.")
                if (channel.instructions.isNotBlank()) appendLine("Channel instructions: ${channel.instructions}")
                appendLine("Answer as yourself only; do not speak for other members.")
            }
            val completion = service.complete(user, responder, extra, history, content)
            val (text, error) = when (completion) {
                is TeamCompletion.Ok -> completion.text to null
                is TeamCompletion.Err -> "خطا: ${completion.message}" to completion.message
            }
            val assistant = io {
                service.newMessage(user.id, null, channel.id, "assistant", text, authorBotId = responder.id)
            }
            call.respondJson(buildJsonObject {
                putJsonArray("messages") { add(userMsg.toJson()); add(assistant.toJson(responder.name)) }
                put("responderBotId", responder.id)
                error?.let { put("error", it) }
            })
        }

        // ---- triggers ----
        post("/team/triggers") {
            val user = call.requireTeamUser() ?: return@post
            val body = call.jsonBody() ?: return@post
            try {
                var secret: String? = null
                val trigger = io {
                    var t = triggerFromBody(service, user.id, body, null)
                    if (t.kind == "webhook") {
                        secret = randomUrlToken(32)
                        t = t.copy(secretHash = hashToken(secret!!))
                    }
                    t.also { store.insertTrigger(it) }
                }
                call.respondJson(trigger.toJson(webhookSecret = secret), HttpStatusCode.Created)
            } catch (e: TeamValidation) { call.validationError(e) }
        }
        get("/team/triggers/{id}") {
            val user = call.requireTeamUser() ?: return@get
            val trigger = io { store.trigger(user.id, call.parameters["id"].orEmpty()) }
                ?: return@get call.notFound("trigger")
            call.respondJson(trigger.toJson())
        }
        patch("/team/triggers/{id}") {
            val user = call.requireTeamUser() ?: return@patch
            val existing = io { store.trigger(user.id, call.parameters["id"].orEmpty()) }
                ?: return@patch call.notFound("trigger")
            val body = call.jsonBody() ?: return@patch
            try {
                var secret: String? = null
                val trigger = io {
                    var t = triggerFromBody(service, user.id, body, existing)
                    store.updateTrigger(t)
                    if (t.kind == "webhook" && t.secretHash == null) {
                        secret = randomUrlToken(32)
                        t = t.copy(secretHash = hashToken(secret!!))
                        store.setTriggerSecret(user.id, t.id, t.secretHash!!)
                    }
                    t
                }
                call.respondJson(trigger.toJson(webhookSecret = secret))
            } catch (e: TeamValidation) { call.validationError(e) }
        }
        delete("/team/triggers/{id}") {
            val user = call.requireTeamUser() ?: return@delete
            if (!io { store.deleteTrigger(user.id, call.parameters["id"].orEmpty()) })
                return@delete call.notFound("trigger")
            call.respondJson(buildJsonObject { put("ok", true) })
        }
        post("/team/triggers/{id}/run") {
            val user = call.requireTeamUser() ?: return@post
            val trigger = io { store.trigger(user.id, call.parameters["id"].orEmpty()) }
                ?: return@post call.notFound("trigger")
            val body = call.jsonBody(required = false) ?: return@post
            io { store.markTriggerRan(user.id, trigger.id, System.currentTimeMillis(), trigger.nextRunAt) }
            val run = service.runTrigger(trigger, body.str("prompt") ?: body.str("message"))
                ?: return@post call.respondError(HttpStatusCode.Conflict, "trigger_running", "trigger is already running")
            call.respondJson(buildJsonObject {
                put("ok", run.status == "completed"); put("run", run.toJson())
            })
        }
        post("/team/triggers/{id}/pause") {
            val user = call.requireTeamUser() ?: return@post
            val trigger = io { store.trigger(user.id, call.parameters["id"].orEmpty()) }
                ?: return@post call.notFound("trigger")
            val paused = trigger.copy(enabled = false, nextRunAt = null, updatedAt = System.currentTimeMillis())
            io { store.updateTrigger(paused) }
            call.respondJson(paused.toJson())
        }
        post("/team/triggers/{id}/resume") {
            val user = call.requireTeamUser() ?: return@post
            val trigger = io { store.trigger(user.id, call.parameters["id"].orEmpty()) }
                ?: return@post call.notFound("trigger")
            val now = System.currentTimeMillis()
            val resumed = trigger.copy(
                enabled = true,
                nextRunAt = nextTeamRunAt(trigger.kind, trigger.intervalMinutes, trigger.weekdays, trigger.time, now),
                updatedAt = now,
            )
            io { store.updateTrigger(resumed) }
            call.respondJson(resumed.toJson())
        }

        // ---- approvals ----
        get("/team/approvals") {
            val user = call.requireTeamUser() ?: return@get
            val approvals = io { store.approvals(user.id) }
            call.respondJson(buildJsonObject {
                putJsonArray("approvals") { approvals.forEach { add(it.toJson()) } }
            })
        }
        post("/team/approvals/{id}/decide") {
            val user = call.requireTeamUser() ?: return@post
            val approval = io { store.approval(user.id, call.parameters["id"].orEmpty()) }
                ?: return@post call.notFound("approval")
            val body = call.jsonBody() ?: return@post
            val decision = body.str("decision")?.lowercase()
            if (decision !in setOf("allow", "deny"))
                return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "decision must be allow|deny")
            if (approval.status != "pending")
                return@post call.respondError(HttpStatusCode.Conflict, "approval_decided", "approval already ${approval.status}")
            val bot = io { store.bot(user.id, approval.botId) }
                ?: return@post call.notFound("bot")
            if (decision == "deny") {
                if (!io { store.decideApproval(user.id, approval.id, "denied", null) })
                    return@post call.respondError(HttpStatusCode.Conflict, "approval_decided", "approval already decided")
                audit(deps.db, user.id, "team_approval_denied", call, config, detail = "bot=${bot.id} kind=${approval.kind}")
                return@post call.respondJson(buildJsonObject {
                    put("approval", approval.copy(status = "denied", decidedAt = System.currentTimeMillis()).toJson())
                })
            }
            // Claim first so a double-tap cannot execute twice.
            if (!io { store.decideApproval(user.id, approval.id, "allowed", null) })
                return@post call.respondError(HttpStatusCode.Conflict, "approval_decided", "approval already decided")
            val outcome = runCatching { service.executeApproval(user, bot, approval) }
            val status = if (outcome.isSuccess) "executed" else "failed"
            val result = outcome.getOrElse { "اجرا نشد: ${it.message}" }
            val message = io {
                store.finishApproval(user.id, approval.id, status, result)
                store.touchBot(user.id, bot.id, unreadDelta = 1)
                service.newMessage(user.id, bot.id, null, "assistant", result, authorBotId = bot.id)
            }
            audit(deps.db, user.id, "team_approval_allowed", call, config, detail = "bot=${bot.id} kind=${approval.kind} status=$status")
            call.respondJson(buildJsonObject {
                put("approval", approval.copy(status = status, result = result, decidedAt = System.currentTimeMillis()).toJson())
                put("message", message.toJson(bot.name))
            })
        }

        // ---- engines ----
        post("/team/engines") {
            val user = call.requireTeamUser() ?: return@post
            val body = call.jsonBody() ?: return@post
            try {
                val engine = io { engineFromBody(deps, user.id, body, null).also { store.insertEngine(it) } }
                audit(deps.db, user.id, "team_engine_created", call, config, detail = "kind=${engine.kind}")
                call.respondJson(engine.toJson(), HttpStatusCode.Created)
            } catch (e: TeamValidation) { call.validationError(e) }
        }
        get("/team/engines/{id}") {
            val user = call.requireTeamUser() ?: return@get
            val engine = io { store.engine(user.id, call.parameters["id"].orEmpty()) }
                ?: return@get call.notFound("engine")
            call.respondJson(engine.toJson())
        }
        patch("/team/engines/{id}") {
            val user = call.requireTeamUser() ?: return@patch
            val existing = io { store.engine(user.id, call.parameters["id"].orEmpty()) }
                ?: return@patch call.notFound("engine")
            val body = call.jsonBody() ?: return@patch
            try {
                val engine = io { engineFromBody(deps, user.id, body, existing).also { store.updateEngine(it) } }
                call.respondJson(engine.toJson())
            } catch (e: TeamValidation) { call.validationError(e) }
        }
        delete("/team/engines/{id}") {
            val user = call.requireTeamUser() ?: return@delete
            if (!io { store.deleteEngine(user.id, call.parameters["id"].orEmpty()) })
                return@delete call.notFound("engine")
            call.respondJson(buildJsonObject { put("ok", true) })
        }

        // ---- apps ----
        get("/team/apps") {
            val user = call.requireTeamUser() ?: return@get
            val apps = io { teamAppsJson(deps, service, user) }
            call.respondJson(buildJsonObject {
                putJsonArray("apps") { apps.forEach { add(it) } }
            })
        }
        post("/team/apps/{id}/connect") {
            val user = call.requireTeamUser() ?: return@post
            val app = TEAM_APPS.firstOrNull { it.id == call.parameters["id"]?.lowercase() }
                ?: return@post call.notFound("app")
            val body = call.jsonBody(required = false) ?: return@post
            val apiKey = (body.str("apiKey") ?: body.str("key") ?: body.str("token"))?.trim()?.takeIf { it.isNotEmpty() }
            val url = (body.str("url") ?: body.str("endpoint"))?.trim()?.takeIf { it.isNotEmpty() }
            val command = body.str("command")?.trim()?.takeIf { it.isNotEmpty() }
            if (apiKey != null && apiKey.length > 4000)
                return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "apiKey too long")
            if (url != null) {
                try { validEngineEndpoint(url) } catch (e: TeamValidation) { return@post call.validationError(e) }
            }
            if (apiKey != null || url != null || command != null) {
                val payload = buildJsonObject {
                    apiKey?.let { put("apiKey", it) }
                    url?.let { put("url", it) }
                    command?.let { put("command", it) }
                    put("connectedAt", System.currentTimeMillis())
                }.toString()
                io { store.saveAppConfig(user.id, app.id, encryptToken(payload, config.encryptionKey)) }
                audit(deps.db, user.id, "team_app_connected", call, config, detail = app.id)
                val fresh = io { teamAppsJson(deps, service, user).first { it["id"]?.jsonPrimitive?.contentOrNull == app.id } }
                return@post call.respondJson(buildJsonObject { put("app", fresh) })
            }
            val provider = app.oauthProvider
            if (provider != null) {
                if (!oauthConfigured(config, provider)) {
                    return@post call.respondError(
                        HttpStatusCode.NotImplemented, "oauth_not_configured",
                        "${app.name} OAuth is not configured on this server " +
                            "(set ${provider.uppercase()}_CLIENT_ID/SECRET); or connect with an API key/token.",
                    )
                }
                val verifier = randomUrlToken(48)
                val state = randomUrlToken(24)
                io { deps.db.saveOAuthState(state, user.id, provider, verifier, ttlMs = 10 * 60 * 1000) }
                val callback = "${publicOrigin(call, config)}/me/providers/$provider/oauth/callback"
                val oauthUrl = oauthAuthUrl(config, provider, callback, state, pkceChallenge(verifier))
                    ?: return@post call.respondError(HttpStatusCode.NotImplemented, "oauth_not_configured", "${app.name} OAuth is not configured")
                val fresh = io { teamAppsJson(deps, service, user).first { it["id"]?.jsonPrimitive?.contentOrNull == app.id } }
                return@post call.respondJson(buildJsonObject {
                    put("app", fresh); put("oauthUrl", oauthUrl); put("authUrl", oauthUrl)
                    put("note", when (app.id) {
                        "gmail" -> "This links your Google account via the existing OAuth flow; Gmail API scopes are not granted by that flow yet."
                        "github" -> "This links your GitHub account via the existing OAuth flow (read:user scope)."
                        else -> "OAuth via the existing Connect AI flow."
                    })
                })
            }
            call.respondError(
                HttpStatusCode.BadRequest, "validation_error",
                "${app.name} needs ${if (app.authType == "url") "a url (or command)" else "an apiKey"} to connect",
            )
        }
        delete("/team/apps/{id}/connect") {
            val user = call.requireTeamUser() ?: return@delete
            val app = TEAM_APPS.firstOrNull { it.id == call.parameters["id"]?.lowercase() }
                ?: return@delete call.notFound("app")
            io { store.deleteAppConfig(user.id, app.id) }
            val fresh = io { teamAppsJson(deps, service, user).first { it["id"]?.jsonPrimitive?.contentOrNull == app.id } }
            call.respondJson(buildJsonObject { put("ok", true); put("app", fresh) })
        }

        // ---- search / export / import ----
        get("/team/search") {
            val user = call.requireTeamUser() ?: return@get
            val q = call.request.queryParameters["q"]?.trim().orEmpty()
            if (q.isEmpty())
                return@get call.respondError(HttpStatusCode.BadRequest, "validation_error", "q is required")
            if (q.length > 200)
                return@get call.respondError(HttpStatusCode.BadRequest, "validation_error", "q too long")
            val like = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
            val lower = q.lowercase()
            val results = io {
                val out = mutableListOf<JsonObject>()
                fun snippet(text: String): String {
                    val idx = text.lowercase().indexOf(lower)
                    return if (idx < 0) text.take(160)
                    else text.substring(maxOf(0, idx - 40), minOf(text.length, idx + q.length + 80))
                        .replace("\n", " ")
                }
                store.bots(user.id).filter {
                    lower in "${it.name} ${it.role} ${it.personality} ${it.instructions} ${it.memory}".lowercase()
                }.forEach { bot ->
                    out += buildJsonObject {
                        put("type", "bot"); put("id", bot.id); put("title", bot.name)
                        put("snippet", snippet("${bot.role} ${bot.instructions} ${bot.memory}"))
                    }
                }
                store.channels(user.id).filter {
                    lower in "${it.name} ${it.instructions}".lowercase()
                }.forEach { ch ->
                    out += buildJsonObject {
                        put("type", "channel"); put("id", ch.id); put("title", ch.name)
                        put("snippet", snippet(ch.instructions))
                    }
                }
                store.triggers(user.id).filter {
                    lower in "${it.name} ${it.prompt}".lowercase()
                }.forEach { t ->
                    out += buildJsonObject {
                        put("type", "trigger"); put("id", t.id); put("title", t.name)
                        put("botId", t.botId); put("snippet", snippet(t.prompt))
                    }
                }
                val botNames = store.bots(user.id).associate { it.id to it.name }
                store.searchMessages(user.id, like).forEach { m ->
                    out += buildJsonObject {
                        put("type", "message"); put("id", m.id)
                        put("title", m.botId?.let { botNames[it] } ?: m.authorBotId?.let { botNames[it] } ?: "پیام")
                        putNullableStr(this, "botId", m.botId)
                        putNullableStr(this, "channelId", m.channelId)
                        put("role", m.role); put("snippet", snippet(m.content))
                        put("createdAt", m.createdAt)
                    }
                }
                out.take(50)
            }
            call.respondJson(buildJsonObject {
                put("query", q)
                putJsonArray("results") { results.forEach { add(it) } }
            })
        }
        get("/team/export") {
            val user = call.requireTeamUser() ?: return@get
            val markdown = io { teamExportMarkdown(service, user.id) }
            call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"easydev-team.md\"")
            call.respondText(markdown, ContentType("text", "markdown"))
        }
        post("/team/import") {
            val user = call.requireTeamUser() ?: return@post
            val body = call.jsonBody() ?: return@post
            val markdown = body.str("markdown")?.takeIf { it.isNotBlank() }
                ?: return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "markdown is required")
            if (markdown.length > 500_000)
                return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "markdown too large")
            val sections = parseTeamImport(markdown)
            if (sections.isEmpty())
                return@post call.respondError(
                    HttpStatusCode.BadRequest, "validation_error",
                    "no Bot/Channel/Routine/Engine sections (or YAML-ish bots) found",
                )
            try {
                val result = io {
                    service.seedIfNeeded(user.id)
                    val existingNames = store.bots(user.id).map { it.name.lowercase() }.toMutableSet()
                    val nameToBot = store.bots(user.id).associateBy { it.name.lowercase() }.toMutableMap()
                    var bots = 0; var channels = 0; var triggers = 0; var engines = 0
                    val createdBots = mutableListOf<TeamBotRow>()
                    for (section in sections.filter { it.type == "bot" }) {
                        val f = section.fields
                        var name = section.title.take(80)
                        if (name.lowercase() in existingNames) name = "$name (واردشده)".take(80)
                        val json = buildJsonObject {
                            put("name", name)
                            (f["icon"] ?: f["emoji"])?.let { put("emoji", it) }
                            f["role"]?.let { put("role", it) }
                            put("personality", section.blocks["personality"] ?: f["personality"] ?: "")
                            put("instructions", section.blocks["instructions"] ?: f["instructions"] ?: "")
                            f["model"]?.let { put("model", it) }
                            f["engine"]?.lowercase()?.takeIf { it in setOf("zen", "openai", "acp", "cli") }
                                ?.let { put("engine", it) }
                            f["approvalLevel"]?.lowercase()?.takeIf { it in setOf("ask", "auto", "full") }
                                ?.let { put("approvalLevel", it) }
                            f["computer"]?.lowercase()?.takeIf { it in setOf("server", "none", "local") }
                                ?.let { put("computer", it) }
                            f["voice"]?.let { put("voice", it) }
                            f["memoryEnabled"]?.toBooleanStrictOrNull()?.let { put("memoryEnabled", it) }
                            put("memory", section.blocks["memory"] ?: f["memory"] ?: "")
                            f["pinned"]?.toBooleanStrictOrNull()?.let { put("pinned", it) }
                            f["hidden"]?.toBooleanStrictOrNull()?.let { put("hidden", it) }
                        }
                        val bot = botFromBody(service, user.id, json, null)
                        store.insertBot(bot)
                        existingNames += bot.name.lowercase()
                        nameToBot[section.title.lowercase()] = bot
                        nameToBot[bot.name.lowercase()] = bot
                        createdBots += bot; bots++
                    }
                    for (section in sections.filter { it.type == "engine" }) {
                        val f = section.fields
                        val json = buildJsonObject {
                            put("name", section.title.take(80))
                            f["kind"]?.lowercase()?.takeIf { it in setOf("zen", "openai", "acp", "cli") }
                                ?.let { put("kind", it) }
                            f["endpoint"]?.let { put("endpoint", it) }
                            f["model"]?.let { put("model", it) }
                            f["command"]?.let { put("command", it) }
                            f["args"]?.let { put("args", it) }
                            f["enabled"]?.toBooleanStrictOrNull()?.let { put("enabled", it) }
                            // apiKey deliberately never imported.
                        }
                        runCatching { engineFromBody(deps, user.id, json, null) }
                            .onSuccess { store.insertEngine(it); engines++ }
                    }
                    for (section in sections.filter { it.type == "channel" }) {
                        val f = section.fields
                        val memberIds = (f["members"] ?: "").split(",")
                            .mapNotNull { nameToBot[it.trim().lowercase()]?.id }.distinct()
                        val leadId = f["lead"]?.let { nameToBot[it.trim().lowercase()]?.id }
                        val json = buildJsonObject {
                            put("name", section.title.take(80))
                            put("instructions", section.blocks["instructions"] ?: f["instructions"] ?: "")
                            putJsonArray("memberIds") { memberIds.forEach { add(JsonPrimitive(it)) } }
                            f["responder"]?.lowercase()?.takeIf { it in setOf("auto", "lead", "mention") }
                                ?.let { put("responder", it) }
                            leadId?.takeIf { it in memberIds }?.let { put("leadBotId", it) }
                        }
                        val channel = channelFromBody(service, user.id, json, null)
                        store.insertChannel(channel); channels++
                    }
                    for (section in sections.filter { it.type in setOf("routine", "trigger") }) {
                        val f = section.fields
                        val bot = f["bot"]?.let { nameToBot[it.trim().lowercase()] }
                            ?: createdBots.firstOrNull() ?: store.bots(user.id).firstOrNull()
                            ?: continue
                        val json = buildJsonObject {
                            put("name", section.title.take(120))
                            put("botId", bot.id)
                            f["kind"]?.lowercase()?.takeIf { it in setOf("schedule", "webhook", "app_event") }
                                ?.let { put("kind", it) }
                            put("prompt", section.blocks["prompt"] ?: f["prompt"] ?: "")
                            f["intervalMinutes"]?.toIntOrNull()?.let { put("intervalMinutes", it) }
                            f["weekdays"]?.let { put("weekdays", it) }
                            f["time"]?.let { put("time", it) }
                        }
                        // Routines always import paused; webhook secrets are not imported.
                        val trigger = runCatching {
                            triggerFromBody(service, user.id, json, null, forcePaused = true)
                        }.getOrNull() ?: continue
                        store.insertTrigger(trigger); triggers++
                    }
                    buildJsonObject {
                        putJsonObject("imported") {
                            put("bots", bots); put("channels", channels)
                            put("triggers", triggers); put("engines", engines)
                        }
                        putJsonArray("bots") { createdBots.forEach { add(it.toJson()) } }
                    }
                }
                call.respondJson(result, HttpStatusCode.Created)
            } catch (e: TeamValidation) { call.validationError(e) }
        }
    }
}
