package com.easydev.companion

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get as clientGet
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.http.ContentType
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.slf4j.LoggerFactory
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.SecureRandom
import java.security.interfaces.RSAPublicKey
import java.security.spec.RSAPublicKeySpec
import java.util.Base64

private val googleLog = LoggerFactory.getLogger("easydev-google")

data class GoogleIdentity(val sub: String, val email: String, val name: String?)

/** Fetches and caches Google's JWKS; verifies RS256 ID tokens properly. */
class GoogleVerifier(
    private val client: HttpClient,
    private val clientId: String,
    private val jwksUrl: String = "https://www.googleapis.com/oauth2/v3/certs",
) {
    private val mutex = Mutex()
    @Volatile private var cachedKeys: Map<String, RSAPublicKey> = emptyMap()
    @Volatile private var cachedAtMs: Long = 0

    private suspend fun keys(forceRefresh: Boolean = false): Map<String, RSAPublicKey> {
        if (!forceRefresh && cachedKeys.isNotEmpty() && System.currentTimeMillis() - cachedAtMs < 3600_000) {
            return cachedKeys
        }
        return mutex.withLock {
            if (!forceRefresh && cachedKeys.isNotEmpty() && System.currentTimeMillis() - cachedAtMs < 3600_000) {
                return@withLock cachedKeys
            }
            val text = client.clientGet(jwksUrl) {
                timeout { connectTimeoutMillis = 5_000; requestTimeoutMillis = 10_000; socketTimeoutMillis = 10_000 }
            }.bodyAsText()
            val root = Json.parseToJsonElement(text).jsonObject
            val parsed = mutableMapOf<String, RSAPublicKey>()
            for (keyEl in root["keys"]?.jsonArray ?: emptyList()) {
                val k = keyEl.jsonObject
                val kid = k["kid"]?.jsonPrimitive?.contentOrNull ?: continue
                val n = k["n"]?.jsonPrimitive?.contentOrNull ?: continue
                val e = k["e"]?.jsonPrimitive?.contentOrNull ?: continue
                runCatching {
                    val modulus = BigInteger(1, Base64.getUrlDecoder().decode(n))
                    val exponent = BigInteger(1, Base64.getUrlDecoder().decode(e))
                    val spec = RSAPublicKeySpec(modulus, exponent)
                    parsed[kid] = KeyFactory.getInstance("RSA").generatePublic(spec) as RSAPublicKey
                }
            }
            if (parsed.isNotEmpty()) {
                cachedKeys = parsed
                cachedAtMs = System.currentTimeMillis()
            }
            cachedKeys
        }
    }

    /** Returns the verified identity, or null (bad signature/claims/expired). */
    suspend fun verify(idToken: String): GoogleIdentity? {
        val decoded = runCatching { JWT.decode(idToken) }.getOrNull() ?: return null
        val kid = decoded.keyId ?: return null
        var publicKey = keys()[kid]
        if (publicKey == null) publicKey = keys(forceRefresh = true)[kid]
        if (publicKey == null) return null
        val verified = try {
            JWT.require(Algorithm.RSA256(publicKey, null))
                .withIssuer("https://accounts.google.com", "accounts.google.com")
                .withAudience(clientId)
                .build()
                .verify(idToken)
        } catch (e: Exception) {
            googleLog.info("google id token rejected: {}", e.javaClass.simpleName)
            return null
        }
        val email = verified.getClaim("email").asString()?.trim()?.lowercase() ?: return null
        val emailVerified = verified.getClaim("email_verified").asBoolean() == true
        if (!emailVerified) return null
        val sub = verified.subject ?: return null
        return GoogleIdentity(sub, email, verified.getClaim("name").asString())
    }
}

