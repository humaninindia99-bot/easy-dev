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
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Regression: a brand-new account saw the previous account's coding
 * sessions, because the hosted easydev server is shared and its
 * sessions are global upstream. The proxy must scope them per user.
 */
class SessionIsolationTest {
    @Test
    fun newAccountDoesNotSeeOtherAccountsCodingSessions() = testApplication {
        // Stateful stub of the shared hosted easydev server.
        val upstreamSessions = mutableListOf<String>()
        var counter = 0
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            when {
                path == "/session" && request.method.value == "POST" -> {
                    val id = "ses-${++counter}"
                    upstreamSessions += id
                    respond("""{"id":"$id","title":"t$counter"}""", HttpStatusCode.Created, json)
                }
                path == "/session" -> respond(
                    upstreamSessions.joinToString(",", "[", "]") { """{"id":"$it","title":"x"}""" },
                    HttpStatusCode.OK, json,
                )
                path.startsWith("/session/") -> {
                    val id = path.removePrefix("/session/")
                    if (id in upstreamSessions) respond("""{"id":"$id"}""", HttpStatusCode.OK, json)
                    else respond("""{"error":"not found"}""", HttpStatusCode.NotFound, json)
                }
                else -> respond("""{"ok":true}""", HttpStatusCode.OK, json)
            }
        }
        val dir = Files.createTempDirectory("session-isolation-test").toFile()
        application {
            module(
                AppConfig(
                    port = 0, jwtSecret = "test-jwt-secret", encryptionKey = "test-encryption-key",
                    dbPath = File(dir, "test.db").absolutePath,
                    defaultEasydevUrl = "http://hosted.stub",
                    testHttpEngine = engine,
                )
            )
        }

        suspend fun register(email: String): Pair<String, Long> {
            val res = client.post("/auth/register") {
                contentType(ContentType.Application.Json)
                setBody("""{"email":"$email","password":"password123"}""")
            }
            assertEquals(HttpStatusCode.Created, res.status)
            val token = Regex(""""accessToken"\s*:\s*"([^"]+)"""")
                .find(res.bodyAsText())!!.groupValues[1]
            val servers = client.get("/servers") { header(HttpHeaders.Authorization, "Bearer $token") }
            val serverId = Regex(""""id"\s*:\s*(\d+)""")
                .find(servers.bodyAsText())!!.groupValues[1].toLong()
            return token to serverId
        }

        val (tokenA, serverA) = register("a@test.co")
        val created = client.post("/proxy/$serverA/session") {
            header(HttpHeaders.Authorization, "Bearer $tokenA")
            contentType(ContentType.Application.Json); setBody("{}")
        }
        assertEquals(HttpStatusCode.Created, created.status)
        val sessionA = Regex(""""id"\s*:\s*"([^"]+)"""")
            .find(created.bodyAsText())!!.groupValues[1]

        // Brand-new account B: empty list, and A's session is a 404.
        val (tokenB, serverB) = register("b@test.co")
        val listB = client.get("/proxy/$serverB/session") {
            header(HttpHeaders.Authorization, "Bearer $tokenB")
        }
        assertEquals("[]", listB.bodyAsText().trim())
        val peekB = client.get("/proxy/$serverB/session/$sessionA") {
            header(HttpHeaders.Authorization, "Bearer $tokenB")
        }
        assertEquals(HttpStatusCode.NotFound, peekB.status)

        // A still sees exactly its own session; B's own stays separate.
        val listA = client.get("/proxy/$serverA/session") {
            header(HttpHeaders.Authorization, "Bearer $tokenA")
        }.bodyAsText()
        assertTrue(sessionA in listA)
        client.post("/proxy/$serverB/session") {
            header(HttpHeaders.Authorization, "Bearer $tokenB")
            contentType(ContentType.Application.Json); setBody("{}")
        }
        val listAAfter = client.get("/proxy/$serverA/session") {
            header(HttpHeaders.Authorization, "Bearer $tokenA")
        }.bodyAsText()
        assertFalse("ses-2" in listAAfter)
        val listBAfter = client.get("/proxy/$serverB/session") {
            header(HttpHeaders.Authorization, "Bearer $tokenB")
        }.bodyAsText()
        assertTrue("ses-2" in listBAfter && sessionA !in listBAfter)

        // Global-workspace routes are blocked on the shared hosted server:
        // files/git/config/shell/stats/acp belong to no single account.
        for (route in listOf("file/tree", "git/status", "config", "stats", "command")) {
            val res = client.get("/proxy/$serverB/$route") {
                header(HttpHeaders.Authorization, "Bearer $tokenB")
            }
            assertEquals(HttpStatusCode.Forbidden, res.status, route)
        }
        val term = client.post("/proxy/$serverB/terminal/exec") {
            header(HttpHeaders.Authorization, "Bearer $tokenB")
            contentType(ContentType.Application.Json); setBody("""{"command":"ls"}""")
        }
        assertEquals(HttpStatusCode.Forbidden, term.status)
        // Answering someone else's (or a fake) permission prompt: 404.
        val perm = client.post("/proxy/$serverB/permission/perm_fake") {
            header(HttpHeaders.Authorization, "Bearer $tokenB")
            contentType(ContentType.Application.Json); setBody("""{"reply":"once"}""")
        }
        assertEquals(HttpStatusCode.NotFound, perm.status)
    }
}
