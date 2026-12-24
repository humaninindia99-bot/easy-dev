package com.easydev.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.easydev.app.data.Screen
import com.easydev.app.domain.AppMode
import com.easydev.app.domain.SlashAction
import com.easydev.app.domain.SlashCommand
import com.easydev.app.domain.SlashCommands
import com.easydev.app.domain.ModelGroup
import com.easydev.app.domain.ProviderStatus
import com.easydev.app.domain.Zen
import com.easydev.app.domain.ZenModel
import com.easydev.app.domain.ZenProvider

/** Assistant | Coding agent segmented switch (Settings panel; the chat
 * itself switches targets from the unified target row / drawer). */
@Composable
fun ModeSwitch(state: UiState, vm: AppViewModel) {
    val lang = state.settings.language
    val haptics = LocalHapticFeedback.current
    val assistant = state.appMode == AppMode.ASSISTANT
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = RoundedCornerShape(999.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Row(modifier = Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            ModeCell(
                label = Strings.t(lang, "mode_assistant"),
                selected = assistant,
                modifier = Modifier.weight(1f),
                icon = {
                    Icon(
                        Icons.Filled.Star, contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                vm.setAppMode(AppMode.ASSISTANT)
            }
            ModeCell(
                label = Strings.t(lang, "mode_coding"),
                selected = !assistant,
                modifier = Modifier.weight(1f),
                icon = { GlyphIcon(Glyph.CODE, size = 16.dp) },
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                vm.setAppMode(AppMode.CODING)
            }
        }
    }
}

@Composable
private fun ModeCell(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.surface
        else androidx.compose.ui.graphics.Color.Transparent,
        contentColor = if (selected) MaterialTheme.colorScheme.onSurface
        else MaterialTheme.colorScheme.onSurfaceVariant,
        shape = RoundedCornerShape(999.dp),
        modifier = modifier.heightIn(min = 44.dp)
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icon()
            Spacer(Modifier.width(7.dp))
            Text(
                label, fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

/**
 * Connect AI: provider cards (Connected / Not connected / Error), paste-a-key
 * with backend validation, OpenRouter OAuth in the browser, local Ollama,
 * usage + Zen API keys. Skippable — free models work without any of this.
 */
@Composable
fun ConnectAiScreen(state: UiState, vm: AppViewModel) {
    val lang = state.settings.language
    val context = LocalContext.current
    var keyName by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { vm.loadZen() }
    // Returning from the OpenRouter OAuth browser tab: refresh provider state.
    val activity = context as? androidx.activity.ComponentActivity
    DisposableEffect(activity) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) vm.loadZen()
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlyphIcon(
                        Glyph.PLUG, size = 22.dp,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        Strings.t(lang, "connect_ai"),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    Strings.t(lang, "connect_ai_hint"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 20.sp,
                )
            }
            if (state.zenBusy) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            }
        }

        // Consumer subscriptions != API access.
        Surface(
            color = LocalStatusColors.current.warn.copy(alpha = 0.13f), shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth()
                .border(1.dp, LocalStatusColors.current.warn.copy(alpha = 0.45f), MaterialTheme.shapes.small),
        ) {
            Row(modifier = Modifier.padding(12.dp)) {
                Icon(
                    Icons.Filled.Warning, contentDescription = null,
                    tint = LocalStatusColors.current.warn, modifier = Modifier.size(17.dp),
                )
                Spacer(Modifier.width(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        Strings.t(lang, "subscription_title"),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        Strings.t(lang, "subscription_note"),
                        style = MaterialTheme.typography.bodySmall, lineHeight = 20.sp,
                    )
                }
            }
        }

        // ---- 1 · Quick connect (OAuth / official key pages) ----
        SectionTitle(Strings.t(lang, "connect_section_oauth"))
        Text(
            Strings.t(lang, "oauth_hint"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 19.sp,
        )
        Button(
            onClick = {
                vm.openRouterStartUrl { url ->
                    if (url != null) {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(url)),
                            )
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            GlyphIcon(Glyph.PLUG, size = 17.dp)
            Spacer(Modifier.width(8.dp))
            Text(Strings.t(lang, "oauth_openrouter"), fontWeight = FontWeight.Bold)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://aistudio.google.com/apikey"),
                            ),
                        )
                    }
                },
                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
            ) {
                Text(Strings.t(lang, "oauth_google"), fontSize = 12.5.sp, maxLines = 1)
            }
            OutlinedButton(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://github.com/settings/tokens"),
                            ),
                        )
                    }
                },
                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
            ) {
                Text(Strings.t(lang, "oauth_github"), fontSize = 12.5.sp, maxLines = 1)
            }
        }
        Text(
            Strings.t(lang, "oauth_google_hint"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 19.sp,
        )
        Text(
            Strings.t(lang, "oauth_github_hint"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 19.sp,
        )

        // ---- 2 · API key providers ----
        SectionTitle(Strings.t(lang, "connect_section_keys"))
        state.zenProviders.filter { !it.local }.forEach { provider ->
            ProviderCard(
                provider = provider,
                lang = lang,
                validating = state.zenValidatingProvider == provider.id,
                onConnectKey = { key -> vm.connectZenProvider(provider.id, key) },
                onConnectOllama = { url -> vm.connectOllama(url) },
                onDisconnect = { vm.disconnectZenProvider(provider) },
                onOpenRouter = {
                    vm.openRouterStartUrl { url ->
                        if (url != null) {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                )
                            }
                        }
                    }
                },
            )
        }

        // ---- 3 · Local models ----
        if (state.zenProviders.any { it.local }) {
            SectionTitle(Strings.t(lang, "connect_section_local"))
            state.zenProviders.filter { it.local }.forEach { provider ->
                ProviderCard(
                    provider = provider,
                    lang = lang,
                    validating = state.zenValidatingProvider == provider.id,
                    onConnectKey = { key -> vm.connectZenProvider(provider.id, key) },
                    onConnectOllama = { url -> vm.connectOllama(url) },
                    onDisconnect = { vm.disconnectZenProvider(provider) },
                    onOpenRouter = {
                        vm.openRouterStartUrl { url ->
                            if (url != null) {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(url)),
                                    )
                                }
                            }
                        }
                    },
                )
            }
        }

        // ---- 4 · Usage & Zen keys ----
        SectionTitle(Strings.t(lang, "connect_section_account"))
        state.zenUsage?.let { usage ->
            SectionTitle(Strings.t(lang, "usage"))
            Text(
                usage, style = statStyle(12.5f),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SectionTitle(Strings.t(lang, "zen_api_keys"))
        Text(
            Strings.t(lang, "zen_api_keys_hint"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        state.zenApiKeys.forEach { key ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(key.name, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    key.masked?.let {
                        Text(it, fontFamily = JetBrainsMono, fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                TextButton(onClick = { vm.deleteZenApiKey(key.id) }) {
                    Text(Strings.t(lang, "delete"), color = MaterialTheme.colorScheme.error)
                }
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = keyName, onValueChange = { keyName = it },
                label = { Text(Strings.t(lang, "key_name")) },
                modifier = Modifier.weight(1f), singleLine = true,
            )
            Button(onClick = { vm.createZenApiKey(keyName); keyName = "" }) {
                Text(Strings.t(lang, "create_key"), fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(6.dp))
        Button(
            onClick = { vm.finishConnectAi() },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            Text(
                if (state.settings.connectAiSeen) Strings.t(lang, "start_chatting")
                else "${Strings.t(lang, "skip_for_now")} · ${Strings.t(lang, "start_chatting")}",
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(16.dp))
    }

    state.newZenApiKeySecret?.let { secret ->
        AlertDialog(
            onDismissRequest = { vm.clearNewZenApiKeySecret() },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlyphIcon(Glyph.KEY, size = 20.dp, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(Strings.t(lang, "zen_api_keys"))
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(Strings.t(lang, "copy_key_now"))
                    Surface(color = CodeBg, shape = MaterialTheme.shapes.small) {
                        Text(
                            secret, color = AccentLime, fontFamily = JetBrainsMono,
                            fontSize = 12.sp, modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = { copyToClipboard(context, "zen api key", secret) }) {
                        Text(Strings.t(lang, "copy"))
                    }
                    Button(onClick = { vm.clearNewZenApiKeySecret() }) {
                        Text(Strings.t(lang, "close"))
                    }
                }
            },
        )
    }
}

@Composable
private fun ProviderCard(
    provider: ZenProvider,
    lang: String,
    validating: Boolean,
    onConnectKey: (String) -> Unit,
    onConnectOllama: (String) -> Unit,
    onDisconnect: () -> Unit,
    onOpenRouter: () -> Unit,
) {
    var expanded by remember(provider.id) { mutableStateOf(false) }
    var key by remember(provider.id) { mutableStateOf("") }
    var ollamaUrl by remember(provider.id) { mutableStateOf("http://localhost:11434") }
    val (statusText, statusColor) = when (provider.status) {
        ProviderStatus.CONNECTED -> Strings.t(lang, "connected_status") to LocalStatusColors.current.ok
        ProviderStatus.ERROR -> Strings.t(lang, "error_status") to LocalStatusColors.current.err
        ProviderStatus.NOT_CONNECTED -> Strings.t(lang, "not_connected") to
            MaterialTheme.colorScheme.onSurfaceVariant
    }
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
    ) {
        Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            // Status rail: the card's instrument readout at a glance.
            Box(
                Modifier.width(3.dp).fillMaxHeight()
                    .background(statusColor)
            )
            Column(
                modifier = Modifier.weight(1f).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .heightIn(min = 48.dp)
                    .semantics {
                        contentDescription = "${provider.name}, $statusText"
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Provider monogram plate.
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.extraSmall,
                    modifier = Modifier.size(36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            provider.name.take(1).uppercase(),
                            style = statStyle(15f, FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(provider.name, fontWeight = FontWeight.Bold, maxLines = 1)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        HealthDot(statusColor, description = statusText)
                        Text(
                            statusText, color = statusColor, fontSize = 12.sp,
                            fontWeight = FontWeight.Bold, maxLines = 1,
                        )
                        if (provider.local) StatusChip(
                            Strings.t(lang, "local_badge"),
                            color = LocalStatusColors.current.info,
                        )
                    }
                }
                Icon(
                    if (expanded) Icons.Filled.KeyboardArrowUp
                    else Icons.Filled.KeyboardArrowDown,
                    contentDescription = Strings.t(
                        lang, if (expanded) "collapse" else "expand",
                    ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            provider.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                Text(
                    detail, style = MaterialTheme.typography.bodySmall,
                    color = if (provider.status == ProviderStatus.ERROR) LocalStatusColors.current.err
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (expanded) {
                if (provider.local) {
                    Text(
                        Strings.t(lang, "ollama_hint"),
                        style = MaterialTheme.typography.bodySmall, lineHeight = 20.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = ollamaUrl, onValueChange = { ollamaUrl = it },
                        label = { Text(Strings.t(lang, "ollama_url")) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                    )
                    Button(
                        onClick = { onConnectOllama(ollamaUrl) },
                        enabled = ollamaUrl.isNotBlank() && !validating,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            if (validating) Strings.t(lang, "validating")
                            else Strings.t(lang, "connect")
                        )
                    }
                } else {
                    if (provider.supportsOAuth) {
                        Button(onClick = onOpenRouter, modifier = Modifier.fillMaxWidth()) {
                            Text(Strings.t(lang, "connect_openrouter"))
                        }
                        Text(
                            Strings.t(lang, "openrouter_hint"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 19.sp,
                        )
                    }
                    if (provider.supportsApiKey) {
                        OutlinedTextField(
                            value = key, onValueChange = { key = it },
                            label = { Text(Strings.t(lang, "paste_api_key")) },
                            placeholder = { Text("sk-…") },
                            modifier = Modifier.fillMaxWidth(), singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                        )
                        Button(
                            onClick = { onConnectKey(key); key = "" },
                            enabled = key.isNotBlank() && !validating,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (validating) {
                                CircularProgressIndicator(
                                    Modifier.size(16.dp), strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(
                                if (validating) Strings.t(lang, "validating")
                                else Strings.t(lang, "connect")
                            )
                        }
                    }
                }
                if (provider.status == ProviderStatus.CONNECTED) {
                    OutlinedButton(
                        onClick = onDisconnect,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(
                            Strings.t(lang, "disconnect_provider"),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
            }
        }
    }
}

/** Grouped model picker: Connected / Free / Local with capability badges. */
@Composable
fun ModelPickerDialog(state: UiState, vm: AppViewModel, onDismiss: () -> Unit) {
    val lang = state.settings.language
    var query by remember { mutableStateOf("") }
    val groups = remember(state.zenModels, query) {
        Zen.groupModels(Zen.withBuiltinModels(state.zenModels))
            .map { (group, models) ->
                group to models.filter { model ->
                    query.isBlank() ||
                        model.name.contains(query, ignoreCase = true) ||
                        model.id.contains(query, ignoreCase = true) ||
                        model.providerName.contains(query, ignoreCase = true)
                }
            }
            .filter { it.second.isNotEmpty() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlyphIcon(Glyph.ROBOT, size = 20.dp, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(Strings.t(lang, "choose_model"))
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    placeholder = { Text(Strings.t(lang, "search_models")) },
                    leadingIcon = {
                        Icon(
                            Icons.Filled.Search, contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
            if (groups.isEmpty()) {
                Text(Strings.t(lang, "no_models"))
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 460.dp)) {
                    groups.forEach { (group, models) ->
                        item(key = "group-$group") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                            ) {
                                when (group) {
                                    ModelGroup.CONNECTED -> GlyphIcon(
                                        Glyph.PLUG, size = 16.dp,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    ModelGroup.FREE -> GlyphIcon(
                                        Glyph.BOLT, size = 16.dp,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    ModelGroup.LOCAL -> GlyphIcon(
                                        Glyph.HOME, size = 16.dp,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    when (group) {
                                        ModelGroup.CONNECTED ->
                                            Strings.t(lang, "model_group_connected")
                                        ModelGroup.FREE ->
                                            Strings.t(lang, "model_group_free")
                                        ModelGroup.LOCAL ->
                                            Strings.t(lang, "model_group_local")
                                    },
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    "${models.size}",
                                    style = statStyle(11f),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        items(models, key = { it.id }) { model ->
                            ModelRow(
                                model = model,
                                lang = lang,
                                selected = model.id == state.zenModel?.id,
                            ) {
                                vm.selectZenModel(model.id)
                                onDismiss()
                            }
                        }
                    }
                }
            }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(Strings.t(lang, "close")) }
        },
    )
}

@Composable
private fun ModelRow(model: ZenModel, lang: String, selected: Boolean, onPick: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    Surface(
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else androidx.compose.ui.graphics.Color.Transparent,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .clickable(role = Role.RadioButton) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onPick()
                }
                .heightIn(min = 48.dp)
                .padding(vertical = 8.dp, horizontal = 8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                HealthDot(
                    color = when (model.healthy) {
                        true -> LocalStatusColors.current.ok
                        false -> LocalStatusColors.current.err
                        null -> MaterialTheme.colorScheme.outline
                    },
                    description = Strings.t(
                        lang,
                        when (model.healthy) {
                            true -> "model_healthy"
                            false -> "model_unhealthy"
                            null -> "model_health_unknown"
                        },
                    ),
                )
                Text(
                    model.name,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 13.5.sp, modifier = Modifier.weight(1f), maxLines = 1,
                )
                when (model.group) {
                    ModelGroup.FREE -> StatusChip(
                        Strings.t(lang, "free_badge"),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    ModelGroup.LOCAL -> StatusChip(
                        Strings.t(lang, "local_badge"),
                        color = LocalStatusColors.current.info,
                    )
                    ModelGroup.CONNECTED -> StatusChip(
                        Strings.t(lang, "connected_badge"),
                        color = LocalStatusColors.current.warn,
                    )
                }
                if (selected) {
                    Icon(
                        Icons.Filled.Check, contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
            Text(
                "${model.providerName} · ${model.id}",
                style = statStyle(11f),
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                modifier = Modifier.padding(start = 15.dp, top = 2.dp),
            )
            val badges = model.badges()
            if (badges.isNotEmpty() || model.contextLength > 0) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(start = 15.dp, top = 5.dp),
                ) {
                    badges.take(4).forEach { StatusChip(it) }
                    if (model.contextLength > 0) {
                        StatusChip("${model.contextLength / 1000}k ctx")
                    }
                }
            }
        }
    }
}

/**
 * Assistant (Zen gateway) chat: streaming answers, grouped model picker,
 * multimodal attach (photo/video/audio/PDF/doc/zip + in-app voice record),
 * TTS for answers.
 */
@Composable
fun AssistantScreen(state: UiState, vm: AppViewModel) {
    val lang = state.settings.language
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var input by remember { mutableStateOf("") }
    var showModels by remember { mutableStateOf(false) }
    var showSlashHelp by remember { mutableStateOf(false) }
    var showTodosDialog by remember { mutableStateOf(false) }
    var showGenerate by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<String?>(null) }
    var recording by remember { mutableStateOf(false) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val text = pendingExport
        if (uri != null && text != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use {
                    it.write(text.toByteArray())
                }
            }
        }
        pendingExport = null
    }
    fun runSlash(command: SlashCommand) {
        input = ""
        when (command.action) {
            SlashAction.HELP -> showSlashHelp = true
            SlashAction.MODEL -> showModels = true
            SlashAction.AGENT -> vm.openTools("agents")
            SlashAction.TERMINAL -> vm.go(Screen.TERMINAL)
            SlashAction.GIT -> {
                vm.setAppMode(AppMode.CODING)
                vm.go(Screen.GIT)
            }
            SlashAction.FILES -> {
                vm.setAppMode(AppMode.CODING)
                vm.go(Screen.FILES)
            }
            SlashAction.SHARE -> {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, vm.exportAssistantChat())
                }
                context.startActivity(
                    Intent.createChooser(intent, Strings.t(lang, "share")),
                )
            }
            SlashAction.EXPORT -> {
                pendingExport = vm.exportAssistantChat()
                exportLauncher.launch("easydev-zen-chat.md")
            }
            SlashAction.FORK -> vm.forkAssistantChat()
            SlashAction.UNDO -> vm.undoAssistantChat()
            SlashAction.MCP -> vm.openTools("mcp")
            SlashAction.SKILLS -> vm.openTools("skills")
            SlashAction.TODOS -> showTodosDialog = true
            SlashAction.TOOLS -> vm.openTools("tools")
            SlashAction.MEDIA -> showGenerate = true
            SlashAction.NEW -> vm.newAssistantChat()
        }
    }
    val recorder = remember { VoiceRecorder(context) }
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> uris.forEach { vm.addAttachment(it) } }

    fun toggleRecording() {
        if (recording) {
            recording = false
            recorder.stop()?.let { vm.addRecordedAudio(it) }
        } else if (recorder.start()) {
            recording = true
        }
    }
    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) toggleRecording() }

    val listState = rememberLazyListState()
    AutoScrollToBottom(
        listState, state.zenMessages.size,
        state.zenMessages.lastOrNull()?.content?.length ?: 0,
    )
    LaunchedEffect(Unit) { if (state.zenModels.isEmpty()) vm.loadZen() }

    Column(modifier = Modifier.fillMaxSize()) {
        // Header: just the model pill and quiet actions. Connect AI and
        // Terminal open as panels from the unified chat tools sheet.
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.clickable(role = Role.Button) { showModels = true }
                    .heightIn(min = 44.dp)
                    .semantics {
                        contentDescription = Strings.t(lang, "choose_model")
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Text(
                        state.zenModel?.name ?: "Auto",
                        fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                    )
                    state.zenModel?.let { model ->
                        HealthDot(
                            color = when (model.healthy) {
                                true -> LocalStatusColors.current.ok
                                false -> LocalStatusColors.current.err
                                null -> MaterialTheme.colorScheme.outline
                            },
                            description = Strings.t(
                                lang,
                                when (model.healthy) {
                                    true -> "model_healthy"
                                    false -> "model_unhealthy"
                                    null -> "model_health_unknown"
                                },
                            ),
                        )
                    }
                    Icon(
                        Icons.Filled.KeyboardArrowDown, contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            IconButton(
                onClick = { showGenerate = true },
                modifier = Modifier.size(44.dp),
            ) {
                GlyphIcon(
                    Glyph.SPARKLE, size = 19.dp,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    description = Strings.t(lang, "open_media"),
                )
            }
            IconButton(
                onClick = { vm.openTools("skills") },
                modifier = Modifier.size(44.dp),
            ) {
                GlyphIcon(
                    Glyph.PUZZLE, size = 19.dp,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    description = Strings.t(lang, "tab_skills"),
                )
            }
            IconButton(
                onClick = { vm.openTools("mcp") },
                modifier = Modifier.size(44.dp),
            ) {
                GlyphIcon(
                    Glyph.SERVER, size = 19.dp,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    description = Strings.t(lang, "tab_mcp"),
                )
            }
            IconButton(
                onClick = {
                    val enabled = !state.settings.ttsEnabled
                    vm.updateSettings { it.copy(ttsEnabled = enabled) }
                    if (!enabled) vm.stopSpeaking()
                },
                modifier = Modifier.size(44.dp),
            ) {
                GlyphIcon(
                    if (state.settings.ttsEnabled) Glyph.VOLUME else Glyph.SPEAKER_OFF,
                    size = 19.dp,
                    tint = if (state.settings.ttsEnabled) {
                        MaterialTheme.colorScheme.primary
                    } else MaterialTheme.colorScheme.onSurfaceVariant,
                    description = Strings.t(lang, "tts"),
                )
            }
            TextButton(
                onClick = { vm.newAssistantChat() },
                modifier = Modifier.heightIn(min = 44.dp),
            ) {
                Text(Strings.t(lang, "new_chat"), fontSize = 13.sp)
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.zenMessages.isEmpty() -> Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 28.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        Strings.t(lang, "assistant_greeting"),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        Strings.t(lang, "assistant_hint"),
                        style = MaterialTheme.typography.bodyMedium, lineHeight = 24.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(20.dp))
                    listOf("suggestion_1", "suggestion_2", "suggestion_3").forEach { key ->
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.padding(vertical = 4.dp)
                                .border(
                                    1.dp, MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(999.dp),
                                )
                                .clickable(role = Role.Button) {
                                    vm.sendAssistant(Strings.t(lang, key))
                                }
                                .heightIn(min = 44.dp),
                        ) {
                            Text(
                                Strings.t(lang, key),
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                            )
                        }
                    }
                    if (state.zenModels.isEmpty() && !state.zenBusy) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            Strings.t(lang, "no_models"),
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalStatusColors.current.warn,
                        )
                        TextButton(
                            onClick = { vm.loadZen() },
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) {
                            Icon(
                                Icons.Filled.Refresh, contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(Strings.t(lang, "retry"))
                        }
                    }
                }
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    items(state.zenMessages, key = { it.id }, contentType = { it.role }) { message ->
                        Column {
                            MessageBubble(message, lang, fallbackRouteModel = state.zenModel?.name)
                            if (message.role.name == "ASSISTANT" &&
                                message.content.isNotBlank() && !message.streaming
                            ) {
                                Row {
                                    IconButton(
                                        onClick = { vm.speak(message.content) },
                                        modifier = Modifier.size(40.dp),
                                    ) {
                                        GlyphIcon(
                                            Glyph.VOLUME, size = 16.dp,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            description = Strings.t(lang, "speak"),
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            copyToClipboard(context, "answer", message.content)
                                        },
                                        modifier = Modifier.size(40.dp),
                                    ) {
                                        GlyphIcon(
                                            Glyph.COPY, size = 16.dp,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            description = Strings.t(lang, "copy"),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        PendingAttachmentRow(
            attachments = state.pendingAttachments,
            uploading = state.uploadingAttachment,
            lang = lang,
            onRemove = { vm.removeAttachment(it) },
            onRetry = { vm.retryAttachment(it) },
        )
        if (recording) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            ) {
                HealthDot(LocalStatusColors.current.err, description = Strings.t(lang, "recording"), size = 9)
                Spacer(Modifier.width(7.dp))
                Text(
                    Strings.t(lang, "recording"),
                    color = LocalStatusColors.current.err, fontSize = 12.5.sp,
                )
            }
        }

        SlashCommands.paletteQuery(input)?.let { query ->
            SlashPalette(query = query, lang = lang) { command -> runSlash(command) }
        }

        // Composer: one soft rounded bar — attach, mic, text, round send.
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(26.dp),
            modifier = Modifier.fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .border(
                    1.dp, MaterialTheme.colorScheme.outlineVariant,
                    RoundedCornerShape(26.dp),
                ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                IconButton(
                    onClick = { filePicker.launch(Zen.PICKER_MIME_TYPES) },
                    modifier = Modifier.size(44.dp),
                ) {
                    GlyphIcon(
                        Glyph.ATTACH, size = 20.dp,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        description = Strings.t(lang, "attach_file"),
                    )
                }
                IconButton(
                    onClick = { micPermission.launch(Manifest.permission.RECORD_AUDIO) },
                    modifier = Modifier.size(44.dp),
                ) {
                    GlyphIcon(
                        if (recording) Glyph.STOP else Glyph.MIC, size = 20.dp,
                        tint = if (recording) LocalStatusColors.current.err
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        description = Strings.t(
                            lang, if (recording) "stop_recording" else "record_voice",
                        ),
                    )
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text(Strings.t(lang, "ask_assistant")) },
                    modifier = Modifier.weight(1f).heightIn(max = 140.dp),
                    maxLines = 6,
                    shape = RoundedCornerShape(22.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                        focusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                    ),
                )
                if (state.zenSending) {
                    Button(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            vm.abortAssistant()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                        modifier = Modifier.size(44.dp),
                    ) {
                        GlyphIcon(
                            Glyph.STOP, size = 15.dp,
                            description = Strings.t(lang, "stop"),
                        )
                    }
                } else {
                    Button(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val slash = if (state.pendingAttachments.isEmpty()) {
                                SlashCommands.parseSubmitted(input)
                            } else null
                            if (slash != null) {
                                runSlash(slash.first)
                            } else {
                                vm.sendAssistant(input)
                                input = ""
                            }
                        },
                        enabled = input.isNotBlank() || state.pendingAttachments.isNotEmpty(),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(
                            Icons.Filled.Send,
                            contentDescription = Strings.t(lang, "send"),
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }
        }
    }

    if (showModels) {
        ModelPickerDialog(state, vm) { showModels = false }
    }
    if (showGenerate) {
        GenerateImageDialog(
            lang = lang, busy = state.mediaBusy,
            onDismiss = { showGenerate = false },
            onGenerate = { prompt ->
                showGenerate = false
                vm.generateImage(prompt)
            },
        )
    }
    if (showSlashHelp) {
        SlashHelpDialog(
            lang = lang,
            onDismiss = { showSlashHelp = false },
            onPick = { command ->
                showSlashHelp = false
                runSlash(command)
            },
        )
    }
    if (showTodosDialog) {
        AlertDialog(
            onDismissRequest = { showTodosDialog = false },
            title = { Text(Strings.t(lang, "todos")) },
            text = {
                if (state.todos.isEmpty()) {
                    Text(Strings.t(lang, "todos_empty"))
                } else {
                    Column {
                        state.todos.forEach { todo ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(vertical = 4.dp),
                            ) {
                                if (todo.status == "completed") {
                                    Icon(
                                        Icons.Filled.Check, contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = LocalStatusColors.current.ok,
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier.size(14.dp).border(
                                            1.5.dp,
                                            MaterialTheme.colorScheme.outline,
                                            RoundedCornerShape(50),
                                        ),
                                    )
                                }
                                Text(
                                    todo.content,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (todo.status == "completed") {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTodosDialog = false }) {
                    Text(Strings.t(lang, "close"))
                }
            },
        )
    }
}
