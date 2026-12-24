package com.easydev.companion

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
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
import io.ktor.http.headersOf
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.nio.file.Files
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Regression tests for: 406 masking 401 (Accept: text/event-stream only),
 * Easy Dev system-prompt injection, the >=10 free-agent catalog with local
 * fallback for pull-pending targets, image_url -> vision routing, the
 * /terminal/run endpoint, and local whisper transcription fallback.
 */
class CompanionFixesTest {
    private fun testConfig(
        env: Map<String, String> = emptyMap(),
        engine: MockEngine? = null,
    ): AppConfig {
        val dir = Files.createTempDirectory("companion-fixes-test").toFile()
        return AppConfig(
            port = 0, jwtSecret = "test-jwt-secret", encryptionKey = "test-encryption-key",
            dbPath = File(dir, "test.db").absolutePath,
            env = env, zenQuotaRequestsPerMinute = 100, testHttpEngine = engine,
        )
    }

    private fun extract(json: String, field: String): String =
        Regex(""""$field"\s*:\s*"([^"]+)"""").find(json)?.groupValues?.get(1)
            ?: error("field $field not in $json")

    /**
     * Stub Ollama: /api/tags reports [tags]; chat completions echo which model
     * was asked, and record request bodies in [seen]. Any other host 503s, so
     * cloud candidates fail and local fallback is what serves.
     */
    private fun ollamaEngine(tags: List<String>, seen: MutableList<String> = mutableListOf()): MockEngine =
        MockEngine { request ->
            val path = request.url.encodedPath
            val body = (request.body as? io.ktor.http.content.TextContent)?.text ?: ""
            when {
                path.endsWith("/api/tags") -> respond(
                    """{"models":[${tags.joinToString(",") { """{"name":"$it"}""" }}]}""",
                    HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
                )
                request.url.host == "ollama.stub" && path.endsWith("/api/chat") -> {
                    seen += body
                    respond(
                        """{"model":"local","message":{"role":"assistant","content":"local hello"},"done":true,"prompt_eval_count":3,"eval_count":2}""",
                        HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
                request.url.host == "ollama.stub" && path.endsWith("/chat/completions") -> {
                    seen += body
                    respond(
                        """{"id":"x","model":"local","choices":[{"message":{"role":"assistant","content":"local hello"},"finish_reason":"stop"}],"usage":{"prompt_tokens":3,"completion_tokens":2}}""",
                        HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
                path.endsWith("/transcribe") -> {
                    seen += "whisper-bytes:${request.body.contentLength}"
                    respond(
                        """{"text":"سلام دنیا transcribed locally","language":"fa"}""",
                        HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
                else -> respond(
                    """{"error":"maintenance"}""", HttpStatusCode.ServiceUnavailable,
                    headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }

    @Test fun sseAcceptDoesNotMaskUnauthorizedAs406() = testApplication {
        application { module(testConfig(engine = ollamaEngine(emptyList()))) }
        // The reported bug: streaming chat sends Accept: text/event-stream
        // only, and an expired/missing JWT came back as HTTP 406.
        val chat = client.post("/v1/chat/completions") {
            header(HttpHeaders.Accept, "text/event-stream")
            contentType(ContentType.Application.Json)
            setBody("""{"model":"auto","stream":true,"messages":[{"role":"user","content":"hi"}]}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, chat.status)
        val chatBody = chat.bodyAsText()
        assertTrue(chatBody.contains(""""code":"unauthorized""""), chatBody)

        val me = client.get("/me") {
            header(HttpHeaders.Accept, "text/event-stream")
            header(HttpHeaders.Authorization, "Bearer expired-or-invalid-token")
        }
        assertEquals(HttpStatusCode.Unauthorized, me.status)
        assertTrue(me.bodyAsText().contains("unauthorized"))

        val models = client.get("/v1/models") { header(HttpHeaders.Accept, "text/event-stream") }
        assertEquals(HttpStatusCode.Unauthorized, models.status)

        val terminal = client.post("/terminal/run") {
            header(HttpHeaders.Accept, "text/event-stream")
            contentType(ContentType.Application.Json)
            setBody("""{"command":"echo hi"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, terminal.status)
    }

    @Test fun catalogHasAtLeastTenFreeAgentsWithLocalTargets() {
        assertTrue(FREE_AGENTS.size >= 10, "catalog size ${FREE_AGENTS.size}")
        assertEquals(FREE_AGENTS.size, FREE_AGENTS.map { it.id }.distinct().size)
        val targets = FREE_AGENTS.mapNotNull { it.localModel }.toSet()
        for (expected in listOf(
            "qwen2.5:3b", "qwen2.5:1.5b", "qwen2.5-coder:3b", "qwen2.5-coder:7b",
            "llama3.2:3b", "llama3.2:1b", "phi3.5:latest", "gemma2:2b", "moondream:latest",
        )) assertTrue(expected in targets, "missing local target $expected in $targets")
        // Pull-pending target falls back to a pulled local model.
        val llama = freeAgentFor("easydev-free-llama")!!
        assertEquals(listOf("qwen2.5:3b"), localFallbackChain(llama, listOf("qwen2.5:3b")))
        // Exact target wins when pulled; :latest tag matching works.
        assertEquals(
            "llama3.2:3b",
            localFallbackChain(llama, listOf("qwen2.5:3b", "llama3.2:3b")).first(),
        )
        assertEquals("phi3.5:latest", matchLocalModel("phi3.5", listOf("phi3.5:latest")))
        assertEquals(null, matchLocalModel("qwen2.5:1.5b", listOf("qwen2.5:3b")))
    }

    @Test fun systemPromptInjectionMergesWithUserSystem() {
        val candidate = Candidate("ollama", "http://127.0.0.1:11434/v1", "qwen2.5:3b", null, local = true)
        val prompt = easyDevSystemPrompt("easydev-free-qwen", candidate, freeAgentFor("easydev-free-qwen"))
        assertTrue(prompt.contains("Easy Dev"))
        assertTrue(prompt.contains("local/qwen2.5:3b"), prompt)
        assertTrue(prompt.contains("Persian"))

        val noSystem = Json.parseToJsonElement(
            """[{"role":"user","content":"سلام"}]"""
        ).jsonArray
        val injected = injectSystemPrompt(noSystem, prompt)
        assertEquals(2, injected.size)
        assertTrue(injected[0].toString().contains("Easy Dev"))

        val withSystem = Json.parseToJsonElement(
            """[{"role":"system","content":"You are a pirate."},{"role":"user","content":"hi"}]"""
        ).jsonArray
        val merged = injectSystemPrompt(withSystem, prompt)
        assertEquals(2, merged.size) // merged, not a second system message
        val mergedText = merged[0].toString()
        assertTrue(mergedText.contains("Easy Dev"))
        assertTrue(mergedText.contains("You are a pirate."))
        assertTrue(mergedText.indexOf("Easy Dev") < mergedText.indexOf("pirate"))

        // Image parts normalize to image_url objects for moondream/pool.
        val imageMessages = Json.parseToJsonElement(
            """[{"role":"user","content":[{"type":"text","text":"what is this?"},""" +
                """{"type":"input_image","image_url":"data:image/png;base64,AAA"}]}]"""
        ).jsonArray
        val normalized = normalizeImageParts(imageMessages).toString()
        assertTrue(normalized.contains(""""type":"image_url""""), normalized)
        assertTrue(normalized.contains("data:image/png;base64,AAA"))
        assertTrue(messagesHaveImage(imageMessages))
    }

    @Test fun modelsAlwaysListsCatalogAndChatFallsBackLocally() = testApplication {
        val seen = mutableListOf<String>()
        // Only qwen2.5:3b + moondream pulled: llama/phi/gemma are pull-pending.
        val engine = ollamaEngine(listOf("qwen2.5:3b", "moondream:latest"), seen)
        application {
            module(testConfig(env = mapOf("OLLAMA_BASE_URL" to "http://ollama.stub"), engine = engine))
        }
        val register = client.post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"catalog@test.co","password":"password123"}""")
        }
        val access = extract(register.bodyAsText(), "accessToken")

        val models = client.get("/v1/models") { header(HttpHeaders.Authorization, "Bearer $access") }
        assertEquals(HttpStatusCode.OK, models.status)
        val data = Json.parseToJsonElement(models.bodyAsText()).jsonObject["data"]!!.jsonArray
        val ids = data.map { it.jsonObject["id"].toString().trim('"') }
        assertTrue(ids.size >= 10, ids.toString())
        for (id in listOf(
            "auto", "easydev-free-fast", "easydev-free-code", "easydev-free-vision",
            "easydev-free-qwen", "easydev-free-llama", "easydev-free-phi",
            "easydev-free-gemma", "easydev-free-moondream", "easydev-local",
        )) assertTrue(id in ids, "missing $id in $ids")
        val llamaEntry = data.first { it.jsonObject["id"].toString().contains("easydev-free-llama") }
            .jsonObject.toString()
        assertTrue(llamaEntry.contains(""""pull_pending":true"""), llamaEntry)
        assertTrue(llamaEntry.contains(""""available":true"""), llamaEntry) // via local fallback
        assertTrue(llamaEntry.contains("llama3.2:3b"), llamaEntry)

        // Pull-pending alias still answers, via the pulled local fallback,
        // with the Easy Dev system prompt naming the resolved target.
        val chat = client.post("/v1/chat/completions") {
            header(HttpHeaders.Authorization, "Bearer $access")
            contentType(ContentType.Application.Json)
            setBody("""{"model":"easydev-free-llama","messages":[{"role":"user","content":"سلام"}]}""")
        }
        assertEquals(HttpStatusCode.OK, chat.status)
        assertEquals("local/qwen2.5:3b", chat.headers["X-EasyDev-Model"])
        val upstream = seen.last()
        assertTrue(upstream.contains(""""model":"qwen2.5:3b""""), upstream)
        assertTrue(upstream.contains("Easy Dev AI assistant"), upstream)
        assertTrue(upstream.contains("local/qwen2.5:3b"), upstream)

        // Image in the message routes to vision (moondream) even on a text alias.
        val vision = client.post("/v1/chat/completions") {
            header(HttpHeaders.Authorization, "Bearer $access")
            contentType(ContentType.Application.Json)
            setBody(
                """{"model":"easydev-free-fast","messages":[{"role":"user","content":""" +
                    """[{"type":"text","text":"what is this?"},""" +
                    """{"type":"image_url","image_url":{"url":"data:image/png;base64,AAA"}}]}]}"""
            )
        }
        assertEquals(HttpStatusCode.OK, vision.status)
        assertEquals("local/moondream:latest", vision.headers["X-EasyDev-Model"])
        assertTrue(seen.last().contains(""""model":"moondream:latest""""), seen.last())
    }

    @Test fun terminalRunSandboxSessionTimeoutAndAuth() = testApplication {
        val base = Files.createTempDirectory("companion-terminal-test").toFile()
        application {
            module(testConfig(env = mapOf("TERMINAL_BASE_DIR" to base.absolutePath)))
        }
        val register = client.post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"term@test.co","password":"password123"}""")
        }
        val access = extract(register.bodyAsText(), "accessToken")

        val echo = client.post("/terminal/run") {
            header(HttpHeaders.Authorization, "Bearer $access")
            contentType(ContentType.Application.Json)
            setBody("""{"command":"echo hello-terminal && pwd && echo HOME=${'$'}HOME"}""")
        }
        assertEquals(HttpStatusCode.OK, echo.status)
        val echoBody = echo.bodyAsText()
        assertTrue(echoBody.contains("hello-terminal"), echoBody)
        assertTrue(echoBody.contains(base.absolutePath), echoBody)
        assertTrue(echoBody.contains(""""exitCode":0"""), echoBody)

        // Session cwd persists across calls.
        val mkdir = client.post("/terminal/run") {
            header(HttpHeaders.Authorization, "Bearer $access")
            contentType(ContentType.Application.Json)
            setBody("""{"command":"mkdir -p sub && cd sub && echo inside > note.txt","session":"work"}""")
        }
        assertEquals(HttpStatusCode.OK, mkdir.status)
        val cat = client.post("/terminal/run") {
            header(HttpHeaders.Authorization, "Bearer $access")
            contentType(ContentType.Application.Json)
            setBody("""{"command":"cat note.txt && pwd","session":"work"}""")
        }
        val catBody = cat.bodyAsText()
        assertTrue(catBody.contains("inside"), catBody)
        assertTrue(catBody.contains("sub"), catBody)

        // Timeout kills the command and says so.
        val slow = client.post("/terminal/run") {
            header(HttpHeaders.Authorization, "Bearer $access")
            contentType(ContentType.Application.Json)
            setBody("""{"command":"sleep 5","timeoutMs":300}""")
        }
        assertEquals(HttpStatusCode.OK, slow.status)
        assertTrue(slow.bodyAsText().contains(""""timedOut":true"""), slow.bodyAsText())

        // Companion secrets are not in the shell environment.
        val envOut = client.post("/terminal/run") {
            header(HttpHeaders.Authorization, "Bearer $access")
            contentType(ContentType.Application.Json)
            setBody("""{"command":"env"}""")
        }
        assertFalse(envOut.bodyAsText().contains("test-jwt-secret"))

        // Bad session names are rejected, GET /terminal describes the sandbox.
        val bad = client.post("/terminal/run") {
            header(HttpHeaders.Authorization, "Bearer $access")
            contentType(ContentType.Application.Json)
            setBody("""{"command":"echo x","session":"../escape"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, bad.status)
        val info = client.get("/terminal") { header(HttpHeaders.Authorization, "Bearer $access") }
        assertEquals(HttpStatusCode.OK, info.status)
        assertTrue(info.bodyAsText().contains(base.absolutePath))
    }

    @Test fun whisperHttpFallbackTranscribesWithoutCloudKey() = testApplication {
        val seen = mutableListOf<String>()
        val engine = ollamaEngine(emptyList(), seen)
        application {
            module(testConfig(
                env = mapOf("WHISPER_URL" to "http://whisper.stub/transcribe"),
                engine = engine,
            ))
        }
        val register = client.post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"whisper@test.co","password":"password123"}""")
        }
        val access = extract(register.bodyAsText(), "accessToken")

        val transcription = client.post("/v1/audio/transcriptions") {
            header(HttpHeaders.Authorization, "Bearer $access")
            setBody(MultiPartFormDataContent(formData {
                append("file", byteArrayOf(1, 2, 3, 4), Headers.build {
                    append(HttpHeaders.ContentType, "audio/ogg")
                    append(HttpHeaders.ContentDisposition, "filename=\"voice.ogg\"")
                })
                append("language", "fa")
            }))
        }
        assertEquals(HttpStatusCode.OK, transcription.status)
        val body = transcription.bodyAsText()
        assertTrue(body.contains("transcribed locally"), body)
        assertEquals("whisper-http", transcription.headers["X-Zen-Provider"])
        assertTrue(seen.any { it == "whisper-bytes:4" }, seen.toString())

        // Media upload of audio uses the same local fallback.
        val media = client.post("/media/upload") {
            header(HttpHeaders.Authorization, "Bearer $access")
            setBody(MultiPartFormDataContent(formData {
                append("file", "ID3".toByteArray() + ByteArray(32), Headers.build {
                    append(HttpHeaders.ContentType, "audio/mpeg")
                    append(HttpHeaders.ContentDisposition, "filename=\"a.mp3\"")
                })
            }))
        }
        assertEquals(HttpStatusCode.Created, media.status)
        assertTrue(media.bodyAsText().contains("transcribed locally"), media.bodyAsText())
    }

    @Test fun whisperUnavailableIsHonest501() = testApplication {
        application {
            module(testConfig(
                env = mapOf(
                    "WHISPER_URL" to "off",
                    "WHISPER_CMD" to "/nonexistent/whisper-binary",
                ),
                engine = ollamaEngine(emptyList()),
            ))
        }
        val register = client.post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"nowhisper@test.co","password":"password123"}""")
        }
        val access = extract(register.bodyAsText(), "accessToken")
        val transcription = client.post("/v1/audio/transcriptions") {
            header(HttpHeaders.Authorization, "Bearer $access")
            setBody(MultiPartFormDataContent(formData {
                append("file", byteArrayOf(1, 2, 3), Headers.build {
                    append(HttpHeaders.ContentType, "audio/mpeg")
                    append(HttpHeaders.ContentDisposition, "filename=\"a.mp3\"")
                })
            }))
        }
        assertEquals(HttpStatusCode.NotImplemented, transcription.status)
        val body = transcription.bodyAsText()
        assertTrue(body.contains("transcription_unavailable"), body)
        assertTrue(body.contains("WHISPER_URL"), body)
    }

    @Test fun mediaImageUsesLocalMoondreamWhenNoCloudVision() = testApplication {
        val seen = mutableListOf<String>()
        val engine = ollamaEngine(listOf("qwen2.5:3b", "moondream:latest"), seen)
        application {
            module(testConfig(env = mapOf("OLLAMA_BASE_URL" to "http://ollama.stub"), engine = engine))
        }
        val register = client.post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"vision@test.co","password":"password123"}""")
        }
        val access = extract(register.bodyAsText(), "accessToken")
        val png = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8Xw8AAwMCAO+ip1sAAAAASUVORK5CYII="
        )
        val image = client.post("/media/upload") {
            header(HttpHeaders.Authorization, "Bearer $access")
            setBody(MultiPartFormDataContent(formData {
                append("file", png, Headers.build {
                    append(HttpHeaders.ContentType, "image/png")
                    append(HttpHeaders.ContentDisposition, "filename=\"x.png\"")
                })
            }))
        }
        assertEquals(HttpStatusCode.Created, image.status)
        val body = image.bodyAsText()
        assertTrue(body.contains(""""description":"local hello""""), body)
        assertTrue(seen.any { it.contains("moondream:latest") && it.contains("image_url") }, seen.toString())
    }
}
