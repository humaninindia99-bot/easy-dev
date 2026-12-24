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
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.easydev.app.data.Screen
import com.easydev.app.data.TodoItem
import com.easydev.app.domain.SlashAction
import com.easydev.app.domain.SlashCommand
import com.easydev.app.domain.SlashCommands
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ChatScreen(state: UiState, vm: AppViewModel) {
    val lang = state.settings.language
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var input by rememberSaveable { mutableStateOf("") }
    var imageUri by remember { mutableStateOf<Uri?>(null) }
    var mentionSuggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var showTodos by remember { mutableStateOf(true) }
    var showSlashHelp by remember { mutableStateOf(false) }
    var showModelPicker by remember { mutableStateOf(false) }
    var showAgentPicker by remember { mutableStateOf(false) }
    var showTodosDialog by remember { mutableStateOf(false) }
    var sessionMenuOpen by remember { mutableStateOf(false) }
    var showGenerate by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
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
    fun exportCurrent(format: String) {
        val session = state.currentSession ?: return
        scope.launch {
            vm.exportSession(session, format).onSuccess { text ->
                pendingExport = text
                val ext = if (format == "markdown") "md" else "json"
                exportLauncher.launch("easydev-${session.id}.$ext")
            }
        }
    }
    fun runSlash(command: SlashCommand, argument: String = "") {
        input = ""
        val session = state.currentSession
        when (command.action) {
            SlashAction.HELP -> showSlashHelp = true
            SlashAction.MODEL -> showModelPicker = true
            SlashAction.AGENT -> showAgentPicker = true
            SlashAction.TERMINAL -> vm.go(Screen.TERMINAL)
            SlashAction.GIT -> vm.go(Screen.GIT)
            SlashAction.FILES -> vm.go(Screen.FILES)
            SlashAction.SHARE -> session?.let { vm.shareSession(it) }
            SlashAction.EXPORT -> exportCurrent("markdown")
            SlashAction.FORK -> session?.let { vm.forkSession(it) }
            SlashAction.UNDO -> session?.let { vm.revertSession(it) }
            SlashAction.MCP -> vm.openTools("mcp")
            SlashAction.SKILLS -> vm.openTools("skills")
            SlashAction.TODOS -> {
                showTodos = true
                if (state.todos.isEmpty()) showTodosDialog = true
            }
            SlashAction.TOOLS -> vm.openTools("tools")
            SlashAction.MEDIA -> showGenerate = true
            SlashAction.NEW -> vm.newSession()
            SlashAction.RUN ->
                if (argument.isNotBlank()) vm.requestRun(argument)
                else vm.go(Screen.TERMINAL)
            SlashAction.IMAGE ->
                if (argument.isNotBlank()) vm.generateImage(argument)
                else showGenerate = true
        }
    }

    val recorder = remember { VoiceRecorder(context) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { recorder.cancel() }
    }
    fun toggleRecording() {
        if (recording) {
            recording = false
            recorder.stop()?.let { vm.addRecordedAudio(it, coding = true) }
        } else if (recorder.start()) {
            recording = true
        }
    }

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
    ) { granted -> if (granted) toggleRecording() }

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
    AutoScrollToBottom(
        listState, state.messages.size,
        state.messages.lastOrNull()?.content?.length ?: 0,
    )

    Column(modifier = Modifier.fillMaxSize()) {
        // Session header: title, cost, diff
        val session = state.currentSession
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HealthDot(
                color = if (state.connected) LocalStatusColors.current.ok else LocalStatusColors.current.err,
                description = Strings.t(
                    lang, if (state.connected) "connected" else "not_connected",
                ),
                size = 9,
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
                        style = statStyle(11.5f),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            OutlinedButton(
                onClick = { vm.loadDiff() }, enabled = session != null,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                GlyphIcon(Glyph.GIT, size = 15.dp)
                Spacer(Modifier.width(6.dp))
                Text(Strings.t(lang, "diff"), fontSize = 12.sp)
            }
            Box {
                IconButton(
                    onClick = { sessionMenuOpen = true },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        Icons.Filled.MoreVert,
                        contentDescription = Strings.t(lang, "session_actions"),
                        modifier = Modifier.size(20.dp),
                    )
                }
                DropdownMenu(
                    expanded = sessionMenuOpen,
                    onDismissRequest = { sessionMenuOpen = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(Strings.t(lang, "new_session")) },
                        onClick = { sessionMenuOpen = false; vm.newSession() },
                    )
                    DropdownMenuItem(
                        text = { Text(Strings.t(lang, "fork")) },
                        enabled = session != null,
                        onClick = {
                            sessionMenuOpen = false
                            session?.let { vm.forkSession(it) }
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(Strings.t(lang, "share")) },
                        enabled = session != null,
                        onClick = {
                            sessionMenuOpen = false
                            session?.let { vm.shareSession(it) }
                        },
                    )
                    if (session?.shareId != null) {
                        DropdownMenuItem(
                            text = { Text(Strings.t(lang, "unshare")) },
                            onClick = {
                                sessionMenuOpen = false
                                vm.unshareSession(session)
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(Strings.t(lang, "export_md")) },
                        enabled = session != null,
                        onClick = { sessionMenuOpen = false; exportCurrent("markdown") },
                    )
                    DropdownMenuItem(
                        text = { Text(Strings.t(lang, "export_json")) },
                        enabled = session != null,
                        onClick = { sessionMenuOpen = false; exportCurrent("json") },
                    )
                    DropdownMenuItem(
                        text = { Text(Strings.t(lang, "revert")) },
                        enabled = session != null,
                        onClick = {
                            sessionMenuOpen = false
                            session?.let { vm.revertSession(it) }
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(Strings.t(lang, "redo")) },
                        enabled = session != null,
                        onClick = {
                            sessionMenuOpen = false
                            session?.let { vm.revertSession(it, redo = true) }
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(Strings.t(lang, "compact")) },
                        enabled = session != null,
                        onClick = {
                            sessionMenuOpen = false
                            session?.let { vm.compactSession(it) }
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(Strings.t(lang, "open_tools")) },
                        onClick = { sessionMenuOpen = false; vm.openTools("agents") },
                    )
                    DropdownMenuItem(
                        text = { Text(Strings.t(lang, "open_media")) },
                        onClick = { sessionMenuOpen = false; showGenerate = true },
                    )
                    DropdownMenuItem(
                        text = { Text(Strings.t(lang, "tab_skills")) },
                        onClick = { sessionMenuOpen = false; vm.openTools("skills") },
                    )
                    DropdownMenuItem(
                        text = { Text(Strings.t(lang, "tab_mcp")) },
                        onClick = { sessionMenuOpen = false; vm.openTools("mcp") },
                    )
                }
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
                        modifier = Modifier.fillMaxWidth()
                            .clickable(role = Role.Button) { showTodos = !showTodos }
                            .heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlyphIcon(
                            Glyph.CHECKLIST, size = 17.dp,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(8.dp))
                        val done = state.todos.count { it.status == "completed" }
                        Text(
                            Strings.t(lang, "todos"),
                            fontWeight = FontWeight.Bold, fontSize = 13.sp,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "$done/${state.todos.size}",
                            style = statStyle(12f),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            if (showTodos) Icons.Filled.KeyboardArrowUp
                            else Icons.Filled.KeyboardArrowDown,
                            contentDescription = Strings.t(
                                lang, if (showTodos) "collapse" else "expand",
                            ),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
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
                state.messages.isEmpty() -> Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    EmptyState(
                        Strings.t(lang, "no_messages"),
                        actionLabel = Strings.t(lang, "new_session"),
                        onAction = { vm.newSession() },
                    )
                    CyrusScene(
                        modifier = Modifier.padding(horizontal = 28.dp),
                    )
                }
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
                        MessageBubble(
                            message, lang,
                            fallbackRouteModel = state.currentSession?.model
                                ?: state.settings.model.ifBlank { null },
                        )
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
                            fontFamily = JetBrainsMono, fontSize = 12.5.sp,
                            modifier = Modifier.fillMaxWidth()
                                .clickable {
                                    val idx = input.lastIndexOf('@')
                                    input = input.substring(0, idx) + "@" + path + " "
                                    mentionSuggestions = emptyList()
                                }
                                .heightIn(min = 48.dp)
                                .padding(horizontal = 12.dp, vertical = 12.dp),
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

        PendingAttachmentRow(
            attachments = state.codingAttachments,
            uploading = state.uploadingCodingAttachment,
            lang = lang,
            onRemove = { vm.removeAttachment(it, coding = true) },
            onRetry = { vm.retryAttachment(it, coding = true) },
        )
        if (recording) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
            ) {
                HealthDot(LocalStatusColors.current.err, size = 9)
                Spacer(Modifier.width(7.dp))
                Text(
                    Strings.t(lang, "recording"),
                    color = LocalStatusColors.current.err, fontSize = 12.5.sp,
                )
            }
        }

        // Agent / model pills (Claude-like quiet row above the composer)
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.heightIn(min = 40.dp)
                    .clickable(role = Role.Button) { showAgentPicker = true },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    GlyphIcon(Glyph.ROBOT, size = 15.dp)
                    LtrIsolate {
                        Text(
                            state.settings.agent, fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium, maxLines = 1,
                        )
                    }
                    Icon(
                        Icons.Filled.KeyboardArrowDown, contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.weight(1f).heightIn(min = 40.dp)
                    .clickable(role = Role.Button) { showModelPicker = true },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    GlyphIcon(Glyph.BOLT, size = 15.dp)
                    Text(
                        state.settings.model.ifBlank {
                            Strings.t(lang, "default_model") +
                                if (state.defaultModel.isNotBlank()) {
                                    " (${state.defaultModel})"
                                } else ""
                        },
                        fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
                        maxLines = 1, modifier = Modifier.weight(1f),
                    )
                    Icon(
                        Icons.Filled.KeyboardArrowDown, contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }

        // Slash-command palette (typing "/…")
        SlashCommands.paletteQuery(input)?.let { query ->
            SlashPalette(query = query, lang = lang) { command -> runSlash(command) }
        }

        // Composer: one soft rounded bar — attach, mic, text, round send.
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .border(
                    1.dp, MaterialTheme.colorScheme.outlineVariant,
                    RoundedCornerShape(6.dp),
                ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                AttachButton(
                    lang = lang,
                    onFiles = { uris -> uris.forEach { vm.addAttachment(it, coding = true) } },
                    onGallery = { vm.addAttachment(it, coding = true) },
                    onCameraFile = { vm.addCameraPhoto(it, coding = true) },
                )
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
                IconButton(
                    onClick = { showGenerate = true },
                    modifier = Modifier.size(44.dp),
                ) {
                    GlyphIcon(
                        Glyph.SPARKLE, size = 20.dp,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        description = Strings.t(lang, "open_media"),
                    )
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text(Strings.t(lang, "ask")) },
                    modifier = Modifier.weight(1f).heightIn(max = 140.dp),
                    maxLines = 6,
                    shape = RoundedCornerShape(6.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                        focusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                    ),
                )
                if (state.sending) {
                    Button(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            vm.abort()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                        shape = RoundedCornerShape(6.dp),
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
                            val slash = if (imageUri == null && state.codingAttachments.isEmpty()) {
                                SlashCommands.parseSubmitted(input)
                            } else null
                            if (slash != null) {
                                runSlash(slash.first, slash.second)
                            } else {
                                vm.send(input, imageUri)
                                input = ""
                                imageUri = null
                            }
                        },
                        enabled = input.isNotBlank() || imageUri != null || state.codingAttachments.isNotEmpty(),
                        shape = RoundedCornerShape(6.dp),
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
        if (!state.sending && state.messages.any { it.error }) {
            TextButton(
                onClick = { vm.retryLast() },
                modifier = Modifier.padding(horizontal = 12.dp).heightIn(min = 48.dp),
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
    if (showModelPicker) {
        CodingModelPickerDialog(state, vm, lang) { showModelPicker = false }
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
    if (showAgentPicker) {
        AgentPickerDialog(state, vm, lang) { showAgentPicker = false }
    }
    if (showTodosDialog) {
        AlertDialog(
            onDismissRequest = { showTodosDialog = false },
            title = { Text(Strings.t(lang, "todos")) },
            text = {
                if (state.todos.isEmpty()) {
                    Text(Strings.t(lang, "todos_empty"))
                } else {
                    Column { state.todos.forEach { TodoRow(it) } }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTodosDialog = false }) {
                    Text(Strings.t(lang, "close"))
                }
            },
        )
    }
    state.shareUrl?.let { url ->
        AlertDialog(
            onDismissRequest = { vm.clearShareUrl() },
            title = { Text(Strings.t(lang, "share_link")) },
            text = {
                LtrIsolate {
                    Text(url, fontFamily = JetBrainsMono, fontSize = 12.sp)
                }
            },
            confirmButton = {
                Button(onClick = {
                    copyToClipboard(context, "share link", url)
                    vm.clearShareUrl()
                }) { Text(Strings.t(lang, "copy")) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, url)
                        }
                        context.startActivity(
                            Intent.createChooser(intent, Strings.t(lang, "share")),
                        )
                    }) { Text(Strings.t(lang, "share")) }
                    TextButton(onClick = { vm.clearShareUrl() }) {
                        Text(Strings.t(lang, "close"))
                    }
                }
            },
        )
    }
}

