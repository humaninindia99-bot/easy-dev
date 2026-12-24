package com.easydev.app.ui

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.easydev.app.data.Screen
import com.easydev.app.data.SessionInfo
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

// ---------------------------------------------------------------- connect

@Composable
fun ConnectScreen(state: UiState, vm: AppViewModel) {
    val lang = state.settings.language
    val haptics = LocalHapticFeedback.current
    var name by remember(state.activeProfile?.id) { mutableStateOf(state.activeProfile?.name ?: "") }
    var url by remember(state.activeProfile?.id) { mutableStateOf(state.activeProfile?.url ?: "") }
    var token by remember(state.activeProfile?.id) { mutableStateOf(state.activeProfile?.token ?: "") }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val qrLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result.contents
        if (!contents.isNullOrBlank()) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            if (!vm.importQr(contents)) {
                testResult = Strings.t(lang, "qr_invalid")
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Spacer(Modifier.height(24.dp))
        EasyDevWordmark(fontSize = 40.sp)
        Text(Strings.t(lang, "connect_title"), style = MaterialTheme.typography.titleMedium)
        Text(
            Strings.t(lang, "connect_hint"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedTextField(
            value = name, onValueChange = { name = it },
            label = { Text(Strings.t(lang, "server_name")) },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
        )
        OutlinedTextField(
            value = url, onValueChange = { url = it; testResult = null },
            label = { Text(Strings.t(lang, "server_url")) },
            placeholder = { Text("https://192.168.1.10:4096") },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        OutlinedTextField(
            value = token, onValueChange = { token = it },
            label = { Text(Strings.t(lang, "token")) },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
        )

        testResult?.let { result ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                HealthDot(
                    color = if (result.startsWith("ok:")) LocalStatusColors.current.ok
                    else MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    result.removePrefix("ok:"),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (result.startsWith("ok:")) {
                        MaterialTheme.colorScheme.primary
                    } else MaterialTheme.colorScheme.error,
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    testing = true
                    testResult = null
                    scope.launch {
                        val result = vm.testConnection(url, token)
                        testing = false
                        testResult = result.fold(
                            onSuccess = { version ->
                                "ok:" + Strings.t(lang, "connected") +
                                    (version?.let { " · ${Strings.t(lang, "version")} $it" } ?: "")
                            },
                            onFailure = { e -> e.message ?: "Error" },
                        )
                    }
                },
                enabled = !testing && url.isNotBlank(),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) {
                if (testing) CircularProgressIndicator(Modifier.height(16.dp).width(16.dp), strokeWidth = 2.dp)
                else Text(Strings.t(lang, "test"))
            }
            OutlinedButton(
                onClick = {
                    qrLauncher.launch(
                        ScanOptions()
                            .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            .setPrompt(Strings.t(lang, "scan_qr"))
                            .setBeepEnabled(false)
                            .setOrientationLocked(true)
                    )
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) { Text(Strings.t(lang, "scan_qr")) }
        }
        Button(
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                vm.saveAndConnect(name, url, token)
            },
            enabled = url.isNotBlank() && !state.busy,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            if (state.busy) CircularProgressIndicator(Modifier.height(18.dp).width(18.dp),
                strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
            else Text(Strings.t(lang, "connect"), fontWeight = FontWeight.Bold)
        }

        if (state.profiles.isNotEmpty()) {
            SectionTitle(Strings.t(lang, "profiles"))
            state.profiles.forEach { profile ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    ),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                        .border(
                            1.dp, MaterialTheme.colorScheme.outlineVariant,
                            MaterialTheme.shapes.medium,
                        )
                        .clickable(role = Role.Button) { vm.selectProfile(profile) },
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(profile.name, fontWeight = FontWeight.Bold)
                                if (profile.id == state.activeProfile?.id) {
                                    Spacer(Modifier.width(8.dp))
                                    HealthDot(
                                        LocalStatusColors.current.ok,
                                        description = Strings.t(lang, "connected"),
                                    )
                                }
                            }
                            Text(profile.url, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontFamily = JetBrainsMono)
                        }
                        TextButton(onClick = { vm.deleteProfile(profile) }) {
                            Text(Strings.t(lang, "delete"), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { vm.showCompanionMode() }, modifier = Modifier.fillMaxWidth()) {
            Text(Strings.t(lang, "companion_mode"))
        }
        OutlinedButton(
            onClick = { vm.updateSettings { it.copy(language = if (lang == "fa") "en" else "fa") } },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (lang == "fa") "English" else "فارسی") }
    }
}

// ---------------------------------------------------------------- sessions

@Composable
fun SessionsScreen(state: UiState, vm: AppViewModel) {
    val lang = state.settings.language
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<SessionInfo?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<SessionInfo?>(null) }
    var pendingExport by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val text = pendingExport
        if (uri != null && text != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
            }
        }
        pendingExport = null
    }

    fun export(session: SessionInfo, format: String) {
        scope.launch {
            vm.exportSession(session, format).fold(
                onSuccess = { text ->
                    pendingExport = text
                    val ext = if (format == "markdown") "md" else "json"
                    exportLauncher.launch("easydev-${session.id}.$ext")
                },
                onFailure = { /* surfaced via share fallback */ },
            )
        }
    }
    fun shareText(text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, Strings.t(lang, "share")))
    }

    LaunchedEffect(Unit) { vm.refreshSessionsAsync() }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Strings.t(lang, "sessions"), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(
                "${Strings.t(lang, "total_cost")} $${"%.4f".format(state.sessions.sumOf { it.cost })}",
                style = statStyle(12f),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            placeholder = { Text(Strings.t(lang, "search_sessions")) },
            leadingIcon = {
                Icon(
                    Icons.Filled.Search, contentDescription = null,
                    modifier = Modifier.size(19.dp),
                )
            },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            shape = MaterialTheme.shapes.small,
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { vm.newSession() },
            modifier = Modifier.fillMaxWidth().height(50.dp),
        ) {
            Text(Strings.t(lang, "new_session"), fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))

        val filtered = remember(state.sessions, state.aliases, query) {
            state.sessions.filter {
                query.isBlank() || state.titleOf(it).contains(query, ignoreCase = true) ||
                    it.agent.contains(query, ignoreCase = true)
            }
        }
        if (filtered.isEmpty() && state.sessions.isEmpty() &&
            (state.offline || state.error != null)
        ) {
            ErrorState(
                state.error ?: Strings.t(lang, "offline_cached"),
                retryLabel = Strings.t(lang, "retry"),
                onRetry = { vm.retryError() },
            )
        } else if (filtered.isEmpty()) {
            EmptyState(
                Strings.t(lang, "no_sessions"),
                actionLabel = Strings.t(lang, "new_session"),
                onAction = { vm.newSession() },
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filtered, key = { it.id }, contentType = { "session" }) { session ->
                    var menuOpen by remember(session.id) { mutableStateOf(false) }
                    val active = session.id == state.currentSessionId
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                            .border(
                                1.dp,
                                if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                                else MaterialTheme.colorScheme.outlineVariant,
                                MaterialTheme.shapes.medium,
                            )
                            .clickable(role = Role.Button) { vm.openSession(session.id) },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (active) {
                                Box(
                                    Modifier.width(3.dp).fillMaxHeight()
                                        .background(AccentLime)
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f)
                                    .padding(start = 14.dp, top = 12.dp, bottom = 12.dp),
                            ) {
                                Text(state.titleOf(session), fontWeight = FontWeight.Bold, maxLines = 1)
                                Text(
                                    "${session.agent}${session.model?.let { " · $it" } ?: ""} · " +
                                        "${Strings.t(lang, "cost")} $${"%.4f".format(session.cost)}" +
                                        if (session.updated > 0) " · " +
                                            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                                                .format(Date(session.updated)) else "",
                                    style = statStyle(11.5f),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                            Box {
                                IconButton(
                                    onClick = { menuOpen = true },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        Icons.Filled.MoreVert,
                                        contentDescription = Strings.t(lang, "more_actions"),
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    DropdownMenuItem(
                                        text = { Text(Strings.t(lang, "rename")) },
                                        onClick = {
                                            menuOpen = false
                                            renameTarget = session
                                            renameText = state.titleOf(session)
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(Strings.t(lang, "fork")) },
                                        onClick = { menuOpen = false; vm.forkSession(session) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(Strings.t(lang, "share")) },
                                        onClick = { menuOpen = false; vm.shareSession(session) },
                                    )
                                    if (session.shareId != null) {
                                        DropdownMenuItem(
                                            text = { Text(Strings.t(lang, "unshare")) },
                                            onClick = { menuOpen = false; vm.unshareSession(session) },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(Strings.t(lang, "export_md")) },
                                        onClick = { menuOpen = false; export(session, "markdown") },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(Strings.t(lang, "export_json")) },
                                        onClick = { menuOpen = false; export(session, "json") },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(Strings.t(lang, "revert")) },
                                        onClick = { menuOpen = false; vm.revertSession(session) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(Strings.t(lang, "redo")) },
                                        onClick = { menuOpen = false; vm.revertSession(session, redo = true) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(Strings.t(lang, "compact")) },
                                        onClick = { menuOpen = false; vm.compactSession(session) },
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(Strings.t(lang, "delete"),
                                                color = MaterialTheme.colorScheme.error)
                                        },
                                        onClick = { menuOpen = false; deleteTarget = session },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { session ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(Strings.t(lang, "rename")) },
            text = {
                OutlinedTextField(
                    value = renameText, onValueChange = { renameText = it },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(onClick = {
                    vm.renameSession(session, renameText)
                    renameTarget = null
                }) { Text(Strings.t(lang, "save")) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text(Strings.t(lang, "cancel")) }
            },
        )
    }
    deleteTarget?.let { session ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(Strings.t(lang, "delete")) },
            text = { Text(state.titleOf(session)) },
            confirmButton = {
                Button(onClick = {
                    vm.deleteSession(session)
                    deleteTarget = null
                }) { Text(Strings.t(lang, "delete")) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text(Strings.t(lang, "cancel")) }
            },
        )
    }
    state.shareUrl?.let { url ->
        AlertDialog(
            onDismissRequest = { vm.clearShareUrl() },
            title = { Text(Strings.t(lang, "share_link")) },
            text = { Text(url, fontFamily = JetBrainsMono, fontSize = 12.sp) },
            confirmButton = {
                Button(onClick = {
                    copyToClipboard(context, "share link", url)
                    vm.clearShareUrl()
                }) { Text(Strings.t(lang, "copy")) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { shareText(url) }) { Text(Strings.t(lang, "share")) }
                    TextButton(onClick = { vm.clearShareUrl() }) { Text(Strings.t(lang, "close")) }
                }
            },
        )
    }
}

