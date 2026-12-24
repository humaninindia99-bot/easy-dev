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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.easydev.app.data.ChatMessage
import com.easydev.app.data.MsgRole
import com.easydev.app.domain.DiffLines
import com.easydev.app.domain.Markdown
import kotlinx.coroutines.delay

fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
}

/** Small status dot (health / connection). [description] is for TalkBack. */
@Composable
fun HealthDot(color: Color, description: String? = null, size: Int = 8) {
    Box(
        Modifier.size(size.dp)
            .background(color, RoundedCornerShape(50))
            .then(
                if (description != null) {
                    Modifier.semantics { contentDescription = description }
                } else Modifier
            )
    )
}

/**
 * Instrument chip: FREE is the one loud filled chip; LOCAL/CONNECTED and
 * capability tags are quiet outlines. Mono, tabular, small radius.
 */
@Composable
fun StatusChip(
    text: String,
    filled: Boolean = false,
    color: Color? = null,
    showCheck: Boolean = false,
) {
    val chipColor = color ?: MaterialTheme.colorScheme.onSurfaceVariant
    val fg = if (filled) OnAccentMono else chipColor
    Surface(
        color = if (filled) AccentMono else Color.Transparent,
        shape = RoundedCornerShape(4.dp),
        modifier = if (filled) Modifier
        else Modifier.border(
            1.dp, color ?: MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp),
        ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
            if (showCheck) {
                Icon(
                    Icons.Filled.Check, contentDescription = null,
                    modifier = Modifier.size(11.dp), tint = fg,
                )
            }
            Text(
                text,
                style = statStyle(10f, FontWeight.Bold),
                color = fg,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun LoadingState(text: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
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
        Text(
            ">_",
            fontFamily = JetBrainsMono, fontSize = 28.sp,
            color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(12.dp))
            Button(onClick = onAction, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(actionLabel)
            }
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
        Icon(
            Icons.Filled.Warning, contentDescription = null,
            tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(28.dp),
        )
        Spacer(Modifier.height(8.dp))
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Button(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(retryLabel)
        }
    }
}

@Composable
fun ErrorBanner(
    message: String,
    lang: String = "en",
    onDismiss: (() -> Unit)? = null,
    retryLabel: String? = null,
    onRetry: (() -> Unit)? = null,
) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f), MaterialTheme.shapes.small),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.Warning, contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                message, modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodySmall,
            )
            if (retryLabel != null && onRetry != null) {
                TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(retryLabel)
                }
            }
            if (onDismiss != null) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = Strings.t(lang, "dismiss"),
                        modifier = Modifier.size(18.dp),
                    )
                }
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
                    SpanStyle(fontFamily = JetBrainsMono, color = codeColor,
                        background = codeColor.copy(alpha = 0.14f))
                ) { append(span.text) }
                is Markdown.Span.Link -> withStyle(
                    SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)
                ) { append(span.text) }
            }
        }
    }


/**
 * Keeps a chat pinned to the very bottom while an answer streams in.
 * scrollToItem(last, MAX) clamps to the end of the (growing) last item;
 * animateScrollToItem(last) only aligns its top, which pushed the text
 * below the fold. Only sticks while the user is near the bottom, so
 * scrolling up to read is not fought.
 */
@Composable
fun AutoScrollToBottom(listState: LazyListState, itemCount: Int, lastContentLength: Int) {
    val nearBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount == 0 || lastVisible >= info.totalItemsCount - 2
        }
    }
    LaunchedEffect(itemCount) {
        if (itemCount > 0) listState.scrollToItem(itemCount - 1, Int.MAX_VALUE)
    }
    LaunchedEffect(lastContentLength) {
        if (itemCount > 0 && nearBottom) {
            listState.scrollToItem(itemCount - 1, Int.MAX_VALUE)
        }
    }
}

