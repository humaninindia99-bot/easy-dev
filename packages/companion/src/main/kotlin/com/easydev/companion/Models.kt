package com.easydev.companion

import kotlinx.serialization.Serializable

/**
 * Structured error. `error` keeps the human-readable message for backwards
 * compatibility with existing clients; `code` is the stable machine-readable
 * identifier and `requestId` correlates with the X-Request-Id header / logs.
 */
@Serializable
data class ErrorResponse(
    val error: String,
    val code: String = "error",
    val message: String = error,
    val requestId: String? = null,
)

@Serializable data class DbHealth(val ok: Boolean, val latencyMs: Long)
@Serializable data class UpstreamHealth(
    val configured: Boolean,
    val ok: Boolean,
    val latencyMs: Long? = null,
    val version: String? = null,
)

/**
 * Deep health. `ok`/`version`/`service` are the original fields; `status` is
 * "ok" | "degraded" (db fine, upstream down) | "down" (db unreachable).
 */
@Serializable
data class HealthResponse(
    val ok: Boolean,
    val version: String,
    val service: String = "easydev-companion",
    val status: String = if (ok) "ok" else "down",
    val uptimeSeconds: Long = 0,
    val db: DbHealth? = null,
    val upstream: UpstreamHealth? = null,
)

@Serializable data class RegisterRequest(val email: String, val password: String, val name: String? = null)
@Serializable data class LoginRequest(val email: String, val password: String)
@Serializable data class RefreshRequest(val refreshToken: String)
@Serializable data class LogoutRequest(val refreshToken: String? = null)
@Serializable data class UserDto(
    val id: Long, val email: String, val name: String?, val createdAt: Long,
    val role: String = "user", val banned: Boolean = false, val premium: Boolean = false,
)
@Serializable data class AuthResponse(
    val user: UserDto, val accessToken: String, val refreshToken: String,
    val tokenType: String = "Bearer", val expiresIn: Long,
)
/** token is write-only: accepted on create/update, never returned. */
@Serializable data class ServerRequest(val name: String, val url: String, val token: String? = null)
@Serializable data class ServerDto(
    val id: Long, val name: String, val url: String, val hasToken: Boolean,
    val proxyPath: String, val createdAt: Long, val updatedAt: Long,
)
@Serializable data class ServerListResponse(val servers: List<ServerDto>)
@Serializable data class OkResponse(val ok: Boolean)

@Serializable
data class AuditEventDto(
    val id: Long,
    val event: String,
    val ip: String?,
    val userAgent: String?,
    val detail: String?,
    val createdAt: Long,
)
@Serializable data class AuditListResponse(val events: List<AuditEventDto>)

@Serializable
data class SessionDto(
    /** Refresh-token family id; one per login/device. */
    val id: String,
    val createdAt: Long,
    val expiresAt: Long,
    val ip: String?,
    val userAgent: String?,
)
@Serializable data class SessionListResponse(val sessions: List<SessionDto>)

@Serializable
data class LatencySnapshot(
    val count: Long,
    val avgMs: Double,
    val maxMs: Long,
    /** Cumulative histogram bucket upper bounds (ms) -> count. */
    val buckets: Map<String, Long>,
)

@Serializable
data class MetricsSnapshot(
    val service: String = "easydev-companion",
    val version: String,
    val uptimeSeconds: Long,
    val requestsTotal: Long,
    val errorsTotal: Long,
    val clientErrorsTotal: Long,
    val rateLimitedTotal: Long,
    val authFailuresTotal: Long,
    val refreshReuseDetectedTotal: Long,
    val proxyRequestsTotal: Long,
    val proxyErrorsTotal: Long,
    val proxyRetriesTotal: Long,
    val requestsByRoute: Map<String, Long>,
    val requestsByStatusClass: Map<String, Long>,
    val latency: LatencySnapshot,
    val proxyLatency: LatencySnapshot,
    val dbPool: DbPoolSnapshot? = null,
)

@Serializable
data class DbPoolSnapshot(
    val activeConnections: Int,
    val idleConnections: Int,
    val totalConnections: Int,
    val threadsAwaitingConnection: Int,
)

// ---- Zen / Connect AI / media / admin DTOs ----
@Serializable data class GoogleAuthRequest(val idToken: String)
@Serializable data class CreateApiKeyRequest(val name: String = "default")
@Serializable data class ApiKeyDto(
    val id: Long, val name: String, val prefix: String, val createdAt: Long,
    val lastUsedAt: Long? = null, val revoked: Boolean = false,
    /** Full key, present only in the create response (shown once). */
    val key: String? = null,
)
@Serializable data class ApiKeyListResponse(val keys: List<ApiKeyDto>)
@Serializable data class UsageRecordDto(
    val id: Long, val kind: String, val alias: String?, val provider: String?, val model: String?,
    val promptTokens: Long, val completionTokens: Long, val totalTokens: Long,
    val status: String, val createdAt: Long,
)
@Serializable data class UsageResponse(
    val requestsToday: Long, val promptTokensToday: Long, val completionTokensToday: Long,
    val totalTokensToday: Long, val quotaRequestsPerMinute: Int, val quotaTokensPerDay: Long,
    val recent: List<UsageRecordDto>,
)
@Serializable data class ProviderKeyRequest(
    val provider: String, val apiKey: String? = null, val baseUrl: String? = null, val label: String? = null,
    /** Preferred model id for this connection (required in practice for `custom`). */
    val model: String? = null,
)
@Serializable data class ProviderKeyUpdateRequest(
    val apiKey: String? = null, val baseUrl: String? = null, val label: String? = null,
    val model: String? = null,
)
@Serializable data class ProviderKeyDto(
    val id: Long, val provider: String, val label: String, val baseUrl: String?,
    val masked: String, val status: String, val statusDetail: String? = null,
    val lastCheckedAt: Long? = null, val createdAt: Long, val updatedAt: Long,
    val model: String? = null,
    /** "api_key" | "oauth" | "local" — how this connection was made. */
    val authMethod: String = "api_key",
)
@Serializable data class ProviderKeyListResponse(val providers: List<ProviderKeyDto>)
@Serializable data class ProviderCatalogEntry(
    val id: String, val name: String, val baseUrl: String, val needsKey: Boolean = true,
    val docsUrl: String? = null, val oauth: Boolean = false,
    /** Subset of ["api_key","oauth","local","none"]. */
    val authMethods: List<String> = listOf("api_key"),
    /** OAuth start is usable right now (server env configured, or PKCE-only OpenRouter). */
    val oauthConfigured: Boolean = false,
    /** False for informational entries (ChatGPT Plus / Claude Pro subscriptions). */
    val connectable: Boolean = true,
    /** Honest explanation shown in UI (subscription limits, what OAuth actually grants). */
    val note: String? = null,
    val defaultModel: String? = null,
    /** Env vars an operator sets to enable OAuth for this entry, when relevant. */
    val oauthEnv: List<String> = emptyList(),
)
@Serializable data class ProviderCatalogResponse(val catalog: List<ProviderCatalogEntry>)
@Serializable data class OllamaDetectRequest(val baseUrl: String? = null)
@Serializable data class BanRequest(val banned: Boolean = true)
@Serializable data class PremiumRequest(val premium: Boolean = true)
@Serializable data class AdminLoginRequest(val username: String, val password: String)
