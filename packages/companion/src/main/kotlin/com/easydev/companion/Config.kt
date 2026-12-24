package com.easydev.companion

import java.io.File
import java.security.SecureRandom
import java.util.Base64
import java.util.Properties

data class AppConfig(
    val port: Int = 8080,
    /** Bind address; HOST=127.0.0.1 behind the HTTPS reverse proxy. */
    val host: String = "0.0.0.0",
    val jwtSecret: String,
    val encryptionKey: String,
    /** Filesystem path of the SQLite database. */
    val dbPath: String,
    val apkUrl: String = "https://github.com/humaninindia99-bot/easy-dev-release/releases/tag/v1.0.3",
    val trustProxy: Boolean = false,
    val defaultEasydevUrl: String? = null,
    val defaultEasydevToken: String? = null,
    val accessTokenTtlSeconds: Long = 15 * 60,
    val refreshTokenTtlSeconds: Long = 30L * 24 * 3600,
    // --- database pool ---
    /** Bounded HikariCP pool size. SQLite/WAL: many readers, one writer. */
    val dbPoolSize: Int = 8,
    /** How long a writer waits for the SQLite write lock before failing. */
    val dbBusyTimeoutMs: Int = 5_000,
    // --- request handling ---
    /** Overall timeout for non-proxy API requests (proxy/SSE excluded). */
    val requestTimeoutMs: Long = 30_000,
    /** Max JSON body size for companion API endpoints. */
    val maxBodyBytes: Long = 1_048_576,
    /** Max buffered request body size for proxied calls. */
    val proxyMaxBodyBytes: Long = 32L * 1_048_576,
    // --- upstream (easydev server) proxy ---
    val proxyConnectTimeoutMs: Long = 10_000,
    /** Max inactivity gap on an upstream response before it is aborted. */
    val proxySocketTimeoutMs: Long = 120_000,
    /** Overall upstream request timeout for non-streaming proxy calls. */
    val proxyRequestTimeoutMs: Long = 15 * 60_000,
    /** SSE comment heartbeat sent to the client while upstream is idle. 0 = off. */
    val sseHeartbeatMs: Long = 15_000,
    /** Attempts (incl. first) for idempotent GET/HEAD proxy + health calls. */
    val upstreamRetryAttempts: Int = 3,
    val upstreamRetryBaseDelayMs: Long = 200,
    // --- health ---
    val healthUpstreamTimeoutMs: Long = 2_000,
    /** Upstream health result cache; protects easydev from health-check spam. */
    val healthCacheMs: Long = 5_000,
    // --- rate limiting (per minute, sliding window) ---
    val authRateLimitPerMinute: Int = 20,
    val generalRateLimitPerMinute: Int = 600,
    /** Additional limit keyed by authenticated user id. */
    val userRateLimitPerMinute: Int = 1_200,
    // --- metrics ---
    /** If set, /metrics also accepts this token (X-Metrics-Token or Bearer). */
    val metricsToken: String? = null,
    /** Allow /metrics from loopback without a token (ignored when trustProxy). */
    val metricsAllowLocalhost: Boolean = true,
    // --- refresh tokens ---
    /**
     * Grace window after a refresh-token rotation during which presenting the
     * old token again is treated as a client retry instead of token reuse.
     * 0 (default) = strict: any reuse revokes the whole token family.
     */
    val refreshReuseLeewayMs: Long = 0,
    /** Audit log rows older than this are pruned at startup. */
    val auditRetentionDays: Long = 180,
    // --- shutdown ---
    val shutdownGraceMs: Long = 5_000,
    val shutdownTimeoutMs: Long = 15_000,
    // --- Zen gateway / Connect AI / media / admin ---
    /** Raw environment, read by the Zen provider pool (keys never logged). */
    val env: Map<String, String> = emptyMap(),
    /** Kill switch for the Zen gateway (`ZEN_ENABLED=false` disables the /v1 endpoints). */
    val zenEnabled: Boolean = true,
    /** Per-user Zen quota: requests per minute. */
    val zenQuotaRequestsPerMinute: Int = 20,
    /** Per-user Zen quota: total tokens per UTC day (premium accounts are exempt). */
    val zenQuotaTokensPerDay: Long = 200_000,
    /** Google OAuth web client id; null disables Google sign-in (501). */
    val googleClientId: String? = null,
    /** Google OAuth web client secret (auth-code flow); null -> that flow is 501. Never logged/returned. */
    val googleClientSecret: String? = null,
    /** GitHub OAuth app client id/secret; null disables GitHub OAuth (501). Secret never logged/returned. */
    val githubClientId: String? = null,
    val githubClientSecret: String? = null,
    /** Pollinations image generation base (server-side fetch); override for tests/self-host. */
    val pollinationsBaseUrl: String = "https://image.pollinations.ai",
    /** Optional Pollinations token, sent as a header only (never in URLs/logs). */
    val pollinationsToken: String? = null,
    /** Max bytes accepted from the image-generation upstream. */
    val generatedImageMaxBytes: Long = 12L * 1_048_576,
    /** Emails (lowercase) with the admin role. */
    val adminEmails: Set<String> = emptySet(),
    /** Website admin-panel username (env ADMIN_USERNAME, default "admin"). */
    val adminUsername: String = "admin",
    /** Bcrypt hash of the admin-panel password (env ADMIN_PASSWORD_HASH); null disables admin login. */
    val adminPasswordHash: String? = null,
    /** Public base URL of this companion (OAuth callbacks); null = derive from request. */
    val publicBaseUrl: String? = null,
    /** Show the test-mode banner on the website. */
    val testMode: Boolean = false,
    /** Max media upload size in bytes. */
    val mediaMaxBytes: Long = 25L * 1_048_576,
    /** Media files older than this are deleted by the cleanup job. */
    val mediaRetentionHours: Long = 72,
    /** Directory for uploaded media; null = `<db dir>/media`. */
    val mediaDir: String? = null,
    /** DEMO_OFFLINE=true: Zen serves only local Ollama models. */
    val demoOffline: Boolean = false,
    /** Ollama base URL (loopback only in prod). Default http://127.0.0.1:11434. */
    val ollamaBaseUrl: String = "http://127.0.0.1:11434",
    /** Test-only: inject a mock HTTP engine instead of CIO. Never set in prod. */
    val testHttpEngine: io.ktor.client.engine.HttpClientEngine? = null,
)

