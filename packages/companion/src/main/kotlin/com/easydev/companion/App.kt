package com.easydev.companion

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.http.content.OutgoingContent
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.auth.principal
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.autohead.AutoHeadResponse
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.defaultheaders.DefaultHeaders
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.contentLength
import io.ktor.server.response.respondBytes
import io.ktor.server.request.header
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.queryString
import io.ktor.server.request.receive
import io.ktor.server.request.uri
import io.ktor.server.request.userAgent
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.util.AttributeKey
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.cancel
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.writeFully
import io.ktor.utils.io.writeStringUtf8
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory
import java.io.IOException
import java.net.URI
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CountDownLatch
import kotlin.random.Random

private val log = LoggerFactory.getLogger("easydev-companion")

fun main() {
    val config = loadConfig()
    val server = embeddedServer(Netty, port = config.port, host = config.host, configure = {
        // SSE streams are long-lived: no write timeout (heartbeat + socket
        // timeouts govern them), generous concurrency limits.
        responseWriteTimeoutSeconds = 0
        requestReadTimeoutSeconds = 120
        runningLimit = 128
        requestQueueLimit = 512
        tcpKeepAlive = true
    }) { module(config) }
    server.start(wait = false)
    println("Easy Dev companion $VERSION listening on 0.0.0.0:${config.port} (db: ${config.dbPath})")
    val stopped = CountDownLatch(1)
    Runtime.getRuntime().addShutdownHook(Thread {
        // Graceful: stop accepting, let in-flight requests (incl. streams
        // that finish promptly) drain, then force-close what remains.
        log.info("shutdown signal received, draining (grace={}ms timeout={}ms)", config.shutdownGraceMs, config.shutdownTimeoutMs)
        runCatching { server.stop(config.shutdownGraceMs, config.shutdownTimeoutMs) }
        stopped.countDown()
    })
    stopped.await()
}

private val EMAIL_RE = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
private val RequestIdKey = AttributeKey<String>("requestId")
private val UserIdKey = AttributeKey<Long>("userId")

private fun validateEmailPassword(email: String, password: String): String? = when {
    !EMAIL_RE.matches(email) -> "invalid email"
    password.length < 8 -> "password must be at least 8 characters"
    password.length > 200 -> "password too long"
    else -> null
}

/** Returns normalized URL or null if invalid. */
private fun validateServerUrl(raw: String): String? {
    val url = raw.trim().trimEnd('/')
    if (url.length > 500) return null
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    if (uri.scheme != "http" && uri.scheme != "https") return null
    if (uri.host.isNullOrBlank() || uri.userInfo != null) return null
    return url
}

internal fun UserRow.toDto(config: AppConfig? = null) = UserDto(
    id, email, name, createdAt,
    role = if (config != null && email.lowercase() in config.adminEmails) "admin" else "user",
    banned = banned, premium = premium,
)
private fun ServerRow.toDto() = ServerDto(id, name, url, tokenEncrypted != null, "/proxy/$id", createdAt, updatedAt)

internal fun ApplicationCall.requestId(): String? = attributes.getOrNull(RequestIdKey)
internal fun ApplicationCall.userId(): Long? =
    principal<JWTPrincipal>()?.payload?.subject?.toLongOrNull() ?: attributes.getOrNull(UserIdKey)

internal fun clientIp(call: ApplicationCall, config: AppConfig): String =
    if (config.trustProxy)
        call.request.header("X-Forwarded-For")?.split(",")?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            ?: call.request.local.remoteHost
    else call.request.local.remoteHost

private fun isLoopback(host: String): Boolean =
    host == "127.0.0.1" || host == "::1" || host == "localhost" || host.startsWith("127.")

/**
 * Structured error response; no-op if the response is already committed.
 *
 * Deliberately respondText(JSON), NOT respond(status, ErrorResponse):
 * ContentNegotiation negotiates against the request Accept header, and the
 * app's streaming chat sends `Accept: text/event-stream` only. Negotiating a
 * JSON error against that yields 406 Not Acceptable, which masked the real
 * status (e.g. 401 for an expired JWT showed up as "HTTP 406"). Errors must
 * always go out with their true status, whatever the client asked to accept.
 */
internal suspend fun ApplicationCall.respondError(status: HttpStatusCode, code: String, message: String) {
    if (response.isCommitted) return
    val body = buildJsonObject {
        put("error", message)
        put("code", code)
        put("message", message)
        put("requestId", requestId()?.let { JsonPrimitive(it) } ?: JsonPrimitive(null as String?))
    }.toString()
    respondText(body, ContentType.Application.Json, status)
}

/** Best-effort audit write: never fail the request because auditing failed. */
internal suspend fun audit(db: Db, userId: Long?, event: String, call: ApplicationCall, config: AppConfig, detail: String? = null) {
    runCatching {
        withContext(Dispatchers.IO) {
            db.audit(userId, event, clientIp(call, config), call.request.userAgent(), detail)
        }
    }.onFailure { log.warn("audit write failed for event={} user={}: {}", event, userId, it.message) }
}

internal suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

