package com.easydev.app.domain

/** Minimal, dependency-free markdown block parser (pure Kotlin, unit-tested). */

sealed class MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock()
    data class Paragraph(val text: String) : MdBlock()
    data class Code(val language: String, val code: String) : MdBlock()
    data class Bullet(val text: String, val ordered: Boolean, val index: Int) : MdBlock()
    data class Quote(val text: String) : MdBlock()
    object Rule : MdBlock()
}

object Markdown {
    fun parse(input: String): List<MdBlock> {
        val blocks = mutableListOf<MdBlock>()
        val lines = input.replace("\r\n", "\n").split("\n")
        var i = 0
        val para = StringBuilder()
        fun flushPara() {
            val t = para.toString().trim()
            if (t.isNotEmpty()) blocks += MdBlock.Paragraph(t)
            para.clear()
        }
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            when {
                trimmed.startsWith("```") -> {
                    flushPara()
                    val lang = trimmed.removePrefix("```").trim()
                    val code = StringBuilder()
                    i++
                    while (i < lines.size && !lines[i].trim().startsWith("```")) {
                        code.append(lines[i]).append("\n")
                        i++
                    }
                    blocks += MdBlock.Code(lang, code.toString().trimEnd('\n'))
                }
                trimmed.isEmpty() -> flushPara()
                trimmed == "---" || trimmed == "***" || trimmed == "___" -> {
                    flushPara(); blocks += MdBlock.Rule
                }
                trimmed.startsWith("#") -> {
                    val level = trimmed.takeWhile { it == '#' }.length
                    if (level in 1..6 && trimmed.length > level && trimmed[level] == ' ') {
                        flushPara()
                        blocks += MdBlock.Heading(level, trimmed.drop(level + 1).trim())
                    } else {
                        para.append(line).append("\n")
                    }
                }
                trimmed.startsWith("> ") || trimmed == ">" -> {
                    flushPara()
                    blocks += MdBlock.Quote(trimmed.removePrefix(">").trim())
                }
                isBullet(trimmed) -> {
                    flushPara()
                    blocks += MdBlock.Bullet(bulletText(trimmed), ordered = false, index = 0)
                }
                orderedIndex(trimmed) != null -> {
                    flushPara()
                    val idx = orderedIndex(trimmed)!!
                    blocks += MdBlock.Bullet(
                        trimmed.substringAfter(". ").substringAfter(") ").trim(),
                        ordered = true, index = idx,
                    )
                }
                else -> para.append(line).append("\n")
            }
            i++
        }
        flushPara()
        return blocks
    }

    private fun isBullet(t: String): Boolean =
        (t.startsWith("- ") || t.startsWith("* ") || t.startsWith("+ ")) && t.length > 2

    private fun bulletText(t: String): String = t.drop(2).trim()

    private fun orderedIndex(t: String): Int? {
        val m = Regex("""^(\d{1,3})[.)]\s+.+""").find(t) ?: return null
        return m.groupValues[1].toIntOrNull()
    }

    /** Inline spans: **bold**, *italic*, `code`, [text](url). Pure. */
    sealed class Span {
        data class Text(val text: String) : Span()
        data class Bold(val text: String) : Span()
        data class Italic(val text: String) : Span()
        data class Code(val text: String) : Span()
        data class Link(val text: String, val url: String) : Span()
    }

    fun parseInline(input: String): List<Span> {
        val spans = mutableListOf<Span>()
        var rest = input
        val pattern = Regex("""(\*\*[^*]+\*\*)|(\*[^*\n]+\*)|(`[^`\n]+`)|(\[[^\]]+\]\([^)\s]+\))""")
        while (rest.isNotEmpty()) {
            val m = pattern.find(rest)
            if (m == null) {
                spans += Span.Text(rest)
                break
            }
            if (m.range.first > 0) spans += Span.Text(rest.substring(0, m.range.first))
            val tok = m.value
            when {
                tok.startsWith("**") -> spans += Span.Bold(tok.removeSurrounding("**"))
                tok.startsWith("`") -> spans += Span.Code(tok.removeSurrounding("`"))
                tok.startsWith("[") -> {
                    val text = tok.substringAfter("[").substringBefore("]")
                    val url = tok.substringAfter("(").substringBefore(")")
                    spans += Span.Link(text, url)
                }
                else -> spans += Span.Italic(tok.removeSurrounding("*"))
            }
            rest = rest.substring(m.range.last + 1)
        }
        return spans
    }
}

/** Unified-diff line classification for the diff viewer (pure). */
object DiffLines {
    enum class Kind { FILE, HUNK, ADD, DEL, CONTEXT }
    data class Line(val kind: Kind, val text: String)

    fun parse(diff: String): List<Line> = diff.replace("\r\n", "\n").split("\n").map { raw ->
        val kind = when {
            raw.startsWith("diff --git") || raw.startsWith("+++") || raw.startsWith("---") -> Kind.FILE
            raw.startsWith("@@") -> Kind.HUNK
            raw.startsWith("+") -> Kind.ADD
            raw.startsWith("-") -> Kind.DEL
            else -> Kind.CONTEXT
        }
        Line(kind, raw)
    }

    fun changedFiles(diff: String): List<String> =
        Regex("""(?m)^diff --git a/(.+?) b/""").findAll(diff).map { it.groupValues[1] }.toList()
}
