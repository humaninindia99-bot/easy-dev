package com.easydev.companion

import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.util.concurrent.atomic.AtomicInteger

/**
 * Local Ollama support for Zen: auto-discovery via GET /api/tags, alias
 * resolution (easydev-local / -code / -vision, real names local/<model>),
 * and a 1-concurrent bounded queue so the CPU box is never stampeded.
 * Ollama must only ever be reachable on loopback / docker-internal.
 */

fun ollamaBaseUrl(env: Map<String, String>): String =
    env["OLLAMA_BASE_URL"]?.takeIf { it.isNotBlank() }?.trimEnd('/')?.removeSuffix("/v1")
        ?: "http://127.0.0.1:11434"

fun demoOffline(env: Map<String, String>): Boolean =
    env["DEMO_OFFLINE"]?.lowercase() in setOf("true", "1", "yes", "on")

/** Parse an Ollama /api/tags payload into model names. Pure, for tests. */
fun parseOllamaTags(text: String): List<String> = runCatching {
    val root = Json.parseToJsonElement(text) as? JsonObject ?: return emptyList()
    val models = root["models"] as? JsonArray ?: return emptyList()
    models.mapNotNull { ((it as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull }
        .filter { it.isNotBlank() }.distinct()
}.getOrDefault(emptyList())

fun isVisionModel(name: String): Boolean {
    val n = name.lowercase()
    return listOf("moondream", "llava", "vision", "minicpm-v", "qwen2-vl", "qwen2.5vl", "bakllava", "gemma3")
        .any { it in n }
}

fun isCodeModel(name: String): Boolean {
    val n = name.lowercase()
    return "coder" in n || "code" in n || "deepseek-coder" in n || "starcoder" in n
}

data class LocalAliases(val general: String?, val code: String?, val vision: String?)

/** Pick which discovered model backs each easydev-local* alias. Pure, for tests. */
fun resolveLocalAliases(models: List<String>): LocalAliases {
    if (models.isEmpty()) return LocalAliases(null, null, null)
    fun pick(vararg prefs: String): String? =
        prefs.firstNotNullOfOrNull { p -> models.firstOrNull { it == p || it.startsWith("$p:") || it.substringBefore(':') == p } }
    val vision = models.firstOrNull { isVisionModel(it) }
    val code = pick("qwen2.5-coder:7b", "qwen2.5-coder", "qwen3-coder", "deepseek-coder")
        ?: models.firstOrNull { isCodeModel(it) }
    val general = pick("qwen2.5:3b", "qwen2.5:7b", "qwen2.5", "llama3.1", "llama3.2", "gemma3", "mistral")
        ?: models.firstOrNull { !isVisionModel(it) && !isCodeModel(it) }
        ?: code ?: models.first()
    return LocalAliases(general = general, code = code ?: general, vision = vision)
}

/** Cached /api/tags discovery (30s hit, 10s miss) so /v1/models stays cheap. */
class OllamaDiscovery(private val client: HttpClient, private val baseUrl: String) {
    @Volatile private var cached: List<String> = emptyList()
    @Volatile private var cachedAtMs: Long = 0
    @Volatile private var lastOk: Boolean = false
    private val mutex = Mutex()

    suspend fun models(force: Boolean = false): List<String> {
        val ttl = if (lastOk) 30_000L else 10_000L
        if (!force && System.currentTimeMillis() - cachedAtMs < ttl) return cached
        return mutex.withLock {
            if (!force && System.currentTimeMillis() - cachedAtMs < ttl) return cached
            val fetched = runCatching {
                val resp = client.get("$baseUrl/api/tags") {
                    timeout { connectTimeoutMillis = 2_000; requestTimeoutMillis = 5_000; socketTimeoutMillis = 5_000 }
                }
                if (resp.status.value in 200..299) parseOllamaTags(resp.bodyAsText()) else null
            }.getOrNull()
            lastOk = fetched != null
            cached = fetched ?: emptyList()
            cachedAtMs = System.currentTimeMillis()
            cached
        }
    }
}

/**
 * 1 concurrent local generation, bounded waiting queue.
 * acquire() = false means queue full or wait timed out -> caller returns 429.
 */
class LocalQueue(private val maxWaiting: Int = 4) {
    private val semaphore = Semaphore(1)
    private val waiting = AtomicInteger(0)
    @Volatile var inFlight: Boolean = false
        private set

    fun waitingCount(): Int = waiting.get()

    suspend fun acquire(waitMs: Long = 180_000): Boolean {
        if (semaphore.tryAcquire()) { inFlight = true; return true }
        if (waiting.incrementAndGet() > maxWaiting) { waiting.decrementAndGet(); return false }
        try {
            val got = withTimeoutOrNull(waitMs) { semaphore.acquire(); true }
            if (got == true) { inFlight = true; return true }
            return false
        } finally {
            waiting.decrementAndGet()
        }
    }

    fun release() {
        inFlight = false
        runCatching { semaphore.release() }
    }
}

/** Fast local defaults, mirroring HRMP: warm model, small context, capped output. */
data class LocalTuning(val numCtx: Int, val maxTokens: Int, val keepAlive: String)

fun localTuning(env: Map<String, String>, model: String, requestedMaxTokens: Int?, hasTools: Boolean): LocalTuning {
    val heavy = hasTools || isCodeModel(model) || isVisionModel(model)
    val numCtx = env["LOCAL_NUM_CTX"]?.toIntOrNull()?.coerceIn(512, 32768)
        ?: if (heavy) 4096 else 2048
    val cap = env["LOCAL_MAX_TOKENS"]?.toIntOrNull()?.coerceIn(64, 8192)
        ?: if (hasTools) 1024 else 512
    return LocalTuning(
        numCtx = numCtx,
        maxTokens = (requestedMaxTokens ?: cap).coerceIn(1, cap),
        keepAlive = env["LOCAL_KEEP_ALIVE"]?.takeIf { it.isNotBlank() } ?: "24h",
    )
}

/** Keep system prompt + recent turns only; huge histories are the main local latency killer. */
fun trimLocalMessages(messages: JsonArray, hasTools: Boolean): JsonArray {
    val limit = if (hasTools) 12 else 6
    val system = messages.filter {
        ((it as? JsonObject)?.get("role") as? JsonPrimitive)?.contentOrNull == "system"
    }
    val rest = messages.filterNot { it in system }
    if (rest.size <= limit) return messages
    return JsonArray(system + rest.takeLast(limit))
}

/** Load/keep a model resident without generating text. */
suspend fun warmLocalModel(client: HttpClient, baseUrl: String, model: String, keepAlive: String = "24h"): Boolean =
    runCatching {
        val resp = client.post("$baseUrl/api/chat") {
            contentType(ContentType.Application.Json)
            timeout { connectTimeoutMillis = 2_000; requestTimeoutMillis = 120_000; socketTimeoutMillis = 120_000 }
            setBody(buildJsonObject {
                put("model", model); put("stream", false); put("keep_alive", keepAlive)
                put("messages", kotlinx.serialization.json.buildJsonArray {
                    add(buildJsonObject { put("role", "system"); put("content", "You are Easy Dev AI inside the Easy Dev app. Warm, friendly, direct.") })
                    add(buildJsonObject { put("role", "user"); put("content", "hi") })
                })
                putJsonObject("options") {
                    put("num_ctx", if (isCodeModel(model) || isVisionModel(model)) 4096 else 2048)
                    put("num_predict", 1)
                }
            }.toString())
        }
        resp.bodyAsText()
        resp.status.value in 200..299
    }.getOrDefault(false)
