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
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.post
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
}
