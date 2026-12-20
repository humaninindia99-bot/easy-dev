package com.easydev.companion

import com.sun.net.httpserver.HttpServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.prepareGet
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Real Netty server tests: graceful shutdown and SSE disconnect handling. */
class ServerIntegrationTest {
    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    private fun config(): AppConfig {
        val dir = Files.createTempDirectory("companion-integration-test").toFile()
        return AppConfig(
            port = 0, jwtSecret = "test-jwt-secret", encryptionKey = "test-encryption-key",
            dbPath = File(dir, "test.db").absolutePath,
            sseHeartbeatMs = 500,
        )
    }

    private fun extract(json: String, field: String): String =
        Regex(""""$field"\s*:\s*"([^"]+)"""").find(json)?.groupValues?.get(1)
            ?: error("field $field not in $json")

    private suspend fun registerAndServer(client: HttpClient, base: String, upstreamPort: Int): Pair<String, String> {
        val register = client.post("$base/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"int@test.co","password":"password123"}""")
        }
        val access = extract(register.bodyAsText(), "accessToken")
        val created = client.post("$base/servers") {
            header(HttpHeaders.Authorization, "Bearer $access")
            contentType(ContentType.Application.Json)
            setBody("""{"name":"up","url":"http://127.0.0.1:$upstreamPort"}""")
        }
        val serverId = Regex(""""id"\s*:\s*(\d+)""").find(created.bodyAsText())!!.groupValues[1]
        return access to serverId
    }

    private fun testClient(): HttpClient = HttpClient(CIO) {
        install(HttpTimeout) {
            connectTimeoutMillis = 5_000
            requestTimeoutMillis = 30_000
            socketTimeoutMillis = 30_000
        }
    }

    @Test fun gracefulShutdownDrainsInFlightRequest() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val upstream = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        upstream.createContext("/slow") { exchange ->
            entered.countDown()
            release.await(15, TimeUnit.SECONDS)
            val body = """{"ok":true,"slow":true}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            runCatching {
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
        }
        upstream.start()
        val port = freePort()
        val server = embeddedServer(Netty, port = port, host = "127.0.0.1") { module(config()) }
        server.start(wait = false)
        val client = testClient()
        try {
            val base = "http://127.0.0.1:$port"
            val (access, serverId) = registerAndServer(client, base, upstream.address.port)

            // Metrics reachable from loopback on a real socket.
            val metrics = client.get("$base/metrics")
            assertEquals(HttpStatusCode.OK, metrics.status)
            assertTrue(metrics.bodyAsText().contains("requestsTotal"))

            val inFlight = async(kotlinx.coroutines.Dispatchers.IO) {
                client.get("$base/proxy/$serverId/slow") {
                    header(HttpHeaders.Authorization, "Bearer $access")
                }
            }
            assertTrue(entered.await(10, TimeUnit.SECONDS), "upstream never saw the request")

            val stopThread = Thread { server.stop(5_000, 10_000) }
            stopThread.start()
            Thread.sleep(300) // shutdown in progress, request still in flight
            release.countDown()

            val response = withTimeout(15_000) { inFlight.await() }
            assertEquals(HttpStatusCode.OK, response.status)
            assertTrue(response.bodyAsText().contains(""""slow":true"""))

            stopThread.join(15_000)
            assertTrue(!stopThread.isAlive, "server.stop must complete")

            // No longer accepting connections.
            val refused = runCatching {
                withTimeout(5_000) { client.get("$base/health") }
            }.isFailure
            assertTrue(refused, "server must refuse new connections after shutdown")
        } finally {
            release.countDown()
            runCatching { server.stop(0, 0) }
            client.close()
            upstream.stop(0)
        }
    }

    @Test fun sseClientDisconnectCancelsUpstream() = runBlocking {
        val upstreamDisconnected = CountDownLatch(1)
        val upstream = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        upstream.createContext("/event") { exchange ->
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            val out = exchange.responseBody
            try {
                var i = 0
                while (i < 200) {
                    out.write("data: tick-$i\n\n".toByteArray())
                    out.flush()
                    i++
                    Thread.sleep(100)
                }
            } catch (e: Exception) {
                upstreamDisconnected.countDown()
            } finally {
                runCatching { out.close() }
            }
        }
        upstream.start()
        val port = freePort()
        val server = embeddedServer(Netty, port = port, host = "127.0.0.1") { module(config()) }
        server.start(wait = false)
        val client = testClient()
        try {
            val base = "http://127.0.0.1:$port"
            val (access, serverId) = registerAndServer(client, base, upstream.address.port)

            var firstLine: String? = null
            val job = async(kotlinx.coroutines.Dispatchers.IO) {
                client.prepareGet("$base/proxy/$serverId/event") {
                    header(HttpHeaders.Authorization, "Bearer $access")
                    header(HttpHeaders.Accept, "text/event-stream")
                }.execute { resp ->
                    assertEquals(HttpStatusCode.OK, resp.status)
                    val channel = resp.bodyAsChannel()
                    while (true) {
                        val line = channel.readUTF8Line() ?: break
                        if (line.startsWith("data:")) {
                            firstLine = line
                            break
                        }
                    }
                    // Returning from execute closes the response = disconnect.
                }
            }
            withTimeout(15_000) { job.await() }
            assertTrue(firstLine?.startsWith("data: tick-") == true, "firstLine=$firstLine")
            assertTrue(
                upstreamDisconnected.await(10, TimeUnit.SECONDS),
                "upstream SSE handler must observe the disconnect promptly",
            )
        } finally {
            runCatching { server.stop(0, 2_000) }
            client.close()
            upstream.stop(0)
        }
    }
}
