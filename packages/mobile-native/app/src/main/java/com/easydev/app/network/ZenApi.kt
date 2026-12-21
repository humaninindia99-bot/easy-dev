package com.easydev.app.network

import com.easydev.app.domain.ApiValidation
import com.easydev.app.domain.MediaUploadResult
import com.easydev.app.domain.Urls
import com.easydev.app.domain.Zen
import com.easydev.app.domain.ZenApiKey
import com.easydev.app.domain.ZenModel
import com.easydev.app.domain.ZenProvider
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
 * Google sign-in lives in CompanionApi.loginWithGoogle (POST /auth/google).
 */
class ZenApi(companionUrl: String, private val accessToken: String) {
    val baseUrl: String = Urls.normalize(companionUrl) ?: companionUrl.trimEnd('/')

    private fun builder(path: String): Request.Builder = Request.Builder()
        .url(baseUrl + path)
        .header("Accept", "application/json")
        .header("User-Agent", "EasyDev-Android/1.0")
        .header("Authorization", "Bearer $accessToken")

    private suspend fun call(
        method: String,
        path: String,
        body: JSONObject? = null,
    ): JSONObject = withContext(Dispatchers.IO) {
        val b = builder(path)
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

    private fun executeJson(request: Request): JSONObject {
        val response = try {
            Api.client.newCall(request).execute()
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
        Zen.parseModels(call("GET", "/v1/models"), connectedProviderIds)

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
    ): MediaUploadResult = withContext(Dispatchers.IO) {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file", fileName,
                bytes.toRequestBody(mime.toMediaType()),
            )
            .build()
        val request = builder("/media/upload").post(body).build()
        Zen.parseMediaUpload(executeJson(request), fileName, mime)
    }

    suspend fun uploadMediaFile(file: File, mime: String): MediaUploadResult =
        uploadMedia(file.name, mime, withContext(Dispatchers.IO) { file.readBytes() })

    /**
     * Streaming chat completion. Calls [onDelta] for every text chunk and
     * returns the full answer. Cancellation cancels the HTTP call.
     */
    suspend fun chatStream(requestBody: JSONObject, onDelta: (String) -> Unit): String =
        withContext(Dispatchers.IO) {
            val request = builder("/v1/chat/completions")
                .header("Accept", "text/event-stream")
                .post(
                    requestBody.toString()
                        .toRequestBody("application/json; charset=utf-8".toMediaType())
                )
                .build()
            val call = Api.streamingClient.newCall(request)
            val full = StringBuilder()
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
            full.toString()
        }
}
