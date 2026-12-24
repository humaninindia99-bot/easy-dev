package com.easydev.app.network

import com.easydev.app.data.TeamApp
import com.easydev.app.data.TeamApproval
import com.easydev.app.data.TeamBot
import com.easydev.app.data.TeamChannel
import com.easydev.app.data.TeamComputer
import com.easydev.app.data.TeamComputerFile
import com.easydev.app.data.TeamEngine
import com.easydev.app.data.TeamMessage
import com.easydev.app.data.TeamRun
import com.easydev.app.data.TeamSearchHit
import com.easydev.app.data.TeamSnapshot
import com.easydev.app.data.TeamTerminalResult
import com.easydev.app.data.TeamTrigger
import com.easydev.app.domain.ApiValidation
import com.easydev.app.domain.Urls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Team workspace client (companion JWT, same auth pattern as [ZenApi]):
 *   GET    /team                              -> {bots,channels,triggers,runs,approvals,engines,apps}
 *   POST   /team/bots                         create;  PATCH|PUT /team/bots/{id};  DELETE same
 *   POST   /team/bots/{id}/duplicate
 *   GET|POST /team/bots/{id}/messages         {content}
 *   POST|PATCH|DELETE /team/channels[/{id}];  GET|POST /team/channels/{id}/messages
 *   POST|PATCH|DELETE /team/triggers[/{id}];  POST /team/triggers/{id}/run|pause|resume
 *   POST   /team/approvals/{id}/decide        {decision:"allow"|"deny", approved:bool}
 *   POST|PATCH|DELETE /team/engines[/{id}]
 *   POST   /team/apps/{id}/connect            {token?}
 *   GET|PUT|DELETE /team/bots/{id}/memory
 *   GET    /team/search?q=…
 *   GET    /team/export;  POST /team/import
 *   GET    /team/bots/{id}/computer[?path=…]; POST /team/bots/{id}/computer/terminal {command}
 *
 * Parsing is alias-tolerant (numeric or string ids, camelCase or snake_case)
 * so small server-side naming differences do not break the client.
 */
