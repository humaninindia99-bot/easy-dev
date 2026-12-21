package com.easydev.companion

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Features catalog + companion-side chat sessions + organized settings.
 *
 * GET /features is the single discovery document clients render instead of
 * hard-coding lists: agents (free catalog + modes), tools with honest
 * availability, MCP server catalog, skills catalog, slash commands, media
 * and connect capabilities, and the endpoint map.
 *
 * Chat sessions live companion-side so share/export/fork/undo work the same
 * from the app and the website: POST/GET /chat/sessions, append messages,
 * fork (copy up to a point), export (JSON/Markdown), share (one-time-shown
 * token, hashed at rest, public read-only GET /chat/shared/{token}), undo.
 *
 * Settings are organized JSON sections (general/chat/connect/media/privacy)
 * with an allow-listed schema: GET/PUT /me/settings, PUT /me/settings/{section}.
 */

private data class CatalogItem(
    val id: String, val name: String, val description: String,
    val extra: Map<String, String> = emptyMap(),
    val available: Boolean = true,
    val availabilityNote: String? = null,
)

private fun CatalogItem.toJson(): JsonObject = buildJsonObject {
    put("id", id); put("name", name); put("description", description)
    put("available", available)
    availabilityNote?.let { put("availabilityNote", it) }
    extra.forEach { (k, v) -> put(k, v) }
}

private fun toolsCatalog(deps: ZenDeps): List<CatalogItem> {
    val env = deps.config.env
    val ffmpeg = commandAvailable("ffmpeg")
    val whisper = whisperUrl(env) != null || !env["WHISPER_CMD"].isNullOrBlank()
    return listOf(
        CatalogItem(
            "chat", "Chat (Zen gateway)", "OpenAI-compatible chat with streaming, tool-calling passthrough and provider fallback.",
            mapOf("endpoint" to "POST /v1/chat/completions"),
            available = deps.config.zenEnabled,
            availabilityNote = if (deps.config.zenEnabled) null else "ZEN_ENABLED=false on this server",
        ),
        CatalogItem(
            "terminal", "Server terminal", "Real shell in a per-user sandbox on the companion host.",
            mapOf("endpoint" to "POST /terminal/run"),
            available = terminalEnabled(env),
            availabilityNote = if (terminalEnabled(env)) null else "TERMINAL_ENABLED=false on this server",
        ),
        CatalogItem(
            "image-generation", "Image generation", "Generate images via Pollinations, fetched and stored server-side.",
            mapOf("endpoint" to "POST /media/generate-image", "provider" to "pollinations"),
        ),
        CatalogItem(
            "image-analysis", "Image analysis", "Vision description + OCR text (cloud vision pool, local moondream fallback).",
            mapOf("endpoint" to "POST /media/analyze-image"),
        ),
        CatalogItem(
            "video-analysis", "Video analysis", "ffmpeg frames described by the vision model + audio transcript.",
            mapOf("endpoint" to "POST /media/analyze-video"),
            available = ffmpeg,
            availabilityNote = if (ffmpeg) null else "ffmpeg not installed on the companion host",
        ),
        CatalogItem(
            "voice-transcription", "Voice transcription", "Groq/Mistral Whisper with local whisper fallback (WHISPER_URL / WHISPER_CMD / faster-whisper).",
            mapOf("endpoint" to "POST /media/analyze-voice"),
            available = whisper,
            availabilityNote = if (whisper) "local whisper configured; cloud keys also work"
                else "needs a Groq/Mistral key (Connect AI) or a local whisper service",
        ),
        CatalogItem(
            "file-extraction", "File / PDF extraction", "Text, PDF (pdftotext/OCR fallback) and archive metadata extraction for chat context.",
            mapOf("endpoint" to "POST /media/upload"),
        ),
        CatalogItem(
            "connect-ai", "Connect AI", "Bring your own provider API key (AES-GCM encrypted) or OAuth (OpenRouter/Google/GitHub); used before the free pool.",
            mapOf("endpoint" to "GET|POST /me/providers"),
        ),
        CatalogItem(
            "servers-proxy", "Saved servers + proxy", "Reach your easydev server through the companion without exposing its port.",
            mapOf("endpoint" to "ANY /proxy/{serverId}/..."),
        ),
        CatalogItem(
            "chat-sessions", "Chat sessions", "Companion-side sessions with share link, export, fork and undo.",
            mapOf("endpoint" to "POST|GET /chat/sessions"),
        ),
    )
}

