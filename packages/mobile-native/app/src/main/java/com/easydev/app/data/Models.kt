package com.easydev.app.data

data class ServerProfile(
    val id: String,
    val name: String,
    val url: String,
    val token: String = "",
)

data class SessionInfo(
    val id: String,
    val title: String,
    val agent: String = "build",
    val model: String? = null,
    val directory: String = "",
    val shareId: String? = null,
    val cost: Double = 0.0,
    val inputTokens: Long = 0,
    val outputTokens: Long = 0,
    val created: Long = 0,
    val updated: Long = 0,
)

enum class MsgRole { USER, ASSISTANT, SYSTEM, TOOL }

/** Inline media shown inside a chat message (thumbnail / generated image). */
data class MessageAttachment(
    val kind: String, // image | video | audio | file
    val name: String = "",
    val mime: String = "",
    val uri: String? = null,
    val imageBase64: String? = null,
    val imageUrl: String? = null,
    val generated: Boolean = false,
)

data class ChatMessage(
    val id: String,
    val role: MsgRole,
    val content: String,
    val toolName: String? = null,
    val toolOutput: String? = null,
    val created: Long = 0,
    val streaming: Boolean = false,
    val error: Boolean = false,
    // Route strip (assistant answers): which model actually answered, how
    // fast, whether it was free/local/connected, and any fallback hops the
    // gateway took (X-EasyDev-Hops). Null on user/tool/history messages.
    val routeModel: String? = null,
    val routeLatencyMs: Long? = null, // total
    val routeTtftMs: Long? = null, // time to first token
    val routeTokens: Long? = null, // completion tokens, when reported
    val routeBadge: String? = null, // FREE | LOCAL | CONNECTED | null
    val routeHops: List<String> = emptyList(),
    val attachments: List<MessageAttachment> = emptyList(),
)

data class AgentInfo(val name: String, val description: String = "", val mode: String = "primary")

data class ModelInfo(val id: String, val providerId: String, val providerName: String) {
    val fullId: String get() = "$providerId/$id"
}

data class PermissionRequest(
    val id: String,
    val sessionId: String = "",
    val tool: String,
    val target: String,
    val created: Long = 0,
)

data class TodoItem(val content: String, val status: String, val priority: String = "medium")

data class AppSettings(
    val language: String = "fa",           // fa | en
    val theme: String = "dark",            // dark | light | system
    val fontScale: Float = 1.0f,
    val notifications: Boolean = true,
    val biometricLock: Boolean = false,
    val autoApprove: Boolean = false,
    val agent: String = "build",
    val model: String = "",
    /** Selected Zen gateway model id ("" = auto free model). */
    val zenModel: String = "",
    /** Read assistant answers aloud (Android TTS, fa/en). */
    val ttsEnabled: Boolean = false,
    /** Connect AI onboarding already shown (skippable). */
    val connectAiSeen: Boolean = false,
)

/**
 * Top-level routing. There is exactly one chat surface ([CHAT]); the
 * assistant, the coding agent and team bots/channels are conversations
 * inside it (see [ChatTarget]), not screens. Everything else is a panel
 * over the chat, and [AUTH] is the only pre-chat gate.
 */
enum class Screen {
    AUTH, CHAT, SESSIONS, FILES, TERMINAL,
    GIT, SETTINGS, TOOLS, CONNECT, CONNECT_AI,
}

/**
 * Which conversation the single chat is showing. This is conversation
 * selection (like picking a contact/session in the drawer), not a mode
 * the user configures: @bot / #channel / /run route inside the chat.
 */
enum class ChatTarget { ASSISTANT, CODING, TEAM }

/** One row of the agents/tools/MCP/skills/commands catalogue. */
data class CatalogItem(
    val name: String,
    val description: String = "",
    /** Small mono detail: mode, command line, path, enabled state… */
    val detail: String = "",
    /** agent | tool | mcp | skill | command */
    val kind: String = "tool",
    val id: Long? = null,
    /** assistant | coding | both (custom skills/MCP) */
    val mode: String = "both",
    val enabled: Boolean = true,
    val custom: Boolean = false,
)
