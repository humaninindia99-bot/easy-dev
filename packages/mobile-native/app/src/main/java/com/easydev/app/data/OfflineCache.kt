package com.easydev.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

private val Context.cacheDataStore by preferencesDataStore(name = "easydev_cache")

/**
 * Offline cache of sessions + messages, backed by its own DataStore file
 * (Room is not a dependency of this app). Entries are scoped per server /
 * account ([scope] is hashed into the key) so switching profiles or accounts
 * never shows another server's data. Bounded: at most [MAX_SESSIONS] session
 * rows, messages for the [MAX_MESSAGE_SESSIONS] most recent sessions,
 * [MAX_MESSAGES] per session, long bodies truncated, and the whole messages
 * blob trimmed to [MAX_BLOB_CHARS]. Every operation is best-effort: a cache
 * failure must never break the live flow.
 */
class OfflineCache(private val context: Context) {

    private fun sessionsKey(scope: String) = stringPreferencesKey("sessions_${hash(scope)}")
    private fun messagesKey(scope: String) = stringPreferencesKey("messages_${hash(scope)}")

    private fun hash(scope: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(scope.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(24)

    suspend fun saveSessions(scope: String, sessions: List<SessionInfo>) {
        runCatching {
            val arr = JSONArray()
            for (s in sessions.take(MAX_SESSIONS)) {
                arr.put(
                    JSONObject()
                        .put("id", s.id).put("title", s.title).put("agent", s.agent)
                        .put("model", s.model ?: JSONObject.NULL)
                        .put("directory", s.directory)
                        .put("shareId", s.shareId ?: JSONObject.NULL)
                        .put("cost", s.cost)
                        .put("inputTokens", s.inputTokens)
                        .put("outputTokens", s.outputTokens)
                        .put("created", s.created).put("updated", s.updated)
                )
            }
            context.cacheDataStore.edit { it[sessionsKey(scope)] = arr.toString() }
        }
    }

    suspend fun loadSessions(scope: String): List<SessionInfo> = runCatching {
        val json = context.cacheDataStore.data.first()[sessionsKey(scope)]
        if (json.isNullOrBlank()) return@runCatching emptyList()
        val arr = JSONArray(json)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id")
            if (id.isBlank()) null else SessionInfo(
                id = id,
                title = o.optString("title", "New session"),
                agent = o.optString("agent", "build"),
                model = o.nullableString("model"),
                directory = o.optString("directory"),
                shareId = o.nullableString("shareId"),
                cost = o.optDouble("cost", 0.0),
                inputTokens = o.optLong("inputTokens", 0),
                outputTokens = o.optLong("outputTokens", 0),
                created = o.optLong("created", 0),
                updated = o.optLong("updated", 0),
            )
        }
    }.getOrDefault(emptyList())

    suspend fun saveMessages(scope: String, sessionId: String, messages: List<ChatMessage>) {
        if (sessionId.isBlank()) return
        runCatching {
            val key = messagesKey(scope)
            val arr = JSONArray()
            for (m in messages.filter { !it.streaming }.takeLast(MAX_MESSAGES)) {
                arr.put(
                    JSONObject()
                        .put("id", m.id).put("role", m.role.name)
                        .put("content", m.content.take(MAX_CONTENT_CHARS))
                        .put("toolName", m.toolName ?: JSONObject.NULL)
                        .put("toolOutput", m.toolOutput?.take(MAX_TOOL_CHARS) ?: JSONObject.NULL)
                        .put("created", m.created).put("error", m.error)
                        .put("routeModel", m.routeModel ?: JSONObject.NULL)
                        .put("routeLatencyMs", m.routeLatencyMs ?: JSONObject.NULL)
                        .put("routeTtftMs", m.routeTtftMs ?: JSONObject.NULL)
                        .put("routeTokens", m.routeTokens ?: JSONObject.NULL)
                        .put("routeBadge", m.routeBadge ?: JSONObject.NULL)
                        .put("routeHops", JSONArray(m.routeHops))
                )
            }
            // Read-modify-write inside edit{} so concurrent saves cannot
            // clobber each other (DataStore serializes edit blocks).
            context.cacheDataStore.edit { prefs ->
                val current = prefs[key]
                val root = if (current.isNullOrBlank()) JSONObject() else JSONObject(current)
                val bySession = root.optJSONObject("bySession") ?: JSONObject()
                val previousOrder = root.optJSONArray("order")?.let { orderArr ->
                    (0 until orderArr.length())
                        .map { orderArr.optString(it) }
                        .filter { it.isNotBlank() }
                } ?: emptyList()
                val kept = (listOf(sessionId) + previousOrder.filter { it != sessionId })
                    .take(MAX_MESSAGE_SESSIONS)
                    .toMutableList()
                bySession.put(sessionId, arr)
                // Drop sessions outside the LRU window / over the size cap.
                fun blob(): String {
                    val keptObj = JSONObject()
                    for (id in kept) bySession.optJSONArray(id)?.let { keptObj.put(id, it) }
                    return JSONObject()
                        .put("order", JSONArray(kept))
                        .put("bySession", keptObj)
                        .toString()
                }
                var text = blob()
                while (text.length > MAX_BLOB_CHARS && kept.size > 1) {
                    kept.removeAt(kept.lastIndex)
                    text = blob()
                }
                prefs[key] = text
            }
        }
    }

    suspend fun loadMessages(scope: String, sessionId: String): List<ChatMessage> = runCatching {
        val json = context.cacheDataStore.data.first()[messagesKey(scope)]
        if (json.isNullOrBlank()) return@runCatching emptyList()
        val arr = JSONObject(json).optJSONObject("bySession")
            ?.optJSONArray(sessionId) ?: return@runCatching emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val role = runCatching { MsgRole.valueOf(o.optString("role")) }
                .getOrDefault(MsgRole.SYSTEM)
            ChatMessage(
                id = o.optString("id", "cached_$i"),
                role = role,
                content = o.optString("content"),
                toolName = o.nullableString("toolName"),
                toolOutput = o.nullableString("toolOutput"),
                created = o.optLong("created", 0),
                error = o.optBoolean("error", false),
                routeModel = o.nullableString("routeModel"),
                routeLatencyMs = if (o.isNull("routeLatencyMs")) null
                    else o.optLong("routeLatencyMs").takeIf { it > 0 },
                routeTtftMs = if (o.isNull("routeTtftMs")) null
                    else o.optLong("routeTtftMs").takeIf { it > 0 },
                routeTokens = if (o.isNull("routeTokens")) null
                    else o.optLong("routeTokens").takeIf { it > 0 },
                routeBadge = o.nullableString("routeBadge"),
                routeHops = o.optJSONArray("routeHops")?.let { hops ->
                    (0 until hops.length()).map { hops.optString(it) }
                        .filter { it.isNotBlank() }
                } ?: emptyList(),
            )
        }
    }.getOrDefault(emptyList())

