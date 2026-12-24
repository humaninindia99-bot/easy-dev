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
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.slf4j.LoggerFactory
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

private val connectLog = LoggerFactory.getLogger("easydev-connect-ai")

/**
 * Honest subscription note, shown in the catalog/UI/docs: ChatGPT Plus and
 * Claude Pro are consumer subscriptions with no official API/OAuth for
 * third-party apps, so they cannot be "connected" directly. The official
 * routes are an OpenAI/Anthropic API key, or OpenRouter OAuth (which can
 * route to GPT/Claude models billed through OpenRouter).
 */
const val SUBSCRIPTION_NOTE: String =
    "ChatGPT Plus / Claude Pro subscriptions cannot be connected directly: OpenAI and Anthropic " +
        "offer no official API or OAuth for third-party apps on those plans. Connect an official " +
        "OpenAI or Anthropic API key instead, or use OpenRouter OAuth to reach GPT/Claude models."

fun oauthConfigured(config: AppConfig, provider: String): Boolean = when (provider.lowercase()) {
    // OpenRouter PKCE needs no client secret: always available.
    "openrouter" -> true
    "google", "gemini" -> config.googleClientId != null && config.googleClientSecret != null
    "github" -> config.githubClientId != null && config.githubClientSecret != null
    else -> false
}

/** Providers a user can connect with their own key / OAuth (Connect AI). */
fun connectCatalog(config: AppConfig): List<ProviderCatalogEntry> {
    // freellmapi is operator-only (localhost sidecar): never offered as BYOK.
    val fromPool = providerCatalog(config.env).filter { it.id != "freellmapi" }.map { def ->
        val oauthProvider = when (def.id) {
            "openrouter" -> "openrouter"
            "github" -> "github"
            "gemini" -> "google"
            else -> null
        }
        ProviderCatalogEntry(
            id = def.id, name = def.name, baseUrl = def.defaultBaseUrl,
            needsKey = def.needsKey, docsUrl = def.docsUrl,
            oauth = oauthProvider != null,
            authMethods = buildList {
                when {
                    def.id == "ollama" -> add("local")
                    // Official keyless tiers (Kilo/OVHcloud/AI Horde): a key is
                    // optional and only raises limits / changes billing.
                    !def.needsKey -> { add("none"); add("api_key") }
                    else -> add("api_key")
                }
                if (oauthProvider != null) add("oauth")
            },
            oauthConfigured = oauthProvider?.let { oauthConfigured(config, it) } ?: false,
            // ProviderDef.note carries the honest free-tier terms (trial /
            // evaluation / region / data caveats) for the free providers.
            note = def.note ?: when (def.id) {
                "openai" -> "Official OpenAI API key. A ChatGPT Plus subscription alone cannot be connected (see chatgpt-plus)."
                "anthropic" -> "Official Anthropic API key. A Claude Pro subscription alone cannot be connected (see claude-pro)."
                "gemini" -> "Gemini API key from Google AI Studio. Google OAuth links your Google identity for sign-in; it does not grant a Gemini API key."
                "github" -> "GitHub Models token, or GitHub OAuth (links your GitHub account; model access depends on the token's permissions)."
                "openrouter" -> "API key, or one-click OAuth (PKCE): OpenRouter issues a user key for this app. Can route to GPT/Claude models."
                "ollama" -> "Local Ollama on this server / your machine. No key needed."
                else -> null
            },
            defaultModel = def.models["code"] ?: def.models["fast"],
            oauthEnv = when (oauthProvider) {
                "google" -> listOf("GOOGLE_CLIENT_ID", "GOOGLE_CLIENT_SECRET")
                "github" -> listOf("GITHUB_CLIENT_ID", "GITHUB_CLIENT_SECRET")
                else -> emptyList()
            },
        )
    }
    return fromPool + listOf(
        ProviderCatalogEntry(
            "custom", "Custom (OpenAI-compatible)", "", true, null,
            authMethods = listOf("api_key"),
            note = "Any OpenAI-compatible endpoint. Set base URL, API key and the model id to route chat through it.",
        ),
        // Informational, not connectable: explains the subscription limit
        // instead of pretending a Plus/Pro login can be attached.
        ProviderCatalogEntry(
            "chatgpt-plus", "ChatGPT Plus (subscription)", "", false,
            "https://platform.openai.com/api-keys",
            authMethods = listOf("none"), connectable = false, note = SUBSCRIPTION_NOTE,
        ),
        ProviderCatalogEntry(
            "claude-pro", "Claude Pro (subscription)", "", false,
            "https://console.anthropic.com/settings/keys",
            authMethods = listOf("none"), connectable = false, note = SUBSCRIPTION_NOTE,
        ),
    )
}