fun Application.module(config: AppConfig) {
    val db = Db(config.dbPath, poolSize = config.dbPoolSize, busyTimeoutMs = config.dbBusyTimeoutMs)
    val metrics = Metrics()
    val rateLimiter = RateLimiter()
    runCatching { db.pruneAudit(config.auditRetentionDays) }
        .onFailure { log.warn("audit prune failed: {}", it.message) }

    val client = if (config.testHttpEngine != null) {
        HttpClient(config.testHttpEngine) {
            followRedirects = false
            install(HttpTimeout) {
                connectTimeoutMillis = config.proxyConnectTimeoutMs
                requestTimeoutMillis = config.proxyRequestTimeoutMs
                socketTimeoutMillis = config.proxySocketTimeoutMs
            }
        }
    } else HttpClient(CIO) {
        followRedirects = false
        install(HttpTimeout) {
            connectTimeoutMillis = config.proxyConnectTimeoutMs
            requestTimeoutMillis = config.proxyRequestTimeoutMs
            socketTimeoutMillis = config.proxySocketTimeoutMs
        }
        engine {
            maxConnectionsCount = 200
            endpoint.maxConnectionsPerRoute = 50
            endpoint.connectAttempts = 1 // retries are handled explicitly, with backoff
        }
    }
    val zenPool = ProviderPool(config.env)
    val zenDeps = ZenDeps(config, db, client, rateLimiter, zenPool)
    log.info(
        "zen gateway enabled={} providers={} aliases={}",
        config.zenEnabled,
        zenPool.configuredProviders().map { it.def.id },
        zenPool.availableAliases(),
    )
    // Keep the fast local model resident (HRMP-style): warm at startup and
    // every 10 minutes so the first app answer never pays model load time.
    val localWarm = Thread {
        while (!Thread.currentThread().isInterrupted) {
            runCatching {
                kotlinx.coroutines.runBlocking {
                    val models = zenDeps.discovery.models()
                    val aliases = resolveLocalAliases(models)
                    val warm = config.env["LOCAL_WARM_MODELS"]?.split(",")?.map { it.trim() }
                        ?.filter { it.isNotEmpty() }
                        ?: listOfNotNull(aliases.general)
                    for (model in warm) {
                        val ok = warmLocalModel(client, zenDeps.ollamaBase, model,
                            config.env["LOCAL_KEEP_ALIVE"]?.takeIf { it.isNotBlank() } ?: "24h")
                        log.info("local model warm model={} ok={}", model, ok)
                    }
                }
            }.onFailure { log.warn("local warm failed: {}", it.message) }
            try { Thread.sleep(600_000) } catch (e: InterruptedException) { break }
        }
    }.apply { isDaemon = true; name = "local-warm"; start() }
    // Media retention cleanup: once at startup, then hourly.
    val mediaCleanup = Thread {
        while (!Thread.currentThread().isInterrupted) {
            runCatching { cleanupOldMedia(config, db) }
                .onFailure { log.warn("media cleanup failed: {}", it.message) }
            try { Thread.sleep(3600_000) } catch (e: InterruptedException) { break }
        }
    }.apply { isDaemon = true; name = "media-cleanup"; start() }
    environment.monitor.subscribe(ApplicationStopped) {
        log.info("application stopping: closing http client and db pool")
        mediaCleanup.interrupt(); localWarm.interrupt()
        client.close(); db.close()
    }

    // encodeDefaults: structured-error/health fields (code/message/status/service)
    // must always be present, not only when they differ from the default.
    install(AutoHeadResponse)
    install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; encodeDefaults = true }) }
    install(DefaultHeaders) {
        header("X-Content-Type-Options", "nosniff")
        header("X-Frame-Options", "DENY")
        header("Referrer-Policy", "no-referrer")
        header("Permissions-Policy", "camera=(), microphone=(), geolocation=()")
        header(
            "Content-Security-Policy",
            "default-src 'self'; script-src 'self' 'unsafe-inline' https://accounts.google.com; " +
                "style-src 'self' 'unsafe-inline' https://accounts.google.com https://fonts.googleapis.com; " +
                "font-src 'self' https://fonts.gstatic.com; " +
                "img-src 'self' data: blob: https:; " +
                "connect-src 'self' https://accounts.google.com; frame-src https://accounts.google.com; " +
                "frame-ancestors 'none'; upgrade-insecure-requests",
        )
    }
    install(CORS) {
        anyHost()
        allowHeader(HttpHeaders.Authorization)
        allowHeader(HttpHeaders.ContentType)
        allowHeader("X-Request-Id")
        allowHeader("Last-Event-ID")
        exposeHeader("X-Request-Id")
        allowMethod(HttpMethod.Options); allowMethod(HttpMethod.Get); allowMethod(HttpMethod.Post)
        allowMethod(HttpMethod.Put); allowMethod(HttpMethod.Patch); allowMethod(HttpMethod.Delete)
        maxAgeInSeconds = 3600
    }
    install(StatusPages) {
        exception<BadRequestException> { call, _ ->
            call.respondError(HttpStatusCode.BadRequest, "bad_request", "invalid request body (expected JSON)")
        }
        exception<Throwable> { call, cause ->
            if (cause is CancellationException) throw cause
            log.error("unhandled error requestId={} path={}", call.requestId(), call.request.path(), cause)
            call.respondError(HttpStatusCode.InternalServerError, "internal_error", "internal error")
        }
        status(HttpStatusCode.NotFound) { call, _ ->
            call.respondError(HttpStatusCode.NotFound, "not_found", "not found: ${call.request.path()}")
        }
        status(HttpStatusCode.MethodNotAllowed) { call, _ ->
            call.respondError(HttpStatusCode.MethodNotAllowed, "method_not_allowed", "method not allowed: ${call.request.httpMethod.value} ${call.request.path()}")
        }
    }
    install(Authentication) {
        jwt("auth-jwt") {
            realm = "easydev-companion"
            verifier(
                JWT.require(Algorithm.HMAC256(config.jwtSecret))
                    .withIssuer(JWT_ISSUER).withAudience(JWT_AUDIENCE).build()
            )
            validate { credential ->
                if (credential.payload.getClaim("type").asString() == "access") JWTPrincipal(credential.payload) else null
            }
            challenge { _, _ ->
                call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized: missing or expired access token")
            }
        }
    }

    // Cross-cutting: request id, no-store, body-size cap, rate limiting
    // (per IP and per authenticated user), request timeout, metrics + access log.
    intercept(ApplicationCallPipeline.Call) {
        val startedNs = System.nanoTime()
        val path = call.request.path()
        val requestId = call.request.header("X-Request-Id")
            ?.takeIf { it.length in 1..64 && it.all { c -> c.isLetterOrDigit() || c == '-' || c == '_' } }
            ?: UUID.randomUUID().toString()
        call.attributes.put(RequestIdKey, requestId)
        call.response.header("X-Request-Id", requestId)
        if (path.startsWith("/auth/") || path.startsWith("/me") || path.startsWith("/servers") ||
            path.startsWith("/proxy/") || path.startsWith("/v1/") || path.startsWith("/media/") ||
            path.startsWith("/terminal") || path.startsWith("/admin/") || path.startsWith("/chat/") ||
            path.startsWith("/team") || path == "/metrics"
        ) call.response.header(HttpHeaders.CacheControl, "no-store")

        var statusForMetrics: Int? = null
        try {
            // Body-size cap (declared length; chunked bodies are checked again on read).
            val isProxy = path.startsWith("/proxy/")
            val isMedia = path.startsWith("/media/") || path == "/v1/audio/transcriptions"
            val isGateway = path.startsWith("/v1/")
            val declaredLength = call.request.contentLength()
            val bodyLimit = when {
                isProxy -> config.proxyMaxBodyBytes
                isMedia -> config.mediaMaxBytes + 1_048_576
                isGateway -> maxOf(config.maxBodyBytes, 16L * 1_048_576) // vision data URIs
                else -> config.maxBodyBytes
            }
            if (declaredLength != null && declaredLength > bodyLimit) {
                statusForMetrics = 413
                call.respondError(HttpStatusCode.PayloadTooLarge, "payload_too_large", "request body too large (max $bodyLimit bytes)")
                finish(); return@intercept
            }

            // Identify the user (if any) for per-user rate limiting. Signature
            // is verified here; the auth plugin re-verifies for protected routes.
            val bearer = call.request.header(HttpHeaders.Authorization)
                ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }?.substring(7)?.trim()
            val userId = bearer?.let { verifyAccessToken(it, config.jwtSecret)?.subject?.toLongOrNull() }
            if (userId != null) call.attributes.put(UserIdKey, userId)

            val ip = clientIp(call, config)
            val isAuthPath = path.startsWith("/auth/")
            val decisions = buildList {
                if (isAuthPath) add(rateLimiter.tryAcquire("auth:ip:$ip", config.authRateLimitPerMinute))
                add(rateLimiter.tryAcquire("all:ip:$ip", config.generalRateLimitPerMinute))
                if (userId != null) add(rateLimiter.tryAcquire("all:user:$userId", config.userRateLimitPerMinute))
            }
            val rejected = decisions.firstOrNull { !it.allowed }
            if (rejected != null) {
                statusForMetrics = 429
                val retryAfterSec = ((rejected.retryAfterMs + 999) / 1000).coerceAtLeast(1)
                call.response.header(HttpHeaders.RetryAfter, retryAfterSec.toString())
                call.respondError(HttpStatusCode.TooManyRequests, "rate_limited", "rate limit exceeded, retry in ${retryAfterSec}s")
                finish(); return@intercept
            }

            // Overall timeout for companion API calls. Proxy/SSE streams are
            // governed by upstream connect/socket timeouts instead.
            // /team bot chats run a model completion (own candidate timeouts).
            if (isProxy || isGateway || isMedia || path.startsWith("/terminal") || path.startsWith("/team") || config.requestTimeoutMs <= 0) {
                proceed()
            } else {
                try {
                    withTimeout(config.requestTimeoutMs) { proceed() }
                } catch (e: TimeoutCancellationException) {
                    statusForMetrics = 504
                    log.warn("request timeout requestId={} path={} after {}ms", requestId, path, config.requestTimeoutMs)
                    call.respondError(HttpStatusCode.GatewayTimeout, "request_timeout", "request timed out")
                }
            }
        } catch (e: CancellationException) {
            statusForMetrics = statusForMetrics ?: 499 // client disconnected
            throw e
        } catch (e: Throwable) {
            statusForMetrics = statusForMetrics ?: 500
            throw e
        } finally {
            val durationMs = (System.nanoTime() - startedNs) / 1_000_000
            val status = statusForMetrics ?: call.response.status()?.value ?: 200
            metrics.recordRequest(path, status, durationMs)
            log.info(
                "{} {} {} {}ms requestId={} user={}",
                call.request.httpMethod.value, path, status, durationMs, requestId,
                call.attributes.getOrNull(UserIdKey)?.toString() ?: "-",
            )
        }
    }

    val indexHtml: String = object {}.javaClass.getResource("/static/index.html")?.readText()
        ?: "<h1>Easy Dev companion</h1>"
    val installSh: String = object {}.javaClass.getResource("/static/install.sh")?.readText()
        ?: "#!/usr/bin/env bash\necho 'installer unavailable' >&2\nexit 1\n"
    val cliBundle: String = object {}.javaClass.getResource("/static/easydev.mjs")?.readText() ?: ""
    val staticCache = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
    fun staticBytes(name: String): ByteArray = staticCache.computeIfAbsent(name) {
        object {}.javaClass.getResourceAsStream("/static/$it")?.readBytes() ?: ByteArray(0)
    }
    suspend fun ApplicationCall.respondStatic(name: String, type: ContentType) {
        val bytes = staticBytes(name)
        val etag = "\"" + java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }.take(32) + "\""
        response.header(HttpHeaders.ETag, etag)
        response.header(HttpHeaders.CacheControl, "public, max-age=86400")
        if (request.header(HttpHeaders.IfNoneMatch) == etag) respond(HttpStatusCode.NotModified)
        else respondBytes(bytes, type)
    }

    // Deep-health upstream probe, cached + single-flight.
    val healthMutex = Mutex()
    val cachedUpstream = java.util.concurrent.atomic.AtomicReference<Pair<Long, UpstreamHealth>?>(null)
    suspend fun upstreamHealth(): UpstreamHealth {
        val url = config.defaultEasydevUrl
            ?: return UpstreamHealth(configured = false, ok = true)
        cachedUpstream.get()?.let { (at, value) ->
            if (System.currentTimeMillis() - at < config.healthCacheMs) return value
        }
        return healthMutex.withLock {
            cachedUpstream.get()?.let { (at, value) ->
                if (System.currentTimeMillis() - at < config.healthCacheMs) return@withLock value
            }
            val started = System.nanoTime()
            var lastError: Exception? = null
            var result: UpstreamHealth? = null
            val attempts = config.upstreamRetryAttempts.coerceIn(1, 10)
            for (attempt in 1..attempts) {
                try {
                    val resp = client.get("$url/health") {
                        timeout {
                            connectTimeoutMillis = config.healthUpstreamTimeoutMs
                            requestTimeoutMillis = config.healthUpstreamTimeoutMs
                            socketTimeoutMillis = config.healthUpstreamTimeoutMs
                        }
                        config.defaultEasydevToken?.let { header(HttpHeaders.Authorization, "Bearer $it") }
                    }
                    val body = runCatching { resp.bodyAsText().take(4096) }.getOrDefault("")
                    val version = Regex(""""version"\s*:\s*"([^"]+)"""").find(body)?.groupValues?.get(1)
                    result = UpstreamHealth(
                        configured = true,
                        ok = resp.status.value in 200..299,
                        latencyMs = (System.nanoTime() - started) / 1_000_000,
                        version = version,
                    )
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                    if (attempt < attempts) delay(backoffMs(config, attempt))
                }
            }
            val final = result ?: UpstreamHealth(
                configured = true, ok = false,
                latencyMs = (System.nanoTime() - started) / 1_000_000,
            ).also { log.warn("upstream health check failed: {}", lastError?.javaClass?.simpleName) }
            cachedUpstream.set(System.currentTimeMillis() to final)
            final
        }
    }

    suspend fun healthResponse(): Pair<HttpStatusCode, HealthResponse> {
        val dbLatency = withTimeoutOrNull(2_000) { io { db.healthCheck() } }
        val upstream = upstreamHealth()
        val dbOk = dbLatency != null
        val status = when {
            !dbOk -> "down"
            upstream.configured && !upstream.ok -> "degraded"
            else -> "ok"
        }
        val body = HealthResponse(
            ok = status == "ok",
            version = VERSION,
            status = status,
            uptimeSeconds = metrics.uptimeSeconds(),
            db = DbHealth(ok = dbOk, latencyMs = dbLatency ?: -1),
            upstream = upstream,
        )
        return (if (dbOk) HttpStatusCode.OK else HttpStatusCode.ServiceUnavailable) to body
    }

    fun issueTokens(user: UserRow, refreshToken: String): AuthResponse = AuthResponse(
        user = user.toDto(config),
        accessToken = issueAccessToken(user.id, user.email, config.jwtSecret, config.accessTokenTtlSeconds),
        refreshToken = refreshToken,
        expiresIn = config.accessTokenTtlSeconds,
    )

    suspend fun newSessionTokens(call: ApplicationCall, user: UserRow): AuthResponse {
        val refresh = newRefreshToken()
        io {
            db.saveRefreshToken(
                user.id, hashToken(refresh),
                System.currentTimeMillis() + config.refreshTokenTtlSeconds * 1000,
                ip = clientIp(call, config), userAgent = call.request.userAgent(),
            )
        }
        return issueTokens(user, refresh)
    }

    routing {
        get("/") { call.respondText(indexHtml, ContentType.Text.Html) }
        get("/app") { call.respondText(indexHtml, ContentType.Text.Html) }
        get("/health") {
            val (status, body) = healthResponse()
            // ?deep=1 / readiness semantics: any degraded component -> 503.
            val deep = call.request.queryParameters["deep"] in setOf("1", "true")
            call.respond(if (deep && !body.ok) HttpStatusCode.ServiceUnavailable else status, body)
        }
        get("/health/ready") {
            val (_, body) = healthResponse()
            call.respond(if (body.ok) HttpStatusCode.OK else HttpStatusCode.ServiceUnavailable, body)
        }
        get("/global/health") {
            val (status, body) = healthResponse()
            call.respond(status, body)
        }
        get("/logo.png") { call.respondStatic("logo.png", ContentType.Image.PNG) }
        get("/favicon.png") { call.respondStatic("favicon.png", ContentType.Image.PNG) }
        get("/favicon.ico") { call.respondStatic("favicon.png", ContentType.Image.PNG) }
        get("/apple-touch-icon.png") { call.respondStatic("apple-touch-icon.png", ContentType.Image.PNG) }
        get("/og-image.png") { call.respondStatic("og-image.png", ContentType.Image.PNG) }
        get("/download/apk") { call.respondRedirect(config.apkUrl) }
        // CLI installer: curl -fsSL https://easy-dev.aivern.online/install.sh | bash
        get("/install.sh") {
            call.response.headers.append(HttpHeaders.ContentDisposition, "inline; filename=\"install.sh\"")
            call.respondText(installSh, ContentType("text", "x-shellscript"))
        }
        get("/easydev.mjs") {
            call.response.headers.append(HttpHeaders.ContentDisposition, "inline; filename=\"easydev.mjs\"")
            call.respondText(cliBundle, ContentType("text", "javascript"))
        }
        get("/metrics") {
            val token = config.metricsToken
            val presented = call.request.header("X-Metrics-Token")
                ?: call.request.header(HttpHeaders.Authorization)
                    ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }?.substring(7)?.trim()
            val tokenOk = token != null && presented != null &&
                MessageDigest.isEqual(token.toByteArray(), presented.toByteArray())
            // Behind a trusted proxy every peer looks like loopback, so the
            // localhost allowance only applies to direct connections.
            val localhostOk = config.metricsAllowLocalhost && !config.trustProxy &&
                isLoopback(call.request.local.remoteHost)
            if (!tokenOk && !localhostOk) {
                return@get call.respondError(
                    HttpStatusCode.Unauthorized, "unauthorized",
                    "metrics requires localhost access or a valid metrics token",
                )
            }
            val pool = io { db.poolStats() }
            if (call.request.queryParameters["format"] == "prometheus")
                call.respondText(metrics.prometheus(pool), ContentType.Text.Plain)
            else
                call.respond(metrics.snapshot(pool))
        }
        get("/api/docs") {
            call.respondText(
                """{"service":"easydev-companion","version":"$VERSION","endpoints":{
                "GET /health":"deep health {ok,status,version,uptimeSeconds,db,upstream}; ?deep=1 -> 503 when degraded",
                "GET /health/ready":"readiness probe (503 unless fully ok)",
                "GET /install.sh":"CLI installer (text/x-shellscript): curl -fsSL https://easy-dev.aivern.online/install.sh | bash",
                "GET /metrics":"counters/latency/pool (localhost or X-Metrics-Token; ?format=prometheus)",
                "POST /auth/register":"{email,password,name?} -> tokens",
                "POST /auth/login":"{email,password} -> tokens",
                "POST /auth/refresh":"{refreshToken} -> rotated tokens (reuse revokes the session family)",
                "POST /auth/logout":"{refreshToken} revoke one session",
                "POST /auth/logout-all":"revoke all my sessions (Bearer)",
                "GET /me":"current user (Bearer access token)",
                "GET /me/audit":"my audit log ?limit&offset (Bearer)",
                "GET /me/sessions":"my active sessions (Bearer)",
                "DELETE /me/sessions/{id}":"revoke one session (Bearer)",
                "GET /servers":"list my servers","POST /servers":"{name,url,token?} token stored AES-GCM encrypted, never returned",
                "GET|PUT|DELETE /servers/{id}":"read/update (token null=keep, ''=clear)/delete",
                "ANY /proxy/{serverId}/...":"forward to that easydev server with its stored token (SSE streaming, GET retries)",
                "GET /config/public":"{googleClientId, zenEnabled, testMode, zenAliases, quotas}",
                "POST /auth/google":"{idToken} Google sign-in (501 if GOOGLE_CLIENT_ID unset)",
                "POST /auth/logout-everywhere":"revoke all sessions (Bearer)",
                "DELETE /me":"delete my account and data (Bearer)",
                "GET /v1/models":"Zen aliases + real models with badges/capabilities (JWT or edz_ API key)",
                "POST /v1/chat/completions":"OpenAI-compatible chat, stream SSE, tools passthrough, provider fallback",
                "POST /v1/audio/transcriptions":"multipart transcription (Groq/Mistral, local whisper fallback WHISPER_URL)",
                "GET /terminal":"terminal info {cwd,session,timeoutMs} (Bearer JWT)",
                "POST /terminal/run":"{command,session?,timeoutMs?} real shell in /tmp/easydev-terminal/<uid> sandbox, 30s timeout (Bearer JWT)",
                "POST|GET|DELETE /me/api-keys":"personal Zen API keys (shown once, hashed at rest)",
                "GET /me/usage":"today usage + quotas + recent records",
                "GET|POST|PUT|DELETE /me/providers":"Connect AI: own provider keys, AES-GCM encrypted, masked",
                "POST /me/providers/{id}/test":"re-validate a connected provider",
                "POST /me/providers/ollama/detect":"probe for a local Ollama",
                "POST /me/providers/openrouter/oauth/start":"OpenRouter OAuth PKCE start -> {authUrl}",
                "GET /connect/catalog":"public Connect AI catalog incl. ChatGPT Plus/Claude Pro subscription note (official API/OpenRouter only)",
                "GET /me/providers/status|/oauth/status, GET /me/providers/{id}":"connection + OAuth status (501 details when env unset)",
                "POST /me/providers/validate":"dry-run key validation, nothing stored",
                "POST /me/providers/{id}/validate|revoke":"re-validate / revoke a connection",
                "POST /me/providers/{provider}/oauth/start":"OAuth connect start for openrouter|google|github -> {authUrl} (501 if env unset)",
                "GET /auth/oauth/providers, POST /auth/oauth/{google|github}/start, POST /auth/oauth/exchange":"OAuth sign-in (auth-code+PKCE, one-time exchange code; 501 if env unset)",
                "POST /media/upload":"multipart upload -> extracted context JSON (vision/transcript/pdf/text)",
                "POST /media/generate-image":"{prompt,width?,height?,model?,seed?,format?} Pollinations server-side -> stored image {id,url} or bytes",
                "POST /media/analyze-image|analyze-video|analyze-voice":"typed analysis (vision/moondream, ffmpeg frames, whisper)",
                "GET /media, GET|DELETE /media/{id}, GET /media/{id}/content":"own media library (auth-protected bytes)",
                "GET /features, GET /features/{section}":"agents/tools/MCP/skills/slash-commands/connect/media catalog with honest availability",
                "POST|GET /chat/sessions, GET|PUT|DELETE /chat/sessions/{id}":"companion chat sessions",
                "POST /chat/sessions/{id}/messages|fork|share|undo, GET /chat/sessions/{id}/export, GET /chat/shared/{token}":"append/fork/share/export/undo + public shared read",
                "GET|PUT /me/settings, PUT /me/settings/{section}":"organized settings (general/chat/connect/media/privacy)",
                "POST /admin/login":"{username,password} admin panel login (ADMIN_USERNAME/ADMIN_PASSWORD_HASH)",
                "GET /admin/overview|/admin/users, POST /admin/users/{id}/ban|premium":"admin token or ADMIN_EMAILS role; premium = no Zen quota",
                "GET /team":"Team bootstrap {bots,channels,triggers,runs,approvals,engines,apps} (Bearer <redacted>; seeds 4 bots)",
                "POST|PATCH|DELETE /team/bots[/{id}], POST /team/bots/{id}/duplicate|messages, GET|PUT /team/bots/{id}/memory":"team bots; /run & /write in chat go through approvals unless approvalLevel=full",
                "GET|POST /team/bots/{id}/computer[/terminal]":"bot server-computer workspace files + terminal (full, else approval)",
                "POST|PATCH|DELETE /team/channels[/{id}], GET|POST /team/channels/{id}/messages":"channels with auto|lead|mention responders",
                "POST|PATCH|DELETE /team/triggers[/{id}], POST /team/triggers/{id}/run|pause|resume, POST /team/hooks/{id}":"schedule|webhook|app_event triggers; webhook secret shown once, X-EasyDev-Secret header",
                "POST /team/approvals/{id}/decide":"{decision:allow|deny} executes in the bot sandbox",
                "POST|PATCH|DELETE /team/engines[/{id}], POST|DELETE /team/apps/{id}/connect":"zen|openai|acp|cli engines (keys encrypted, never returned) + apps catalog connect",
                "GET /team/search?q=, GET /team/export, POST /team/import":"search, markdown export (no secrets), import (routines paused)"},
                "errors":"{error,code,message,requestId} + X-Request-Id header"}""",
                ContentType.Application.Json,
            )
        }

        post("/auth/register") {
            val req = call.receive<RegisterRequest>()
            val email = req.email.trim().lowercase()
            validateEmailPassword(email, req.password)?.let {
                return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", it)
            }
            if ((req.name?.length ?: 0) > 100)
                return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "name too long")
            val passwordHash = io { hashPassword(req.password) }
            val user = io { db.createUser(email, req.name?.trim()?.takeIf { it.isNotEmpty() }, passwordHash) }
                ?: return@post call.respondError(HttpStatusCode.Conflict, "email_taken", "email already registered")
            // Out-of-the-box: seed the hosted Easy Dev server for new users.
            config.defaultEasydevUrl?.let { url ->
                runCatching {
                    io { db.createServer(user.id, "Easy Dev (hosted)", url, config.defaultEasydevToken?.let { encryptToken(it, config.encryptionKey) }) }
                }.onFailure { log.warn("seeding default server failed for user={}: {}", user.id, it.message) }
            }
            audit(db, user.id, "register", call, config)
            call.respond(HttpStatusCode.Created, newSessionTokens(call, user))
        }
        post("/auth/login") {
            val req = call.receive<LoginRequest>()
            val user = io { db.userByEmail(req.email.trim().lowercase()) }
            // Verify against a dummy hash for unknown emails so response
            // timing does not reveal whether the account exists.
            val passwordOk = io {
                if (user != null) verifyPassword(req.password, user.passwordHash)
                else { verifyPassword(req.password, DUMMY_BCRYPT_HASH); false }
            }
            if (user == null || !passwordOk) {
                metrics.authFailuresTotal.incrementAndGet()
                audit(db, user?.id, "login_failed", call, config, detail = req.email.trim().lowercase().take(100))
                return@post call.respondError(HttpStatusCode.Unauthorized, "invalid_credentials", "invalid email or password")
            }
            if (user.banned) {
                audit(db, user.id, "login_banned", call, config)
                return@post call.respondError(HttpStatusCode.Forbidden, "banned", "account is banned")
            }
            audit(db, user.id, "login", call, config)
            call.respond(newSessionTokens(call, user))
        }
        post("/auth/refresh") {
            val req = call.receive<RefreshRequest>()
            val newRefresh = newRefreshToken()
            val result = io {
                db.rotateRefreshToken(
                    oldTokenHash = hashToken(req.refreshToken),
                    newTokenHash = hashToken(newRefresh),
                    newExpiresAt = System.currentTimeMillis() + config.refreshTokenTtlSeconds * 1000,
                    ip = clientIp(call, config),
                    userAgent = call.request.userAgent(),
                    reuseLeewayMs = config.refreshReuseLeewayMs,
                )
            }
            when (result) {
                is RotateResult.Rotated -> {
                    val user = io { db.userById(result.userId) }
                        ?: return@post call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "user not found")
                    audit(db, user.id, "refresh", call, config)
                    call.respond(issueTokens(user, newRefresh))
                }
                is RotateResult.ReuseDetected -> {
                    metrics.refreshReuseDetectedTotal.incrementAndGet()
                    metrics.authFailuresTotal.incrementAndGet()
                    log.warn("refresh token reuse detected user={} ip={}", result.userId, clientIp(call, config))
                    audit(db, result.userId, "refresh_reuse_detected", call, config, detail = "session family revoked")
                    call.respondError(
                        HttpStatusCode.Unauthorized, "refresh_token_reuse_detected",
                        "refresh token reuse detected; session revoked, please log in again",
                    )
                }
                RotateResult.Expired -> {
                    metrics.authFailuresTotal.incrementAndGet()
                    call.respondError(HttpStatusCode.Unauthorized, "refresh_token_expired", "refresh token expired, please log in again")
                }
                RotateResult.Invalid -> {
                    metrics.authFailuresTotal.incrementAndGet()
                    call.respondError(HttpStatusCode.Unauthorized, "refresh_token_invalid", "refresh token invalid or revoked")
                }
            }
        }
        post("/auth/logout") {
            val req = runCatching { call.receive<LogoutRequest>() }.getOrNull()
            val token = req?.refreshToken?.takeIf { it.isNotBlank() }
            if (token != null) {
                val userId = io { db.refreshTokenUser(hashToken(token)) }
                io { db.revokeRefreshToken(hashToken(token), reason = "logout") }
                if (userId != null) audit(db, userId, "logout", call, config)
            }
            call.respond(OkResponse(ok = true))
        }

        authenticate("auth-jwt") {
            post("/auth/logout-all") {
                val uid = call.userId()
                    ?: return@post call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
                val revoked = io { db.revokeAllRefreshTokens(uid) }
                audit(db, uid, "logout_all", call, config, detail = "revoked=$revoked")
                call.respond(OkResponse(ok = true))
            }
            get("/me") {
                val user = call.userId()?.let { uid -> io { db.userById(uid) } }
                    ?: return@get call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
                call.respond(user.toDto(config))
            }
            get("/me/audit") {
                val uid = call.userId()
                    ?: return@get call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
                val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 200) ?: 50
                val offset = call.request.queryParameters["offset"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                val events = io { db.listAudit(uid, limit, offset) }
                call.respond(AuditListResponse(events.map {
                    AuditEventDto(it.id, it.event, it.ip, it.userAgent, it.detail, it.createdAt)
                }))
            }
            get("/me/sessions") {
                val uid = call.userId()
                    ?: return@get call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
                val sessions = io { db.listSessions(uid) }
                call.respond(SessionListResponse(sessions.map {
                    SessionDto(it.familyId, it.createdAt, it.expiresAt, it.ip, it.userAgent)
                }))
            }
            delete("/me/sessions/{id}") {
                val uid = call.userId()
                    ?: return@delete call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
                val familyId = call.parameters["id"]?.takeIf { it.isNotBlank() }
                    ?: return@delete call.respondError(HttpStatusCode.BadRequest, "validation_error", "invalid session id")
                if (!io { db.revokeSession(uid, familyId) })
                    return@delete call.respondError(HttpStatusCode.NotFound, "session_not_found", "session not found")
                audit(db, uid, "session_revoked", call, config, detail = familyId)
                call.respond(OkResponse(ok = true))
            }
            get("/servers") {
                val uid = call.userId()
                    ?: return@get call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
                call.respond(ServerListResponse(io { db.listServers(uid) }.map { it.toDto() }))
            }
            post("/servers") {
                val uid = call.userId()
                    ?: return@post call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
                val req = call.receive<ServerRequest>()
                val url = validateServerUrl(req.url)
                if (req.name.isBlank() || req.name.length > 80)
                    return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "name must be 1-80 characters")
                if (url == null)
                    return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "url must be http(s)://host[:port] without credentials")
                val token = req.token?.takeIf { it.isNotBlank() }
                val row = io { db.createServer(uid, req.name.trim(), url, token?.let { encryptToken(it, config.encryptionKey) }) }
                audit(db, uid, "server_created", call, config, detail = "${row.id}:${row.name}")
                call.respond(HttpStatusCode.Created, row.toDto())
            }
            get("/servers/{id}") {
                val uid = call.userId()
                    ?: return@get call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
                val id = call.parameters["id"]?.toLongOrNull()
                    ?: return@get call.respondError(HttpStatusCode.BadRequest, "validation_error", "invalid server id")
                val row = io { db.serverById(uid, id) }
                    ?: return@get call.respondError(HttpStatusCode.NotFound, "server_not_found", "server not found")
                call.respond(row.toDto())
            }
            put("/servers/{id}") {
                val uid = call.userId()
                    ?: return@put call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
                val id = call.parameters["id"]?.toLongOrNull()
                    ?: return@put call.respondError(HttpStatusCode.BadRequest, "validation_error", "invalid server id")
                val req = call.receive<ServerRequest>()
                val url = validateServerUrl(req.url)
                if (req.name.isBlank() || req.name.length > 80)
                    return@put call.respondError(HttpStatusCode.BadRequest, "validation_error", "name must be 1-80 characters")
                if (url == null)
                    return@put call.respondError(HttpStatusCode.BadRequest, "validation_error", "url must be http(s)://host[:port] without credentials")
                // token: null = keep stored, "" = clear, value = replace (re-encrypted)
                val row = io {
                    when {
                        req.token == null -> db.updateServer(uid, id, req.name.trim(), url, null, keepToken = true)
                        req.token.isBlank() -> db.updateServer(uid, id, req.name.trim(), url, null, keepToken = false)
                        else -> db.updateServer(uid, id, req.name.trim(), url, encryptToken(req.token, config.encryptionKey), keepToken = false)
                    }
                } ?: return@put call.respondError(HttpStatusCode.NotFound, "server_not_found", "server not found")
                audit(db, uid, "server_updated", call, config, detail = "${row.id}:${row.name}")
                call.respond(row.toDto())
            }
            delete("/servers/{id}") {
                val uid = call.userId()
                    ?: return@delete call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
                val id = call.parameters["id"]?.toLongOrNull()
                    ?: return@delete call.respondError(HttpStatusCode.BadRequest, "validation_error", "invalid server id")
                if (!io { db.deleteServer(uid, id) })
                    return@delete call.respondError(HttpStatusCode.NotFound, "server_not_found", "server not found")
                audit(db, uid, "server_deleted", call, config, detail = id.toString())
                call.respond(OkResponse(ok = true))
            }

            // Proxy: ANY /proxy/{serverId}/rest... -> {server.url}/rest...
            // with Authorization: Bearer <stored easydev token>. Responses are
            // streamed chunk-by-chunk with flush (SSE /event, /terminal/exec),
            // SSE heartbeats keep idle streams alive, client disconnects cancel
            // the upstream read, and idempotent GET/HEAD calls retry with
            // backoff on connect failures / upstream 502/503/504.
            route("/proxy/{serverId}/{path...}") {
                handle { proxy(call, db, config, client, metrics) }
            }
        }

        // Easy Dev Zen gateway + Connect AI + media + Google auth.
        zenRoutes(zenDeps)
        teamRoutes(zenDeps)
        terminalRoutes(zenDeps)
        connectAiRoutes(zenDeps)
        mediaRoutes(zenDeps)
        featuresRoutes(zenDeps)
        googleAuthRoutes(
            zenDeps,
            issueSession = { c, u -> newSessionTokens(c, u) },
            seedDefaultServer = { u ->
                config.defaultEasydevUrl?.let { url ->
                    runCatching {
                        io { db.createServer(u.id, "Easy Dev (hosted)", url, config.defaultEasydevToken?.let { encryptToken(it, config.encryptionKey) }) }
                    }.onFailure { log.warn("seeding default server failed for user={}: {}", u.id, it.message) }
                }
            },
        )
    }
}