    suspend fun removeSession(scope: String, sessionId: String) {
        runCatching {
            val sessions = loadSessions(scope).filter { it.id != sessionId }
            saveSessions(scope, sessions)
            val key = messagesKey(scope)
            context.cacheDataStore.edit { prefs ->
                val current = prefs[key]
                if (!current.isNullOrBlank()) {
                    val root = JSONObject(current)
                    root.optJSONObject("bySession")?.remove(sessionId)
                    val order = root.optJSONArray("order")?.let { arr ->
                        (0 until arr.length())
                            .map { arr.optString(it) }
                            .filter { it != sessionId }
                    } ?: emptyList()
                    root.put("order", JSONArray(order))
                    prefs[key] = root.toString()
                }
            }
        }
    }

    suspend fun clearAll() {
        runCatching { context.cacheDataStore.edit { it.clear() } }
    }

    /** optString() returns the literal "null" for JSON null; guard against it. */
    private fun JSONObject.nullableString(name: String): String? =
        if (isNull(name)) null else optString(name).ifBlank { null }

    private companion object {
        const val MAX_SESSIONS = 50
        const val MAX_MESSAGE_SESSIONS = 10
        const val MAX_MESSAGES = 100
        const val MAX_CONTENT_CHARS = 6_000
        const val MAX_TOOL_CHARS = 3_000
        const val MAX_BLOB_CHARS = 1_500_000
    }
}