fun Route.googleAuthRoutes(
    deps: ZenDeps,
    issueSession: suspend (ApplicationCall, UserRow) -> AuthResponse,
    seedDefaultServer: suspend (UserRow) -> Unit,
) {
    val config = deps.config
    val db = deps.db
    val verifier = config.googleClientId?.let { GoogleVerifier(deps.client, it) }

    post("/auth/google") {
        if (verifier == null || config.googleClientId == null) {
            return@post call.respondError(
                HttpStatusCode.NotImplemented, "google_disabled",
                "Google sign-in is not configured on this server (set GOOGLE_CLIENT_ID)",
            )
        }
        val req = runCatching { call.receive<GoogleAuthRequest>() }.getOrNull()
        val idToken = req?.idToken?.takeIf { it.isNotBlank() }
            ?: return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "idToken is required")
        val identity = verifier.verify(idToken)
            ?: return@post call.respondError(HttpStatusCode.Unauthorized, "google_invalid_token", "invalid Google ID token")
        // Link by Google subject first, then by verified email, else create.
        var user = io { db.userByGoogleSub(identity.sub) }
        if (user == null) {
            val byEmail = io { db.userByEmail(identity.email) }
            if (byEmail != null) {
                io { db.linkGoogleSub(byEmail.id, identity.sub, identity.name) }
                user = io { db.userById(byEmail.id) }
            }
        }
        if (user == null) {
            val randomPassword = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(ByteArray(32).also { SecureRandom().nextBytes(it) })
            val created = io { db.createUser(identity.email, identity.name, hashPassword(randomPassword)) }
                ?: return@post call.respondError(HttpStatusCode.Conflict, "email_taken", "email already registered")
            io { db.linkGoogleSub(created.id, identity.sub, identity.name) }
            user = io { db.userById(created.id) } ?: created
            seedDefaultServer(user)
            audit(db, user.id, "register_google", call, config)
        }
        val finalUser = user!!
        if (finalUser.banned) {
            return@post call.respondError(HttpStatusCode.Forbidden, "banned", "account is banned")
        }
        audit(db, finalUser.id, "login_google", call, config)
        call.respond(issueSession(call, finalUser))
    }

    authenticate("auth-jwt") {
        post("/auth/logout-everywhere") {
            val uid = call.userId()
                ?: return@post call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
            val revoked = io { db.revokeAllRefreshTokens(uid) }
            audit(db, uid, "logout_everywhere", call, config, detail = "revoked=$revoked")
            call.respond(OkResponse(ok = true))
        }
        delete("/me") {
            val uid = call.userId()
                ?: return@delete call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
            val mediaPaths = io { db.mediaPathsForUser(uid) }
            // Audit first: the audit rows cascade-delete with the user.
            audit(db, uid, "account_deleted", call, config)
            if (!io { db.deleteUser(uid) }) {
                return@delete call.respondError(HttpStatusCode.NotFound, "user_not_found", "user not found")
            }
            mediaPaths.forEach { path -> runCatching { File(path).delete() } }
            call.respond(OkResponse(ok = true))
        }
    }

    // ---- OAuth sign-in (authorization-code + PKCE): Google & GitHub ----
    // POST /auth/oauth/{provider}/start -> {authUrl}; the provider redirects
    // to GET /auth/oauth/{provider}/callback, which parks a one-time exchange
    // code (hashed at rest, 5 min) and hands it to the opener window /
    // shows it for manual paste. POST /auth/oauth/exchange {code} -> tokens.
    // Unconfigured provider (env client id/secret missing) -> honest 501.
    get("/auth/oauth/providers") {
        call.respondText(buildJsonObject {
            putJsonArray("providers") {
                listOf("google", "github", "openrouter").forEach { provider ->
                    add(buildJsonObject {
                        put("provider", provider)
                        put("configured", oauthConfigured(config, provider))
                        put("signIn", provider != "openrouter")
                        put("connect", true)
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

    // Browser entry (Android fallback when no Google account is on-device):
    // GET /auth/oauth/google/start?client=android -> 302 to Google; the
    // callback then deep-links back into the app (easydev://auth?code=...).
    get("/auth/oauth/{provider}/start") {
        val provider = call.parameters["provider"]?.lowercase() ?: ""
        val client = if (call.request.queryParameters["client"] == "android") "android" else "web"
        if (provider !in setOf("google", "github") || !oauthConfigured(config, provider)) {
            return@get call.respondText(
                oauthResultPage(false, "Sign-in unavailable", "<p>${escHtml(provider)} OAuth is not configured on this server.</p>"),
                ContentType.Text.Html, HttpStatusCode.NotImplemented,
            )
        }
        val verifier = randomUrlToken(48)
        val state = randomUrlToken(24)
        io { db.saveOAuthLoginFlow(state, provider, verifier, ttlMs = 10 * 60 * 1000, client = client) }
        val callback = "${publicOrigin(call, config)}/auth/oauth/$provider/callback"
        val authUrl = oauthAuthUrl(config, provider, callback, state, pkceChallenge(verifier))
            ?: return@get call.respondText(
                oauthResultPage(false, "Sign-in unavailable", "<p>Go back to Easy Dev and try again.</p>"), ContentType.Text.Html, HttpStatusCode.NotImplemented,
            )
        call.respondRedirect(authUrl)
    }

    post("/auth/oauth/{provider}/start") {
        val provider = call.parameters["provider"]?.lowercase() ?: ""
        if (provider !in setOf("google", "github")) {
            return@post call.respondError(
                HttpStatusCode.BadRequest, "validation_error",
                "OAuth sign-in is available for google and github (OpenRouter OAuth connects a provider key after sign-in). $SUBSCRIPTION_NOTE",
            )
        }
        if (!oauthConfigured(config, provider)) {
            val envNames = if (provider == "google") "GOOGLE_CLIENT_ID + GOOGLE_CLIENT_SECRET"
                else "GITHUB_CLIENT_ID + GITHUB_CLIENT_SECRET"
            return@post call.respondError(
                HttpStatusCode.NotImplemented, "oauth_not_configured",
                "$provider OAuth sign-in is not configured on this server (set $envNames and PUBLIC_BASE_URL). " +
                    "Email/password sign-in still works.",
            )
        }
        val verifier = randomUrlToken(48)
        val state = randomUrlToken(24)
        io { db.saveOAuthLoginFlow(state, provider, verifier, ttlMs = 10 * 60 * 1000) }
        val callback = "${publicOrigin(call, config)}/auth/oauth/$provider/callback"
        val authUrl = oauthAuthUrl(config, provider, callback, state, pkceChallenge(verifier))
            ?: return@post call.respondError(
                HttpStatusCode.NotImplemented, "oauth_not_configured", "$provider OAuth is not configured",
            )
        call.respondText(buildJsonObject {
            put("authUrl", authUrl); put("state", state); put("provider", provider)
            put("callbackUrl", callback)
        }.toString(), ContentType.Application.Json)
    }

    get("/auth/oauth/{provider}/callback") {
        val provider = call.parameters["provider"]?.lowercase() ?: ""
        val code = call.request.queryParameters["code"]
        val state = call.request.queryParameters["state"]
        val flow = state?.let { io { db.consumeOAuthLoginFlow(it) } }
        if (provider !in setOf("google", "github") || code.isNullOrBlank() ||
            flow == null || flow.provider != provider
        ) {
            return@get call.respondText(
                oauthResultPage(false, "Sign-in failed", "<p>Missing/expired state or code. Go back to Easy Dev and try again.</p>"),
                ContentType.Text.Html, HttpStatusCode.BadRequest,
            )
        }
        val callback = "${publicOrigin(call, config)}/auth/oauth/$provider/callback"
        var user: UserRow? = null
        try {
            if (provider == "google") {
                val idToken = exchangeGoogleCode(deps, code, flow.codeVerifier, callback)
                val identity = idToken?.let { token ->
                    config.googleClientId?.let { GoogleVerifier(deps.client, it).verify(token) }
                }
                if (identity != null) {
                    user = io { db.userByGoogleSub(identity.sub) }
                    if (user == null) {
                        val byEmail = io { db.userByEmail(identity.email) }
                        if (byEmail != null) {
                            runCatching { io { db.linkGoogleSub(byEmail.id, identity.sub, identity.name) } }
                            user = io { db.userById(byEmail.id) }
                        }
                    }
                    if (user == null) {
                        val randomPassword = Base64.getUrlEncoder().withoutPadding()
                            .encodeToString(ByteArray(32).also { SecureRandom().nextBytes(it) })
                        val created = io {
                            db.createUser(identity.email, identity.name, hashPassword(randomPassword))
                        }
                        if (created != null) {
                            io { db.linkGoogleSub(created.id, identity.sub, identity.name) }
                            user = io { db.userById(created.id) } ?: created
                            seedDefaultServer(user!!)
                            audit(db, user!!.id, "register_google_oauth", call, config)
                        }
                    }
                }
            } else {
                val token = exchangeGithubCode(deps, code, flow.codeVerifier, callback)
                val identity = token?.let { fetchGithubIdentity(deps, it) }
                if (token != null && identity != null) {
                    user = io { db.userByGithubId(identity.id) }
                    if (user == null && identity.email != null) {
                        val byEmail = io { db.userByEmail(identity.email) }
                        if (byEmail != null) {
                            runCatching { io { db.linkGithubId(byEmail.id, identity.id, identity.name) } }
                            user = io { db.userById(byEmail.id) }
                        }
                    }
                    if (user == null) {
                        // GitHub's documented noreply address when the email is private.
                        val email = identity.email
                            ?: "${identity.id}+${identity.login}@users.noreply.github.com"
                        val randomPassword = Base64.getUrlEncoder().withoutPadding()
                            .encodeToString(ByteArray(32).also { SecureRandom().nextBytes(it) })
                        val created = io {
                            db.createUser(email, identity.name ?: identity.login, hashPassword(randomPassword))
                        }
                        if (created != null) {
                            io { db.linkGithubId(created.id, identity.id, identity.name) }
                            user = io { db.userById(created.id) } ?: created
                            seedDefaultServer(user!!)
                            audit(db, user!!.id, "register_github_oauth", call, config)
                        }
                    }
                    // Also connect the GitHub token as a provider key (Models).
                    val finalUser = user
                    if (finalUser != null && !finalUser.banned) {
                        val (status, detail) = validateProviderKey(
                            deps.client, "github", "https://models.github.ai/inference", token, config.env,
                        )
                        runCatching {
                            io {
                                db.createProviderKey(
                                    finalUser.id, "github", "@${identity.login}",
                                    "https://models.github.ai/inference",
                                    encryptToken(token, config.encryptionKey), maskKey(token),
                                    status, detail, authMethod = "oauth",
                                )
                            }
                        }
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            googleLog.info("{} oauth login error: {}", provider, e.javaClass.simpleName)
        }
        val finalUser = user
        if (finalUser == null) {
            return@get call.respondText(
                oauthResultPage(false, "Sign-in failed", "<p>Could not verify your ${escHtml(provider)} account. Try again from Easy Dev.</p>"),
                ContentType.Text.Html, HttpStatusCode.BadGateway,
            )
        }
        if (finalUser.banned) {
            return@get call.respondText(
                oauthResultPage(false, "Sign-in failed", "<p>This account is banned.</p>"),
                ContentType.Text.Html, HttpStatusCode.Forbidden,
            )
        }
        audit(db, finalUser.id, "login_${provider}_oauth", call, config)
        val exchangeCode = randomUrlToken(32)
        if (flow.client == "android") {
            io { db.saveOAuthExchange(hashToken(exchangeCode), provider, finalUser.id, ttlMs = 5 * 60 * 1000) }
            return@get call.respondRedirect("easydev://auth?code=$exchangeCode&provider=$provider")
        }
        io { db.saveOAuthExchange(hashToken(exchangeCode), provider, finalUser.id, ttlMs = 5 * 60 * 1000) }
        val origin = publicOrigin(call, config)
        call.respondText(
            oauthResultPage(
                true, "Signed in",
                "<p>Returning to Easy Dev… If this tab stays open, copy this one-time code " +
                    "into the app:</p><code>${escHtml(exchangeCode)}</code>" +
                    "<script>try{if(window.opener){window.opener.postMessage(" +
                    "{type:'easydev-oauth',provider:'$provider',code:'$exchangeCode'},'${escHtml(origin)}');" +
                    "setTimeout(function(){window.close()},600);}}catch(e){}</script>",
            ),
            ContentType.Text.Html,
        )
    }

    post("/auth/oauth/exchange") {
        val raw = runCatching { call.receiveText() }.getOrNull() ?: ""
        val code = runCatching {
            Json.parseToJsonElement(raw).jsonObject["code"]?.jsonPrimitive?.contentOrNull
        }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            ?: return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "code is required")
        val userId = io { db.consumeOAuthExchange(hashToken(code)) }
            ?: return@post call.respondError(
                HttpStatusCode.Unauthorized, "oauth_code_invalid",
                "exchange code invalid, expired or already used",
            )
        val user = io { db.userById(userId) }
            ?: return@post call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "user not found")
        if (user.banned) {
            return@post call.respondError(HttpStatusCode.Forbidden, "banned", "account is banned")
        }
        call.respond(issueSession(call, user))
    }
}
