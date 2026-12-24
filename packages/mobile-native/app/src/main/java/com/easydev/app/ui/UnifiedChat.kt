package com.easydev.app.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.easydev.app.data.ChatTarget
import com.easydev.app.data.Screen
import kotlinx.coroutines.launch

/**
 * Unified single-chat shell (Android). There is exactly one home surface —
 * the chat — and every conversation lives on it:
 *
 *  - Assistant (Zen gateway), the Coding agent sessions and Team
 *    bots/channels are chat targets, switched from the target row or the
 *    conversations drawer (which lists coding sessions and Team
 *    contacts/channels side by side).
 *  - Everything else — sessions, files, terminal, git, agents/tools,
 *    skills, MCP, commands, models, Connect AI, server connect and
 *    settings — opens as a panel over the chat (launched from the tools
 *    sheet, slash commands, or in-chat buttons) and closing it returns to
 *    the same chat underneath. Image generation / media analyze /
 *    transcribe are actions on the chat itself.
 *
 * [Screen] stays the internal routing state every existing flow already
 * writes (slash commands, settings links, auth restore, …): chat screens
 * select the visible target, panel screens overlay it. No backend/API
 * change. Icons are line glyphs / Material icons only — never emoji.
 * Layout direction (FA RTL / EN LTR) comes from the root composition, so
 * the drawer, sheet and panels mirror automatically.
 *
 * Design audit (Hallmark / Astryx / Hairline / 21st.dev / Unslop,
 * translated to native Compose — those are web/React systems, so the
 * patterns carry over, not the code): one consistent component set on
 * the black-and-white tokens (no accent hue, gradients, glows or
 * emoji), hairline dividers instead of card grids and pill chrome,
 * grouped list rows in the tools sheet, line glyphs throughout, and
 * short functional motion only (panel slide/fade). There is no mode
 * tab row: the drawer lists conversations (assistant, coding sessions,
 * bots, channels) and @bot / #channel / /run route inside the chat.
 * Copy stays literal (real session, bot and channel names).
 *
 * Windows parity: the desktop app is an Electron shell over the web UI
 * (packages/desktop loads the hosted site), so it inherits the unified
 * chat from the web build rather than this native shell.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnifiedChatScreen(
    state: UiState,
    vm: AppViewModel,
    onBiometricToggle: (Boolean) -> Unit,
) {
    val lang = state.settings.language
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    // Same TeamViewModel instance TeamScreen uses (activity-scoped, key
    // "team"), so the drawer and the Team chat share one snapshot/route.
    val teamVm: TeamViewModel = viewModel(
        key = "team",
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                TeamViewModel(vm) as T
        },
    )
    val team by teamVm.state.collectAsState()

    // The one chat: state.target is the open conversation (assistant /
    // coding session / team). Panels overlay it without replacing it,
    // so closing one lands back on the exact conversation underneath.
    val activeChat = state.target
    val panel = state.screen.takeIf { it != Screen.CHAT && it != Screen.AUTH }

    // Drawer data: Team snapshot + fresh session list, loaded lazily.
    LaunchedEffect(state.accountEmail) {
        if (state.accountEmail != null) teamVm.load(quiet = true)
    }
    LaunchedEffect(drawerState.isOpen) {
        if (drawerState.isOpen) {
            if (state.accountEmail != null) teamVm.load(quiet = true)
            if (state.connected) vm.refreshSessionsAsync()
        }
    }

    var showTools by remember { mutableStateOf(false) }
    var showModels by remember { mutableStateOf(false) }
    var showGenerate by remember { mutableStateOf(false) }

    val analyzePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) vm.analyzeMedia(uri) }
    val transcribePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) vm.transcribeMedia(uri) }

    fun closePanel() {
        when {
            // First-run Connect AI is onboarding: closing it is the skip.
            panel == Screen.CONNECT_AI && !state.settings.connectAiSeen ->
                vm.finishConnectAi()
            else -> vm.go(Screen.CHAT)
        }
    }
    BackHandler(enabled = panel != null) { closePanel() }
    BackHandler(enabled = drawerState.isOpen) {
        scope.launch { drawerState.close() }
    }

    fun openAssistant() = vm.openTarget(ChatTarget.ASSISTANT)
    fun openCoding() = vm.openTarget(ChatTarget.CODING)
    fun openTeam() = vm.openTarget(ChatTarget.TEAM)
    fun generateImage() {
        // The result lands inline in a chat: from Team (or a panel over
        // it) route to the assistant chat first.
        if (activeChat == ChatTarget.TEAM) openAssistant()
        showGenerate = true
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = panel == null,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.fillMaxWidth(0.88f).widthIn(max = 340.dp),
            ) {
                ConversationsDrawer(
                    state = state,
                    vm = vm,
                    team = team,
                    activeChat = activeChat,
                    onClose = { scope.launch { drawerState.close() } },
                    onAssistant = { openAssistant() },
                    onCoding = { openCoding() },
                    onTeam = { openTeam() },
                    onBot = { id ->
                        vm.openTarget(ChatTarget.TEAM)
                        teamVm.openBotChat(id)
                    },
                    onChannel = { id ->
                        vm.openTarget(ChatTarget.TEAM)
                        teamVm.openChannelChat(id)
                    },
                )
            }
        },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize().imePadding()) {
                UnifiedTopBar(
                    state = state,
                    activeChat = activeChat,
                    teamPending = team.snapshot.approvals.count { it.pending },
                    onMenu = { scope.launch { drawerState.open() } },
                    onTools = { showTools = true },
                    onSettings = { vm.go(Screen.SETTINGS) },
                )
                // Inline gate prompts instead of a forced connect screen:
                // the chat stays visible, the fix is one tap away.
                when {
                    activeChat == ChatTarget.CODING && !state.connected && !state.offline ->
                        ChatGatePrompt(
                            lang = lang,
                            text = Strings.t(lang, "not_connected"),
                            actionLabel = Strings.t(lang, "connect"),
                        ) { vm.go(Screen.CONNECT) }
                    activeChat != ChatTarget.CODING && state.accountEmail == null ->
                        ChatGatePrompt(
                            lang = lang,
                            text = Strings.t(lang, "login_required_assistant"),
                            actionLabel = Strings.t(lang, "login"),
                        ) { vm.go(Screen.AUTH) }
                }
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (activeChat) {
                        ChatTarget.ASSISTANT -> AssistantScreen(state, vm)
                        ChatTarget.TEAM -> TeamScreen(state, vm)
                        ChatTarget.CODING -> ChatScreen(state, vm)
                    }
                }
            }

            // Panel over the chat (sessions/files/terminal/git/tools/…).
            // Short slide/fade in, fade out; shownPanel keeps the closing
            // panel composed through its exit instead of blanking it.
            var shownPanel by remember { mutableStateOf<Screen?>(null) }
            LaunchedEffect(panel) { if (panel != null) shownPanel = panel }
            AnimatedVisibility(
                visible = panel != null,
                enter = slideInVertically(
                    animationSpec = tween(180),
                    initialOffsetY = { it / 24 },
                ) + fadeIn(animationSpec = tween(180)),
                exit = fadeOut(animationSpec = tween(120)),
            ) {
            shownPanel?.let { open ->
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            IconButton(
                                onClick = { closePanel() },
                                modifier = Modifier.size(44.dp),
                            ) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription =
                                        Strings.t(lang, "back_to_chat"),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Text(
                                Strings.t(lang, panelTitleKey(open)),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            when (open) {
                                Screen.SESSIONS -> SessionsScreen(state, vm)
                                Screen.FILES -> FilesScreen(state, vm)
                                Screen.TERMINAL -> TerminalScreen(state, vm)
                                Screen.GIT -> GitScreen(state, vm)
                                Screen.TOOLS -> ToolsScreen(state, vm)
                                Screen.CONNECT_AI -> ConnectAiScreen(state, vm)
                                Screen.CONNECT -> ConnectScreen(state, vm)
                                Screen.SETTINGS ->
                                    SettingsScreen(state, vm, onBiometricToggle)
                                else -> Unit
                            }
                        }
                    }
                }
            }
            }
        }
    }

    if (showTools) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showTools = false },
            sheetState = sheetState,
        ) {
            ToolsSheet(
                state = state,
                onAction = { action ->
                    showTools = false
                    when (action) {
                        "sessions" -> vm.go(Screen.SESSIONS)
                        "files" -> vm.go(Screen.FILES)
                        "terminal" -> vm.go(Screen.TERMINAL)
                        "git" -> vm.go(Screen.GIT)
                        "agents", "tools", "skills", "mcp", "commands" ->
                            vm.openTools(action)
                        "models" ->
                            if (state.accountEmail != null) showModels = true
                            else vm.go(Screen.AUTH)
                        "connect_ai" ->
                            if (state.accountEmail != null) vm.showConnectAi()
                            else vm.go(Screen.AUTH)
                        "connect" -> vm.go(Screen.CONNECT)
                        "team" -> openTeam()
                        "settings" -> vm.go(Screen.SETTINGS)
                        "generate" -> generateImage()
                        "analyze" ->
                            if (state.accountEmail != null) {
                                analyzePicker.launch(arrayOf("*/*"))
                            } else vm.go(Screen.AUTH)
                        "transcribe" ->
                            if (state.accountEmail != null) {
                                transcribePicker.launch(arrayOf("audio/*"))
                            } else vm.go(Screen.AUTH)
                    }
                },
            )
        }
    }

    if (showModels) {
        ModelPickerDialog(state, vm) { showModels = false }
    }
    if (showGenerate) {
        GenerateImageDialog(
            lang = lang,
            busy = state.mediaBusy,
            onDismiss = { showGenerate = false },
            onGenerate = { prompt ->
                showGenerate = false
                vm.generateImage(prompt)
            },
        )
    }
    // /run approval card: the command runs only after explicit confirm,
    // and its output lands in this same chat (spec section 3).
    state.pendingRunCommand?.let { command ->
        AlertDialog(
            onDismissRequest = { vm.cancelRun() },
            title = { Text(Strings.t(lang, "run_approval")) },
            text = {
                Surface(
                    color = CodeBg,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "\$ $command",
                        color = CodeText,
                        fontFamily = JetBrainsMono,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            },
            confirmButton = {
                Button(onClick = { vm.confirmRun() }) {
                    Text(Strings.t(lang, "run"))
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.cancelRun() }) {
                    Text(Strings.t(lang, "cancel"))
                }
            },
        )
    }
    // Media analyze / transcribe result, wherever it was launched from.
    state.mediaResultText?.let { result ->
        AlertDialog(
            onDismissRequest = { vm.clearMediaResult() },
            title = {
                Text(
                    state.mediaResultTitle ?: Strings.t(lang, "media_result"),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            text = {
                Box(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(result, style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        copyToClipboard(context, "media result", result)
                    }) { Text(Strings.t(lang, "copy")) }
                    Button(onClick = {
                        vm.sendMediaResultToAssistant()
                        vm.clearMediaResult()
                    }) { Text(Strings.t(lang, "media_send_to_chat")) }
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.clearMediaResult() }) {
                    Text(Strings.t(lang, "close"))
                }
            },
        )
    }
}

