package com.easydev.companion

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.headersOf
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TeamTest {
    private fun stubEngine(seenHosts: MutableList<String> = mutableListOf()): MockEngine =
        MockEngine { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/chat/completions") -> {
                    seenHosts += request.url.host
                    respond(
                        """{"id":"x","model":"stub","choices":[{"message":{"role":"assistant","content":"پاسخ تست از مدل"},"finish_reason":"stop"}],"usage":{"prompt_tokens":5,"completion_tokens":7}}""",
                        HttpStatusCode.OK,
                        headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
                else -> respond("""{"error":"not found"}""", HttpStatusCode.NotFound)
            }
        }

    private fun testConfig(
        engine: MockEngine,
        env: Map<String, String> = mapOf("GROQ_API_KEYS" to "test-key"),
    ): AppConfig {
        val dir = Files.createTempDirectory("companion-team-test").toFile()
        return AppConfig(
            port = 0, jwtSecret = "test-jwt-secret", encryptionKey = "test-encryption-key",
            dbPath = File(dir, "test.db").absolutePath,
            env = env, zenQuotaRequestsPerMinute = 100, testHttpEngine = engine,
        )
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
    private fun JsonObject.arr(key: String): List<JsonObject> =
        (this[key] as? JsonArray)?.map { it.jsonObject } ?: emptyList()
    private suspend fun HttpResponse.json(): JsonObject =
        Json.parseToJsonElement(bodyAsText()).jsonObject

    private suspend fun ApplicationTestBuilder.register(email: String): String {
        val resp = client.post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"$email","password":"password123","name":"Test"}""")
        }
        assertEquals(HttpStatusCode.Created, resp.status, resp.bodyAsText())
        return resp.json().str("accessToken")!!
    }
    private suspend fun ApplicationTestBuilder.team(token: String): JsonObject {
        val resp = client.get("/team") { header(HttpHeaders.Authorization, "Bearer $token") }
        assertEquals(HttpStatusCode.OK, resp.status, resp.bodyAsText())
        return resp.json()
    }
    private suspend fun ApplicationTestBuilder.postJson(
        token: String, path: String, body: String,
    ): HttpResponse = client.post(path) {
        header(HttpHeaders.Authorization, "Bearer $token")
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    @Test fun bootstrapSeedsBotsAppsAndIsolation() = testApplication {
        application { module(testConfig(stubEngine())) }
        assertEquals(HttpStatusCode.Unauthorized, client.get("/team").status)

        val token = register("team1@test.co")
        val boot = team(token)
        val bots = boot.arr("bots")
        assertEquals(
            listOf("Chief of Staff", "Coder", "Researcher", "Writer"),
            bots.map { it.str("name") }.sortedBy { listOf("Chief of Staff", "Coder", "Researcher", "Writer").indexOf(it) },
        )
        assertEquals(4, bots.size)
        assertTrue(bots.all { it.str("approvalLevel") == "ask" && it.str("computer") == "server" })
        assertEquals(
            setOf("gmail", "slack", "github", "notion", "linear", "composio", "mcp"),
            boot.arr("apps").map { it.str("id") }.toSet(),
        )
        assertTrue(boot.arr("channels").isEmpty() && boot.arr("triggers").isEmpty())
        // Second GET does not reseed duplicates.
        assertEquals(4, team(token).arr("bots").size)

        // Isolation: another user cannot see or touch the first user's bot.
        val other = register("team2@test.co")
        val coderId = bots.first { it.str("name") == "Coder" }.str("id")!!
        assertEquals(
            HttpStatusCode.NotFound,
            client.get("/team/bots/$coderId") { header(HttpHeaders.Authorization, "Bearer $other") }.status,
        )
        assertEquals(
            HttpStatusCode.NotFound,
            client.get("/team/bots/$coderId/messages") { header(HttpHeaders.Authorization, "Bearer $other") }.status,
        )
        val otherBots = team(other).arr("bots")
        assertEquals(4, otherBots.size)
        assertTrue(otherBots.none { it.str("id") == coderId })

        // Validation.
        val bad = postJson(token, "/team/bots", """{"name":"X","approvalLevel":"yolo"}""")
        assertEquals(HttpStatusCode.BadRequest, bad.status)
        val noName = postJson(token, "/team/bots", """{"role":"x"}""")
        assertEquals(HttpStatusCode.BadRequest, noName.status)
    }

    @Test fun botCrudDuplicateChatMemoryAndSearch() = testApplication {
        application { module(testConfig(stubEngine())) }
        val token = register("crud@test.co")
        team(token)
        val created = postJson(
            token, "/team/bots",
            """{"name":"Helper","emoji":"🛠️","role":"دستیار","model":"auto","pinned":true}""",
        )
        assertEquals(HttpStatusCode.Created, created.status, created.bodyAsText())
        val bot = created.json()
        val id = bot.str("id")!!
        assertEquals("🛠️", bot.str("emoji"))

        val patched = client.patch("/team/bots/$id") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"role":"دستیار ارشد","hidden":true}""")
        }
        assertEquals(HttpStatusCode.OK, patched.status)
        assertEquals("دستیار ارشد", patched.json().str("role"))

        val dup = postJson(token, "/team/bots/$id/duplicate", "{}")
        assertEquals(HttpStatusCode.Created, dup.status)
        val dupId = dup.json().str("id")!!
        assertTrue(dupId != id)

        // Chat goes through the Zen pool (stub provider) and appends memory.
        val chat = postJson(token, "/team/bots/$id/messages", """{"content":"سلام، یه نکته‌ی مهم یادت بمونه"}""")
        assertEquals(HttpStatusCode.OK, chat.status, chat.bodyAsText())
        val messages = chat.json().arr("messages")
        assertEquals(2, messages.size)
        assertEquals("user", messages[0].str("role"))
        assertTrue(messages[1].str("content")!!.contains("پاسخ تست"))

        val memory = client.get("/team/bots/$id/memory") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }.json()
        assertTrue(memory.str("memory")!!.contains("نکته‌ی مهم"))

        val putMemory = client.put("/team/bots/$id/memory") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"memory":"کاربر چای دوست دارد"}""")
        }
        assertEquals(HttpStatusCode.OK, putMemory.status)
        assertEquals("کاربر چای دوست دارد", putMemory.json().str("memory"))

        val history = client.get("/team/bots/$id/messages") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }.json().arr("messages")
        assertEquals(2, history.size)

        val search = client.get("/team/search?q=چای") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }.json()
        assertTrue(search.arr("results").any { it.str("type") == "bot" && it.str("id") == id })

        val deleted = client.delete("/team/bots/$dupId") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.OK, deleted.status)
        assertEquals(
            HttpStatusCode.NotFound,
            client.get("/team/bots/$dupId") { header(HttpHeaders.Authorization, "Bearer $token") }.status,
        )
    }

    @Test fun channelRespondersAutoMentionLead() = testApplication {
        application { module(testConfig(stubEngine())) }
        val token = register("chan@test.co")
        val bots = team(token).arr("bots")
        val coder = bots.first { it.str("name") == "Coder" }.str("id")!!
        val writer = bots.first { it.str("name") == "Writer" }.str("id")!!

        val badMember = postJson(
            token, "/team/channels",
            """{"name":"bad","memberIds":["nope"]}""",
        )
        assertEquals(HttpStatusCode.BadRequest, badMember.status)

        val channel = postJson(
            token, "/team/channels",
            """{"name":"تیم","memberIds":["$coder","$writer"],"responder":"auto","leadBotId":"$writer"}""",
        )
        assertEquals(HttpStatusCode.Created, channel.status, channel.bodyAsText())
        val channelId = channel.json().str("id")!!

        // Auto: a coding question routes to Coder despite Writer being lead.
        val auto = postJson(token, "/team/channels/$channelId/messages", """{"content":"این کد باگ داره، debug کن"}""")
        assertEquals(HttpStatusCode.OK, auto.status, auto.bodyAsText())
        assertEquals(coder, auto.json().str("responderBotId"))

        // Mention overrides.
        val mention = postJson(token, "/team/channels/$channelId/messages", """{"content":"@Writer یه کپشن بنویس"}""")
        assertEquals(writer, mention.json().str("responderBotId"))
        assertEquals("Writer", mention.json().arr("messages")[1].str("authorName"))

        // Mention mode without a mention: nobody answers.
        val patch = client.patch("/team/channels/$channelId") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"responder":"mention"}""")
        }
        assertEquals(HttpStatusCode.OK, patch.status)
        val silent = postJson(token, "/team/channels/$channelId/messages", """{"content":"سلام همه"}""")
        assertEquals(1, silent.json().arr("messages").size)
        assertNull(silent.json().str("responderBotId"))
    }

    @Test fun approvalsComputerAndTraversal() = testApplication {
        application { module(testConfig(stubEngine())) }
        val token = register("appr@test.co")
        val coder = team(token).arr("bots").first { it.str("name") == "Coder" }.str("id")!!

        // /run with approvalLevel=ask creates a pending approval, no execution.
        val runChat = postJson(token, "/team/bots/$coder/messages", """{"content":"/run echo hello-team"}""")
        assertEquals(HttpStatusCode.OK, runChat.status, runChat.bodyAsText())
        val approval = runChat.json()["approval"]!!.jsonObject
        assertEquals("pending", approval.str("status"))
        assertEquals("run", approval.str("kind"))
        val approvalId = approval.str("id")!!

        val denied = postJson(token, "/team/approvals/$approvalId/decide", """{"decision":"deny"}""")
        assertEquals("denied", denied.json()["approval"]!!.jsonObject.str("status"))
        val again = postJson(token, "/team/approvals/$approvalId/decide", """{"decision":"allow"}""")
        assertEquals(HttpStatusCode.Conflict, again.status)

        // /write approved -> file lands in the bot workspace.
        val writeChat = postJson(
            token, "/team/bots/$coder/messages",
            buildJsonObject { put("content", "/write notes/a.txt\nسلام فایل") }.toString(),
        )
        val writeApproval = writeChat.json()["approval"]!!.jsonObject.str("id")!!
        val allowed = postJson(token, "/team/approvals/$writeApproval/decide", """{"decision":"allow"}""")
        assertEquals(HttpStatusCode.OK, allowed.status, allowed.bodyAsText())
        assertEquals("executed", allowed.json()["approval"]!!.jsonObject.str("status"))
        assertTrue(allowed.json()["message"]!!.jsonObject.str("content")!!.contains("notes/a.txt"))

        val computer = client.get("/team/bots/$coder/computer") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }.json()
        assertEquals("ready", computer.str("status"))
        assertTrue(computer.arr("files").any { it.str("path") == "notes" })

        // Traversal is rejected before any approval is created.
        val escape = postJson(
            token, "/team/bots/$coder/messages",
            buildJsonObject { put("content", "/write ../evil.txt\nx") }.toString(),
        )
        assertEquals(HttpStatusCode.BadRequest, escape.status)

        // Terminal endpoint: ask -> 202 approval; full -> executes directly.
        val termAsk = postJson(token, "/team/bots/$coder/computer/terminal", """{"command":"echo hi"}""")
        assertEquals(HttpStatusCode.Accepted, termAsk.status)
        assertNotNull(termAsk.json()["approval"])
        client.patch("/team/bots/$coder") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"approvalLevel":"full"}""")
        }
        val termFull = postJson(token, "/team/bots/$coder/computer/terminal", """{"command":"echo hello-full"}""")
        assertEquals(HttpStatusCode.OK, termFull.status, termFull.bodyAsText())
        assertTrue(termFull.json().str("output")!!.contains("hello-full"))

        // Full bot /run executes immediately.
        val fullRun = postJson(token, "/team/bots/$coder/messages", """{"content":"/run echo direct-run"}""")
        assertTrue(fullRun.json().arr("messages")[1].str("content")!!.contains("direct-run"))
    }

    @Test fun triggersWebhookEnginesAndApps() = testApplication {
        val hosts = mutableListOf<String>()
        application { module(testConfig(stubEngine(hosts))) }
        val token = register("trig@test.co")
        val bots = team(token).arr("bots")
        val coder = bots.first { it.str("name") == "Coder" }.str("id")!!

        // Webhook trigger: secret shown once at creation only.
        val created = postJson(
            token, "/team/triggers",
            """{"botId":"$coder","name":"هوک","kind":"webhook","prompt":"رویداد را خلاصه کن"}""",
        )
        assertEquals(HttpStatusCode.Created, created.status, created.bodyAsText())
        val trigger = created.json()
        val triggerId = trigger.str("id")!!
        val secret = trigger.str("webhookSecret")
        assertNotNull(secret)
        assertFalse(team(token).arr("triggers").first().toString().contains(secret))

        val wrong = client.post("/team/hooks/$triggerId") {
            header("X-EasyDev-Secret", "wrong")
            contentType(ContentType.Application.Json)
            setBody("""{"message":"hi"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, wrong.status)
        val hook = client.post("/team/hooks/$triggerId") {
            header("X-EasyDev-Secret", secret)
            contentType(ContentType.Application.Json)
            setBody("""{"message":"رویداد جدید"}""")
        }
        assertEquals(HttpStatusCode.OK, hook.status, hook.bodyAsText())
        assertEquals("completed", hook.json()["run"]!!.jsonObject.str("status"))
        assertTrue(team(token).arr("runs").isNotEmpty())

        // Schedule trigger pause/resume + manual run.
        val sched = postJson(
            token, "/team/triggers",
            """{"botId":"$coder","name":"روزانه","kind":"schedule","prompt":"گزارش بده","time":"09:00","weekdays":[1,2,3]}""",
        )
        assertEquals(HttpStatusCode.Created, sched.status, sched.bodyAsText())
        val schedId = sched.json().str("id")!!
        assertNotNull(sched.json().str("nextRunAt") ?: sched.json()["nextRunAt"]?.jsonPrimitive?.contentOrNull)
        val paused = postJson(token, "/team/triggers/$schedId/pause", "{}")
        assertEquals("false", paused.json()["enabled"]?.jsonPrimitive?.contentOrNull)
        val resumed = postJson(token, "/team/triggers/$schedId/resume", "{}")
        assertEquals("true", resumed.json()["enabled"]?.jsonPrimitive?.contentOrNull)
        val manual = postJson(token, "/team/triggers/$schedId/run", "{}")
        assertEquals("completed", manual.json()["run"]!!.jsonObject.str("status"))

        val badSched = postJson(
            token, "/team/triggers",
            """{"botId":"$coder","name":"x","kind":"schedule","prompt":"y"}""",
        )
        assertEquals(HttpStatusCode.BadRequest, badSched.status)

        // Engine: key encrypted + never returned; private endpoint rejected.
        val engine = postJson(
            token, "/team/engines",
            """{"name":"Mine","kind":"openai","endpoint":"https://example.test/v1","model":"m1","apiKey":"sk-secret-123"}""",
        )
        assertEquals(HttpStatusCode.Created, engine.status, engine.bodyAsText())
        assertFalse(engine.bodyAsText().contains("sk-secret-123"))
        assertEquals("true", engine.json()["hasKey"]?.jsonPrimitive?.contentOrNull)
        val engineId = engine.json().str("id")!!
        val badEngine = postJson(
            token, "/team/engines",
            """{"name":"Bad","kind":"openai","endpoint":"https://192.168.1.5/v1","model":"m"}""",
        )
        assertEquals(HttpStatusCode.BadRequest, badEngine.status)

        // Bot wired to the engine chats through its endpoint.
        val bot = postJson(
            token, "/team/bots",
            """{"name":"EngineBot","engine":"openai","engineId":"$engineId","model":"m1"}""",
        )
        val engineBotId = bot.json().str("id")!!
        val chat = postJson(token, "/team/bots/$engineBotId/messages", """{"content":"سلام"}""")
        assertEquals(HttpStatusCode.OK, chat.status, chat.bodyAsText())
        assertTrue(hosts.contains("example.test"), "hosts=$hosts")

        // Apps: api-key connect stores encrypted, never echoes; gmail OAuth
        // is honestly 501 when the server has no Google client secret.
        val slack = postJson(token, "/team/apps/slack/connect", """{"apiKey":"xoxb-secret"}""")
        assertEquals(HttpStatusCode.OK, slack.status, slack.bodyAsText())
        assertFalse(slack.bodyAsText().contains("xoxb-secret"))
        assertEquals(
            "true",
            slack.json()["app"]!!.jsonObject["connected"]?.jsonPrimitive?.contentOrNull,
        )
        val gmail = postJson(token, "/team/apps/gmail/connect", "{}")
        assertEquals(HttpStatusCode.NotImplemented, gmail.status)
        val notion = postJson(token, "/team/apps/notion/connect", "{}")
        assertEquals(HttpStatusCode.BadRequest, notion.status)
    }

    @Test fun exportImportRoundTripAndYaml() = testApplication {
        application { module(testConfig(stubEngine())) }
        val token = register("exp@test.co")
        val bots = team(token).arr("bots")
        val coder = bots.first { it.str("name") == "Coder" }.str("id")!!
        postJson(
            token, "/team/triggers",
            """{"botId":"$coder","name":"روتین تست","kind":"webhook","prompt":"انجام بده"}""",
        )
        val export = client.get("/team/export") { header(HttpHeaders.Authorization, "Bearer $token") }
        assertEquals(HttpStatusCode.OK, export.status)
        val markdown = export.bodyAsText()
        assertTrue(markdown.contains("## Bot: Coder"))
        assertTrue(markdown.contains("## Routine: روتین تست"))
        assertFalse(markdown.contains("webhookSecret"))

        // Import into a fresh user: bots arrive, routine imports paused.
        val other = register("imp@test.co")
        team(other)
        val imported = postJson(
            other, "/team/import",
            buildJsonObject { put("markdown", markdown) }.toString(),
        )
        assertEquals(HttpStatusCode.Created, imported.status, imported.bodyAsText())
        val counts = imported.json()["imported"]!!.jsonObject
        assertEquals("4", counts["bots"]?.jsonPrimitive?.contentOrNull)
        assertEquals("1", counts["triggers"]?.jsonPrimitive?.contentOrNull)
        val boot = team(other)
        val routine = boot.arr("triggers").first { it.str("name") == "روتین تست" }
        assertEquals("false", routine["enabled"]?.jsonPrimitive?.contentOrNull)
        assertNull(routine.str("webhookSecret"))

        // Simple YAML-ish bots.
        val yaml = """
            - name: YamlBot
              role: دستیار یامل
              model: auto
              instructions: کوتاه جواب بده
        """.trimIndent()
        val yamlImport = postJson(
            other, "/team/import",
            buildJsonObject { put("markdown", yaml) }.toString(),
        )
        assertEquals(HttpStatusCode.Created, yamlImport.status, yamlImport.bodyAsText())
        assertTrue(team(other).arr("bots").any { it.str("name") == "YamlBot" })
    }

    @Test fun schedulerRunsDueTrigger() = testApplication {
        val config = testConfig(
            stubEngine(),
            env = mapOf(
                "GROQ_API_KEYS" to "test-key",
                "TEAM_SCHEDULER_INTERVAL_MS" to "200",
            ),
        )
        application { module(config) }
        val token = register("sched@test.co")
        val coder = team(token).arr("bots").first { it.str("name") == "Coder" }.str("id")!!
        val created = postJson(
            token, "/team/triggers",
            """{"botId":"$coder","name":"زمان‌بندی","kind":"schedule","prompt":"الان اجرا شو","intervalMinutes":60}""",
        )
        val triggerId = created.json().str("id")!!
        // Force it due in the DB; the scheduler coroutine should claim + run it.
        Db(config.dbPath).use { db ->
            db.withConn { conn ->
                conn.prepareStatement("UPDATE team_triggers SET next_run_at=? WHERE id=?").use { ps ->
                    ps.setLong(1, System.currentTimeMillis() - 1000)
                    ps.setString(2, triggerId)
                    ps.executeUpdate()
                }
            }
        }
        var completed = false
        for (attempt in 1..50) {
            if (team(token).arr("runs").any { it.str("status") == "completed" }) {
                completed = true
                break
            }
            delay(200)
        }
        assertTrue(completed, "scheduler did not complete the due trigger")
    }

    @Test fun pureHelpers() {
        val now = 1_700_000_000_000L
        assertEquals(now + 30 * 60_000L, nextTeamRunAt("schedule", 30, emptyList(), null, now))
        assertNull(nextTeamRunAt("webhook", 30, emptyList(), null, now))
        assertNull(nextTeamRunAt("schedule", null, emptyList(), null, now))
        val daily = nextTeamRunAt("schedule", null, listOf(1), "09:00", now)
        assertNotNull(daily)
        assertTrue(daily > now)
        // Weekday of the computed run (Tehran) is Monday (ISO 1).
        val dow = java.time.Instant.ofEpochMilli(daily).atZone(ZoneIdTehran).dayOfWeek.value
        assertEquals(1, dow)

        val sandbox = Files.createTempDirectory("team-sandbox").toFile()
        assertNotNull(resolveSandboxPath(sandbox, "a/b.txt"))
        assertNull(resolveSandboxPath(sandbox, "../evil.txt"))
        assertNull(resolveSandboxPath(sandbox, "/etc/passwd"))

        val sections = parseTeamImport("- name: Solo\n  role: helper\n")
        assertEquals(1, sections.size)
        assertEquals("Solo", sections[0].title)
    }

    private companion object {
        val ZoneIdTehran: java.time.ZoneId = java.time.ZoneId.of("Asia/Tehran")
    }
}
