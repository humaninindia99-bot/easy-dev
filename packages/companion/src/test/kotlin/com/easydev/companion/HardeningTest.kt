package com.easydev.companion

import com.sun.net.httpserver.HttpServer
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HardeningTest {
    private fun testConfig(block: AppConfig.() -> AppConfig = { this }): AppConfig {
        val dir = Files.createTempDirectory("companion-hardening-test").toFile()
        return AppConfig(
            port = 0, jwtSecret = "test-jwt-secret", encryptionKey = "test-encryption-key",
            dbPath = File(dir, "test.db").absolutePath,
        ).block()
    }

    private fun extract(json: String, field: String): String =
        Regex(""""$field"\s*:\s*"([^"]+)"""").find(json)?.groupValues?.get(1)
            ?: error("field $field not in $json")

    private fun fakeUpstream(handler: (com.sun.net.httpserver.HttpExchange) -> Unit): HttpServer {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange -> handler(exchange) }
        server.start()
        return server
    }

    private fun respondJson(exchange: com.sun.net.httpserver.HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray()
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    @Test fun structuredErrorsAndRequestId() = testApplication {
        application { module(testConfig()) }

        val notFound = client.get("/nope") { header("X-Request-Id", "req-abc-123") }
        assertEquals(HttpStatusCode.NotFound, notFound.status)
        assertEquals("req-abc-123", notFound.headers["X-Request-Id"])
        val body = notFound.bodyAsText()
        assertTrue(body.contains(""""error":"not found: /nope""""), body)
        assertTrue(body.contains(""""code":"not_found""""), body)
        assertTrue(body.contains(""""message":"not found: /nope""""), body)
        assertTrue(body.contains(""""requestId":"req-abc-123""""), body)

        val bad = client.post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"nope","password":"short"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, bad.status)
        assertTrue(bad.bodyAsText().contains(""""code":"validation_error""""))
        assertTrue(bad.headers["X-Request-Id"] != null)

        val unauthorized = client.get("/me")
        assertEquals(HttpStatusCode.Unauthorized, unauthorized.status)
        assertTrue(unauthorized.bodyAsText().contains(""""code":"unauthorized""""))
    }

    @Test fun deepHealthUpstreamUpAndDown() {
        val upstream = fakeUpstream { exchange ->
            respondJson(exchange, 200, """{"ok":true,"healthy":true,"version":"9.9.9"}""")
        }
        try {
            testApplication {
                application {
                    module(testConfig { copy(defaultEasydevUrl = "http://127.0.0.1:${upstream.address.port}") })
                }
                val health = client.get("/health")
                assertEquals(HttpStatusCode.OK, health.status)
                val body = health.bodyAsText()
                assertTrue(body.contains(""""ok":true"""), body)
                assertTrue(body.contains(""""status":"ok""""), body)
                assertTrue(body.contains(""""version":"$VERSION""""), body)
                assertTrue(body.contains("uptimeSeconds"), body)
                assertTrue(body.contains(""""db":{"ok":true"""), body)
                assertTrue(body.contains(""""upstream":{"configured":true,"ok":true"""), body)
                assertTrue(body.contains(""""version":"9.9.9""""), body)
                assertEquals(HttpStatusCode.OK, client.get("/health/ready").status)
            }
        } finally {
            upstream.stop(0)
        }

        val closedPort = ServerSocket(0).use { it.localPort }
        testApplication {
            application {
                module(testConfig {
                    copy(
                        defaultEasydevUrl = "http://127.0.0.1:$closedPort",
                        healthCacheMs = 0, healthUpstreamTimeoutMs = 500, upstreamRetryAttempts = 1,
                    )
                })
            }
            val health = client.get("/health")
            assertEquals(HttpStatusCode.OK, health.status) // companion itself is up
            val body = health.bodyAsText()
            assertTrue(body.contains(""""ok":false"""), body)
            assertTrue(body.contains(""""status":"degraded""""), body)
            assertTrue(body.contains(""""db":{"ok":true"""), body)
            assertEquals(HttpStatusCode.ServiceUnavailable, client.get("/health?deep=1").status)
            assertEquals(HttpStatusCode.ServiceUnavailable, client.get("/health/ready").status)
        }
    }

    @Test fun metricsRequiresTokenWhenLocalhostDisabled() = testApplication {
        application { module(testConfig { copy(metricsAllowLocalhost = false, metricsToken = "sekret") }) }
        client.get("/health")
        assertEquals(HttpStatusCode.Unauthorized, client.get("/metrics").status)
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get("/metrics") { header("X-Metrics-Token", "wrong") }.status,
        )
        val ok = client.get("/metrics") { header("X-Metrics-Token", "sekret") }
        assertEquals(HttpStatusCode.OK, ok.status)
        val body = ok.bodyAsText()
        assertTrue(body.contains("requestsTotal"), body)
        assertTrue(body.contains("requestsByRoute"), body)
        assertTrue(body.contains("latency"), body)
        assertTrue(body.contains("dbPool"), body)

        val prom = client.get("/metrics?format=prometheus") { header("X-Metrics-Token", "sekret") }
        assertEquals(HttpStatusCode.OK, prom.status)
        assertTrue(prom.bodyAsText().contains("easydev_companion_requests_total"))
    }

    @Test fun metricsAllowedFromLocalhostByDefault() = testApplication {
        application { module(testConfig()) }
        val resp = client.get("/metrics")
        assertEquals(HttpStatusCode.OK, resp.status)
        assertTrue(resp.bodyAsText().contains(""""version":"$VERSION""""))
    }

    @Test fun auditReuseDetectionSessionsAndLogoutAll() = testApplication {
        application { module(testConfig()) }

        val register = client.post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"audit@test.co","password":"password123"}""")
        }
        assertEquals(HttpStatusCode.Created, register.status)
        val registerBody = register.bodyAsText()
        val access = extract(registerBody, "accessToken")
        val refresh1 = extract(registerBody, "refreshToken")

        // Failed then successful login -> second session family.
        assertEquals(HttpStatusCode.Unauthorized, client.post("/auth/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"audit@test.co","password":"wrong-password"}""")
        }.status)
        val login = client.post("/auth/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"audit@test.co","password":"password123"}""")
        }
        val loginRefresh = extract(login.bodyAsText(), "refreshToken")

        // Create + delete a server (audited).
        val created = client.post("/servers") {
            header(HttpHeaders.Authorization, "Bearer $access")
            contentType(ContentType.Application.Json)
            setBody("""{"name":"mine","url":"http://127.0.0.1:4096"}""")
        }
        val serverId = Regex(""""id"\s*:\s*(\d+)""").find(created.bodyAsText())!!.groupValues[1]
        assertEquals(HttpStatusCode.OK, client.delete("/servers/$serverId") {
            header(HttpHeaders.Authorization, "Bearer $access")
        }.status)

        // Rotate, then reuse the old token -> reuse detection revokes the family.
        val refreshed = client.post("/auth/refresh") {
            contentType(ContentType.Application.Json)
            setBody("""{"refreshToken":"$refresh1"}""")
        }
        assertEquals(HttpStatusCode.OK, refreshed.status)
        val refresh2 = extract(refreshed.bodyAsText(), "refreshToken")
        val reuse = client.post("/auth/refresh") {
            contentType(ContentType.Application.Json)
            setBody("""{"refreshToken":"$refresh1"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, reuse.status)
        assertTrue(reuse.bodyAsText().contains(""""code":"refresh_token_reuse_detected""""))
        // Successor is revoked with the family.
        assertEquals(HttpStatusCode.Unauthorized, client.post("/auth/refresh") {
            contentType(ContentType.Application.Json)
            setBody("""{"refreshToken":"$refresh2"}""")
        }.status)

        // Audit log shows the whole story, newest first.
        val audit = client.get("/me/audit") { header(HttpHeaders.Authorization, "Bearer $access") }
        assertEquals(HttpStatusCode.OK, audit.status)
        val auditBody = audit.bodyAsText()
        for (event in listOf(
            "register", "login_failed", "login", "server_created", "server_deleted",
            "refresh", "refresh_reuse_detected",
        )) assertTrue(auditBody.contains(""""event":"$event""""), "missing $event in $auditBody")
        assertEquals(HttpStatusCode.Unauthorized, client.get("/me/audit").status)

        // Only the login session remains; revoke it via the sessions API.
        val sessions = client.get("/me/sessions") { header(HttpHeaders.Authorization, "Bearer $access") }
        val sessionIds = Regex(""""id"\s*:\s*"([^"]+)"""").findAll(sessions.bodyAsText()).map { it.groupValues[1] }.toList()
        assertEquals(1, sessionIds.size, sessions.bodyAsText())
        assertEquals(HttpStatusCode.OK, client.delete("/me/sessions/${sessionIds[0]}") {
            header(HttpHeaders.Authorization, "Bearer $access")
        }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/auth/refresh") {
            contentType(ContentType.Application.Json)
            setBody("""{"refreshToken":"$loginRefresh"}""")
        }.status)

        // Logout-all revokes every session.
        val login2 = client.post("/auth/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"audit@test.co","password":"password123"}""")
        }
        val login2Body = login2.bodyAsText()
        val access2 = extract(login2Body, "accessToken")
        val refresh3 = extract(login2Body, "refreshToken")
        assertEquals(HttpStatusCode.OK, client.post("/auth/logout-all") {
            header(HttpHeaders.Authorization, "Bearer $access2")
        }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/auth/refresh") {
            contentType(ContentType.Application.Json)
            setBody("""{"refreshToken":"$refresh3"}""")
        }.status)
    }

    @Test fun rateLimitAuthPerIpAndPerUser() {
        testApplication {
            application { module(testConfig { copy(authRateLimitPerMinute = 3) }) }
            repeat(3) {
                assertEquals(HttpStatusCode.Unauthorized, client.post("/auth/login") {
                    contentType(ContentType.Application.Json)
                    setBody("""{"email":"nobody@test.co","password":"password123"}""")
                }.status)
            }
            val limited = client.post("/auth/login") {
                contentType(ContentType.Application.Json)
                setBody("""{"email":"nobody@test.co","password":"password123"}""")
            }
            assertEquals(HttpStatusCode.TooManyRequests, limited.status)
            assertTrue(limited.bodyAsText().contains(""""code":"rate_limited""""))
            assertTrue(limited.headers[HttpHeaders.RetryAfter] != null)
        }
        testApplication {
            application { module(testConfig { copy(userRateLimitPerMinute = 3, generalRateLimitPerMinute = 10_000) }) }
            val register = client.post("/auth/register") {
                contentType(ContentType.Application.Json)
                setBody("""{"email":"limited@test.co","password":"password123"}""")
            }
            val access = extract(register.bodyAsText(), "accessToken")
            repeat(3) {
                assertEquals(HttpStatusCode.OK, client.get("/me") {
                    header(HttpHeaders.Authorization, "Bearer $access")
                }.status)
            }
            assertEquals(HttpStatusCode.TooManyRequests, client.get("/me") {
                header(HttpHeaders.Authorization, "Bearer $access")
            }.status)
            // Unauthenticated traffic is not charged to the user bucket.
            assertEquals(HttpStatusCode.OK, client.get("/health").status)
        }
    }

    @Test fun bodyTooLargeAndRequestTimeout() {
        testApplication {
            application { module(testConfig { copy(maxBodyBytes = 64) }) }
            val resp = client.post("/auth/login") {
                contentType(ContentType.Application.Json)
                setBody("""{"email":"someone-with-a-long-address@test.co","password":"password123456789"}""")
            }
            assertEquals(HttpStatusCode.PayloadTooLarge, resp.status)
            assertTrue(resp.bodyAsText().contains(""""code":"payload_too_large""""))
        }

        val slow = fakeUpstream { exchange ->
            Thread.sleep(2_000)
            runCatching { respondJson(exchange, 200, """{"ok":true}""") }
        }
        try {
            testApplication {
                application {
                    module(testConfig {
                        copy(
                            defaultEasydevUrl = "http://127.0.0.1:${slow.address.port}",
                            requestTimeoutMs = 300, healthUpstreamTimeoutMs = 5_000,
                            healthCacheMs = 0, upstreamRetryAttempts = 1,
                        )
                    })
                }
                val resp = client.get("/health")
                assertEquals(HttpStatusCode.GatewayTimeout, resp.status)
                assertTrue(resp.bodyAsText().contains(""""code":"request_timeout""""))
            }
        } finally {
            slow.stop(0)
        }
    }

    @Test fun proxyRetriesIdempotentGetButNotPost() {
        val getHits = AtomicInteger(0)
        val postHits = AtomicInteger(0)
        val upstream = fakeUpstream { exchange ->
            when (exchange.requestURI.path) {
                "/flaky" -> {
                    val n = getHits.incrementAndGet()
                    if (n < 3) respondJson(exchange, 503, """{"error":"busy"}""")
                    else respondJson(exchange, 200, """{"ok":true,"attempt":$n}""")
                }
                "/submit" -> {
                    postHits.incrementAndGet()
                    exchange.requestBody.readBytes()
                    respondJson(exchange, 503, """{"error":"busy"}""")
                }
                else -> respondJson(exchange, 404, """{"error":"nope"}""")
            }
        }
        try {
            testApplication {
                application {
                    module(testConfig { copy(upstreamRetryAttempts = 3, upstreamRetryBaseDelayMs = 10) })
                }
                val register = client.post("/auth/register") {
                    contentType(ContentType.Application.Json)
                    setBody("""{"email":"proxy@test.co","password":"password123"}""")
                }
                val access = extract(register.bodyAsText(), "accessToken")
                val created = client.post("/servers") {
                    header(HttpHeaders.Authorization, "Bearer $access")
                    contentType(ContentType.Application.Json)
                    setBody("""{"name":"up","url":"http://127.0.0.1:${upstream.address.port}"}""")
                }
                val serverId = Regex(""""id"\s*:\s*(\d+)""").find(created.bodyAsText())!!.groupValues[1]

                val flaky = client.get("/proxy/$serverId/flaky") {
                    header(HttpHeaders.Authorization, "Bearer $access")
                }
                assertEquals(HttpStatusCode.OK, flaky.status)
                assertTrue(flaky.bodyAsText().contains(""""attempt":3"""))
                assertEquals(3, getHits.get())

                val submit = client.post("/proxy/$serverId/submit") {
                    header(HttpHeaders.Authorization, "Bearer $access")
                    contentType(ContentType.Application.Json)
                    setBody("""{"x":1}""")
                }
                assertEquals(HttpStatusCode.ServiceUnavailable, submit.status)
                assertEquals(1, postHits.get(), "non-idempotent POST must not be retried")

                val metrics = client.get("/metrics").bodyAsText()
                assertTrue(metrics.contains(""""proxyRetriesTotal":2"""), metrics)
            }
        } finally {
            upstream.stop(0)
        }
    }

    @Test fun proxyUpstreamDownIsStructured502() {
        val closedPort = ServerSocket(0).use { it.localPort }
        testApplication {
            application {
                module(testConfig { copy(upstreamRetryAttempts = 2, upstreamRetryBaseDelayMs = 10) })
            }
            val register = client.post("/auth/register") {
                contentType(ContentType.Application.Json)
                setBody("""{"email":"down@test.co","password":"password123"}""")
            }
            val access = extract(register.bodyAsText(), "accessToken")
            val created = client.post("/servers") {
                header(HttpHeaders.Authorization, "Bearer $access")
                contentType(ContentType.Application.Json)
                setBody("""{"name":"down","url":"http://127.0.0.1:$closedPort"}""")
            }
            val serverId = Regex(""""id"\s*:\s*(\d+)""").find(created.bodyAsText())!!.groupValues[1]
            val resp = client.get("/proxy/$serverId/health") {
                header(HttpHeaders.Authorization, "Bearer $access")
            }
            assertEquals(HttpStatusCode.BadGateway, resp.status)
            val body = resp.bodyAsText()
            assertTrue(body.contains(""""code":"upstream_unavailable""""), body)
            assertTrue(body.contains("easydev serve"), body)
        }
    }

    @Test fun proxySseStreamsWithHeartbeat() {
        val upstream = fakeUpstream { exchange ->
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.responseHeaders.add("Cache-Control", "no-cache")
            exchange.sendResponseHeaders(200, 0) // chunked
            val out = exchange.responseBody
            out.write("data: first\n\n".toByteArray()); out.flush()
            Thread.sleep(900)
            out.write("data: second\n\n".toByteArray()); out.flush()
            out.close()
        }
        try {
            testApplication {
                application { module(testConfig { copy(sseHeartbeatMs = 200) }) }
                val register = client.post("/auth/register") {
                    contentType(ContentType.Application.Json)
                    setBody("""{"email":"sse@test.co","password":"password123"}""")
                }
                val access = extract(register.bodyAsText(), "accessToken")
                val created = client.post("/servers") {
                    header(HttpHeaders.Authorization, "Bearer $access")
                    contentType(ContentType.Application.Json)
                    setBody("""{"name":"up","url":"http://127.0.0.1:${upstream.address.port}"}""")
                }
                val serverId = Regex(""""id"\s*:\s*(\d+)""").find(created.bodyAsText())!!.groupValues[1]
                val resp = client.get("/proxy/$serverId/event") {
                    header(HttpHeaders.Authorization, "Bearer $access")
                    header(HttpHeaders.Accept, "text/event-stream")
                }
                assertEquals(HttpStatusCode.OK, resp.status)
                assertEquals("no", resp.headers["X-Accel-Buffering"])
                val body = resp.bodyAsText()
                assertTrue(body.contains("data: first"), body)
                assertTrue(body.contains("data: second"), body)
                assertTrue(body.contains(": heartbeat"), "idle SSE stream must get heartbeats: $body")
                assertTrue(body.indexOf("data: first") < body.indexOf(": heartbeat"), body)
                assertTrue(body.indexOf(": heartbeat") < body.indexOf("data: second"), body)
            }
        } finally {
            upstream.stop(0)
        }
    }

    @Test fun loadConfigFromEnv() {
        val dir = Files.createTempDirectory("companion-config-test").toFile()
        val config = loadConfig(
            mapOf(
                "DB_URL" to "jdbc:sqlite:${File(dir, "c.db").absolutePath}",
                "PORT" to "9999",
                "METRICS_TOKEN" to "tok",
                "DB_POOL_SIZE" to "4",
                "AUTH_RATE_LIMIT_PER_MINUTE" to "5",
                "REFRESH_REUSE_LEEWAY_MS" to "30000",
                "DEFAULT_EASYDEV_URL" to "http://127.0.0.1:4096/",
                "TRUST_PROXY" to "true",
            )
        )
        assertEquals(9999, config.port)
        assertEquals("tok", config.metricsToken)
        assertEquals(4, config.dbPoolSize)
        assertEquals(5, config.authRateLimitPerMinute)
        assertEquals(30_000, config.refreshReuseLeewayMs)
        assertEquals("http://127.0.0.1:4096", config.defaultEasydevUrl)
        assertTrue(config.trustProxy)
        assertTrue(config.jwtSecret.isNotBlank())
        // Secrets persist across loads (same db dir).
        val again = loadConfig(mapOf("DB_URL" to "jdbc:sqlite:${File(dir, "c.db").absolutePath}"))
        assertEquals(config.jwtSecret, again.jwtSecret)
        assertEquals(config.encryptionKey, again.encryptionKey)
    }

    @Test fun rateLimiterUnit() {
        var now = 1_000_000L
        val limiter = RateLimiter(maxKeys = 3) { now }
        assertTrue(limiter.tryAcquire("a", 2).allowed)
        assertTrue(limiter.tryAcquire("a", 2).allowed)
        val rejected = limiter.tryAcquire("a", 2)
        assertTrue(!rejected.allowed)
        assertTrue(rejected.retryAfterMs in 1..60_000)
        now += 61_000
        assertTrue(limiter.tryAcquire("a", 2).allowed, "window must slide")
        // Key map stays bounded under key spraying.
        repeat(100) { limiter.tryAcquire("spray-$it", 1) }
        now += 61_000
        limiter.tryAcquire("trigger-sweep", 1)
        assertTrue(limiter.trackedKeys() <= 4, "trackedKeys=${limiter.trackedKeys()}")
    }
}
