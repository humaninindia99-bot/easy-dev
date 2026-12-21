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
) {
    /** Short capability badges for the picker, e.g. 👁 vision · 🛠 tools. */
    fun badges(): List<String> = capabilities.map { cap ->
        when (cap.lowercase()) {
            "vision", "image", "images" -> "👁 vision"
            "audio", "voice" -> "🎧 audio"
            "video" -> "🎬 video"
            "tools", "tool", "function_calling", "functions" -> "🛠 tools"
            "reasoning", "thinking" -> "🧠 reasoning"
            "files", "file", "documents", "pdf" -> "📄 files"
            "code", "coding" -> "💻 code"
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

    fun kindIcon(kind: AttachmentKind): String = when (kind) {
        AttachmentKind.IMAGE -> "🖼"
        AttachmentKind.VIDEO -> "🎬"
        AttachmentKind.AUDIO -> "🎧"
        AttachmentKind.PDF -> "📕"
        AttachmentKind.DOC -> "📄"
        AttachmentKind.ZIP -> "🗜"
        AttachmentKind.TEXT -> "📝"
        AttachmentKind.OTHER -> "📎"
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
                id.startsWith("easydev-free-") || id == "auto" ||
                (o.optJSONObject("pricing")?.let {
                    it.optString("prompt") in setOf("0", "0.0") &&
                        it.optString("completion") in setOf("0", "0.0")
                } ?: false)
            val local = o.bool("local", "isLocal") ?: (providerId == "ollama")
            val isAlias = id.startsWith("easydev-free-") || id == "auto"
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
            )
        }.distinctBy { it.id }
    }

    /** Grouped + ordered for the picker: Connected, then Free, then Local. */
    fun groupModels(models: List<ZenModel>): List<Pair<ModelGroup, List<ZenModel>>> =
        listOf(ModelGroup.CONNECTED, ModelGroup.FREE, ModelGroup.LOCAL).mapNotNull { group ->
            val inGroup = models.filter { it.group == group }
                .sortedWith(compareBy({ it.providerName.lowercase() }, { it.name.lowercase() }))
            if (inGroup.isEmpty()) null else group to inGroup
        }

    /** Pick a sensible zero-setup default: first free model, else first model. */
    fun defaultModel(models: List<ZenModel>, preferred: String): ZenModel? =
        models.firstOrNull { it.id == preferred }
            ?: models.firstOrNull { it.group == ModelGroup.FREE }
            ?: models.firstOrNull()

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
