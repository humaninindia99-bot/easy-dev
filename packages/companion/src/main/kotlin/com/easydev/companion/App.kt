package com.easydev.companion

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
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
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.defaultheaders.DefaultHeaders
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.header
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.queryString
import io.ktor.server.request.receive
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
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.copyTo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

fun main() {
    val config = loadConfig()
    println("Easy Dev companion $VERSION listening on 0.0.0.0:${config.port} (db: ${config.dbPath})")
    embeddedServer(Netty, port = config.port, host = "0.0.0.0") { module(config) }.start(wait = true)
}

private val EMAIL_RE = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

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

private fun UserRow.toDto() = UserDto(id, email, name, createdAt)
private fun ServerRow.toDto() = ServerDto(id, name, url, tokenEncrypted != null, "/proxy/$id", createdAt, updatedAt)

private fun issueTokens(db: Db, config: AppConfig, user: UserRow): AuthResponse {
    val refresh = newRefreshToken()
    db.saveRefreshToken(user.id, hashToken(refresh), System.currentTimeMillis() + config.refreshTokenTtlSeconds * 1000)
    return AuthResponse(
        user = user.toDto(),
        accessToken = issueAccessToken(user.id, user.email, config.jwtSecret, config.accessTokenTtlSeconds),
        refreshToken = refresh,
        expiresIn = config.accessTokenTtlSeconds,
    )
}

private fun ApplicationCall.userId(): Long? =
    principal<JWTPrincipal>()?.payload?.subject?.toLongOrNull()

