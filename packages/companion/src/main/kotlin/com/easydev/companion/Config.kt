package com.easydev.companion

import java.io.File
import java.security.SecureRandom
import java.util.Base64
import java.util.Properties

data class AppConfig(
    val port: Int = 8080,
    val jwtSecret: String,
    val encryptionKey: String,
    /** Filesystem path of the SQLite database. */
    val dbPath: String,
    val apkUrl: String = "https://github.com/humaninindia99-bot/easy-dev/releases/latest",
    val trustProxy: Boolean = false,
    val defaultEasydevUrl: String? = null,
    val defaultEasydevToken: String? = null,
    val accessTokenTtlSeconds: Long = 15 * 60,
    val refreshTokenTtlSeconds: Long = 30L * 24 * 3600,
)

/**
 * Env: PORT, JWT_SECRET, ENCRYPTION_KEY, DB_URL (jdbc:sqlite:/path or plain path),
 * APK_URL, TRUST_PROXY. Missing JWT_SECRET / ENCRYPTION_KEY are generated once and
 * persisted next to the database (secrets.properties, owner-only where possible),
 * so restarts keep existing logins and encrypted server tokens readable.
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

    return AppConfig(
        port = env["PORT"]?.toIntOrNull() ?: 8080,
        jwtSecret = secret("JWT_SECRET"),
        encryptionKey = secret("ENCRYPTION_KEY"),
        dbPath = dbPath,
        apkUrl = env["APK_URL"]?.takeIf { it.isNotBlank() }
            ?: "https://github.com/humaninindia99-bot/easy-dev/releases/latest",
        trustProxy = env["TRUST_PROXY"] == "true" || env["TRUST_PROXY"] == "1",
        defaultEasydevUrl = env["DEFAULT_EASYDEV_URL"]?.takeIf { it.isNotBlank() },
        defaultEasydevToken = env["DEFAULT_EASYDEV_TOKEN"]?.takeIf { it.isNotBlank() },
    )
}
