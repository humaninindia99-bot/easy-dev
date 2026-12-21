package com.easydev.companion

import at.favre.lib.crypto.bcrypt.BCrypt
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.auth0.jwt.exceptions.JWTVerificationException
import com.auth0.jwt.interfaces.DecodedJWT
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Date
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

const val JWT_ISSUER = "easydev-companion"
const val JWT_AUDIENCE = "easydev-clients"
const val VERSION = "0.2.0"

// ---- passwords (bcrypt) ----
fun hashPassword(password: String): String =
    BCrypt.withDefaults().hashToString(12, password.toCharArray())

fun verifyPassword(password: String, hash: String): Boolean =
    runCatching { BCrypt.verifyer().verify(password.toCharArray(), hash).verified }.getOrDefault(false)

// ---- AES-256-GCM for stored easydev server tokens ----
/** Key material: base64 32-byte key if given, otherwise SHA-256 of the passphrase. */
fun aesKey(encryptionKey: String): SecretKeySpec {
    val raw = runCatching { Base64.getDecoder().decode(encryptionKey) }.getOrNull()
    val bytes = if (raw != null && raw.size == 32) raw
        else MessageDigest.getInstance("SHA-256").digest(encryptionKey.toByteArray(Charsets.UTF_8))
    return SecretKeySpec(bytes, "AES")
}

/** Returns base64(iv || ciphertext||tag). */
fun encryptToken(plaintext: String, encryptionKey: String): String {
    val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, aesKey(encryptionKey), GCMParameterSpec(128, iv))
    val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
    return Base64.getEncoder().encodeToString(iv + ct)
}

fun decryptToken(encoded: String, encryptionKey: String): String {
    val all = Base64.getDecoder().decode(encoded)
    require(all.size > 12) { "ciphertext too short" }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, aesKey(encryptionKey), GCMParameterSpec(128, all.copyOfRange(0, 12)))
    return String(cipher.doFinal(all.copyOfRange(12, all.size)), Charsets.UTF_8)
}

// ---- JWT access tokens + opaque refresh tokens ----
fun issueAccessToken(userId: Long, email: String, secret: String, ttlSeconds: Long): String {
    val now = System.currentTimeMillis()
    return JWT.create()
        .withIssuer(JWT_ISSUER)
        .withAudience(JWT_AUDIENCE)
        .withSubject(userId.toString())
        .withClaim("email", email)
        .withClaim("type", "access")
        .withJWTId(UUID.randomUUID().toString())
        .withIssuedAt(Date(now))
        .withExpiresAt(Date(now + ttlSeconds * 1000))
        .sign(Algorithm.HMAC256(secret))
}

fun verifyAccessToken(token: String, secret: String): DecodedJWT? = try {
    JWT.require(Algorithm.HMAC256(secret))
        .withIssuer(JWT_ISSUER).withAudience(JWT_AUDIENCE)
        .withClaim("type", "access")
        .build().verify(token)
} catch (e: JWTVerificationException) {
    null
}

/** Short-lived website admin-panel token (type=admin, subject=admin). */
fun issueAdminToken(secret: String, ttlSeconds: Long = 12 * 3600): String {
    val now = System.currentTimeMillis()
    return JWT.create()
        .withIssuer(JWT_ISSUER).withAudience(JWT_AUDIENCE)
        .withSubject("admin").withClaim("type", "admin")
        .withJWTId(UUID.randomUUID().toString())
        .withIssuedAt(Date(now)).withExpiresAt(Date(now + ttlSeconds * 1000))
        .sign(Algorithm.HMAC256(secret))
}

fun verifyAdminToken(token: String, secret: String): Boolean = try {
    JWT.require(Algorithm.HMAC256(secret))
        .withIssuer(JWT_ISSUER).withAudience(JWT_AUDIENCE)
        .withSubject("admin").withClaim("type", "admin")
        .build().verify(token); true
} catch (e: JWTVerificationException) { false }

fun newRefreshToken(): String {
    val bytes = ByteArray(48).also { SecureRandom().nextBytes(it) }
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}

/** Refresh tokens are stored only as SHA-256 hashes. */
fun hashToken(token: String): String =
    Base64.getUrlEncoder().withoutPadding()
        .encodeToString(MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8)))
