package com.easydev.app.domain

import org.json.JSONArray
import org.json.JSONObject

/**
 * Easy Dev Zen (Assistant mode) domain logic — pure Kotlin + org.json so it
 * is unit-testable on the JVM without Android.
 *
 * Backend (companion / Zen gateway) contract:
 *   POST /auth/google {idToken}                       -> same tokens as /auth/login
 *   GET  /v1/models                                   -> OpenAI list, enriched
 *   POST /v1/chat/completions {model,messages,stream} -> SSE deltas (OpenAI shape)
 *   GET|POST|DELETE /me/providers                     -> connected AI providers
 *   GET|POST|DELETE /me/api-keys                      -> Zen API keys for the user
 *   GET  /me/usage                                    -> usage summary
 *   POST /media/upload (multipart "file")             -> extracted context / url
 *
 * Parsers are deliberately tolerant: the backend is being built in parallel,
 * so every field is read with opt* and several alias spellings are accepted.
 */

enum class AppMode { ASSISTANT, CODING }

enum class ProviderStatus { CONNECTED, NOT_CONNECTED, ERROR }

enum class ModelGroup { CONNECTED, FREE, LOCAL }

enum class AttachmentKind { IMAGE, VIDEO, AUDIO, PDF, DOC, ZIP, TEXT, OTHER }

data class ZenProvider(
    val id: String,                 // openai | anthropic | google | openrouter | ollama | …
    val name: String,
    val status: ProviderStatus = ProviderStatus.NOT_CONNECTED,
    val detail: String? = null,     // error message / masked key / base URL
    val supportsApiKey: Boolean = true,
    val supportsOAuth: Boolean = false,
    val local: Boolean = false,
    /** Backend row id (DELETE /me/providers/{rowId}); null when not connected. */
    val rowId: Long? = null,
)

data class ZenModel(
    val id: String,                 // gateway model id sent to /v1/chat/completions
    val name: String,
    val providerId: String,
    val providerName: String,
    val group: ModelGroup,
    val free: Boolean = false,
    val capabilities: Set<String> = emptySet(), // vision, audio, tools, reasoning, files…
    val contextLength: Long = 0,
    /** Gateway-reported health when present; null = unknown (dot stays muted). */
    val healthy: Boolean? = null,
) {
    /** Short capability tags for the picker (mono text, never emoji). */
    fun badges(): List<String> = capabilities.map { cap ->
        when (cap.lowercase()) {
            "vision", "image", "images" -> "vision"
            "audio", "voice" -> "audio"
            "video" -> "video"
            "tools", "tool", "function_calling", "functions" -> "tools"
            "reasoning", "thinking" -> "reasoning"
            "files", "file", "documents", "pdf" -> "files"
            "code", "coding" -> "code"
            else -> cap
        }
    }.distinct()
}

data class ZenApiKey(
    val id: String,
    val name: String,
    val masked: String? = null,
    val created: Long = 0,
    /** Full secret, only present right after creation. */
    val secret: String? = null,
)

data class TerminalResult(
    val output: String = "",
    val exitCode: Int? = null,
    val cwd: String? = null,
)

data class MediaUploadResult(
    val id: String? = null,
    val url: String? = null,
    val kind: AttachmentKind = AttachmentKind.OTHER,
    val name: String? = null,
    val mime: String? = null,
    /** Extracted text / transcript / OCR the backend pulled out of the file. */
    val extractedText: String? = null,
)

object Zen {
    /** Providers shown on the Connect AI screen even before the backend answers. */
    val KNOWN_PROVIDERS: List<ZenProvider> = listOf(
        ZenProvider("openrouter", "OpenRouter", supportsOAuth = true),
        ZenProvider("openai", "OpenAI"),
        ZenProvider("anthropic", "Anthropic (Claude)"),
        ZenProvider("gemini", "Google (Gemini)"),
        ZenProvider("groq", "Groq"),
        ZenProvider("deepseek", "DeepSeek"),
        ZenProvider("ollama", "Ollama (local)", local = true),
    )

