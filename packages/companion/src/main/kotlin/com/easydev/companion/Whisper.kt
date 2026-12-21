package com.easydev.companion

import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.slf4j.LoggerFactory
import java.io.File
import java.util.concurrent.TimeUnit

private val whisperLog = LoggerFactory.getLogger("easydev-whisper")

/**
 * Local voice transcription fallback, tried after the cloud providers
 * (Groq/Mistral) are unconfigured or fail:
 *
 * 1. Host whisper HTTP service: `POST $WHISPER_URL` with the raw audio bytes,
 *    expecting `{"text": "...", "language": "..."}`. `WHISPER_URL` defaults
 *    to `http://127.0.0.1:18098/transcribe`; set it to `off` to disable.
 *    Optional `WHISPER_TOKEN` is sent as a Bearer token, `?language=` is
 *    forwarded when the client asked for a language.
 * 2. `WHISPER_CMD`: a command (or a `.py` script, run with python3) that
 *    takes the audio file path as its last argument and prints plain text
 *    or `{"text": ...}` JSON on stdout.
 * 3. A locally installed faster-whisper via python3, when importable.
 *
 * When none of these is available the result is an honest error naming what
 * to configure — never a fabricated transcript.
 */
data class LocalTranscription(
    val text: String?,
    val language: String? = null,
    /** "whisper-http" | "whisper-cmd" | "faster-whisper" */
    val provider: String? = null,
    val model: String? = null,
    val error: String? = null,
)

const val DEFAULT_WHISPER_URL = "http://127.0.0.1:18098/transcribe"

fun whisperUrl(env: Map<String, String>): String? {
    val raw = env["WHISPER_URL"]?.trim()
    return when {
        raw.isNullOrEmpty() -> DEFAULT_WHISPER_URL
        raw.lowercase() in setOf("off", "none", "disabled", "false") -> null
        else -> raw.trimEnd('/')
    }
}

private fun whisperTimeoutMs(env: Map<String, String>): Long =
    env["WHISPER_TIMEOUT_MS"]?.toLongOrNull()?.coerceIn(5_000, 900_000) ?: 300_000

private fun whisperModel(env: Map<String, String>): String =
    env["WHISPER_MODEL"]?.takeIf { it.isNotBlank() } ?: "base"

