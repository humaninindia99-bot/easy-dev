package com.easydev.companion

import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get as clientGet
import io.ktor.client.request.header
import io.ktor.client.request.post as clientPost
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.request.header
import io.ktor.server.request.host
import io.ktor.server.request.port
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.slf4j.LoggerFactory
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

private val connectLog = LoggerFactory.getLogger("easydev-connect-ai")

/** Providers a user can connect with their own key (Connect AI). */
fun connectCatalog(env: Map<String, String>): List<ProviderCatalogEntry> =
    providerCatalog(env).map { def ->
        ProviderCatalogEntry(
            id = def.id, name = def.name, baseUrl = def.defaultBaseUrl,
            needsKey = def.needsKey, docsUrl = def.docsUrl, oauth = def.id == "openrouter",
        )
    } + listOf(
        ProviderCatalogEntry("openai", "OpenAI", "https://api.openai.com/v1", true, "https://platform.openai.com/api-keys"),
        ProviderCatalogEntry("anthropic", "Anthropic", "https://api.anthropic.com/v1", true, "https://console.anthropic.com/settings/keys"),
        ProviderCatalogEntry("deepseek", "DeepSeek", "https://api.deepseek.com/v1", true, "https://platform.deepseek.com/api_keys"),
        ProviderCatalogEntry("custom", "Custom (OpenAI-compatible)", "", true, null),
    )

private fun ProviderKeyRow.toDto() = ProviderKeyDto(
    id, provider, label, baseUrl, masked, status, statusDetail, lastCheckedAt, createdAt, updatedAt,
)

private fun validBaseUrl(raw: String?): String? {
    val url = raw?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: return null
    if (url.length > 500) return null
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    if (uri.scheme != "http" && uri.scheme != "https") return null
    if (uri.host.isNullOrBlank() || uri.userInfo != null) return null
    return url
}

/**
 * Cheap validation: GET {base}/models with the key. Returns (status, detail).
 * The key itself is never logged.
 */
