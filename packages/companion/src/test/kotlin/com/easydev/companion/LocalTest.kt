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

    private fun config(env: Map<String, String>, engine: MockEngine): AppConfig {
        val dir = Files.createTempDirectory("companion-local-test").toFile()
        return AppConfig(
            port = 0, jwtSecret = "test-jwt-secret", encryptionKey = "test-encryption-key",
            dbPath = File(dir, "test.db").absolutePath, env = env,
            zenQuotaRequestsPerMinute = 100, testHttpEngine = engine,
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
}