private fun panelTitleKey(screen: Screen): String = when (screen) {
    Screen.SESSIONS -> "sessions"
    Screen.FILES -> "files"
    Screen.TERMINAL -> "terminal"
    Screen.GIT -> "git"
    Screen.TOOLS -> "tools_title"
    Screen.CONNECT_AI -> "connect_ai"
    Screen.CONNECT -> "connect_server"
    Screen.SETTINGS -> "settings"
    else -> "chat"
}

@Composable
private fun UnifiedTopBar(
    state: UiState,
    activeChat: ChatTarget,
    teamPending: Int,
    onMenu: () -> Unit,
    onTools: () -> Unit,
    onSettings: () -> Unit,
) {
    val lang = state.settings.language
    val title = when (activeChat) {
        ChatTarget.ASSISTANT -> Strings.t(lang, "mode_assistant")
        ChatTarget.TEAM -> Strings.t(lang, "team")
        else -> state.currentSession?.let { state.titleOf(it) }
            ?: Strings.t(lang, "mode_coding")
    }
    val subtitle = when (activeChat) {
        ChatTarget.ASSISTANT -> state.zenModel?.name ?: state.accountEmail ?: ""
        ChatTarget.TEAM ->
            if (teamPending > 0) {
                "${Strings.t(lang, "team_approvals")} ($teamPending)"
            } else state.accountEmail ?: ""
        else -> state.currentSession?.let { session ->
            "${session.agent}${session.model?.let { " · $it" } ?: ""}"
        } ?: Strings.t(
            lang, if (state.connected) "connected" else "not_connected",
        )
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
    ) {
        IconButton(onClick = onMenu, modifier = Modifier.size(44.dp)) {
            GlyphIcon(
                Glyph.MENU, size = 21.dp,
                description = Strings.t(lang, "open_conversations"),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = onTools, modifier = Modifier.size(44.dp)) {
            GlyphIcon(
                Glyph.WRENCH, size = 20.dp,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                description = Strings.t(lang, "chat_tools"),
            )
        }
        IconButton(onClick = onSettings, modifier = Modifier.size(44.dp)) {
            Icon(
                Icons.Filled.Settings,
                contentDescription = Strings.t(lang, "settings"),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun ChatGatePrompt(
    lang: String,
    text: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
        ) {
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onAction, modifier = Modifier.heightIn(min = 40.dp)) {
                Text(actionLabel, fontSize = 13.sp)
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun DrawerSectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp),
    )
}

@Composable
private fun ConversationsDrawer(
    state: UiState,
    vm: AppViewModel,
    team: TeamUiState,
    activeChat: ChatTarget,
    onClose: () -> Unit,
    onAssistant: () -> Unit,
    onCoding: () -> Unit,
    onTeam: () -> Unit,
    onBot: (String) -> Unit,
    onChannel: (String) -> Unit,
) {
    val lang = state.settings.language
    val pending = team.snapshot.approvals.count { it.pending }
    val itemModifier = Modifier.padding(horizontal = 12.dp)

    LazyColumn(modifier = Modifier.fillMaxHeight()) {
        item(key = "header") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 4.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    EasyDevWordmark(fontSize = 24.sp)
                    val who = state.accountName?.takeIf { it.isNotBlank() }
                        ?: state.accountEmail
                        ?: state.activeProfile?.name
                    if (!who.isNullOrBlank()) {
                        Text(
                            who,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = onClose, modifier = Modifier.size(44.dp)) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = Strings.t(lang, "close"),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Text(
                Strings.t(lang, "conversations"),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }
        item(key = "target-assistant") {
            NavigationDrawerItem(
                label = { Text(Strings.t(lang, "mode_assistant")) },
                selected = activeChat == ChatTarget.ASSISTANT,
                onClick = { onClose(); onAssistant() },
                icon = { GlyphIcon(Glyph.SPARKLE, size = 20.dp) },
                modifier = itemModifier,
            )
        }
        item(key = "target-coding") {
            NavigationDrawerItem(
                label = { Text(Strings.t(lang, "mode_coding")) },
                selected = activeChat == ChatTarget.CODING,
                onClick = { onClose(); onCoding() },
                icon = { GlyphIcon(Glyph.CODE, size = 20.dp) },
                modifier = itemModifier,
            )
        }
        item(key = "target-team") {
            NavigationDrawerItem(
                label = { Text(Strings.t(lang, "team")) },
                selected = activeChat == ChatTarget.TEAM &&
                    team.route.kind == "home",
                onClick = { onClose(); onTeam() },
                icon = { GlyphIcon(Glyph.USERS, size = 20.dp) },
                badge = if (pending > 0) {
                    { Text("$pending", fontSize = 12.sp) }
                } else null,
                modifier = itemModifier,
            )
        }
        item(key = "new-chats") {
            Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                TextButton(
                    onClick = {
                        onClose()
                        onAssistant()
                        vm.newAssistantChat()
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                ) {
                    GlyphIcon(Glyph.PLUS, size = 15.dp)
                    Spacer(Modifier.width(5.dp))
                    Text(Strings.t(lang, "new_chat"), fontSize = 12.5.sp, maxLines = 1)
                }
                TextButton(
                    onClick = {
                        onClose()
                        onCoding()
                        vm.newSession()
                    },
                    enabled = state.connected,
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                ) {
                    GlyphIcon(Glyph.PLUS, size = 15.dp)
                    Spacer(Modifier.width(5.dp))
                    Text(
                        Strings.t(lang, "new_session"),
                        fontSize = 12.5.sp,
                        maxLines = 1,
                    )
                }
            }
        }
        item(key = "sessions-title") {
            DrawerSectionTitle(Strings.t(lang, "sessions"))
        }
        if (state.sessions.isEmpty()) {
            item(key = "sessions-empty") {
                Text(
                    Strings.t(lang, "no_sessions"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
        }
        items(state.sessions, key = { "session-" + it.id }) { session ->
            NavigationDrawerItem(
                label = {
                    Text(
                        state.titleOf(session),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                selected = activeChat == ChatTarget.CODING &&
                    session.id == state.currentSessionId,
                onClick = {
                    onClose()
                    // Only route through openTarget when a connect is
                    // actually needed; otherwise open the session directly.
                    if (!state.connected && !state.offline) onCoding()
                    vm.openSession(session.id)
                },
                icon = { GlyphIcon(Glyph.CHAT, size = 19.dp) },
                modifier = itemModifier,
            )
        }
        if (state.accountEmail != null) {
            item(key = "team-contacts-title") {
                DrawerSectionTitle(Strings.t(lang, "team_contacts"))
            }
            if (team.snapshot.bots.isEmpty()) {
                item(key = "team-bots-empty") {
                    Text(
                        Strings.t(lang, "team_no_bots"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
            }
            items(
                team.snapshot.bots.filter { !it.hidden },
                key = { "bot-" + it.id },
            ) { bot ->
                NavigationDrawerItem(
                    label = {
                        Text(
                            bot.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    selected = activeChat == ChatTarget.TEAM &&
                        team.route.kind == "botChat" && team.route.id == bot.id,
                    onClick = { onClose(); onBot(bot.id) },
                    icon = { TeamAvatar(bot.emoji, bot.name, bot.color, size = 30) },
                    badge = if (bot.unread > 0) {
                        { Text("${bot.unread}", fontSize = 12.sp) }
                    } else null,
                    modifier = itemModifier,
                )
            }
            item(key = "team-channels-title") {
                DrawerSectionTitle(Strings.t(lang, "team_channels"))
            }
            if (team.snapshot.channels.isEmpty()) {
                item(key = "team-channels-empty") {
                    Text(
                        Strings.t(lang, "team_no_channels"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
            }
            items(
                team.snapshot.channels.filter { !it.hidden },
                key = { "channel-" + it.id },
            ) { channel ->
                NavigationDrawerItem(
                    label = {
                        Text(
                            channel.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    selected = activeChat == ChatTarget.TEAM &&
                        team.route.kind == "channelChat" &&
                        team.route.id == channel.id,
                    onClick = { onClose(); onChannel(channel.id) },
                    icon = { GlyphIcon(Glyph.HASH, size = 19.dp) },
                    badge = if (channel.unread > 0) {
                        { Text("${channel.unread}", fontSize = 12.sp) }
                    } else null,
                    modifier = itemModifier,
                )
            }
        }
        item(key = "footer") {
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            NavigationDrawerItem(
                label = { Text(Strings.t(lang, "connect_ai")) },
                selected = state.screen == Screen.CONNECT_AI,
                onClick = {
                    onClose()
                    if (state.accountEmail != null) vm.showConnectAi()
                    else vm.go(Screen.AUTH)
                },
                icon = { GlyphIcon(Glyph.PLUG, size = 20.dp) },
                modifier = itemModifier,
            )
            NavigationDrawerItem(
                label = { Text(Strings.t(lang, "settings")) },
                selected = state.screen == Screen.SETTINGS,
                onClick = { onClose(); vm.go(Screen.SETTINGS) },
                icon = {
                    Icon(
                        Icons.Filled.Settings,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                },
                modifier = itemModifier,
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

private data class ToolAction(
    val id: String,
    val labelKey: String,
    val glyph: Glyph?,
    val enabled: Boolean = true,
)

/**
 * Tools sheet: grouped list rows separated by hairlines — a system list,
 * not a uniform card grid. Groups follow what the user came to do:
 * workspace, agent catalogue, media, account.
 */
@Composable
private fun ToolsSheet(state: UiState, onAction: (String) -> Unit) {
    val lang = state.settings.language
    val serverReady = state.connected || state.offline
    val groups: List<Pair<String, List<ToolAction>>> = listOf(
        "tool_group_workspace" to listOf(
            ToolAction(
                "sessions", "sessions", null,
                serverReady || state.sessions.isNotEmpty(),
            ),
            ToolAction("files", "files", Glyph.FOLDER, serverReady),
            ToolAction(
                "terminal", "terminal", Glyph.TERMINAL,
                serverReady || state.accountEmail != null,
            ),
            ToolAction("git", "git", Glyph.GIT, serverReady),
        ),
        "tool_group_agent" to listOf(
            ToolAction("agents", "tab_agents", Glyph.ROBOT),
            ToolAction("tools", "tab_tools", Glyph.WRENCH),
            ToolAction("skills", "tab_skills", Glyph.PUZZLE),
            ToolAction("mcp", "tab_mcp", Glyph.SERVER),
            ToolAction("commands", "tab_commands", Glyph.CHECKLIST),
            ToolAction("models", "choose_model", Glyph.CPU),
        ),
        "tool_group_media" to listOf(
            ToolAction("generate", "media_generate", Glyph.SPARKLE),
            ToolAction("analyze", "media_analyze", Glyph.IMAGE),
            ToolAction("transcribe", "media_transcribe", Glyph.MIC),
        ),
        "tool_group_account" to listOf(
            ToolAction("team", "team", Glyph.USERS),
            ToolAction("connect_ai", "connect_ai", Glyph.PLUG),
            ToolAction("connect", "connect_server", Glyph.CLOUD),
            ToolAction("settings", "settings", null),
        ),
    )
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = 4.dp),
        ) {
            Text(
                Strings.t(lang, "chat_tools"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            if (state.mediaBusy) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    Strings.t(lang, "media_working"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 540.dp)) {
            groups.forEach { (groupKey, actions) ->
                item(key = "group-$groupKey") {
                    Text(
                        Strings.t(lang, groupKey),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 14.dp, bottom = 2.dp),
                    )
                }
                items(actions, key = { it.id }) { action ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .alpha(if (action.enabled) 1f else 0.4f)
                            .clickable(
                                enabled = action.enabled,
                                role = Role.Button,
                            ) { onAction(action.id) }
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                    ) {
                        when {
                            action.glyph != null -> GlyphIcon(
                                action.glyph, size = 21.dp,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            action.id == "sessions" -> Icon(
                                Icons.Filled.List,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(21.dp),
                            )
                            else -> Icon(
                                Icons.Filled.Settings,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(21.dp),
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Text(
                            Strings.t(lang, action.labelKey),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(start = 39.dp),
                    )
                }
            }
            item(key = "sheet-end") { Spacer(Modifier.height(18.dp)) }
        }
    }
}