// ---------------------------------------------------------------- files

@Composable
fun FilesScreen(state: UiState, vm: AppViewModel) {
    val lang = state.settings.language
    var query by remember { mutableStateOf("") }
    var collapsed by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(Unit) { if (state.files.isEmpty()) vm.loadFiles() }
    LaunchedEffect(query) {
        kotlinx.coroutines.delay(300)
        vm.loadFiles(query)
    }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Strings.t(lang, "files"), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            OutlinedButton(
                onClick = { vm.loadFiles(query) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(
                    Icons.Filled.Refresh, contentDescription = null,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(Strings.t(lang, "refresh"), fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            placeholder = { Text(Strings.t(lang, "search_files")) },
            leadingIcon = {
                Icon(
                    Icons.Filled.Search, contentDescription = null,
                    modifier = Modifier.size(19.dp),
                )
            },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            shape = MaterialTheme.shapes.small,
        )
        Spacer(Modifier.height(8.dp))

        when {
            state.filesLoading && state.files.isEmpty() -> LoadingState(Strings.t(lang, "loading"))
            state.files.isEmpty() && (state.offline || state.error != null) -> ErrorState(
                state.error ?: Strings.t(lang, "offline_cached"),
                retryLabel = Strings.t(lang, "retry"),
                onRetry = { vm.loadFiles(query) },
            )
            state.files.isEmpty() -> EmptyState(
                Strings.t(lang, "empty_files"),
                actionLabel = Strings.t(lang, "refresh"),
                onAction = { vm.loadFiles(query) },
            )
            else -> {
                // Tree: group by top-level directory, collapsible.
                val groups = remember(state.files) {
                    state.files.groupBy { path ->
                        if (path.contains('/')) path.substringBefore('/') else "."
                    }.toSortedMap().mapValues { (_, paths) -> paths.sorted() }
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    groups.forEach { (dir, paths) ->
                        item(key = "dir:$dir", contentType = "dir") {
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .clickable(role = Role.Button) {
                                        collapsed = if (dir in collapsed) collapsed - dir else collapsed + dir
                                    }
                                    .heightIn(min = 48.dp)
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    if (dir in collapsed) Icons.Filled.KeyboardArrowDown
                                    else Icons.Filled.KeyboardArrowUp,
                                    contentDescription = Strings.t(
                                        lang,
                                        if (dir in collapsed) "expand" else "collapse",
                                    ),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                GlyphIcon(
                                    Glyph.FOLDER, size = 17.dp,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    dir, fontWeight = FontWeight.Bold,
                                    fontFamily = JetBrainsMono, fontSize = 13.sp,
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "${paths.size}", style = statStyle(11.5f),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (dir !in collapsed) {
                            items(paths, key = { it }, contentType = { "file" }) { path ->
                                Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .clickable(role = Role.Button) { vm.openFile(path) }
                                        .heightIn(min = 48.dp)
                                        .padding(start = 30.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    GlyphIcon(
                                        Glyph.FILE, size = 15.dp,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.width(7.dp))
                                    Text(
                                        path,
                                        fontFamily = JetBrainsMono, fontSize = 12.5.sp,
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

    state.fileContentPath?.let { path ->
        AlertDialog(
            onDismissRequest = { vm.closeFile() },
            title = { Text(path, fontFamily = JetBrainsMono, fontSize = 13.sp) },
            text = {
                Box(modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                    if (state.fileContent == null) LoadingState(Strings.t(lang, "loading"))
                    else Text(
                        state.fileContent,
                        fontFamily = JetBrainsMono, fontSize = 11.5.sp, lineHeight = 16.sp,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.closeFile() }) { Text(Strings.t(lang, "close")) }
            },
        )
    }
}

// ---------------------------------------------------------------- terminal

@Composable
fun TerminalScreen(state: UiState, vm: AppViewModel) {
    // Termux-style: dark mono pane, `cwd $` prompt, one command at a time.
    // Assistant mode runs it on the companion (POST /terminal/run);
    // coding mode keeps the agent-server terminal.
    val lang = state.settings.language
    var command by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    LaunchedEffect(state.terminalLog.size, state.terminalBusy) {
        val last = state.terminalLog.lastIndex + if (state.terminalBusy) 1 else 0
        if (last >= 0) listState.animateScrollToItem(last)
    }
    fun submit() {
        val cmd = command.trim()
        if (cmd.isEmpty() || state.terminalBusy) return
        vm.runTerminal(cmd)
        command = ""
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    Strings.t(lang, "terminal"),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    Strings.t(lang, "terminal_hint"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(
                onClick = { vm.clearTerminal() },
                enabled = state.terminalLog.isNotEmpty() && !state.terminalBusy,
                modifier = Modifier.heightIn(min = 44.dp),
            ) { Text(Strings.t(lang, "terminal_clear")) }
        }
        Spacer(Modifier.height(8.dp))
        Surface(
            color = CodeBg, shape = RoundedCornerShape(14.dp),
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (state.terminalLog.isEmpty()) {
                    item(key = "empty", contentType = "line") {
                        Text(
                            "${state.terminalCwd} \$ _",
                            color = CodeMuted, fontFamily = JetBrainsMono,
                            fontSize = 12.5.sp,
                        )
                    }
                }
                // Append-only log: index is a stable key.
                itemsIndexed(
                    state.terminalLog,
                    key = { index, _ -> index },
                    contentType = { _, _ -> "line" },
                ) { _, line ->
                    Text(
                        line,
                        color = when {
                            line.startsWith("$") -> AccentLime
                            line.startsWith("[exit") -> DarkStatus.err
                            else -> CodeText
                        },
                        fontFamily = JetBrainsMono,
                        fontSize = 12.5.sp, lineHeight = 18.sp,
                    )
                }
                if (state.terminalBusy) {
                    item(key = "busy", contentType = "busy") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                Modifier.height(14.dp).width(14.dp),
                                strokeWidth = 2.dp, color = AccentLime,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                Strings.t(lang, "thinking"),
                                color = CodeMuted, fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${state.terminalCwd} \$",
                color = MaterialTheme.colorScheme.primary,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1,
                modifier = Modifier.widthIn(max = 140.dp),
            )
            OutlinedTextField(
                value = command, onValueChange = { command = it },
                placeholder = {
                    Text("ls -la", fontFamily = JetBrainsMono, fontSize = 13.sp)
                },
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = JetBrainsMono, fontSize = 13.sp,
                ),
                modifier = Modifier.weight(1f), singleLine = true,
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Send,
                ),
                keyboardActions = KeyboardActions(onSend = { submit() }),
            )
            Button(
                onClick = { submit() },
                enabled = command.isNotBlank() && !state.terminalBusy,
                modifier = Modifier.height(52.dp),
            ) { Text(Strings.t(lang, "run")) }
        }
    }
}

// ---------------------------------------------------------------- git

@Composable
fun GitScreen(state: UiState, vm: AppViewModel) {
    val lang = state.settings.language
    var commitMessage by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(Strings.t(lang, "git"), style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallOutlinedButton(Strings.t(lang, "git_status"), { vm.git("status") }, !state.gitBusy)
            SmallOutlinedButton(Strings.t(lang, "git_diff"), { vm.git("diff") }, !state.gitBusy)
            SmallOutlinedButton(Strings.t(lang, "git_branch"), { vm.git("branch") }, !state.gitBusy)
            SmallOutlinedButton(Strings.t(lang, "git_push"), { vm.git("push") }, !state.gitBusy)
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = commitMessage, onValueChange = { commitMessage = it },
                label = { Text(Strings.t(lang, "commit_message")) },
                modifier = Modifier.weight(1f), singleLine = true,
            )
            Button(
                onClick = {
                    vm.git("commit", commitMessage)
                    commitMessage = ""
                },
                enabled = commitMessage.isNotBlank() && !state.gitBusy,
            ) { Text(Strings.t(lang, "git_commit")) }
        }
        // Session diff is always available even without /git endpoints.
        OutlinedButton(
            onClick = { vm.loadDiff() },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            GlyphIcon(Glyph.GIT, size = 16.dp)
            Spacer(Modifier.width(7.dp))
            Text(Strings.t(lang, "changes"))
        }
        if (state.gitBusy) LoadingState(Strings.t(lang, "loading"))
        if (state.gitOutput.isNotBlank()) {
            val looksDiff = state.gitOutput.contains("diff --git")
            if (looksDiff) {
                DiffView(state.gitOutput, lang)
            } else {
                Surface(
                    color = CodeBg, shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                        .border(
                            1.dp, MaterialTheme.colorScheme.outlineVariant,
                            MaterialTheme.shapes.small,
                        ),
                ) {
                    Text(
                        state.gitOutput, color = CodeText,
                        fontFamily = JetBrainsMono, fontSize = 12.sp, lineHeight = 17.sp,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- settings

@Composable
fun SettingsScreen(state: UiState, vm: AppViewModel, onBiometricToggle: (Boolean) -> Unit) {
    val lang = state.settings.language
    val settings = state.settings

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(Strings.t(lang, "settings"), style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold)

        SectionTitle(Strings.t(lang, "settings_ai"))
        ModeSwitch(state, vm)
        if (state.accountEmail != null) {
            OutlinedButton(
                onClick = { vm.showConnectAi() },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                GlyphIcon(Glyph.PLUG, size = 17.dp)
                Spacer(Modifier.width(8.dp))
                Text(Strings.t(lang, "connect_ai"))
            }
            OutlinedButton(
                onClick = { vm.go(Screen.TEAM) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                GlyphIcon(Glyph.ROBOT, size = 17.dp)
                Spacer(Modifier.width(8.dp))
                Text(Strings.t(lang, "team"))
            }
            state.zenUsage?.let { usage ->
                Text(
                    "${Strings.t(lang, "usage")}: $usage",
                    style = statStyle(12f),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            Strings.t(lang, "skills_mcp_hint"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { vm.openTools("skills") },
                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
            ) {
                GlyphIcon(Glyph.PUZZLE, size = 17.dp)
                Spacer(Modifier.width(8.dp))
                Text(Strings.t(lang, "tab_skills"), fontSize = 13.sp, maxLines = 1)
            }
            OutlinedButton(
                onClick = { vm.openTools("mcp") },
                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
            ) {
                GlyphIcon(Glyph.SERVER, size = 17.dp)
                Spacer(Modifier.width(8.dp))
                Text(Strings.t(lang, "tab_mcp"), fontSize = 13.sp, maxLines = 1)
            }
            OutlinedButton(
                onClick = { vm.openTools("agents") },
                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
            ) {
                GlyphIcon(Glyph.WRENCH, size = 17.dp)
                Spacer(Modifier.width(8.dp))
                Text(Strings.t(lang, "open_tools"), fontSize = 13.sp, maxLines = 1)
            }
        }
        SettingSwitch(
            label = Strings.t(lang, "tts"),
            glyph = Glyph.VOLUME,
            checked = settings.ttsEnabled,
        ) { value ->
            vm.updateSettings { it.copy(ttsEnabled = value) }
            if (!value) vm.stopSpeaking()
        }

        SectionTitle(Strings.t(lang, "settings_server"))
        state.activeProfile?.let { profile ->
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
                    .border(
                        1.dp, MaterialTheme.colorScheme.outlineVariant,
                        MaterialTheme.shapes.medium,
                    ),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(profile.name, fontWeight = FontWeight.Bold)
                    Text(profile.url, fontFamily = JetBrainsMono,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    state.serverVersion?.let {
                        Text("${Strings.t(lang, "version")} $it",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmallOutlinedButton(Strings.t(lang, "stats"), { vm.loadStats() })
                        SmallOutlinedButton(Strings.t(lang, "disconnect"), { vm.disconnect() })
                        SmallOutlinedButton(Strings.t(lang, "add_profile"), { vm.go(Screen.CONNECT) })
                    }
                    state.statsText?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(it, fontFamily = JetBrainsMono, fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        // Account (companion) section
        SectionTitle(Strings.t(lang, "settings_account"))
        if (state.accountEmail != null) {
            Text(
                "${state.accountName?.let { "$it · " } ?: ""}${state.accountEmail}",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(state.companionUrl, style = statStyle(11.5f),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (state.companionServers.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                state.companionServers.forEach { server ->
                    OutlinedButton(
                        onClick = { vm.selectCompanionServer(server) },
                        enabled = server.id != state.companionServerId,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        if (server.id == state.companionServerId) {
                            Icon(
                                Icons.Filled.Check, contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            "${server.name} · ${server.url}",
                            fontSize = 12.sp, maxLines = 1,
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallOutlinedButton(Strings.t(lang, "logout"), { vm.logout() })
                SmallOutlinedButton(Strings.t(lang, "direct_mode"), { vm.showDirectMode() })
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallOutlinedButton(Strings.t(lang, "companion_mode"), { vm.showCompanionMode() })
                SmallOutlinedButton(Strings.t(lang, "direct_mode"), { vm.showDirectMode() })
            }
        }

        // Provider API key entry
        SectionTitle(Strings.t(lang, "provider_key"))
        Text(
            Strings.t(lang, "provider_key_hint"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        var keyProvider by remember { mutableStateOf("openai") }
        var keyValue by remember { mutableStateOf("") }
        val providerOptions = (state.models.map { it.providerId }.distinct()
            .ifEmpty { listOf("openai", "anthropic", "google", "openrouter") })
        PickerButton(
            label = "${Strings.t(lang, "provider_key")}: $keyProvider" +
                if (state.providerKeys.containsKey(keyProvider)) {
                    " · ${Strings.t(lang, "connected_status")}"
                } else "",
            options = providerOptions,
            selected = keyProvider,
            modifier = Modifier.fillMaxWidth(),
        ) { chosen -> keyProvider = chosen }
        OutlinedTextField(
            value = keyValue, onValueChange = { keyValue = it },
            label = { Text(Strings.t(lang, "api_key")) },
            placeholder = { Text("sk-…") },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
        )
        Button(
            onClick = {
                vm.saveProviderKey(keyProvider, keyValue)
                keyValue = ""
            },
            enabled = keyValue.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(Strings.t(lang, "save")) }
        if (state.providerKeys.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HealthDot(LocalStatusColors.current.ok)
                Text(
                    state.providerKeys.keys.joinToString(" · "),
                    style = statStyle(12f),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        SectionTitle(Strings.t(lang, "settings_appearance"))
        SectionTitle(Strings.t(lang, "language"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { vm.updateSettings { it.copy(language = "fa") } },
                enabled = lang != "fa",
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) { Text("فارسی") }
            Button(
                onClick = { vm.updateSettings { it.copy(language = "en") } },
                enabled = lang != "en",
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) { Text("English") }
        }

        SectionTitle(Strings.t(lang, "theme"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("dark", "light", "system").forEach { theme ->
                Button(
                    onClick = { vm.updateSettings { it.copy(theme = theme) } },
                    enabled = settings.theme != theme,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text(Strings.t(lang, theme)) }
            }
        }

        SectionTitle("${Strings.t(lang, "font_size")}: ${"%.0f".format(settings.fontScale * 100)}%")
        Slider(
            value = settings.fontScale,
            onValueChange = { value -> vm.updateSettings { it.copy(fontScale = value) } },
            valueRange = 0.8f..1.4f,
            steps = 5,
        )

        SectionTitle(Strings.t(lang, "settings_privacy"))
        SettingSwitch(
            label = Strings.t(lang, "notifications"),
            checked = settings.notifications,
        ) { value -> vm.updateSettings { it.copy(notifications = value) } }
        SettingSwitch(
            label = Strings.t(lang, "auto_approve"),
            checked = settings.autoApprove,
        ) { value -> vm.updateSettings { it.copy(autoApprove = value) } }
        SettingSwitch(
            label = Strings.t(lang, "biometric"),
            checked = settings.biometricLock,
        ) { value -> onBiometricToggle(value) }

        OutlinedButton(onClick = { vm.clearCache() }, modifier = Modifier.fillMaxWidth()) {
            Text(Strings.t(lang, "clear_cache"))
        }

        SectionTitle(Strings.t(lang, "settings_offline"))
        LaunchedEffect(Unit) { vm.refreshOfflineStatus() }
        OfflineAssetsSection(state, vm, lang)

        SectionTitle(Strings.t(lang, "settings_about"))
        EasyDevWordmark(fontSize = 26.sp)
        Text(
            "Easy Dev native 1.1.0 · Kotlin + Jetpack Compose",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Hosted site + admin panel on the secure no-port domain.
        val aboutContext = LocalContext.current
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    runCatching {
                        aboutContext.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://easy-dev.aivern.online")),
                        )
                    }
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) { Text(Strings.t(lang, "website"), fontSize = 13.sp) }
            OutlinedButton(
                onClick = {
                    runCatching {
                        aboutContext.startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://easy-dev.aivern.online/#/admin"),
                            ),
                        )
                    }
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) { Text(Strings.t(lang, "admin_panel"), fontSize = 13.sp) }
        }
        LtrIsolate {
            Text(
                "easy-dev.aivern.online", fontFamily = JetBrainsMono, fontSize = 12.sp,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        PurchaseSection(lang)

        DeveloperInfoSection(lang)
        Spacer(Modifier.height(20.dp))
    }
}

/** Separate purchase section: premium AI accounts via exrooz.com. */
@Composable
private fun PurchaseSection(lang: String) {
    val context = LocalContext.current
    SectionTitle(Strings.t(lang, "purchase"))
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
            .border(
                1.dp, MaterialTheme.colorScheme.outlineVariant,
                MaterialTheme.shapes.large,
            ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                Strings.t(lang, "buy_ai_hint"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://exrooz.com")),
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth().height(54.dp),
            ) {
                GlyphIcon(Glyph.BOLT, size = 18.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    Strings.t(lang, "buy_ai_account"),
                    fontWeight = FontWeight.Bold, fontSize = 15.sp,
                )
            }
            LtrIsolate {
                Text(
                    "exrooz.com", fontFamily = JetBrainsMono, fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/**
 * Developer / sponsor links at the bottom of Settings. Handles are LTR
 * isolated so they read correctly inside the Persian RTL layout.
 */
@Composable
private fun DeveloperInfoSection(lang: String) {
    val context = LocalContext.current
    fun openTelegram(handle: String) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/$handle")),
            )
        }
    }
    SectionTitle(Strings.t(lang, "developer"))
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
            .border(
                1.dp, MaterialTheme.colorScheme.outlineVariant,
                MaterialTheme.shapes.large,
            ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = { openTelegram("TirexNet") },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                GlyphIcon(Glyph.BOLT, size = 17.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    Strings.t(lang, "sponser"),
                    fontWeight = FontWeight.Bold, fontSize = 15.sp,
                )
                Spacer(Modifier.width(8.dp))
                LtrIsolate {
                    Text(
                        "@TirexNet", fontFamily = JetBrainsMono, fontSize = 13.sp,
                    )
                }
            }
            listOf("HRMPMADEUA", "Amirali_Kiaee", "ARAD_ALUCARD").forEach { handle ->
                OutlinedButton(
                    onClick = { openTelegram(handle) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                ) {
                    GlyphIcon(Glyph.ROBOT, size = 17.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(Strings.t(lang, "developer"), fontSize = 13.sp)
                    Spacer(Modifier.width(8.dp))
                    LtrIsolate {
                        Text(
                            "@$handle", fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold, fontSize = 13.5.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingSwitch(
    label: String,
    checked: Boolean,
    glyph: Glyph? = null,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) {
            GlyphIcon(
                glyph, size = 18.dp,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(10.dp))
        }
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