/** Valid bcrypt hash of a random string, for login timing equalization. */
private const val DUMMY_BCRYPT_HASH = "\$2a\$12\$wgFnq6kjT99rkncmPquAdu9EbdvsXNVGMOjuLV2GbG6umviVhYBVi"

private fun backoffMs(config: AppConfig, attempt: Int): Long {
    val exp = config.upstreamRetryBaseDelayMs shl (attempt - 1).coerceIn(0, 5)
    return (exp + Random.nextLong(0, config.upstreamRetryBaseDelayMs + 1)).coerceAtMost(5_000)
}

/** Filters/records coding-session ownership for the shared hosted server. */
private suspend fun filterSharedResponse(
    db: Db, uid: Long, upstreamUrl: String, rest: String, method: HttpMethod, text: String,
): String {
    val parsed = runCatching { Json.parseToJsonElement(text) }.getOrNull() ?: return text
    return when {
        rest == "session" && method == HttpMethod.Get && parsed is JsonArray -> {
            val owned = io { db.ownedCodingSessionIds(upstreamUrl, uid) }
            JsonArray(parsed.filter { el ->
                val id = (el as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull
                id != null && id in owned
            }).toString()
        }
        rest == "permission" && method == HttpMethod.Get && parsed is JsonArray -> {
            val owned = io { db.ownedCodingSessionIds(upstreamUrl, uid) }
            JsonArray(parsed.filter { el ->
                val sid = (el as? JsonObject)?.let {
                    it["sessionID"]?.jsonPrimitive?.contentOrNull
                        ?: it["sessionId"]?.jsonPrimitive?.contentOrNull
                }
                sid != null && sid in owned
            }).toString()
        }
        parsed is JsonObject && (rest == "session" || rest.endsWith("/fork") || rest.endsWith("/compact")) -> {
            val newId = parsed["id"]?.jsonPrimitive?.contentOrNull
                ?: parsed["sessionID"]?.jsonPrimitive?.contentOrNull
                ?: parsed["sessionId"]?.jsonPrimitive?.contentOrNull
            if (!newId.isNullOrBlank()) io { db.recordCodingSessionOwner(upstreamUrl, newId, uid) }
            text
        }
        method == HttpMethod.Delete -> {
            Regex("^session/([\\w-]+)$").find(rest)?.let {
                io { db.deleteCodingSessionOwner(upstreamUrl, it.groupValues[1], uid) }
            }
            text
        }
        else -> text
    }
}

private suspend fun proxy(
    call: ApplicationCall, db: Db, config: AppConfig, client: HttpClient, metrics: Metrics,
) {
    val uid = call.userId()
        ?: return call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
    val serverId = call.parameters["serverId"]?.toLongOrNull()
        ?: return call.respondError(HttpStatusCode.BadRequest, "validation_error", "invalid server id")
    val server = io { db.serverById(uid, serverId) }
        ?: return call.respondError(HttpStatusCode.NotFound, "server_not_found", "server not found")

    // Preserve the raw (still percent-encoded) remainder of the path.
    val rawPath = call.request.uri.substringBefore('?')
    val rest = rawPath.removePrefix("/proxy/").substringAfter('/', "")
        .ifEmpty { call.parameters.getAll("path")?.joinToString("/") ?: "" }
    val query = call.request.queryString()
    val target = server.url + "/" + rest + if (query.isNotEmpty()) "?$query" else ""
    val method = call.request.httpMethod
    // Session isolation on the SHARED hosted easydev server: upstream
    // coding sessions are global there, so without this every account
    // saw (and could open/delete) every other account's sessions.
    // Ownership is recorded on create/fork/compact; lists are filtered
    // and direct access to someone else's session is a plain 404.
    // A user's own added server is untouched (single-owner by nature).
    val sharedHosted = config.defaultEasydevUrl != null &&
        server.url.trimEnd('/') == config.defaultEasydevUrl.trimEnd('/')
    val sessionMatch = Regex("^session/([\\w-]+)(/.*)?$").find(rest)
    if (sharedHosted && sessionMatch != null) {
        val owner = io { db.codingSessionOwner(server.url, sessionMatch.groupValues[1]) }
        if (owner != uid) {
            return call.respondError(HttpStatusCode.NotFound, "session_not_found", "session not found")
        }
    }
    // Global-workspace routes on the shared hosted server have no owner:
    // every account would see/act on the same files, git repo, config and
    // shell. Block them there (own servers untouched); the per-user
    // companion terminal (/terminal/run) remains available.
    if (sharedHosted) {
        val globalRoute = rest == "file" || rest.startsWith("file/") ||
            rest.startsWith("find/") || rest.startsWith("git/") ||
            rest.startsWith("terminal/") || rest == "config" ||
            rest.startsWith("config/") || rest == "stats" ||
            rest == "command" || rest == "acp" ||
            (sessionMatch != null && sessionMatch.groupValues[2] in setOf("/undo", "/redo", "/diff"))
        if (globalRoute) {
            return call.respondError(
                HttpStatusCode.Forbidden, "shared_workspace_isolated",
                "this section is isolated on the shared hosted server; use your own server or the in-app terminal",
            )
        }
        // Answering a permission prompt: only the session owner may.
        val permMatch = Regex("^permission/([\\w-]+)$").find(rest)
        if (permMatch != null && method == HttpMethod.Post) {
            val token = server.tokenEncrypted?.let { runCatching { decryptToken(it, config.encryptionKey) }.getOrNull() }
            val listText = runCatching {
                client.get(server.url + "/permission") {
                    if (!token.isNullOrBlank()) header(HttpHeaders.Authorization, "Bearer $token")
                }.bodyAsText()
            }.getOrDefault("[]")
            val entry = (runCatching { Json.parseToJsonElement(listText) }.getOrNull() as? JsonArray)
                ?.filterIsInstance<JsonObject>()
                ?.firstOrNull { it["id"]?.jsonPrimitive?.contentOrNull == permMatch.groupValues[1] }
            val sid = entry?.let {
                it["sessionID"]?.jsonPrimitive?.contentOrNull ?: it["sessionId"]?.jsonPrimitive?.contentOrNull
            }
            if (sid == null || io { db.codingSessionOwner(server.url, sid) } != uid) {
                return call.respondError(HttpStatusCode.NotFound, "permission_not_found", "permission request not found")
            }
        }
    }
    val intercept = sharedHosted && (
        (rest == "session" && (method == HttpMethod.Get || method == HttpMethod.Post)) ||
            (rest == "permission" && method == HttpMethod.Get) ||
            (sessionMatch != null && method == HttpMethod.Post &&
                (rest.endsWith("/fork") || rest.endsWith("/compact"))) ||
            (sessionMatch != null && method == HttpMethod.Delete && sessionMatch.groupValues[2].isEmpty())
        )
    val body: ByteArray? =
        if (method == HttpMethod.Get || method == HttpMethod.Head) null
        else runCatching { call.receive<ByteArray>() }.getOrNull()
    if (body != null && body.size > config.proxyMaxBodyBytes) {
        return call.respondError(
            HttpStatusCode.PayloadTooLarge, "payload_too_large",
            "request body too large (max ${config.proxyMaxBodyBytes} bytes)",
        )
    }
    val storedToken = server.tokenEncrypted?.let {
        runCatching { decryptToken(it, config.encryptionKey) }.getOrNull()
    }
    val accept = call.request.header(HttpHeaders.Accept)
    val streaming = accept?.contains("text/event-stream", ignoreCase = true) == true ||
        rest == "event" || rest.endsWith("/event") || rest.startsWith("terminal/")
    val idempotent = method == HttpMethod.Get || method == HttpMethod.Head
    val maxAttempts = if (idempotent) config.upstreamRetryAttempts.coerceIn(1, 10) else 1

    var lastError: Exception? = null
    for (attempt in 1..maxAttempts) {
        try {
            val retryableStatus = client.prepareRequest(target) {
                this.method = method
                timeout {
                    connectTimeoutMillis = config.proxyConnectTimeoutMs
                    // Streams run until either side closes; the socket
                    // (inactivity) timeout still reaps dead upstreams.
                    requestTimeoutMillis = if (streaming) Long.MAX_VALUE else config.proxyRequestTimeoutMs
                    socketTimeoutMillis = config.proxySocketTimeoutMs
                }
                call.request.header(HttpHeaders.ContentType)?.let { header(HttpHeaders.ContentType, it) }
                accept?.let { header(HttpHeaders.Accept, it) }
                call.request.header(HttpHeaders.AcceptLanguage)?.let { header(HttpHeaders.AcceptLanguage, it) }
                call.request.header("Last-Event-ID")?.let { header("Last-Event-ID", it) }
                call.request.header(HttpHeaders.IfNoneMatch)?.let { header(HttpHeaders.IfNoneMatch, it) }
                call.request.header(HttpHeaders.IfModifiedSince)?.let { header(HttpHeaders.IfModifiedSince, it) }
                call.requestId()?.let { header("X-Request-Id", it) }
                if (!storedToken.isNullOrBlank()) header(HttpHeaders.Authorization, "Bearer $storedToken")
                if (body != null && body.isNotEmpty()) setBody(body)
            }.execute { resp ->
                if (idempotent && attempt < maxAttempts && resp.status.value in setOf(502, 503, 504)) {
                    resp.bodyAsChannel().cancel()
                    return@execute true // retry
                }
                if (intercept) {
                    val text = resp.bodyAsText()
                    val out = if (resp.status.isSuccess()) {
                        filterSharedResponse(db, uid, server.url, rest, method, text)
                    } else text
                    call.respondText(out, ContentType.Application.Json, resp.status)
                } else {
                    // On the shared hosted server the /event stream carries
                    // EVERY account's session events; drop blocks whose
                    // sessionID is not owned by this user.
                    val sseFilter: (suspend (String) -> Boolean)? =
                        if (sharedHosted && rest == "event") {
                            var ownedCache: Set<String> = emptySet()
                            var ownedAt = 0L
                            { block: String ->
                                val sid = Regex("\"sessionID\"\\s*:\\s*\"([^\"]+)\"")
                                    .find(block)?.groupValues?.get(1)
                                when {
                                    sid != null -> {
                                        if (System.currentTimeMillis() - ownedAt > 5_000) {
                                            ownedCache = io { db.ownedCodingSessionIds(server.url, uid) }
                                            ownedAt = System.currentTimeMillis()
                                        }
                                        sid in ownedCache
                                    }
                                    // Only the connection greeting passes ownerless.
                                    else -> block.contains("server.connected")
                                }
                            }
                        } else null
                    streamProxyResponse(call, resp.status, resp.headers, resp.bodyAsChannel(), config, sseFilter)
                }
                false
            }
            if (!retryableStatus) return
            metrics.proxyRetriesTotal.incrementAndGet()
            delay(backoffMs(config, attempt))
        } catch (e: CancellationException) {
            throw e // client disconnected or server shutting down
        } catch (e: Exception) {
            lastError = e
            if (call.response.isCommitted) {
                // Mid-stream failure: the status/headers are already with the
                // client; the truncated body is the only honest signal left.
                log.warn("proxy stream failed mid-response requestId={} target={}: {}", call.requestId(), target, e.message)
                return
            }
            if (attempt < maxAttempts && isRetryableUpstreamError(e)) {
                metrics.proxyRetriesTotal.incrementAndGet()
                delay(backoffMs(config, attempt))
                continue
            }
            break
        }
    }

    val e = lastError
    val isTimeout = e is HttpRequestTimeoutException ||
        e?.javaClass?.simpleName?.contains("Timeout", ignoreCase = true) == true
    log.warn(
        "proxy upstream failure requestId={} server={} target={} error={}",
        call.requestId(), server.id, target, e?.let { "${it.javaClass.simpleName}: ${it.message}" },
    )
    if (isTimeout) {
        call.respondError(
            HttpStatusCode.GatewayTimeout, "upstream_timeout",
            "easydev server at ${server.url} timed out. Is `easydev serve --hostname 0.0.0.0 --port 4096` running there?",
        )
    } else {
        call.respondError(
            HttpStatusCode.BadGateway, "upstream_unavailable",
            "proxy: cannot reach easydev server at ${server.url} (${e?.message ?: e?.javaClass?.simpleName ?: "unknown error"}). " +
                "Is `easydev serve --hostname 0.0.0.0 --port 4096` running there?",
        )
    }
}

private fun isRetryableUpstreamError(e: Exception): Boolean =
    e is IOException || e is HttpRequestTimeoutException ||
        e.javaClass.simpleName.contains("Timeout", ignoreCase = true) ||
        e.javaClass.simpleName.contains("Connect", ignoreCase = true)

/**
 * Streams the upstream response to the client: chunked copy with a flush per
 * chunk, SSE heartbeat comments while upstream is idle, and upstream
 * cancellation when the client goes away.
 */
private suspend fun streamProxyResponse(
    call: ApplicationCall,
    status: HttpStatusCode,
    headers: io.ktor.http.Headers,
    upstreamBody: ByteReadChannel,
    config: AppConfig,
    sseBlockFilter: (suspend (String) -> Boolean)? = null,
) {
    val skip = setOf(
        "content-length", "transfer-encoding", "connection", "content-type",
        "cache-control", "keep-alive", "proxy-authenticate", "proxy-authorization",
        "te", "trailer", "upgrade",
    )
    headers.forEach { name, values ->
        if (name.lowercase() !in skip) values.forEach { call.response.header(name, it) }
    }
    val upstreamType = headers[HttpHeaders.ContentType]
        ?.let { runCatching { ContentType.parse(it) }.getOrNull() }
    val isSse = upstreamType?.match(ContentType.Text.EventStream) == true
    if (isSse) {
        call.response.header("X-Accel-Buffering", "no") // tell nginx/Caddy not to buffer
    }
    val upstreamLength = if (isSse) null else headers[HttpHeaders.ContentLength]?.toLongOrNull()
    val done = CompletableDeferred<Unit>()
    call.respond(object : OutgoingContent.WriteChannelContent() {
        override val contentType: ContentType? = upstreamType
        override val status: HttpStatusCode = status
        override val contentLength: Long? = upstreamLength
        override suspend fun writeTo(channel: ByteWriteChannel) {
            try {
                copyWithHeartbeat(upstreamBody, channel, isSse, config.sseHeartbeatMs, sseBlockFilter)
            } finally {
                done.complete(Unit)
            }
        }
    })
    // Keep the upstream response open until the engine has finished writing
    // it to the client (or the client disconnects and writeTo unwinds).
    done.await()
}

private suspend fun copyWithHeartbeat(
    upstream: ByteReadChannel,
    channel: ByteWriteChannel,
    isSse: Boolean,
    heartbeatMs: Long,
    sseBlockFilter: (suspend (String) -> Boolean)? = null,
) {
    val writeMutex = Mutex()
    val lastWriteMs = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())
    coroutineScope {
        val heartbeat = if (isSse && heartbeatMs > 0) launch {
            while (true) {
                delay((heartbeatMs / 2).coerceAtLeast(50))
                if (channel.isClosedForWrite) break
                if (System.currentTimeMillis() - lastWriteMs.get() >= heartbeatMs) {
                    try {
                        writeMutex.withLock {
                            channel.writeStringUtf8(": heartbeat\n\n")
                            channel.flush()
                            lastWriteMs.set(System.currentTimeMillis())
                        }
                    } catch (e: Exception) {
                        break // client gone; copy loop will unwind on its own write
                    }
                }
            }
        } else null
        try {
            val buffer = ByteArray(16 * 1024)
            var pendingText = ""
            while (true) {
                val read = upstream.readAvailable(buffer)
                if (read < 0) break
                if (read == 0) continue
                if (sseBlockFilter == null) {
                    writeMutex.withLock {
                        channel.writeFully(buffer, 0, read)
                        channel.flush()
                        lastWriteMs.set(System.currentTimeMillis())
                    }
                } else {
                    // Emit only complete SSE blocks that pass the filter.
                    pendingText += String(buffer, 0, read, Charsets.UTF_8)
                    while (true) {
                        val idx = pendingText.indexOf("\n\n")
                        if (idx < 0) break
                        val block = pendingText.substring(0, idx + 2)
                        pendingText = pendingText.substring(idx + 2)
                        if (sseBlockFilter(block)) {
                            writeMutex.withLock {
                                channel.writeStringUtf8(block)
                                channel.flush()
                                lastWriteMs.set(System.currentTimeMillis())
                            }
                        }
                    }
                }
            }
            runCatching { channel.flush() }
        } catch (e: CancellationException) {
            upstream.cancel(e)
            throw e
        } catch (e: Exception) {
            // Client disconnect (write fails) or upstream reset: stop pulling
            // from upstream so its handler/connection is released promptly.
            upstream.cancel(e)
            log.debug("proxy stream ended: {}", e.message)
        } finally {
            heartbeat?.cancel()
        }
    }
}