suspend fun transcribeLocally(
    deps: ZenDeps, bytes: ByteArray, filename: String, language: String? = null,
): LocalTranscription {
    val env = deps.config.env
    val errors = mutableListOf<String>()

    // 1) Host HTTP service.
    whisperUrl(env)?.let { url ->
        try {
            val target = if (!language.isNullOrBlank() && "language=" !in url)
                url + (if ("?" in url) "&" else "?") + "language=" +
                    java.net.URLEncoder.encode(language, "UTF-8")
            else url
            val resp = deps.client.post(target) {
                timeout {
                    connectTimeoutMillis = 5_000
                    requestTimeoutMillis = whisperTimeoutMs(env)
                    socketTimeoutMillis = whisperTimeoutMs(env)
                }
                contentType(ContentType.Application.OctetStream)
                header("X-Filename", filename.take(200))
                env["WHISPER_TOKEN"]?.takeIf { it.isNotBlank() }
                    ?.let { header(HttpHeaders.Authorization, "Bearer $it") }
                setBody(bytes)
            }
            val body = resp.bodyAsText()
            if (resp.status.value in 200..299) {
                val parsed = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
                val text = parsed?.get("text")?.jsonPrimitive?.contentOrNull
                    ?: body.trim().takeIf { it.isNotEmpty() && !it.startsWith("{") }
                if (!text.isNullOrBlank()) {
                    return LocalTranscription(
                        text = text.trim(),
                        language = parsed?.get("language")?.jsonPrimitive?.contentOrNull ?: language,
                        provider = "whisper-http",
                        model = parsed?.get("model")?.jsonPrimitive?.contentOrNull ?: whisperModel(env),
                    )
                }
                errors += "whisper service at $url returned no text"
            } else {
                errors += "whisper service at $url returned ${resp.status.value}"
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errors += "whisper service at $url unreachable (${e.javaClass.simpleName})"
            whisperLog.info("whisper http fallback failed: {}", e.javaClass.simpleName)
        }
    }

    // 2) WHISPER_CMD / 3) python faster-whisper.
    val cmdResult = runWhisperCommand(env, bytes, filename, language)
    if (cmdResult.text != null) return cmdResult
    cmdResult.error?.let { errors += it }

    return LocalTranscription(
        text = null,
        error = "local transcription unavailable: " + errors.joinToString("; ") +
            ". Configure WHISPER_URL (host whisper service), WHISPER_CMD, or install faster-whisper for python3.",
    )
}

/** Splits a command line respecting single/double quotes (no shell expansion). */
internal fun splitCommand(raw: String): List<String> {
    val out = mutableListOf<String>()
    val current = StringBuilder()
    var quote: Char? = null
    for (c in raw.trim()) {
        when {
            quote != null -> if (c == quote) quote = null else current.append(c)
            c == '"' || c == '\'' -> quote = c
            c.isWhitespace() -> if (current.isNotEmpty()) { out += current.toString(); current.clear() }
            else -> current.append(c)
        }
    }
    if (current.isNotEmpty()) out += current.toString()
    return out
}

private fun whichInPath(cmd: String, path: String?): Boolean =
    if (cmd.contains('/')) File(cmd).canExecute()
    else path?.split(":")?.any { File(it, cmd).canExecute() } == true

private const val FASTER_WHISPER_SCRIPT = """
import json, os, sys
from faster_whisper import WhisperModel
model = WhisperModel(os.environ.get("WHISPER_MODEL", "base"), device="cpu", compute_type="int8")
language = os.environ.get("WHISPER_LANGUAGE") or None
segments, info = model.transcribe(sys.argv[1], language=language, vad_filter=True)
text = " ".join(s.text.strip() for s in segments).strip()
print(json.dumps({"text": text, "language": getattr(info, "language", None)}))
"""

private suspend fun runWhisperCommand(
    env: Map<String, String>, bytes: ByteArray, filename: String, language: String?,
): LocalTranscription {
    val path = env["PATH"] ?: System.getenv("PATH")
    val explicit = env["WHISPER_CMD"]?.takeIf { it.isNotBlank() }
    val (command, provider) = when {
        explicit != null -> {
            val parts = splitCommand(explicit)
            if (parts.isEmpty()) return LocalTranscription(null, error = "WHISPER_CMD is empty")
            val resolved = if (parts.first().endsWith(".py"))
                listOf(env["PYTHON_BIN"]?.takeIf { it.isNotBlank() } ?: "python3") + parts
            else parts
            resolved to "whisper-cmd"
        }
        whichInPath(env["PYTHON_BIN"]?.takeIf { it.isNotBlank() } ?: "python3", path) ->
            listOf(
                env["PYTHON_BIN"]?.takeIf { it.isNotBlank() } ?: "python3",
                "-c", FASTER_WHISPER_SCRIPT,
            ) to "faster-whisper"
        else -> return LocalTranscription(
            null,
            error = "no WHISPER_CMD set and python3/faster-whisper not installed",
        )
    }
    if (!whichInPath(command.first(), path)) {
        return LocalTranscription(null, error = "whisper command '${command.first()}' not found/executable")
    }

    val ext = filename.substringAfterLast('.', "bin").lowercase()
        .filter { it.isLetterOrDigit() }.take(8).ifEmpty { "bin" }
    return withContext(Dispatchers.IO) {
        val tmp = File.createTempFile("easydev-whisper-", ".$ext")
        try {
            tmp.writeBytes(bytes)
            val proc = ProcessBuilder(command + tmp.absolutePath)
                .redirectErrorStream(false)
                .apply {
                    // Minimal allow-listed environment: never hand the
                    // companion's provider keys/secrets to a subprocess.
                    environment().clear()
                    environment()["PATH"] = path ?: "/usr/local/bin:/usr/bin:/bin"
                    environment()["HOME"] = "/tmp"
                    environment()["LANG"] = "C.UTF-8"
                    environment()["WHISPER_MODEL"] = whisperModel(env)
                    (language ?: env["WHISPER_LANGUAGE"])?.takeIf { it.isNotBlank() }
                        ?.let { environment()["WHISPER_LANGUAGE"] = it }
                    for (name in listOf("HF_HOME", "HUGGINGFACE_HUB_CACHE", "PYTHONPATH")) {
                        (env[name] ?: System.getenv(name))?.takeIf { it.isNotBlank() }
                            ?.let { environment()[name] = it }
                    }
                }
                .start()
            val stdout = StringBuilder()
            val stderr = StringBuilder()
            val outThread = Thread {
                runCatching {
                    proc.inputStream.bufferedReader().forEachLine {
                        if (stdout.length < 1_000_000) stdout.appendLine(it)
                    }
                }
            }.apply { isDaemon = true; start() }
            val errThread = Thread {
                runCatching {
                    proc.errorStream.bufferedReader().forEachLine {
                        if (stderr.length < 8_000) stderr.appendLine(it)
                    }
                }
            }.apply { isDaemon = true; start() }
            val finished = proc.waitFor(whisperTimeoutMs(env), TimeUnit.MILLISECONDS)
            if (!finished) {
                runCatching { proc.descendants().forEach { it.destroyForcibly() } }
                proc.destroyForcibly()
            }
            outThread.join(2_000); errThread.join(2_000)
            val out = stdout.toString().trim()
            when {
                !finished -> LocalTranscription(
                    null, error = "local whisper timed out after ${whisperTimeoutMs(env)}ms",
                )
                proc.exitValue() != 0 -> LocalTranscription(
                    null,
                    error = "local whisper ($provider) failed (exit ${proc.exitValue()}): " +
                        stderr.toString().trim().lines().lastOrNull()?.take(300).orEmpty()
                            .ifBlank { "is faster-whisper installed for python3?" },
                )
                else -> {
                    val parsed = runCatching { Json.parseToJsonElement(out).jsonObject }.getOrNull()
                    val text = parsed?.get("text")?.jsonPrimitive?.contentOrNull ?: out
                    if (text.isBlank()) LocalTranscription(null, error = "local whisper produced no text")
                    else LocalTranscription(
                        text = text.trim(),
                        language = parsed?.get("language")?.jsonPrimitive?.contentOrNull ?: language,
                        provider = provider,
                        model = whisperModel(env),
                    )
                }
            }
        } catch (e: Exception) {
            LocalTranscription(null, error = "local whisper failed (${e.javaClass.simpleName}: ${e.message?.take(200)})")
        } finally {
            runCatching { tmp.delete() }
        }
    }
}
