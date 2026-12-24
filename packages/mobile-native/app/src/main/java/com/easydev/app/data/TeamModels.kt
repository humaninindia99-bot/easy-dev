package com.easydev.app.data

/**
 * Team (OpenMausBot-style multi-bot workspace) models.
 *
 * Ids are Strings on purpose: the companion may use numeric or uuid ids and
 * the client must round-trip either without loss. Parsing lives in
 * network/TeamApi.kt and is tolerant of field-name aliases.
 *
 * The `emoji` field name is kept for API compatibility; its value is now an
 * avatar icon key ("bot", "code", …) rendered as a line glyph, never emoji.
 */
data class TeamBot(
    val id: String,
    val name: String,
    val emoji: String = "",
    val color: String = "",
    val description: String = "",
    /** Short personality summary shown on the profile. */
    val personality: String = "",
    /** Full system instructions. */
    val instructions: String = "",
    val model: String = "",
    /** zen | openai | acp | cli */
    val engineKind: String = "zen",
    val engineId: String = "",
    /** ask | auto | full — server approvalLevel. */
    val approvalMode: String = "ask",
    /** server | none | local — server computer mode. */
    val computerMode: String = "server",
    /** Voice id/name; "" or "off" = silent. */
    val voice: String = "",
    val memoryEnabled: Boolean = true,
    val pinned: Boolean = false,
    val hidden: Boolean = false,
    val status: String = "",
    val lastMessage: String = "",
    val unread: Int = 0,
    val updatedAt: Long = 0,
) {
    val voiceEnabled: Boolean get() = voice.isNotBlank() && voice != "off"
    val computerEnabled: Boolean get() = computerMode == "server"
}

data class TeamChannel(
    val id: String,
    val name: String,
    val emoji: String = "",
    val description: String = "",
    val memberIds: List<String> = emptyList(),
    /** auto | lead | mention */
    val responder: String = "auto",
    val leadBotId: String = "",
    val pinned: Boolean = false,
    val hidden: Boolean = false,
    val lastMessage: String = "",
    val unread: Int = 0,
    val updatedAt: Long = 0,
)

data class TeamTrigger(
    val id: String,
    val name: String,
    val botId: String = "",
    val channelId: String = "",
    /** schedule | webhook | keyword | manual */
    val kind: String = "manual",
    /** Cron expression or "every 30m"-style schedule text. */
    val schedule: String = "",
    val keyword: String = "",
    val prompt: String = "",
    val enabled: Boolean = true,
    val status: String = "",
    val intervalMinutes: Int? = null,
    /** HH:mm (Asia/Tehran) for daily/weekly schedules. */
    val time: String = "",
    /** ISO weekdays 1 (Mon) .. 7 (Sun). */
    val weekdays: List<Int> = emptyList(),
    val hasWebhookSecret: Boolean = false,
    /** Only present right after creating a webhook trigger. */
    val webhookSecret: String = "",
    val lastRunAt: Long = 0,
    val nextRunAt: Long = 0,
) {
    val paused: Boolean get() = !enabled || status.equals("paused", ignoreCase = true)
}

data class TeamRun(
    val id: String,
    val triggerId: String = "",
    val botId: String = "",
    val title: String = "",
    val status: String = "",
    val output: String = "",
    val startedAt: Long = 0,
    val finishedAt: Long = 0,
)

data class TeamApproval(
    val id: String,
    val botId: String = "",
    val botName: String = "",
    val title: String = "",
    val action: String = "",
    val detail: String = "",
    val status: String = "pending",
    val createdAt: Long = 0,
) {
    val pending: Boolean get() = status.isBlank() ||
        status.equals("pending", ignoreCase = true) ||
        status.equals("waiting", ignoreCase = true)
}

data class TeamEngine(
    val id: String,
    val name: String,
    /** zen | claude | codex | grok | opencode | easydev | custom | … */
    val kind: String = "custom",
    val command: String = "",
    val model: String = "",
    val baseUrl: String = "",
    val args: List<String> = emptyList(),
    /** Write-only; never returned by the server. */
    val apiKey: String = "",
    val hasKey: Boolean = false,
    val enabled: Boolean = true,
    val available: Boolean? = null,
    val version: String = "",
    val status: String = "",
)

data class TeamApp(
    val id: String,
    val name: String,
    val emoji: String = "",
    val description: String = "",
    val connected: Boolean = false,
    val status: String = "",
    val authType: String = "",
)

data class TeamMessage(
    val id: String,
    /** user | bot | system */
    val role: String = "bot",
    val authorId: String = "",
    val authorName: String = "",
    val content: String = "",
    val status: String = "",
    val createdAt: Long = 0,
)

data class TeamSnapshot(
    val bots: List<TeamBot> = emptyList(),
    val channels: List<TeamChannel> = emptyList(),
    val triggers: List<TeamTrigger> = emptyList(),
    val runs: List<TeamRun> = emptyList(),
    val approvals: List<TeamApproval> = emptyList(),
    val engines: List<TeamEngine> = emptyList(),
    val apps: List<TeamApp> = emptyList(),
)

data class TeamSearchHit(
    val kind: String, // bot | channel | message | trigger
    val id: String,
    val title: String,
    val snippet: String = "",
    val botId: String = "",
    val channelId: String = "",
)

data class TeamComputerFile(
    val name: String,
    val path: String,
    val isDir: Boolean = false,
    val size: Long = 0,
)

data class TeamComputer(
    val status: String = "",
    val cwd: String = "",
    val files: List<TeamComputerFile> = emptyList(),
    val note: String = "",
)

data class TeamTerminalResult(
    val stdout: String = "",
    val stderr: String = "",
    val exitCode: Int? = null,
    val cwd: String = "",
    val requiresApproval: Boolean = false,
)
