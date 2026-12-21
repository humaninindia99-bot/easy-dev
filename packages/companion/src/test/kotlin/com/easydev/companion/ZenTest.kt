package com.easydev.companion

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.delete
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import java.io.File
import java.nio.file.Files
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ZenTest {
    private fun testConfig(
        env: Map<String, String> = emptyMap(),
        quotaRpm: Int = 100,
        zenEnabled: Boolean = true,
        adminEmails: Set<String> = emptySet(),
        engine: MockEngine? = null,
    ): AppConfig {
        val dir = Files.createTempDirectory("companion-zen-test").toFile()
        return AppConfig(
            port = 0, jwtSecret = "test-jwt-secret", encryptionKey = "test-encryption-key",
            dbPath = File(dir, "test.db").absolutePath,
            env = env, zenQuotaRequestsPerMinute = quotaRpm, zenEnabled = zenEnabled,
            adminEmails = adminEmails, testHttpEngine = engine,
        )
    }

    private fun extract(json: String, field: String): String =
        Regex(""""$field"\s*:\s*"([^"]+)"""").find(json)?.groupValues?.get(1)
            ?: error("field $field not in $json")

    /**
     * OpenAI-compatible stub provider as a Ktor MockEngine: no real sockets,
     * so gateway tests run anywhere. [chatStatus] lets a test force 429s.
     */
    private fun stubEngine(chatStatus: Int = 200, seen: MutableList<String> = mutableListOf()): MockEngine =
        MockEngine { request ->
            val path = request.url.encodedPath
            val body = (request.body as? io.ktor.http.content.TextContent)?.text ?: ""
            when {
                path.endsWith("/chat/completions") -> {
                    seen += body
                    seen += "auth:" + (request.headers[HttpHeaders.Authorization] ?: "")
                    seen += "host:" + request.url.host
                    if (chatStatus != 200) {
                        respond(
                            """{"error":{"message":"rate limited"}}""",
                            HttpStatusCode.fromValue(chatStatus),
                            headersOf(HttpHeaders.RetryAfter, "30"),
                        )
                    } else if (body.contains("\"stream\":true")) {
                        respond(
                            ByteReadChannel(
                                "data: {\"id\":\"x\",\"choices\":[{\"delta\":{\"content\":\"hel\"}}]}\n\n" +
                                "data: {\"id\":\"x\",\"choices\":[{\"delta\":{\"content\":\"lo\"}}]}\n\n" +
                                "data: {\"id\":\"x\",\"choices\":[],\"usage\":{\"prompt_tokens\":3,\"completion_tokens\":2}}\n\n" +
                                "data: [DONE]\n\n"
                            ),
                            HttpStatusCode.OK,
                            headersOf(HttpHeaders.ContentType, "text/event-stream"),
                        )
                    } else {
                        val toolCalls = if (body.contains("\"tools\""))
                            ""","tool_calls":[{"id":"call_1","type":"function","function":{"name":"get_time","arguments":"{}"}}]"""
                        else ""
                        respond(
                            """{"id":"x","model":"stub-model","choices":[{"message":{"role":"assistant","content":"hello"$toolCalls},"finish_reason":"stop"}],"usage":{"prompt_tokens":5,"completion_tokens":7}}""",
                            HttpStatusCode.OK,
                            headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                }
                path.endsWith("/audio/transcriptions") -> respond(
                    """{"text":"transcribed words"}""", HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/api/tags") -> respond(
                    """{"models":[{"name":"llama3.1"}]}""", HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/models") -> respond(
                    """{"data":[{"id":"stub-model"}]}""", HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "application/json"),
                )
                else -> respond("""{"error":"not found"}""", HttpStatusCode.NotFound)
            }
        }

    @Test fun poolRoundRobinCooldownAndAliasMapping() {
        val pool = ProviderPool(mapOf(
            "GROQ_API_KEYS" to "k1,k2",
            "PACKET_API_KEY" to "pk",
        ))
        // Only configured providers contribute aliases; vision comes from groq.
        assertEquals(listOf("fast", "code", "vision", "reasoning"), pool.availableAliases())
        val groq = pool.provider("groq")!!
        assertEquals("k1", groq.pickKey()!!.value)
        assertEquals("k2", groq.pickKey()!!.value)
        assertEquals("k1", groq.pickKey()!!.value)
        // Cooldown removes a key from rotation.
        groq.keys[0].cooldownUntilMs = System.currentTimeMillis() + 60_000
        assertEquals("k2", groq.pickKey()!!.value)
        assertEquals("k2", groq.pickKey()!!.value)
        // Packet is a late fallback for code/fast, with the deepseek model.
        val code = pool.candidatesFor("code", emptyMap())
        assertEquals(listOf("groq", "packet"), code.map { it.providerId })
        assertEquals("deepseek-ai-deepseek-v4-1-flash-1214", code.last().model)
        // User's own key goes first.
        val own = pool.candidatesFor("fast", mapOf("packet" to OwnProviderKey("my-key")))
        assertEquals("packet", own.first().providerId)
        assertTrue(own.first().ownKey)
        // Nothing configured -> no aliases.
        assertTrue(ProviderPool(emptyMap()).availableAliases().isEmpty())
        // Direct model addressing.
        assertEquals("groq", pool.candidatesForModel("groq:llama-3.1-8b-instant", emptyMap()).first().providerId)
    }

    @Test fun gatewayChatStreamingToolsApiKeyAndUsage() = testApplication {
        val seen = mutableListOf<String>()
        val stub = stubEngine(seen = seen)
        try {
            application {
                module(testConfig(env = mapOf(
                    "GROQ_API_KEYS" to "groq-secret-1,groq-secret-2",
                    "GROQ_BASE_URL" to "http://groq.stub/v1",
                ), engine = stub))
            }
            val register = client.post("/auth/register") {
                contentType(ContentType.Application.Json)
                setBody("""{"email":"zen@test.co","password":"password123"}""")
            }
            val access = extract(register.bodyAsText(), "accessToken")

            // Personal API key: shown once, list only has the prefix.
            val created = client.post("/me/api-keys") {
                header(HttpHeaders.Authorization, "Bearer $access")
                contentType(ContentType.Application.Json)
                setBody("""{"name":"cli"}""")
            }
            assertEquals(HttpStatusCode.Created, created.status)
            val apiKey = extract(created.bodyAsText(), "key")
            assertTrue(apiKey.startsWith("edz_"))
            val list = client.get("/me/api-keys") { header(HttpHeaders.Authorization, "Bearer $access") }
            assertFalse(list.bodyAsText().contains(apiKey))

            // Models with badges/capabilities, via API key.
            val models = client.get("/v1/models") { header(HttpHeaders.Authorization, "Bearer $apiKey") }
            assertEquals(HttpStatusCode.OK, models.status)
            val modelsBody = models.bodyAsText()
            assertTrue(modelsBody.contains("easydev-free-fast"))
            assertTrue(modelsBody.contains(""""badges""""))
            assertTrue(modelsBody.contains(""""capabilities""""))
            assertFalse(modelsBody.contains("groq-secret"))

            // Unauthenticated gateway call is rejected.
            assertEquals(HttpStatusCode.Unauthorized, client.get("/v1/models").status)

            // Non-streaming chat with tool-calling passthrough.
            val chat = client.post("/v1/chat/completions") {
                header(HttpHeaders.Authorization, "Bearer $apiKey")
                contentType(ContentType.Application.Json)
                setBody("""{"model":"easydev-free-code","messages":[{"role":"user","content":"hi"}],
                    "tools":[{"type":"function","function":{"name":"get_time","parameters":{"type":"object"}}}]}""")
            }
            assertEquals(HttpStatusCode.OK, chat.status)
            val chatBody = chat.bodyAsText()
            assertTrue(chatBody.contains("hello"))
            assertTrue(chatBody.contains("tool_calls"))
            assertTrue(chatBody.contains(""""model":"easydev-free-code""""))
            // Upstream got the real model + a pooled key (never the edz_ key).
            assertTrue(seen.any { it.contains("llama-3.3-70b-versatile") })
            assertTrue(seen.any { it.startsWith("auth:Bearer groq-secret") })

            // Streaming SSE.
            val stream = client.post("/v1/chat/completions") {
                header(HttpHeaders.Authorization, "Bearer $access")
                contentType(ContentType.Application.Json)
                setBody("""{"model":"auto","stream":true,"messages":[{"role":"user","content":"hi"}]}""")
            }
            assertEquals(HttpStatusCode.OK, stream.status)
            val streamBody = stream.bodyAsText()
            assertTrue(streamBody.contains("hel"))
            assertTrue(streamBody.contains("[DONE]"))

            // Transcription via Groq stub.
            val transcription = client.post("/v1/audio/transcriptions") {
                header(HttpHeaders.Authorization, "Bearer $apiKey")
                setBody(MultiPartFormDataContent(formData {
                    append("file", byteArrayOf(1, 2, 3), Headers.build {
                        append(HttpHeaders.ContentType, "audio/mpeg")
                        append(HttpHeaders.ContentDisposition, "filename=\"a.mp3\"")
                    })
                    append("model", "whisper-large-v3-turbo")
                }))
            }
            assertEquals(HttpStatusCode.OK, transcription.status)
            assertTrue(transcription.bodyAsText().contains("transcribed words"))

            // Usage recorded (chat 5+7, stream 3+2, transcription estimate).
            val usage = client.get("/me/usage") { header(HttpHeaders.Authorization, "Bearer $access") }
            val usageBody = usage.bodyAsText()
            assertTrue(usageBody.contains(""""requestsToday":3"""), usageBody)
            assertTrue(usageBody.contains(""""promptTokensToday":8"""), usageBody)

            // Revoked key no longer authenticates.
            val keyId = Regex(""""id"\s*:\s*(\d+)""").find(created.bodyAsText())!!.groupValues[1]
            val revoked = client.delete("/me/api-keys/$keyId") { header(HttpHeaders.Authorization, "Bearer $access") }
            assertEquals(HttpStatusCode.OK, revoked.status)
            assertEquals(
                HttpStatusCode.Unauthorized,
                client.get("/v1/models") { header(HttpHeaders.Authorization, "Bearer $apiKey") }.status,
            )
        } finally { }
    }

    @Test fun gatewayFallbackOn429() = testApplication {
        // One engine: groq host 429s, cerebras host succeeds.
        val engine = MockEngine { request ->
            if (request.url.host == "groq.stub") {
                respond(
                    """{"error":{"message":"rate limited"}}""", HttpStatusCode.TooManyRequests,
                    headersOf(HttpHeaders.RetryAfter, "30"),
                )
            } else {
                respond(
                    """{"id":"x","model":"stub-model","choices":[{"message":{"role":"assistant","content":"hello"},"finish_reason":"stop"}],"usage":{"prompt_tokens":5,"completion_tokens":7}}""",
                    HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }
        try {
            application {
                module(testConfig(env = mapOf(
                    "GROQ_API_KEYS" to "g1", "GROQ_BASE_URL" to "http://groq.stub/v1",
                    "CEREBRAS_API_KEYS" to "c1", "CEREBRAS_BASE_URL" to "http://cerebras.stub/v1",
                ), engine = engine))
            }
            val register = client.post("/auth/register") {
                contentType(ContentType.Application.Json)
                setBody("""{"email":"fb@test.co","password":"password123"}""")
            }
            val access = extract(register.bodyAsText(), "accessToken")
            val chat = client.post("/v1/chat/completions") {
                header(HttpHeaders.Authorization, "Bearer $access")
                contentType(ContentType.Application.Json)
                setBody("""{"model":"easydev-free-fast","messages":[{"role":"user","content":"hi"}]}""")
            }
            assertEquals(HttpStatusCode.OK, chat.status)
            assertEquals("cerebras", chat.headers["X-Zen-Provider"])
            assertTrue(chat.bodyAsText().contains("hello"))
        } finally { }
    }

    @Test fun quotaAndKillSwitch() = testApplication {
        val stub = stubEngine()
        try {
            application {
                module(testConfig(
                    env = mapOf("GROQ_API_KEYS" to "g1", "GROQ_BASE_URL" to "http://groq.stub/v1"),
                    quotaRpm = 2, engine = stub,
                ))
            }
            val register = client.post("/auth/register") {
                contentType(ContentType.Application.Json)
                setBody("""{"email":"quota@test.co","password":"password123"}""")
            }
            val access = extract(register.bodyAsText(), "accessToken")
            repeat(2) {
                val ok = client.post("/v1/chat/completions") {
                    header(HttpHeaders.Authorization, "Bearer $access")
                    contentType(ContentType.Application.Json)
                    setBody("""{"model":"auto","messages":[{"role":"user","content":"hi"}]}""")
                }
                assertEquals(HttpStatusCode.OK, ok.status)
            }
            val limited = client.post("/v1/chat/completions") {
                header(HttpHeaders.Authorization, "Bearer $access")
                contentType(ContentType.Application.Json)
                setBody("""{"model":"auto","messages":[{"role":"user","content":"hi"}]}""")
            }
            assertEquals(HttpStatusCode.TooManyRequests, limited.status)
            assertTrue(limited.bodyAsText().contains("quota_requests"))
        } finally { }
    }

    @Test fun zenDisabledAndGoogleDisabled() = testApplication {
        application { module(testConfig(zenEnabled = false)) }
        val register = client.post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"off@test.co","password":"password123"}""")
        }
        val access = extract(register.bodyAsText(), "accessToken")
        val chat = client.post("/v1/chat/completions") {
            header(HttpHeaders.Authorization, "Bearer $access")
            contentType(ContentType.Application.Json)
            setBody("""{"model":"auto","messages":[{"role":"user","content":"hi"}]}""")
        }
        assertEquals(HttpStatusCode.ServiceUnavailable, chat.status)
        assertTrue(chat.bodyAsText().contains("zen_disabled"))

        val google = client.post("/auth/google") {
            contentType(ContentType.Application.Json)
            setBody("""{"idToken":"whatever"}""")
        }
        assertEquals(HttpStatusCode.NotImplemented, google.status)
        assertTrue(google.bodyAsText().contains("google_disabled"))

        val pub = client.get("/config/public")
        assertTrue(pub.bodyAsText().contains(""""googleEnabled":false"""))
        assertTrue(pub.bodyAsText().contains(""""zenEnabled":false"""))
    }

    @Test fun connectAiCrudMaskedAndOllamaDetect() = testApplication {
        val stub = stubEngine()
        try {
            application { module(testConfig(engine = stub)) }
            val register = client.post("/auth/register") {
                contentType(ContentType.Application.Json)
                setBody("""{"email":"connect@test.co","password":"password123"}""")
            }
            val access = extract(register.bodyAsText(), "accessToken")

            val created = client.post("/me/providers") {
                header(HttpHeaders.Authorization, "Bearer $access")
                contentType(ContentType.Application.Json)
                setBody("""{"provider":"groq","apiKey":"my-own-secret-key-1234","baseUrl":"http://groq.stub/v1"}""")
            }
            assertEquals(HttpStatusCode.Created, created.status)
            val createdBody = created.bodyAsText()
            assertTrue(createdBody.contains(""""status":"connected""""))
            assertTrue(createdBody.contains("my-o…1234"))
            assertFalse(createdBody.contains("my-own-secret-key-1234"))
            val id = Regex(""""id"\s*:\s*(\d+)""").find(createdBody)!!.groupValues[1]

            val list = client.get("/me/providers") { header(HttpHeaders.Authorization, "Bearer $access") }
            assertFalse(list.bodyAsText().contains("my-own-secret-key-1234"))

            val tested = client.post("/me/providers/$id/test") {
                header(HttpHeaders.Authorization, "Bearer $access")
                contentType(ContentType.Application.Json)
                setBody("{}")
            }
            assertTrue(tested.bodyAsText().contains(""""status":"connected""""))

            // Own key is used by the gateway even with an empty env pool.
            val chat = client.post("/v1/chat/completions") {
                header(HttpHeaders.Authorization, "Bearer $access")
                contentType(ContentType.Application.Json)
                setBody("""{"model":"easydev-free-fast","messages":[{"role":"user","content":"hi"}]}""")
            }
            assertEquals(HttpStatusCode.OK, chat.status)
            assertEquals("true", chat.headers["X-Zen-Own-Key"])

            val detect = client.post("/me/providers/ollama/detect") {
                header(HttpHeaders.Authorization, "Bearer $access")
                contentType(ContentType.Application.Json)
                setBody("""{"baseUrl":"http://ollama.stub"}""")
            }
            assertTrue(detect.bodyAsText().contains(""""found":true"""))
            assertTrue(detect.bodyAsText().contains("llama3.1"))

            val deleted = client.delete("/me/providers/$id") { header(HttpHeaders.Authorization, "Bearer $access") }
            assertEquals(HttpStatusCode.OK, deleted.status)
        } finally { }
    }

    @Test fun mediaUploadTextImagePdfAndSniffing() = testApplication {
        application { module(testConfig()) }
        val register = client.post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"media@test.co","password":"password123"}""")
        }
        val access = extract(register.bodyAsText(), "accessToken")

        // Text file (declared type lies; magic bytes + extension decide).
        val text = client.post("/media/upload") {
            header(HttpHeaders.Authorization, "Bearer $access")
            setBody(MultiPartFormDataContent(formData {
                append("file", "hello media world".toByteArray(), Headers.build {
                    append(HttpHeaders.ContentType, "image/png")
                    append(HttpHeaders.ContentDisposition, "filename=\"note.txt\"")
                })
            }))
        }
        assertEquals(HttpStatusCode.Created, text.status)
        val textBody = text.bodyAsText()
        assertTrue(textBody.contains(""""kind":"text""""))
        assertTrue(textBody.contains("hello media world"))
        assertTrue(textBody.contains(""""context""""))

        // 1x1 PNG: sniffed as image, honest warning without a vision provider.
        val png = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8Xw8AAwMCAO+ip1sAAAAASUVORK5CYII="
        )
        val image = client.post("/media/upload") {
            header(HttpHeaders.Authorization, "Bearer $access")
            setBody(MultiPartFormDataContent(formData {
                append("file", png, Headers.build {
                    append(HttpHeaders.ContentType, "application/octet-stream")
                    append(HttpHeaders.ContentDisposition, "filename=\"x.bin\"")
                })
            }))
        }
        val imageBody = image.bodyAsText()
        assertTrue(imageBody.contains(""""kind":"image""""), imageBody)
        assertTrue(imageBody.contains("vision model not configured"), imageBody)

        // Audio without a Groq key: honest warning, no fake transcript.
        val audio = client.post("/media/upload") {
            header(HttpHeaders.Authorization, "Bearer $access")
            setBody(MultiPartFormDataContent(formData {
                append("file", "ID3".toByteArray() + ByteArray(64), Headers.build {
                    append(HttpHeaders.ContentType, "audio/mpeg")
                    append(HttpHeaders.ContentDisposition, "filename=\"a.mp3\"")
                })
            }))
        }
        val audioBody = audio.bodyAsText()
        assertTrue(audioBody.contains(""""kind":"audio""""), audioBody)
        assertTrue(audioBody.contains("transcription unavailable"), audioBody)
        assertFalse(audioBody.contains(""""transcript""""))

        // PDF fallback extraction (uncompressed stream with a Tj string).
        val pdf = ("%PDF-1.4\n1 0 obj<</Length 44>>stream\nBT /F1 12 Tf (Hello PDF) Tj ET\nendstream\nendobj\n%%EOF")
            .toByteArray(Charsets.ISO_8859_1)
        assertTrue(extractPdfTextFallback(pdf).contains("Hello PDF"))
        assertEquals("pdf", sniffMedia(pdf, "x.bin").kind)
    }

    @Test fun adminBanLogoutEverywhereAndDeleteAccount() = testApplication {
        application { module(testConfig(adminEmails = setOf("admin@test.co"))) }
        suspend fun register(email: String): Pair<String, String> {
            val r = client.post("/auth/register") {
                contentType(ContentType.Application.Json)
                setBody("""{"email":"$email","password":"password123"}""")
            }
            val body = r.bodyAsText()
            return extract(body, "accessToken") to extract(body, "refreshToken")
        }
        val (adminAccess, _) = register("admin@test.co")
        val (userAccess, userRefresh) = register("victim@test.co")

        // Non-admin cannot see the overview.
        assertEquals(
            HttpStatusCode.Forbidden,
            client.get("/admin/overview") { header(HttpHeaders.Authorization, "Bearer $userAccess") }.status,
        )
        val overview = client.get("/admin/overview") { header(HttpHeaders.Authorization, "Bearer $adminAccess") }
        assertEquals(HttpStatusCode.OK, overview.status)
        assertTrue(overview.bodyAsText().contains(""""providers""""))

        val users = client.get("/admin/users") { header(HttpHeaders.Authorization, "Bearer $adminAccess") }
        val victimId = Regex(""""id":(\d+),"email":"victim@test\.co"""").find(users.bodyAsText())!!.groupValues[1]
        val ban = client.post("/admin/users/$victimId/ban") {
            header(HttpHeaders.Authorization, "Bearer $adminAccess")
            contentType(ContentType.Application.Json)
            setBody("""{"banned":true}""")
        }
        assertEquals(HttpStatusCode.OK, ban.status)
        // Banned: login and gateway both refuse.
        val login = client.post("/auth/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"victim@test.co","password":"password123"}""")
        }
        assertEquals(HttpStatusCode.Forbidden, login.status)
        val models = client.get("/v1/models") { header(HttpHeaders.Authorization, "Bearer $userAccess") }
        assertEquals(HttpStatusCode.Forbidden, models.status)

        // Logout everywhere kills the refresh token.
        val (access2, refresh2) = register("bye@test.co")
        val logoutAll = client.post("/auth/logout-everywhere") {
            header(HttpHeaders.Authorization, "Bearer $access2")
            contentType(ContentType.Application.Json)
            setBody("{}")
        }
        assertEquals(HttpStatusCode.OK, logoutAll.status)
        val refresh = client.post("/auth/refresh") {
            contentType(ContentType.Application.Json)
            setBody("""{"refreshToken":"$refresh2"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, refresh.status)
        assertTrue(userRefresh.isNotBlank())

        // Account deletion.
        val deleted = client.delete("/me") { header(HttpHeaders.Authorization, "Bearer $access2") }
        assertEquals(HttpStatusCode.OK, deleted.status)
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get("/me") { header(HttpHeaders.Authorization, "Bearer $access2") }.status,
        )
    }
}