private fun mcpCatalog(): List<CatalogItem> = listOf(
    CatalogItem(
        "filesystem", "Filesystem",
        "Read/write files in allowed directories (official MCP server).",
        mapOf(
            "transport" to "stdio",
            "command" to "npx -y @modelcontextprotocol/server-filesystem <allowed-dir>",
            "docsUrl" to "https://github.com/modelcontextprotocol/servers/tree/main/src/filesystem",
        ),
    ),
    CatalogItem(
        "github", "GitHub",
        "Repos, issues, PRs and code search via the GitHub MCP server.",
        mapOf(
            "transport" to "stdio",
            "command" to "npx -y @modelcontextprotocol/server-github",
            "requires" to "GITHUB_PERSONAL_ACCESS_TOKEN",
            "docsUrl" to "https://github.com/modelcontextprotocol/servers/tree/main/src/github",
        ),
    ),
    CatalogItem(
        "fetch", "Fetch",
        "Fetch web pages as markdown for the model.",
        mapOf(
            "transport" to "stdio",
            "command" to "uvx mcp-server-fetch",
            "docsUrl" to "https://github.com/modelcontextprotocol/servers/tree/main/src/fetch",
        ),
    ),
    CatalogItem(
        "memory", "Memory",
        "Persistent knowledge-graph memory across sessions.",
        mapOf(
            "transport" to "stdio",
            "command" to "npx -y @modelcontextprotocol/server-memory",
            "docsUrl" to "https://github.com/modelcontextprotocol/servers/tree/main/src/memory",
        ),
    ),
    CatalogItem(
        "playwright", "Playwright",
        "Browser automation: navigate, click, screenshot.",
        mapOf(
            "transport" to "stdio",
            "command" to "npx -y @playwright/mcp",
            "docsUrl" to "https://github.com/microsoft/playwright-mcp",
        ),
    ),
    CatalogItem(
        "context7", "Context7",
        "Up-to-date library documentation lookup.",
        mapOf(
            "transport" to "stdio",
            "command" to "npx -y @upstash/context7-mcp",
            "docsUrl" to "https://github.com/upstash/context7",
        ),
    ),
    CatalogItem(
        "sqlite", "SQLite",
        "Query and inspect a local SQLite database.",
        mapOf(
            "transport" to "stdio",
            "command" to "uvx mcp-server-sqlite --db-path <db.sqlite>",
            "docsUrl" to "https://github.com/modelcontextprotocol/servers/tree/main/src/sqlite",
        ),
    ),
)

private fun skillsCatalog(): List<CatalogItem> = listOf(
    CatalogItem("coding", "Coding agent", "Write, edit and debug complete runnable code with tools.", mapOf("mode" to "coding")),
    CatalogItem("assistant", "Assistant", "General chat, writing, translation and explanations in the user's language.", mapOf("mode" to "assistant")),
    CatalogItem("vision", "Vision", "Describe and read images, screenshots and video frames.", mapOf("mode" to "assistant")),
    CatalogItem("voice", "Voice", "Transcribe voice notes and audio files.", mapOf("mode" to "assistant")),
    CatalogItem("image-gen", "Image generation", "Create images from a prompt (Pollinations).", mapOf("mode" to "assistant")),
    CatalogItem("terminal", "Terminal", "Run shell commands in the per-user sandbox.", mapOf("mode" to "coding")),
    CatalogItem("web-research", "Web research", "Fetch and summarize web pages (via the fetch MCP server).", mapOf("mode" to "assistant")),
    CatalogItem("docs", "Documents", "Extract and summarize PDFs and text files.", mapOf("mode" to "assistant")),
)

private fun slashCommands(): List<CatalogItem> = listOf(
    CatalogItem("/help", "/help", "Show available commands and features.", mapOf("usage" to "/help")),
    CatalogItem("/model", "/model", "Switch the chat model/agent.", mapOf("usage" to "/model <model-id>")),
    CatalogItem("/connect", "/connect", "Connect your own provider key or OAuth account.", mapOf("usage" to "/connect")),
    CatalogItem("/image", "/image", "Generate an image from a prompt.", mapOf("usage" to "/image <prompt>")),
    CatalogItem("/attach", "/attach", "Attach an image, video, voice note or file for analysis.", mapOf("usage" to "/attach")),
    CatalogItem("/terminal", "/terminal", "Run a shell command in the sandbox.", mapOf("usage" to "/terminal <command>")),
    CatalogItem("/fork", "/fork", "Fork this chat session from the current point.", mapOf("usage" to "/fork")),
    CatalogItem("/share", "/share", "Create a read-only share link for this session.", mapOf("usage" to "/share")),
    CatalogItem("/export", "/export", "Export this session as Markdown or JSON.", mapOf("usage" to "/export [markdown|json]")),
    CatalogItem("/undo", "/undo", "Remove the last exchange from this session.", mapOf("usage" to "/undo")),
    CatalogItem("/clear", "/clear", "Start a fresh chat session.", mapOf("usage" to "/clear")),
    CatalogItem("/mcp", "/mcp", "List MCP servers and how to enable them.", mapOf("usage" to "/mcp")),
    CatalogItem("/skills", "/skills", "List available skills/modes.", mapOf("usage" to "/skills")),
    CatalogItem("/settings", "/settings", "Open organized settings.", mapOf("usage" to "/settings")),
)