    /**
     * Client-side aliases that must always be pickable, even when
     * GET /v1/models is empty / omits them (the screenshot bug: only a
     * stray "latest" model, no local/free entries). The gateway resolves
     * "auto" to a free model and "easydev-local" to the server-local model.
     */
    val BUILTIN_MODELS: List<ZenModel> = listOf(
        ZenModel(
            id = "auto", name = "Auto", providerId = "easydev",
            providerName = "Easy Dev Zen", group = ModelGroup.FREE, free = true,
            capabilities = setOf("chat", "code"),
        ),
        ZenModel(
            id = "easydev-free-code", name = "Code (free · strong)", providerId = "easydev",
            providerName = "Easy Dev Zen", group = ModelGroup.FREE, free = true,
            capabilities = setOf("chat", "code", "tools"),
        ),
        ZenModel(
            id = "easydev-local-code", name = "Local Code (qwen2.5-coder:7b)", providerId = "local",
            providerName = "Local", group = ModelGroup.LOCAL, free = true,
            capabilities = setOf("chat", "code"),
        ),
        ZenModel(
            id = "easydev-local", name = "EasyDev Local", providerId = "local",
            providerName = "Local", group = ModelGroup.LOCAL, free = true,
            capabilities = setOf("chat", "code"),
        ),
    )

    /** Server models plus any missing builtin auto/local aliases. */
    fun withBuiltinModels(models: List<ZenModel>): List<ZenModel> {
        // Drop the stray gateway "latest" alias: it is not a pickable
        // model and must not shadow the builtin auto/local entries.
        val kept = models.filter { it.id != "latest" }
        val ids = kept.map { it.id }.toSet()
        return kept + BUILTIN_MODELS.filter { it.id !in ids }
    }

