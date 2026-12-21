package com.easydev.app.domain

/** Pure-Kotlin helpers (no Android deps) so they are unit-testable on the JVM. */

object Urls {
    /**
     * Normalize a user-entered server address:
     *  - trims whitespace and trailing slashes
     *  - adds https:// when no scheme is present (cleartext is off)
     *  - strips a trailing /health or /global/health the user may have pasted
     *  - rejects blanks / strings with spaces
     * Returns null when the input cannot be a server URL.
     */
    fun normalize(raw: String?): String? {
        var u = (raw ?: "").trim()
        if (u.isEmpty()) return null
        if (u.any { it.isWhitespace() }) return null
        // Strip query/fragment pasted by accident.
        u = u.substringBefore('?').substringBefore('#')
        u = u.trimEnd('/')
        for (suffix in listOf("/global/health", "/health")) {
            if (u.endsWith(suffix, ignoreCase = true)) {
                u = u.dropLast(suffix.length).trimEnd('/')
                break
            }
        }
        if (!u.startsWith("http://", ignoreCase = true) && !u.startsWith("https://", ignoreCase = true)) {
            u = "https://$u"
        }
        // Our hosted endpoint is HTTPS-only, no port, never the raw IP.
        val lower = u.lowercase()
        if (lower.startsWith("http://easy-dev.aivern.online") ||
            lower.startsWith("https://easy-dev.aivern.online:8444") ||
            lower.startsWith("http://116.203.60.242:18099")
        ) {
            val path = u.substringAfter("://").substringAfter('/', "")
            u = "https://easy-dev.aivern.online" + if (path.isEmpty()) "" else "/$path"
        }
        // Must have a host part after the scheme.
        val host = u.substringAfter("://").substringBefore('/')
        if (host.isEmpty() || host.startsWith(":") || host.startsWith(".")) return null
        // Port, if present, must be numeric and in range.
        val portPart = if (host.contains(':')) host.substringAfterLast(':') else ""
        if (portPart.isNotEmpty()) {
            val port = portPart.toIntOrNull() ?: return null
            if (port !in 1..65535) return null
        }
        return u
    }

    fun isValid(raw: String?): Boolean = normalize(raw) != null
}

object ApiValidation {
    const val HTML_ERROR =
        "This address is not an Easy Dev API (got HTML). Check the URL and port."

    /** True when a response looks like an HTML page instead of JSON. */
    fun looksLikeHtml(contentType: String?, body: String?): Boolean {
        val ct = (contentType ?: "").lowercase()
        if (ct.contains("text/html") || ct.contains("application/xhtml")) return true
        val b = (body ?: "").trimStart().lowercase()
        return b.startsWith("<!doctype html") || b.startsWith("<html") ||
            (b.startsWith("<") && b.contains("<head") ) || (b.startsWith("<") && b.contains("<body"))
    }

    fun isJsonContentType(contentType: String?): Boolean {
        val ct = (contentType ?: "").lowercase()
        return ct.contains("application/json") || ct.contains("+json") || ct.contains("text/json")
    }

    /**
     * Validate an API response. Returns an error message, or null when OK.
     * [expectJson] is false for plain-text endpoints (export, diff text).
     */
    fun validate(contentType: String?, body: String?, expectJson: Boolean = true): String? {
        if (looksLikeHtml(contentType, body)) return HTML_ERROR
        if (expectJson) {
            val b = (body ?: "").trim()
            if (b.isNotEmpty() && !b.startsWith("{") && !b.startsWith("[")) {
                return "Unexpected response from server (not JSON). Check the URL and port."
            }
            // A JSON-looking body with a clearly wrong content type is still
            // accepted (some proxies mislabel), HTML above is the hard failure.
        }
        return null
    }

    /** Parse a /health or /global/health body without org.json (pure). */
    fun parseHealth(body: String?): HealthResult? {
        val b = (body ?: "").trim()
        if (!b.startsWith("{")) return null
        val ok = Regex(""""(?:ok|healthy)"\s*:\s*true""").containsMatchIn(b)
        val version = Regex(""""version"\s*:\s*"([^"]*)"""").find(b)?.groupValues?.get(1)
        if (!ok && version == null) return null
        return HealthResult(ok = ok, version = version)
    }

    data class HealthResult(val ok: Boolean, val version: String?)
}

object QrImport {
    data class Imported(val name: String?, val url: String, val token: String?)

    /**
     * Accepts QR payloads in any of these forms:
     *  - {"url":"http://host:4096","token":"...","name":"VPS"}  (also server/password keys)
     *  - easydev://connect?url=http%3A%2F%2Fhost%3A4096&token=...&name=...
     *  - a plain URL / host:port
     */
    fun parse(payload: String?): Imported? {
        val p = (payload ?: "").trim()
        if (p.isEmpty()) return null
        if (p.startsWith("{")) {
            fun field(vararg keys: String): String? {
                for (k in keys) {
                    val m = Regex(""""$k"\s*:\s*"([^"]*)"""").find(p)
                    if (m != null) return m.groupValues[1]
                }
                return null
            }
            val url = Urls.normalize(field("url", "server", "address", "host")) ?: return null
            return Imported(field("name"), url, field("token", "password", "pass"))
        }
        if (p.startsWith("easydev://", ignoreCase = true)) {
            val query = p.substringAfter('?', "")
            val params = query.split('&').mapNotNull {
                val i = it.indexOf('=')
                if (i <= 0) null else urlDecode(it.substring(0, i)) to urlDecode(it.substring(i + 1))
            }.toMap()
            val url = Urls.normalize(params["url"] ?: params["server"]) ?: return null
            return Imported(params["name"], url, params["token"] ?: params["password"])
        }
        val url = Urls.normalize(p) ?: return null
        return Imported(null, url, null)
    }

    fun urlDecode(s: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '%' && i + 2 < s.length -> {
                    val hex = s.substring(i + 1, i + 3).toIntOrNull(16)
                    if (hex != null) { out.append(hex.toChar()); i += 3 } else { out.append(c); i++ }
                }
                c == '+' -> { out.append(' '); i++ }
                else -> { out.append(c); i++ }
            }
        }
        return out.toString()
    }
}
