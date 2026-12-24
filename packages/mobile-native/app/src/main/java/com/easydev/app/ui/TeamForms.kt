package com.easydev.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.easydev.app.data.TeamBot
import com.easydev.app.data.TeamChannel
import com.easydev.app.data.TeamEngine
import com.easydev.app.data.TeamTrigger

// ---- shared form pieces -------------------------------------------------------

@Composable
internal fun TeamField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    singleLine: Boolean = true,
    minLines: Int = 1,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = singleLine,
        minLines = minLines,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun TeamSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** Single-choice chip row: (value, label) pairs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TeamChoiceRow(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
    ) {
        options.forEach { (value, label) ->
            FilterChip(
                selected = selected == value,
                onClick = { onSelect(value) },
                label = { Text(label, maxLines = 1) },
            )
        }
    }
}

/**
 * Avatar icon picker: line glyphs only (no emoji), 48dp touch targets,
 * selected state carried by border + tint + semantics, not color alone.
 */
@Composable
internal fun TeamIconPicker(selectedKey: String, onSelect: (String) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
    ) {
        TEAM_ICON_KEYS.forEach { key ->
            val isSelected = key == selectedKey
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(48.dp)
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        RoundedCornerShape(6.dp),
                    )
                    .border(
                        width = if (isSelected) 2.dp else 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outlineVariant,
                        shape = RoundedCornerShape(6.dp),
                    )
                    .clickable(role = Role.RadioButton) { onSelect(key) }
                    .semantics {
                        contentDescription = key
                        selected = isSelected
                    },
            ) {
                GlyphIcon(
                    teamIconGlyph(key),
                    size = 24.dp,
                    tint = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TeamSaveBar(
    lang: String,
    enabled: Boolean,
    onSave: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (onDelete != null) {
            OutlinedButton(
                onClick = onDelete,
                modifier = Modifier.heightIn(min = 52.dp),
            ) {
                Icon(
                    Icons.Filled.Delete, contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.width(6.dp))
                Text(Strings.t(lang, "delete"), color = MaterialTheme.colorScheme.error)
            }
        }
        Button(
            onClick = onSave,
            enabled = enabled,
            modifier = Modifier.weight(1f).heightIn(min = 52.dp),
        ) {
            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(Strings.t(lang, "save"))
        }
    }
}

// ---- bot profile / editor -----------------------------------------------------

@Composable
internal fun TeamBotProfile(
    lang: String,
    team: TeamUiState,
    vm: TeamViewModel,
    botId: String?,
) {
    val existing = team.snapshot.bots.firstOrNull { it.id == botId }
    val isNew = botId == null
    // Form state is keyed by bot id so switching bots resets the fields.
    var name by remember(botId) { mutableStateOf(existing?.name ?: "") }
    var emoji by remember(botId) { mutableStateOf(teamIconKey(existing?.emoji ?: "bot")) }
    var description by remember(botId) { mutableStateOf(existing?.description ?: "") }
    var personality by remember(botId) { mutableStateOf(existing?.personality ?: "") }
    var instructions by remember(botId) { mutableStateOf(existing?.instructions ?: "") }
    var model by remember(botId) { mutableStateOf(existing?.model ?: "") }
    var engineKind by remember(botId) { mutableStateOf(existing?.engineKind ?: "zen") }
    var engineId by remember(botId) { mutableStateOf(existing?.engineId ?: "") }
    var approvalMode by remember(botId) { mutableStateOf(existing?.approvalMode ?: "ask") }
    var computerMode by remember(botId) { mutableStateOf(existing?.computerMode ?: "server") }
    var voice by remember(botId) { mutableStateOf(existing?.voice ?: "") }
    var memory by remember(botId) { mutableStateOf(existing?.memoryEnabled ?: true) }
    var pinned by remember(botId) { mutableStateOf(existing?.pinned ?: false) }
    var hidden by remember(botId) { mutableStateOf(existing?.hidden ?: false) }
    var confirmDelete by remember { mutableStateOf(false) }

    // The snapshot may arrive after first composition (deep entry / refresh).
    LaunchedEffect(existing?.id) {
        if (existing != null && name.isBlank()) {
            name = existing.name; emoji = teamIconKey(existing.emoji)
            description = existing.description; personality = existing.personality
            instructions = existing.instructions; model = existing.model
            engineKind = existing.engineKind
            engineId = existing.engineId; approvalMode = existing.approvalMode
            computerMode = existing.computerMode; voice = existing.voice
            memory = existing.memoryEnabled; pinned = existing.pinned
            hidden = existing.hidden
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TeamTopBar(
            lang,
            if (isNew) Strings.t(lang, "team_new_bot")
            else existing?.name ?: Strings.t(lang, "team_profile"),
        ) { vm.back() }
        Column(
            modifier = Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TeamAvatar(emoji, name.ifBlank { "?" }, existing?.color ?: "", size = 56)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        name.ifBlank { Strings.t(lang, "team_new_bot") },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    val meta = listOf(
                        existing?.status ?: "",
                        model,
                        team.snapshot.engines.firstOrNull { it.id == engineId }?.name ?: "",
                    ).filter { it.isNotBlank() }.joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(
                            meta, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (pinned) {
                    Icon(
                        Icons.Filled.Star, contentDescription = Strings.t(lang, "team_pin"),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            if (!isNew && existing != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    SmallOutlinedButton(Strings.t(lang, "team_chat"), onClick = {
                        vm.openBotChat(existing.id)
                    })
                    SmallOutlinedButton(Strings.t(lang, "team_memory"), onClick = {
                        vm.go(TeamRoute.memory(existing.id))
                    })
                    SmallOutlinedButton(Strings.t(lang, "team_computer"), onClick = {
                        vm.go(TeamRoute.computer(existing.id))
                    })
                    SmallOutlinedButton(Strings.t(lang, "team_duplicate"), onClick = {
                        vm.duplicateBot(existing.id)
                    })
                    SmallOutlinedButton(
                        Strings.t(lang, if (pinned) "team_unpin" else "team_pin"),
                        onClick = {
                        pinned = !pinned
                        vm.toggleBotFlag(existing, "pinned")
                    })
                    SmallOutlinedButton(
                        Strings.t(lang, if (hidden) "team_unhide" else "team_hide"),
                        onClick = {
                        hidden = !hidden
                        vm.toggleBotFlag(existing, "hidden")
                    })
                }
            }

            SectionTitle(Strings.t(lang, "team_profile"))
            TeamField(Strings.t(lang, "team_name"), name, { name = it })
            SectionTitle(Strings.t(lang, "team_icon"))
            TeamIconPicker(selectedKey = emoji, onSelect = { emoji = it })
            TeamField(
                Strings.t(lang, "team_role"), description,
                { description = it }, singleLine = false,
            )
            TeamField(
                Strings.t(lang, "team_personality"), personality,
                { personality = it }, singleLine = false, minLines = 2,
            )
            TeamField(
                Strings.t(lang, "team_instructions"), instructions,
                { instructions = it }, singleLine = false, minLines = 4,
            )

            SectionTitle(Strings.t(lang, "team_engine_kind"))
            TeamChoiceRow(
                options = listOf("zen", "openai", "acp", "cli").map { it to it },
                selected = engineKind,
                onSelect = { engineKind = it },
            )
            SectionTitle(Strings.t(lang, "team_engine"))
            TeamChoiceRow(
                options = listOf("" to Strings.t(lang, "default_model")) +
                    team.snapshot.engines.map { it.id to it.name },
                selected = engineId,
                onSelect = { picked ->
                    engineId = picked
                    // Picking an engine row also adopts its kind.
                    team.snapshot.engines.firstOrNull { it.id == picked }
                        ?.let { engineKind = it.kind }
                },
            )
            TeamField(Strings.t(lang, "team_model"), model, { model = it })

            SectionTitle(Strings.t(lang, "team_approval_mode"))
            TeamChoiceRow(
                options = listOf(
                    "ask" to Strings.t(lang, "team_approval_ask"),
                    "auto" to Strings.t(lang, "team_approval_auto"),
                    "full" to Strings.t(lang, "team_approval_full"),
                ),
                selected = approvalMode,
                onSelect = { approvalMode = it },
            )
            SectionTitle(Strings.t(lang, "team_computer"))
            TeamChoiceRow(
                options = listOf(
                    "none" to Strings.t(lang, "team_computer_none"),
                    "server" to Strings.t(lang, "team_computer_server"),
                    "local" to Strings.t(lang, "team_computer_local"),
                ),
                selected = computerMode,
                onSelect = { computerMode = it },
            )
            TeamSwitchRow(
                Strings.t(lang, "team_voice"),
                voice.isNotBlank() && voice != "off",
            ) { on -> voice = if (on) voice.ifBlank { "default" } else "" }
            TeamSwitchRow(Strings.t(lang, "team_memory_on"), memory) { memory = it }
            TeamSwitchRow(Strings.t(lang, "team_pin"), pinned) { pinned = it }
            TeamSwitchRow(Strings.t(lang, "team_hide"), hidden) { hidden = it }

            TeamSaveBar(
                lang,
                enabled = name.isNotBlank(),
                onSave = {
                    val bot = (existing ?: TeamBot(id = "", name = "")).copy(
                        name = name.trim(),
                        emoji = emoji.trim(),
                        description = description.trim(),
                        personality = personality.trim(),
                        instructions = instructions.trim(),
                        model = model.trim(),
                        engineKind = engineKind,
                        engineId = engineId,
                        approvalMode = approvalMode,
                        computerMode = computerMode,
                        voice = voice,
                        memoryEnabled = memory,
                        pinned = pinned,
                        hidden = hidden,
                    )
                    vm.saveBot(bot, isNew) { savedId ->
                        if (isNew && savedId.isNotBlank()) vm.openBotChat(savedId)
                        else vm.back()
                    }
                },
                onDelete = if (!isNew) ({ confirmDelete = true }) else null,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
    if (confirmDelete && existing != null) {
        TeamConfirmDelete(lang, existing.name, onDismiss = { confirmDelete = false }) {
            confirmDelete = false
            vm.deleteBot(existing.id)
        }
    }
}

// ---- channel editor -----------------------------------------------------------

@Composable
internal fun TeamChannelEdit(
    lang: String,
    team: TeamUiState,
    vm: TeamViewModel,
    channelId: String?,
) {
    val existing = team.snapshot.channels.firstOrNull { it.id == channelId }
    val isNew = channelId == null
    var name by remember(channelId) { mutableStateOf(existing?.name ?: "") }
    var description by remember(channelId) { mutableStateOf(existing?.description ?: "") }
    var members by remember(channelId) {
        mutableStateOf(existing?.memberIds?.toSet() ?: emptySet())
    }
    var responder by remember(channelId) { mutableStateOf(existing?.responder ?: "auto") }
    var leadBotId by remember(channelId) { mutableStateOf(existing?.leadBotId ?: "") }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(existing?.id) {
        if (existing != null && name.isBlank()) {
            name = existing.name
            description = existing.description
            members = existing.memberIds.toSet()
            responder = existing.responder; leadBotId = existing.leadBotId
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TeamTopBar(
            lang,
            if (isNew) Strings.t(lang, "team_new_channel")
            else existing?.name ?: Strings.t(lang, "team_channels"),
        ) { vm.back() }
        Column(
            modifier = Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!isNew && existing != null) {
                SmallOutlinedButton(Strings.t(lang, "team_chat"), onClick = {
                    vm.openChannelChat(existing.id)
                })
            }
            TeamField(Strings.t(lang, "team_name"), name, { name = it })
            TeamField(
                Strings.t(lang, "team_instructions"), description,
                { description = it }, singleLine = false, minLines = 2,
            )
            SectionTitle(Strings.t(lang, "team_members"))
            if (team.snapshot.bots.isEmpty()) {
                Text(
                    Strings.t(lang, "team_no_bots"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            team.snapshot.bots.forEach { bot ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    TeamAvatar(bot.emoji, bot.name, bot.color, size = 32)
                    Spacer(Modifier.width(10.dp))
                    Text(bot.name, modifier = Modifier.weight(1f))
                    Checkbox(
                        checked = bot.id in members,
                        onCheckedChange = { checked ->
                            members = if (checked) members + bot.id else members - bot.id
                        },
                    )
                }
            }
            SectionTitle(Strings.t(lang, "team_responder"))
            TeamChoiceRow(
                options = listOf("auto", "lead", "mention").map { it to it },
                selected = responder,
                onSelect = { responder = it },
            )
            if (members.isNotEmpty()) {
                SectionTitle(Strings.t(lang, "team_lead_bot"))
                TeamChoiceRow(
                    options = team.snapshot.bots
                        .filter { it.id in members }
                        .map { it.id to it.name },
                    selected = leadBotId,
                    onSelect = { leadBotId = it },
                )
            }
            TeamSaveBar(
                lang,
                enabled = name.isNotBlank(),
                onSave = {
                    val channel = (existing ?: TeamChannel(id = "", name = "")).copy(
                        name = name.trim(),
                        description = description.trim(),
                        memberIds = members.toList(),
                        responder = responder,
                        leadBotId = leadBotId.takeIf { it in members } ?: "",
                    )
                    vm.saveChannel(channel, isNew) { savedId ->
                        if (isNew && savedId.isNotBlank()) vm.openChannelChat(savedId)
                        else vm.back()
                    }
                },
                onDelete = if (!isNew) ({ confirmDelete = true }) else null,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
    if (confirmDelete && existing != null) {
        TeamConfirmDelete(lang, existing.name, onDismiss = { confirmDelete = false }) {
            confirmDelete = false
            vm.deleteChannel(existing.id)
        }
    }
}

// ---- trigger editor -----------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TeamTriggerEdit(
    lang: String,
    team: TeamUiState,
    vm: TeamViewModel,
    triggerId: String?,
) {
    val existing = team.snapshot.triggers.firstOrNull { it.id == triggerId }
    val isNew = triggerId == null
    var name by remember(triggerId) { mutableStateOf(existing?.name ?: "") }
    var kind by remember(triggerId) { mutableStateOf(existing?.kind ?: "schedule") }
    var botId by remember(triggerId) {
        mutableStateOf(existing?.botId ?: team.snapshot.bots.firstOrNull()?.id ?: "")
    }
    var interval by remember(triggerId) {
        mutableStateOf(existing?.intervalMinutes?.toString() ?: "")
    }
    var time by remember(triggerId) { mutableStateOf(existing?.time ?: "") }
    var weekdays by remember(triggerId) {
        mutableStateOf(existing?.weekdays?.toSet() ?: emptySet())
    }
    var prompt by remember(triggerId) { mutableStateOf(existing?.prompt ?: "") }
    var enabled by remember(triggerId) { mutableStateOf(existing?.enabled ?: true) }
    var confirmDelete by remember { mutableStateOf(false) }
    var secretToShow by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(existing?.id) {
        if (existing != null && name.isBlank()) {
            name = existing.name; kind = existing.kind; botId = existing.botId
            interval = existing.intervalMinutes?.toString() ?: ""
            time = existing.time; weekdays = existing.weekdays.toSet()
            prompt = existing.prompt
            enabled = existing.enabled
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TeamTopBar(
            lang,
            if (isNew) Strings.t(lang, "team_new_trigger")
            else existing?.name ?: Strings.t(lang, "team_triggers"),
        ) { vm.back() }
        Column(
            modifier = Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TeamField(Strings.t(lang, "team_name"), name, { name = it })
            SectionTitle(Strings.t(lang, "team_kind"))
            TeamChoiceRow(
                options = listOf(
                    "schedule" to "schedule",
                    "webhook" to "webhook",
                    "app_event" to "app_event",
                ),
                selected = kind,
                onSelect = { kind = it },
            )
            SectionTitle(Strings.t(lang, "team_bot"))
            TeamChoiceRow(
                options = team.snapshot.bots.map { it.id to it.name },
                selected = botId,
                onSelect = { botId = it },
            )
            if (kind == "schedule") {
                TeamField(
                    Strings.t(lang, "team_interval_minutes"), interval,
                    { interval = it.filter { c -> c.isDigit() } },
                )
                TeamField(Strings.t(lang, "team_time_hhmm"), time, { time = it })
                SectionTitle(Strings.t(lang, "team_weekdays"))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    (1..7).forEach { day ->
                        FilterChip(
                            selected = day in weekdays,
                            onClick = {
                                weekdays = if (day in weekdays) {
                                    weekdays - day
                                } else weekdays + day
                            },
                            label = { Text(day.toString()) },
                        )
                    }
                }
            }
            if (existing?.hasWebhookSecret == true) {
                StatusChip("webhook secret", showCheck = true)
            }
            TeamField(
                Strings.t(lang, "team_prompt"), prompt,
                { prompt = it }, singleLine = false, minLines = 3,
            )
            TeamSwitchRow(Strings.t(lang, "enabled"), enabled) { enabled = it }
            if (!isNew && existing != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallOutlinedButton(
                        Strings.t(lang, "team_run_now"),
                        onClick = { vm.triggerAction(existing.id, "run") },
                        enabled = existing.id !in team.busyIds,
                    )
                    SmallOutlinedButton(
                        Strings.t(
                            lang,
                            if (existing.paused) "team_resume" else "team_pause",
                        ),
                        onClick = {
                            vm.triggerAction(
                                existing.id,
                                if (existing.paused) "resume" else "pause",
                            )
                        },
                        enabled = existing.id !in team.busyIds,
                    )
                }
            }
            TeamSaveBar(
                lang,
                enabled = name.isNotBlank() && botId.isNotBlank() &&
                    (kind != "schedule" || interval.isNotBlank() || time.isNotBlank()),
                onSave = {
                    val trigger = (existing ?: TeamTrigger(id = "", name = "")).copy(
                        name = name.trim(),
                        kind = kind,
                        botId = botId,
                        intervalMinutes = interval.toIntOrNull(),
                        time = time.trim(),
                        weekdays = weekdays.sorted(),
                        prompt = prompt.trim(),
                        enabled = enabled,
                    )
                    vm.saveTrigger(trigger, isNew) { saved ->
                        if (saved.webhookSecret.isNotBlank()) {
                            secretToShow = saved.webhookSecret
                        } else {
                            vm.back()
                        }
                    }
                },
                onDelete = if (!isNew) ({ confirmDelete = true }) else null,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
    if (confirmDelete && existing != null) {
        TeamConfirmDelete(lang, existing.name, onDismiss = { confirmDelete = false }) {
            confirmDelete = false
            vm.deleteTrigger(existing.id)
        }
    }
    secretToShow?.let { secret ->
        val context = LocalContext.current
        AlertDialog(
            onDismissRequest = { secretToShow = null; vm.back() },
            title = { Text(Strings.t(lang, "team_webhook_secret")) },
            text = {
                Surface(
                    color = CodeBg, shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        secret,
                        color = CodeText, fontFamily = JetBrainsMono,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    copyToClipboard(context, "webhook secret", secret)
                    secretToShow = null
                    vm.back()
                }) { Text(Strings.t(lang, "copy")) }
            },
            dismissButton = {
                TextButton(onClick = { secretToShow = null; vm.back() }) {
                    Text(Strings.t(lang, "close"))
                }
            },
        )
    }
}

// ---- engine editor --------------------------------------------------------------

@Composable
internal fun TeamEngineEdit(
    lang: String,
    team: TeamUiState,
    vm: TeamViewModel,
    engineId: String?,
) {
    val existing = team.snapshot.engines.firstOrNull { it.id == engineId }
    val isNew = engineId == null
    var name by remember(engineId) { mutableStateOf(existing?.name ?: "") }
    var kind by remember(engineId) { mutableStateOf(existing?.kind ?: "zen") }
    var command by remember(engineId) { mutableStateOf(existing?.command ?: "") }
    var model by remember(engineId) { mutableStateOf(existing?.model ?: "") }
    var baseUrl by remember(engineId) { mutableStateOf(existing?.baseUrl ?: "") }
    var argsText by remember(engineId) {
        mutableStateOf(existing?.args?.joinToString(", ") ?: "")
    }
    var apiKey by remember(engineId) { mutableStateOf("") }
    var enabled by remember(engineId) { mutableStateOf(existing?.enabled ?: true) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(existing?.id) {
        if (existing != null && name.isBlank()) {
            name = existing.name; kind = existing.kind; command = existing.command
            model = existing.model; baseUrl = existing.baseUrl
            argsText = existing.args.joinToString(", ")
            enabled = existing.enabled
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TeamTopBar(
            lang,
            if (isNew) Strings.t(lang, "team_new_engine")
            else existing?.name ?: Strings.t(lang, "team_engines"),
        ) { vm.back() }
        Column(
            modifier = Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TeamField(Strings.t(lang, "team_name"), name, { name = it })
            SectionTitle(Strings.t(lang, "team_kind"))
            TeamChoiceRow(
                options = listOf("zen", "openai", "acp", "cli").map { it to it },
                selected = kind,
                onSelect = { kind = it },
            )
            TeamField(Strings.t(lang, "team_command"), command, { command = it })
            TeamField(Strings.t(lang, "team_args"), argsText, { argsText = it })
            TeamField(Strings.t(lang, "team_model"), model, { model = it })
            TeamField(Strings.t(lang, "team_endpoint"), baseUrl, { baseUrl = it })
            TeamField(Strings.t(lang, "team_api_key"), apiKey, { apiKey = it })
            if (existing?.hasKey == true) StatusChip("apiKey", showCheck = true)
            TeamSwitchRow(Strings.t(lang, "enabled"), enabled) { enabled = it }
            if (existing != null) {
                val availability = when (existing.available) {
                    true -> Strings.t(lang, "team_available")
                    false -> Strings.t(lang, "team_unavailable")
                    null -> existing.status
                }
                if (availability.isNotBlank() || existing.version.isNotBlank()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (availability.isNotBlank()) {
                            StatusChip(availability, filled = existing.available == true)
                        }
                        if (existing.version.isNotBlank()) StatusChip(existing.version)
                    }
                }
            }
            TeamSaveBar(
                lang,
                enabled = name.isNotBlank() &&
                    (kind != "openai" || baseUrl.isNotBlank()) &&
                    ((kind != "cli" && kind != "acp") || command.isNotBlank()),
                onSave = {
                    val engine = (existing ?: TeamEngine(id = "", name = "")).copy(
                        name = name.trim(),
                        kind = kind,
                        command = command.trim(),
                        model = model.trim(),
                        baseUrl = baseUrl.trim(),
                        args = argsText.split(",").map { it.trim() }
                            .filter { it.isNotEmpty() },
                        apiKey = apiKey.trim(),
                        enabled = enabled,
                    )
                    vm.saveEngine(engine, isNew) { vm.back() }
                },
                onDelete = if (!isNew) ({ confirmDelete = true }) else null,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
    if (confirmDelete && existing != null) {
        TeamConfirmDelete(lang, existing.name, onDismiss = { confirmDelete = false }) {
            confirmDelete = false
            vm.deleteEngine(existing.id)
        }
    }
}

// ---- more: engines, apps, runs, import/export -----------------------------------

@Composable
internal fun TeamMore(lang: String, team: TeamUiState, vm: TeamViewModel) {
    val context = LocalContext.current
    var importOpen by remember { mutableStateOf(false) }
    var connectAppId by remember { mutableStateOf<String?>(null) }
    val snap = team.snapshot

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { SectionTitle(Strings.t(lang, "team_engines")) }
        item {
            Button(
                onClick = { vm.go(TeamRoute.engineEdit(null)) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(Strings.t(lang, "team_new_engine"))
            }
        }
        if (snap.engines.isEmpty()) item { EmptyState(Strings.t(lang, "team_no_engines")) }
        itemsIndexed(snap.engines, key = { i, it -> "engine-$i:" + it.id }) { _, engine ->
            TeamCard(onClick = { vm.go(TeamRoute.engineEdit(engine.id)) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlyphIcon(Glyph.SERVER, size = 20.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(engine.name, fontWeight = FontWeight.Bold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        val meta = listOf(engine.kind, engine.command, engine.model)
                            .filter { it.isNotBlank() }.joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Text(
                                meta, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    when (engine.available) {
                        true -> StatusChip(Strings.t(lang, "team_available"), filled = true)
                        false -> StatusChip(Strings.t(lang, "team_unavailable"))
                        null -> if (engine.status.isNotBlank()) StatusChip(engine.status)
                    }
                }
            }
        }

        item { SectionTitle(Strings.t(lang, "team_apps")) }
        if (snap.apps.isEmpty()) item { EmptyState(Strings.t(lang, "team_no_apps")) }
        itemsIndexed(snap.apps, key = { i, it -> "app-$i:" + it.id }) { _, app ->
            TeamCard(onClick = null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TeamAvatar(app.emoji, app.name, "", size = 36)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(app.name, fontWeight = FontWeight.Bold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        if (app.description.isNotBlank()) {
                            Text(
                                app.description, maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (app.connected) {
                        Column(horizontalAlignment = Alignment.End) {
                            StatusChip(Strings.t(lang, "team_connected_app"), filled = true)
                            TextButton(
                                onClick = { vm.disconnectApp(app.id) },
                                enabled = app.id !in team.busyIds,
                            ) {
                                Text(
                                    Strings.t(lang, "team_disconnect"),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    } else {
                        SmallOutlinedButton(
                            Strings.t(lang, "team_connect"),
                            onClick = { connectAppId = app.id },
                            enabled = app.id !in team.busyIds,
                        )
                    }
                }
            }
        }

        item { SectionTitle(Strings.t(lang, "team_runs")) }
        if (snap.runs.isEmpty()) {
            item {
                Text(
                    "—",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
        }
        itemsIndexed(snap.runs.take(20), key = { i, it -> "run-$i:" + it.id }) { _, run ->
            TeamCard(onClick = null) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            run.title.ifBlank {
                                snap.triggers.firstOrNull { it.id == run.triggerId }?.name
                                    ?: snap.bots.firstOrNull { it.id == run.botId }?.name
                                    ?: run.id
                            },
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if (run.status.isNotBlank()) StatusChip(run.status)
                        if (run.startedAt > 0) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                teamTime(run.startedAt),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (run.output.isNotBlank()) {
                        Text(
                            run.output, maxLines = 3, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }

        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 12.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        vm.exportTeam { text ->
                            copyToClipboard(context, "team export", text)
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/markdown"
                                putExtra(Intent.EXTRA_SUBJECT, "easydev-team.md")
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            runCatching {
                                context.startActivity(
                                    Intent.createChooser(send, Strings.t(lang, "team_export"))
                                )
                            }
                        }
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                ) {
                    GlyphIcon(Glyph.SHARE, size = 16.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(Strings.t(lang, "team_export"))
                }
                OutlinedButton(
                    onClick = { importOpen = true },
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                ) {
                    GlyphIcon(Glyph.DOWNLOAD, size = 16.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(Strings.t(lang, "team_import"))
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    if (importOpen) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { importOpen = false },
            title = { Text(Strings.t(lang, "team_import")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        Strings.t(lang, "team_import_hint"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        minLines = 5,
                        maxLines = 10,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                            as? ClipboardManager
                        val clip: ClipData? = clipboard?.primaryClip
                        val pasted = clip?.takeIf { it.itemCount > 0 }
                            ?.getItemAt(0)?.coerceToText(context)?.toString()
                        if (!pasted.isNullOrBlank()) text = pasted
                    }) {
                        Text(Strings.t(lang, "team_import_clipboard"))
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.importTeam(text)
                        importOpen = false
                    },
                    enabled = text.isNotBlank(),
                ) { Text(Strings.t(lang, "team_import")) }
            },
            dismissButton = {
                TextButton(onClick = { importOpen = false }) {
                    Text(Strings.t(lang, "cancel"))
                }
            },
        )
    }

    connectAppId?.let { appId ->
        val app = snap.apps.firstOrNull { it.id == appId }
        var token by remember(appId) { mutableStateOf("") }
        var url by remember(appId) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { connectAppId = null },
            title = {
                Text(
                    Strings.t(lang, "team_connect") +
                        (app?.let { " · " + it.name } ?: "")
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TeamField(Strings.t(lang, "team_app_token"), token, { token = it })
                    TeamField(Strings.t(lang, "team_app_url"), url, { url = it })
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.connectApp(
                        appId,
                        token.ifBlank { null },
                        url.ifBlank { null },
                    ) { oauthUrl ->
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, android.net.Uri.parse(oauthUrl))
                            )
                        }
                    }
                    connectAppId = null
                }) { Text(Strings.t(lang, "team_connect")) }
            },
            dismissButton = {
                TextButton(onClick = { connectAppId = null }) {
                    Text(Strings.t(lang, "cancel"))
                }
            },
        )
    }
}

// ---- memory ---------------------------------------------------------------------

@Composable
internal fun TeamMemoryScreen(
    lang: String,
    team: TeamUiState,
    vm: TeamViewModel,
    botId: String,
) {
    val bot = team.snapshot.bots.firstOrNull { it.id == botId }
    var text by remember(botId) { mutableStateOf("") }
    LaunchedEffect(botId) { vm.loadMemory(botId) }
    LaunchedEffect(team.memoryText) {
        team.memoryText?.let { text = it }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        TeamTopBar(
            lang,
            Strings.t(lang, "team_memory") + (bot?.let { " · " + it.name } ?: ""),
        ) { vm.back() }
        Column(
            modifier = Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                Strings.t(lang, "team_memory_hint"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (team.memoryLoading) {
                LoadingState(Strings.t(lang, "loading"))
            } else {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    minLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { vm.clearMemory(botId) },
                        modifier = Modifier.heightIn(min = 52.dp),
                    ) {
                        Text(
                            Strings.t(lang, "team_memory_clear"),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Button(
                        onClick = { vm.saveMemory(botId, text) },
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                    ) {
                        Icon(
                            Icons.Filled.Check, contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(Strings.t(lang, "save"))
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

// ---- computer: files + terminal ---------------------------------------------------

@Composable
internal fun TeamComputerScreen(
    lang: String,
    team: TeamUiState,
    vm: TeamViewModel,
    botId: String,
) {
    val bot = team.snapshot.bots.firstOrNull { it.id == botId }
    var path by remember(botId) { mutableStateOf("") }
    var command by remember(botId) { mutableStateOf("") }
    LaunchedEffect(botId) { vm.loadComputer(botId) }

    Column(modifier = Modifier.fillMaxSize()) {
        TeamTopBar(
            lang,
            Strings.t(lang, "team_computer") + (bot?.let { " · " + it.name } ?: ""),
        ) { vm.back() }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle(Strings.t(lang, "team_files"))
                    Spacer(Modifier.weight(1f))
                    if (path.isNotBlank()) {
                        TextButton(onClick = {
                            path = path.trimEnd('/').substringBeforeLast('/', "")
                            vm.loadComputer(botId, path)
                        }) { Text(Strings.t(lang, "team_up")) }
                    }
                    TextButton(onClick = { vm.loadComputer(botId, path) }) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = Strings.t(lang, "refresh"),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                team.computer?.status?.takeIf { it.isNotBlank() }?.let { status ->
                    StatusChip(status, filled = status == "ready")
                }
                val cwd = team.computer?.cwd?.ifBlank { path } ?: path
                if (cwd.isNotBlank()) {
                    Text(
                        cwd,
                        fontFamily = JetBrainsMono, fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                team.computer?.note?.takeIf { it.isNotBlank() }?.let { note ->
                    Text(
                        note, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (team.computerLoading && team.computer == null) {
                item { LoadingState(Strings.t(lang, "loading")) }
            }
            val files = team.computer?.files ?: emptyList()
            if (!team.computerLoading && files.isEmpty()) {
                item { EmptyState(Strings.t(lang, "empty_files")) }
            }
            itemsIndexed(files, key = { i, it -> i.toString() + ":" + it.path }) { _, file ->
                TeamCard(onClick = if (file.isDir) {
                    {
                        path = file.path.ifBlank {
                            if (path.isBlank()) file.name else "$path/${file.name}"
                        }
                        vm.loadComputer(botId, path)
                    }
                } else null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GlyphIcon(
                            if (file.isDir) Glyph.FOLDER else Glyph.FILE,
                            size = 18.dp,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            file.name, modifier = Modifier.weight(1f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontFamily = JetBrainsMono, fontSize = 13.sp,
                        )
                        if (!file.isDir && file.size > 0) {
                            Text(
                                teamFileSize(file.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            item {
                SectionTitle(Strings.t(lang, "terminal"))
                if (team.terminalLog.isNotEmpty()) {
                    Surface(
                        color = CodeBg, shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp)
                                .heightIn(max = 280.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            team.terminalLog.forEach { line ->
                                Text(
                                    line,
                                    color = CodeText, fontFamily = JetBrainsMono,
                                    fontSize = 12.sp, lineHeight = 17.sp,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = command,
                        onValueChange = { command = it },
                        singleLine = true,
                        placeholder = { Text(Strings.t(lang, "team_command_hint")) },
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = {
                            vm.runTerminal(botId, command)
                            command = ""
                        },
                        enabled = command.isNotBlank() && !team.terminalBusy,
                        modifier = Modifier.heightIn(min = 52.dp),
                    ) {
                        Text(Strings.t(lang, "run"))
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

private fun teamFileSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0)
}
