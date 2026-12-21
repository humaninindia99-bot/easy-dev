package com.easydev.companion

import io.ktor.server.application.call

import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.contentType
import io.ktor.client.statement.bodyAsChannel
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.slf4j.LoggerFactory
import java.io.File
import java.util.Base64
import java.util.UUID
import java.util.zip.InflaterInputStream
import javax.imageio.ImageIO

private val mediaLog = LoggerFactory.getLogger("easydev-media")

data class Sniffed(val mime: String, val kind: String, val ext: String)

/** Magic-byte MIME sniffing; never trust the client's declared type. */
fun sniffMedia(bytes: ByteArray, filename: String): Sniffed {
    fun starts(vararg b: Int): Boolean =
        bytes.size >= b.size && b.indices.all { bytes[it] == b[it].toByte() }
    fun ascii(from: Int, s: String): Boolean =
        bytes.size >= from + s.length && String(bytes, from, s.length, Charsets.US_ASCII) == s
    return when {
        starts(0x89, 0x50, 0x4E, 0x47) -> Sniffed("image/png", "image", "png")
        starts(0xFF, 0xD8, 0xFF) -> Sniffed("image/jpeg", "image", "jpg")
        ascii(0, "GIF8") -> Sniffed("image/gif", "image", "gif")
        ascii(0, "RIFF") && ascii(8, "WEBP") -> Sniffed("image/webp", "image", "webp")
        ascii(0, "RIFF") && ascii(8, "WAVE") -> Sniffed("audio/wav", "audio", "wav")
        ascii(0, "%PDF") -> Sniffed("application/pdf", "pdf", "pdf")
        ascii(0, "ID3") || starts(0xFF, 0xFB) || starts(0xFF, 0xF3) -> Sniffed("audio/mpeg", "audio", "mp3")
        ascii(0, "OggS") -> Sniffed("audio/ogg", "audio", "ogg")
        ascii(0, "fLaC") -> Sniffed("audio/flac", "audio", "flac")
        ascii(4, "ftyp") -> {
            val brand = if (bytes.size >= 12) String(bytes, 8, 4, Charsets.US_ASCII) else ""
            if (brand.startsWith("M4A") || brand.startsWith("mp4a")) Sniffed("audio/mp4", "audio", "m4a")
            else Sniffed("video/mp4", "video", "mp4")
        }
        starts(0x1A, 0x45, 0xDF, 0xA3) -> Sniffed("video/webm", "video", "webm")
        starts(0x50, 0x4B, 0x03, 0x04) -> Sniffed("application/zip", "archive", "zip")
        else -> {
            val ext = filename.substringAfterLast('.', "").lowercase()
            val looksText = bytes.take(4096).none { it == 0.toByte() }
            when {
                looksText && ext in setOf("txt", "md", "json", "csv", "log", "kt", "ts", "js", "py", "java", "c", "cpp", "rs", "go", "sh", "html", "css", "xml", "yml", "yaml", "toml") ->
                    Sniffed("text/plain", "text", ext)
                looksText -> Sniffed("text/plain", "text", "txt")
                else -> Sniffed("application/octet-stream", "binary", "bin")
            }
        }
    }
}

fun mediaBaseDir(config: AppConfig): File =
    File(config.mediaDir ?: File(File(config.dbPath).parentFile ?: File("."), "media").path)

internal fun commandAvailable(cmd: String): Boolean = which(cmd)

private fun which(cmd: String): Boolean =
    System.getenv("PATH")?.split(":")?.any { File(it, cmd).canExecute() } == true

private suspend fun runProcess(args: List<String>, timeoutMs: Long = 60_000): Pair<Int, String> =
    withContext(Dispatchers.IO) {
        try {
            val proc = ProcessBuilder(args).redirectErrorStream(true).start()
            val output = StringBuilder()
            val reader = Thread {
                runCatching { proc.inputStream.bufferedReader().forEachLine { output.appendLine(it) } }
            }.apply { isDaemon = true; start() }
            val finished = proc.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            if (!finished) proc.destroyForcibly()
            reader.join(2_000)
            (if (finished) proc.exitValue() else -1) to output.toString()
        } catch (e: Exception) {
            -1 to (e.message ?: e.javaClass.simpleName)
        }
    }