class TeamApi(
    companionUrl: String,
    private val tokenProvider: () -> String,
    private val onUnauthorized: suspend (staleToken: String) -> String? = { null },
) {
    val baseUrl: String = Urls.normalize(companionUrl) ?: companionUrl.trimEnd('/')

    @Volatile
    private var refreshedToken: String? = null

    private fun currentToken(): String =
        refreshedToken?.takeIf { it.isNotBlank() } ?: tokenProvider()

    private suspend fun call(
        method: String,
        path: String,
        body: JSONObject? = null,
    ): JSONObject {
        suspend fun attempt(token: String): JSONObject = withContext(Dispatchers.IO) {
            val b = Request.Builder()
                .url(baseUrl + path)
                .header("Accept", "application/json")
                .header("User-Agent", "EasyDev-Android/1.0")
                .header("Authorization", "Bearer $token")
            when (method) {
                "GET" -> b.get()
                "DELETE" -> b.delete()
                else -> b.method(
                    method,
                    (body?.toString() ?: "{}")
                        .toRequestBody("application/json; charset=utf-8".toMediaType()),
                )
            }
            executeJson(b.build())
        }
        val token = currentToken()
        return try {
            attempt(token)
        } catch (e: ApiException) {
            if (e.status != 401) throw e
            val fresh = try {
                onUnauthorized(token)
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (x: Exception) {
                null
            }?.takeIf { it.isNotBlank() } ?: throw e
            refreshedToken = fresh
            attempt(fresh)
        }
    }

    /** Raw-text GET with the same auth + one 401 refresh (Markdown export). */
    private suspend fun callText(path: String): String {
        suspend fun attempt(token: String): String = withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(baseUrl + path)
                .header("Accept", "text/markdown, text/plain")
                .header("User-Agent", "EasyDev-Android/1.0")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            val response = try {
                Api.client.newCall(request).execute()
            } catch (e: Exception) {
                throw ApiException(
                    "Cannot reach team server at $baseUrl (${e.message ?: "network error"})."
                )
            }
            response.use {
                val text = it.body?.string() ?: ""
                if (!it.isSuccessful) {
                    val message = runCatching {
                        JSONObject(text).optString("error")
                    }.getOrDefault("").ifBlank { "HTTP ${it.code}" }
                    throw ApiException(message, it.code)
                }
                text
            }
        }
        val token = currentToken()
        return try {
            attempt(token)
        } catch (e: ApiException) {
            if (e.status != 401) throw e
            val fresh = try {
                onUnauthorized(token)
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (x: Exception) {
                null
            }?.takeIf { it.isNotBlank() } ?: throw e
            refreshedToken = fresh
            attempt(fresh)
        }
    }

    private fun executeJson(request: Request): JSONObject {
        val response = try {
            Api.client.newCall(request).execute()
        } catch (e: Exception) {
            throw ApiException("Cannot reach team server at $baseUrl (${e.message ?: "network error"}).")
        }
        response.use {
            val text = it.body?.string() ?: ""
            if (ApiValidation.looksLikeHtml(it.header("Content-Type"), text)) {
                throw ApiException(ApiValidation.HTML_ERROR, it.code)
            }
            val json = when {
                text.isBlank() -> JSONObject()
                text.trimStart().startsWith("[") -> try {
                    JSONObject().put("items", JSONArray(text))
                } catch (e: Exception) {
                    throw ApiException("Unexpected team response: ${text.take(160)}", it.code)
                }
                else -> try {
                    JSONObject(text)
                } catch (e: Exception) {
                    throw ApiException("Unexpected team response: ${text.take(160)}", it.code)
                }
            }
            if (!it.isSuccessful) {
                val message = json.optString("error").ifBlank {
                    json.optJSONObject("error")?.optString("message") ?: ""
                }.ifBlank { json.optString("message") }
                    .ifBlank { "HTTP ${it.code}" }
                throw ApiException(message, it.code)
            }
            return json
        }
    }

    /** PATCH first (Zen convention); retry as PUT if the route rejects it. */
    private suspend fun update(path: String, body: JSONObject): JSONObject =
        try {
            call("PATCH", path, body)
        } catch (e: ApiException) {
            if (e.status == 404 || e.status == 405 || e.status == 501) {
                call("PUT", path, body)
            } else throw e
        }

    // ---- snapshot ---------------------------------------------------------

    suspend fun snapshot(): TeamSnapshot {
        val json = call("GET", "/team")
        return TeamSnapshot(
            bots = json.objects("bots").map(::parseBot),
            channels = json.objects("channels").map(::parseChannel),
            triggers = json.objects("triggers").map(::parseTrigger),
            runs = json.objects("runs").map(::parseRun),
            approvals = json.objects("approvals").map(::parseApproval),
            engines = json.objects("engines").map(::parseEngine),
            apps = json.objects("apps").map(::parseApp),
        )
    }

    // ---- bots -------------------------------------------------------------

    suspend fun createBot(bot: TeamBot): TeamBot =
        parseBot(unwrap(call("POST", "/team/bots", botBody(bot)), "bot"), fallback = bot)

    suspend fun updateBot(bot: TeamBot): TeamBot =
        parseBot(
            unwrap(update("/team/bots/${seg(bot.id)}", botBody(bot)), "bot"),
            fallback = bot,
        )

    /** Pin / hide toggles without resending the whole profile. */
    suspend fun patchBot(id: String, fields: JSONObject) {
        update("/team/bots/${seg(id)}", fields)
    }

    suspend fun deleteBot(id: String) {
        call("DELETE", "/team/bots/${seg(id)}")
    }

    suspend fun duplicateBot(id: String): TeamBot =
        parseBot(unwrap(call("POST", "/team/bots/${seg(id)}/duplicate"), "bot"))

    suspend fun botMessages(botId: String): List<TeamMessage> =
        messagesOf(call("GET", "/team/bots/${seg(botId)}/messages"))

    suspend fun sendBotMessage(botId: String, content: String): List<TeamMessage> =
        messagesOf(
            call(
                "POST", "/team/bots/${seg(botId)}/messages",
                JSONObject().put("content", content),
            )
        )

    // ---- channels ---------------------------------------------------------

    suspend fun createChannel(channel: TeamChannel): TeamChannel =
        parseChannel(
            unwrap(call("POST", "/team/channels", channelBody(channel)), "channel"),
            fallback = channel,
        )

    suspend fun updateChannel(channel: TeamChannel): TeamChannel =
        parseChannel(
            unwrap(update("/team/channels/${seg(channel.id)}", channelBody(channel)), "channel"),
            fallback = channel,
        )

    suspend fun deleteChannel(id: String) {
        call("DELETE", "/team/channels/${seg(id)}")
    }

    suspend fun channelMessages(channelId: String): List<TeamMessage> =
        messagesOf(call("GET", "/team/channels/${seg(channelId)}/messages"))

    suspend fun sendChannelMessage(channelId: String, content: String): List<TeamMessage> =
        messagesOf(
            call(
                "POST", "/team/channels/${seg(channelId)}/messages",
                JSONObject().put("content", content),
            )
        )

    // ---- triggers ---------------------------------------------------------

    suspend fun createTrigger(trigger: TeamTrigger): TeamTrigger =
        parseTrigger(
            unwrap(call("POST", "/team/triggers", triggerBody(trigger)), "trigger"),
            fallback = trigger,
        )

    suspend fun updateTrigger(trigger: TeamTrigger): TeamTrigger =
        parseTrigger(
            unwrap(update("/team/triggers/${seg(trigger.id)}", triggerBody(trigger)), "trigger"),
            fallback = trigger,
        )

    suspend fun deleteTrigger(id: String) {
        call("DELETE", "/team/triggers/${seg(id)}")
    }

    suspend fun triggerAction(id: String, action: String) {
        require(action in setOf("run", "pause", "resume")) { "bad trigger action" }
        call("POST", "/team/triggers/${seg(id)}/$action")
    }

    // ---- approvals --------------------------------------------------------

    suspend fun decideApproval(id: String, allow: Boolean) {
        call(
            "POST", "/team/approvals/${seg(id)}/decide",
            JSONObject()
                .put("decision", if (allow) "allow" else "deny")
                .put("approved", allow),
        )
    }

    // ---- engines & apps ---------------------------------------------------

    suspend fun createEngine(engine: TeamEngine): TeamEngine =
        parseEngine(
            unwrap(call("POST", "/team/engines", engineBody(engine)), "engine"),
            fallback = engine,
        )

    suspend fun updateEngine(engine: TeamEngine): TeamEngine =
        parseEngine(
            unwrap(update("/team/engines/${seg(engine.id)}", engineBody(engine)), "engine"),
            fallback = engine,
        )

    suspend fun deleteEngine(id: String) {
        call("DELETE", "/team/engines/${seg(id)}")
    }

    /**
     * Connect an app with an API key/token and/or URL. Returns an OAuth URL
     * to open in the browser when the server starts an OAuth flow instead.
     */
    suspend fun connectApp(id: String, token: String?, url: String? = null): String? {
        val body = JSONObject()
        if (!token.isNullOrBlank()) {
            body.put("apiKey", token)
            body.put("token", token)
        }
        if (!url.isNullOrBlank()) body.put("url", url)
        val json = call("POST", "/team/apps/${seg(id)}/connect", body)
        return json.str("oauthUrl", "authUrl").takeIf { it.isNotBlank() }
    }

    suspend fun disconnectApp(id: String) {
        call("DELETE", "/team/apps/${seg(id)}/connect")
    }

    // ---- memory -----------------------------------------------------------

    /** Returns the bot's memory as editable text ("" when empty). */
    suspend fun botMemory(botId: String): String {
        val json = call("GET", "/team/bots/${seg(botId)}/memory")
        json.optString("memory").takeIf { it.isNotBlank() }?.let { return it }
        json.optString("text").takeIf { it.isNotBlank() }?.let { return it }
        val entries = json.optJSONArray("entries") ?: json.optJSONArray("items")
        if (entries != null) {
            return (0 until entries.length()).mapNotNull { i ->
                val o = entries.optJSONObject(i)
                when {
                    o != null -> o.optString("text").ifBlank { o.optString("content") }
                        .ifBlank { o.toString() }
                    else -> entries.optString(i)
                }.takeIf { it.isNotBlank() }
            }.joinToString("\n")
        }
        return ""
    }

    suspend fun saveBotMemory(botId: String, memory: String) {
        val body = JSONObject().put("memory", memory).put("text", memory)
        try {
            call("PUT", "/team/bots/${seg(botId)}/memory", body)
        } catch (e: ApiException) {
            if (e.status == 404 || e.status == 405 || e.status == 501) {
                call("POST", "/team/bots/${seg(botId)}/memory", body)
            } else throw e
        }
    }

    suspend fun clearBotMemory(botId: String) {
        saveBotMemory(botId, "")
    }

    // ---- search / export / import ----------------------------------------

    suspend fun search(query: String): List<TeamSearchHit> {
        val json = call("GET", "/team/search?q=${queryParam(query)}")
        val hits = mutableListOf<TeamSearchHit>()
        json.objects("results").forEach { o ->
            hits += TeamSearchHit(
                kind = o.str("kind", "type").ifBlank { "message" },
                id = o.idStr(),
                title = o.str("title", "name"),
                snippet = o.str("snippet", "content", "text", "description"),
                botId = o.str("botId", "bot_id"),
                channelId = o.str("channelId", "channel_id"),
            )
        }
        if (hits.isEmpty()) {
            json.objects("bots").forEach {
                val b = parseBot(it)
                hits += TeamSearchHit("bot", b.id, b.name, b.description, botId = b.id)
            }
            json.objects("channels").forEach {
                val c = parseChannel(it)
                hits += TeamSearchHit("channel", c.id, c.name, c.description, channelId = c.id)
            }
            json.objects("messages").forEach {
                val m = parseMessage(it)
                hits += TeamSearchHit(
                    "message", m.id, m.authorName, m.content,
                    botId = it.str("botId", "bot_id"),
                    channelId = it.str("channelId", "channel_id"),
                )
            }
        }
        return hits
    }

    /** Team export is Markdown text (for share sheet / clipboard). */
    suspend fun exportTeam(): String = callText("/team/export")

    suspend fun importTeam(raw: String) {
        // Accept raw Markdown, or a JSON wrapper carrying it.
        val markdown = runCatching {
            JSONObject(raw).optString("markdown")
        }.getOrDefault("").ifBlank { raw }
        call("POST", "/team/import", JSONObject().put("markdown", markdown))
    }

    // ---- computer ---------------------------------------------------------

    suspend fun computer(botId: String, path: String = ""): TeamComputer {
        val suffix = if (path.isBlank()) "" else "?path=${queryParam(path)}"
        val json = call("GET", "/team/bots/${seg(botId)}/computer$suffix")
        val files = json.objects("files").map { o ->
            TeamComputerFile(
                name = o.str("name").ifBlank { o.str("path").substringAfterLast('/') },
                path = o.str("path").ifBlank { o.str("name") },
                isDir = o.bool("isDirectory", "isDir", "is_dir", "directory") ||
                    o.str("type", "kind").equals("dir", true) ||
                    o.str("type", "kind").equals("directory", true),
                size = o.long("size"),
            )
        }
        return TeamComputer(
            status = json.str("status"),
            cwd = json.str("workspace", "cwd", "path", "root"),
            files = files,
            note = json.str("note", "message"),
        )
    }

    suspend fun computerTerminal(botId: String, command: String): TeamTerminalResult {
        val json = call(
            "POST", "/team/bots/${seg(botId)}/computer/terminal",
            JSONObject().put("command", command),
        )
        return TeamTerminalResult(
            stdout = json.str("stdout", "output", "result"),
            stderr = json.str("stderr", "error"),
            exitCode = if (json.has("exitCode") && !json.isNull("exitCode")) {
                json.optInt("exitCode")
            } else if (json.has("exit_code") && !json.isNull("exit_code")) {
                json.optInt("exit_code")
            } else null,
            cwd = json.str("cwd"),
            requiresApproval = json.optBoolean("requiresApproval"),
        )
    }

    // ---- bodies -----------------------------------------------------------

    private fun botBody(b: TeamBot): JSONObject = JSONObject()
        .put("name", b.name)
        .put("emoji", b.emoji)
        .put("role", b.description)
        .put("personality", b.personality)
        .put("instructions", b.instructions)
        .put("model", b.model)
        .put("engine", b.engineKind)
        .put("engineId", b.engineId)
        .put("approvalLevel", b.approvalMode)
        .put("computer", b.computerMode)
        .put("voice", b.voice)
        .put("memoryEnabled", b.memoryEnabled)
        .put("pinned", b.pinned)
        .put("hidden", b.hidden)

    private fun channelBody(c: TeamChannel): JSONObject = JSONObject()
        .put("name", c.name)
        .put("instructions", c.description)
        .put("memberIds", JSONArray(c.memberIds))
        .put("responder", c.responder)
        .put("leadBotId", c.leadBotId)

    private fun triggerBody(t: TeamTrigger): JSONObject = JSONObject()
        .put("name", t.name)
        .put("botId", t.botId)
        .put("kind", t.kind)
        .put("prompt", t.prompt)
        .put("enabled", t.enabled)
        .put("intervalMinutes", t.intervalMinutes ?: JSONObject.NULL)
        .put("weekdays", JSONArray(t.weekdays))
        .put("time", t.time)

    private fun engineBody(e: TeamEngine): JSONObject {
        val body = JSONObject()
            .put("name", e.name)
            .put("kind", e.kind)
            .put("command", e.command)
            .put("model", e.model)
            .put("endpoint", e.baseUrl)
            .put("args", JSONArray(e.args))
            .put("enabled", e.enabled)
        // apiKey absent = keep existing; only send a fresh one.
        if (e.apiKey.isNotBlank()) body.put("apiKey", e.apiKey)
        return body
    }

    // ---- parsing ----------------------------------------------------------

    private fun messagesOf(json: JSONObject): List<TeamMessage> {
        val arr = json.objects("messages").ifEmpty { json.objects("items") }
        if (arr.isNotEmpty()) return arr.map(::parseMessage)
        // Some servers answer a POST with just the new reply message.
        val single = json.optJSONObject("message") ?: json.optJSONObject("reply")
        return if (single != null) listOf(parseMessage(single)) else emptyList()
    }

    private fun unwrap(json: JSONObject, key: String): JSONObject =
        json.optJSONObject(key) ?: json

    private fun parseBot(o: JSONObject, fallback: TeamBot? = null): TeamBot = TeamBot(
        id = o.idStr().ifBlank { fallback?.id ?: "" },
        name = o.str("name", "title").ifBlank { fallback?.name ?: "Bot" },
        emoji = o.str("emoji", "avatar", "icon").ifBlank { fallback?.emoji ?: "" },
        color = o.str("color", "colour").ifBlank { fallback?.color ?: "" },
        description = o.str("role", "description", "bio", "about")
            .ifBlank { fallback?.description ?: "" },
        personality = o.str("personality").ifBlank { fallback?.personality ?: "" },
        instructions = o.str("instructions", "systemPrompt", "system_prompt", "prompt")
            .ifBlank { fallback?.instructions ?: "" },
        model = o.str("model").ifBlank { fallback?.model ?: "" },
        engineKind = o.str("engine").ifBlank { fallback?.engineKind ?: "zen" },
        // Present-but-null engineId means "no engine row": do not resurrect
        // the fallback when the user just cleared it.
        engineId = if (o.has("engineId")) o.str("engineId")
        else o.str("engine_id").ifBlank { fallback?.engineId ?: "" },
        approvalMode = o.str("approvalLevel", "approvalMode", "approval_mode", "approval")
            .ifBlank { fallback?.approvalMode ?: "ask" },
        computerMode = o.str("computer").ifBlank {
            when (o.boolOrNull("computerEnabled", "computer_enabled")) {
                true -> "server"
                false -> "none"
                null -> fallback?.computerMode ?: "server"
            }
        },
        voice = if (o.has("voice") && !o.isNull("voice")) o.str("voice")
        else if (o.boolOrNull("voiceEnabled", "voice_enabled") == true) "default"
        else fallback?.voice ?: "",
        memoryEnabled = o.boolOrNull("memoryEnabled", "memory_enabled", "memory")
            ?: fallback?.memoryEnabled ?: true,
        pinned = o.boolOrNull("pinned") ?: fallback?.pinned ?: false,
        hidden = o.boolOrNull("hidden") ?: fallback?.hidden ?: false,
        status = o.str("status"),
        lastMessage = o.str("lastMessage", "last_message", "preview"),
        unread = o.int("unread", "unreadCount"),
        updatedAt = o.long("updatedAt", "updated_at", "lastMessageAt"),
    )

    private fun parseChannel(o: JSONObject, fallback: TeamChannel? = null): TeamChannel {
        val members = mutableListOf<String>()
        listOf("memberIds", "member_ids", "botIds", "bot_ids", "members").forEach { key ->
            val arr = o.optJSONArray(key) ?: return@forEach
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i)
                val id = if (m != null) m.idStr() else arr.optString(i)
                if (id.isNotBlank() && id !in members) members += id
            }
        }
        return TeamChannel(
            id = o.idStr().ifBlank { fallback?.id ?: "" },
            name = o.str("name", "title").ifBlank { fallback?.name ?: "Channel" },
            emoji = o.str("emoji", "avatar", "icon").ifBlank { fallback?.emoji ?: "" },
            description = o.str("instructions", "description", "about")
                .ifBlank { fallback?.description ?: "" },
            memberIds = members.ifEmpty { fallback?.memberIds ?: emptyList() },
            responder = o.str("responder").ifBlank { fallback?.responder ?: "auto" },
            leadBotId = if (o.has("leadBotId")) o.str("leadBotId")
            else o.str("lead_bot_id").ifBlank { fallback?.leadBotId ?: "" },
            pinned = o.boolOrNull("pinned") ?: fallback?.pinned ?: false,
            hidden = o.boolOrNull("hidden") ?: fallback?.hidden ?: false,
            lastMessage = o.str("lastMessage", "last_message", "preview"),
            unread = o.int("unread", "unreadCount"),
            updatedAt = o.long("updatedAt", "updated_at", "lastMessageAt"),
        )
    }

    private fun parseTrigger(o: JSONObject, fallback: TeamTrigger? = null): TeamTrigger =
        TeamTrigger(
            id = o.idStr().ifBlank { fallback?.id ?: "" },
            name = o.str("name", "title").ifBlank { fallback?.name ?: "Trigger" },
            botId = o.str("botId", "bot_id").ifBlank { fallback?.botId ?: "" },
            channelId = o.str("channelId", "channel_id").ifBlank { fallback?.channelId ?: "" },
            kind = o.str("kind", "type").ifBlank { fallback?.kind ?: "manual" },
            schedule = o.str("schedule", "cron").ifBlank {
                listOfNotNull(
                    o.intOrNull("intervalMinutes")?.let { "every ${it}m" },
                    o.str("time").takeIf { it.isNotBlank() },
                ).joinToString(" · ").ifBlank { fallback?.schedule ?: "" }
            },
            keyword = o.str("keyword", "pattern").ifBlank { fallback?.keyword ?: "" },
            prompt = o.str("prompt", "message", "text", "action")
                .ifBlank { fallback?.prompt ?: "" },
            enabled = o.boolOrNull("enabled", "active")
                ?: (!o.str("status").equals("paused", true))
                    .takeIf { o.has("status") } ?: fallback?.enabled ?: true,
            status = o.str("status"),
            intervalMinutes = o.intOrNull("intervalMinutes") ?: fallback?.intervalMinutes,
            time = o.str("time").ifBlank { fallback?.time ?: "" },
            weekdays = o.intList("weekdays").ifEmpty { fallback?.weekdays ?: emptyList() },
            hasWebhookSecret = o.boolOrNull("hasWebhookSecret")
                ?: fallback?.hasWebhookSecret ?: false,
            webhookSecret = o.str("webhookSecret"),
            lastRunAt = o.long("lastRunAt", "last_run_at"),
            nextRunAt = o.long("nextRunAt", "next_run_at"),
        )

    private fun parseRun(o: JSONObject): TeamRun = TeamRun(
        id = o.idStr(),
        triggerId = o.str("triggerId", "trigger_id"),
        botId = o.str("botId", "bot_id"),
        title = o.str("title", "name", "triggerName"),
        status = o.str("status"),
        output = o.str("output", "result", "error", "message"),
        startedAt = o.long("startedAt", "started_at", "createdAt"),
        finishedAt = o.long("finishedAt", "finished_at"),
    )

    private fun parseApproval(o: JSONObject): TeamApproval = TeamApproval(
        id = o.idStr(),
        botId = o.str("botId", "bot_id"),
        botName = o.str("botName", "bot_name"),
        title = o.str("title", "name", "summary", "kind"),
        action = o.str("action", "tool", "kind", "type"),
        detail = listOf(
            o.str("command"), o.str("path"), o.str("content"),
            o.str("detail", "description", "target", "message"),
        ).filter { it.isNotBlank() }.distinct().joinToString("\n"),
        status = o.str("status").ifBlank { "pending" },
        createdAt = o.long("createdAt", "created_at"),
    )

    private fun parseEngine(o: JSONObject, fallback: TeamEngine? = null): TeamEngine =
        TeamEngine(
            id = o.idStr().ifBlank { fallback?.id ?: "" },
            name = o.str("name", "title").ifBlank { fallback?.name ?: "Engine" },
            kind = o.str("kind", "type").ifBlank { fallback?.kind ?: "custom" },
            command = o.str("command", "binary", "path").ifBlank { fallback?.command ?: "" },
            model = o.str("model").ifBlank { fallback?.model ?: "" },
            baseUrl = o.str("endpoint", "baseUrl", "base_url", "url")
                .ifBlank { fallback?.baseUrl ?: "" },
            args = o.stringList("args").ifEmpty { fallback?.args ?: emptyList() },
            hasKey = o.boolOrNull("hasKey") ?: fallback?.hasKey ?: false,
            enabled = o.boolOrNull("enabled") ?: fallback?.enabled ?: true,
            available = o.boolOrNull("available", "installed", "detected"),
            version = o.str("version"),
            status = o.str("status"),
        )

    private fun parseApp(o: JSONObject): TeamApp = TeamApp(
        id = o.idStr().ifBlank { o.str("slug", "key") },
        name = o.str("name", "title").ifBlank { "App" },
        emoji = o.str("emoji", "icon"),
        description = o.str("description", "about"),
        connected = o.boolOrNull("connected", "isConnected")
            ?: o.str("status").equals("connected", true),
        status = o.str("status"),
        authType = o.str("authType", "auth_type"),
    )

    private fun parseMessage(o: JSONObject): TeamMessage {
        val rawRole = o.str("role", "authorType", "author_type", "senderType", "sender_type")
        val role = when {
            rawRole.equals("user", true) || rawRole.equals("human", true) -> "user"
            rawRole.equals("system", true) -> "system"
            else -> "bot"
        }
        return TeamMessage(
            id = o.idStr(),
            role = role,
            authorId = o.str("authorBotId", "authorId", "author_id", "botId", "bot_id", "senderId"),
            authorName = o.str("authorName", "author_name", "botName", "bot_name", "name"),
            content = o.str("content", "text", "message", "body"),
            status = o.str("status"),
            createdAt = o.long("createdAt", "created_at", "timestamp", "time"),
        )
    }
}