@Composable
private fun CodingModelPickerDialog(
    state: UiState,
    vm: AppViewModel,
    lang: String,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val options = remember(state.models, state.defaultModel, lang) {
        listOf(
            "" to Strings.t(lang, "default_model") +
                if (state.defaultModel.isNotBlank()) " (${state.defaultModel})" else "",
        ) + state.models.map { it.fullId to "${it.providerName} · ${it.id}" }
    }
    val filtered = options.filter { (id, label) ->
        query.isBlank() || id.contains(query, ignoreCase = true) ||
            label.contains(query, ignoreCase = true)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlyphIcon(
                    Glyph.BOLT, size = 20.dp,
                    tint = MaterialTheme.colorScheme.primary,
                )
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
                    shape = RoundedCornerShape(6.dp),
                )
                LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                    items(filtered, key = { it.first.ifBlank { "__default" } }) { (id, label) ->
                        val selected = id == state.settings.model
                        Surface(
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                androidx.compose.ui.graphics.Color.Transparent
                            },
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .clickable(role = Role.RadioButton) {
                                        vm.updateSettings { it.copy(model = id) }
                                        onDismiss()
                                    }
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        label, fontSize = 13.5.sp,
                                        fontWeight = if (selected) {
                                            FontWeight.Bold
                                        } else FontWeight.Medium,
                                        maxLines = 1,
                                    )
                                    if (id.isNotBlank()) {
                                        LtrIsolate {
                                            Text(
                                                id, style = statStyle(11f),
                                                color = MaterialTheme.colorScheme
                                                    .onSurfaceVariant,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                                if (selected) {
                                    Icon(
                                        Icons.Filled.Check, contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(17.dp),
                                    )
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
private fun AgentPickerDialog(
    state: UiState,
    vm: AppViewModel,
    lang: String,
    onDismiss: () -> Unit,
) {
    val agents = state.agents.filter { it.mode != "subagent" }
        .ifEmpty {
            listOf(
                com.easydev.app.data.AgentInfo("build"),
                com.easydev.app.data.AgentInfo("plan"),
            )
        }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlyphIcon(
                    Glyph.ROBOT, size = 20.dp,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(8.dp))
                Text(Strings.t(lang, "agent"))
            }
        },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                items(agents, key = { it.name }) { agent ->
                    val selected = agent.name == state.settings.agent
                    Surface(
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        } else {
                            androidx.compose.ui.graphics.Color.Transparent
                        },
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .clickable(role = Role.RadioButton) {
                                    vm.updateSettings { it.copy(agent = agent.name) }
                                    onDismiss()
                                }
                                .heightIn(min = 52.dp)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                LtrIsolate {
                                    Text(
                                        agent.name, fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold, fontSize = 13.5.sp,
                                        maxLines = 1,
                                    )
                                }
                                if (agent.description.isNotBlank()) {
                                    Text(
                                        agent.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (selected) {
                                Icon(
                                    Icons.Filled.Check, contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = {
                    onDismiss()
                    vm.openTools("agents")
                }) { Text(Strings.t(lang, "open_tools")) }
                TextButton(onClick = onDismiss) { Text(Strings.t(lang, "close")) }
            }
        },
    )

}

@Composable
private fun TodoRow(todo: TodoItem) {
    val color = when (todo.status) {
        "completed" -> LocalStatusColors.current.ok
        "in_progress" -> LocalStatusColors.current.warn
        "cancelled" -> LocalStatusColors.current.err
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(modifier = Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        when (todo.status) {
            "completed" -> Icon(
                Icons.Filled.Check, contentDescription = null,
                tint = color, modifier = Modifier.size(15.dp),
            )
            "cancelled" -> Icon(
                Icons.Filled.Close, contentDescription = null,
                tint = color, modifier = Modifier.size(15.dp),
            )
            else -> HealthDot(color, size = 8)
        }
        Spacer(Modifier.width(8.dp))
        Text(
            todo.content,
            style = MaterialTheme.typography.bodySmall,
            color = if (todo.status == "completed") {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (todo.priority == "high") StatusChip("HIGH", color = LocalStatusColors.current.err)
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
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text(label, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f))
            Icon(
                Icons.Filled.KeyboardArrowDown, contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEachIndexed { index, option ->
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (option == selected) {
                                Icon(
                                    Icons.Filled.Check, contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                optionLabels?.getOrNull(index) ?: option,
                                fontSize = 13.sp,
                            )
                        }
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