/** Minimal PDF text extraction: inflate FlateDecode streams, pull Tj/TJ strings. */
fun extractPdfTextFallback(bytes: ByteArray): String {
    val raw = String(bytes, Charsets.ISO_8859_1)
    val out = StringBuilder()
    var idx = 0
    while (true) {
        val streamStart = raw.indexOf("stream", idx)
        if (streamStart < 0) break
        var dataStart = streamStart + "stream".length
        if (dataStart < raw.length && raw[dataStart] == '\r') dataStart++
        if (dataStart < raw.length && raw[dataStart] == '\n') dataStart++
        val streamEnd = raw.indexOf("endstream", dataStart)
        if (streamEnd < 0) break
        val chunk = bytes.copyOfRange(dataStart, streamEnd)
        val text = try {
            String(InflaterInputStream(chunk.inputStream()).readBytes(), Charsets.ISO_8859_1)
        } catch (e: Exception) {
            String(chunk, Charsets.ISO_8859_1)
        }
        // (literal) Tj and [(a) 10 (b)] TJ
        val literal = Regex("""\(((?:\\.|[^()\\])*)\)\s*(?:Tj|TJ|'|")""")
        for (m in literal.findAll(text)) {
            out.append(unescapePdfString(m.groupValues[1])).append(' ')
        }
        if (text.contains("BT")) out.append('\n')
        idx = streamEnd + "endstream".length
    }
    return out.toString().replace(Regex("[ \t]+"), " ").trim()
}

private fun unescapePdfString(s: String): String =
    s.replace("\\(", "(").replace("\\)", ")").replace("\\\\", "\\")
        .replace("\\n", "\n").replace("\\r", " ")

private suspend fun extractPdf(file: File, bytes: ByteArray, warnings: MutableList<String>): String {
    if (which("pdftotext")) {
        val (code, out) = runProcess(listOf("pdftotext", "-layout", file.absolutePath, "-"))
        if (code == 0 && out.isNotBlank()) return out.trim().take(100_000)
        warnings += "pdftotext produced no text"
    }
    val fallback = extractPdfTextFallback(bytes)
    if (fallback.isNotBlank()) return fallback.take(100_000)
    // OCR fallback: render pages + tesseract, when both are installed.
    if (which("tesseract") && which("pdftoppm")) {
        val dir = File(file.parentFile, file.nameWithoutExtension + "-ocr").apply { mkdirs() }
        val (code, _) = runProcess(listOf("pdftoppm", "-png", "-r", "200", "-f", "1", "-l", "5", file.absolutePath, File(dir, "page").absolutePath))
        if (code == 0) {
            val sb = StringBuilder()
            dir.listFiles()?.sorted()?.forEach { page ->
                val (_, ocr) = runProcess(listOf("tesseract", page.absolutePath, "stdout"))
                sb.appendLine(ocr)
            }
            dir.deleteRecursively()
            if (sb.isNotBlank()) return sb.toString().trim().take(100_000)
        }
        warnings += "OCR produced no text"
    } else {
        warnings += "no extractable text (install poppler pdftotext, or tesseract+pdftoppm for OCR)"
    }
    return ""
}

/**
 * Vision description through the Zen gateway internals; null if unavailable.
 * Cloud vision pool first, local moondream (discovered Ollama vision model)
 * as the fallback, so image upload still works with no cloud key at all.
 */
