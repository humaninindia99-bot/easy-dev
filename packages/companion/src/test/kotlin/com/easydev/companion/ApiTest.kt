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
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ApiTest {
    private fun testConfig(): AppConfig {
        val dir = Files.createTempDirectory("companion-test").toFile()
        return AppConfig(
            port = 0, jwtSecret = "test-jwt-secret", encryptionKey = "test-encryption-key",
            dbPath = File(dir, "test.db").absolutePath,
        )
    }

    private fun extract(json: String, field: String): String =
        Regex(""""$field"\s*:\s*"([^"]+)"""").find(json)?.groupValues?.get(1)
            ?: error("field $field not in $json")

    @Test fun healthRegisterLoginMeServersAndProxy() = testApplication {
        // fake easydev server upstream for the proxy test
        var seenAuth: String? = null
        val upstream = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        upstream.createContext("/health") { exchange ->
            seenAuth = exchange.requestHeaders.getFirst("Authorization")
            val body = """{"ok":true,"version":"0.1.0"}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        upstream.start()
        try {
            application { module(testConfig()) }

            val health = client.get("/health")
            assertEquals(HttpStatusCode.OK, health.status)
            assertTrue(health.bodyAsText().contains(""""ok":true"""))

            // website is served as HTML at /
            val home = client.get("/")
            assertEquals(HttpStatusCode.OK, home.status)
            val homeBody = home.bodyAsText()
            assertTrue(homeBody.contains("easydev"))
            // landing carries the copyable CLI install command
            assertTrue(homeBody.contains("curl -fsSL https://easy-dev.aivern.online/install.sh | bash"))

            // CLI installer script
            val install = client.get("/install.sh")
            assertEquals(HttpStatusCode.OK, install.status)
            assertTrue(
                install.headers[HttpHeaders.ContentType]?.contains("text/x-shellscript") == true,
                "install.sh content-type: ${install.headers[HttpHeaders.ContentType]}",
            )
            val installBody = install.bodyAsText()
            assertTrue(installBody.startsWith("#!/usr/bin/env bash"))
            assertTrue(installBody.contains("bun.sh/install"))
            assertTrue(installBody.contains("github.com/\$REPO/archive/refs/heads/\$REF.tar.gz"))
            assertTrue(installBody.contains(".local/bin"))

            // validation + register
            val bad = client.post("/auth/register") {
                contentType(ContentType.Application.Json)
                setBody("""{"email":"nope","password":"short"}""")
            }
            assertEquals(HttpStatusCode.BadRequest, bad.status)

            val register = client.post("/auth/register") {
                contentType(ContentType.Application.Json)
                setBody("""{"email":"User@Test.co","password":"password123","name":"Test"}""")
            }
            assertEquals(HttpStatusCode.Created, register.status)
            val registerBody = register.bodyAsText()
            val access = extract(registerBody, "accessToken")
            val refresh = extract(registerBody, "refreshToken")

            val duplicate = client.post("/auth/register") {
                contentType(ContentType.Application.Json)
                setBody("""{"email":"user@test.co","password":"password123"}""")
            }
            assertEquals(HttpStatusCode.Conflict, duplicate.status)

            val wrongLogin = client.post("/auth/login") {
                contentType(ContentType.Application.Json)
                setBody("""{"email":"user@test.co","password":"wrong-password"}""")
            }
            assertEquals(HttpStatusCode.Unauthorized, wrongLogin.status)

            // /me requires auth
            assertEquals(HttpStatusCode.Unauthorized, client.get("/me").status)
            val me = client.get("/me") { header(HttpHeaders.Authorization, "Bearer $access") }
            assertEquals(HttpStatusCode.OK, me.status)
            assertTrue(me.bodyAsText().contains("user@test.co"))

            // save a server with a token; token must never come back
            val upstreamUrl = "http://127.0.0.1:${upstream.address.port}"
            val created = client.post("/servers") {
                header(HttpHeaders.Authorization, "Bearer $access")
                contentType(ContentType.Application.Json)
                setBody("""{"name":"mine","url":"$upstreamUrl","token":"s3cret-token"}""")
            }
            assertEquals(HttpStatusCode.Created, created.status)
            val createdBody = created.bodyAsText()
            assertFalse(createdBody.contains("s3cret-token"))
            assertTrue(createdBody.contains(""""hasToken":true"""))
            val serverId = Regex(""""id"\s*:\s*(\d+)""").find(createdBody)!!.groupValues[1]

            val list = client.get("/servers") { header(HttpHeaders.Authorization, "Bearer $access") }
            assertTrue(list.bodyAsText().contains("mine"))

            // proxy forwards with the stored token
            val proxied = client.get("/proxy/$serverId/health") {
                header(HttpHeaders.Authorization, "Bearer $access")
                header(HttpHeaders.Accept, "application/json")
            }
            assertEquals(HttpStatusCode.OK, proxied.status)
            assertTrue(proxied.bodyAsText().contains(""""ok":true"""))
            assertEquals("Bearer s3cret-token", seenAuth)

            // refresh rotates; old refresh token is revoked
            val refreshed = client.post("/auth/refresh") {
                contentType(ContentType.Application.Json)
                setBody("""{"refreshToken":"$refresh"}""")
            }
            assertEquals(HttpStatusCode.OK, refreshed.status)
            val newRefresh = extract(refreshed.bodyAsText(), "refreshToken")
            val reuse = client.post("/auth/refresh") {
                contentType(ContentType.Application.Json)
                setBody("""{"refreshToken":"$refresh"}""")
            }
            assertEquals(HttpStatusCode.Unauthorized, reuse.status)

            // logout revokes
            val logout = client.post("/auth/logout") {
                contentType(ContentType.Application.Json)
                setBody("""{"refreshToken":"$newRefresh"}""")
            }
            assertEquals(HttpStatusCode.OK, logout.status)
            val afterLogout = client.post("/auth/refresh") {
                contentType(ContentType.Application.Json)
                setBody("""{"refreshToken":"$newRefresh"}""")
            }
            assertEquals(HttpStatusCode.Unauthorized, afterLogout.status)

            // delete server
            val deleted = client.delete("/servers/$serverId") {
                header(HttpHeaders.Authorization, "Bearer $access")
            }
            assertEquals(HttpStatusCode.OK, deleted.status)
            val gone = client.get("/servers/$serverId") { header(HttpHeaders.Authorization, "Bearer $access") }
            assertEquals(HttpStatusCode.NotFound, gone.status)
        } finally {
            upstream.stop(0)
        }
    }
}