    fun classify(mime: String?, fileName: String?): AttachmentKind {
        val m = mime?.lowercase().orEmpty()
        val ext = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
        return when {
            m.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic") ->
                AttachmentKind.IMAGE
            m.startsWith("video/") || ext in setOf("mp4", "mov", "mkv", "webm", "avi") ->
                AttachmentKind.VIDEO
            m.startsWith("audio/") || ext in setOf("mp3", "wav", "m4a", "ogg", "opus", "flac", "aac") ->
                AttachmentKind.AUDIO
            m == "application/pdf" || ext == "pdf" -> AttachmentKind.PDF
            m.contains("zip") || ext in setOf("zip", "rar", "7z", "tar", "gz") -> AttachmentKind.ZIP
            m.startsWith("text/") || ext in setOf("txt", "md", "csv", "json", "log") -> AttachmentKind.TEXT
            ext in setOf("doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "rtf") ||
                m.contains("officedocument") || m.contains("msword") -> AttachmentKind.DOC
            else -> AttachmentKind.OTHER
        }
    }

    /** Mono type tag shown next to an attachment name, e.g. [IMG] photo.jpg. */
    fun kindIcon(kind: AttachmentKind): String = when (kind) {
        AttachmentKind.IMAGE -> "[IMG]"
        AttachmentKind.VIDEO -> "[VID]"
        AttachmentKind.AUDIO -> "[AUD]"
        AttachmentKind.PDF -> "[PDF]"
        AttachmentKind.DOC -> "[DOC]"
        AttachmentKind.ZIP -> "[ZIP]"
        AttachmentKind.TEXT -> "[TXT]"
        AttachmentKind.OTHER -> "[FILE]"
    }

    /**
     * Parse the gateway's fallback-hop header defensively: accepts
     * "a,b,c", "a>b>c", "a -> b" or a JSON array string. Empty when absent.
     */
    fun parseHops(header: String?): List<String> {
        val raw = header?.trim().orEmpty()
        if (raw.isEmpty()) return emptyList()
        if (raw.startsWith("[")) {
            val parsed = runCatching {
                val arr = JSONArray(raw)
                (0 until arr.length()).map { arr.optString(it) }
            }.getOrDefault(emptyList())
            if (parsed.isNotEmpty()) return parsed.filter { it.isNotBlank() }
        }
        return raw.split(',', '>', ';')
            .map { it.trim().trim('-').trim() }
            .filter { it.isNotBlank() }
    }

    /** MIME types offered by the attachment picker. */
    val PICKER_MIME_TYPES: Array<String> = arrayOf(
        "image/*", "video/*", "audio/*",
        "application/pdf",
        "application/msword",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.ms-excel",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/vnd.ms-powerpoint",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "application/zip", "application/x-zip-compressed",
        "text/plain", "text/markdown", "text/csv", "application/json",
    )

    /**
     * Browser URL that starts the OpenRouter OAuth flow on the backend.
     * The access token rides as a query param because a browser navigation
     * cannot send an Authorization header; the backend should exchange it
     * for a short-lived state and redirect back to easydev://oauth/openrouter.
     */
    fun openRouterStartUrl(companionUrl: String, accessToken: String): String {
        val base = Urls.normalize(companionUrl) ?: companionUrl.trimEnd('/')
        val token = java.net.URLEncoder.encode(accessToken, "UTF-8")
        return "$base/me/providers/openrouter/oauth/start?access_token=$token" +
            "&redirect_uri=easydev%3A%2F%2Foauth%2Fopenrouter"
    }

    // ---- tolerant parsers ---------------------------------------------------

    private fun JSONObject.str(vararg keys: String): String? {
        for (k in keys) {
            val v = optString(k)
            if (v.isNotBlank() && v != "null") return v
        }
        return null
    }

    private fun JSONObject.bool(vararg keys: String): Boolean? {
        for (k in keys) if (has(k) && !isNull(k)) return optBoolean(k)
        return null
    }

    private fun rootArray(json: JSONObject, vararg keys: String): JSONArray? {
        for (k in keys) json.optJSONArray(k)?.let { return it }
        return null
    }

    fun parseProviders(json: JSONObject): List<ZenProvider> {
        val arr = rootArray(json, "providers", "data", "items") ?: return emptyList()
        val parsed = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            // Backend DTO: {id: <row id>, provider: <slug>, status, statusDetail, masked}
            val id = o.str("provider", "providerId", "slug")
                ?: o.str("id")?.takeIf { it.toLongOrNull() == null }
                ?: return@mapNotNull null
            val rowId = if (o.has("provider")) o.optLong("id").takeIf { it != 0L } else null
            val rawStatus = o.str("status", "state")?.lowercase()
            val connected = o.bool("connected", "isConnected", "hasKey", "configured")
            val error = o.str("error", "errorMessage", "lastError")
                ?: o.str("statusDetail")?.takeIf { rawStatus == "error" }
            val status = when {
                rawStatus in setOf("error", "failed", "invalid") || error != null ->
                    ProviderStatus.ERROR
                rawStatus in setOf("connected", "active", "ok", "ready") || connected == true ->
                    ProviderStatus.CONNECTED
                else -> ProviderStatus.NOT_CONNECTED
            }
            val known = KNOWN_PROVIDERS.firstOrNull { it.id == id }
            ZenProvider(
                id = id,
                name = o.str("name", "displayName", "label") ?: known?.name ?: id,
                status = status,
                detail = error ?: o.str("statusDetail", "masked", "maskedKey", "keyHint", "detail", "message"),
                supportsApiKey = o.bool("supportsApiKey", "apiKey") ?: known?.supportsApiKey ?: true,
                supportsOAuth = o.bool("supportsOAuth", "oauth") ?: known?.supportsOAuth
                    ?: (id == "openrouter"),
                local = o.bool("local", "isLocal") ?: known?.local ?: (id == "ollama"),
                rowId = rowId,
            )
        }
        // Keep the known catalogue visible even if the backend only returns
        // the providers the user already connected.
        val byId = parsed.associateBy { it.id }
        val merged = KNOWN_PROVIDERS.map { byId[it.id] ?: it } +
            parsed.filter { p -> KNOWN_PROVIDERS.none { it.id == p.id } }
        return merged
    }

