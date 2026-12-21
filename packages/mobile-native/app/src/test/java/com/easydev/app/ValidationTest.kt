package com.easydev.app

import com.easydev.app.domain.ApiValidation
import com.easydev.app.domain.CompanionDefaults
import com.easydev.app.domain.QrImport
import com.easydev.app.domain.Urls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ValidationTest {

    // ---- URL normalization ------------------------------------------------

    @Test fun normalizeAddsHttpsScheme() {
        assertEquals("https://192.168.1.10:4096", Urls.normalize("192.168.1.10:4096"))
    }

    @Test fun normalizeTrimsAndStripsTrailingSlash() {
        assertEquals("http://example.com:4096", Urls.normalize("  http://example.com:4096/  "))
    }

    @Test fun normalizeKeepsHttps() {
        assertEquals("https://vps.example.com", Urls.normalize("https://vps.example.com/"))
    }

    @Test fun normalizeStripsPastedHealthPath() {
        assertEquals("http://host:4096", Urls.normalize("http://host:4096/global/health"))
        assertEquals("https://host:4096", Urls.normalize("host:4096/health"))
    }

    @Test fun normalizeRejectsBlankAndSpaces() {
        assertNull(Urls.normalize(""))
        assertNull(Urls.normalize("   "))
        assertNull(Urls.normalize(null))
        assertNull(Urls.normalize("not a url"))
    }

    @Test fun normalizeRejectsBadPort() {
        assertNull(Urls.normalize("host:99999"))
        assertNull(Urls.normalize("host:abc"))
        assertEquals("https://host:4096", Urls.normalize("host:4096"))
    }

    // ---- HTML / JSON validation -------------------------------------------

    @Test fun htmlContentTypeIsRejected() {
        assertTrue(ApiValidation.looksLikeHtml("text/html; charset=utf-8", "<html>"))
        assertEquals(
            ApiValidation.HTML_ERROR,
            ApiValidation.validate("text/html", "<!doctype html><html></html>"),
        )
    }

    @Test fun htmlBodyIsRejectedEvenWithJsonContentType() {
        assertEquals(
            ApiValidation.HTML_ERROR,
            ApiValidation.validate("application/json", "  <!DOCTYPE html><html><body>hi</body></html>"),
        )
        assertEquals(
            ApiValidation.HTML_ERROR,
            ApiValidation.validate(null, "<html><head><title>x</title></head></html>"),
        )
    }

    @Test fun jsonBodyPasses() {
        assertNull(ApiValidation.validate("application/json", """{"healthy":true,"version":"0.1.0"}"""))
        assertNull(ApiValidation.validate("application/json", """[{"id":"ses_1"}]"""))
        assertFalse(ApiValidation.looksLikeHtml("application/json", """{"ok":true}"""))
    }

    @Test fun nonJsonBodyFailsWhenJsonExpected() {
        assertTrue(ApiValidation.validate("text/plain", "hello") != null)
        assertNull(ApiValidation.validate("text/plain", "hello", expectJson = false))
    }

    @Test fun healthParsingSupportsBothShapes() {
        val a = ApiValidation.parseHealth("""{"ok":true,"version":"1.2.3"}""")
        assertEquals(true, a?.ok)
        assertEquals("1.2.3", a?.version)
        val b = ApiValidation.parseHealth("""{"healthy":true,"version":"0.1.0"}""")
        assertEquals(true, b?.ok)
        assertEquals("0.1.0", b?.version)
        assertNull(ApiValidation.parseHealth("<html></html>"))
        assertNull(ApiValidation.parseHealth("""{"nope":1}"""))
    }

    // ---- QR import -----------------------------------------------------------

    @Test fun qrJsonPayload() {
        val imported = QrImport.parse("""{"url":"http://10.0.0.5:4096","token":"s3cret","name":"VPS"}""")
        assertEquals("http://10.0.0.5:4096", imported?.url)
        assertEquals("s3cret", imported?.token)
        assertEquals("VPS", imported?.name)
    }

    @Test fun qrDeepLinkPayload() {
        val imported = QrImport.parse(
            "easydev://connect?url=http%3A%2F%2F10.0.0.5%3A4096&token=abc&name=Home"
        )
        assertEquals("http://10.0.0.5:4096", imported?.url)
        assertEquals("abc", imported?.token)
        assertEquals("Home", imported?.name)
    }

    @Test fun companionDefaultAndProxyBase() {
        assertEquals("https://easy-dev.aivern.online", CompanionDefaults.DEFAULT_URL)
        assertEquals(
            "https://easy-dev.aivern.online/proxy/7",
            CompanionDefaults.proxyBase(CompanionDefaults.DEFAULT_URL, 7),
        )
        assertEquals(
            "https://companion.example.com/proxy/3",
            CompanionDefaults.proxyBase("https://companion.example.com/", 3),
        )
        assertTrue(CompanionDefaults.isValidEmail("user@example.com"))
        assertFalse(CompanionDefaults.isValidEmail("not-an-email"))
        assertFalse(CompanionDefaults.isValidEmail("a@b"))
    }

    @Test fun qrPlainUrlPayload() {
        assertEquals("https://host:4096", QrImport.parse("host:4096")?.url)
        assertNull(QrImport.parse(""))
        assertNull(QrImport.parse("   "))
    }
}
