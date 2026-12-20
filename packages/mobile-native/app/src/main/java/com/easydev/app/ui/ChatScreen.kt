package com.easydev.app.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.easydev.app.data.TodoItem
import kotlinx.coroutines.delay

@Composable
fun ChatScreen(state: UiState, vm: AppViewModel) {
    val lang = state.settings.language
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var input by remember { mutableStateOf("") }
    var imageUri by remember { mutableStateOf<Uri?>(null) }
    var mentionSuggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var showTodos by remember { mutableStateOf(true) }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> if (uri != null) imageUri = uri }

    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                input = if (input.isBlank()) spoken else "$input $spoken"
            }
        }
    }
    fun startVoice() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (lang == "fa") "fa-IR" else "en-US")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, if (lang == "fa") "fa-IR" else "en-US")
            putExtra(RecognizerIntent.EXTRA_PROMPT, Strings.t(lang, "voice"))
        }
        try {
            voiceLauncher.launch(intent)
        } catch (e: Exception) {
            vm.go(state.screen) // no-op keep state; error shown via notice below
        }
    }
    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) startVoice() }

    // @mention suggestions: last "@word" at the end of the input.
    val mentionQuery = remember(input) {
        val idx = input.lastIndexOf('@')
        if (idx < 0) null
        else {
            val tail = input.substring(idx + 1)
            if (tail.contains(' ') || tail.contains('\n')) null else tail
        }
    }
    LaunchedEffect(mentionQuery) {
        if (mentionQuery == null) {
            mentionSuggestions = emptyList()
        } else {
            delay(250)
            mentionSuggestions = vm.searchFiles(mentionQuery).take(8)
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(state.messages.size, state.messages.lastOrNull()?.content?.length) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Session header: title, cost, diff
        val session = state.currentSession
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(9.dp).background(
                    if (state.connected) AccentGreen else RedAccent, RoundedCornerShape(50)
                )
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    session?.let { state.titleOf(it) } ?: "Easy Dev",
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                )
                if (session != null) {
                    Text(
                        "${session.agent}${session.model?.let { " · $it" } ?: ""} · " +
                            "${Strings.t(lang, "cost")} $${"%.4f".format(session.cost)} · " +
                            "${session.inputTokens + session.outputTokens} ${Strings.t(lang, "tokens")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            OutlinedButton(onClick = { vm.loadDiff() }, enabled = session != null) {
                Text("± ${Strings.t(lang, "diff")}", fontSize = 12.sp)
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        // Todo panel
        if (state.todos.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { showTodos = !showTodos },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val done = state.todos.count { it.status == "completed" }
                        Text(
                            "☑ ${Strings.t(lang, "todos")}  $done/${state.todos.size}",
                            fontWeight = FontWeight.Bold, fontSize = 13.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Text(if (showTodos) "▾" else "▸")
                    }
                    if (showTodos) {
                        state.todos.forEach { todo -> TodoRow(todo) }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }

        // Messages
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.busy && state.messages.isEmpty() -> LoadingState(Strings.t(lang, "loading"))
                state.messages.isEmpty() && (state.offline || state.error != null) ->
                    ErrorState(
                        state.error ?: Strings.t(lang, "offline_cached"),
                        retryLabel = Strings.t(lang, "retry"),
                        onRetry = { vm.retryError() },
                    )
                state.messages.isEmpty() -> EmptyState(
                    Strings.t(lang, "no_messages"),
                    actionLabel = Strings.t(lang, "new_session"),
                    onAction = { vm.newSession() },
                )
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(
                        state.messages,
                        key = { it.id },
                        contentType = { it.role },
                    ) { message ->
                        MessageBubble(message, lang)
                    }
                }
            }
        }

        // @mention suggestions
        if (mentionSuggestions.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp),
            ) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    Text(
                        Strings.t(lang, "mention_hint"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                    )
                    mentionSuggestions.forEach { path ->
                        Text(
                            "@$path",
                            fontFamily = FontFamily.Monospace, fontSize = 12.5.sp,
                            modifier = Modifier.fillMaxWidth()
                                .clickable {
                                    val idx = input.lastIndexOf('@')
                                    input = input.substring(0, idx) + "@" + path + " "
                                    mentionSuggestions = emptyList()
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }

        // Attached image preview
        imageUri?.let { uri ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val bitmap = remember(uri) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use {
                            BitmapFactory.decodeStream(it)
                        }
                    }.getOrNull()
                }
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = Strings.t(lang, "image_attached"),
                        modifier = Modifier.size(52.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(Strings.t(lang, "image_attached"),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f))
                TextButton(onClick = { imageUri = null }) {
                    Text(Strings.t(lang, "remove"))
                }
            }
        }

        // Agent / model pickers
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val agentOptions = remember(state.agents) {
                state.agents.filter { it.mode != "subagent" }
                    .map { it.name }.ifEmpty { listOf("build", "plan") }
            }
            PickerButton(
                label = "${Strings.t(lang, "agent")}: ${state.settings.agent}",
                options = agentOptions,
                selected = state.settings.agent,
                modifier = Modifier.weight(1f),
            ) { chosen -> vm.updateSettings { it.copy(agent = chosen) } }

            val modelOptions = remember(state.models, state.defaultModel, lang) {
                listOf("" to
                    Strings.t(lang, "default_model") +
                    if (state.defaultModel.isNotBlank()) " (${state.defaultModel})" else "") +
                    state.models.map { it.fullId to "${it.providerName} · ${it.id}" }
            }
            PickerButton(
                label = "${Strings.t(lang, "model")}: " +
                    (state.settings.model.ifBlank { Strings.t(lang, "default_model") }),
                options = modelOptions.map { it.first },
                optionLabels = modelOptions.map { it.second },
                selected = state.settings.model,
                modifier = Modifier.weight(1.4f),
            ) { chosen -> vm.updateSettings { it.copy(model = chosen) } }
        }

        // Composer
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedButton(
                onClick = { imagePicker.launch("image/*") },
                modifier = Modifier.height(52.dp),
            ) { Text("🖼") }
            OutlinedButton(
                onClick = { micPermission.launch(Manifest.permission.RECORD_AUDIO) },
                modifier = Modifier.height(52.dp),
            ) { Text("🎤") }
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text(Strings.t(lang, "ask")) },
                modifier = Modifier.weight(1f).heightIn(max = 140.dp),
                maxLines = 6,
                shape = RoundedCornerShape(12.dp),
            )
            if (state.sending) {
                Button(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        vm.abort()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = RedAccent),
                    modifier = Modifier.height(52.dp),
                ) { Text("■ ${Strings.t(lang, "stop")}") }
            } else {
                Button(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        vm.send(input, imageUri)
                        input = ""
                        imageUri = null
                    },
                    enabled = input.isNotBlank() || imageUri != null,
                    modifier = Modifier.height(52.dp),
                ) { Text(Strings.t(lang, "send")) }
            }
        }
        if (!state.sending && state.messages.any { it.error }) {
            TextButton(
                onClick = { vm.retryLast() },
                modifier = Modifier.padding(horizontal = 12.dp),
            ) { Text("↻ ${Strings.t(lang, "retry")}") }
        }
    }
}

@Composable
private fun TodoRow(todo: TodoItem) {
    val (mark, color) = when (todo.status) {
        "completed" -> "✓" to AccentGreen
        "in_progress" -> "◐" to Amber
        "cancelled" -> "✕" to RedAccent
        else -> "○" to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(modifier = Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(mark, color = color, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(8.dp))
        Text(
            todo.content,
            style = MaterialTheme.typography.bodySmall,
            color = if (todo.status == "completed") {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (todo.priority == "high") Text("!", color = RedAccent, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun PickerButton(
    label: String,
    options: List<String>,
    selected: String,
    modifier: Modifier = Modifier,
    optionLabels: List<String>? = null,
    onPick: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(label, fontSize = 12.sp, maxLines = 1)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEachIndexed { index, option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            (if (option == selected) "✓ " else "") +
                                (optionLabels?.getOrNull(index) ?: option),
                            fontSize = 13.sp,
                        )
                    },
                    onClick = {
                        expanded = false
                        onPick(option)
                    },
                )
            }
        }
    }
}