    fun parseModels(json: JSONObject, connectedProviderIds: Set<String>): List<ZenModel> {
        val arr = rootArray(json, "data", "models", "items") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.str("id", "model", "modelId") ?: return@mapNotNull null
            val providerId = o.str("provider", "providerId", "owned_by", "owner")
                ?: id.substringBefore('/', "zen")
            val providerName = o.str("providerName", "provider_name") ?: providerId
            val badgesArr = o.optJSONArray("badges")
            val badgeSet = if (badgesArr == null) emptySet() else
                (0 until badgesArr.length()).map { badgesArr.optString(it).lowercase() }.toSet()
            val free = o.bool("free", "isFree") ?: ("free" in badgeSet) || id.endsWith(":free") ||
                id.startsWith("easydev-free-") || id == "auto" || id == "easydev-local" ||
                (o.optJSONObject("pricing")?.let {
                    it.optString("prompt") in setOf("0", "0.0") &&
                        it.optString("completion") in setOf("0", "0.0")
                } ?: false)
            val local = o.bool("local", "isLocal") ?: (providerId == "ollama" ||
                providerId == "local" || id == "easydev-local" ||
                id.startsWith("local:") || id.startsWith("ollama:"))
            val isAlias = id.startsWith("easydev-free-") || id == "auto" || id == "easydev-local"
            val group = when {
                local -> ModelGroup.LOCAL
                // provider:model entries unlocked by the user's own key.
                !isAlias && providerId in connectedProviderIds -> ModelGroup.CONNECTED
                else -> ModelGroup.FREE // gateway/alias models: zero setup
            }
            val caps = mutableSetOf<String>()
            val capArr = o.optJSONArray("capabilities") ?: o.optJSONArray("features")
                ?: o.optJSONObject("architecture")?.optJSONArray("input_modalities")
            if (capArr != null) {
                for (j in 0 until capArr.length()) {
                    capArr.optString(j).takeIf { it.isNotBlank() }?.let { caps += it.lowercase() }
                }
            }
            o.optJSONObject("capabilities")?.let { c ->
                c.keys().forEach { k -> if (c.optBoolean(k)) caps += k.lowercase() }
            }
            if (o.bool("vision", "supportsVision") == true) caps += "vision"
            if (o.bool("tools", "supportsTools", "functionCalling") == true) caps += "tools"
            if (o.bool("reasoning") == true) caps += "reasoning"
            ZenModel(
                id = id,
                name = o.str("name", "displayName") ?: when {
                    id == "auto" -> "Auto"
                    id == "easydev-local" -> "EasyDev Local"
                    id.startsWith("easydev-free-") ->
                        id.removePrefix("easydev-free-").replaceFirstChar { it.uppercase() } +
                            " (free)"
                    id.contains(':') -> id.substringAfter(':')
                    else -> id.substringAfterLast('/')
                },
                providerId = providerId,
                providerName = o.str("resolves_to")?.substringBefore(':')
                    ?.takeIf { isAlias } ?: providerName,
                group = group,
                free = free,
                capabilities = caps,
                contextLength = o.optLong("contextLength", o.optLong("context_length", 0)),
                healthy = o.bool("healthy", "available", "online")
                    ?: o.str("health", "status")?.lowercase()?.let {
                        it in setOf("ok", "healthy", "up", "available", "online")
                    },
            )
        }.distinctBy { it.id }
    }

    /**
     * Strongest free coding model id from [ids]: cloud free-code alias
     * first, then local qwen2.5-coder:7b, then any 7b+ coder, never 3b
     * when a stronger option exists.
     */
    fun strongCodingModelId(ids: List<String>): String? {
        val lower = ids.associateBy { it.lowercase() }
        for (wanted in listOf(
            "easydev-free-code", "easydev-local-code",
            "local/qwen2.5-coder:7b", "qwen2.5-coder:7b",
        )) lower[wanted]?.let { return it }
        return ids.firstOrNull {
            val l = it.lowercase()
            "coder" in l && ("7b" in l || "14b" in l || "32b" in l)
        } ?: ids.firstOrNull { "coder" in it.lowercase() }
    }

    /** True when [id] is a weak coding pick that should be upgraded. */
    fun isWeakCodingModel(id: String): Boolean {
        val l = id.lowercase()
        return l.isBlank() || l == "latest" || "coder:3b" in l || "coder-3b" in l ||
            l == "auto" || l == "easydev-local"
    }

    /** Grouped + ordered for the picker: Connected, then Free, then Local. */
    fun groupModels(models: List<ZenModel>): List<Pair<ModelGroup, List<ZenModel>>> =
        listOf(ModelGroup.CONNECTED, ModelGroup.FREE, ModelGroup.LOCAL).mapNotNull { group ->
            val inGroup = models.filter { it.group == group }
                .sortedWith(compareBy({ it.providerName.lowercase() }, { it.name.lowercase() }))
            if (inGroup.isEmpty()) null else group to inGroup
        }

    /**
     * Zero-setup default, never the stray "latest" alias: the user's pick
     * (unless it is "latest"), then auto, then easydev-local, then any
     * free/local model. An empty server list still yields builtin "auto"
     * so the picker/chat never dead-end on a missing model.
     */
    fun defaultModel(models: List<ZenModel>, preferred: String): ZenModel? {
        val all = withBuiltinModels(models)
        val wanted = preferred.trim()
        return all.firstOrNull { it.id == wanted && wanted != "latest" }
            ?: all.firstOrNull { it.id == "auto" }
            ?: all.firstOrNull { it.id == "easydev-local" }
            ?: all.firstOrNull { it.group == ModelGroup.FREE && it.id != "latest" }
            ?: all.firstOrNull { it.group == ModelGroup.LOCAL && it.id != "latest" }
            ?: all.firstOrNull { it.id != "latest" }
            ?: BUILTIN_MODELS.first()
    }

    fun parseApiKeys(json: JSONObject): List<ZenApiKey> {
        val arr = rootArray(json, "apiKeys", "keys", "data", "items")
            ?: json.optJSONObject("apiKey")?.let { JSONArray().put(it) }
            ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            if (o.optBoolean("revoked")) return@mapNotNull null
            ZenApiKey(
                id = o.str("id") ?: o.str("key")?.take(12) ?: return@mapNotNull null,
                name = o.str("name", "label") ?: "API key",
                masked = o.str("masked", "maskedKey", "hint", "prefix"),
                created = o.optLong("createdAt", o.optLong("created", 0)),
                secret = o.str("key", "secret", "token"),
            )
        }
    }

    /** One-line usage summary from whatever shape /me/usage returns. */
    fun parseUsage(json: JSONObject): String {
        val root = json.optJSONObject("usage") ?: json
        val parts = mutableListOf<String>()
        fun add(label: String, vararg keys: String) {
            for (k in keys) {
                if (root.has(k) && !root.isNull(k)) {
                    val v = root.opt(k)
                    if (v is Number || (v is String && v.isNotBlank())) {
                        parts += "$label: $v"
                        return
                    }
                }
            }
        }
        add("requests today", "requestsToday", "requests", "requestCount", "totalRequests")
        add("tokens today", "totalTokensToday", "totalTokens", "tokens")
        add("quota/day", "quotaTokensPerDay")
        add("input", "inputTokens", "promptTokens")
        add("output", "outputTokens", "completionTokens")
        add("cost", "cost", "totalCost", "spent")
        add("credits", "credits", "balance", "remainingCredits", "remaining")
        add("plan", "plan", "tier")
        return parts.joinToString(" · ")
    }

    /**
     * Tolerant POST /terminal/run result: accepts stdout/stderr, a combined
     * output/result/text field, exitCode/code/status, and cwd/workdir.
     */
    fun parseTerminalResult(json: JSONObject): TerminalResult {
        val root = json.optJSONObject("result") ?: json.optJSONObject("data") ?: json
        val stdout = root.str("stdout", "output", "result", "text", "out").orEmpty()
        val stderr = root.str("stderr", "error", "err").orEmpty()
        val output = listOf(stdout, stderr)
            .map { it.trimEnd() }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString("\n")
        val exitCode = when {
            root.has("exitCode") && !root.isNull("exitCode") -> root.optInt("exitCode")
            root.has("exit_code") && !root.isNull("exit_code") -> root.optInt("exit_code")
            root.has("code") && !root.isNull("code") -> root.optInt("code")
            root.has("status") && !root.isNull("status") &&
                root.opt("status") is Number -> root.optInt("status")
            else -> null
        }
        return TerminalResult(
            output = output,
            exitCode = exitCode,
            cwd = root.str("cwd", "workdir", "workingDirectory", "directory"),
        )
    }

    /** Result of POST /media/generate-image: a URL and/or inline base64. */
    data class GeneratedImage(
        val url: String? = null,
        val base64: String? = null,
        val revisedPrompt: String? = null,
        val model: String? = null,
    )

    /**
     * Tolerant generated-image parser. Accepts the OpenAI images shape
     * {data:[{url|b64_json,revised_prompt}]} and flat companion shapes
     * {url|imageUrl|image|b64_json|base64, model}.
     */
    fun parseGeneratedImage(json: JSONObject): GeneratedImage {
        val first = json.optJSONArray("data")?.optJSONObject(0)
        val root = first ?: json.optJSONObject("image") ?: json
        var url = root.str("url", "imageUrl", "image_url", "downloadUrl")
            ?: json.str("url", "imageUrl", "image_url")
        var base64 = root.str("b64_json", "base64", "b64", "imageBase64")
            ?: json.str("b64_json", "base64")
        // Some backends return the image itself as a data: URI in "image".
        val imageField = root.str("image") ?: json.str("image")
        if (imageField != null) {
            when {
                imageField.startsWith("data:") ->
                    base64 = base64 ?: imageField.substringAfter("base64,", "")
                        .takeIf { it.isNotBlank() }
                imageField.startsWith("http") -> url = url ?: imageField
            }
        }
        return GeneratedImage(
            url = url?.takeIf { it.isNotBlank() },
            base64 = base64?.takeIf { it.isNotBlank() },
            revisedPrompt = root.str("revised_prompt", "revisedPrompt"),
            model = json.str("model") ?: root.str("model"),
        )
    }

    /** POST /v1/audio/transcriptions -> {text} (OpenAI shape) or aliases. */
    fun parseTranscription(json: JSONObject): String {
        val root = json.optJSONObject("result") ?: json.optJSONObject("data") ?: json
        return root.str("text", "transcript", "transcription", "content").orEmpty()
    }

    fun parseMediaUpload(json: JSONObject, fallbackName: String?, fallbackMime: String?): MediaUploadResult {
        val root = json.optJSONObject("file") ?: json.optJSONObject("media") ?: json
        val name = root.str("name", "fileName", "filename", "originalName") ?: fallbackName
        val mime = root.str("mime", "mimeType", "contentType", "type") ?: fallbackMime
        return MediaUploadResult(
            id = root.str("id", "fileId", "mediaId"),
            url = root.str("url", "fileUrl", "downloadUrl"),
            kind = classify(mime, name),
            name = name,
            mime = mime,
            extractedText = root.str(
                "context", "extractedText", "transcript", "transcription",
                "text", "description", "ocrText", "content", "summary",
            ),
        )
    }

    /**
     * One SSE line from /v1/chat/completions -> text delta ("" when the line
     * carries no text, null for [DONE] / non-data lines).
     */
    fun parseStreamDelta(line: String): String? {
        val trimmed = line.trim()
        if (!trimmed.startsWith("data:")) return null
        val payload = trimmed.removePrefix("data:").trim()
        if (payload.isEmpty() || payload == "[DONE]") return null
        val json = try {
            JSONObject(payload)
        } catch (e: Exception) {
            return null
        }
        json.optJSONObject("error")?.let { err ->
            throw IllegalStateException(err.optString("message").ifBlank { "Model error" })
        }
        val choice = json.optJSONArray("choices")?.optJSONObject(0) ?: return ""
        val delta = choice.optJSONObject("delta") ?: choice.optJSONObject("message")
        val content = delta?.opt("content")
        return when (content) {
            is String -> content
            is JSONArray -> (0 until content.length()).joinToString("") { i ->
                content.optJSONObject(i)?.optString("text") ?: ""
            }
            else -> delta?.optString("reasoning_content") ?: ""
        }
    }

    /**
     * Builds the OpenAI-shaped chat request. Uploaded attachments contribute
     * their extracted text as context; images are also sent as image_url
     * parts (backend URL when available, data URI otherwise) so vision
     * models actually see them.
     */
    fun buildChatRequest(
        model: String,
        history: List<Pair<String, String>>, // role to content, oldest first
        prompt: String,
        attachments: List<MediaUploadResult>,
        imageDataUris: Map<String, String> = emptyMap(), // attachment name -> data URI
    ): JSONObject {
        val messages = JSONArray()
        for ((role, content) in history) {
            if (content.isBlank()) continue
            messages.put(JSONObject().put("role", role).put("content", content))
        }
        val contextBlocks = attachments.mapNotNull { att ->
            val text = att.extractedText?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            "[Attached ${att.kind.name.lowercase()}: ${att.name ?: "file"}]\n" +
                text.take(MAX_CONTEXT_CHARS)
        }
        val fullText = (listOf(prompt) + contextBlocks)
            .filter { it.isNotBlank() }.joinToString("\n\n")
            .ifBlank { "Please look at the attached file(s)." }
        val imageParts = attachments.filter { it.kind == AttachmentKind.IMAGE }.mapNotNull { att ->
            val url = att.url ?: att.name?.let { imageDataUris[it] }
            url?.let {
                JSONObject().put("type", "image_url")
                    .put("image_url", JSONObject().put("url", it))
            }
        }
        val userContent: Any = if (imageParts.isEmpty()) {
            fullText
        } else {
            JSONArray()
                .put(JSONObject().put("type", "text").put("text", fullText))
                .apply { imageParts.forEach { put(it) } }
        }
        messages.put(JSONObject().put("role", "user").put("content", userContent))
        return JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("stream", true)
    }

    const val MAX_CONTEXT_CHARS = 24_000
}
