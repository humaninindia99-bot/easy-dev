package com.easydev.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.easydev.app.domain.AppMode
import com.easydev.app.domain.ModelGroup
import com.easydev.app.domain.ProviderStatus
import com.easydev.app.domain.Zen
import com.easydev.app.domain.ZenModel
import com.easydev.app.domain.ZenProvider

/** Assistant | Coding agent segmented switch, shown under the app bar area. */
@Composable
fun ModeSwitch(state: UiState, vm: AppViewModel) {
    val lang = state.settings.language
    val haptics = LocalHapticFeedback.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val assistant = state.appMode == AppMode.ASSISTANT
            Button(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    vm.setAppMode(AppMode.ASSISTANT)
                },
                enabled = !assistant,
                modifier = Modifier.weight(1f),
            ) { Text(Strings.t(lang, "mode_assistant"), fontSize = 13.sp) }
            Button(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    vm.setAppMode(AppMode.CODING)
                },
                enabled = assistant,
                modifier = Modifier.weight(1f),
            ) { Text(Strings.t(lang, "mode_coding"), fontSize = 13.sp) }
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
                Text(
                    "🔌 ${Strings.t(lang, "connect_ai")}",
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                )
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
            color = Amber.copy(alpha = 0.14f), shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                "⚠ ${Strings.t(lang, "subscription_note")}",
                style = MaterialTheme.typography.bodySmall, lineHeight = 20.sp,
                modifier = Modifier.padding(12.dp),
            )
        }

        state.zenProviders.forEach { provider ->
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

        state.zenUsage?.let { usage ->
            SectionTitle(Strings.t(lang, "usage"))
            Text(
                usage, fontFamily = FontFamily.Monospace, fontSize = 12.5.sp,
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
                        Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp,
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
            shape = RoundedCornerShape(14.dp),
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
            title = { Text("🔑 ${Strings.t(lang, "zen_api_keys")}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(Strings.t(lang, "copy_key_now"))
                    Surface(color = CodeBg, shape = RoundedCornerShape(10.dp)) {
                        Text(
                            secret, color = AccentGreen, fontFamily = FontFamily.Monospace,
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
        ProviderStatus.CONNECTED -> Strings.t(lang, "connected_status") to AccentGreen
        ProviderStatus.ERROR -> Strings.t(lang, "error_status") to RedAccent
        ProviderStatus.NOT_CONNECTED -> Strings.t(lang, "not_connected") to
            MaterialTheme.colorScheme.onSurfaceVariant
    }
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(9.dp).background(statusColor, RoundedCornerShape(50))
                )
                Spacer(Modifier.width(8.dp))
                Text(provider.name, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f))
                Text(statusText, color = statusColor, fontSize = 12.sp,
                    fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(6.dp))
                Text(if (expanded) "▾" else "▸")
            }
            provider.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                Text(
                    detail, style = MaterialTheme.typography.bodySmall,
                    color = if (provider.status == ProviderStatus.ERROR) RedAccent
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
                    OutlinedButton(onClick = onDisconnect, modifier = Modifier.fillMaxWidth()) {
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

/** Grouped model picker: Connected / Free / Local with capability badges. */
@Composable
fun ModelPickerDialog(state: UiState, vm: AppViewModel, onDismiss: () -> Unit) {
    val lang = state.settings.language
    val groups = remember(state.zenModels) { Zen.groupModels(state.zenModels) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🤖 ${Strings.t(lang, "choose_model")}") },
        text = {
            if (groups.isEmpty()) {
                Text(Strings.t(lang, "no_models"))
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 520.dp)) {
                    groups.forEach { (group, models) ->
                        item(key = "group-$group") {
                            Text(
                                when (group) {
                                    ModelGroup.CONNECTED ->
                                        "🔌 ${Strings.t(lang, "model_group_connected")}"
                                    ModelGroup.FREE ->
                                        "🎁 ${Strings.t(lang, "model_group_free")}"
                                    ModelGroup.LOCAL ->
                                        "🏠 ${Strings.t(lang, "model_group_local")}"
                                },
                                fontWeight = FontWeight.Bold, color = AccentGreen,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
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
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(Strings.t(lang, "close")) }
        },
    )
}

@Composable
private fun ModelRow(model: ZenModel, lang: String, selected: Boolean, onPick: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().clickable { onPick() }
            .padding(vertical = 7.dp, horizontal = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                (if (selected) "✓ " else "") + model.name,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                fontSize = 13.5.sp, modifier = Modifier.weight(1f), maxLines = 1,
            )
            if (model.free) {
                Surface(color = AccentGreen.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(8.dp)) {
                    Text(
                        Strings.t(lang, "free_badge"), color = AccentGreen,
                        fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
        Text(
            "${model.providerName} · ${model.id}",
            fontSize = 11.sp, fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
        )
        val badges = model.badges()
        if (badges.isNotEmpty()) {
            Text(badges.joinToString("  "), fontSize = 11.sp, color = BlueAccent)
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
    var recording by remember { mutableStateOf(false) }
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
    LaunchedEffect(state.zenMessages.size, state.zenMessages.lastOrNull()?.content?.length) {
        if (state.zenMessages.isNotEmpty()) {
            listState.animateScrollToItem(state.zenMessages.lastIndex)
        }
    }
    LaunchedEffect(Unit) { if (state.zenModels.isEmpty()) vm.loadZen() }

    Column(modifier = Modifier.fillMaxSize()) {
        // Header: model picker + new chat + connect AI
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "✨ ${Strings.t(lang, "assistant_title")}",
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleSmall,
                )
                state.zenUsage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
            OutlinedButton(onClick = { showModels = true }) {
                Text(
                    "🤖 " + (state.zenModel?.name ?: Strings.t(lang, "choose_model")),
                    fontSize = 12.sp, maxLines = 1,
                )
            }
            OutlinedButton(onClick = { vm.newAssistantChat() }) {
                Text(Strings.t(lang, "new_chat"), fontSize = 12.sp)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { vm.showConnectAi() }) {
                Text("🔌 ${Strings.t(lang, "connect_ai")}", fontSize = 12.sp)
            }
            Spacer(Modifier.weight(1f))
            Text("🔊 ${Strings.t(lang, "tts")}", fontSize = 12.sp)
            Switch(
                checked = state.settings.ttsEnabled,
                onCheckedChange = { enabled ->
                    vm.updateSettings { it.copy(ttsEnabled = enabled) }
                    if (!enabled) vm.stopSpeaking()
                },
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.zenMessages.isEmpty() -> Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("✨", fontSize = 44.sp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        Strings.t(lang, "assistant_hint"),
                        style = MaterialTheme.typography.bodyMedium, lineHeight = 24.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.zenModels.isEmpty() && !state.zenBusy) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            Strings.t(lang, "no_models"),
                            style = MaterialTheme.typography.bodySmall, color = Amber,
                        )
                        TextButton(onClick = { vm.loadZen() }) {
                            Text("↻ ${Strings.t(lang, "retry")}")
                        }
                    }
                }
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.zenMessages, key = { it.id }, contentType = { it.role }) { message ->
                        Column {
                            MessageBubble(message, lang)
                            if (message.role.name == "ASSISTANT" &&
                                message.content.isNotBlank() && !message.streaming
                            ) {
                                Row {
                                    TextButton(onClick = { vm.speak(message.content) }) {
                                        Text("🔊 ${Strings.t(lang, "speak")}", fontSize = 11.sp)
                                    }
                                    TextButton(onClick = { vm.stopSpeaking() }) {
                                        Text("■ ${Strings.t(lang, "stop_speaking")}",
                                            fontSize = 11.sp)
                                    }
                                    TextButton(onClick = {
                                        copyToClipboard(context, "answer", message.content)
                                    }) {
                                        Text(Strings.t(lang, "copy"), fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Pending attachments
        if (state.pendingAttachments.isNotEmpty() || state.uploadingAttachment) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                state.pendingAttachments.forEach { att ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    ) {
                        Text(
                            "${Zen.kindIcon(att.kind)} ${att.name}" +
                                when {
                                    att.error != null -> " ⚠"
                                    att.uploaded != null ->
                                        " ✓ ${Strings.t(lang, "attachment_ready")}"
                                    else -> " …"
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (att.error != null) RedAccent
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f), maxLines = 1,
                        )
                        TextButton(onClick = { vm.removeAttachment(att.id) }) {
                            Text(Strings.t(lang, "remove"), fontSize = 11.sp)
                        }
                    }
                }
                if (state.uploadingAttachment) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(Strings.t(lang, "uploading"),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        if (recording) {
            Text(
                "🔴 ${Strings.t(lang, "recording")}",
                color = RedAccent, fontSize = 12.5.sp,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            )
        }

        // Composer
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedButton(
                onClick = { filePicker.launch(Zen.PICKER_MIME_TYPES) },
                modifier = Modifier.height(52.dp),
            ) { Text("📎") }
            OutlinedButton(
                onClick = { micPermission.launch(Manifest.permission.RECORD_AUDIO) },
                colors = if (recording) {
                    ButtonDefaults.outlinedButtonColors(containerColor = RedAccent.copy(alpha = 0.2f))
                } else ButtonDefaults.outlinedButtonColors(),
                modifier = Modifier.height(52.dp),
            ) { Text(if (recording) "⏹" else "🎤") }
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text(Strings.t(lang, "ask_assistant")) },
                modifier = Modifier.weight(1f).heightIn(max = 140.dp),
                maxLines = 6,
                shape = RoundedCornerShape(12.dp),
            )
            if (state.zenSending) {
                Button(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        vm.abortAssistant()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RedAccent),
                    modifier = Modifier.height(52.dp),
                ) { Text("■ ${Strings.t(lang, "stop")}") }
            } else {
                Button(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        vm.sendAssistant(input)
                        input = ""
                    },
                    enabled = input.isNotBlank() || state.pendingAttachments.isNotEmpty(),
                    modifier = Modifier.height(52.dp),
                ) { Text(Strings.t(lang, "send")) }
            }
        }
    }

    if (showModels) {
        ModelPickerDialog(state, vm) { showModels = false }
    }
}