private suspend fun describeImage(
    deps: ZenDeps, user: UserRow, bytes: ByteArray, mime: String, prompt: String,
): String? {
    val userKeys = userProviderKeys(deps, user.id)
    val localModels = deps.discovery.models()
    val localVision = resolveLocalAliases(localModels).vision
        ?: matchLocalModel("moondream:latest", localModels)
    val candidates = deps.pool.candidatesFor("vision", userKeys)
        .filter { !(it.providerId == "ollama" && !it.ownKey) } +
        listOfNotNull(deps.localCandidate(localVision))
    if (candidates.isEmpty()) return null
    val dataUri = "data:$mime;base64," + Base64.getEncoder().encodeToString(bytes)
    val body = buildJsonObject {
        put("model", "easydev-free-vision")
        putJsonArray("messages") {
            add(buildJsonObject {
                put("role", "user")
                putJsonArray("content") {
                    add(buildJsonObject { put("type", "text"); put("text", prompt) })
                    add(buildJsonObject {
                        put("type", "image_url")
                        put("image_url", buildJsonObject { put("url", dataUri) })
                    })
                }
            })
        }
    }
    // Reuse the gateway loop with a capturing fake call is overkill; do a
    // direct candidate loop here (same pool/health accounting).
    for (candidate in candidates) {
        var queueHeld = false
        if (candidate.local) {
            queueHeld = deps.localQueue.acquire()
            if (!queueHeld) continue
        }
        try {
            val upstream = buildJsonObject {
                body.forEach { (k, v) -> if (k != "model") put(k, v) }
                put("model", candidate.model)
                put("stream", false)
            }
            val result = deps.client.prepareRequest("${candidate.baseUrl}/chat/completions") {
                method = io.ktor.http.HttpMethod.Post
                timeout {
                    connectTimeoutMillis = 10_000; requestTimeoutMillis = 120_000; socketTimeoutMillis = 120_000
                }
                header(io.ktor.http.HttpHeaders.ContentType, "application/json")
                candidate.key?.takeIf { it.isNotBlank() }?.let {
                    header(io.ktor.http.HttpHeaders.Authorization, "Bearer $it")
                }
                if (candidate.providerId == "anthropic") {
                    candidate.key?.takeIf { it.isNotBlank() }?.let { header("x-api-key", it) }
                    header("anthropic-version", "2023-06-01")
                }
                setBody(upstream.toString())
            }.execute { resp ->
                val text = resp.bodyAsText()
                if (resp.status.value !in 200..299) return@execute null
                val parsed = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
                val content = parsed?.get("choices")?.jsonArray?.firstOrNull()?.jsonObject
                    ?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
                if (content != null) {
                    io { deps.db.recordUsage(user.id, "vision", "easydev-free-vision", candidate.providerId, candidate.model, 500, (content.length / 4).toLong()) }
                }
                content
            }
            if (result != null) return result
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            mediaLog.info("vision candidate failed provider={}: {}", candidate.providerId, e.javaClass.simpleName)
        } finally {
            if (queueHeld) deps.localQueue.release()
        }
    }
    return null
}

/** Pollinations image models this companion will request (env-overridable list). */
fun pollinationsModels(env: Map<String, String>): List<String> =
    env["POLLINATIONS_MODELS"]?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
        ?: listOf("flux", "turbo")

/** Validates a generate-image request; returns an error message or null. Pure, unit-tested. */
fun validateImagePrompt(prompt: String?, width: Int, height: Int, model: String, allowedModels: List<String>): String? = when {
    prompt.isNullOrBlank() -> "prompt is required"
    prompt.trim().length > 1000 -> "prompt too long (max 1000 characters)"
    prompt.any { it.code < 0x20 && it != '\n' && it != '\t' } -> "prompt contains control characters"
    width !in 256..2048 || height !in 256..2048 -> "width/height must be between 256 and 2048"
    model !in allowedModels -> "model must be one of ${allowedModels.joinToString(", ")}"
    else -> null
}

