package com.easydev.app.network

import com.easydev.app.domain.ApiValidation
import com.easydev.app.domain.MediaUploadResult
import com.easydev.app.domain.TerminalResult
import com.easydev.app.domain.Urls
import com.easydev.app.domain.Zen
import com.easydev.app.domain.ZenApiKey
import com.easydev.app.domain.ZenModel
import com.easydev.app.domain.ZenProvider
import com.easydev.app.data.CatalogItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * Zen gateway client (Assistant mode), authenticated with the companion JWT:
 *   GET    /v1/models
 *   POST   /v1/chat/completions        (streaming SSE, OpenAI shape)
 *   GET    /me/providers
 *   POST   /me/providers               {provider, apiKey} -> validates + connects
 *   DELETE /me/providers/{provider}
 *   GET|POST /me/api-keys, DELETE /me/api-keys/{id}
 *   GET    /me/usage
 *   POST   /media/upload               multipart file -> extracted context
 *   POST   /media/generate-image       {prompt} -> {url|b64_json|data:[…]}
 *   POST   /v1/audio/transcriptions    multipart file -> {text}
 *   POST   /terminal/run               {command} -> {stdout,stderr,exitCode,cwd}
 * Google sign-in lives in CompanionApi.loginWithGoogle (POST /auth/google).
 *
 * Auth: [tokenProvider] supplies the current access token per request (so a
 * refresh elsewhere is picked up immediately). On a 401, [onUnauthorized]
 * is called once with the stale token; it should refresh + persist the
 * session and return the new access token, and the request (call / chat /
 * upload) is retried exactly once with it.
 */