/** Organized settings schema: section -> key -> (type, default JSON). */
private val SETTINGS_SCHEMA: Map<String, Map<String, Pair<String, JsonElement>>> = mapOf(
    "general" to mapOf(
        "language" to ("string" to JsonPrimitive("fa")),
        "theme" to ("string" to JsonPrimitive("dark")),
    ),
    "chat" to mapOf(
        "defaultModel" to ("string" to JsonPrimitive("auto")),
        "streaming" to ("boolean" to JsonPrimitive(true)),
        "temperature" to ("number" to JsonPrimitive(0.7)),
        "systemPrompt" to ("string" to JsonPrimitive("")),
    ),
    "connect" to mapOf(
        "preferOwnKey" to ("boolean" to JsonPrimitive(true)),
        "defaultProvider" to ("string" to JsonPrimitive("")),
    ),
    "media" to mapOf(
        "imageModel" to ("string" to JsonPrimitive("flux")),
        "imageWidth" to ("number" to JsonPrimitive(1024)),
        "imageHeight" to ("number" to JsonPrimitive(1024)),
        "transcriptionLanguage" to ("string" to JsonPrimitive("")),
    ),
    "privacy" to mapOf(
        "shareByDefault" to ("boolean" to JsonPrimitive(false)),
        "mediaRetentionHours" to ("number" to JsonPrimitive(72)),
    ),
)