fun Route.mediaRoutes(deps: ZenDeps) {
    val config = deps.config

    suspend fun ApplicationCall.requireMediaUser(): UserRow? {
        val user = resolveZenUser(this, deps)
        if (user == null) {
            respondError(
                HttpStatusCode.Unauthorized, "unauthorized",
                "unauthorized: send a JWT access token or personal API key (edz_…)",
            )
            return null
        }
        if (user.banned) {
            respondError(HttpStatusCode.Forbidden, "banned", "account is banned")
            return null
        }
        return user
    }

    /**
     * Shared upload+analyze pipeline. [expectedKind] ("image"|"video"|"audio")
     * is enforced against the sniffed type for the /media/analyze-* aliases;
     * null accepts anything (classic /media/upload).
     */
    suspend fun ApplicationCall.handleMediaUpload(expectedKind: String?) {
        val user = requireMediaUser() ?: return
        val isMultipart = request.contentType().match(ContentType.MultiPart.FormData)
        var fields: Map<String, String> = emptyMap()
        val (bytes, filename) = if (isMultipart) {
            val upload = readMultipartFile(this, config.mediaMaxBytes)
                ?: return respondError(HttpStatusCode.PayloadTooLarge, "payload_too_large", "file missing or larger than ${config.mediaMaxBytes} bytes")
            fields = upload.third
            upload.first to upload.second
        } else {
            val raw = runCatching { receive<ByteArray>() }.getOrNull()
                ?: return respondError(HttpStatusCode.BadRequest, "bad_request", "expected multipart file or raw body")
            if (raw.size > config.mediaMaxBytes)
                return respondError(HttpStatusCode.PayloadTooLarge, "payload_too_large", "file larger than ${config.mediaMaxBytes} bytes")
            raw to (request.queryParameters["filename"] ?: "upload.bin")
        }
        if (bytes.isEmpty())
            return respondError(HttpStatusCode.BadRequest, "validation_error", "empty file")
        val sniffed = sniffMedia(bytes, filename)
        if (expectedKind != null && sniffed.kind != expectedKind) {
            return respondError(
                HttpStatusCode.BadRequest, "validation_error",
                "expected a $expectedKind file, got ${sniffed.kind} (${sniffed.mime})",
            )
        }
        val customPrompt = (fields["prompt"] ?: request.queryParameters["prompt"])
            ?.trim()?.take(1000)?.takeIf { it.isNotEmpty() }
        val language = (fields["language"] ?: request.queryParameters["language"])
            ?.trim()?.take(16)?.takeIf { it.isNotEmpty() }
        val id = UUID.randomUUID().toString()
        val userDir = File(mediaBaseDir(config), user.id.toString()).apply { mkdirs() }
        val file = File(userDir, "$id.${sniffed.ext}")
        withContext(Dispatchers.IO) { file.writeBytes(bytes) }
        io { deps.db.saveMedia(id, user.id, filename.take(200), sniffed.mime, sniffed.kind, bytes.size.toLong(), file.absolutePath) }

        val warnings = mutableListOf<String>()
        var text: String? = null
        var transcript: String? = null
        var description: String? = null
        var frames: Int? = null
        var width: Int? = null
        var height: Int? = null
        var durationSec: Double? = null

        when (sniffed.kind) {
            "text" -> text = String(bytes, Charsets.UTF_8).take(100_000)
            "pdf" -> text = extractPdf(file, bytes, warnings).ifBlank { null }
            "image" -> {
                runCatching {
                    val img = ImageIO.read(bytes.inputStream())
                    if (img != null) { width = img.width; height = img.height }
                }
                description = describeImage(
                    deps, user, bytes, sniffed.mime,
                    customPrompt ?: "Describe this image in detail, including any text (OCR), code, or UI elements.",
                )
                if (description == null) warnings += "vision model not configured (set GEMINI/GROQ/OPENROUTER keys, Connect AI, or pull a local vision model: ollama pull moondream); returning metadata only"
            }
            "audio" -> {
                transcript = transcribeToText(deps, user, bytes, filename, sniffed.mime, warnings, language)
            }
            "video" -> {
                if (!which("ffmpeg")) {
                    warnings += "ffmpeg not installed on the companion host; cannot extract frames/audio"
                } else {
                    if (which("ffprobe")) {
                        val (pcode, pout) = runProcess(listOf(
                            "ffprobe", "-v", "error", "-show_entries", "format=duration",
                            "-of", "default=noprint_wrappers=1:nokey=1", file.absolutePath,
                        ), timeoutMs = 30_000)
                        if (pcode == 0) durationSec = pout.trim().toDoubleOrNull()
                    }
                    val frameDir = File(userDir, "$id-frames").apply { mkdirs() }
                    val (code, _) = runProcess(listOf(
                        "ffmpeg", "-y", "-i", file.absolutePath,
                        "-vf", "fps=1/10,scale=640:-1", "-frames:v", "6",
                        File(frameDir, "frame-%02d.jpg").absolutePath,
                    ), timeoutMs = 120_000)
                    val frameFiles = frameDir.listFiles { f -> f.name.startsWith("frame-") }?.sorted() ?: emptyList()
                    frames = frameFiles.size
                    if (code != 0 || frameFiles.isEmpty()) warnings += "ffmpeg frame extraction failed"
                    // Describe up to 3 frames spread across the clip (local
                    // moondream is slow; more would stall the request).
                    val picks = when {
                        frameFiles.size <= 3 -> frameFiles
                        else -> listOf(frameFiles.first(), frameFiles[frameFiles.size / 2], frameFiles.last())
                    }
                    val parts = mutableListOf<String>()
                    for ((index, frame) in picks.withIndex()) {
                        val atSec = frameFiles.indexOf(frame) * 10
                        val frameDesc = describeImage(
                            deps, user, frame.readBytes(), "image/jpeg",
                            customPrompt ?: "Describe this video frame in detail.",
                        )
                        if (frameDesc != null) parts += "[~${atSec}s] $frameDesc"
                        else if (index == 0) warnings += "vision model not configured; frames extracted but not described"
                    }
                    if (parts.isNotEmpty()) description = parts.joinToString("\n")
                    // Audio track -> transcript.
                    val audioFile = File(frameDir, "audio.mp3")
                    val (acode, _) = runProcess(listOf(
                        "ffmpeg", "-y", "-i", file.absolutePath, "-vn", "-acodec", "libmp3lame", audioFile.absolutePath,
                    ), timeoutMs = 120_000)
                    if (acode == 0 && audioFile.exists() && audioFile.length() > 0) {
                        transcript = transcribeToText(
                            deps, user, audioFile.readBytes(), "audio.mp3", "audio/mpeg", warnings, language,
                        )
                    } else {
                        warnings += "no audio track extracted"
                    }
                    frameDir.deleteRecursively()
                }
            }
            else -> warnings += "unsupported kind '${sniffed.kind}'; stored only, no extraction"
        }

        val context = buildString {
            append("[Uploaded file: $filename (${sniffed.mime}, ${bytes.size} bytes)]")
            description?.let { append("\nImage/video description:\n").append(it) }
            transcript?.let { append("\nTranscript:\n").append(it) }
            text?.let { append("\nExtracted text:\n").append(it.take(20_000)) }
            if (warnings.isNotEmpty()) append("\nNotes: ").append(warnings.joinToString("; "))
        }
        audit(deps.db, user.id, "media_upload", this, config, detail = "${sniffed.kind}:${bytes.size}")
        respondText(buildJsonObject {
            put("id", id)
            put("filename", filename)
            put("mime", sniffed.mime)
            put("kind", sniffed.kind)
            put("size", bytes.size)
            put("url", "/media/$id/content")
            width?.let { put("width", it) }
            height?.let { put("height", it) }
            frames?.let { put("frames", it) }
            durationSec?.let { put("durationSec", it) }
            text?.let { put("text", it) }
            transcript?.let { put("transcript", it) }
            description?.let { put("description", it) }
            put("context", context)
            putJsonArray("warnings") { warnings.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
        }.toString(), ContentType.Application.Json, HttpStatusCode.Created)
    }

    post("/media/upload") { call.handleMediaUpload(null) }
    post("/media/analyze") { call.handleMediaUpload(null) }
    post("/media/analyze-image") { call.handleMediaUpload("image") }
    post("/media/analyze-video") { call.handleMediaUpload("video") }
    post("/media/analyze-voice") { call.handleMediaUpload("audio") }
    post("/media/analyze-audio") { call.handleMediaUpload("audio") }
    post("/media/transcribe") { call.handleMediaUpload("audio") }

    /**
     * Image generation via Pollinations, fetched server-side so clients get
     * stored bytes (auth-protected /media/{id}/content) instead of a hotlink,
     * and the optional token never reaches the browser.
     * Body: {prompt, width?, height?, model? (flux|turbo), seed?, enhance?,
     *        format? ("json"|"bytes"), includeDataUri?}
     */
    post("/media/generate-image") {
        val user = call.requireMediaUser() ?: return@post
        val decision = deps.rateLimiter.tryAcquire(
            "image:user:${user.id}", config.zenQuotaRequestsPerMinute.coerceAtLeast(1),
        )
        if (!decision.allowed && !user.premium) {
            val retry = ((decision.retryAfterMs + 999) / 1000).coerceAtLeast(1)
            call.response.header(io.ktor.http.HttpHeaders.RetryAfter, retry.toString())
            return@post call.respondError(
                HttpStatusCode.TooManyRequests, "quota_requests",
                "image generation quota: max ${config.zenQuotaRequestsPerMinute} requests/minute, retry in ${retry}s",
            )
        }
        val raw = runCatching { call.receiveText() }.getOrNull()
            ?: return@post call.respondError(HttpStatusCode.BadRequest, "bad_request", "expected JSON body")
        val body = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: return@post call.respondError(HttpStatusCode.BadRequest, "bad_request", "expected JSON object body")
        val prompt = body["prompt"]?.jsonPrimitive?.contentOrNull?.trim()
        val width = body["width"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 1024
        val height = body["height"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 1024
        val model = body["model"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase() ?: "flux"
        val seed = body["seed"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
        val enhance = body["enhance"]?.jsonPrimitive?.contentOrNull == "true"
        val format = body["format"]?.jsonPrimitive?.contentOrNull?.lowercase() ?: "json"
        val includeDataUri = body["includeDataUri"]?.jsonPrimitive?.contentOrNull == "true"
        validateImagePrompt(prompt, width, height, model, pollinationsModels(config.env))?.let {
            return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", it)
        }
        val encodedPrompt = java.net.URLEncoder.encode(prompt!!, "UTF-8").replace("+", "%20")
        val upstreamUrl = buildString {
            append(config.pollinationsBaseUrl).append("/prompt/").append(encodedPrompt)
            append("?width=").append(width).append("&height=").append(height)
            append("&model=").append(model).append("&nologo=true&private=true")
            if (seed != null) append("&seed=").append(seed)
            if (enhance) append("&enhance=true")
        }
        // The shared client does not follow redirects (proxy safety), and
        // Pollinations may redirect to a CDN: follow up to 3 hops manually,
        // http(s) only, token header only on the first (Pollinations) hop.
        suspend fun fetchImage(url: String, sendToken: Boolean, hopsLeft: Int): Pair<Int, ByteArray?> =
            deps.client.prepareRequest(url) {
                method = io.ktor.http.HttpMethod.Get
                timeout {
                    connectTimeoutMillis = 10_000
                    requestTimeoutMillis = 180_000
                    socketTimeoutMillis = 180_000
                }
                header(io.ktor.http.HttpHeaders.Accept, "image/*")
                if (sendToken) config.pollinationsToken?.let {
                    header(io.ktor.http.HttpHeaders.Authorization, "Bearer $it")
                }
            }.execute { resp ->
                val location = resp.headers[io.ktor.http.HttpHeaders.Location]
                when {
                    resp.status.value in 300..399 && location != null && hopsLeft > 0 -> {
                        val next = runCatching { java.net.URI(url).resolve(location).toString() }
                            .getOrNull()
                        if (next != null && (next.startsWith("https://") || next.startsWith("http://"))) {
                            fetchImage(next, sendToken = false, hopsLeft = hopsLeft - 1)
                        } else resp.status.value to null
                    }
                    resp.status.value in 200..299 ->
                        resp.status.value to resp.bodyAsChannel()
                            .readRemainingBytes(config.generatedImageMaxBytes)
                    else -> resp.status.value to null
                }
            }
        val fetched: Pair<Int, ByteArray?> = try {
            fetchImage(upstreamUrl, sendToken = true, hopsLeft = 3)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            mediaLog.info("pollinations fetch failed: {}", e.javaClass.simpleName)
            return@post call.respondError(
                HttpStatusCode.BadGateway, "image_generation_failed",
                "image provider unreachable (${e.javaClass.simpleName}); try again shortly",
            )
        }
        val (upstreamStatus, imageBytes) = fetched
        if (upstreamStatus !in 200..299 || imageBytes == null || imageBytes.isEmpty()) {
            val why = when {
                upstreamStatus == 429 -> "image provider rate-limited this server (429); try again shortly"
                imageBytes == null && upstreamStatus in 200..299 ->
                    "generated image exceeded ${config.generatedImageMaxBytes} bytes"
                else -> "image provider returned $upstreamStatus"
            }
            return@post call.respondError(HttpStatusCode.BadGateway, "image_generation_failed", why)
        }
        val sniffed = sniffMedia(imageBytes, "generated.png")
        if (sniffed.kind != "image") {
            return@post call.respondError(
                HttpStatusCode.BadGateway, "image_generation_failed",
                "image provider returned non-image content (${sniffed.mime})",
            )
        }
        val id = UUID.randomUUID().toString()
        val userDir = File(mediaBaseDir(config), user.id.toString()).apply { mkdirs() }
        val filename = "generated-$id.${sniffed.ext}"
        val file = File(userDir, "$id.${sniffed.ext}")
        withContext(Dispatchers.IO) { file.writeBytes(imageBytes) }
        io {
            deps.db.saveMedia(
                id, user.id, filename, sniffed.mime, "image",
                imageBytes.size.toLong(), file.absolutePath,
            )
            deps.db.recordUsage(user.id, "image_generation", null, "pollinations", model, 0, 0)
        }
        audit(deps.db, user.id, "image_generated", call, config, detail = "$model:${width}x$height")
        if (format == "bytes") {
            call.response.header("X-EasyDev-Media-Id", id)
            call.respondBytes(imageBytes, ContentType.parse(sniffed.mime))
            return@post
        }
        var actualWidth: Int? = null
        var actualHeight: Int? = null
        runCatching {
            val img = ImageIO.read(imageBytes.inputStream())
            if (img != null) { actualWidth = img.width; actualHeight = img.height }
        }
        call.respondText(buildJsonObject {
            put("id", id)
            put("prompt", prompt)
            put("model", model)
            put("provider", "pollinations")
            put("mime", sniffed.mime)
            put("kind", "image")
            put("size", imageBytes.size)
            put("width", actualWidth ?: width)
            put("height", actualHeight ?: height)
            seed?.let { put("seed", it) }
            put("url", "/media/$id/content")
            if (includeDataUri) {
                put("dataUri", "data:${sniffed.mime};base64," + Base64.getEncoder().encodeToString(imageBytes))
            }
        }.toString(), ContentType.Application.Json, HttpStatusCode.Created)
    }

    get("/media") {
        val user = call.requireMediaUser() ?: return@get
        val limit = call.request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, 200) ?: 50
        val rows = io { deps.db.listMedia(user.id, limit) }
        call.respondText(buildJsonObject {
            putJsonArray("media") {
                rows.forEach { row ->
                    add(buildJsonObject {
                        put("id", row.id); put("filename", row.filename)
                        put("mime", row.mime); put("kind", row.kind)
                        put("size", row.size); put("createdAt", row.createdAt)
                        put("url", "/media/${row.id}/content")
                    })
                }
            }
        }.toString(), ContentType.Application.Json)
    }

    get("/media/{id}") {
        val user = call.requireMediaUser() ?: return@get
        val id = call.parameters["id"] ?: return@get call.respondError(
            HttpStatusCode.BadRequest, "validation_error", "invalid media id",
        )
        val row = io { deps.db.mediaById(user.id, id) }
            ?: return@get call.respondError(HttpStatusCode.NotFound, "media_not_found", "media not found")
        call.respondText(buildJsonObject {
            put("id", row.id); put("filename", row.filename)
            put("mime", row.mime); put("kind", row.kind)
            put("size", row.size); put("createdAt", row.createdAt)
            put("url", "/media/${row.id}/content")
        }.toString(), ContentType.Application.Json)
    }

    get("/media/{id}/content") {
        val user = call.requireMediaUser() ?: return@get
        val id = call.parameters["id"] ?: return@get call.respondError(
            HttpStatusCode.BadRequest, "validation_error", "invalid media id",
        )
        val row = io { deps.db.mediaById(user.id, id) }
            ?: return@get call.respondError(HttpStatusCode.NotFound, "media_not_found", "media not found")
        val file = File(row.path)
        if (!file.exists()) {
            return@get call.respondError(
                HttpStatusCode.Gone, "media_expired",
                "media file is gone (retention cleanup); upload or generate it again",
            )
        }
        val bytes = withContext(Dispatchers.IO) { file.readBytes() }
        call.response.header(
            io.ktor.http.HttpHeaders.ContentDisposition,
            "inline; filename=\"${row.filename.replace("\"", "")}\"",
        )
        call.respondBytes(bytes, ContentType.parse(row.mime))
    }

    delete("/media/{id}") {
        val user = call.requireMediaUser() ?: return@delete
        val id = call.parameters["id"] ?: return@delete call.respondError(
            HttpStatusCode.BadRequest, "validation_error", "invalid media id",
        )
        val path = io { deps.db.deleteMedia(user.id, id) }
            ?: return@delete call.respondError(HttpStatusCode.NotFound, "media_not_found", "media not found")
        runCatching { File(path).delete() }
        call.respondText(
            buildJsonObject { put("ok", true); put("deleted", true); put("id", id) }.toString(),
            ContentType.Application.Json,
        )
    }
}

/** Transcription returning plain text (media pipeline); honest warning if unavailable. */
private suspend fun transcribeToText(
    deps: ZenDeps, user: UserRow, bytes: ByteArray, filename: String, mime: String,
    warnings: MutableList<String>, language: String? = null,
): String? {
    val userKeys = userProviderKeys(deps, user.id)
    data class Target(val provider: String, val baseUrl: String, val key: String?, val model: String)
    val targets = mutableListOf<Target>()
    userKeys["groq"]?.let { targets += Target("groq", it.baseUrl ?: "https://api.groq.com/openai/v1", it.key, "whisper-large-v3-turbo") }
    deps.pool.provider("groq")?.takeIf { it.configured }?.pickKey()?.let { ks ->
        targets += Target("groq", "https://api.groq.com/openai/v1", ks.value, "whisper-large-v3-turbo")
    }
    if (targets.isEmpty()) {
        return transcribeLocallyForMedia(deps, user, bytes, filename, warnings, language)
    }
    for (target in targets) {
        try {
            val text = deps.client.prepareRequest("${target.baseUrl}/audio/transcriptions") {
                method = io.ktor.http.HttpMethod.Post
                timeout {
                    connectTimeoutMillis = 10_000; requestTimeoutMillis = 300_000; socketTimeoutMillis = 120_000
                }
                target.key?.takeIf { it.isNotBlank() }?.let {
                    header(io.ktor.http.HttpHeaders.Authorization, "Bearer $it")
                }
                setBody(io.ktor.client.request.forms.MultiPartFormDataContent(
                    io.ktor.client.request.forms.formData {
                        append("file", bytes, io.ktor.http.Headers.build {
                            append(io.ktor.http.HttpHeaders.ContentType, mime)
                            append(io.ktor.http.HttpHeaders.ContentDisposition, "filename=\"$filename\"")
                        })
                        append("model", target.model)
                        language?.let { append("language", it) }
                    }
                ))
            }.execute { resp ->
                val body = resp.bodyAsText()
                if (resp.status.value !in 200..299) return@execute null
                runCatching {
                    Json.parseToJsonElement(body).jsonObject["text"]?.jsonPrimitive?.contentOrNull
                }.getOrNull() ?: body.take(10_000)
            }
            if (text != null) {
                io { deps.db.recordUsage(user.id, "transcription", null, target.provider, target.model, 0, (text.length / 4).toLong()) }
                return text
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            mediaLog.info("transcription failed provider={}: {}", target.provider, e.javaClass.simpleName)
        }
    }
    warnings += "cloud transcription failed on all configured providers; trying local whisper"
    return transcribeLocallyForMedia(deps, user, bytes, filename, warnings, language)
}

/** Local whisper (WHISPER_URL host service / WHISPER_CMD / faster-whisper) for the media pipeline. */
private suspend fun transcribeLocallyForMedia(
    deps: ZenDeps, user: UserRow, bytes: ByteArray, filename: String,
    warnings: MutableList<String>, language: String? = null,
): String? {
    val local = transcribeLocally(deps, bytes, filename, language)
    val text = local.text
    if (text == null) {
        warnings += "transcription unavailable: no Groq key configured (GROQ_API_KEYS env or Connect AI) and " +
            (local.error ?: "local whisper unavailable")
        return null
    }
    io {
        deps.db.recordUsage(
            user.id, "transcription", null, local.provider ?: "whisper-local",
            local.model, 0, (text.length / 4).toLong(),
        )
    }
    return text
}

/** Deletes media files/rows older than the retention window. Returns count. */
fun cleanupOldMedia(config: AppConfig, db: Db): Int {
    val cutoff = System.currentTimeMillis() - config.mediaRetentionHours * 3600 * 1000
    val paths = runCatching { db.pruneMedia(cutoff) }.getOrDefault(emptyList())
    paths.forEach { runCatching { File(it).delete() } }
    if (paths.isNotEmpty()) mediaLog.info("media cleanup removed {} files", paths.size)
    return paths.size
}
