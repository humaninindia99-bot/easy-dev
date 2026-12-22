package com.easydev.app.network

import com.easydev.app.domain.ApiValidation
import com.easydev.app.domain.AuthTokens
import com.easydev.app.domain.CompanionServer
import com.easydev.app.domain.CompanionUser
import com.easydev.app.domain.Urls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.SocketTimeoutException

/**
 * Companion account server client:
 *   POST /auth/register {email,password,name?} -> {user,accessToken,refreshToken,expiresIn}
 *   POST /auth/login    {email,password}       -> same
 *   POST /auth/refresh  {refreshToken}         -> rotated tokens
 *   POST /auth/logout   {refreshToken}
 *   GET  /me, GET /servers -> {servers:[{id,name,url,hasToken,proxyPath}]}
 *   POST /servers {name,url,token?}
 * Chat then goes through {companion}/proxy/{serverId} with Bearer <accessToken>.
 */
class CompanionApi(companionUrl: String) {
    val baseUrl: String = Urls.normalize(companionUrl) ?: companionUrl.trimEnd('/')

    private suspend fun call(
        method: String,
        path: String,
        body: JSONObject? = null,
        accessToken: String? = null,
    ): JSONObject = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url(baseUrl + path)
            .header("Accept", "application/json")
            .header("User-Agent", "EasyDev-Android/1.0")
        if (!accessToken.isNullOrBlank()) builder.header("Authorization", "Bearer $accessToken")
        when (method) {
            "GET" -> builder.get()
            "DELETE" -> builder.delete()
            else -> builder.method(
                method,
                (body?.toString() ?: "{}").toRequestBody("application/json; charset=utf-8".toMediaType()),
            )
        }
        val response = try {
            Api.client.newCall(builder.build()).execute()
        } catch (e: SocketTimeoutException) {
            throw ApiException("Timed out reaching companion server at $baseUrl. Retry.")
        } catch (e: Exception) {
            throw ApiException(
                "Cannot reach companion server at $baseUrl (${e.message ?: "network error"})."
            )
        }
        response.use {
            val text = try {
                it.body?.string() ?: ""
            } catch (e: Exception) {
                throw ApiException(
                    "Connection dropped while reading the companion response. Retry."
                )
            }
            if (ApiValidation.looksLikeHtml(it.header("Content-Type"), text)) {
                throw ApiException(ApiValidation.HTML_ERROR, it.code)
            }
            val json = if (text.isBlank()) JSONObject() else try {
                JSONObject(text)
            } catch (e: Exception) {
                throw ApiException("Unexpected response from companion server: ${text.take(160)}", it.code)
            }
            if (!it.isSuccessful) {
                throw ApiException(json.optString("error").ifBlank { "HTTP ${it.code}" }, it.code)
            }
            json
        }
    }

    private fun parseTokens(json: JSONObject): AuthTokens {
        val user = json.optJSONObject("user") ?: JSONObject()
        return AuthTokens(
            user = CompanionUser(
                id = user.optLong("id"),
                email = user.optString("email"),
                name = user.optString("name").ifBlank { null },
            ),
            accessToken = json.optString("accessToken"),
            refreshToken = json.optString("refreshToken"),
            expiresInSeconds = json.optLong("expiresIn", 3600),
        )
    }

    suspend fun register(email: String, password: String, name: String?): AuthTokens {
        val body = JSONObject().put("email", email.trim()).put("password", password)
        if (!name.isNullOrBlank()) body.put("name", name.trim())
        return parseTokens(call("POST", "/auth/register", body))
    }

    suspend fun login(email: String, password: String): AuthTokens =
        parseTokens(
            call("POST", "/auth/login", JSONObject().put("email", email.trim()).put("password", password))
        )

    /** POST /auth/google {idToken} -> same token payload as login. */
    suspend fun loginWithGoogle(idToken: String): AuthTokens =
        parseTokens(call("POST", "/auth/google", JSONObject().put("idToken", idToken)))

    /** POST /auth/oauth/exchange {code} -> tokens (browser OAuth return). */
    suspend fun exchangeOAuthCode(code: String): AuthTokens =
        parseTokens(call("POST", "/auth/oauth/exchange", JSONObject().put("code", code)))

    suspend fun refresh(refreshToken: String): AuthTokens =
        parseTokens(call("POST", "/auth/refresh", JSONObject().put("refreshToken", refreshToken)))

    suspend fun logout(refreshToken: String) {
        runCatching { call("POST", "/auth/logout", JSONObject().put("refreshToken", refreshToken)) }
    }

    suspend fun servers(accessToken: String): List<CompanionServer> {
        val json = call("GET", "/servers", accessToken = accessToken)
        val arr = json.optJSONArray("servers") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            CompanionServer(
                id = o.optLong("id"),
                name = o.optString("name", "Easy Dev server"),
                url = o.optString("url"),
                hasToken = o.optBoolean("hasToken"),
                proxyPath = o.optString("proxyPath"),
            )
        }
    }

    suspend fun createServer(
        accessToken: String,
        name: String,
        url: String,
        token: String?,
    ): CompanionServer {
        val body = JSONObject().put("name", name).put("url", url)
        if (!token.isNullOrBlank()) body.put("token", token)
        val o = call("POST", "/servers", body, accessToken)
        return CompanionServer(
            id = o.optLong("id"),
            name = o.optString("name", name),
            url = o.optString("url", url),
            hasToken = o.optBoolean("hasToken"),
            proxyPath = o.optString("proxyPath"),
        )
    }
}
