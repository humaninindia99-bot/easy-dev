package com.easydev.companion

import kotlinx.serialization.Serializable

@Serializable data class ErrorResponse(val error: String)
@Serializable data class HealthResponse(val ok: Boolean, val version: String, val service: String = "easydev-companion")
@Serializable data class RegisterRequest(val email: String, val password: String, val name: String? = null)
@Serializable data class LoginRequest(val email: String, val password: String)
@Serializable data class RefreshRequest(val refreshToken: String)
@Serializable data class LogoutRequest(val refreshToken: String? = null)
@Serializable data class UserDto(val id: Long, val email: String, val name: String?, val createdAt: Long)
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
