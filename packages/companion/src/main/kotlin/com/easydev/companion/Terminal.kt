package com.easydev.companion

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private val terminalLog = LoggerFactory.getLogger("easydev-terminal")

/**
 * Authenticated server terminal: `POST /terminal/run {command, session?,
 * timeoutMs?}` runs a real shell on the companion host.
 *
 * Safety boundaries (this is a shell, so be explicit):
 * - JWT access token only (a personal `edz_` API key cannot open a shell),
 *   banned accounts refused, one command at a time per user.
 * - Working directory is a per-user sandbox: `/tmp/easydev-terminal/<uid>`
 *   (`TERMINAL_BASE_DIR` overrides the base), with an optional named session
 *   subdirectory. `cd` persists within a session, but a session always
 *   *starts* inside its sandbox.
 * - Hard timeout (default/max 30s, `TERMINAL_TIMEOUT_MS` can only lower it),
 *   the whole process tree is killed on timeout, stdout/stderr are capped.
 * - The subprocess environment is an allow-list (PATH/HOME/TERM/LANG/…):
 *   companion secrets and provider keys are never inherited, so `env`
 *   cannot leak them. HOME/TMPDIR point inside the sandbox.
 * - `TERMINAL_ENABLED=false` disables the endpoint entirely.
 * It is not a container/VM jail: a command can still read world-readable
 * host files, reach the network, and burn CPU until the timeout. Run the
 * companion as an unprivileged user (the Docker image does) and disable
 * the endpoint if that is not acceptable.
 *
 * Default/assessment (docs/SECURITY.md): the endpoint stays enabled by
 * default only because the web/Android `/run` feature depends on it and
 * the owner has not decided otherwise. With public registration the safe
 * choices are `TERMINAL_ENABLED=false` (also disables Team bot
 * run/terminal actions and CLI engines) or moving execution into an
 * isolated container/VM per user. That decision is the site owner's;
 * do not silently flip the default and break `/run`, and do not claim
 * the sandbox directory is isolation.
 */

const val TERMINAL_MAX_TIMEOUT_MS = 30_000L
private const val TERMINAL_MAX_COMMAND_CHARS = 16_384
private const val TERMINAL_MAX_OUTPUT_BYTES = 256 * 1024

fun terminalBaseDir(env: Map<String, String>): File =
    File(env["TERMINAL_BASE_DIR"]?.takeIf { it.isNotBlank() } ?: "/tmp/easydev-terminal")

fun terminalEnabled(env: Map<String, String>): Boolean =
    env["TERMINAL_ENABLED"]?.lowercase() !in setOf("false", "0", "no", "off")

/** Session names become a directory name: keep them boring and safe. */
fun sanitizeTerminalSession(raw: String?): String? {
    val session = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return session.takeIf { it.length <= 64 && it.all { c -> c.isLetterOrDigit() || c == '-' || c == '_' } }
}

/** Sandbox root for a user (+ optional session) under [base]. */
fun terminalSandboxDir(base: File, userId: Long, session: String?): File {
    val userDir = File(base, userId.toString())
    return if (session == null) userDir else File(userDir, session)
}

/**
 * Where a session starts: the cwd saved by its last command when that is
 * still inside the sandbox, otherwise the sandbox root itself.
 */
fun resolveTerminalCwd(sandbox: File, savedCwd: String?): File {
    val root = sandbox.canonicalFile
    val saved = savedCwd?.trim()?.takeIf { it.isNotEmpty() }?.let { File(it).canonicalFile }
    return if (saved != null && saved.isDirectory &&
        (saved == root || saved.path.startsWith(root.path + File.separator))
    ) saved else root
}

data class TerminalResult(
    val exitCode: Int?,
    val stdout: String,
    val stderr: String,
    val cwd: String,
    val durationMs: Long,
    val timedOut: Boolean,
    val truncated: Boolean,
)

private class CappedCapture(private val capBytes: Int) {
    private val buffer = java.io.ByteArrayOutputStream()
    @Volatile var truncated: Boolean = false
        private set

    fun drain(stream: java.io.InputStream) {
        val chunk = ByteArray(16 * 1024)
        while (true) {
            val read = try { stream.read(chunk) } catch (e: Exception) { -1 }
            if (read < 0) break
            synchronized(buffer) {
                val room = capBytes - buffer.size()
                if (room > 0) buffer.write(chunk, 0, minOf(read, room))
                if (read > room) truncated = true
            }
        }
    }