internal suspend fun validateProviderKey(
    client: HttpClient, provider: String, baseUrl: String, apiKey: String?,
): Pair<String, String> {
    return try {
        val resp = client.clientGet("$baseUrl/models") {
            timeout { connectTimeoutMillis = 5_000; requestTimeoutMillis = 10_000; socketTimeoutMillis = 10_000 }
            apiKey?.takeIf { it.isNotBlank() }?.let { header(HttpHeaders.Authorization, "Bearer $it") }
            if (provider == "anthropic") {
                apiKey?.let { header("x-api-key", it) }
                header("anthropic-version", "2023-06-01")
            }
        }
        val body = runCatching { resp.bodyAsText().take(4000) }.getOrDefault("")
        when (resp.status.value) {
            in 200..299 -> {
                val count = runCatching {
                    Json.parseToJsonElement(body).jsonObject["data"]?.jsonArray?.size
                }.getOrNull()
                "connected" to if (count != null) "$count models available" else "ok"
            }
            401, 403 -> "error" to "key rejected by provider (${resp.status.value})"
            404 -> "error" to "models endpoint not found (404) - check base URL"
            else -> "error" to "provider returned ${resp.status.value}"
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        "error" to "cannot reach provider (${e.javaClass.simpleName})"
    }
}

fun Route.connectAiRoutes(deps: ZenDeps) {
    val config = deps.config
    val db = deps.db
    val catalog = connectCatalog(config.env)
    val catalogById = catalog.associateBy { it.id }

    authenticate("auth-jwt") {
        get("/me/providers/catalog") {
            call.respond(ProviderCatalogResponse(catalog))
        }
        get("/me/providers") {
            val uid = call.userId() ?: return@get call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
            call.respond(ProviderKeyListResponse(io { db.listProviderKeys(uid) }.map { it.toDto() }))
        }
        post("/me/providers") {
            val uid = call.userId() ?: return@post call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
            val req = call.receive<ProviderKeyRequest>()
            val entry = catalogById[req.provider.lowercase()]
                ?: return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "unknown provider '${req.provider}'")
            val baseUrl = validBaseUrl(req.baseUrl) ?: entry.baseUrl.takeIf { it.isNotBlank() }
                ?: return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "baseUrl is required for ${entry.id}")
            val apiKey = req.apiKey?.trim()?.takeIf { it.isNotEmpty() }
            if (entry.needsKey && apiKey == null)
                return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "apiKey is required for ${entry.id}")
            val (status, detail) = validateProviderKey(deps.client, entry.id, baseUrl, apiKey)
            val row = io {
                db.createProviderKey(
                    uid, entry.id, req.label?.trim()?.take(60) ?: "", baseUrl,
                    apiKey?.let { encryptToken(it, config.encryptionKey) }, maskKey(apiKey), status, detail,
                )
            }
            audit(db, uid, "provider_connected", call, config, detail = "${entry.id}:$status")
            call.respond(HttpStatusCode.Created, row.toDto())
        }
        put("/me/providers/{id}") {
            val uid = call.userId() ?: return@put call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
            val id = call.parameters["id"]?.toLongOrNull()
                ?: return@put call.respondError(HttpStatusCode.BadRequest, "validation_error", "invalid provider id")
            val existing = io { db.providerKeyById(uid, id) }
                ?: return@put call.respondError(HttpStatusCode.NotFound, "provider_not_found", "provider not found")
            val req = call.receive<ProviderKeyUpdateRequest>()
            val baseUrl = validBaseUrl(req.baseUrl) ?: existing.baseUrl
            val newKey = req.apiKey?.trim()?.takeIf { it.isNotEmpty() }
            val effectiveKey = newKey ?: existing.keyEncrypted?.let {
                runCatching { decryptToken(it, config.encryptionKey) }.getOrNull()
            }
            val (status, detail) = if (baseUrl != null) {
                validateProviderKey(deps.client, existing.provider, baseUrl, effectiveKey)
            } else "error" to "no base URL"
            val row = io {
                db.updateProviderKey(
                    uid, id, req.label?.trim()?.take(60) ?: existing.label, baseUrl,
                    newKey?.let { encryptToken(it, config.encryptionKey) }, maskKey(newKey), status, detail,
                )
            } ?: return@put call.respondError(HttpStatusCode.NotFound, "provider_not_found", "provider not found")
            call.respond(row.toDto())
        }
        delete("/me/providers/{id}") {
            val uid = call.userId() ?: return@delete call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
            val id = call.parameters["id"]?.toLongOrNull()
                ?: return@delete call.respondError(HttpStatusCode.BadRequest, "validation_error", "invalid provider id")
            if (!io { db.deleteProviderKey(uid, id) })
                return@delete call.respondError(HttpStatusCode.NotFound, "provider_not_found", "provider not found")
            audit(db, uid, "provider_disconnected", call, config, detail = id.toString())
            call.respond(OkResponse(ok = true))
        }
        post("/me/providers/{id}/test") {
            val uid = call.userId() ?: return@post call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
            val id = call.parameters["id"]?.toLongOrNull()
                ?: return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "invalid provider id")
            val existing = io { db.providerKeyById(uid, id) }
                ?: return@post call.respondError(HttpStatusCode.NotFound, "provider_not_found", "provider not found")
            val key = existing.keyEncrypted?.let { runCatching { decryptToken(it, config.encryptionKey) }.getOrNull() }
            val baseUrl = existing.baseUrl ?: catalogById[existing.provider]?.baseUrl ?: ""
            val (status, detail) = validateProviderKey(deps.client, existing.provider, baseUrl, key)
            io { db.setProviderKeyStatus(uid, id, status, detail) }
            call.respond(io { db.providerKeyById(uid, id) }!!.toDto())
        }

        // Ollama detection: probe the given / configured / common local URLs.
        post("/me/providers/ollama/detect") {
            call.userId() ?: return@post call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
            val req = runCatching { call.receive<OllamaDetectRequest>() }.getOrNull()
            val candidates = listOfNotNull(
                validBaseUrl(req?.baseUrl)?.removeSuffix("/v1"),
                config.env["OLLAMA_BASE_URL"]?.trimEnd('/')?.removeSuffix("/v1"),
                "http://127.0.0.1:11434",
                "http://host.docker.internal:11434",
            ).distinct()
            for (candidate in candidates) {
                try {
                    val resp = deps.client.clientGet("$candidate/api/tags") {
                        timeout { connectTimeoutMillis = 2_000; requestTimeoutMillis = 4_000; socketTimeoutMillis = 4_000 }
                    }
                    if (resp.status.value in 200..299) {
                        val body = resp.bodyAsText()
                        val models = runCatching {
                            Json.parseToJsonElement(body).jsonObject["models"]?.jsonArray
                                ?.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull } ?: emptyList()
                        }.getOrDefault(emptyList())
                        return@post call.respondText(buildJsonObject {
                            put("found", true)
                            put("baseUrl", "$candidate/v1")
                            putJsonArray("models") { models.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
                        }.toString(), ContentType.Application.Json)
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { connectLog.debug("ollama probe failed for {}: {}", candidate, e.javaClass.simpleName) }
            }
            call.respondText(
                """{"found":false,"detail":"no Ollama found at ${candidates.joinToString(", ")} - is `ollama serve` running and reachable from the companion?"}""",
                ContentType.Application.Json,
            )
        }

        // OpenRouter OAuth PKCE: start returns the auth URL; the callback
        // (below, unauthenticated, bound by the stored state) exchanges the
        // code for a user API key and stores it encrypted.
        post("/me/providers/openrouter/oauth/start") {
            val uid = call.userId() ?: return@post call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
            val verifier = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(ByteArray(48).also { SecureRandom().nextBytes(it) })
            val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
            )
            val state = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(ByteArray(24).also { SecureRandom().nextBytes(it) })
            io { db.saveOAuthState(state, uid, "openrouter", verifier, ttlMs = 10 * 60 * 1000) }
            val origin = config.publicBaseUrl ?: run {
                val scheme = call.request.header("X-Forwarded-Proto") ?: "http"
                "$scheme://${call.request.host()}:${call.request.port()}"
            }
            val callback = "$origin/me/providers/openrouter/oauth/callback?state=$state"
            val authUrl = "https://openrouter.ai/auth?callback_url=" +
                URLEncoder.encode(callback, "UTF-8") +
                "&code_challenge=$challenge&code_challenge_method=S256"
            call.respondText(
                buildJsonObject { put("authUrl", authUrl); put("state", state) }.toString(),
                ContentType.Application.Json,
            )
        }
    }

    get("/me/providers/openrouter/oauth/callback") {
        val code = call.request.queryParameters["code"]
        val state = call.request.queryParameters["state"]
        val stored = state?.let { io { db.consumeOAuthState(it) } }
        if (code.isNullOrBlank() || stored == null || stored.provider != "openrouter") {
            return@get call.respondText(
                "<h1>OpenRouter connect failed</h1><p>Missing/expired state or code. Go back to Easy Dev and try again.</p>",
                ContentType.Text.Html, HttpStatusCode.BadRequest,
            )
        }
        try {
            val resp = deps.client.clientPost("https://openrouter.ai/api/v1/auth/keys") {
                timeout { connectTimeoutMillis = 5_000; requestTimeoutMillis = 15_000; socketTimeoutMillis = 15_000 }
                header(HttpHeaders.ContentType, "application/json")
                setBody(buildJsonObject {
                    put("code", code)
                    put("code_verifier", stored.codeVerifier)
                    put("code_challenge_method", "S256")
                }.toString())
            }
            val body = resp.bodyAsText()
            val key = runCatching {
                Json.parseToJsonElement(body).jsonObject["key"]?.jsonPrimitive?.contentOrNull
            }.getOrNull()
            if (resp.status.value !in 200..299 || key.isNullOrBlank()) {
                connectLog.info("openrouter oauth exchange failed status={}", resp.status.value)
                return@get call.respondText(
                    "<h1>OpenRouter connect failed</h1><p>Code exchange failed (${resp.status.value}). Try again from Easy Dev.</p>",
                    ContentType.Text.Html, HttpStatusCode.BadGateway,
                )
            }
            val (status, detail) = validateProviderKey(deps.client, "openrouter", "https://openrouter.ai/api/v1", key)
            io {
                db.createProviderKey(
                    stored.userId, "openrouter", "OAuth", "https://openrouter.ai/api/v1",
                    encryptToken(key, config.encryptionKey), maskKey(key), status, detail,
                )
            }
            audit(db, stored.userId, "provider_connected", call, config, detail = "openrouter:oauth:$status")
            call.respondText(
                "<h1>OpenRouter connected ✓</h1><p>You can close this tab and return to Easy Dev.</p>",
                ContentType.Text.Html,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            connectLog.info("openrouter oauth error: {}", e.javaClass.simpleName)
            call.respondText(
                "<h1>OpenRouter connect failed</h1><p>${e.javaClass.simpleName}. Try again from Easy Dev.</p>",
                ContentType.Text.Html, HttpStatusCode.BadGateway,
            )
        }
    }
}