@Composable
fun MarkdownText(text: String, lang: String, modifier: Modifier = Modifier) {
    val blocks = remember(text) { Markdown.parse(text) }
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val accent = MaterialTheme.colorScheme.primary
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (block in blocks) {
            when (block) {
                is MarkdownBlockHeading -> Text(
                    inlineAnnotated(block.text, accent, accent),
                    style = when (block.level) {
                        1 -> MaterialTheme.typography.titleLarge
                        2 -> MaterialTheme.typography.titleMedium
                        else -> MaterialTheme.typography.bodyLarge
                    },
                    fontWeight = FontWeight.Bold,
                )
                is MdBlockParagraph -> SelectionContainer {
                    Text(
                        inlineAnnotated(block.text, accent, accent),
                        style = MaterialTheme.typography.bodyMedium,
                        lineHeight = 22.sp,
                    )
                }
                is MdBlockCode -> {
                    var copied by remember(block.code) { mutableStateOf(false) }
                    // Code is always LTR/left-aligned, even in the RTL UI.
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Surface(
                        color = CodeBg, shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small),
                    ) {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    block.language.ifBlank { "code" },
                                    color = CodeMuted, style = statStyle(11f),
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = {
                                        copyToClipboard(context, "code", block.code)
                                        copied = true
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    GlyphIcon(
                                        Glyph.COPY, size = 14.dp, tint = AccentMono,
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        if (copied) Strings.t(lang, "copied") else Strings.t(lang, "copy"),
                                        fontSize = 11.sp, color = AccentMono,
                                    )
                                }
                            }
                            SelectionContainer {
                                Text(
                                    block.code,
                                    color = CodeText,
                                    fontFamily = JetBrainsMono,
                                    fontSize = 12.5.sp,
                                    lineHeight = 17.sp,
                                    textAlign = TextAlign.Left,
                                    softWrap = false,
                                    modifier = Modifier.fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                    }
                }
                is MdBlockBullet -> Row(modifier = Modifier.padding(start = 8.dp)) {
                    Text(
                        if (block.ordered) "${block.index}." else "•",
                        color = accent, fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        inlineAnnotated(block.text, accent, accent),
                        style = MaterialTheme.typography.bodyMedium, lineHeight = 22.sp,
                    )
                }
                is MdBlockQuote -> Row {
                    Box(
                        Modifier.width(3.dp).height(20.dp)
                            .background(AccentMono, RoundedCornerShape(2.dp))
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        inlineAnnotated(block.text, accent, accent),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontStyle = FontStyle.Italic,
                    )
                }
                is com.easydev.app.domain.MdBlock.Rule ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small),
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Build, contentDescription = null,
                    tint = LocalStatusColors.current.warn, modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    message.toolName ?: Strings.t(lang, "tool"),
                    color = MaterialTheme.colorScheme.onSurface, style = statStyle(12.5f),
                    modifier = Modifier.weight(1f), maxLines = 1,
                )
                Icon(
                    if (expanded) Icons.Filled.KeyboardArrowUp
                    else Icons.Filled.KeyboardArrowDown,
                    contentDescription = Strings.t(
                        lang, if (expanded) "collapse" else "expand",
                    ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
            if (expanded) {
                val output = message.toolOutput ?: message.content
                SelectionContainer {
                    Text(
                        output.ifBlank { "(no output)" },
                        fontFamily = JetBrainsMono, fontSize = 11.5.sp, lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                TextButton(
                    onClick = { copyToClipboard(context, "tool output", output) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(Strings.t(lang, "copy"), fontSize = 11.sp)
                }
            }
        }
    }
}

private fun formatLatency(ms: Long): String =
    if (ms < 1_000) "${ms}ms" else "%.2fs".format(ms / 1000.0)

/**
 * Signature route strip on every assistant answer (DESIGN.md): inset mono
 * readout with a 3dp mono start border, always LTR even in the RTL UI.
 * Model that actually answered · badge (free/local/your key, outline) ·
 * latency / first token / tok/s / tokens · fallback hop chips. While
 * streaming it shows a live "routing…" timer — waiting is instrumented too.
 */
@Composable
fun RouteStrip(message: ChatMessage, lang: String, fallbackModel: String? = null) {
    val model = message.routeModel ?: fallbackModel ?: return
    val status = LocalStatusColors.current
    var elapsedMs by remember(message.id, message.streaming) {
        mutableStateOf(
            if (message.created > 0) System.currentTimeMillis() - message.created else 0L
        )
    }
    LaunchedEffect(message.id, message.streaming) {
        while (message.streaming) {
            if (message.created > 0) {
                elapsedMs = System.currentTimeMillis() - message.created
            }
            delay(100)
        }
    }
    val badgeText = when (message.routeBadge) {
        "FREE" -> Strings.t(lang, "free_badge")
        "LOCAL" -> Strings.t(lang, "local_badge")
        "CONNECTED" -> Strings.t(lang, "connected_badge")
        else -> null
    }
    val description = buildString {
        append(model)
        badgeText?.let { append(", $it") }
        if (message.streaming) {
            append(", ${Strings.t(lang, "route_routing")} ${formatLatency(elapsedMs)}")
        }
        message.routeLatencyMs?.let {
            append(", ${Strings.t(lang, "route_latency")} ${formatLatency(it)}")
        }
        message.routeTtftMs?.let {
            append(", ${Strings.t(lang, "route_first_token")} ${formatLatency(it)}")
        }
        if (message.routeHops.isNotEmpty()) {
            append(", ${Strings.t(lang, "route_via")} ${message.routeHops.joinToString(", ")}")
        }
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = RoundedCornerShape(4.dp),
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                .semantics(mergeDescendants = true) { contentDescription = description },
        ) {
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                Box(Modifier.width(3.dp).fillMaxHeight().background(AccentMono))
                Column(
                    modifier = Modifier.weight(1f)
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        HealthDot(
                            color = when {
                                message.error -> status.err
                                message.streaming -> status.warn
                                else -> status.ok
                            },
                        )
                        Text(
                            model,
                            style = statStyle(12f, FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        when (message.routeBadge) {
                            "FREE" -> StatusChip(
                                Strings.t(lang, "free_badge"),
                                color = MaterialTheme.colorScheme.primary,
                            )
                            "LOCAL" -> StatusChip(
                                Strings.t(lang, "local_badge"), color = status.info,
                            )
                            "CONNECTED" -> StatusChip(
                                Strings.t(lang, "connected_badge"), color = status.warn,
                            )
                        }
                    }
                    val stats = buildList {
                        if (message.streaming) {
                            add(
                                "${Strings.t(lang, "route_routing")} " +
                                    formatLatency(elapsedMs)
                            )
                        }
                        message.routeLatencyMs?.let {
                            add("${Strings.t(lang, "route_latency")} ${formatLatency(it)}")
                        }
                        message.routeTtftMs?.let {
                            add(
                                "${Strings.t(lang, "route_first_token")} " +
                                    formatLatency(it)
                            )
                        }
                        val tokens = message.routeTokens
                        val total = message.routeLatencyMs
                        val ttft = message.routeTtftMs ?: 0L
                        if (tokens != null && total != null && total > ttft) {
                            val perSecond = tokens * 1000.0 / (total - ttft)
                            add("${"%.0f".format(perSecond)} tok/s")
                        }
                        if (tokens != null) {
                            add("$tokens ${Strings.t(lang, "route_tokens")}")
                        }
                    }
                    if (stats.isNotEmpty()) {
                        Text(
                            stats.joinToString("  ·  "),
                            style = statStyle(11.5f),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    if (message.routeHops.isNotEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                Strings.t(lang, "route_via"),
                                style = statStyle(11.5f),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            message.routeHops.forEachIndexed { index, hop ->
                                val last = index == message.routeHops.lastIndex
                                if (index > 0) {
                                    Text(
                                        "→",
                                        style = statStyle(11.5f),
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant,
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    HealthDot(
                                        color = if (last) status.ok else status.err,
                                        size = 6,
                                    )
                                    Text(
                                        hop,
                                        style = statStyle(11.5f).copy(
                                            textDecoration = if (last) {
                                                TextDecoration.None
                                            } else TextDecoration.LineThrough,
                                        ),
                                        color = if (last) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MessageBubble(message: ChatMessage, lang: String, fallbackRouteModel: String? = null) {
    // Clean, Claude-like transcript: the user turn is a soft warm bubble,
    // the assistant answer is plain text on the page — no card, no border.
    when (message.role) {
        MsgRole.TOOL -> ToolCard(message, lang)
        MsgRole.SYSTEM -> Text(
            message.content,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        )
        MsgRole.USER -> Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.fillMaxWidth(0.86f),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AttachmentThumbs(message.attachments, lang)
                    if (message.content.isNotBlank()) {
                        SelectionContainer {
                            Text(
                                message.content,
                                color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.bodyMedium, lineHeight = 23.sp,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                    }
                }
            }
        }
        MsgRole.ASSISTANT -> Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp),
        ) {
            if (message.content.isBlank() && message.streaming) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        color = MaterialTheme.colorScheme.primary, strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        Strings.t(lang, "thinking"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            } else {
                AttachmentThumbs(message.attachments, lang, generatedFullWidth = true)
                if (message.content.isNotBlank()) MarkdownText(message.content, lang)
                if (message.streaming) {
                    // Streaming caret: a drawn block, same as the web .caret.
                    Box(
                        modifier = Modifier.padding(top = 4.dp)
                            .size(width = 7.dp, height = 14.dp)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
            if (message.routeModel != null || fallbackRouteModel != null) {
                RouteStrip(message, lang, fallbackRouteModel)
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
            Text(
                files.joinToString("  ·  "),
                color = MaterialTheme.colorScheme.primary, style = statStyle(12f),
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        if (diff.isBlank()) {
            EmptyState(Strings.t(lang, "no_diff"))
            return@Column
        }
        Surface(
            color = CodeBg, shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small),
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
                            DiffLines.Kind.FILE -> AccentMono
                            DiffLines.Kind.HUNK -> LocalStatusColors.current.info
                            DiffLines.Kind.ADD -> LocalStatusColors.current.ok
                            DiffLines.Kind.DEL -> LocalStatusColors.current.err
                            DiffLines.Kind.CONTEXT -> CodeMuted
                        }
                        Text(
                            line.text.ifEmpty { " " },
                            color = color,
                            fontFamily = JetBrainsMono,
                            fontSize = 11.5.sp, lineHeight = 16.sp,
                            fontWeight = if (line.kind == DiffLines.Kind.FILE) {
                                FontWeight.Bold
                            } else FontWeight.Normal,
                        )
                    }
                    if (lines.size > MAX_DIFF_LINES) {
                        Text(
                            "+${lines.size - MAX_DIFF_LINES} ${Strings.t(lang, "more_lines")}",
                            color = LocalStatusColors.current.warn, fontFamily = JetBrainsMono,
                            fontSize = 11.5.sp, modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

private const val MAX_DIFF_LINES = 2_000

/** Instrument section header: mono label with a mono tick. */
@Composable
fun SectionTitle(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
    ) {
        Box(Modifier.size(width = 3.dp, height = 14.dp).background(AccentMono))
        Spacer(Modifier.width(8.dp))
        Text(
            text,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun SmallOutlinedButton(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    OutlinedButton(
        onClick = onClick, enabled = enabled,
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Text(text, fontSize = 12.sp)
    }
}