    fun text(): String = synchronized(buffer) { String(buffer.toByteArray(), Charsets.UTF_8) }
}

/** Runs one shell command in [sandbox]; see file header for the boundaries. */
suspend fun runTerminalCommand(
    sandbox: File, command: String, timeoutMs: Long, env: Map<String, String> = emptyMap(),
): TerminalResult = withContext(Dispatchers.IO) {
    val root = sandbox.canonicalFile.apply { mkdirs() }
    val cwdFile = File(root, ".easydev-cwd")
    val startCwd = resolveTerminalCwd(root, runCatching { cwdFile.readText() }.getOrNull())
    val tmpDir = File(root, ".tmp").apply { mkdirs() }
    val shell = env["TERMINAL_SHELL"]?.takeIf { it.isNotBlank() }
        ?: listOf("/bin/bash", "/usr/bin/bash", "/bin/sh").firstOrNull { File(it).canExecute() }
        ?: "/bin/sh"
    // Resource caps where the shell supports them, then the user's command,
    // then persist the resulting cwd for the next call in this session.
    val wrapped = buildString {
        appendLine("ulimit -t 35 2>/dev/null; ulimit -f 204800 2>/dev/null; ulimit -n 512 2>/dev/null; true")
        appendLine(command)
        appendLine("__easydev_ec=\$?")
        appendLine("pwd > \"\$EASYDEV_PWD_FILE\" 2>/dev/null")
        appendLine("exit \$__easydev_ec")
    }
    val started = System.nanoTime()
    val proc = ProcessBuilder(shell, "-lc", wrapped)
        .directory(startCwd)
        .apply {
            environment().clear()
            environment()["PATH"] = env["PATH"] ?: System.getenv("PATH")
                ?: "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
            environment()["HOME"] = root.absolutePath
            environment()["TMPDIR"] = tmpDir.absolutePath
            environment()["TERM"] = "xterm-256color"
            environment()["LANG"] = "C.UTF-8"
            environment()["USER"] = "easydev"
            environment()["LOGNAME"] = "easydev"
            environment()["PWD"] = startCwd.absolutePath
            environment()["EASYDEV_PWD_FILE"] = cwdFile.absolutePath
            environment()["EASYDEV_SANDBOX"] = root.absolutePath
        }
        .start()
    // No stdin: interactive commands get EOF instead of hanging the request.
    runCatching { proc.outputStream.close() }
    val stdout = CappedCapture(TERMINAL_MAX_OUTPUT_BYTES)
    val stderr = CappedCapture(TERMINAL_MAX_OUTPUT_BYTES)
    val outThread = Thread { stdout.drain(proc.inputStream) }.apply { isDaemon = true; start() }
    val errThread = Thread { stderr.drain(proc.errorStream) }.apply { isDaemon = true; start() }
    val finished = proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
    if (!finished) {
        runCatching { proc.descendants().forEach { it.destroyForcibly() } }
        proc.destroyForcibly()
        proc.waitFor(2, TimeUnit.SECONDS)
    }
    outThread.join(2_000)
    errThread.join(2_000)
    val endCwd = resolveTerminalCwd(root, runCatching { cwdFile.readText() }.getOrNull())
    TerminalResult(
        exitCode = if (finished) proc.exitValue() else null,
        stdout = stdout.text(),
        stderr = stderr.text(),
        cwd = endCwd.absolutePath,
        durationMs = (System.nanoTime() - started) / 1_000_000,
        timedOut = !finished,
        truncated = stdout.truncated || stderr.truncated,
    )
}