/** Merges [incoming] into [section] over defaults, validating types. Error or merged object. */
internal fun mergeSettingsSection(
    section: String, stored: JsonObject?, incoming: JsonObject?,
): Pair<JsonObject?, String?> {
    val schema = SETTINGS_SCHEMA[section] ?: return null to "unknown settings section '$section'"
    val merged = mutableMapOf<String, JsonElement>()
    schema.forEach { (key, spec) -> merged[key] = spec.second }
    stored?.forEach { (key, value) -> if (key in schema) merged[key] = value }
    if (incoming != null) {
        for ((key, value) in incoming) {
            val spec = schema[key] ?: return null to "unknown setting '$section.$key'"
            val ok = when (spec.first) {
                "string" -> (value as? JsonPrimitive)?.isString == true &&
                    (value.jsonPrimitive.contentOrNull?.length ?: 0) <= 2000
                "boolean" -> (value as? JsonPrimitive)?.booleanOrNull != null
                "number" -> (value as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull() != null
                else -> false
            }
            if (!ok) return null to "setting '$section.$key' must be a ${spec.first}"
            merged[key] = value
        }
    }
    return JsonObject(merged) to null
}

private fun sessionJson(row: ChatSessionRow, messages: List<ChatMessageRow>? = null): JsonObject =
    buildJsonObject {
        put("id", row.id); put("title", row.title)
        row.model?.let { put("model", it) }
        put("createdAt", row.createdAt); put("updatedAt", row.updatedAt)
        put("shared", row.shared)
        row.forkedFrom?.let { put("forkedFrom", it) }
        put("messageCount", messages?.size ?: row.messageCount)
        if (messages != null) putJsonArray("messages") {
            messages.forEach { m ->
                add(buildJsonObject {
                    put("id", m.id); put("role", m.role)
                    put("content", m.content); put("createdAt", m.createdAt)
                })
            }
        }
    }

private fun exportMarkdown(row: ChatSessionRow, messages: List<ChatMessageRow>): String = buildString {
    appendLine("# ${row.title.ifBlank { "Easy Dev chat" }}")
    appendLine()
    row.model?.let { appendLine("- Model: `$it`") }
    appendLine("- Session: `${row.id}`")
    appendLine()
    for (m in messages) {
        appendLine("## ${m.role}")
        appendLine()
        appendLine(m.content)
        appendLine()
    }
}

fun Route.featuresRoutes(deps: ZenDeps) {
    val config = deps.config
    val db = deps.db

    suspend fun ApplicationCall.requireUser(): UserRow? {
        val user = resolveZenUser(this, deps)
        if (user == null) {
            respondError(
                HttpStatusCode.Unauthorized, "unauthorized",
                "unauthorized: send a JWT access token or personal API key (edz_…)",
            )
            return null
        }
        if (user.banned) {
            respondError(HttpStatusCode.Forbidden, "banned", "account is banned")
            return null
        }
        return user
    }

    fun featuresJson(): JsonObject = buildJsonObject {
        put("service", "easydev-companion")
        put("version", VERSION)
        putJsonArray("agents") {
            FREE_AGENTS.forEach { agent ->
                add(buildJsonObject {
                    put("id", agent.id); put("name", agent.name)
                    put("description", agent.description)
                    put("local", agent.isLocal)
                    agent.localModel?.let { put("targetModel", it) }
                    putJsonArray("capabilities") { agent.capabilities.forEach { add(JsonPrimitive(it)) } }
                    putJsonArray("badges") { agent.badges.forEach { add(JsonPrimitive(it)) } }
                })
            }
        }
        putJsonArray("modes") {
            add(buildJsonObject {
                put("id", "assistant"); put("name", "Assistant")
                put("description", "Chat, writing, media understanding and image generation.")
            })
            add(buildJsonObject {
                put("id", "coding"); put("name", "Coding agent")
                put("description", "Code with tools, terminal and saved easydev servers.")
            })
        }
        putJsonArray("tools") { toolsCatalog(deps).forEach { add(it.toJson()) } }
        putJsonArray("mcpServers") { mcpCatalog().forEach { add(it.toJson()) } }
        putJsonArray("skills") { skillsCatalog().forEach { add(it.toJson()) } }
        putJsonArray("slashCommands") { slashCommands().forEach { add(it.toJson()) } }
        putJsonObject("connect") {
            put("catalogUrl", "/connect/catalog")
            put("subscriptionNote", SUBSCRIPTION_NOTE)
            putJsonObject("oauth") {
                put("openrouter", oauthConfigured(config, "openrouter"))
                put("google", oauthConfigured(config, "google"))
                put("github", oauthConfigured(config, "github"))
            }
        }
        putJsonObject("media") {
            put("generateImage", "POST /media/generate-image")
            put("analyzeImage", "POST /media/analyze-image")
            put("analyzeVideo", "POST /media/analyze-video")
            put("analyzeVoice", "POST /media/analyze-voice")
            put("upload", "POST /media/upload")
            putJsonArray("imageModels") { pollinationsModels(config.env).forEach { add(JsonPrimitive(it)) } }
            put("ffmpeg", commandAvailable("ffmpeg"))
            put("localWhisper", whisperUrl(config.env) != null || !config.env["WHISPER_CMD"].isNullOrBlank())
            put("maxUploadBytes", config.mediaMaxBytes)
        }
        putJsonObject("sessions") {
            put("create", "POST /chat/sessions")
            put("list", "GET /chat/sessions")
            put("fork", "POST /chat/sessions/{id}/fork")
            put("export", "GET /chat/sessions/{id}/export?format=markdown|json")
            put("share", "POST /chat/sessions/{id}/share")
            put("undo", "POST /chat/sessions/{id}/undo")
        }
        putJsonObject("settings") {
            put("get", "GET /me/settings")
            put("update", "PUT /me/settings")
            putJsonArray("sections") { SETTINGS_SCHEMA.keys.forEach { add(JsonPrimitive(it)) } }
        }
    }

    get("/features") {
        call.respondText(featuresJson().toString(), ContentType.Application.Json)
    }
    get("/features/{section}") {
        val requested = call.parameters["section"] ?: ""
        val all = featuresJson()
        // Section keys are camelCase (mcpServers, slashCommands); match
        // case-insensitively but always answer with the canonical key.
        val section = all.keys.firstOrNull { it.equals(requested, ignoreCase = true) }
            ?: return@get call.respondError(
                HttpStatusCode.NotFound, "not_found",
                "unknown features section '$requested' (agents, modes, tools, mcpServers, skills, slashCommands, connect, media, sessions, settings)",
            )
        call.respondText(
            buildJsonObject { put(section, all.getValue(section)) }.toString(), ContentType.Application.Json,
        )
    }

    // ---- custom skills / MCP (per user; assistant + coding) ----
    fun customJson(row: CustomCatalogRow): JsonObject = buildJsonObject {
        put("id", row.id); put("kind", row.kind); put("mode", row.mode)
        put("name", row.name); put("description", row.description)
        put("detail", row.detail); put("enabled", row.enabled); put("custom", true)
        put("createdAt", row.createdAt); put("updatedAt", row.updatedAt)
    }
    for ((path, kind) in listOf("skills" to "skill", "mcp" to "mcp")) {
        get("/me/$path") {
            val user = call.requireUser() ?: return@get
            call.respondText(
                buildJsonObject {
                    putJsonArray("items") { db.customCatalog(user.id, kind).forEach { add(customJson(it)) } }
                }.toString(), ContentType.Application.Json,
            )
        }
        post("/me/$path") {
            val user = call.requireUser() ?: return@post
            val raw = runCatching { call.receiveText() }.getOrNull().orEmpty()
            val body = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()
                ?: return@post call.respondError(HttpStatusCode.BadRequest, "bad_request", "expected JSON object body")
            val name = body["name"]?.jsonPrimitive?.contentOrNull?.trim()?.take(120).orEmpty()
            if (name.isBlank()) {
                return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "name is required")
            }
            val mode = body["mode"]?.jsonPrimitive?.contentOrNull?.lowercase()
                ?.takeIf { it in setOf("assistant", "coding", "both") } ?: "both"
            val description = body["description"]?.jsonPrimitive?.contentOrNull?.trim()?.take(500).orEmpty()
            val detail = (body["detail"] ?: body["instructions"] ?: body["command"] ?: body["url"])
                ?.jsonPrimitive?.contentOrNull?.trim()?.take(4000).orEmpty()
            if (db.customCatalog(user.id, kind).size >= 100) {
                return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "too many custom items (max 100)")
            }
            val row = db.addCustomCatalog(user.id, kind, mode, name, description, detail)
            call.respondText(customJson(row).toString(), ContentType.Application.Json, HttpStatusCode.Created)
        }
        patch("/me/$path/{id}") {
            val user = call.requireUser() ?: return@patch
            val id = call.parameters["id"]?.toLongOrNull()
                ?: return@patch call.respondError(HttpStatusCode.BadRequest, "bad_request", "invalid id")
            val raw = runCatching { call.receiveText() }.getOrNull().orEmpty()
            val body = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()
                ?: return@patch call.respondError(HttpStatusCode.BadRequest, "bad_request", "expected JSON object body")
            val enabled = body["enabled"]?.jsonPrimitive?.booleanOrNull
                ?: return@patch call.respondError(HttpStatusCode.BadRequest, "validation_error", "enabled is required")
            if (!db.setCustomCatalogEnabled(user.id, kind, id, enabled)) {
                return@patch call.respondError(HttpStatusCode.NotFound, "not_found", "item not found")
            }
            call.respondText("""{"ok":true,"enabled":$enabled}""", ContentType.Application.Json)
        }
        delete("/me/$path/{id}") {
            val user = call.requireUser() ?: return@delete
            val id = call.parameters["id"]?.toLongOrNull()
                ?: return@delete call.respondError(HttpStatusCode.BadRequest, "bad_request", "invalid id")
            if (!db.deleteCustomCatalog(user.id, kind, id)) {
                return@delete call.respondError(HttpStatusCode.NotFound, "not_found", "item not found")
            }
            call.respondText("""{"ok":true}""", ContentType.Application.Json)
        }
    }

    // ---- chat sessions ----
    post("/chat/sessions") {
        val user = call.requireUser() ?: return@post
        val raw = runCatching { call.receiveText() }.getOrNull().orEmpty()
        val body = if (raw.isBlank()) JsonObject(emptyMap())
            else runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()
                ?: return@post call.respondError(HttpStatusCode.BadRequest, "bad_request", "expected JSON object body")
        val title = body["title"]?.jsonPrimitive?.contentOrNull?.trim()?.take(200) ?: ""
        val model = body["model"]?.jsonPrimitive?.contentOrNull?.trim()?.take(200)
        val messages = (body["messages"] as? JsonArray)?.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val role = obj["role"]?.jsonPrimitive?.contentOrNull?.lowercase() ?: return@mapNotNull null
            val content = obj["content"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            if (role !in setOf("user", "assistant", "system", "tool")) return@mapNotNull null
            role to content.take(100_000)
        } ?: emptyList()
        if (messages.size > 500) {
            return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "too many messages (max 500)")
        }
        val effectiveTitle = title.ifBlank {
            messages.firstOrNull { it.first == "user" }?.second?.take(60) ?: "New chat"
        }
        val row = io { db.createChatSession(user.id, effectiveTitle, model) }
        val stored = messages.map { (role, content) -> io { db.appendChatMessage(row.id, role, content) } }
        val fresh = io { db.chatSessionById(user.id, row.id) } ?: row
        call.respondText(
            sessionJson(fresh, stored).toString(), ContentType.Application.Json, HttpStatusCode.Created,
        )
    }

    get("/chat/sessions") {
        val user = call.requireUser() ?: return@get
        val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 500) ?: 100
        val rows = io { db.listChatSessions(user.id, limit) }
        call.respondText(buildJsonObject {
            putJsonArray("sessions") { rows.forEach { add(sessionJson(it)) } }
        }.toString(), ContentType.Application.Json)
    }

    get("/chat/sessions/{id}") {
        val user = call.requireUser() ?: return@get
        val id = call.parameters["id"] ?: return@get call.respondError(
            HttpStatusCode.BadRequest, "validation_error", "invalid session id",
        )
        val row = io { db.chatSessionById(user.id, id) }
            ?: return@get call.respondError(HttpStatusCode.NotFound, "session_not_found", "chat session not found")
        val messages = io { db.listChatMessages(id) }
        call.respondText(sessionJson(row, messages).toString(), ContentType.Application.Json)
    }

    suspend fun ApplicationCall.handleUpdateSession() {
        val user = requireUser() ?: return
        val id = parameters["id"] ?: return respondError(
            HttpStatusCode.BadRequest, "validation_error", "invalid session id",
        )
        val raw = runCatching { receiveText() }.getOrNull().orEmpty()
        val body = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: return respondError(HttpStatusCode.BadRequest, "bad_request", "expected JSON object body")
        val title = body["title"]?.jsonPrimitive?.contentOrNull?.trim()?.take(200)
        val model = body["model"]?.jsonPrimitive?.contentOrNull?.trim()?.take(200)
        val row = io { db.updateChatSession(user.id, id, title, model) }
            ?: return respondError(HttpStatusCode.NotFound, "session_not_found", "chat session not found")
        respondText(sessionJson(row).toString(), ContentType.Application.Json)
    }
    put("/chat/sessions/{id}") { call.handleUpdateSession() }
    patch("/chat/sessions/{id}") { call.handleUpdateSession() }

    delete("/chat/sessions/{id}") {
        val user = call.requireUser() ?: return@delete
        val id = call.parameters["id"] ?: return@delete call.respondError(
            HttpStatusCode.BadRequest, "validation_error", "invalid session id",
        )
        if (!io { db.deleteChatSession(user.id, id) }) {
            return@delete call.respondError(HttpStatusCode.NotFound, "session_not_found", "chat session not found")
        }
        call.respondText(
            buildJsonObject { put("ok", true); put("deleted", true); put("id", id) }.toString(),
            ContentType.Application.Json,
        )
    }

    post("/chat/sessions/{id}/messages") {
        val user = call.requireUser() ?: return@post
        val id = call.parameters["id"] ?: return@post call.respondError(
            HttpStatusCode.BadRequest, "validation_error", "invalid session id",
        )
        io { db.chatSessionById(user.id, id) }
            ?: return@post call.respondError(HttpStatusCode.NotFound, "session_not_found", "chat session not found")
        val raw = runCatching { call.receiveText() }.getOrNull().orEmpty()
        val body = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: return@post call.respondError(HttpStatusCode.BadRequest, "bad_request", "expected JSON object body")
        val items: List<Pair<String, String>> = when (val arr = body["messages"] as? JsonArray) {
            null -> {
                val role = body["role"]?.jsonPrimitive?.contentOrNull?.lowercase()
                val content = body["content"]?.jsonPrimitive?.contentOrNull
                if (role == null || content == null) emptyList() else listOf(role to content)
            }
            else -> arr.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val role = obj["role"]?.jsonPrimitive?.contentOrNull?.lowercase() ?: return@mapNotNull null
                val content = obj["content"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                role to content
            }
        }
        if (items.isEmpty() || items.size > 500) {
            return@post call.respondError(
                HttpStatusCode.BadRequest, "validation_error",
                "expected {role,content} or {messages:[...]} (max 500)",
            )
        }
        if (items.any { it.first !in setOf("user", "assistant", "system", "tool") }) {
            return@post call.respondError(
                HttpStatusCode.BadRequest, "validation_error",
                "role must be user, assistant, system or tool",
            )
        }
        val stored = items.map { (role, content) ->
            io { db.appendChatMessage(id, role, content.take(100_000)) }
        }
        val row = io { db.chatSessionById(user.id, id) }!!
        call.respondText(
            sessionJson(row, io { db.listChatMessages(id) }).toString(),
            ContentType.Application.Json, HttpStatusCode.Created,
        )
    }

    post("/chat/sessions/{id}/fork") {
        val user = call.requireUser() ?: return@post
        val id = call.parameters["id"] ?: return@post call.respondError(
            HttpStatusCode.BadRequest, "validation_error", "invalid session id",
        )
        val source = io { db.chatSessionById(user.id, id) }
            ?: return@post call.respondError(HttpStatusCode.NotFound, "session_not_found", "chat session not found")
        val raw = runCatching { call.receiveText() }.getOrNull().orEmpty()
        val body = if (raw.isBlank()) JsonObject(emptyMap())
            else runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: JsonObject(emptyMap())
        val upToMessageId = body["upToMessageId"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
        val upToIndex = body["upToIndex"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
        val title = body["title"]?.jsonPrimitive?.contentOrNull?.trim()?.take(200)
            ?: (source.title + " (fork)").take(200)
        val all = io { db.listChatMessages(id) }
        val copied = when {
            upToMessageId != null -> all.takeWhile { it.id <= upToMessageId }
            upToIndex != null -> all.take((upToIndex + 1).coerceIn(0, all.size))
            else -> all
        }
        val fork = io { db.createChatSession(user.id, title, source.model, forkedFrom = id) }
        val stored = copied.map { io { db.appendChatMessage(fork.id, it.role, it.content) } }
        val fresh = io { db.chatSessionById(user.id, fork.id) } ?: fork
        audit(db, user.id, "chat_forked", call, config, detail = "$id->${fork.id}")
        call.respondText(
            sessionJson(fresh, stored).toString(), ContentType.Application.Json, HttpStatusCode.Created,
        )
    }

    get("/chat/sessions/{id}/export") {
        val user = call.requireUser() ?: return@get
        val id = call.parameters["id"] ?: return@get call.respondError(
            HttpStatusCode.BadRequest, "validation_error", "invalid session id",
        )
        val row = io { db.chatSessionById(user.id, id) }
            ?: return@get call.respondError(HttpStatusCode.NotFound, "session_not_found", "chat session not found")
        val messages = io { db.listChatMessages(id) }
        val format = call.request.queryParameters["format"]?.lowercase() ?: "json"
        if (format == "markdown" || format == "md") {
            call.response.header(
                io.ktor.http.HttpHeaders.ContentDisposition,
                "attachment; filename=\"easydev-chat-$id.md\"",
            )
            call.respondText(exportMarkdown(row, messages), ContentType.Text.Plain)
        } else {
            call.response.header(
                io.ktor.http.HttpHeaders.ContentDisposition,
                "attachment; filename=\"easydev-chat-$id.json\"",
            )
            call.respondText(sessionJson(row, messages).toString(), ContentType.Application.Json)
        }
    }

    post("/chat/sessions/{id}/share") {
        val user = call.requireUser() ?: return@post
        val id = call.parameters["id"] ?: return@post call.respondError(
            HttpStatusCode.BadRequest, "validation_error", "invalid session id",
        )
        io { db.chatSessionById(user.id, id) }
            ?: return@post call.respondError(HttpStatusCode.NotFound, "session_not_found", "chat session not found")
        val token = "eds_" + randomUrlToken(32)
        io { db.setChatShareHash(user.id, id, hashToken(token)) }
        audit(db, user.id, "chat_shared", call, config, detail = id)
        call.respondText(buildJsonObject {
            put("ok", true); put("shared", true)
            put("shareToken", token)
            put("shareUrl", "${publicOrigin(call, config)}/chat/shared/$token")
            put("note", "Share token is shown once; creating a new share revokes the old link.")
        }.toString(), ContentType.Application.Json)
    }

    delete("/chat/sessions/{id}/share") {
        val user = call.requireUser() ?: return@delete
        val id = call.parameters["id"] ?: return@delete call.respondError(
            HttpStatusCode.BadRequest, "validation_error", "invalid session id",
        )
        if (!io { db.setChatShareHash(user.id, id, null) }) {
            return@delete call.respondError(HttpStatusCode.NotFound, "session_not_found", "chat session not found")
        }
        call.respondText(
            buildJsonObject { put("ok", true); put("shared", false) }.toString(),
            ContentType.Application.Json,
        )
    }

    get("/chat/shared/{token}") {
        val token = call.parameters["token"]?.takeIf { it.isNotBlank() }
            ?: return@get call.respondError(HttpStatusCode.BadRequest, "validation_error", "invalid share token")
        val row = io { db.chatSessionByShareHash(hashToken(token)) }
            ?: return@get call.respondError(
                HttpStatusCode.NotFound, "share_not_found", "shared chat not found or link revoked",
            )
        val messages = io { db.listChatMessages(row.id) }
        call.respondText(buildJsonObject {
            put("shared", true)
            put("session", sessionJson(row, messages))
        }.toString(), ContentType.Application.Json)
    }

    post("/chat/sessions/{id}/undo") {
        val user = call.requireUser() ?: return@post
        val id = call.parameters["id"] ?: return@post call.respondError(
            HttpStatusCode.BadRequest, "validation_error", "invalid session id",
        )
        io { db.chatSessionById(user.id, id) }
            ?: return@post call.respondError(HttpStatusCode.NotFound, "session_not_found", "chat session not found")
        val raw = runCatching { call.receiveText() }.getOrNull().orEmpty()
        val body = if (raw.isBlank()) JsonObject(emptyMap())
            else runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: JsonObject(emptyMap())
        val explicitCount = body["count"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
        val messages = io { db.listChatMessages(id) }
        // Default: undo the last exchange (assistant reply + its user prompt).
        val count = explicitCount?.coerceIn(1, 500) ?: when {
            messages.isEmpty() -> 0
            messages.last().role == "assistant" &&
                messages.getOrNull(messages.size - 2)?.role == "user" -> 2
            else -> 1
        }
        val removed = if (count == 0) 0 else io { db.deleteLastChatMessages(id, count) }
        val row = io { db.chatSessionById(user.id, id) }!!
        call.respondText(buildJsonObject {
            put("ok", true); put("removed", removed)
            put("session", sessionJson(row, io { db.listChatMessages(id) }))
        }.toString(), ContentType.Application.Json)
    }

    // ---- organized settings (JWT only, like other /me account data) ----
    authenticate("auth-jwt") {
        get("/me/settings") {
            val uid = call.userId() ?: return@get call.respondError(
                HttpStatusCode.Unauthorized, "unauthorized", "unauthorized",
            )
            val stored = io { db.userSettings(uid) }
            call.respondText(buildJsonObject {
                putJsonObject("settings") {
                    SETTINGS_SCHEMA.keys.forEach { section ->
                        val storedObj = stored[section]?.let {
                            runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull()
                        }
                        val (merged, _) = mergeSettingsSection(section, storedObj, null)
                        put(section, merged ?: JsonObject(emptyMap()))
                    }
                }
                putJsonArray("sections") { SETTINGS_SCHEMA.keys.forEach { add(JsonPrimitive(it)) } }
            }.toString(), ContentType.Application.Json)
        }

        put("/me/settings") {
            val uid = call.userId() ?: return@put call.respondError(
                HttpStatusCode.Unauthorized, "unauthorized", "unauthorized",
            )
            val raw = runCatching { call.receiveText() }.getOrNull().orEmpty()
            val body = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()
                ?: return@put call.respondError(HttpStatusCode.BadRequest, "bad_request", "expected JSON object body")
            val incoming = (body["settings"] as? JsonObject) ?: body
            val stored = io { db.userSettings(uid) }
            val result = mutableMapOf<String, JsonObject>()
            for ((section, value) in incoming) {
                val sectionObj = value as? JsonObject
                    ?: return@put call.respondError(
                        HttpStatusCode.BadRequest, "validation_error", "settings.$section must be an object",
                    )
                val storedObj = stored[section]?.let {
                    runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull()
                }
                val (merged, error) = mergeSettingsSection(section, storedObj, sectionObj)
                if (error != null || merged == null) {
                    return@put call.respondError(HttpStatusCode.BadRequest, "validation_error", error ?: "invalid settings")
                }
                result[section] = merged
            }
            result.forEach { (section, merged) -> io { db.saveUserSetting(uid, section, merged.toString()) } }
            val allStored = io { db.userSettings(uid) }
            call.respondText(buildJsonObject {
                putJsonObject("settings") {
                    SETTINGS_SCHEMA.keys.forEach { section ->
                        val storedObj = allStored[section]?.let {
                            runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull()
                        }
                        val (merged, _) = mergeSettingsSection(section, storedObj, null)
                        put(section, merged ?: JsonObject(emptyMap()))
                    }
                }
            }.toString(), ContentType.Application.Json)
        }

        put("/me/settings/{section}") {
            val uid = call.userId() ?: return@put call.respondError(
                HttpStatusCode.Unauthorized, "unauthorized", "unauthorized",
            )
            val section = call.parameters["section"]?.lowercase() ?: ""
            if (section !in SETTINGS_SCHEMA) {
                return@put call.respondError(
                    HttpStatusCode.BadRequest, "validation_error",
                    "unknown settings section '$section' (${SETTINGS_SCHEMA.keys.joinToString(", ")})",
                )
            }
            val raw = runCatching { call.receiveText() }.getOrNull().orEmpty()
            val body = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()
                ?: return@put call.respondError(HttpStatusCode.BadRequest, "bad_request", "expected JSON object body")
            val storedObj = io { db.userSettings(uid) }[section]?.let {
                runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull()
            }
            val (merged, error) = mergeSettingsSection(section, storedObj, body)
            if (error != null || merged == null) {
                return@put call.respondError(HttpStatusCode.BadRequest, "validation_error", error ?: "invalid settings")
            }
            io { db.saveUserSetting(uid, section, merged.toString()) }
            call.respondText(buildJsonObject {
                put("section", section); put(section, merged)
            }.toString(), ContentType.Application.Json)
        }
    }
}
