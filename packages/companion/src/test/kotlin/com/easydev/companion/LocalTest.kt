package com.easydev.companion

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.headersOf
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalTest {
    @Test fun parseTagsAndResolveAliases() {
        val models = parseOllamaTags(
            """{"models":[{"name":"qwen2.5-coder:7b"},{"name":"qwen2.5:3b"},{"name":"moondream:latest"}]}"""
        )
        assertEquals(listOf("qwen2.5-coder:7b", "qwen2.5:3b", "moondream:latest"), models)
        val a = resolveLocalAliases(models)
        assertEquals("qwen2.5:3b", a.general)
        assertEquals("qwen2.5-coder:7b", a.code)
        assertEquals("moondream:latest", a.vision)
        assertEquals(LocalAliases(null, null, null), resolveLocalAliases(emptyList()))
        assertTrue(parseOllamaTags("not json").isEmpty())
        assertTrue(demoOffline(mapOf("DEMO_OFFLINE" to "true")))
        assertFalse(demoOffline(emptyMap()))
        assertEquals("http://127.0.0.1:11434", ollamaBaseUrl(emptyMap()))
        assertEquals("http://ollama:11434", ollamaBaseUrl(mapOf("OLLAMA_BASE_URL" to "http://ollama:11434/v1")))
    }

    @Test fun fastLocalTuningAndTrim() {
        val fast = localTuning(emptyMap(), "qwen2.5:3b", null, false)
        assertEquals(2048, fast.numCtx); assertEquals(512, fast.maxTokens); assertEquals("24h", fast.keepAlive)
        val code = localTuning(emptyMap(), "qwen2.5-coder:7b", 99999, true)
        assertEquals(4096, code.numCtx); assertEquals(1024, code.maxTokens) // tools
        assertEquals("coarena", ALIAS_PROVIDER_ORDER["fast"]!!.first())
        assertEquals("gpt-6-luna", providerCatalog(emptyMap()).first { it.id == "coarena" }.models["fast"])
        val msgs = kotlinx.serialization.json.Json.parseToJsonElement(
            (listOf("{\"role\":\"system\",\"content\":\"s\"}") +
                (1..10).map { "{\"role\":\"user\",\"content\":\"$it\"}" })
                .joinToString(",", "[", "]")
        ) as kotlinx.serialization.json.JsonArray
        assertEquals(7, trimLocalMessages(msgs, false).size)
    }

    @Test fun localQueueOneConcurrentBounded() = runBlocking {
        val q = LocalQueue(maxWaiting = 1)
        assertTrue(q.acquire(100))
        val waiter = async { q.acquire(5_000) }
        delay(100)
        // Queue full (1 waiting) -> immediate refusal, not unbounded wait.
        assertFalse(q.acquire(100))
        q.release()
        assertTrue(waiter.await())
        q.release()
        assertTrue(q.acquire(100)); q.release()
    }

    private fun config(
        env: Map<String, String>, engine: MockEngine, quotaTokens: Long = 200_000,
        adminPasswordHash: String? = null,
    ): AppConfig {
        val dir = Files.createTempDirectory("companion-local-test").toFile()
        return AppConfig(
            port = 0, jwtSecret = "test-jwt-secret", encryptionKey = "test-encryption-key",
            dbPath = File(dir, "test.db").absolutePath, env = env,
            zenQuotaRequestsPerMinute = 100, zenQuotaTokensPerDay = quotaTokens, testHttpEngine = engine,
            adminUsername = "admin", adminPasswordHash = adminPasswordHash,
        )
    }

    /** Cloud host 503s, Ollama host serves /api/tags + chat. */
    private fun engine(): MockEngine = MockEngine { request ->
        val path = request.url.encodedPath
        when {
            path.endsWith("/api/tags") -> respond(
                """{"models":[{"name":"qwen2.5-coder:7b"},{"name":"qwen2.5:3b"},{"name":"moondream:latest"}]}""",
                HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
            )
            request.url.host == "ollama.stub" && path.endsWith("/api/chat") -> respond(
                """{"model":"local","message":{"role":"assistant","content":"local hello"},"done":true,"prompt_eval_count":3,"eval_count":2}""",
                HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
            )
            request.url.host == "ollama.stub" && path.endsWith("/chat/completions") -> respond(
                """{"id":"x","model":"local","choices":[{"message":{"role":"assistant","content":"local hello"},"finish_reason":"stop"}],"usage":{"prompt_tokens":3,"completion_tokens":2}}""",
                HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
            )
            path.endsWith("/chat/completions") -> respond(
                """{"error":{"message":"maintenance"}}""",
                HttpStatusCode.ServiceUnavailable, headersOf(HttpHeaders.ContentType, "application/json"),
            )
            else -> respond("""{"error":"not found"}""", HttpStatusCode.NotFound)
        }
    }

    @Test fun localAliasesModelsAndCloudFallbackToLocal() = testApplication {
        application {
            module(config(mapOf(
                "PACKET_API_KEY" to "pk", "PACKET_BASE_URL" to "http://packet.stub/v1",
                "OLLAMA_BASE_URL" to "http://ollama.stub",
            ), engine()))
        }
        val register = client.post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"local@test.co","password":"password123"}""")
        }
        val access = Regex(""""accessToken"\s*:\s*"([^"]+)"""")
            .find(register.bodyAsText())!!.groupValues[1]

        val models = client.get("/v1/models") { header(HttpHeaders.Authorization, "Bearer $access") }
        val modelsBody = models.bodyAsText()
        assertTrue(modelsBody.contains("easydev-local"), modelsBody)
        assertTrue(modelsBody.contains("easydev-local-code"))
        assertTrue(modelsBody.contains("easydev-local-vision"))
        assertTrue(modelsBody.contains("local/qwen2.5-coder:7b"))
        assertTrue(modelsBody.contains(""""Local""""))

        // Direct local alias.
        val local = client.post("/v1/chat/completions") {
            header(HttpHeaders.Authorization, "Bearer $access")
            contentType(ContentType.Application.Json)
            setBody("""{"model":"easydev-local","messages":[{"role":"user","content":"hi"}]}""")
        }
        assertEquals(HttpStatusCode.OK, local.status)
        assertEquals("local/qwen2.5:3b", local.headers["X-EasyDev-Model"])
        assertEquals("0", local.headers["X-EasyDev-Hops"])
        assertTrue(local.bodyAsText().contains("local hello"))

        // auto: cloud (packet) 503 -> hops to local, header shows it.
        val auto = client.post("/v1/chat/completions") {
            header(HttpHeaders.Authorization, "Bearer $access")
            contentType(ContentType.Application.Json)
            setBody("""{"model":"auto","messages":[{"role":"user","content":"hi"}]}""")
        }
        assertEquals(HttpStatusCode.OK, auto.status)
        assertEquals("ollama", auto.headers["X-EasyDev-Provider"])
        assertTrue((auto.headers["X-EasyDev-Hops"]?.toInt() ?: 0) >= 1)
        assertTrue(auto.bodyAsText().contains(""""local":true"""))
    }

    @Test fun demoOfflineForcesLocalOnly() = testApplication {
        application {
            module(config(mapOf(
                "PACKET_API_KEY" to "pk", "PACKET_BASE_URL" to "http://packet.stub/v1",
                "OLLAMA_BASE_URL" to "http://ollama.stub", "DEMO_OFFLINE" to "true",
            ), engine()))
        }
        val register = client.post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"offline@test.co","password":"password123"}""")
        }
        val access = Regex(""""accessToken"\s*:\s*"([^"]+)"""")
            .find(register.bodyAsText())!!.groupValues[1]
        val chat = client.post("/v1/chat/completions") {
            header(HttpHeaders.Authorization, "Bearer $access")
            contentType(ContentType.Application.Json)
            setBody("""{"model":"easydev-free-fast","messages":[{"role":"user","content":"hi"}]}""")
        }
        assertEquals(HttpStatusCode.OK, chat.status)
        assertEquals("0", chat.headers["X-EasyDev-Hops"]) // cloud never tried
        assertEquals("ollama", chat.headers["X-EasyDev-Provider"])
    }

    @Test fun adminLoginPremiumBypassesQuota() = testApplication {
        // Quota limits stay (200k/day default); premium accounts are exempt.
        assertEquals(200_000L, AppConfig(port = 0, jwtSecret = "s", encryptionKey = "k", dbPath = "x.db").zenQuotaTokensPerDay)
        application {
            module(config(mapOf(
                "PACKET_API_KEY" to "pk", "PACKET_BASE_URL" to "http://packet.stub/v1",
                "OLLAMA_BASE_URL" to "http://ollama.stub",
            ), engine(), quotaTokens = 0, adminPasswordHash = hashPassword("test-admin-pass")))
        }
        val register = client.post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"premium@test.co","password":"password123"}""")
        }
        val regBody = register.bodyAsText()
        val access = Regex(""""accessToken"\s*:\s*"([^"]+)"""").find(regBody)!!.groupValues[1]
        val userId = Regex(""""id"\s*:\s*(\d+)""").find(regBody)!!.groupValues[1]

        suspend fun chat(model: String) = client.post("/v1/chat/completions") {
            header(HttpHeaders.Authorization, "Bearer $access")
            contentType(ContentType.Application.Json)
            setBody("""{"model":"$model","messages":[{"role":"user","content":"hi"}]}""")
        }
        // Zero quota: even local chat is blocked for a regular account.
        val blocked = chat("easydev-local")
        assertEquals(HttpStatusCode.TooManyRequests, blocked.status)
        assertTrue(blocked.bodyAsText().contains("quota_tokens"))

        // Admin endpoints reject anonymous + wrong password.
        assertEquals(HttpStatusCode.Unauthorized, client.get("/admin/users").status)
        val wrong = client.post("/admin/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"username":"admin","password":"wrong-pass"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, wrong.status)

        // Admin login (username + password) -> token -> make the user premium.
        val login = client.post("/admin/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"username":"admin","password":"test-admin-pass"}""")
        }
        assertEquals(HttpStatusCode.OK, login.status)
        val adminToken = Regex(""""adminToken"\s*:\s*"([^"]+)"""")
            .find(login.bodyAsText())!!.groupValues[1]
        val users = client.get("/admin/users") { header(HttpHeaders.Authorization, "Bearer $adminToken") }
        assertEquals(HttpStatusCode.OK, users.status)
        assertTrue(users.bodyAsText().contains("premium@test.co"))
        assertTrue(users.bodyAsText().contains(""""premium":false"""))
        val toggle = client.post("/admin/users/$userId/premium") {
            header(HttpHeaders.Authorization, "Bearer $adminToken")
            contentType(ContentType.Application.Json)
            setBody("""{"premium":true}""")
        }
        assertEquals(HttpStatusCode.OK, toggle.status)
        assertTrue(toggle.bodyAsText().contains(""""premium":true"""))

        // Premium: chat works despite zero quota, local and cloud-alias alike.
        for (model in listOf("easydev-local", "auto")) {
            val ok = chat(model)
            assertEquals(HttpStatusCode.OK, ok.status, model)
            assertTrue(ok.bodyAsText().contains("local hello"), model)
        }
        // Ban/unban still work through the admin token.
        val ban = client.post("/admin/users/$userId/ban") {
            header(HttpHeaders.Authorization, "Bearer $adminToken")
            contentType(ContentType.Application.Json)
            setBody("""{"banned":true}""")
        }
        assertEquals(HttpStatusCode.OK, ban.status)
        assertEquals(HttpStatusCode.Forbidden, chat("easydev-local").status)
    }
}
