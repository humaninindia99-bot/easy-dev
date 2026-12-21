package com.easydev.app.network

import com.easydev.app.data.AgentInfo
import com.easydev.app.data.CatalogItem
import com.easydev.app.data.ChatMessage
import com.easydev.app.data.ModelInfo
import com.easydev.app.data.MsgRole
import com.easydev.app.data.PermissionRequest
import com.easydev.app.data.ServerProfile
import com.easydev.app.data.SessionInfo
import com.easydev.app.data.TodoItem
import com.easydev.app.domain.ApiValidation
import com.easydev.app.domain.Urls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.CertificatePinner
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class ApiException(message: String, val status: Int = 0) : Exception(message)

data class Health(val ok: Boolean, val version: String?, val endpoint: String)
data class SseEvent(val type: String, val sessionId: String?, val data: JSONObject?)

/**
 * Easy Dev server client.
 *
 * Server endpoints (packages/server/src/index.ts):
 *   GET  /global/health            {healthy, version}   (+ future GET /health {ok, version})
 *   GET  /event                    SSE: message.token, tool.called, tool.result,
 *                                  permission.request/resolved, todo.updated, session.idle
 *   GET|POST /session, GET|DELETE /session/{id}
 *   GET|POST /session/{id}/message, POST .../fork|share|compact|undo|redo,
 *   DELETE .../share, GET .../export?format=, GET .../diff
 *   GET /agent, GET /provider, GET /config, GET /command, GET /stats
 *   GET /file?query=, GET /find/file?query=
 *   GET /permission, POST /permission/{id} {reply: once|always|reject}
 * Optional / not-yet-on-server (graceful errors): PATCH /session/{id} (rename),
 *   POST /session/{id}/abort, git endpoints, /terminal, /file/content.
 */
class Api(private val profile: ServerProfile) {

    val baseUrl: String = Urls.normalize(profile.url) ?: profile.url.trimEnd('/')

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        /**
         * Regular requests: bounded end-to-end by callTimeout so a hung
         * server can never wedge the UI; retryOnConnectionFailure lets
         * OkHttp transparently retry idempotent connection drops.
         */

        /**
         * SPKI pins for easy-dev.aivern.online (leaf + Let's Encrypt YR2
         * intermediate, taken from the server cert). Any pin in the chain
         * matching is enough, so leaf renewal keeps working. Other hosts
         * (self-hosted servers) are unaffected.
         */
        val certificatePinner: CertificatePinner = CertificatePinner.Builder()
            .add("easy-dev.aivern.online", "sha256/3OYvORN/uwGkx6sT+KFW4Qe99agiSh++qI8nero6OB8=")
            .add("easy-dev.aivern.online", "sha256/nWN7PSep5XDQdge5zK24CnCRXHr3KvzhKEGxsdqCX9E=")
            .build()