private fun ProviderKeyRow.toDto() = ProviderKeyDto(
    id, provider, label, baseUrl, masked, status, statusDetail, lastCheckedAt, createdAt, updatedAt,
    model = model, authMethod = authMethod,
)

internal fun validBaseUrl(raw: String?): String? {
    val url = raw?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: return null
    if (url.length > 500) return null
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    if (uri.scheme != "http" && uri.scheme != "https") return null
    if (uri.host.isNullOrBlank() || uri.userInfo != null) return null
    return url
}

internal fun githubApiBase(env: Map<String, String>): String =
    env["GITHUB_API_BASE_URL"]?.takeIf { it.isNotBlank() }?.trimEnd('/') ?: "https://api.github.com"

/**
 * Cheap validation: GET {base}/models with the key (GitHub: GET /user, since
 * its inference base has no plain /models list for OAuth tokens).
 * Returns (status, detail). The key itself is never logged.
 */
internal suspend fun validateProviderKey(
    client: HttpClient, provider: String, baseUrl: String, apiKey: String?,
    env: Map<String, String> = emptyMap(),
): Pair<String, String> {
    return try {
        val url = if (provider == "github") "${githubApiBase(env)}/user" else "$baseUrl/models"
        val resp = client.clientGet(url) {
            timeout { connectTimeoutMillis = 5_000; requestTimeoutMillis = 10_000; socketTimeoutMillis = 10_000 }
            apiKey?.takeIf { it.isNotBlank() }?.let { header(HttpHeaders.Authorization, "Bearer $it") }
            if (provider == "anthropic") {
                apiKey?.let { header("x-api-key", it) }
                header("anthropic-version", "2023-06-01")
            }
            if (provider == "github") header(HttpHeaders.Accept, "application/vnd.github+json")
        }
        val body = runCatching { resp.bodyAsText().take(4000) }.getOrDefault("")
        when (resp.status.value) {
            in 200..299 -> {
                if (provider == "github") {
                    val login = runCatching {
                        Json.parseToJsonElement(body).jsonObject["login"]?.jsonPrimitive?.contentOrNull
                    }.getOrNull()
                    "connected" to ("GitHub token ok" + (login?.let { " (@$it)" } ?: "") +
                        "; GitHub Models access depends on token permissions")
                } else {
                    val count = runCatching {
                        Json.parseToJsonElement(body).jsonObject["data"]?.jsonArray?.size
                    }.getOrNull()
                    "connected" to if (count != null) "$count models available" else "ok"
                }
            }
            401, 403 -> "error" to "key rejected by provider (${resp.status.value})"
            404 -> "error" to "models endpoint not found (404) - check base URL"
            429 -> "error" to "provider rate-limited the validation call (429); try Test again shortly"
            else -> "error" to "provider returned ${resp.status.value}"
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        "error" to "cannot reach provider (${e.javaClass.simpleName})"
    }
}

// ---- OAuth helpers (OpenRouter PKCE, Google, GitHub) ----

internal fun randomUrlToken(bytes: Int = 24): String =
    Base64.getUrlEncoder().withoutPadding()
        .encodeToString(ByteArray(bytes).also { SecureRandom().nextBytes(it) })

internal fun pkceChallenge(verifier: String): String =
    Base64.getUrlEncoder().withoutPadding().encodeToString(
        MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
    )

internal fun publicOrigin(call: ApplicationCall, config: AppConfig): String =
    config.publicBaseUrl ?: run {
        val scheme = call.request.header("X-Forwarded-Proto") ?: "http"
        "$scheme://${call.request.host()}:${call.request.port()}"
    }

internal fun escHtml(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;")
    .replace(">", "&gt;").replace("\"", "&quot;")

/**
 * Standalone OAuth result page (success/failure) in the web design tokens:
 * warm surface, one line SVG status icon, no emoji. [bodyHtml] is trusted
 * markup built by the caller (escape user data with [escHtml]).
 */
internal fun oauthResultPage(ok: Boolean, title: String, bodyHtml: String): String {
    val icon = if (ok) {
        "<circle cx=\"12\" cy=\"12\" r=\"9\"/><path d=\"m8.5 12.5 2.5 2.5 4.5-5.5\"/>"
    } else {
        "<path d=\"m21.7 18.4-8-14A2 2 0 0 0 12 3.4a2 2 0 0 0-1.7 1l-8 14A2 2 0 0 0 4 21.5h16a2 2 0 0 0 1.7-3.1z\"/>" +
            "<path d=\"M12 9v4M12 17h.01\"/>"
    }
    return "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">" +
        "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
        "<meta name=\"color-scheme\" content=\"dark light\"><title>${escHtml(title)} — easy_dev</title>" +
        "<style>:root{--bg:#F5F4ED;--surface:#FAF9F5;--border:#E3E0D2;--text:#1F1E1B;--muted:#5E5D56;" +
        "--ok:#4E7A34;--err:#B2442F;--accent:#B4552D}" +
        "@media (prefers-color-scheme:dark){:root{--bg:#262624;--surface:#30302E;--border:#44443F;" +
        "--text:#F5F4ED;--muted:#C2C0B6;--ok:#9DBE8C;--err:#E08A7A;--accent:#E8A58C}}" +
        "*{box-sizing:border-box}body{margin:0;min-height:100dvh;display:grid;place-items:center;" +
        "background:var(--bg);color:var(--text);padding:20px;" +
        "font-family:system-ui,-apple-system,\"Segoe UI\",Tahoma,sans-serif;line-height:1.65}" +
        "main{width:min(480px,100%);background:var(--surface);border:1px solid var(--border);" +
        "border-radius:16px;padding:28px}" +
        ".brand{font-family:ui-monospace,Menlo,Consolas,monospace;font-weight:700;font-size:14px;" +
        "color:var(--accent);margin-bottom:18px}" +
        ".ic{width:34px;height:34px;fill:none;stroke:currentColor;stroke-width:1.5;stroke-linecap:round;stroke-linejoin:round}" +
        ".ok{color:var(--ok)}.err{color:var(--err)}" +
        "h1{font-size:22px;line-height:1.35;margin:12px 0 8px;text-wrap:balance}" +
        "p{margin:0;color:var(--muted);font-size:15px}" +
        "code{display:block;margin-top:14px;padding:12px;border:1px solid var(--border);border-radius:10px;" +
        "font-family:ui-monospace,Menlo,Consolas,monospace;font-size:14px;word-break:break-all;" +
        "user-select:all;color:var(--text)}</style></head><body><main>" +
        "<div class=\"brand\">easy_dev</div>" +
        "<svg class=\"ic ${if (ok) "ok" else "err"}\" viewBox=\"0 0 24 24\" aria-hidden=\"true\">$icon</svg>" +
        "<h1>${escHtml(title)}</h1>$bodyHtml</main></body></html>"
}

/** Authorization URL for [provider] ("openrouter"|"google"|"github"), or null if unconfigured. */
internal fun oauthAuthUrl(
    config: AppConfig, provider: String, callbackUrl: String, state: String, challenge: String,
): String? {
    fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
    return when (provider) {
        "openrouter" -> "https://openrouter.ai/auth?callback_url=" + enc("$callbackUrl?state=$state") +
            "&code_challenge=$challenge&code_challenge_method=S256"
        "google" -> config.googleClientId?.let { clientId ->
            "https://accounts.google.com/o/oauth2/v2/auth?client_id=${enc(clientId)}" +
                "&redirect_uri=${enc(callbackUrl)}&response_type=code" +
                "&scope=${enc("openid email profile")}&state=${enc(state)}" +
                "&code_challenge=$challenge&code_challenge_method=S256" +
                "&access_type=online&prompt=select_account"
        }
        "github" -> config.githubClientId?.let { clientId ->
            "https://github.com/login/oauth/authorize?client_id=${enc(clientId)}" +
                "&redirect_uri=${enc(callbackUrl)}&scope=${enc("read:user user:email")}" +
                "&state=${enc(state)}&code_challenge=$challenge&code_challenge_method=S256"
        }
        else -> null
    }
}

private fun formEncode(fields: Map<String, String>): String =
    fields.entries.joinToString("&") {
        URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8")
    }

/** Exchanges a Google auth code; returns the ID token, or null. Secret stays server-side. */
internal suspend fun exchangeGoogleCode(
    deps: ZenDeps, code: String, verifier: String, redirectUri: String,
): String? {
    val config = deps.config
    val clientId = config.googleClientId ?: return null
    val clientSecret = config.googleClientSecret ?: return null
    val tokenUrl = config.env["GOOGLE_OAUTH_TOKEN_URL"]?.takeIf { it.isNotBlank() }
        ?: "https://oauth2.googleapis.com/token"
    return try {
        val resp = deps.client.clientPost(tokenUrl) {
            timeout { connectTimeoutMillis = 5_000; requestTimeoutMillis = 15_000; socketTimeoutMillis = 15_000 }
            header(HttpHeaders.ContentType, "application/x-www-form-urlencoded")
            setBody(formEncode(mapOf(
                "code" to code, "client_id" to clientId, "client_secret" to clientSecret,
                "redirect_uri" to redirectUri, "grant_type" to "authorization_code",
                "code_verifier" to verifier,
            )))
        }
        val body = resp.bodyAsText()
        if (resp.status.value !in 200..299) {
            connectLog.info("google oauth exchange failed status={}", resp.status.value)
            return null
        }
        Json.parseToJsonElement(body).jsonObject["id_token"]?.jsonPrimitive?.contentOrNull
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        connectLog.info("google oauth exchange error: {}", e.javaClass.simpleName)
        null
    }
}

/** Exchanges a GitHub auth code; returns the access token, or null. */
internal suspend fun exchangeGithubCode(
    deps: ZenDeps, code: String, verifier: String, redirectUri: String,
): String? {
    val config = deps.config
    val clientId = config.githubClientId ?: return null
    val clientSecret = config.githubClientSecret ?: return null
    val tokenUrl = config.env["GITHUB_OAUTH_TOKEN_URL"]?.takeIf { it.isNotBlank() }
        ?: "https://github.com/login/oauth/access_token"
    return try {
        val resp = deps.client.clientPost(tokenUrl) {
            timeout { connectTimeoutMillis = 5_000; requestTimeoutMillis = 15_000; socketTimeoutMillis = 15_000 }
            header(HttpHeaders.ContentType, "application/x-www-form-urlencoded")
            header(HttpHeaders.Accept, "application/json")
            setBody(formEncode(mapOf(
                "code" to code, "client_id" to clientId, "client_secret" to clientSecret,
                "redirect_uri" to redirectUri, "code_verifier" to verifier,
            )))
        }
        val body = resp.bodyAsText()
        if (resp.status.value !in 200..299) {
            connectLog.info("github oauth exchange failed status={}", resp.status.value)
            return null
        }
        Json.parseToJsonElement(body).jsonObject["access_token"]?.jsonPrimitive?.contentOrNull
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        connectLog.info("github oauth exchange error: {}", e.javaClass.simpleName)
        null
    }
}

data class GithubIdentity(
    val id: String, val login: String, val email: String?, val name: String?,
)

/** Fetches the GitHub profile (+ primary verified email when the profile hides it). */
internal suspend fun fetchGithubIdentity(deps: ZenDeps, token: String): GithubIdentity? {
    val base = githubApiBase(deps.config.env)
    return try {
        val resp = deps.client.clientGet("$base/user") {
            timeout { connectTimeoutMillis = 5_000; requestTimeoutMillis = 15_000; socketTimeoutMillis = 15_000 }
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.Accept, "application/vnd.github+json")
        }
        if (resp.status.value !in 200..299) return null
        val obj = Json.parseToJsonElement(resp.bodyAsText()).jsonObject
        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return null
        val login = obj["login"]?.jsonPrimitive?.contentOrNull ?: return null
        var email = obj["email"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase()
        if (email.isNullOrBlank()) {
            email = runCatching {
                val emailsResp = deps.client.clientGet("$base/user/emails") {
                    timeout { connectTimeoutMillis = 5_000; requestTimeoutMillis = 15_000; socketTimeoutMillis = 15_000 }
                    header(HttpHeaders.Authorization, "Bearer $token")
                    header(HttpHeaders.Accept, "application/vnd.github+json")
                }
                if (emailsResp.status.value !in 200..299) null else {
                    val arr = Json.parseToJsonElement(emailsResp.bodyAsText()).jsonArray
                    val primary = arr.mapNotNull { it as? kotlinx.serialization.json.JsonObject }
                        .firstOrNull {
                            it["primary"]?.jsonPrimitive?.contentOrNull == "true" &&
                                it["verified"]?.jsonPrimitive?.contentOrNull == "true"
                        } ?: arr.mapNotNull { it as? kotlinx.serialization.json.JsonObject }
                        .firstOrNull { it["verified"]?.jsonPrimitive?.contentOrNull == "true" }
                    primary?.get("email")?.jsonPrimitive?.contentOrNull?.trim()?.lowercase()
                }
            }.getOrNull()
        }
        GithubIdentity(id, login, email, obj["name"]?.jsonPrimitive?.contentOrNull)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        connectLog.info("github identity fetch error: {}", e.javaClass.simpleName)
        null
    }
}

fun Route.connectAiRoutes(deps: ZenDeps) {
    val config = deps.config
    val db = deps.db
    val catalog = connectCatalog(config)
    val catalogById = catalog.associateBy { it.id }

    suspend fun ApplicationCall.handleTestProvider() {
        val uid = userId() ?: return respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
        val id = parameters["id"]?.toLongOrNull()
            ?: return respondError(HttpStatusCode.BadRequest, "validation_error", "invalid provider id")
        val existing = io { db.providerKeyById(uid, id) }
            ?: return respondError(HttpStatusCode.NotFound, "provider_not_found", "provider not found")
        val key = existing.keyEncrypted?.let { runCatching { decryptToken(it, config.encryptionKey) }.getOrNull() }
        val baseUrl = existing.baseUrl ?: catalogById[existing.provider]?.baseUrl ?: ""
        val (status, detail) = validateProviderKey(deps.client, existing.provider, baseUrl, key, config.env)
        io { db.setProviderKeyStatus(uid, id, status, detail) }
        audit(db, uid, "provider_tested", this, config, detail = "${existing.provider}:$status")
        respond(io { db.providerKeyById(uid, id) }!!.toDto())
    }

    suspend fun ApplicationCall.handleRevokeProvider() {
        val uid = userId() ?: return respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
        val id = parameters["id"]?.toLongOrNull()
            ?: return respondError(HttpStatusCode.BadRequest, "validation_error", "invalid provider id")
        if (!io { db.deleteProviderKey(uid, id) })
            return respondError(HttpStatusCode.NotFound, "provider_not_found", "provider not found")
        audit(db, uid, "provider_revoked", this, config, detail = id.toString())
        respondText(
            buildJsonObject { put("ok", true); put("revoked", true); put("id", id) }.toString(),
            ContentType.Application.Json,
        )
    }

    suspend fun ApplicationCall.handleOAuthStart(providerRaw: String) {
        val uid = userId() ?: return respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
        val provider = providerRaw.lowercase()
        if (provider !in setOf("openrouter", "google", "github")) {
            return respondError(
                HttpStatusCode.BadRequest, "validation_error",
                "OAuth is available for openrouter, google and github; other providers use an API key. $SUBSCRIPTION_NOTE",
            )
        }
        if (!oauthConfigured(config, provider)) {
            val envNames = when (provider) {
                "google" -> "GOOGLE_CLIENT_ID + GOOGLE_CLIENT_SECRET"
                "github" -> "GITHUB_CLIENT_ID + GITHUB_CLIENT_SECRET"
                else -> ""
            }
            return respondError(
                HttpStatusCode.NotImplemented, "oauth_not_configured",
                "$provider OAuth is not configured on this server (set $envNames and PUBLIC_BASE_URL). " +
                    "API-key connect still works.",
            )
        }
        val verifier = randomUrlToken(48)
        val state = randomUrlToken(24)
        io { db.saveOAuthState(state, uid, provider, verifier, ttlMs = 10 * 60 * 1000) }
        val callback = "${publicOrigin(this, config)}/me/providers/$provider/oauth/callback"
        val authUrl = oauthAuthUrl(config, provider, callback, state, pkceChallenge(verifier))
            ?: return respondError(HttpStatusCode.NotImplemented, "oauth_not_configured", "$provider OAuth is not configured")
        respondText(
            buildJsonObject {
                put("authUrl", authUrl); put("state", state); put("provider", provider)
                put("callbackUrl", callback)
            }.toString(),
            ContentType.Application.Json,
        )
    }

    suspend fun ApplicationCall.handleOAuthCallback(providerRaw: String) {
        val provider = providerRaw.lowercase()
        val code = request.queryParameters["code"]
        val state = request.queryParameters["state"]
        val stored = state?.let { io { db.consumeOAuthState(it) } }
        if (code.isNullOrBlank() || stored == null || stored.provider != provider) {
            return respondText(
                oauthResultPage(false, "${escHtml(provider)} connect failed", "<p>Missing/expired state or code. Go back to Easy Dev and try again.</p>"),
                ContentType.Text.Html, HttpStatusCode.BadRequest,
            )
        }
        val callback = "${publicOrigin(this, config)}/me/providers/$provider/oauth/callback"
        try {
            when (provider) {
                "openrouter" -> {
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
                        return respondText(
                            oauthResultPage(false, "OpenRouter connect failed", "<p>Code exchange failed (${resp.status.value}). Try again from Easy Dev.</p>"),
                            ContentType.Text.Html, HttpStatusCode.BadGateway,
                        )
                    }
                    val (status, detail) = validateProviderKey(
                        deps.client, "openrouter", "https://openrouter.ai/api/v1", key, config.env,
                    )
                    io {
                        db.createProviderKey(
                            stored.userId, "openrouter", "OAuth", "https://openrouter.ai/api/v1",
                            encryptToken(key, config.encryptionKey), maskKey(key), status, detail,
                            authMethod = "oauth",
                        )
                    }
                    audit(db, stored.userId, "provider_connected", this, config, detail = "openrouter:oauth:$status")
                    respondText(
                        oauthResultPage(true, "OpenRouter connected", "<p>You can close this tab and return to Easy Dev.</p>"),
                        ContentType.Text.Html,
                    )
                }
                "google" -> {
                    val idToken = exchangeGoogleCode(deps, code, stored.codeVerifier, callback)
                    val identity = idToken?.let { token ->
                        config.googleClientId?.let { GoogleVerifier(deps.client, it).verify(token) }
                    }
                    if (identity == null) {
                        return respondText(
                            oauthResultPage(false, "Google connect failed", "<p>Code exchange or ID-token verification failed. Try again from Easy Dev.</p>"),
                            ContentType.Text.Html, HttpStatusCode.BadGateway,
                        )
                    }
                    val linked = runCatching {
                        io { db.linkGoogleSub(stored.userId, identity.sub, identity.name) }
                    }.isSuccess
                    if (!linked) {
                        return respondText(
                            oauthResultPage(false, "Google connect failed", "<p>This Google account is already linked to another Easy Dev account.</p>"),
                            ContentType.Text.Html, HttpStatusCode.Conflict,
                        )
                    }
                    audit(db, stored.userId, "google_linked", this, config, detail = identity.email)
                    respondText(
                        oauthResultPage(
                            true, "Google connected",
                            "<p>Signed-in identity linked (${escHtml(identity.email)}). " +
                                "Note: Google OAuth does not grant a Gemini API key — connect one from Google AI Studio " +
                                "in Connect AI if you want your own Gemini quota. You can close this tab.</p>",
                        ),
                        ContentType.Text.Html,
                    )
                }
                "github" -> {
                    val token = exchangeGithubCode(deps, code, stored.codeVerifier, callback)
                    val identity = token?.let { fetchGithubIdentity(deps, it) }
                    if (token == null || identity == null) {
                        return respondText(
                            oauthResultPage(false, "GitHub connect failed", "<p>Code exchange or profile fetch failed. Try again from Easy Dev.</p>"),
                            ContentType.Text.Html, HttpStatusCode.BadGateway,
                        )
                    }
                    runCatching { io { db.linkGithubId(stored.userId, identity.id, identity.name) } }
                    val (status, detail) = validateProviderKey(
                        deps.client, "github", "https://models.github.ai/inference", token, config.env,
                    )
                    io {
                        db.createProviderKey(
                            stored.userId, "github", "@${identity.login}",
                            "https://models.github.ai/inference",
                            encryptToken(token, config.encryptionKey), maskKey(token), status, detail,
                            authMethod = "oauth",
                        )
                    }
                    audit(db, stored.userId, "provider_connected", this, config, detail = "github:oauth:$status")
                    respondText(
                        oauthResultPage(
                            true, "GitHub connected",
                            "<p>@${escHtml(identity.login)} linked. " +
                                "GitHub Models access depends on the token's permissions. You can close this tab.</p>",
                        ),
                        ContentType.Text.Html,
                    )
                }
                else -> respondText(
                    oauthResultPage(false, "Unknown OAuth provider", "<p>Go back to Easy Dev and try again.</p>"), ContentType.Text.Html, HttpStatusCode.BadRequest,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            connectLog.info("{} oauth error: {}", provider, e.javaClass.simpleName)
            respondText(
                oauthResultPage(false, "${escHtml(provider)} connect failed", "<p>${e.javaClass.simpleName}. Try again from Easy Dev.</p>"),
                ContentType.Text.Html, HttpStatusCode.BadGateway,
            )
        }
    }

    // Public catalog (no secrets): lets the website/app explain connect
    // options and the subscription limit before sign-in.
    get("/connect/catalog") {
        call.respondText(buildJsonObject {
            put("catalog", Json.parseToJsonElement(
                kotlinx.serialization.json.Json { encodeDefaults = true }.encodeToString(
                    ProviderCatalogResponse.serializer(), ProviderCatalogResponse(catalog),
                )
            ).jsonObject["catalog"] ?: JsonPrimitive(null as String?))
            put("subscriptionNote", SUBSCRIPTION_NOTE)
        }.toString(), ContentType.Application.Json)
    }

    authenticate("auth-jwt") {
        get("/me/providers/catalog") {
            call.respond(ProviderCatalogResponse(catalog))
        }
        get("/me/providers") {
            val uid = call.userId() ?: return@get call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
            call.respond(ProviderKeyListResponse(io { db.listProviderKeys(uid) }.map { it.toDto() }))
        }
        get("/me/providers/status") {
            val uid = call.userId() ?: return@get call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
            val rows = io { db.listProviderKeys(uid) }
            val user = io { db.userById(uid) }
            call.respondText(buildJsonObject {
                put("connected", rows.count { it.status == "connected" })
                put("errors", rows.count { it.status == "error" })
                put("total", rows.size)
                put("googleLinked", user?.googleSub != null)
                putJsonObject("oauth") {
                    put("openrouter", oauthConfigured(config, "openrouter"))
                    put("google", oauthConfigured(config, "google"))
                    put("github", oauthConfigured(config, "github"))
                }
                put("subscriptionNote", SUBSCRIPTION_NOTE)
                putJsonArray("providers") {
                    rows.forEach { row ->
                        add(buildJsonObject {
                            put("id", row.id); put("provider", row.provider)
                            put("status", row.status)
                            row.statusDetail?.let { put("statusDetail", it) }
                            put("masked", row.masked); put("authMethod", row.authMethod)
                            row.model?.let { put("model", it) }
                            row.lastCheckedAt?.let { put("lastCheckedAt", it) }
                        })
                    }
                }
            }.toString(), ContentType.Application.Json)
        }
        get("/me/providers/oauth/status") {
            call.userId() ?: return@get call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
            call.respondText(buildJsonObject {
                putJsonArray("providers") {
                    listOf("openrouter", "google", "github").forEach { provider ->
                        add(buildJsonObject {
                            put("provider", provider)
                            put("configured", oauthConfigured(config, provider))
                            put("startUrl", "/me/providers/$provider/oauth/start")
                            put("callbackUrl", "${publicOrigin(call, config)}/me/providers/$provider/oauth/callback")
                            if (!oauthConfigured(config, provider)) {
                                put(
                                    "detail",
                                    when (provider) {
                                        "google" -> "set GOOGLE_CLIENT_ID + GOOGLE_CLIENT_SECRET"
                                        "github" -> "set GITHUB_CLIENT_ID + GITHUB_CLIENT_SECRET"
                                        else -> "not configured"
                                    },
                                )
                            }
                        })
                    }
                }
                put("subscriptionNote", SUBSCRIPTION_NOTE)
            }.toString(), ContentType.Application.Json)
        }
        post("/me/providers/validate") {
            call.userId() ?: return@post call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
            val req = call.receive<ProviderKeyRequest>()
            val entry = catalogById[req.provider.lowercase()]
                ?: return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "unknown provider '${req.provider}'")
            if (!entry.connectable) {
                return@post call.respondError(HttpStatusCode.BadRequest, "subscription_not_connectable", SUBSCRIPTION_NOTE)
            }
            val baseUrl = validBaseUrl(req.baseUrl) ?: entry.baseUrl.takeIf { it.isNotBlank() }
                ?: return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "baseUrl is required for ${entry.id}")
            val apiKey = req.apiKey?.trim()?.takeIf { it.isNotEmpty() }
            if (entry.needsKey && apiKey == null)
                return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "apiKey is required for ${entry.id}")
            val (status, detail) = validateProviderKey(deps.client, entry.id, baseUrl, apiKey, config.env)
            call.respondText(buildJsonObject {
                put("provider", entry.id); put("valid", status == "connected")
                put("status", status); put("detail", detail); put("stored", false)
            }.toString(), ContentType.Application.Json)
        }
        post("/me/providers") {
            val uid = call.userId() ?: return@post call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
            val req = call.receive<ProviderKeyRequest>()
            val entry = catalogById[req.provider.lowercase()]
                ?: return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "unknown provider '${req.provider}'")
            if (!entry.connectable) {
                return@post call.respondError(HttpStatusCode.BadRequest, "subscription_not_connectable", SUBSCRIPTION_NOTE)
            }
            val baseUrl = validBaseUrl(req.baseUrl) ?: entry.baseUrl.takeIf { it.isNotBlank() }
                ?: return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "baseUrl is required for ${entry.id}")
            val apiKey = req.apiKey?.trim()?.takeIf { it.isNotEmpty() }
            if (entry.needsKey && apiKey == null)
                return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "apiKey is required for ${entry.id}")
            if ((req.model?.length ?: 0) > 200)
                return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "model id too long")
            val (status, detail) = validateProviderKey(deps.client, entry.id, baseUrl, apiKey, config.env)
            val fullDetail = if (entry.id == "custom" && req.model.isNullOrBlank())
                "$detail; set a model id on this connection to route chat through it" else detail
            val row = io {
                db.createProviderKey(
                    uid, entry.id, req.label?.trim()?.take(60) ?: "", baseUrl,
                    apiKey?.let { encryptToken(it, config.encryptionKey) }, maskKey(apiKey), status, fullDetail,
                    model = req.model?.trim()?.takeIf { it.isNotEmpty() },
                    authMethod = when {
                        entry.id == "ollama" -> "local"
                        apiKey == null -> "none"
                        else -> "api_key"
                    },
                )
            }
            audit(db, uid, "provider_connected", call, config, detail = "${entry.id}:$status")
            call.respond(HttpStatusCode.Created, row.toDto())
        }
        get("/me/providers/{id}") {
            val uid = call.userId() ?: return@get call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
            val id = call.parameters["id"]?.toLongOrNull()
                ?: return@get call.respondError(HttpStatusCode.BadRequest, "validation_error", "invalid provider id")
            val row = io { db.providerKeyById(uid, id) }
                ?: return@get call.respondError(HttpStatusCode.NotFound, "provider_not_found", "provider not found")
            call.respond(row.toDto())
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
                validateProviderKey(deps.client, existing.provider, baseUrl, effectiveKey, config.env)
            } else "error" to "no base URL"
            val row = io {
                db.updateProviderKey(
                    uid, id, req.label?.trim()?.take(60) ?: existing.label, baseUrl,
                    newKey?.let { encryptToken(it, config.encryptionKey) }, maskKey(newKey), status, detail,
                    model = req.model?.trim()?.takeIf { it.isNotEmpty() } ?: existing.model,
                )
            } ?: return@put call.respondError(HttpStatusCode.NotFound, "provider_not_found", "provider not found")
            call.respond(row.toDto())
        }
        delete("/me/providers/{id}") { call.handleRevokeProvider() }
        post("/me/providers/{id}/revoke") { call.handleRevokeProvider() }
        post("/me/providers/{id}/test") { call.handleTestProvider() }
        post("/me/providers/{id}/validate") { call.handleTestProvider() }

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
                            putJsonArray("models") { models.forEach { add(JsonPrimitive(it)) } }
                        }.toString(), ContentType.Application.Json)
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { connectLog.debug("ollama probe failed for {}: {}", candidate, e.javaClass.simpleName) }
            }
            call.respondText(
                buildJsonObject {
                    put("found", false)
                    put(
                        "detail",
                        "no Ollama found at ${candidates.joinToString(", ")} - is `ollama serve` running and reachable from the companion?",
                    )
                }.toString(),
                ContentType.Application.Json,
            )
        }

        post("/me/providers/{provider}/oauth/start") {
            call.handleOAuthStart(call.parameters["provider"] ?: "")
        }
    }

    get("/me/providers/{provider}/oauth/callback") {
        call.handleOAuthCallback(call.parameters["provider"] ?: "")
    }
}
