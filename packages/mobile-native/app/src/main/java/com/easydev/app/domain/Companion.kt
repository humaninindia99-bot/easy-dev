package com.easydev.app.domain

/** Companion (account) server defaults and pure URL helpers. */
object CompanionDefaults {
    /** Pre-filled companion endpoint: works out of the box, editable in the app. */
    const val DEFAULT_URL = "https://easy-dev.aivern.online"
    private const val LEGACY_URL = "http://116.203.60.242:18099"
    private const val LEGACY_HTTPS_URL = "https://easy-dev.aivern.online:8444"

    /** Stored sessions on old endpoints move to the no-port HTTPS domain. */
    fun migrate(url: String): String =
        when (url.trim().trimEnd('/')) {
            LEGACY_URL, LEGACY_HTTPS_URL -> DEFAULT_URL
            else -> url
        }

    /** Proxy base for an Easy Dev server registered on the companion. */
    fun proxyBase(companionUrl: String, serverId: Long): String {
        val base = Urls.normalize(companionUrl) ?: companionUrl.trimEnd('/')
        return "$base/proxy/$serverId"
    }

    fun isValidEmail(email: String): Boolean {
        val e = email.trim()
        return e.length in 3..254 && e.contains('@') &&
            e.substringBefore('@').isNotEmpty() &&
            e.substringAfter('@').contains('.') &&
            e.none { it.isWhitespace() }
    }
}

data class CompanionUser(val id: Long, val email: String, val name: String?)

data class CompanionServer(
    val id: Long,
    val name: String,
    val url: String,
    val hasToken: Boolean = false,
    val proxyPath: String = "",
)

data class AuthTokens(
    val user: CompanionUser,
    val accessToken: String,
    val refreshToken: String,
    val expiresInSeconds: Long,
)
