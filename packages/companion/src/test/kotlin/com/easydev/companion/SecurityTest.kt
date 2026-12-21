package com.easydev.companion

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class SecurityTest {
    @Test fun bcryptHashAndVerify() {
        val hash = hashPassword("correct horse battery staple")
        assertTrue(hash.startsWith("\$2"))
        assertTrue(verifyPassword("correct horse battery staple", hash))
        assertFalse(verifyPassword("wrong password", hash))
        assertFalse(verifyPassword("anything", "not-a-bcrypt-hash"))
    }

    @Test fun aesGcmRoundTripAndTamperDetection() {
        val key = "test-encryption-key"
        val encrypted = encryptToken("easydev-server-secret", key)
        assertNotEquals("easydev-server-secret", encrypted)
        assertEquals("easydev-server-secret", decryptToken(encrypted, key))
        // different IV each time
        assertNotEquals(encrypted, encryptToken("easydev-server-secret", key))
        // wrong key / tampered ciphertext must fail, not return garbage
        assertFailsWith<Exception> { decryptToken(encrypted, "other-key") }
        val tampered = encrypted.dropLast(4) + "AAAA"
        assertFailsWith<Exception> { decryptToken(tampered, key) }
    }

    @Test fun aesGcmWithBase64Key() {
        val key = java.util.Base64.getEncoder().encodeToString(ByteArray(32) { it.toByte() })
        assertEquals("token", decryptToken(encryptToken("token", key), key))
    }

    @Test fun jwtIssueAndVerify() {
        val token = issueAccessToken(42, "a@b.co", "jwt-secret", 900)
        val decoded = verifyAccessToken(token, "jwt-secret")
        assertEquals("42", decoded?.subject)
        assertEquals("a@b.co", decoded?.getClaim("email")?.asString())
        assertNull(verifyAccessToken(token, "wrong-secret"))
        assertNull(verifyAccessToken("not.a.jwt", "jwt-secret"))
        assertNull(verifyAccessToken(issueAccessToken(42, "a@b.co", "jwt-secret", -10), "jwt-secret"))
    }

    @Test fun refreshTokenHashing() {
        val token = newRefreshToken()
        assertTrue(token.length >= 40)
        assertNotEquals(token, hashToken(token))
        assertEquals(hashToken(token), hashToken(token))
        assertNotEquals(newRefreshToken(), newRefreshToken())
    }
}
