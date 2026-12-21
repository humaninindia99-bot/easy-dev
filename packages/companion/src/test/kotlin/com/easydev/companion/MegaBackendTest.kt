package com.easydev.companion

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.statement.readBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.headersOf
import io.ktor.server.testing.testApplication
import java.io.File
import java.nio.file.Files
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Mega backend upgrade: premium Connect (validation/status/revoke, OAuth
 * OpenRouter/Google/GitHub with graceful 501s, subscription honesty),
 * Pollinations image generation + typed media analysis, features catalog,
 * chat sessions (share/export/fork/undo) and organized settings.
 */
class MegaBackendTest {
    private val pngBytes: ByteArray = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8Xw8AAwMCAO+ip1sAAAAASUVORK5CYII=",
    )

    private fun testConfig(
        env: Map<String, String> = emptyMap(),
        engine: MockEngine? = null,
        githubOAuth: Boolean = false,
    ): AppConfig {
        val dir = Files.createTempDirectory("companion-mega-test").toFile()
        return AppConfig(
            port = 0, jwtSecret = "test-jwt-secret", encryptionKey = "test-encryption-key",
            dbPath = File(dir, "test.db").absolutePath,
            env = env, zenQuotaRequestsPerMinute = 100, testHttpEngine = engine,
            githubClientId = if (githubOAuth) "gh-client-id" else null,
            githubClientSecret = if (githubOAuth) "gh-client-secret" else null,
        )
    }

    private fun extract(json: String, field: String): String =
        Regex(""""$field"\s*:\s*"([^"]+)"""").find(json)?.groupValues?.get(1)
            ?: error("field $field not in $json")

    private suspend fun register(client: HttpClient, email: String): String {
        val resp = client.post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"$email","password":"password123"}""")
        }
        assertEquals(HttpStatusCode.Created, resp.status, resp.bodyAsText())
        return extract(resp.bodyAsText(), "accessToken")
    }

    private fun stubEngine(seen: MutableList<String> = mutableListOf()): MockEngine =
        MockEngine { request ->
            val path = request.url.encodedPath
            val body = (request.body as? io.ktor.http.content.TextContent)?.text ?: ""
            when {
                request.url.host == "image.pollinations.ai" && path.startsWith("/prompt/") -> {
                    seen += "pollinations:$path?${request.url.encodedQuery}"
                    respond(pngBytes, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "image/png"))
                }
                path.endsWith("/login/oauth/access_token") -> respond(
                    """{"access_token":"gho_test_token","token_type":"bearer","scope":"read:user"}""",
                    HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
                )
                request.url.host == "api.github.com" && path == "/user" -> respond(
                    """{"id":4242,"login":"octodev","email":"octo@test.co","name":"Octo Dev"}""",
                    HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/api/v1/auth/keys") -> respond(
                    """{"key":"sk-or-test-key"}""",
                    HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/transcribe") -> respond(
                    """{"text":"سلام دنیا","language":"fa"}""",
                    HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/api/tags") -> respond(
                    """{"models":[]}""",
                    HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/chat/completions") -> {
                    seen += "chat:$body"
                    seen += "chat-host:" + request.url.host
                    respond(
                        """{"id":"x","model":"stub","choices":[{"message":{"role":"assistant","content":"premium hello"},"finish_reason":"stop"}],"usage":{"prompt_tokens":3,"completion_tokens":2}}""",
                        HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
                path.endsWith("/models") -> respond(
                    """{"data":[{"id":"gpt-4o"},{"id":"gpt-4o-mini"}]}""",
                    HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
                )
                else -> respond(
                    """{"error":"not found"}""", HttpStatusCode.NotFound,
                    headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }

    @Test fun featuresCatalogAndSubscriptionHonesty() = testApplication {
        application { module(testConfig(engine = stubEngine())) }

        val features = client.get("/features")
        assertEquals(HttpStatusCode.OK, features.status)
        val body = features.bodyAsText()
        for (needle in listOf(
            "\"agents\"", "\"tools\"", "\"mcpServers\"", "\"skills\"", "\"slashCommands\"",
            "easydev-free-code", "filesystem", "/image", "image-generation",
            "ChatGPT Plus", "cannot be connected directly",
        )) assertTrue(body.contains(needle), "missing $needle in $body")

        val tools = client.get("/features/tools")
        assertEquals(HttpStatusCode.OK, tools.status)
        assertTrue(tools.bodyAsText().contains("\"tools\""))
        // camelCase sections must resolve too (regression: lowercased lookup 404'd).
        val mcp = client.get("/features/mcpServers")
        assertEquals(HttpStatusCode.OK, mcp.status)
        assertTrue(mcp.bodyAsText().contains("\"mcpServers\""))
        assertEquals(HttpStatusCode.OK, client.get("/features/slashCommands").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/features/nope").status)

        val catalog = client.get("/connect/catalog")
        assertEquals(HttpStatusCode.OK, catalog.status)
        val catalogBody = catalog.bodyAsText()
        assertTrue(catalogBody.contains("chatgpt-plus"), catalogBody)
        assertTrue(catalogBody.contains("claude-pro"), catalogBody)
        assertTrue(catalogBody.contains("\"connectable\":false"), catalogBody)
        assertTrue(catalogBody.contains("subscriptionNote"), catalogBody)

        // OAuth sign-in unconfigured -> honest 501 naming the env vars.
        val googleStart = client.post("/auth/oauth/google/start") {
            contentType(ContentType.Application.Json); setBody("{}")
        }
        assertEquals(HttpStatusCode.NotImplemented, googleStart.status)
        assertTrue(googleStart.bodyAsText().contains("GOOGLE_CLIENT_ID"), googleStart.bodyAsText())
        val githubStart = client.post("/auth/oauth/github/start") {
            contentType(ContentType.Application.Json); setBody("{}")
        }
        assertEquals(HttpStatusCode.NotImplemented, githubStart.status)
        assertTrue(githubStart.bodyAsText().contains("GITHUB_CLIENT_ID"), githubStart.bodyAsText())

        val providers = client.get("/auth/oauth/providers")
        assertTrue(providers.bodyAsText().contains("\"openrouter\""), providers.bodyAsText())
    }

    @Test fun customSkillsAndMcpCrudBothModes() = testApplication {
        application { module(testConfig()) }
        val access = register(client, "catalog@test.co")
        fun auth(headers: io.ktor.client.request.HttpRequestBuilder) {
            headers.header(HttpHeaders.Authorization, "Bearer $access")
        }
        val created = client.post("/me/skills") {
            auth(this); contentType(ContentType.Application.Json)
            setBody("""{"name":"fa-code","description":"Persian code","detail":"Answer code in Persian","mode":"both"}""")
        }
        assertEquals(HttpStatusCode.Created, created.status, created.bodyAsText())
        val skillId = Regex(""""id"\s*:\s*(\d+)""").find(created.bodyAsText())!!.groupValues[1]
        val mcp = client.post("/me/mcp") {
            auth(this); contentType(ContentType.Application.Json)
            setBody("""{"name":"files","detail":"npx -y @modelcontextprotocol/server-filesystem /tmp","mode":"coding"}""")
        }
        assertEquals(HttpStatusCode.Created, mcp.status, mcp.bodyAsText())
        val skills = client.get("/me/skills") { auth(this) }
        assertTrue(skills.bodyAsText().contains("fa-code"))
        val patched = client.patch("/me/skills/$skillId") {
            auth(this); contentType(ContentType.Application.Json)
            setBody("""{"enabled":false}""")
        }
        assertEquals(HttpStatusCode.OK, patched.status)
        assertTrue(client.get("/me/skills") { auth(this) }.bodyAsText().contains(""""enabled":false"""))
        assertEquals(HttpStatusCode.OK, client.delete("/me/skills/$skillId") { auth(this) }.status)
        assertFalse(client.get("/me/skills") { auth(this) }.bodyAsText().contains("fa-code"))
        assertEquals(HttpStatusCode.Unauthorized, client.get("/me/mcp").status)
    }

    @Test fun connectPremiumValidateStatusRevokeAndRouting() = testApplication {
        val seen = mutableListOf<String>()
        application { module(testConfig(engine = stubEngine(seen))) }
        val access = register(client, "premium@test.co")
        fun auth() = "Bearer $access"

        // Subscription entries refuse with the honest explanation.
        val sub = client.post("/me/providers") {
            header(HttpHeaders.Authorization, auth())
            contentType(ContentType.Application.Json)
            setBody("""{"provider":"chatgpt-plus","apiKey":"whatever"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, sub.status)
        assertTrue(sub.bodyAsText().contains("subscription_not_connectable"), sub.bodyAsText())

        // Dry-run validation stores nothing.
        val dry = client.post("/me/providers/validate") {
            header(HttpHeaders.Authorization, auth())
            contentType(ContentType.Application.Json)
            setBody("""{"provider":"openai","apiKey":"sk-test-openai"}""")
        }
        assertEquals(HttpStatusCode.OK, dry.status, dry.bodyAsText())
        assertTrue(dry.bodyAsText().contains("\"valid\":true"), dry.bodyAsText())
        assertTrue(dry.bodyAsText().contains("\"stored\":false"), dry.bodyAsText())

        // Connect OpenAI with a preferred model; key masked, never returned.
        val created = client.post("/me/providers") {
            header(HttpHeaders.Authorization, auth())
            contentType(ContentType.Application.Json)
            setBody("""{"provider":"openai","apiKey":"sk-test-openai-1234","model":"gpt-4o"}""")
        }
        assertEquals(HttpStatusCode.Created, created.status, created.bodyAsText())
        val createdBody = created.bodyAsText()
        assertFalse(createdBody.contains("sk-test-openai-1234"), createdBody)
        assertTrue(createdBody.contains("\"status\":\"connected\""), createdBody)
        assertTrue(createdBody.contains("\"model\":\"gpt-4o\""), createdBody)
        val id = Regex(""""id":(\d+)""").find(createdBody)!!.groupValues[1]

        val status = client.get("/me/providers/status") { header(HttpHeaders.Authorization, auth()) }
        assertTrue(status.bodyAsText().contains("\"connected\":1"), status.bodyAsText())
        val one = client.get("/me/providers/$id") { header(HttpHeaders.Authorization, auth()) }
        assertEquals(HttpStatusCode.OK, one.status)
        val tested = client.post("/me/providers/$id/validate") {
            header(HttpHeaders.Authorization, auth())
            contentType(ContentType.Application.Json); setBody("{}")
        }
        assertEquals(HttpStatusCode.OK, tested.status, tested.bodyAsText())

        // Zen chat routes through the user's own OpenAI key/model first.
        val chat = client.post("/v1/chat/completions") {
            header(HttpHeaders.Authorization, auth())
            contentType(ContentType.Application.Json)
            setBody("""{"model":"auto","messages":[{"role":"user","content":"hi"}]}""")
        }
        assertEquals(HttpStatusCode.OK, chat.status, chat.bodyAsText())
        assertEquals("openai:gpt-4o", chat.headers["X-EasyDev-Model"])
        assertTrue(seen.any { it == "chat-host:api.openai.com" }, seen.toString())

        // Revoke removes the connection.
        val revoked = client.post("/me/providers/$id/revoke") {
            header(HttpHeaders.Authorization, auth())
            contentType(ContentType.Application.Json); setBody("{}")
        }
        assertEquals(HttpStatusCode.OK, revoked.status)
        val list = client.get("/me/providers") { header(HttpHeaders.Authorization, auth()) }
        assertTrue(list.bodyAsText().contains("\"providers\":[]"), list.bodyAsText())
    }

    @Test fun githubOAuthConnectAndSignIn() = testApplication {
        application { module(testConfig(engine = stubEngine(), githubOAuth = true)) }
        val access = register(client, "gh@test.co")

        // Connect flow: start -> authUrl with state -> callback stores provider.
        val start = client.post("/me/providers/github/oauth/start") {
            header(HttpHeaders.Authorization, "Bearer $access")
            contentType(ContentType.Application.Json); setBody("{}")
        }
        assertEquals(HttpStatusCode.OK, start.status, start.bodyAsText())
        val authUrl = extract(start.bodyAsText(), "authUrl")
        assertTrue(authUrl.contains("github.com/login/oauth/authorize"), authUrl)
        val state = Regex("""state=([^&"]+)""").find(authUrl)!!.groupValues[1]
        val callback = client.get("/me/providers/github/oauth/callback?code=abc&state=$state")
        assertEquals(HttpStatusCode.OK, callback.status, callback.bodyAsText())
        assertTrue(callback.bodyAsText().contains("GitHub connected"), callback.bodyAsText())

        val providers = client.get("/me/providers") {
            header(HttpHeaders.Authorization, "Bearer $access")
        }
        val providersBody = providers.bodyAsText()
        assertTrue(providersBody.contains("\"provider\":\"github\""), providersBody)
        assertTrue(providersBody.contains("\"authMethod\":\"oauth\""), providersBody)
        assertFalse(providersBody.contains("gho_test_token"), providersBody)

        // Sign-in flow: start -> callback parks one-time code -> exchange.
        val loginStart = client.post("/auth/oauth/github/start") {
            contentType(ContentType.Application.Json); setBody("{}")
        }
        assertEquals(HttpStatusCode.OK, loginStart.status, loginStart.bodyAsText())
        val loginState = Regex("""state=([^&"]+)""")
            .find(extract(loginStart.bodyAsText(), "authUrl"))!!.groupValues[1]
        val loginCallback = client.get("/auth/oauth/github/callback?code=xyz&state=$loginState")
        assertEquals(HttpStatusCode.OK, loginCallback.status, loginCallback.bodyAsText())
        val exchangeCode = Regex("""<code>([^<]+)</code>""")
            .find(loginCallback.bodyAsText())!!.groupValues[1]
        val exchanged = client.post("/auth/oauth/exchange") {
            contentType(ContentType.Application.Json)
            setBody("""{"code":"$exchangeCode"}""")
        }
        assertEquals(HttpStatusCode.OK, exchanged.status, exchanged.bodyAsText())
        assertTrue(exchanged.bodyAsText().contains("accessToken"), exchanged.bodyAsText())
        // One-time: replaying the code fails.
        val replay = client.post("/auth/oauth/exchange") {
            contentType(ContentType.Application.Json)
            setBody("""{"code":"$exchangeCode"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, replay.status)
    }

    @Test fun mediaGenerateAnalyzeAndLibrary() = testApplication {
        val seen = mutableListOf<String>()
        application {
            module(testConfig(
                env = mapOf("WHISPER_URL" to "http://whisper.stub/transcribe"),
                engine = stubEngine(seen),
            ))
        }
        val access = register(client, "media@test.co")
        fun auth() = "Bearer $access"

        // Validation first.
        val bad = client.post("/media/generate-image") {
            header(HttpHeaders.Authorization, auth())
            contentType(ContentType.Application.Json)
            setBody("""{"prompt":"","model":"flux"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, bad.status)
        val badModel = client.post("/media/generate-image") {
            header(HttpHeaders.Authorization, auth())
            contentType(ContentType.Application.Json)
            setBody("""{"prompt":"a cat","model":"nope"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, badModel.status)

        val generated = client.post("/media/generate-image") {
            header(HttpHeaders.Authorization, auth())
            contentType(ContentType.Application.Json)
            setBody("""{"prompt":"a cat astronaut","width":1024,"height":576,"model":"flux","seed":7}""")
        }
        assertEquals(HttpStatusCode.Created, generated.status, generated.bodyAsText())
        val genBody = generated.bodyAsText()
        assertTrue(genBody.contains("\"provider\":\"pollinations\""), genBody)
        assertTrue(seen.any { it.startsWith("pollinations:/prompt/a%20cat%20astronaut") }, seen.toString())
        val mediaId = extract(genBody, "id")

        val content = client.get("/media/$mediaId/content") { header(HttpHeaders.Authorization, auth()) }
        assertEquals(HttpStatusCode.OK, content.status)
        assertTrue(content.readBytes().contentEquals(pngBytes))
        // Other users / anonymous cannot read it.
        assertEquals(HttpStatusCode.Unauthorized, client.get("/media/$mediaId/content").status)

        // Typed image analysis: no vision configured -> honest warning, metadata.
        val analyzed = client.post("/media/analyze-image") {
            header(HttpHeaders.Authorization, auth())
            setBody(MultiPartFormDataContent(formData {
                append("file", pngBytes, Headers.build {
                    append(HttpHeaders.ContentType, "image/png")
                    append(HttpHeaders.ContentDisposition, "filename=\"x.png\"")
                })
            }))
        }
        assertEquals(HttpStatusCode.Created, analyzed.status, analyzed.bodyAsText())
        assertTrue(analyzed.bodyAsText().contains("\"kind\":\"image\""), analyzed.bodyAsText())
        assertTrue(analyzed.bodyAsText().contains("vision model not configured"), analyzed.bodyAsText())

        // Wrong kind for the typed endpoint is a 400.
        val wrongKind = client.post("/media/analyze-video") {
            header(HttpHeaders.Authorization, auth())
            setBody(MultiPartFormDataContent(formData {
                append("file", pngBytes, Headers.build {
                    append(HttpHeaders.ContentType, "image/png")
                    append(HttpHeaders.ContentDisposition, "filename=\"x.png\"")
                })
            }))
        }
        assertEquals(HttpStatusCode.BadRequest, wrongKind.status)

        // Voice analysis via local whisper stub.
        val voice = client.post("/media/analyze-voice") {
            header(HttpHeaders.Authorization, auth())
            setBody(MultiPartFormDataContent(formData {
                append("file", byteArrayOf(0x49, 0x44, 0x33, 1, 2, 3), Headers.build {
                    append(HttpHeaders.ContentType, "audio/mpeg")
                    append(HttpHeaders.ContentDisposition, "filename=\"v.mp3\"")
                })
                append("language", "fa")
            }))
        }
        assertEquals(HttpStatusCode.Created, voice.status, voice.bodyAsText())
        assertTrue(voice.bodyAsText().contains("سلام دنیا"), voice.bodyAsText())

        val library = client.get("/media") { header(HttpHeaders.Authorization, auth()) }
        assertTrue(library.bodyAsText().contains(mediaId), library.bodyAsText())
        val deleted = client.delete("/media/$mediaId") { header(HttpHeaders.Authorization, auth()) }
        assertEquals(HttpStatusCode.OK, deleted.status)
        assertEquals(
            HttpStatusCode.NotFound,
            client.get("/media/$mediaId") { header(HttpHeaders.Authorization, auth()) }.status,
        )
    }

    @Test fun chatSessionsShareExportForkUndoAndSettings() = testApplication {
        application { module(testConfig(engine = stubEngine())) }
        val access = register(client, "sessions@test.co")
        fun auth() = "Bearer $access"

        val created = client.post("/chat/sessions") {
            header(HttpHeaders.Authorization, auth())
            contentType(ContentType.Application.Json)
            setBody(
                """{"title":"Test chat","model":"auto","messages":[
                    {"role":"user","content":"hello"},
                    {"role":"assistant","content":"hi there"},
                    {"role":"user","content":"second"},
                    {"role":"assistant","content":"answer two"}]}""",
            )
        }
        assertEquals(HttpStatusCode.Created, created.status, created.bodyAsText())
        val sessionId = extract(created.bodyAsText(), "id")
        assertTrue(created.bodyAsText().contains("\"messageCount\":4"), created.bodyAsText())

        val appended = client.post("/chat/sessions/$sessionId/messages") {
            header(HttpHeaders.Authorization, auth())
            contentType(ContentType.Application.Json)
            setBody("""{"role":"user","content":"third"}""")
        }
        assertEquals(HttpStatusCode.Created, appended.status, appended.bodyAsText())
        assertTrue(appended.bodyAsText().contains("\"messageCount\":5"), appended.bodyAsText())

        // Fork up to index 1 keeps the first exchange only.
        val forked = client.post("/chat/sessions/$sessionId/fork") {
            header(HttpHeaders.Authorization, auth())
            contentType(ContentType.Application.Json)
            setBody("""{"upToIndex":1}""")
        }
        assertEquals(HttpStatusCode.Created, forked.status, forked.bodyAsText())
        assertTrue(forked.bodyAsText().contains("\"messageCount\":2"), forked.bodyAsText())
        assertTrue(forked.bodyAsText().contains("\"forkedFrom\":\"$sessionId\""), forked.bodyAsText())

        val exported = client.get("/chat/sessions/$sessionId/export?format=markdown") {
            header(HttpHeaders.Authorization, auth())
        }
        assertEquals(HttpStatusCode.OK, exported.status)
        assertTrue(exported.bodyAsText().contains("# Test chat"), exported.bodyAsText())
        assertTrue(exported.bodyAsText().contains("answer two"), exported.bodyAsText())

        // Share: public read with token, revoked link 404s.
        val shared = client.post("/chat/sessions/$sessionId/share") {
            header(HttpHeaders.Authorization, auth())
            contentType(ContentType.Application.Json); setBody("{}")
        }
        assertEquals(HttpStatusCode.OK, shared.status, shared.bodyAsText())
        val shareToken = extract(shared.bodyAsText(), "shareToken")
        val publicRead = client.get("/chat/shared/$shareToken")
        assertEquals(HttpStatusCode.OK, publicRead.status)
        assertTrue(publicRead.bodyAsText().contains("hello"), publicRead.bodyAsText())
        val unshared = client.delete("/chat/sessions/$sessionId/share") {
            header(HttpHeaders.Authorization, auth())
        }
        assertEquals(HttpStatusCode.OK, unshared.status)
        assertEquals(HttpStatusCode.NotFound, client.get("/chat/shared/$shareToken").status)

        // Undo removes the last user message (session ends with user "third").
        val undone = client.post("/chat/sessions/$sessionId/undo") {
            header(HttpHeaders.Authorization, auth())
            contentType(ContentType.Application.Json); setBody("{}")
        }
        assertEquals(HttpStatusCode.OK, undone.status, undone.bodyAsText())
        assertTrue(undone.bodyAsText().contains("\"removed\":1"), undone.bodyAsText())
        // Next undo removes the whole last exchange.
        val undone2 = client.post("/chat/sessions/$sessionId/undo") {
            header(HttpHeaders.Authorization, auth())
            contentType(ContentType.Application.Json); setBody("{}")
        }
        assertTrue(undone2.bodyAsText().contains("\"removed\":2"), undone2.bodyAsText())

        // Organized settings: defaults, merge, validation.
        val settings = client.get("/me/settings") { header(HttpHeaders.Authorization, auth()) }
        assertEquals(HttpStatusCode.OK, settings.status)
        assertTrue(settings.bodyAsText().contains("\"defaultModel\":\"auto\""), settings.bodyAsText())
        val updated = client.put("/me/settings") {
            header(HttpHeaders.Authorization, auth())
            contentType(ContentType.Application.Json)
            setBody("""{"settings":{"chat":{"defaultModel":"easydev-free-code"},"media":{"imageModel":"turbo"}}}""")
        }
        assertEquals(HttpStatusCode.OK, updated.status, updated.bodyAsText())
        assertTrue(updated.bodyAsText().contains("easydev-free-code"), updated.bodyAsText())
        assertTrue(updated.bodyAsText().contains("\"imageModel\":\"turbo\""), updated.bodyAsText())
        val section = client.put("/me/settings/connect") {
            header(HttpHeaders.Authorization, auth())
            contentType(ContentType.Application.Json)
            setBody("""{"preferOwnKey":false}""")
        }
        assertEquals(HttpStatusCode.OK, section.status, section.bodyAsText())
        val invalid = client.put("/me/settings") {
            header(HttpHeaders.Authorization, auth())
            contentType(ContentType.Application.Json)
            setBody("""{"settings":{"chat":{"nope":1}}}""")
        }
        assertEquals(HttpStatusCode.BadRequest, invalid.status)
    }

    @Test fun unitValidationHelpers() {
        val models = listOf("flux", "turbo")
        assertEquals(null, validateImagePrompt("a cat", 1024, 1024, "flux", models))
        assertTrue(validateImagePrompt("", 1024, 1024, "flux", models) != null)
        assertTrue(validateImagePrompt("a cat", 10, 1024, "flux", models) != null)
        assertTrue(validateImagePrompt("a cat", 1024, 1024, "nope", models) != null)

        val (merged, error) = mergeSettingsSection(
            "chat", null,
            kotlinx.serialization.json.Json.parseToJsonElement(
                """{"defaultModel":"auto","streaming":false}""",
            ).let { it as kotlinx.serialization.json.JsonObject },
        )
        assertEquals(null, error)
        assertTrue(merged.toString().contains("\"streaming\":false"), merged.toString())
        val (_, badError) = mergeSettingsSection(
            "chat", null,
            kotlinx.serialization.json.Json.parseToJsonElement(
                """{"streaming":"yes"}""",
            ).let { it as kotlinx.serialization.json.JsonObject },
        )
        assertTrue(badError != null)
    }
}