fun Application.module(config: AppConfig) {
    val db = Db(config.dbPath)
    val client = HttpClient(CIO) {
        followRedirects = false
        install(HttpTimeout) {
            connectTimeoutMillis = 10_000
            requestTimeoutMillis = 15 * 60_000
            socketTimeoutMillis = 15 * 60_000
        }
    }
    environment.monitor.subscribe(ApplicationStopped) { client.close(); db.close() }

    install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    install(DefaultHeaders) {
        header("X-Content-Type-Options", "nosniff")
        header("X-Frame-Options", "DENY")
        header("Referrer-Policy", "no-referrer")
        header("Permissions-Policy", "camera=(), microphone=(), geolocation=()")
        header(
            "Content-Security-Policy",
            "default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; " +
                "img-src 'self' data:; connect-src 'self'; frame-ancestors 'none'",
        )
    }
    install(CORS) {
        anyHost()
        allowHeader(HttpHeaders.Authorization)
        allowHeader(HttpHeaders.ContentType)
        allowMethod(HttpMethod.Options); allowMethod(HttpMethod.Get); allowMethod(HttpMethod.Post)
        allowMethod(HttpMethod.Put); allowMethod(HttpMethod.Patch); allowMethod(HttpMethod.Delete)
        maxAgeInSeconds = 3600
    }
    install(StatusPages) {
        exception<BadRequestException> { call, _ ->
            call.respond(HttpStatusCode.BadRequest, ErrorResponse("invalid request body (expected JSON)"))
        }
        exception<Throwable> { call, cause ->
            if (cause is CancellationException) throw cause
            call.application.environment.log.error("unhandled error", cause)
            if (!call.response.isCommitted)
                call.respond(HttpStatusCode.InternalServerError, ErrorResponse("internal error"))
        }
        status(HttpStatusCode.NotFound) { call, _ ->
            call.respond(HttpStatusCode.NotFound, ErrorResponse("not found: ${call.request.path()}"))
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
                call.respond(HttpStatusCode.Unauthorized, ErrorResponse("unauthorized: missing or expired access token"))
            }
        }
    }

    // Rate limiting (fixed window per IP): stricter on auth endpoints.
    val hits = ConcurrentHashMap<String, ArrayDeque<Long>>()
    intercept(ApplicationCallPipeline.Call) {
        val path = call.request.path()
        if (path.startsWith("/auth/") || path == "/me" || path.startsWith("/servers") || path.startsWith("/proxy/"))
            call.response.header(HttpHeaders.CacheControl, "no-store")
        val ip = if (config.trustProxy)
            call.request.header("X-Forwarded-For")?.split(",")?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
                ?: call.request.local.remoteHost
        else call.request.local.remoteHost
        val isAuth = path.startsWith("/auth/")
        val limit = if (isAuth) 20 else 600
        val key = (if (isAuth) "auth:" else "all:") + ip
        val now = System.currentTimeMillis()
        val exceeded = synchronized(hits) {
            val deque = hits.getOrPut(key) { ArrayDeque() }
            while (deque.isNotEmpty() && deque.first() < now - 60_000) deque.removeFirst()
            if (deque.size >= limit) true else { deque.addLast(now); false }
        }
        if (exceeded) {
            call.response.header(HttpHeaders.RetryAfter, "60")
            call.respond(HttpStatusCode.TooManyRequests, ErrorResponse("rate limit exceeded, retry in a minute"))
            finish()
        }
    }

    val indexHtml: String = object {}.javaClass.getResource("/static/index.html")?.readText()
        ?: "<h1>Easy Dev companion</h1>"

    routing {
        get("/") { call.respondText(indexHtml, ContentType.Text.Html) }
        get("/app") { call.respondText(indexHtml, ContentType.Text.Html) }
        get("/health") { call.respond(HealthResponse(ok = true, version = VERSION)) }
        get("/global/health") { call.respond(HealthResponse(ok = true, version = VERSION)) }
        get("/download/apk") { call.respondRedirect(config.apkUrl) }
        get("/api/docs") {
            call.respondText(
                """{"service":"easydev-companion","version":"$VERSION","endpoints":{
                "GET /health":"{ok,version}","POST /auth/register":"{email,password,name?} -> tokens",
                "POST /auth/login":"{email,password} -> tokens","POST /auth/refresh":"{refreshToken} -> rotated tokens",
                "POST /auth/logout":"{refreshToken} revoke","GET /me":"current user (Bearer access token)",
                "GET /servers":"list my servers","POST /servers":"{name,url,token?} token stored AES-GCM encrypted, never returned",
                "GET|PUT|DELETE /servers/{id}":"read/update (token null=keep, ''=clear)/delete",
                "ANY /proxy/{serverId}/...":"forward to that easydev server with its stored token"}}""",
                ContentType.Application.Json,
            )
        }

        post("/auth/register") {
            val req = call.receive<RegisterRequest>()
            val email = req.email.trim().lowercase()
            validateEmailPassword(email, req.password)?.let {
                return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse(it))
            }
            if ((req.name?.length ?: 0) > 100)
                return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("name too long"))
            val user = db.createUser(email, req.name?.trim()?.takeIf { it.isNotEmpty() }, hashPassword(req.password))
                ?: return@post call.respond(HttpStatusCode.Conflict, ErrorResponse("email already registered"))
            // Out-of-the-box: seed the hosted Easy Dev server for new users.
            config.defaultEasydevUrl?.let { url ->
                runCatching { db.createServer(user.id, "Easy Dev (hosted)", url, config.defaultEasydevToken?.let { encryptToken(it, config.encryptionKey) }) }
            }
            call.respond(HttpStatusCode.Created, issueTokens(db, config, user))
        }
        post("/auth/login") {
            val req = call.receive<LoginRequest>()
            val user = db.userByEmail(req.email.trim().lowercase())
            if (user == null || !verifyPassword(req.password, user.passwordHash))
                return@post call.respond(HttpStatusCode.Unauthorized, ErrorResponse("invalid email or password"))
            call.respond(issueTokens(db, config, user))
        }
        post("/auth/refresh") {
            val req = call.receive<RefreshRequest>()
            val userId = db.refreshTokenUser(hashToken(req.refreshToken))
                ?: return@post call.respond(HttpStatusCode.Unauthorized, ErrorResponse("refresh token invalid, expired or revoked"))
            val user = db.userById(userId)
                ?: return@post call.respond(HttpStatusCode.Unauthorized, ErrorResponse("user not found"))
            db.revokeRefreshToken(hashToken(req.refreshToken)) // rotate
            call.respond(issueTokens(db, config, user))
        }
        post("/auth/logout") {
            val req = runCatching { call.receive<LogoutRequest>() }.getOrNull()
            req?.refreshToken?.takeIf { it.isNotBlank() }?.let { db.revokeRefreshToken(hashToken(it)) }
            call.respond(OkResponse(ok = true))
        }

        authenticate("auth-jwt") {
            get("/me") {
                val user = call.userId()?.let { db.userById(it) }
                    ?: return@get call.respond(HttpStatusCode.Unauthorized, ErrorResponse("unauthorized"))
                call.respond(user.toDto())
            }
            get("/servers") {
                val uid = call.userId() ?: return@get call.respond(HttpStatusCode.Unauthorized, ErrorResponse("unauthorized"))
                call.respond(ServerListResponse(db.listServers(uid).map { it.toDto() }))
            }
            post("/servers") {
                val uid = call.userId() ?: return@post call.respond(HttpStatusCode.Unauthorized, ErrorResponse("unauthorized"))
                val req = call.receive<ServerRequest>()
                val url = validateServerUrl(req.url)
                if (req.name.isBlank() || req.name.length > 80)
                    return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("name must be 1-80 characters"))
                if (url == null)
                    return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("url must be http(s)://host[:port] without credentials"))
                val token = req.token?.takeIf { it.isNotBlank() }
                val row = db.createServer(uid, req.name.trim(), url, token?.let { encryptToken(it, config.encryptionKey) })
                call.respond(HttpStatusCode.Created, row.toDto())
            }
            get("/servers/{id}") {
                val uid = call.userId() ?: return@get call.respond(HttpStatusCode.Unauthorized, ErrorResponse("unauthorized"))
                val id = call.parameters["id"]?.toLongOrNull()
                    ?: return@get call.respond(HttpStatusCode.BadRequest, ErrorResponse("invalid server id"))
                val row = db.serverById(uid, id)
                    ?: return@get call.respond(HttpStatusCode.NotFound, ErrorResponse("server not found"))
                call.respond(row.toDto())
            }
            put("/servers/{id}") {
                val uid = call.userId() ?: return@put call.respond(HttpStatusCode.Unauthorized, ErrorResponse("unauthorized"))
                val id = call.parameters["id"]?.toLongOrNull()
                    ?: return@put call.respond(HttpStatusCode.BadRequest, ErrorResponse("invalid server id"))
                val req = call.receive<ServerRequest>()
                val url = validateServerUrl(req.url)
                if (req.name.isBlank() || req.name.length > 80)
                    return@put call.respond(HttpStatusCode.BadRequest, ErrorResponse("name must be 1-80 characters"))
                if (url == null)
                    return@put call.respond(HttpStatusCode.BadRequest, ErrorResponse("url must be http(s)://host[:port] without credentials"))
                // token: null = keep stored, "" = clear, value = replace (re-encrypted)
                val row = when {
                    req.token == null -> db.updateServer(uid, id, req.name.trim(), url, null, keepToken = true)
                    req.token.isBlank() -> db.updateServer(uid, id, req.name.trim(), url, null, keepToken = false)
                    else -> db.updateServer(uid, id, req.name.trim(), url, encryptToken(req.token, config.encryptionKey), keepToken = false)
                } ?: return@put call.respond(HttpStatusCode.NotFound, ErrorResponse("server not found"))
                call.respond(row.toDto())
            }
            delete("/servers/{id}") {
                val uid = call.userId() ?: return@delete call.respond(HttpStatusCode.Unauthorized, ErrorResponse("unauthorized"))
                val id = call.parameters["id"]?.toLongOrNull()
                    ?: return@delete call.respond(HttpStatusCode.BadRequest, ErrorResponse("invalid server id"))
                if (!db.deleteServer(uid, id))
                    return@delete call.respond(HttpStatusCode.NotFound, ErrorResponse("server not found"))
                call.respond(OkResponse(ok = true))
            }

            // Proxy: ANY /proxy/{serverId}/rest... -> {server.url}/rest...
            // with Authorization: Bearer <stored easydev token>. Response is
            // streamed (SSE /event and /terminal/exec keep flowing).
            route("/proxy/{serverId}/{path...}") {
                handle {
                    val uid = call.userId()
                        ?: return@handle call.respond(HttpStatusCode.Unauthorized, ErrorResponse("unauthorized"))
                    val serverId = call.parameters["serverId"]?.toLongOrNull()
                        ?: return@handle call.respond(HttpStatusCode.BadRequest, ErrorResponse("invalid server id"))
                    val server = db.serverById(uid, serverId)
                        ?: return@handle call.respond(HttpStatusCode.NotFound, ErrorResponse("server not found"))
                    val rest = call.parameters.getAll("path")?.joinToString("/") ?: ""
                    val query = call.request.queryString()
                    val target = server.url + "/" + rest + if (query.isNotEmpty()) "?$query" else ""
                    val method = call.request.httpMethod
                    val body: ByteArray? =
                        if (method == HttpMethod.Get || method == HttpMethod.Head) null
                        else runCatching { call.receive<ByteArray>() }.getOrNull()
                    val storedToken = server.tokenEncrypted?.let {
                        runCatching { decryptToken(it, config.encryptionKey) }.getOrNull()
                    }
                    val done = CompletableDeferred<Unit>()
                    try {
                        client.prepareRequest(target) {
                            this.method = method
                            call.request.header(HttpHeaders.ContentType)?.let { header(HttpHeaders.ContentType, it) }
                            call.request.header(HttpHeaders.Accept)?.let { header(HttpHeaders.Accept, it) }
                            if (!storedToken.isNullOrBlank()) header(HttpHeaders.Authorization, "Bearer $storedToken")
                            if (body != null && body.isNotEmpty()) setBody(body)
                        }.execute { resp ->
                            val skip = setOf("content-length", "transfer-encoding", "connection", "content-type")
                            resp.headers.forEach { name, values ->
                                if (name.lowercase() !in skip) values.forEach { call.response.header(name, it) }
                            }
                            val upstreamType = resp.headers[HttpHeaders.ContentType]
                                ?.let { runCatching { ContentType.parse(it) }.getOrNull() }
                            call.respond(object : OutgoingContent.WriteChannelContent() {
                                override val contentType: ContentType? = upstreamType
                                override val status: HttpStatusCode = resp.status
                                override suspend fun writeTo(channel: ByteWriteChannel) {
                                    try {
                                        resp.bodyAsChannel().copyTo(channel)
                                        runCatching { channel.flush() }
                                    } finally {
                                        done.complete(Unit)
                                    }
                                }
                            })
                            // Keep the upstream response open until the engine
                            // has finished writing it to the client.
                            withTimeoutOrNull(15 * 60_000) { done.await() }
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        if (!call.response.isCommitted)
                            call.respond(
                                HttpStatusCode.BadGateway,
                                ErrorResponse("proxy: cannot reach easydev server at ${server.url} (${e.message ?: e.javaClass.simpleName}). Is `easydev serve --hostname 0.0.0.0 --port 4096` running there?"),
                            )
                    }
                }
            }
        }
    }
}
