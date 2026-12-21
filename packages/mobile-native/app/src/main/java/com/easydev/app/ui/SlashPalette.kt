package com.easydev.app.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.easydev.app.domain.SlashCommand
import com.easydev.app.domain.SlashCommands

/**
 * Slash-command palette shown above the composer while the input is
 * "/partial". Rows are mono command + localized description; tapping runs
 * the command. Rendered LTR for the command names inside RTL layouts.
 */
@Composable
fun SlashPalette(
    query: String,
    lang: String,
    onPick: (SlashCommand) -> Unit,
) {
    val commands = SlashCommands.filter(query)
    if (commands.isEmpty()) return
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
    ) {
        Column(modifier = Modifier.padding(vertical = 6.dp)) {
            Text(
                Strings.t(lang, "slash_title"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
            )
            LazyColumn(modifier = Modifier.heightIn(max = 264.dp)) {
                items(commands, key = { it.name }) { command ->
                    SlashRow(command, lang) { onPick(command) }
                }
            }
        }
    }
}

@Composable
private fun SlashRow(command: SlashCommand, lang: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            shape = RoundedCornerShape(8.dp),
        ) {
            LtrIsolate {
                Text(
                    command.display,
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    maxLines = 1,
                )
            }
        }
        Text(
            Strings.t(lang, command.descriptionKey),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            maxLines = 1,
        )
    }
}

/** /help — every command with its description, tap to run. */
@Composable
fun SlashHelpDialog(
    lang: String,
    onDismiss: () -> Unit,
    onPick: (SlashCommand) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlyphIcon(
                    Glyph.TERMINAL, size = 20.dp,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(8.dp))
                Text(Strings.t(lang, "slash_title"))
            }
        },
        text = {
            Column {
                Text(
                    Strings.t(lang, "slash_hint"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.size(8.dp))
                LazyColumn(modifier = Modifier.heightIn(max = 440.dp)) {
                    items(SlashCommands.ALL, key = { it.name }) { command ->
                        SlashRow(command, lang) { onPick(command) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(Strings.t(lang, "close")) }
        },
    )
}