fun Route.terminalRoutes(deps: ZenDeps) {
    val config = deps.config
    val env = config.env
    if (terminalEnabled(env)) terminalLog.warn(
        "terminal endpoint ENABLED: authenticated users run shell commands on this host " +
            "(per-user sandbox dir, not a container jail). Set TERMINAL_ENABLED=false or isolate " +
            "execution if registration is public. See docs/SECURITY.md",
    )
    val base = terminalBaseDir(env)
    val maxTimeoutMs = (env["TERMINAL_TIMEOUT_MS"]?.toLongOrNull() ?: TERMINAL_MAX_TIMEOUT_MS)
        .coerceIn(1_000, TERMINAL_MAX_TIMEOUT_MS)
    // One running command per user: a second concurrent call gets 429.
    val running = ConcurrentHashMap<Long, AtomicBoolean>()

    authenticate("auth-jwt") {
        get("/terminal") {
            val user = call.userId()?.let { io { deps.db.userById(it) } }
                ?: return@get call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
            if (!terminalEnabled(env))
                return@get call.respondError(HttpStatusCode.ServiceUnavailable, "terminal_disabled", "terminal is disabled (TERMINAL_ENABLED=false)")
            val sessionRaw = call.request.queryParameters["session"]
            val session = sanitizeTerminalSession(sessionRaw)
            if (sessionRaw != null && session == null)
                return@get call.respondError(HttpStatusCode.BadRequest, "validation_error", "session must be 1-64 chars of [A-Za-z0-9_-]")
            val sandbox = terminalSandboxDir(base, user.id, session)
            call.respondText(buildJsonObject {
                put("ok", true)
                put("shell", env["TERMINAL_SHELL"]?.takeIf { it.isNotBlank() } ?: "/bin/bash")
                put("cwd", sandbox.absolutePath)
                put("session", session?.let { JsonPrimitive(it) } ?: JsonPrimitive(null as String?))
                put("timeoutMs", maxTimeoutMs)
                put("maxTimeoutMs", TERMINAL_MAX_TIMEOUT_MS)
                put("run", "POST /terminal/run {command, session?, timeoutMs?}")
            }.toString(), ContentType.Application.Json)
        }

        post("/terminal/run") {
            val user = call.userId()?.let { io { deps.db.userById(it) } }
                ?: return@post call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
            if (user.banned)
                return@post call.respondError(HttpStatusCode.Forbidden, "banned", "account is banned")
            if (!terminalEnabled(env))
                return@post call.respondError(HttpStatusCode.ServiceUnavailable, "terminal_disabled", "terminal is disabled (TERMINAL_ENABLED=false)")
            val raw = runCatching { call.receiveText() }.getOrNull()
            val body = raw?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() }
                ?: return@post call.respondError(HttpStatusCode.BadRequest, "bad_request", "expected JSON body {command, session?, timeoutMs?}")
            val command = body["command"]?.jsonPrimitive?.contentOrNull
            if (command.isNullOrBlank())
                return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "command is required")
            if (command.length > TERMINAL_MAX_COMMAND_CHARS)
                return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "command too long (max $TERMINAL_MAX_COMMAND_CHARS chars)")
            val sessionRaw = body["session"]?.jsonPrimitive?.contentOrNull
            val session = sanitizeTerminalSession(sessionRaw)
            if (sessionRaw != null && session == null)
                return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "session must be 1-64 chars of [A-Za-z0-9_-]")
            val requestedTimeout = body["timeoutMs"]?.jsonPrimitive?.longOrNull
                ?: body["timeoutSeconds"]?.jsonPrimitive?.longOrNull?.times(1000)
            val timeoutMs = (requestedTimeout ?: maxTimeoutMs).coerceIn(100, maxTimeoutMs)

            val flag = running.computeIfAbsent(user.id) { AtomicBoolean(false) }
            if (!flag.compareAndSet(false, true)) {
                call.response.header("Retry-After", "5")
                return@post call.respondError(
                    HttpStatusCode.TooManyRequests, "terminal_busy",
                    "a terminal command is already running for this account",
                )
            }
            try {
                val sandbox = terminalSandboxDir(base, user.id, session)
                val result = runTerminalCommand(sandbox, command, timeoutMs, env)
                // Audit the fact, never the command text (it may hold secrets).
                audit(
                    deps.db, user.id, "terminal_run", call, config,
                    detail = "session=${session ?: "-"} exit=${result.exitCode} timedOut=${result.timedOut} " +
                        "durationMs=${result.durationMs} commandChars=${command.length}",
                )
                terminalLog.info(
                    "terminal user={} session={} exit={} timedOut={} durationMs={}",
                    user.id, session ?: "-", result.exitCode, result.timedOut, result.durationMs,
                )
                call.respondText(buildJsonObject {
                    put("ok", !result.timedOut && result.exitCode == 0)
                    put("exitCode", result.exitCode?.let { JsonPrimitive(it) } ?: JsonPrimitive(null as Int?))
                    put("stdout", result.stdout)
                    put("stderr", result.stderr)
                    put("output", result.stdout + result.stderr)
                    put("cwd", result.cwd)
                    put("session", session?.let { JsonPrimitive(it) } ?: JsonPrimitive(null as String?))
                    put("durationMs", result.durationMs)
                    put("timedOut", result.timedOut)
                    put("truncated", result.truncated)
                    put("timeoutMs", timeoutMs)
                }.toString(), ContentType.Application.Json)
            } finally {
                flag.set(false)
            }
        }
    }
}