/**
 * Env: PORT, JWT_SECRET, ENCRYPTION_KEY, DB_URL (jdbc:sqlite:/path or plain path),
 * APK_URL, TRUST_PROXY, DEFAULT_EASYDEV_URL, DEFAULT_EASYDEV_TOKEN, METRICS_TOKEN,
 * DB_POOL_SIZE, REQUEST_TIMEOUT_MS, AUTH_RATE_LIMIT_PER_MINUTE,
 * GENERAL_RATE_LIMIT_PER_MINUTE, USER_RATE_LIMIT_PER_MINUTE,
 * REFRESH_REUSE_LEEWAY_MS, SSE_HEARTBEAT_MS, UPSTREAM_RETRY_ATTEMPTS.
 * Missing JWT_SECRET / ENCRYPTION_KEY are generated once and persisted next to
 * the database (secrets.properties, owner-only where possible), so restarts keep
 * existing logins and encrypted server tokens readable.
 */
fun loadConfig(env: Map<String, String> = System.getenv()): AppConfig {
    val dbUrl = env["DB_URL"]?.takeIf { it.isNotBlank() } ?: "jdbc:sqlite:data/companion.db"
    val dbPath = dbUrl.removePrefix("jdbc:sqlite:")
    val dbFile = File(dbPath)
    dbFile.parentFile?.mkdirs()
    val secretsFile = File(dbFile.parentFile ?: File("."), "secrets.properties")
    val persisted = Properties()
    if (secretsFile.exists()) secretsFile.inputStream().use { persisted.load(it) }

    fun secret(name: String): String {
        env[name]?.takeIf { it.isNotBlank() }?.let { return it }
        persisted.getProperty(name)?.takeIf { it.isNotBlank() }?.let { return it }
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val value = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        persisted.setProperty(name, value)
        secretsFile.outputStream().use { persisted.store(it, "Easy Dev companion secrets - keep private, back up with the database") }
        runCatching { secretsFile.setReadable(false, false); secretsFile.setReadable(true, true) }
        runCatching { secretsFile.setWritable(false, false); secretsFile.setWritable(true, true) }
        System.err.println("companion: generated $name and persisted it to ${secretsFile.path}")
        return value
    }

    fun longEnv(name: String, default: Long): Long =
        env[name]?.toLongOrNull()?.takeIf { it >= 0 } ?: default
    fun intEnv(name: String, default: Int): Int =
        env[name]?.toIntOrNull()?.takeIf { it > 0 } ?: default

    return AppConfig(
        port = env["PORT"]?.toIntOrNull() ?: 8080,
        host = env["HOST"]?.takeIf { it.isNotBlank() } ?: "0.0.0.0",
        jwtSecret = secret("JWT_SECRET"),
        encryptionKey = secret("ENCRYPTION_KEY"),
        dbPath = dbPath,
        apkUrl = env["APK_URL"]?.takeIf { it.isNotBlank() }
            ?: "https://github.com/humaninindia99-bot/easy-dev-release/releases/tag/v1.0.3",
        trustProxy = env["TRUST_PROXY"] == "true" || env["TRUST_PROXY"] == "1",
        defaultEasydevUrl = env["DEFAULT_EASYDEV_URL"]?.takeIf { it.isNotBlank() }?.trimEnd('/'),
        defaultEasydevToken = env["DEFAULT_EASYDEV_TOKEN"]?.takeIf { it.isNotBlank() },
        dbPoolSize = intEnv("DB_POOL_SIZE", 8).coerceIn(1, 64),
        requestTimeoutMs = longEnv("REQUEST_TIMEOUT_MS", 30_000),
        sseHeartbeatMs = longEnv("SSE_HEARTBEAT_MS", 15_000),
        upstreamRetryAttempts = intEnv("UPSTREAM_RETRY_ATTEMPTS", 3).coerceIn(1, 10),
        authRateLimitPerMinute = intEnv("AUTH_RATE_LIMIT_PER_MINUTE", 20),
        generalRateLimitPerMinute = intEnv("GENERAL_RATE_LIMIT_PER_MINUTE", 600),
        userRateLimitPerMinute = intEnv("USER_RATE_LIMIT_PER_MINUTE", 1_200),
        metricsToken = env["METRICS_TOKEN"]?.takeIf { it.isNotBlank() },
        refreshReuseLeewayMs = longEnv("REFRESH_REUSE_LEEWAY_MS", 0),
        env = env,
        zenEnabled = env["ZEN_ENABLED"]?.lowercase() !in setOf("false", "0", "no", "off"),
        zenQuotaRequestsPerMinute = intEnv("ZEN_QUOTA_REQUESTS_PER_MINUTE", 20),
        zenQuotaTokensPerDay = longEnv("ZEN_QUOTA_TOKENS_PER_DAY", 200_000),
        googleClientId = env["GOOGLE_CLIENT_ID"]?.takeIf { it.isNotBlank() }
            ?: "1059037159060-9ddie1lm18414cvkulifn2dc4ag69qja.apps.googleusercontent.com",
        googleClientSecret = env["GOOGLE_CLIENT_SECRET"]?.takeIf { it.isNotBlank() },
        githubClientId = (env["GITHUB_CLIENT_ID"] ?: env["GITHUB_OAUTH_CLIENT_ID"])?.takeIf { it.isNotBlank() },
        githubClientSecret = (env["GITHUB_CLIENT_SECRET"] ?: env["GITHUB_OAUTH_CLIENT_SECRET"])?.takeIf { it.isNotBlank() },
        pollinationsBaseUrl = env["POLLINATIONS_BASE_URL"]?.takeIf { it.isNotBlank() }?.trimEnd('/')
            ?: "https://image.pollinations.ai",
        pollinationsToken = env["POLLINATIONS_TOKEN"]?.takeIf { it.isNotBlank() },
        generatedImageMaxBytes = longEnv("GENERATED_IMAGE_MAX_BYTES", 12L * 1_048_576).coerceAtLeast(1024),
        adminEmails = env["ADMIN_EMAILS"]?.split(",")?.map { it.trim().lowercase() }
            ?.filter { it.isNotEmpty() }?.toSet() ?: emptySet(),
        adminUsername = env["ADMIN_USERNAME"]?.takeIf { it.isNotBlank() } ?: "admin",
        adminPasswordHash = env["ADMIN_PASSWORD_HASH"]?.takeIf { it.isNotBlank() },
        publicBaseUrl = env["PUBLIC_BASE_URL"]?.takeIf { it.isNotBlank() }?.trimEnd('/'),
        testMode = env["TEST_MODE"]?.lowercase() in setOf("true", "1", "yes") ||
            env["ZEN_TEST_MODE"]?.lowercase() in setOf("true", "1", "yes"),
        mediaMaxBytes = longEnv("MEDIA_MAX_BYTES", 25L * 1_048_576).coerceAtLeast(1024),
        mediaRetentionHours = longEnv("MEDIA_RETENTION_HOURS", 72),
        mediaDir = env["MEDIA_DIR"]?.takeIf { it.isNotBlank() },
        demoOffline = demoOffline(env),
        ollamaBaseUrl = ollamaBaseUrl(env),
    )
}