        val client: OkHttpClient = OkHttpClient.Builder()
            .certificatePinner(certificatePinner)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        /**
         * Long-lived client for SSE + prompt POSTs (agent runs can take
         * minutes): no read/call timeout, but connect/write stay bounded and
         * HTTP/2 pings every 20s detect dead peers so SSE can reconnect.
         */
        val streamingClient: OkHttpClient = OkHttpClient.Builder()
            .certificatePinner(certificatePinner)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        /**
         * Media upload + server-side analysis (vision/ffmpeg/whisper can
         * take minutes): bounded at 4 minutes so the UI never wedges on
         * "uploading…" forever, but long enough for real analysis.
         */
        val uploadClient: OkHttpClient = OkHttpClient.Builder()
            .certificatePinner(certificatePinner)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(240, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .callTimeout(240, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private fun requestBuilder(path: String): Request.Builder {
        val b = Request.Builder()
            .url(baseUrl + path)
            .header("Accept", "application/json")
            .header("User-Agent", "EasyDev-Android/1.0")
        if (profile.token.isNotBlank()) b.header("Authorization", "Bearer ${profile.token}")
        return b
    }

    private suspend fun execute(req: Request, longRunning: Boolean = false): Pair<Int, String> =
        suspendCancellableCoroutine { cont ->
            val call = (if (longRunning) streamingClient else client).newCall(req)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(ApiException(describe(e)))
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        response.use {
                            val body = it.body?.string() ?: ""
                            val contentType = it.header("Content-Type")
                            if (ApiValidation.looksLikeHtml(contentType, body)) {
                                if (cont.isActive) {
                                    cont.resumeWithException(
                                        ApiException(ApiValidation.HTML_ERROR, it.code)
                                    )
                                }
                                return
                            }
                            if (cont.isActive) cont.resume(it.code to body)
                        }
                    } catch (e: IOException) {
                        // Body read failed mid-response (drop/timeout): surface
                        // it instead of crashing the OkHttp dispatcher thread.
                        if (cont.isActive) cont.resumeWithException(ApiException(describe(e)))
                    }
                }
            })
        }

    private fun describe(e: IOException): String = when (e) {
        is SocketTimeoutException ->
            "Timed out reaching $baseUrl. Check the connection and retry."
        is UnknownHostException ->
            "Cannot resolve the server address in $baseUrl. Check the URL / DNS."
        else ->
            "Cannot reach $baseUrl (${e.message ?: "network error"}). Is the server running?"
    }

    private suspend fun raw(
        method: String,
        path: String,
        body: JSONObject? = null,
        expectJson: Boolean = true,
        longRunning: Boolean = false,
    ): String {
        val builder = requestBuilder(path)
        when (method) {
            "GET" -> builder.get()
            "DELETE" -> builder.delete()
            "POST" -> builder.post((body?.toString() ?: "{}").toRequestBody(JSON_MEDIA))
            "PATCH" -> builder.patch((body?.toString() ?: "{}").toRequestBody(JSON_MEDIA))
            else -> builder.method(method, body?.toString()?.toRequestBody(JSON_MEDIA))
        }
        val (status, text) = execute(builder.build(), longRunning)
        ApiValidation.validate(null, text, expectJson)?.let { throw ApiException(it, status) }
        if (status !in 200..299) {
            val msg = try {
                JSONObject(text).optString("error").ifBlank { text.take(300) }
            } catch (e: Exception) {
                text.take(300)
            }
            throw ApiException("HTTP $status: $msg", status)
        }
        return text
    }

    private suspend fun getJson(path: String): JSONObject = JSONObject(raw("GET", path).ifBlank { "{}" })
    private suspend fun getJsonArray(path: String): JSONArray = JSONArray(raw("GET", path).ifBlank { "[]" })
    private suspend fun postJson(path: String, body: JSONObject = JSONObject(), longRunning: Boolean = false): JSONObject {
        val text = raw("POST", path, body, longRunning = longRunning)
        return if (text.isBlank()) JSONObject() else JSONObject(text)
    }

    // ---- health -----------------------------------------------------------

    /** Tries GET /health {ok,version} first, falls back to /global/health {healthy,version}. */
    suspend fun health(): Health {
        var lastError: Exception? = null
        for (path in listOf("/health", "/global/health")) {
            try {
                val text = raw("GET", path)
                val parsed = ApiValidation.parseHealth(text)
                if (parsed != null && parsed.ok) return Health(true, parsed.version, path)
                if (parsed != null) throw ApiException("Server reported unhealthy at $path")
                throw ApiException("Unexpected health response from $path: ${text.take(120)}")
            } catch (e: ApiException) {
                if (e.message == ApiValidation.HTML_ERROR) throw e
                lastError = e
                if (e.status != 404 && e.status != 0) throw e
            }
        }
        throw lastError ?: ApiException("Health check failed for $baseUrl")
    }

    // ---- catalogue --------------------------------------------------------

    suspend fun agents(): List<AgentInfo> {
        val arr = getJsonArray("/agent")
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            AgentInfo(o.optString("name"), o.optString("description"), o.optString("mode", "primary"))
        }.filter { it.name.isNotEmpty() }
    }

    suspend fun models(): List<ModelInfo> {
        val arr = getJsonArray("/provider")
        val out = mutableListOf<ModelInfo>()
        for (i in 0 until arr.length()) {
            val p = arr.getJSONObject(i)
            val models = p.optJSONArray("models") ?: continue
            for (j in 0 until models.length()) {
                val m = models.optJSONObject(j)
                val id = m?.optString("id") ?: models.optString(j)
                if (id.isNotBlank()) out += ModelInfo(id, p.optString("id"), p.optString("name", p.optString("id")))
            }
        }
        return out
    }

    /**
     * Sends a provider API key to the server config when an endpoint exists.
     * Returns true when the server accepted it. Current server only exposes
     * GET /config, so callers store the key locally as a fallback.
     */
    suspend fun setProviderKey(provider: String, key: String): Boolean {
        val attempts = listOf(
            "POST" to "/config/provider",
            "PUT" to "/config",
            "POST" to "/config",
            "POST" to "/provider/$provider/key",
            "POST" to "/auth/$provider",
        )
        for ((method, path) in attempts) {
            try {
                val body = JSONObject()
                    .put("provider", provider)
                    .put("providerId", provider)
                    .put("apiKey", key)
                    .put("key", key)
                raw(method, path, body)
                return true
            } catch (e: ApiException) {
                if (e.status != 404 && e.status != 405) throw e
            }
        }
        return false
    }

    suspend fun configModel(): String = runCatching { getJson("/config").optString("model") }.getOrDefault("")

    suspend fun stats(): JSONObject = getJson("/stats")

    // ---- catalogue: tools / MCP / skills / commands ------------------------
    // /agent and /command exist on the server today; /tool, /mcp and /skill
    // are probed defensively and fall back to what GET /config declares
    // (config.mcp servers, config.tools toggles) so the Tools screen shows
    // real state either way instead of an error.

    private fun parseCatalog(text: String, kind: String): List<CatalogItem> {
        val trimmed = text.trim()
        val items = mutableListOf<CatalogItem>()
        fun addObject(o: JSONObject, fallbackName: String = "") {
            val name = o.optString("name").ifBlank { o.optString("id") }
                .ifBlank { fallbackName }
            if (name.isBlank()) return
            val detail = listOf(
                o.optString("mode"), o.optString("command"), o.optString("url"),
                o.optString("path"), o.optString("type"),
                if (o.has("enabled")) "enabled=${o.optBoolean("enabled")}" else "",
                if (o.has("disabled")) "disabled=${o.optBoolean("disabled")}" else "",
            ).filter { it.isNotBlank() }.joinToString(" · ")
            items += CatalogItem(
                name = name,
                description = o.optString("description").ifBlank { o.optString("desc") },
                detail = detail,
                kind = kind,
            )
        }
        runCatching {
            when {
                trimmed.startsWith("[") -> {
                    val arr = JSONArray(trimmed)
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i)
                        if (o != null) addObject(o)
                        else arr.optString(i).takeIf { it.isNotBlank() }?.let {
                            items += CatalogItem(name = it, kind = kind)
                        }
                    }
                }
                trimmed.startsWith("{") -> {
                    val root = JSONObject(trimmed)
                    val nested = listOf(kind, kind + "s", "items", "data")
                        .firstNotNullOfOrNull { root.optJSONArray(it) }
                    if (nested != null) {
                        for (i in 0 until nested.length()) {
                            nested.optJSONObject(i)?.let { addObject(it) }
                        }
                    } else {
                        root.keys().forEach { key ->
                            val value = root.optJSONObject(key)
                            if (value != null) addObject(value, fallbackName = key)
                            else items += CatalogItem(
                                name = key,
                                detail = root.opt(key)?.toString().orEmpty(),
                                kind = kind,
                            )
                        }
                    }
                }
            }
        }
        return items.distinctBy { it.name }.sortedBy { it.name.lowercase() }
    }

    /** GET /command — custom slash commands defined on the server. */
    suspend fun commands(): List<CatalogItem> =
        parseCatalog(raw("GET", "/command"), "command")

    /** Tools: probe /tool(s), else the config.tools enable/disable map. */
    suspend fun tools(): Pair<List<CatalogItem>, Boolean> {
        for (path in listOf("/tool", "/tools", "/experimental/tool")) {
            try {
                val items = parseCatalog(raw("GET", path), "tool")
                if (items.isNotEmpty()) return items to true
            } catch (e: ApiException) {
                if (e.status != 404 && e.status != 405) throw e
            }
        }
        val config = runCatching { getJson("/config") }.getOrNull()
        val toggles = config?.optJSONObject("tools")
        val items = mutableListOf<CatalogItem>()
        toggles?.keys()?.forEach { name ->
            items += CatalogItem(
                name = name,
                detail = if (toggles.optBoolean(name, true)) "enabled" else "disabled",
                kind = "tool",
            )
        }
        return items.sortedBy { it.name.lowercase() } to false
    }

    /** MCP servers: probe /mcp, else config.mcp declarations. */
    suspend fun mcpServers(): Pair<List<CatalogItem>, Boolean> {
        for (path in listOf("/mcp", "/experimental/mcp")) {
            try {
                val items = parseCatalog(raw("GET", path), "mcp")
                if (items.isNotEmpty()) return items to true
            } catch (e: ApiException) {
                if (e.status != 404 && e.status != 405) throw e
            }
        }
        val config = runCatching { getJson("/config") }.getOrNull()
        val declared = config?.optJSONObject("mcp")
        val items = mutableListOf<CatalogItem>()
        declared?.keys()?.forEach { name ->
            val entry = declared.optJSONObject(name)
            val detail = listOfNotNull(
                entry?.optString("type")?.takeIf { it.isNotBlank() },
                entry?.optString("command")?.takeIf { it.isNotBlank() },
                entry?.optString("url")?.takeIf { it.isNotBlank() },
                entry?.optJSONArray("args")?.let { args ->
                    (0 until args.length()).joinToString(" ") { args.optString(it) }
                }?.takeIf { it.isNotBlank() },
                if (entry?.has("enabled") == true) {
                    if (entry.optBoolean("enabled", true)) "enabled" else "disabled"
                } else null,
            ).joinToString(" · ")
            items += CatalogItem(name = name, detail = detail, kind = "mcp")
        }
        return items.sortedBy { it.name.lowercase() } to false
    }

    /** Skills: probe /skill(s); no config fallback exists yet. */
    suspend fun skills(): Pair<List<CatalogItem>, Boolean> {
        for (path in listOf("/skill", "/skills", "/experimental/skill")) {
            try {
                val items = parseCatalog(raw("GET", path), "skill")
                if (items.isNotEmpty()) return items to true
            } catch (e: ApiException) {
                if (e.status != 404 && e.status != 405) throw e
            }
        }
        return emptyList<CatalogItem>() to false
    }

    // ---- sessions ---------------------------------------------------------

    private fun parseSession(o: JSONObject): SessionInfo = SessionInfo(
        id = o.optString("id"),
        title = o.optString("title", "New session"),
        agent = o.optString("agent", "build"),
        model = if (o.isNull("model")) null else o.optString("model").ifBlank { null },
        directory = o.optString("directory"),
        shareId = if (o.isNull("shareID")) null else o.optString("shareID").ifBlank { null },
        cost = o.optDouble("cost", 0.0),
        inputTokens = o.optLong("inputTokens", 0),
        outputTokens = o.optLong("outputTokens", 0),
        created = o.optLong("created", 0),
        updated = o.optLong("updated", 0),
    )

    suspend fun sessions(): List<SessionInfo> {
        val arr = getJsonArray("/session")
        return (0 until arr.length()).map { parseSession(arr.getJSONObject(it)) }
            .filter { it.id.isNotEmpty() }
    }

    suspend fun createSession(agent: String, model: String?): SessionInfo {
        val body = JSONObject().put("agent", agent)
        if (!model.isNullOrBlank()) body.put("model", model)
        return parseSession(postJson("/session", body))
    }

    suspend fun deleteSession(id: String) { raw("DELETE", "/session/$id") }

    /** Rename: PATCH when the server supports it; caller keeps a local alias regardless. */
    suspend fun renameSession(id: String, title: String) {
        raw("PATCH", "/session/$id", JSONObject().put("title", title))
    }

    suspend fun forkSession(id: String, messageId: String? = null): SessionInfo {
        val body = JSONObject()
        if (messageId != null) body.put("messageID", messageId)
        return parseSession(postJson("/session/$id/fork", body))
    }

    suspend fun shareSession(id: String): String {
        val r = postJson("/session/$id/share")
        val url = r.optString("url")
        return if (url.startsWith("http")) url else baseUrl + url.ifBlank { "/share/${r.optString("shareID")}" }
    }

    suspend fun unshareSession(id: String) { raw("DELETE", "/session/$id/share") }
    suspend fun compactSession(id: String) { postJson("/session/$id/compact") }
    suspend fun undoSession(id: String): Boolean = postJson("/session/$id/undo").optBoolean("ok", true)
    suspend fun redoSession(id: String): Boolean = postJson("/session/$id/redo").optBoolean("ok", true)

    suspend fun exportSession(id: String, format: String): String =
        raw("GET", "/session/$id/export?format=$format", expectJson = false)

    suspend fun sessionDiff(id: String): String {
        val text = raw("GET", "/session/$id/diff")
        return try {
            val o = JSONObject(text)
            o.optString("diff", text)
        } catch (e: Exception) {
            text
        }
    }

    /** Best-effort server abort; client-side cancellation always happens too. */
    suspend fun abortSession(id: String) { postJson("/session/$id/abort") }

    // ---- messages ---------------------------------------------------------

    suspend fun messages(sessionId: String): List<ChatMessage> {
        val arr = getJsonArray("/session/$sessionId/message")
        val out = mutableListOf<ChatMessage>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val role = when (o.optString("role")) {
                "user" -> MsgRole.USER
                "assistant" -> MsgRole.ASSISTANT
                "tool" -> MsgRole.TOOL
                else -> MsgRole.SYSTEM
            }
            val content = o.optString("content")
            val toolCalls = o.opt("toolCalls")
            val toolName = when (toolCalls) {
                is JSONObject -> toolCalls.optString("name").ifBlank { null }
                is JSONArray -> if (toolCalls.length() > 0) toolCalls.optJSONObject(0)?.optString("name") else null
                else -> null
            }
            if (role == MsgRole.ASSISTANT && content.isBlank() && toolName == null) continue
            out += ChatMessage(
                id = o.optString("id", "msg_$i"),
                role = role,
                content = content,
                toolName = toolName ?: if (role == MsgRole.TOOL) "tool" else null,
                toolOutput = if (role == MsgRole.TOOL) content else null,
                created = o.optLong("created", 0),
            )
        }
        return out
    }

    /**
     * Sends a prompt. Tokens/tool events arrive over SSE meanwhile; the POST
     * resolves with the final content. Cancelling the coroutine aborts the call.
     */
    suspend fun sendMessage(
        sessionId: String,
        text: String,
        agent: String,
        model: String?,
        autoApprove: Boolean,
        imageBase64: String? = null,
        imageMime: String = "image/jpeg",
    ): String {
        val body = JSONObject()
            .put("text", text)
            .put("agent", agent)
            .put("auto", autoApprove)
        if (!model.isNullOrBlank()) body.put("model", model)
        if (imageBase64 != null) {
            val parts = JSONArray()
                .put(JSONObject().put("type", "text").put("text", text))
                .put(
                    JSONObject().put("type", "image")
                        .put("mime", imageMime)
                        .put("data", imageBase64)
                )
            body.put("parts", parts)
        }
        val r = postJson("/session/$sessionId/message", body, longRunning = true)
        return r.optString("content")
    }

    // ---- permissions ------------------------------------------------------

    suspend fun pendingPermissions(): List<PermissionRequest> {
        val arr = getJsonArray("/permission")
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            PermissionRequest(
                id = o.optString("id"),
                sessionId = o.optString("sessionID"),
                tool = o.optString("tool"),
                target = o.optString("target"),
                created = o.optLong("created", 0),
            )
        }.filter { it.id.isNotEmpty() }
    }

    suspend fun answerPermission(id: String, reply: String) {
        postJson("/permission/$id", JSONObject().put("reply", reply))
    }

    // ---- files ------------------------------------------------------------

    suspend fun files(query: String = ""): List<String> {
        val q = URLEncoder.encode(query, "UTF-8")
        val arr = try {
            getJsonArray("/find/file?query=$q")
        } catch (e: ApiException) {
            if (e.status == 404) getJsonArray("/file?query=$q") else throw e
        }
        return (0 until arr.length()).mapNotNull { i ->
            val v = arr.opt(i)
            when (v) {
                is String -> v
                is JSONObject -> v.optString("path").ifBlank { v.optString("name") }.ifBlank { null }
                else -> null
            }
        }
    }

    /** File content is not on the current server; try likely paths, error gracefully. */
    suspend fun fileContent(path: String): String {
        val q = URLEncoder.encode(path, "UTF-8")
        val attempts = listOf("/file/read?path=$q", "/file/content?path=$q", "/file?path=$q")
        var last: Exception? = null
        for (attempt in attempts) {
            try {
                val text = raw("GET", attempt, expectJson = false)
                val trimmed = text.trim()
                if (trimmed.startsWith("{")) {
                    val o = JSONObject(trimmed)
                    val content = o.optString("content").ifBlank { o.optString("text") }
                    if (content.isNotBlank()) return content
                    throw ApiException("Server did not return file content for $path")
                }
                if (trimmed.startsWith("[")) throw ApiException("Server has no file-content endpoint yet")
                return text
            } catch (e: ApiException) {
                last = e
            }
        }
        throw ApiException(
            "Could not read $path: this server version has no file-content endpoint " +
                "(${last?.message ?: "unknown"}). Ask the agent to show the file instead."
        )
    }

    // ---- terminal / git (optional server endpoints, graceful) -------------

    suspend fun terminal(command: String, sessionId: String?, autoApprove: Boolean = false): String {
        val body = JSONObject().put("command", command).put("auto", autoApprove)
        if (sessionId != null) body.put("sessionID", sessionId)
        for (path in listOf("/terminal/exec?stream=0", "/terminal", "/shell", "/bash")) {
            try {
                val r = postJson(path, body, longRunning = true)
                val stdout = r.optString("stdout")
                val stderr = r.optString("stderr")
                val combined = listOf(stdout, stderr).filter { it.isNotBlank() }.joinToString("\n")
                return combined.ifBlank {
                    r.optString("output").ifBlank { r.optString("result") }
                }.ifBlank { "(exit ${r.optInt("code", 0)})" }
            } catch (e: ApiException) {
                if (e.status != 404) throw e
            }
        }
        throw ApiException("No /terminal endpoint on this server", 404)
    }

    suspend fun gitStatus(): String = gitText("/git/status")
    suspend fun gitDiff(): String = gitText("/git/diff")
    suspend fun gitBranches(): String = try { gitText("/git/branches") } catch (e: ApiException) { if (e.status == 404) gitText("/git/branch") else throw e }

    private suspend fun gitText(path: String): String {
        val text = raw("GET", path, expectJson = false)
        val trimmed = text.trim()
        return when {
            trimmed.startsWith("{") -> {
                val o = JSONObject(trimmed)
                o.optString("output").ifBlank { o.optString("diff") }
                    .ifBlank { formatGitObject(o) }
            }
            trimmed.startsWith("[") -> JSONArray(trimmed).let { arr ->
                (0 until arr.length()).joinToString("\n") { arr.optString(it) }
            }
            else -> text
        }
    }

    suspend fun gitCommit(message: String, autoApprove: Boolean = false): String {
        val body = JSONObject().put("message", message).put("all", true).put("auto", autoApprove)
        val r = postJson("/git/commit", body, longRunning = true)
        val hash = r.optString("hash")
        return r.optString("output").ifBlank { "Committed." } +
            if (hash.isNotBlank()) "\n$hash" else ""
    }

    suspend fun gitPush(autoApprove: Boolean = false): String {
        val r = postJson("/git/push", JSONObject().put("auto", autoApprove), longRunning = true)
        return r.optString("output").ifBlank { "Pushed." }
    }

    /** Formats /git/status and /git/branches objects for display. */
    private fun formatGitObject(o: JSONObject): String {
        o.optJSONArray("branches")?.let { arr ->
            return (0 until arr.length()).joinToString("\n") { i ->
                val b = arr.optJSONObject(i)
                if (b == null) arr.optString(i)
                else (if (b.optBoolean("current")) "* " else "  ") + b.optString("name") +
                    b.optString("upstream").let { if (it.isBlank()) "" else "  -> $it" }
            }.ifBlank { "(no branches)" }
        }
        o.optJSONArray("files")?.let { arr ->
            val branch = o.optString("branch")
            val header = "branch: ${branch.ifBlank { "?" }}" +
                if (o.optBoolean("clean")) "  (clean)" else ""
            val lines = (0 until arr.length()).map { i ->
                val f = arr.optJSONObject(i)
                if (f == null) arr.optString(i)
                else "${f.optString("status").padEnd(3)} ${f.optString("path")}"
            }
            return (listOf(header) + lines).joinToString("\n")
        }
        return o.optString("status").ifBlank { o.toString(2) }
    }

    // ---- SSE --------------------------------------------------------------

    /**
     * Opens GET /event. Server frames: `event: <type>\ndata: {"type":..,"sessionID":..,"data":..}`.
     * Returns the EventSource so the caller can cancel/reconnect.
     */
    fun openEvents(
        onEvent: (SseEvent) -> Unit,
        onFailure: (Throwable?) -> Unit,
        onOpen: () -> Unit = {},
    ): EventSource {
        val request = requestBuilder("/event")
            .header("Accept", "text/event-stream")
            .get()
            .build()
        val listener = object : EventSourceListener() {
            override fun onOpen(eventSource: EventSource, response: Response) {
                onOpen()
            }

            override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                try {
                    val root = if (data.isBlank()) JSONObject() else JSONObject(data)
                    val eventType = root.optString("type").ifBlank { type ?: "" }
                    val sessionId = root.optString("sessionID").ifBlank { null }
                    val payload = root.optJSONObject("data")
                        ?: root.optJSONArray("data")?.let { arr ->
                            JSONObject().put("items", arr)
                        }
                        ?: root
                    if (eventType.isNotBlank()) onEvent(SseEvent(eventType, sessionId, payload))
                } catch (e: Exception) {
                    // Ignore malformed frames / heartbeats.
                }
            }

            override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                onFailure(t ?: ApiException("SSE closed (HTTP ${response?.code ?: 0})", response?.code ?: 0))
            }

            override fun onClosed(eventSource: EventSource) {
                onFailure(null)
            }
        }
        return EventSources.createFactory(streamingClient).newEventSource(request, listener)
    }

}

object TodoParser {
        fun parseTodos(payload: JSONObject?): List<TodoItem> {
            if (payload == null) return emptyList()
            val arr = payload.optJSONArray("items") ?: payload.optJSONArray("todos") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                TodoItem(
                    content = o.optString("content"),
                    status = o.optString("status", "pending"),
                    priority = o.optString("priority", "medium"),
                )
            }.filter { it.content.isNotBlank() }
        }
}

/** Blocking health check for WorkManager (already on a background thread). */
fun blockingHealth(profile: ServerProfile): Boolean = try {
    val base = Urls.normalize(profile.url) ?: return false
    for (path in listOf("/health", "/global/health")) {
        try {
            val req = Request.Builder().url(base + path)
                .header("Accept", "application/json")
                .apply { if (profile.token.isNotBlank()) header("Authorization", "Bearer ${profile.token}") }
                .get().build()
            Api.client.newCall(req).execute().use { resp ->
                val body = resp.body?.string() ?: ""
                if (resp.isSuccessful && ApiValidation.parseHealth(body)?.ok == true) return true
            }
        } catch (e: Exception) {
            // try next endpoint
        }
    }
    false
} catch (e: Exception) {
    false
}

suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }
