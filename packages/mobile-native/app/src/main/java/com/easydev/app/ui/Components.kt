package com.easydev.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.easydev.app.data.ChatMessage
import com.easydev.app.data.MsgRole
import com.easydev.app.domain.DiffLines
import com.easydev.app.domain.Markdown

fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
}

@Composable
fun LoadingState(text: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(color = AccentGreen)
        Spacer(Modifier.height(12.dp))
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun EmptyState(text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(">_ ", fontFamily = FontFamily.Monospace, fontSize = 28.sp, color = AccentGreen,
            fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(12.dp))
            Button(onClick = onAction) { Text(actionLabel) }
        }
    }
}

@Composable
fun ErrorState(message: String, retryLabel: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("⚠", fontSize = 28.sp, color = MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Button(onClick = onRetry) { Text("↻ $retryLabel") }
    }
}

@Composable
fun ErrorBanner(
    message: String,
    onDismiss: (() -> Unit)? = null,
    retryLabel: String? = null,
    onRetry: (() -> Unit)? = null,
) {
    Surface(
        color = MaterialTheme.colorScheme.error.copy(alpha = 0.15f),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("⚠ $message", modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
            if (retryLabel != null && onRetry != null) {
                TextButton(onClick = onRetry) { Text("↻ $retryLabel") }
            }
            if (onDismiss != null) {
                TextButton(onClick = onDismiss) { Text("✕") }
            }
        }
    }
}

private fun inlineAnnotated(text: String, codeColor: Color, linkColor: Color): AnnotatedString =
    buildAnnotatedString {
        for (span in Markdown.parseInline(text)) {
            when (span) {
                is Markdown.Span.Text -> append(span.text)
                is Markdown.Span.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(span.text) }
                is Markdown.Span.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(span.text) }
                is Markdown.Span.Code -> withStyle(
                    SpanStyle(fontFamily = FontFamily.Monospace, color = codeColor,
                        background = codeColor.copy(alpha = 0.12f))
                ) { append(span.text) }
                is Markdown.Span.Link -> withStyle(
                    SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)
                ) { append(span.text) }
            }
        }
    }

@Composable
fun MarkdownText(text: String, lang: String, modifier: Modifier = Modifier) {
    val blocks = remember(text) { Markdown.parse(text) }
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (block in blocks) {
            when (block) {
                is MarkdownBlockHeading -> Text(
                    inlineAnnotated(block.text, AccentGreen, BlueAccent),
                    style = when (block.level) {
                        1 -> MaterialTheme.typography.titleLarge
                        2 -> MaterialTheme.typography.titleMedium
                        else -> MaterialTheme.typography.bodyLarge
                    },
                    fontWeight = FontWeight.Bold,
                )
                is MdBlockParagraph -> SelectionContainer {
                    Text(
                        inlineAnnotated(block.text, AccentGreen, BlueAccent),
                        style = MaterialTheme.typography.bodyMedium,
                        lineHeight = 22.sp,
                    )
                }
                is MdBlockCode -> {
                    var copied by remember(block.code) { mutableStateOf(false) }
                    Surface(
                        color = CodeBg, shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)),
                    ) {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(block.language.ifBlank { "code" },
                                    color = MutedDark, fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.weight(1f))
                                TextButton(onClick = {
                                    copyToClipboard(context, "code", block.code)
                                    copied = true
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                }) {
                                    Text(
                                        if (copied) Strings.t(lang, "copied") else Strings.t(lang, "copy"),
                                        fontSize = 11.sp, color = AccentGreen,
                                    )
                                }
                            }
                            SelectionContainer {
                                Text(
                                    block.code,
                                    color = TextDark,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.5.sp,
                                    lineHeight = 17.sp,
                                    modifier = Modifier.fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                }
                is MdBlockBullet -> Row(modifier = Modifier.padding(start = 8.dp)) {
                    Text(
                        if (block.ordered) "${block.index}." else "•",
                        color = AccentGreen, fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(inlineAnnotated(block.text, AccentGreen, BlueAccent),
                        style = MaterialTheme.typography.bodyMedium, lineHeight = 22.sp)
                }
                is MdBlockQuote -> Row {
                    Box(
                        Modifier.width(3.dp).height(20.dp)
                            .background(AccentGreen, RoundedCornerShape(2.dp))
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(inlineAnnotated(block.text, AccentGreen, BlueAccent),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontStyle = FontStyle.Italic)
                }
                is com.easydev.app.domain.MdBlock.Rule -> HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

// Typealiases keep the when-branches readable.
private typealias MarkdownBlockHeading = com.easydev.app.domain.MdBlock.Heading
private typealias MdBlockParagraph = com.easydev.app.domain.MdBlock.Paragraph
private typealias MdBlockCode = com.easydev.app.domain.MdBlock.Code
private typealias MdBlockBullet = com.easydev.app.domain.MdBlock.Bullet
private typealias MdBlockQuote = com.easydev.app.domain.MdBlock.Quote

@Composable
fun ToolCard(message: ChatMessage, lang: String) {
    var expanded by remember(message.id) { mutableStateOf(false) }
    val context = LocalContext.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp)),
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("⚙ ${message.toolName ?: Strings.t(lang, "tool")}",
                    color = Amber, fontSize = 12.5.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.weight(1f))
                Text(if (expanded) "▾" else "▸", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (expanded) {
                val output = message.toolOutput ?: message.content
                SelectionContainer {
                    Text(
                        output.ifBlank { "(no output)" },
                        fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                TextButton(onClick = { copyToClipboard(context, "tool output", output) }) {
                    Text(Strings.t(lang, "copy"), fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
fun MessageBubble(message: ChatMessage, lang: String) {
    when (message.role) {
        MsgRole.TOOL -> ToolCard(message, lang)
        MsgRole.SYSTEM -> Text(
            message.content,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        )
        MsgRole.USER -> Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(
                color = Color(0xFF12325E), shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(0.92f)
                    .border(1.dp, Color(0xFF1F4D8A), RoundedCornerShape(14.dp)),
            ) {
                SelectionContainer {
                    Text(
                        message.content, color = TextDark,
                        style = MaterialTheme.typography.bodyMedium, lineHeight = 22.sp,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }
        MsgRole.ASSISTANT -> Row(modifier = Modifier.fillMaxWidth()) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(0.96f)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp)),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    if (message.content.isBlank() && message.streaming) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp), color = AccentGreen, strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(Strings.t(lang, "thinking"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall)
                        }
                    } else {
                        MarkdownText(message.content, lang)
                        if (message.streaming) {
                            Text("▌", color = AccentGreen)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DiffView(diff: String, lang: String, modifier: Modifier = Modifier) {
    val lines = remember(diff) { DiffLines.parse(diff) }
    val files = remember(diff) { DiffLines.changedFiles(diff) }
    Column(modifier = modifier) {
        if (files.isNotEmpty()) {
            Text(files.joinToString("  ·  "),
                color = BlueAccent, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(bottom = 8.dp))
        }
        if (diff.isBlank()) {
            EmptyState(Strings.t(lang, "no_diff"))
            return@Column
        }
        Surface(
            color = CodeBg, shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp)),
        ) {
            SelectionContainer {
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(10.dp),
                ) {
                    // Cap rendering: a giant diff in a plain Column can
                    // jank or OOM; the full text stays copyable via export.
                    for (line in lines.take(MAX_DIFF_LINES)) {
                        val color = when (line.kind) {
                            DiffLines.Kind.FILE -> BlueAccent
                            DiffLines.Kind.HUNK -> Amber
                            DiffLines.Kind.ADD -> AccentGreen
                            DiffLines.Kind.DEL -> RedAccent
                            DiffLines.Kind.CONTEXT -> MutedDark
                        }
                        Text(
                            line.text.ifEmpty { " " },
                            color = color,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp, lineHeight = 16.sp,
                            fontWeight = if (line.kind == DiffLines.Kind.FILE) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                    if (lines.size > MAX_DIFF_LINES) {
                        Text(
                            "+${lines.size - MAX_DIFF_LINES} ${Strings.t(lang, "more_lines")}",
                            color = Amber, fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp, modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

private const val MAX_DIFF_LINES = 2_000

@Composable
fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(vertical = 8.dp))
}

@Composable
fun SmallOutlinedButton(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    OutlinedButton(onClick = onClick, enabled = enabled) {
        Text(text, fontSize = 12.sp)
    }
}