private fun seg(id: String): String =
    URLEncoder.encode(id, "UTF-8").replace("+", "%20")

private fun queryParam(value: String): String = URLEncoder.encode(value, "UTF-8")

private fun JSONObject.objects(key: String): List<JSONObject> {
    val arr = optJSONArray(key) ?: return emptyList()
    return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
}

private fun JSONObject.idStr(): String {
    val raw = opt("id") ?: return ""
    return when (raw) {
        is Number -> {
            val d = raw.toDouble()
            if (d == d.toLong().toDouble()) d.toLong().toString() else raw.toString()
        }
        else -> raw.toString().takeIf { it != "null" } ?: ""
    }
}

private fun JSONObject.str(vararg keys: String): String {
    for (key in keys) {
        if (!has(key) || isNull(key)) continue
        val v = opt(key)
        val s = when (v) {
            is String -> v
            is Number, is Boolean -> v.toString()
            else -> continue
        }
        if (s.isNotBlank()) return s
    }
    return ""
}

private fun JSONObject.boolOrNull(vararg keys: String): Boolean? {
    for (key in keys) {
        if (!has(key) || isNull(key)) continue
        return when (val v = opt(key)) {
            is Boolean -> v
            is Number -> v.toInt() != 0
            is String -> v.equals("true", true) || v == "1" || v.equals("yes", true)
            is JSONObject -> v.optBoolean("enabled", true)
            else -> continue
        }
    }
    return null
}

