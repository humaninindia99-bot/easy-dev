package com.easydev.app.domain

/**
 * Slash-command palette shared by the Assistant and Coding composers.
 * Pure Kotlin so the parsing/filtering rules are unit-testable on the JVM.
 *
 * Typing "/" at the start of the composer opens the palette; tapping a row
 * (or sending the exact "/name" text) runs the command instead of sending
 * it to the model. Anything after the command name is its argument
 * (e.g. "/model gpt-…" is not special-cased — the picker opens).
 */
enum class SlashAction {
    HELP, MODEL, AGENT, TERMINAL, GIT, FILES, SHARE, EXPORT, FORK, UNDO,
    MCP, SKILLS, TODOS, TOOLS, MEDIA, NEW, RUN, IMAGE,
}

data class SlashCommand(
    /** Without the leading slash, e.g. "model". */
    val name: String,
    val action: SlashAction,
    /** Strings.t key for the one-line description. */
    val descriptionKey: String,
    /** Extra match terms (aliases), without slashes. */
    val aliases: List<String> = emptyList(),
) {
    val display: String get() = "/$name"
}

object SlashCommands {

    val ALL: List<SlashCommand> = listOf(
        SlashCommand("help", SlashAction.HELP, "slash_help", listOf("commands", "?")),
        SlashCommand("model", SlashAction.MODEL, "slash_model", listOf("models")),
        SlashCommand("agent", SlashAction.AGENT, "slash_agent", listOf("agents")),
        SlashCommand("terminal", SlashAction.TERMINAL, "slash_terminal", listOf("shell", "bash")),
        SlashCommand("git", SlashAction.GIT, "slash_git", listOf("diff", "commit")),
        SlashCommand("files", SlashAction.FILES, "slash_files", listOf("file", "tree")),
        SlashCommand("share", SlashAction.SHARE, "slash_share"),
        SlashCommand("export", SlashAction.EXPORT, "slash_export", listOf("download")),
        SlashCommand("fork", SlashAction.FORK, "slash_fork", listOf("branch")),
        SlashCommand("undo", SlashAction.UNDO, "slash_undo", listOf("revert")),
        SlashCommand("mcp", SlashAction.MCP, "slash_mcp", listOf("servers")),
        SlashCommand("skills", SlashAction.SKILLS, "slash_skills", listOf("skill")),
        SlashCommand("todos", SlashAction.TODOS, "slash_todos", listOf("todo", "tasks")),
        SlashCommand("tools", SlashAction.TOOLS, "slash_tools", listOf("tool")),
        SlashCommand("media", SlashAction.MEDIA, "slash_media", listOf("image", "generate")),
        SlashCommand("new", SlashAction.NEW, "slash_new", listOf("clear")),
        // /run <command>: approval card first, then the command runs and
        // its output lands in this same chat (spec section 3).
        SlashCommand("run", SlashAction.RUN, "slash_run", listOf("exec")),
        // /image <prompt>: generate an image inline in this chat.
        SlashCommand("image", SlashAction.IMAGE, "slash_image", listOf("img", "draw")),
    )

    /**
     * The palette query for [input], or null when the palette stays closed.
     * Opens only while the whole input is "/partial-name" (no spaces yet),
     * so normal messages that merely contain a slash never trigger it.
     */
    fun paletteQuery(input: String): String? {
        if (!input.startsWith("/")) return null
        val rest = input.drop(1)
        if (rest.any { it.isWhitespace() }) return null
        return rest.lowercase()
    }

    /** Commands matching [query] (prefix on name/alias first, then substring). */
    fun filter(query: String): List<SlashCommand> {
        val q = query.trim().removePrefix("/").lowercase()
        if (q.isEmpty()) return ALL
        val prefix = ALL.filter { cmd ->
            cmd.name.startsWith(q) || cmd.aliases.any { it.startsWith(q) }
        }
        val substring = ALL.filter { cmd ->
            cmd !in prefix && (cmd.name.contains(q) || cmd.aliases.any { it.contains(q) })
        }
        return prefix + substring
    }

    /**
     * Parses a submitted message as a slash command: "/model", "/undo now".
     * Returns the command plus its argument text, or null for normal text
     * and for unknown "/words" (those go to the model untouched).
     */
    fun parseSubmitted(input: String): Pair<SlashCommand, String>? {
        val trimmed = input.trim()
        if (!trimmed.startsWith("/") || trimmed.length < 2) return null
        val name = trimmed.drop(1).takeWhile { !it.isWhitespace() }.lowercase()
        val command = ALL.firstOrNull { it.name == name }
            ?: ALL.firstOrNull { name in it.aliases }
            ?: return null
        val argument = trimmed.drop(1 + name.length).trim()
        return command to argument
    }
}