class ZenApi(
    companionUrl: String,
    private val tokenProvider: () -> String,
    private val onUnauthorized: suspend (staleToken: String) -> String? = { null },
) {
    val baseUrl: String = Urls.normalize(companionUrl) ?: companionUrl.trimEnd('/')

    /** Token returned by the last successful 401 refresh in this client. */
    @Volatile
    private var refreshedToken: String? = null

    private fun currentToken(): String =
        refreshedToken?.takeIf { it.isNotBlank() } ?: tokenProvider()

    private fun builder(path: String, token: String = currentToken()): Request.Builder =
        Request.Builder()
            .url(baseUrl + path)
            // The gateway content-negotiates chat: JSON-only Accept got a
            // 406 for the SSE stream. Offer both everywhere.
            .header("Accept", "text/event-stream, application/json")
            .header("User-Agent", "EasyDev-Android/1.0")
            .header("Authorization", "Bearer $token")

    /** Refresh once after a 401; returns the new token or null. */
    private suspend fun refreshAfter401(staleToken: String): String? {
        val raw = try {
            onUnauthorized(staleToken)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        val fresh = raw?.takeIf { it.isNotBlank() } ?: return null
        refreshedToken = fresh
        return fresh
    }

    private suspend fun call(
        method: String,
        path: String,
        body: JSONObject? = null,
    ): JSONObject {
        suspend fun attempt(token: String): JSONObject = withContext(Dispatchers.IO) {
            val b = builder(path, token)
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
            val fresh = refreshAfter401(token) ?: throw e
            attempt(fresh)
        }
    }

    // ---- custom skills / MCP (/me/skills, /me/mcp) ----
    suspend fun customCatalog(kind: String): List<CatalogItem> {
        val path = if (kind == "skill") "/me/skills" else "/me/mcp"
        val json = call("GET", path)
        val arr = json.optJSONArray("items") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            CatalogItem(
                name = o.optString("name"),
                description = o.optString("description"),
                detail = o.optString("detail"),
                kind = kind,
                id = o.optLong("id").takeIf { it != 0L },
                mode = o.optString("mode", "both"),
                enabled = o.optBoolean("enabled", true),
                custom = true,
            )
        }
    }

    suspend fun addCustomCatalog(
        kind: String, name: String, description: String, detail: String, mode: String,
    ): CatalogItem {
        val path = if (kind == "skill") "/me/skills" else "/me/mcp"
        val json = call(
            "POST", path,
            JSONObject().put("name", name).put("description", description)
                .put("detail", detail).put("mode", mode),
        )
        return CatalogItem(
            name = json.optString("name", name),
            description = json.optString("description", description),
            detail = json.optString("detail", detail),
            kind = kind,
            id = json.optLong("id").takeIf { it != 0L },
            mode = json.optString("mode", mode),
            enabled = json.optBoolean("enabled", true),
            custom = true,
        )
    }

    suspend fun setCustomCatalogEnabled(kind: String, id: Long, enabled: Boolean) {
        val path = if (kind == "skill") "/me/skills" else "/me/mcp"
        call("PATCH", "$path/$id", JSONObject().put("enabled", enabled))
    }

    suspend fun deleteCustomCatalog(kind: String, id: Long) {
        val path = if (kind == "skill") "/me/skills" else "/me/mcp"
        call("DELETE", "$path/$id")
    }

    /** GET /features — builtin MCP/skills catalog for both modes. */
    suspend fun featuresCatalog(): Pair<List<CatalogItem>, List<CatalogItem>> {
        val json = call("GET", "/features")
        fun parse(key: String, kind: String): List<CatalogItem> {
            val arr = json.optJSONArray(key) ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                CatalogItem(
                    name = o.optString("name", o.optString("id")),
                    description = o.optString("description"),
                    detail = listOf(
                        o.optString("command"), o.optString("mode"),
                        o.optString("transport"),
                    ).filter { it.isNotBlank() }.joinToString(" · "),
                    kind = kind,
                )
            }
        }
        return parse("mcpServers", "mcp") to parse("skills", "skill")
    }

    /** POST /terminal/run {command} — companion shell, auth + 401 refresh via [call]. */
    suspend fun terminalRun(command: String): TerminalResult =
        Zen.parseTerminalResult(
            call("POST", "/terminal/run", JSONObject().put("command", command))
        )

    private fun executeJson(request: Request, client: okhttp3.OkHttpClient = Api.client): JSONObject {
        val response = try {
            client.newCall(request).execute()
        } catch (e: Exception) {
            throw ApiException("Cannot reach Zen server at $baseUrl (${e.message ?: "network error"}).")
        }
        response.use {
            val text = it.body?.string() ?: ""
            if (ApiValidation.looksLikeHtml(it.header("Content-Type"), text)) {
                throw ApiException(ApiValidation.HTML_ERROR, it.code)
            }
            val json = if (text.isBlank()) JSONObject() else try {
                JSONObject(text)
            } catch (e: Exception) {
                throw ApiException("Unexpected response from Zen server: ${text.take(160)}", it.code)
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

    /**
     * Connected providers merged with the backend catalog
     * (GET /me/providers/catalog) so every connectable provider shows a card.
     */
    suspend fun providers(): List<ZenProvider> {
        val connected = Zen.parseProviders(call("GET", "/me/providers"))
        val catalog = runCatching {
            val json = call("GET", "/me/providers/catalog")
            val arr = json.optJSONArray("catalog") ?: return@runCatching emptyList()
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id").takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                ZenProvider(
                    id = id,
                    name = o.optString("name").ifBlank { id },
                    supportsApiKey = o.optBoolean("needsKey", true),
                    supportsOAuth = o.optBoolean("oauth") || id == "openrouter",
                    local = id == "ollama",
                )
            }
        }.getOrDefault(emptyList())
        if (catalog.isEmpty()) return connected
        val byId = connected.associateBy { it.id }
        val merged = catalog.map { entry ->
            val existing = byId[entry.id]
            if (existing == null) entry else existing.copy(
                name = entry.name,
                supportsApiKey = entry.supportsApiKey,
                supportsOAuth = entry.supportsOAuth,
                local = entry.local,
            )
        }
        return merged + connected.filter { c -> catalog.none { it.id == c.id } }
    }

    /** Paste-a-key connect: the backend validates the key before saving it. */
    suspend fun connectProvider(providerId: String, apiKey: String): List<ZenProvider> {
        val json = call(
            "POST", "/me/providers",
            JSONObject().put("provider", providerId).put("apiKey", apiKey.trim()),
        )
        // Some backends answer with the single provider, others with the list.
        val parsed = Zen.parseProviders(json)
        return if (parsed.any { it.id == providerId && it.status.name == "CONNECTED" }) {
            parsed
        } else {
            providers()
        }
    }

    /**
     * Local Ollama: ask the backend to detect it (POST .../ollama/detect),
     * then register the detected OpenAI-compatible base URL.
     */
    suspend fun connectOllama(baseUrl: String): List<ZenProvider> {
        val detect = runCatching {
            call(
                "POST", "/me/providers/ollama/detect",
                JSONObject().put("baseUrl", baseUrl.trim()),
            )
        }.getOrNull()
        val detectedBase = detect?.takeIf { it.optBoolean("found") }
            ?.optString("baseUrl")?.takeIf { it.isNotBlank() }
        if (detect != null && detectedBase == null) {
            throw ApiException(
                detect.optString("detail").ifBlank { "No Ollama found at $baseUrl" }
            )
        }
        val registerBase = detectedBase ?: baseUrl.trim().trimEnd('/').let {
            if (it.endsWith("/v1")) it else "$it/v1"
        }
        call(
            "POST", "/me/providers",
            JSONObject().put("provider", "ollama").put("baseUrl", registerBase),
        )
        return providers()
    }

    /** DELETE /me/providers/{rowId} (numeric backend id). */
    suspend fun disconnectProvider(provider: ZenProvider): List<ZenProvider> {
        val id = provider.rowId?.toString() ?: provider.id
        call("DELETE", "/me/providers/$id")
        return providers()
    }

    /** POST /me/providers/openrouter/oauth/start -> {authUrl} for the browser. */
    suspend fun openRouterAuthUrl(): String {
        val json = call("POST", "/me/providers/openrouter/oauth/start", JSONObject())
        return json.optString("authUrl").takeIf { it.isNotBlank() }
            ?: throw ApiException("Backend did not return an OpenRouter auth URL")
    }

    suspend fun models(connectedProviderIds: Set<String>): List<ZenModel> =
        Zen.withBuiltinModels(
            Zen.parseModels(call("GET", "/v1/models"), connectedProviderIds)
        )

    suspend fun usage(): String = Zen.parseUsage(call("GET", "/me/usage"))

    suspend fun apiKeys(): List<ZenApiKey> = Zen.parseApiKeys(call("GET", "/me/api-keys"))

    suspend fun createApiKey(name: String): ZenApiKey? {
        val json = call("POST", "/me/api-keys", JSONObject().put("name", name))
        return Zen.parseApiKeys(json).firstOrNull()
    }

    suspend fun deleteApiKey(id: String) {
        call("DELETE", "/me/api-keys/$id")
    }

    /** Uploads one file; the backend extracts text/transcript/OCR context. */
    suspend fun uploadMedia(
        fileName: String,
        mime: String,
        bytes: ByteArray,
    ): MediaUploadResult {
        suspend fun attempt(token: String): MediaUploadResult =
            withContext(Dispatchers.IO) {
                val body = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart(
                        "file", fileName,
                        bytes.toRequestBody(mime.toMediaType()),
                    )
                    .build()
                val request = builder("/media/upload", token).post(body).build()
                Zen.parseMediaUpload(executeJson(request, Api.uploadClient), fileName, mime)
            }
        val token = currentToken()
        return try {
            attempt(token)
        } catch (e: ApiException) {
            if (e.status != 401) throw e
            val fresh = refreshAfter401(token) ?: throw e
            attempt(fresh)
        }
    }

    suspend fun uploadMediaFile(file: File, mime: String): MediaUploadResult =
        uploadMedia(file.name, mime, withContext(Dispatchers.IO) { file.readBytes() })

    /**
     * POST /media/generate-image {prompt, model?} — image generation on the
     * Zen server. A returned URL is downloaded to bytes here so the UI can
     * render/attach it without a second auth dance; base64 passes through.
     */
    suspend fun generateImage(prompt: String, model: String? = null): Zen.GeneratedImage {
        val body = JSONObject().put("prompt", prompt)
        if (!model.isNullOrBlank()) body.put("model", model)
        val parsed = Zen.parseGeneratedImage(call("POST", "/media/generate-image", body))
        if (parsed.base64 == null && parsed.url != null) {
            val bytes = withContext(Dispatchers.IO) {
                runCatching {
                    val request = Request.Builder().url(parsed.url)
                        .header("Authorization", "Bearer ${currentToken()}")
                        .header("User-Agent", "EasyDev-Android/1.0")
                        .build()
                    Api.client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) null
                        else response.body?.bytes()?.takeIf { it.size <= 12 * 1024 * 1024 }
                    }
                }.getOrNull()
            }
            if (bytes != null) {
                return parsed.copy(
                    base64 = android.util.Base64.encodeToString(
                        bytes, android.util.Base64.NO_WRAP,
                    ),
                )
            }
        }
        if (parsed.url == null && parsed.base64 == null) {
            throw ApiException("Image generation returned no image")
        }
        return parsed
    }

    /**
     * POST /v1/audio/transcriptions — multipart "file" (+ model hint),
     * OpenAI-compatible. Returns the transcript text.
     */
    suspend fun transcribe(
        fileName: String,
        mime: String,
        bytes: ByteArray,
        language: String? = null,
    ): String {
        suspend fun attempt(token: String): String = withContext(Dispatchers.IO) {
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", fileName, bytes.toRequestBody(mime.toMediaType()))
                .addFormDataPart("model", "whisper-1")
                .apply {
                    if (!language.isNullOrBlank()) addFormDataPart("language", language)
                }
                .build()
            val request = builder("/v1/audio/transcriptions", token).post(body).build()
            Zen.parseTranscription(executeJson(request, Api.uploadClient))
        }
        val token = currentToken()
        val text = try {
            attempt(token)
        } catch (e: ApiException) {
            if (e.status != 401) throw e
            val fresh = refreshAfter401(token) ?: throw e
            attempt(fresh)
        }
        if (text.isBlank()) throw ApiException("Transcription returned empty text")
        return text
    }

    /** Answer + route metadata for the route strip under the answer. */
    data class ChatResult(
        val answer: String,
        /** Model that actually answered (X-EasyDev-Model), if reported. */
        val model: String? = null,
        /** Fallback hops the gateway took (X-EasyDev-Hops), if reported. */
        val hops: List<String> = emptyList(),
        /** Completion tokens from the stream's usage chunk, when reported. */
        val tokens: Long? = null,
    )

    /**
     * Streaming chat completion. Calls [onDelta] for every text chunk and
     * returns the full answer plus route metadata read defensively from the
     * X-EasyDev-Model / X-EasyDev-Hops response headers (absent = null/empty,
     * the UI falls back to the requested model). Cancellation cancels the call.
     */
    suspend fun chatStream(requestBody: JSONObject, onDelta: (String) -> Unit): ChatResult {
        var emitted = false
        val trackingDelta: (String) -> Unit = { delta ->
            if (delta.isNotEmpty()) emitted = true
            onDelta(delta)
        }
        val token = currentToken()
        return try {
            chatStreamOnce(requestBody, trackingDelta, token)
        } catch (e: ApiException) {
            // Retry once on 401, but never after deltas reached the UI
            // (that would duplicate the answer).
            if (e.status != 401 || emitted) throw e
            val fresh = refreshAfter401(token) ?: throw e
            chatStreamOnce(requestBody, trackingDelta, fresh)
        }
    }

    private suspend fun chatStreamOnce(
        requestBody: JSONObject,
        onDelta: (String) -> Unit,
        token: String,
    ): ChatResult =
        withContext(Dispatchers.IO) {
            val request = builder("/v1/chat/completions", token)
                .header("Accept", "text/event-stream, application/json")
                .post(
                    requestBody.toString()
                        .toRequestBody("application/json; charset=utf-8".toMediaType())
                )
                .build()
            val call = Api.streamingClient.newCall(request)
            val full = StringBuilder()
            var routeModel: String? = null
            var routeHops: List<String> = emptyList()
            var routeTokens: Long? = null
            try {
                val response = call.execute()
                response.use {
                    if (!it.isSuccessful) {
                        val text = it.body?.string() ?: ""
                        val message = runCatching {
                            val json = JSONObject(text)
                            json.optString("error").ifBlank {
                                json.optJSONObject("error")?.optString("message") ?: ""
                            }
                        }.getOrDefault("").ifBlank { "HTTP ${it.code}: ${text.take(160)}" }
                        throw ApiException(message, it.code)
                    }
                    routeModel = it.header("X-EasyDev-Model")
                        ?: it.header("X-Model")
                    routeHops = Zen.parseHops(
                        it.header("X-EasyDev-Hops") ?: it.header("X-Hops")
                    )
                    val source = it.body?.source()
                        ?: throw ApiException("Empty response from Zen gateway")
                    val contentType = it.header("Content-Type") ?: ""
                    if (!contentType.contains("event-stream")) {
                        // Non-streaming fallback: plain OpenAI JSON answer.
                        val text = source.readUtf8()
                        val delta = runCatching {
                            JSONObject(text).optJSONArray("choices")
                                ?.optJSONObject(0)?.optJSONObject("message")
                                ?.optString("content") ?: ""
                        }.getOrDefault("")
                        if (delta.isNotEmpty()) {
                            full.append(delta)
                            onDelta(delta)
                        }
                        return@use
                    }
                    while (true) {
                        coroutineContext.ensureActive()
                        val line = source.readUtf8Line() ?: break
                        // Defensive: chunk-level model/usage when the gateway
                        // sends no X-EasyDev-* headers (DESIGN.md priority).
                        if (line.startsWith("data:")) {
                            runCatching {
                                val chunk = JSONObject(line.removePrefix("data:").trim())
                                if (routeModel == null) {
                                    routeModel = chunk.optString("model")
                                        .takeIf { it.isNotBlank() }
                                }
                                chunk.optJSONObject("usage")?.let { usage ->
                                    val completion = usage.optLong("completion_tokens", 0)
                                    if (completion > 0) routeTokens = completion
                                }
                            }
                        }
                        val delta = try {
                            Zen.parseStreamDelta(line)
                        } catch (e: IllegalStateException) {
                            throw ApiException(e.message ?: "Model error")
                        } ?: continue
                        if (delta.isNotEmpty()) {
                            full.append(delta)
                            onDelta(delta)
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                call.cancel()
                throw e
            } catch (e: ApiException) {
                throw e
            } catch (e: Exception) {
                if (call.isCanceled()) throw kotlinx.coroutines.CancellationException()
                throw ApiException(
                    "Zen chat failed (${e.message ?: "network error"}). Retry."
                )
            }
            ChatResult(full.toString(), routeModel, routeHops, routeTokens)
        }
}