private fun JSONObject.bool(vararg keys: String): Boolean = boolOrNull(*keys) ?: false

private fun JSONObject.intOrNull(vararg keys: String): Int? {
    for (key in keys) {
        if (!has(key) || isNull(key)) continue
        val v = opt(key)
        return when (v) {
            is Number -> v.toInt()
            is String -> v.toIntOrNull() ?: continue
            else -> continue
        }
    }
    return null
}

private fun JSONObject.intList(key: String): List<Int> {
    val arr = optJSONArray(key) ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        when (val v = arr.opt(i)) {
            is Number -> v.toInt()
            is String -> v.toIntOrNull()
            else -> null
        }
    }
}

private fun JSONObject.stringList(key: String): List<String> {
    val arr = optJSONArray(key) ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        arr.optString(i).takeIf { it.isNotBlank() }
    }
}

private fun JSONObject.int(vararg keys: String): Int {
    for (key in keys) if (has(key) && !isNull(key)) return optInt(key)
    return 0
}

private fun JSONObject.long(vararg keys: String): Long {
    for (key in keys) {
        if (!has(key) || isNull(key)) continue
        val v = opt(key)
        return when (v) {
            is Number -> v.toLong()
            is String -> v.toLongOrNull()
                ?: runCatching {
                    java.time.Instant.parse(v).toEpochMilli()
                }.getOrDefault(0L)
            else -> continue
        }
    }
    return 0L
}
