package com.easydev.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.easydev.app.data.TeamApproval
import com.easydev.app.data.TeamBot
import com.easydev.app.data.TeamChannel
import com.easydev.app.data.TeamComputer
import com.easydev.app.data.TeamEngine
import com.easydev.app.data.TeamMessage
import com.easydev.app.data.TeamSearchHit
import com.easydev.app.data.TeamSnapshot
import com.easydev.app.data.TeamTrigger
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Where the Team screen currently is. [id] null on an edit route = create. */
internal data class TeamRoute(val kind: String, val id: String? = null) {
    companion object {
        val HOME = TeamRoute("home")
        fun botChat(id: String) = TeamRoute("botChat", id)
        fun channelChat(id: String) = TeamRoute("channelChat", id)
        fun botProfile(id: String?) = TeamRoute("botProfile", id)
        fun channelEdit(id: String?) = TeamRoute("channelEdit", id)
        fun triggerEdit(id: String?) = TeamRoute("triggerEdit", id)
        fun engineEdit(id: String?) = TeamRoute("engineEdit", id)
        fun computer(botId: String) = TeamRoute("computer", botId)
        fun memory(botId: String) = TeamRoute("memory", botId)
    }
}

internal data class TeamUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val snapshot: TeamSnapshot = TeamSnapshot(),
    val tab: String = "contacts", // contacts | channels | triggers | approvals | more
    val route: TeamRoute = TeamRoute.HOME,
    val messages: List<TeamMessage> = emptyList(),
    val messagesLoading: Boolean = false,
    val sending: Boolean = false,
    val searchQuery: String = "",
    val searchHits: List<TeamSearchHit>? = null,
    val searching: Boolean = false,
    val showHidden: Boolean = false,
    val busyIds: Set<String> = emptySet(),
    val computer: TeamComputer? = null,
    val computerLoading: Boolean = false,
    val terminalLog: List<String> = emptyList(),
    val terminalBusy: Boolean = false,
    val memoryText: String? = null,
    val memoryLoading: Boolean = false,
    val exportText: String? = null,
)

/**
 * Team state holder. Lives beside [AppViewModel] (which owns auth) and is
 * created once per activity, so navigation/rotation keep the workspace.
 */
internal class TeamViewModel(private val appVm: AppViewModel) : ViewModel() {
    private val _state = MutableStateFlow(TeamUiState())
    val state: StateFlow<TeamUiState> = _state.asStateFlow()

    private fun lang(): String = appVm.state.value.settings.language
    private fun notice(key: String) = appVm.teamNotice(Strings.t(lang(), key))

    private fun fail(e: Exception) {
        _state.update {
            it.copy(
                error = e.message ?: "Error",
                loading = false,
                messagesLoading = false,
                sending = false,
                searching = false,
                computerLoading = false,
                memoryLoading = false,
                terminalBusy = false,
                busyIds = emptySet(),
            )
        }
    }

    /** Run [block] with a TeamApi, or surface the sign-in error. */
    private fun withApi(block: suspend (com.easydev.app.network.TeamApi) -> Unit) {
        viewModelScope.launch {
            val api = appVm.teamApi()
            if (api == null) {
                _state.update {
                    it.copy(
                        loading = false,
                        messagesLoading = false,
                        sending = false,
                        searching = false,
                        computerLoading = false,
                        memoryLoading = false,
                        terminalBusy = false,
                        busyIds = emptySet(),
                        error = Strings.t(lang(), "team_login_needed"),
                    )
                }
                return@launch
            }
            try {
                block(api)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun load(quiet: Boolean = false) {
        if (!quiet) _state.update { it.copy(loading = true, error = null) }
        withApi { api ->
            val snap = api.snapshot()
            _state.update { it.copy(loading = false, snapshot = snap, error = null) }
        }
    }

    fun clearError() = _state.update { it.copy(error = null) }
    fun setTab(tab: String) = _state.update { it.copy(tab = tab) }
    fun setShowHidden(show: Boolean) = _state.update { it.copy(showHidden = show) }
    fun go(route: TeamRoute) = _state.update { it.copy(route = route) }
    fun back() = _state.update { it.copy(route = TeamRoute.HOME, messages = emptyList()) }

    // ---- chat -------------------------------------------------------------

    fun openBotChat(botId: String) {
        _state.update {
            it.copy(route = TeamRoute.botChat(botId), messages = emptyList(), messagesLoading = true)
        }
        loadMessages()
    }

    fun openChannelChat(channelId: String) {
        _state.update {
            it.copy(
                route = TeamRoute.channelChat(channelId),
                messages = emptyList(),
                messagesLoading = true,
            )
        }
        loadMessages()
    }

    fun loadMessages(quiet: Boolean = false) {
        val route = _state.value.route
        val id = route.id ?: return
        if (!quiet) _state.update { it.copy(messagesLoading = true) }
        withApi { api ->
            val msgs = when (route.kind) {
                "botChat" -> api.botMessages(id)
                "channelChat" -> api.channelMessages(id)
                else -> return@withApi
            }
            // Only apply if the user is still looking at the same chat.
            if (_state.value.route == route) {
                _state.update { it.copy(messages = msgs, messagesLoading = false) }
            }
        }
    }

    fun send(content: String) {
        val text = content.trim()
        if (text.isEmpty() || _state.value.sending) return
        val route = _state.value.route
        val id = route.id ?: return
        val optimistic = TeamMessage(
            id = "local-" + UUID.randomUUID(),
            role = "user",
            content = text,
            createdAt = System.currentTimeMillis(),
        )
        _state.update { it.copy(messages = it.messages + optimistic, sending = true) }
        withApi { api ->
            try {
                val returned = when (route.kind) {
                    "botChat" -> api.sendBotMessage(id, text)
                    "channelChat" -> api.sendChannelMessage(id, text)
                    else -> emptyList()
                }
                if (_state.value.route == route) {
                    // POST returns just the new user+reply pair; merge by id
                    // so history is kept and the optimistic bubble is replaced.
                    val known = _state.value.messages
                        .filter { it.id != optimistic.id }
                    val knownIds = known.map { it.id }.toSet()
                    val merged = known + returned.filter { it.id !in knownIds }
                    _state.update { it.copy(messages = merged) }
                    // Voice replies: speak the newest bot message.
                    val bot = _state.value.snapshot.bots.firstOrNull { it.id == id }
                    val reply = returned.lastOrNull { it.role == "bot" }
                    if (route.kind == "botChat" && bot?.voiceEnabled == true &&
                        reply != null && reply.content.isNotBlank()
                    ) {
                        appVm.speak(reply.content)
                    }
                }
                load(quiet = true)
            } finally {
                _state.update { it.copy(sending = false) }
            }
        }
    }

    fun speak(text: String) = appVm.speak(text)

    // ---- bots -------------------------------------------------------------

    fun saveBot(bot: TeamBot, isNew: Boolean, onDone: (String) -> Unit) {
        withApi { api ->
            val saved = if (isNew) api.createBot(bot) else api.updateBot(bot)
            notice("team_saved")
            load(quiet = true)
            onDone(saved.id.ifBlank { bot.id })
        }
    }

    fun deleteBot(id: String) = mutate(id) { api ->
        api.deleteBot(id)
        notice("team_deleted")
        back()
    }

    fun duplicateBot(id: String) = mutate(id) { api ->
        api.duplicateBot(id)
        notice("team_saved")
    }

    fun toggleBotFlag(bot: TeamBot, flag: String) {
        val value = when (flag) {
            "pinned" -> !bot.pinned
            else -> !bot.hidden
        }
        // Optimistic flip so the list reacts instantly.
        _state.update { st ->
            st.copy(
                snapshot = st.snapshot.copy(
                    bots = st.snapshot.bots.map {
                        if (it.id != bot.id) it
                        else if (flag == "pinned") it.copy(pinned = value)
                        else it.copy(hidden = value)
                    },
                ),
            )
        }
        withApi { api -> api.patchBot(bot.id, JSONObject().put(flag, value)) }
    }

    // ---- channels / triggers / engines ------------------------------------

    fun saveChannel(channel: TeamChannel, isNew: Boolean, onDone: (String) -> Unit) {
        withApi { api ->
            val saved = if (isNew) api.createChannel(channel) else api.updateChannel(channel)
            notice("team_saved")
            load(quiet = true)
            onDone(saved.id.ifBlank { channel.id })
        }
    }

    fun deleteChannel(id: String) = mutate(id) { api ->
        api.deleteChannel(id)
        notice("team_deleted")
        back()
    }

    fun saveTrigger(trigger: TeamTrigger, isNew: Boolean, onDone: (TeamTrigger) -> Unit) {
        withApi { api ->
            val saved = if (isNew) api.createTrigger(trigger) else api.updateTrigger(trigger)
            notice("team_saved")
            load(quiet = true)
            onDone(saved)
        }
    }

    fun deleteTrigger(id: String) = mutate(id) { api ->
        api.deleteTrigger(id)
        notice("team_deleted")
        back()
    }

    fun triggerAction(id: String, action: String) = mutate(id) { api ->
        api.triggerAction(id, action)
    }

    fun saveEngine(engine: TeamEngine, isNew: Boolean, onDone: (String) -> Unit) {
        withApi { api ->
            val saved = if (isNew) api.createEngine(engine) else api.updateEngine(engine)
            notice("team_saved")
            load(quiet = true)
            onDone(saved.id.ifBlank { engine.id })
        }
    }

    fun deleteEngine(id: String) = mutate(id) { api ->
        api.deleteEngine(id)
        notice("team_deleted")
        back()
    }

    fun connectApp(
        id: String,
        token: String?,
        url: String?,
        onOAuthUrl: (String) -> Unit,
    ) = mutate(id) { api ->
        val oauthUrl = api.connectApp(id, token, url)
        if (oauthUrl != null) onOAuthUrl(oauthUrl)
        else notice("team_connected_app")
    }

    fun disconnectApp(id: String) = mutate(id) { api ->
        api.disconnectApp(id)
        notice("team_deleted")
    }

    fun decideApproval(id: String, allow: Boolean) = mutate(id) { api ->
        api.decideApproval(id, allow)
    }

    /** Mutation with a per-id busy flag, then a quiet snapshot refresh. */
    private fun mutate(id: String, block: suspend (com.easydev.app.network.TeamApi) -> Unit) {
        _state.update { it.copy(busyIds = it.busyIds + id) }
        withApi { api ->
            try {
                block(api)
                load(quiet = true)
            } finally {
                _state.update { it.copy(busyIds = it.busyIds - id) }
            }
        }
    }

    // ---- search / export / import ------------------------------------------

    fun search(query: String) {
        _state.update { it.copy(searchQuery = query) }
        if (query.isBlank()) {
            _state.update { it.copy(searchHits = null, searching = false) }
            return
        }
        _state.update { it.copy(searching = true) }
        withApi { api ->
            val hits = api.search(query)
            if (_state.value.searchQuery == query) {
                _state.update { it.copy(searchHits = hits, searching = false) }
            }
        }
    }

    fun exportTeam(onText: (String) -> Unit) {
        withApi { api ->
            val text = api.exportTeam()
            _state.update { it.copy(exportText = text) }
            onText(text)
        }
    }

    fun importTeam(raw: String) {
        if (raw.isBlank()) return
        withApi { api ->
            api.importTeam(raw)
            notice("team_imported")
            load(quiet = true)
        }
    }

    // ---- memory / computer --------------------------------------------------

    fun loadMemory(botId: String) {
        _state.update { it.copy(memoryLoading = true, memoryText = null) }
        withApi { api ->
            val text = api.botMemory(botId)
            _state.update { it.copy(memoryText = text, memoryLoading = false) }
        }
    }

    fun saveMemory(botId: String, text: String) {
        withApi { api ->
            api.saveBotMemory(botId, text)
            _state.update { it.copy(memoryText = text) }
            notice("team_saved")
        }
    }

    fun clearMemory(botId: String) {
        withApi { api ->
            api.clearBotMemory(botId)
            _state.update { it.copy(memoryText = "") }
            notice("team_deleted")
        }
    }

    fun loadComputer(botId: String, path: String = "") {
        _state.update { it.copy(computerLoading = true) }
        withApi { api ->
            val computer = api.computer(botId, path)
            _state.update { it.copy(computer = computer, computerLoading = false) }
        }
    }

    fun runTerminal(botId: String, command: String) {
        val cmd = command.trim()
        if (cmd.isEmpty() || _state.value.terminalBusy) return
        _state.update {
            it.copy(terminalBusy = true, terminalLog = it.terminalLog + "$ $cmd")
        }
        withApi { api ->
            try {
                val result = api.computerTerminal(botId, cmd)
                val lines = mutableListOf<String>()
                if (result.requiresApproval) {
                    lines += Strings.t(lang(), "team_approval_needed_terminal")
                    load(quiet = true)
                }
                if (result.stdout.isNotBlank()) lines += result.stdout.trimEnd()
                if (result.stderr.isNotBlank()) lines += result.stderr.trimEnd()
                result.exitCode?.let { code -> if (code != 0) lines += "[exit $code]" }
                if (lines.isEmpty()) lines += "[ok]"
                _state.update { it.copy(terminalLog = it.terminalLog + lines) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(terminalLog = it.terminalLog + (e.message ?: "Error"))
                }
            } finally {
                _state.update { it.copy(terminalBusy = false) }
            }
        }
    }
}

/** Team workspace: contacts, channels, triggers, approvals, engines, apps. */
@Composable
fun TeamScreen(state: UiState, vm: AppViewModel) {
    val lang = state.settings.language
    val teamVm: TeamViewModel = viewModel(
        key = "team",
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                TeamViewModel(vm) as T
        },
    )
    val team by teamVm.state.collectAsState()
    val route = team.route

    LaunchedEffect(Unit) { teamVm.load() }
    // Gentle polling so approvals / replies from triggers show up live.
    LaunchedEffect(route.kind, route.id) {
        while (true) {
            delay(20_000)
            when (route.kind) {
                "home" -> teamVm.load(quiet = true)
                "botChat", "channelChat" -> teamVm.loadMessages(quiet = true)
            }
        }
    }
    BackHandler(enabled = route.kind != "home") { teamVm.back() }

    Column(modifier = Modifier.fillMaxSize()) {
        team.error?.let { error ->
            ErrorBanner(
                error,
                lang = lang,
                onDismiss = { teamVm.clearError() },
                retryLabel = Strings.t(lang, "retry"),
                onRetry = { teamVm.clearError(); teamVm.load() },
            )
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (route.kind) {
                "botChat" -> TeamChat(
                    lang, team, teamVm,
                    title = team.snapshot.bots.firstOrNull { it.id == route.id }?.name
                        ?: Strings.t(lang, "team_bot"),
                    subtitle = team.snapshot.bots.firstOrNull { it.id == route.id }
                        ?.let { it.model.ifBlank { it.status } } ?: "",
                    icon = team.snapshot.bots.firstOrNull { it.id == route.id }?.emoji ?: "bot",
                    colorHex = team.snapshot.bots.firstOrNull { it.id == route.id }?.color ?: "",
                    onProfile = { route.id?.let { teamVm.go(TeamRoute.botProfile(it)) } },
                )
                "channelChat" -> TeamChat(
                    lang, team, teamVm,
                    title = team.snapshot.channels.firstOrNull { it.id == route.id }?.name
                        ?: Strings.t(lang, "team_channel"),
                    subtitle = team.snapshot.channels.firstOrNull { it.id == route.id }
                        ?.let { "${it.memberIds.size} ${Strings.t(lang, "team_members_count")}" }
                        ?: "",
                    icon = team.snapshot.channels.firstOrNull { it.id == route.id }?.emoji?.ifBlank { "hash" } ?: "hash",
                    colorHex = "",
                    onProfile = { route.id?.let { teamVm.go(TeamRoute.channelEdit(it)) } },
                )
                "botProfile" -> TeamBotProfile(lang, team, teamVm, route.id)
                "channelEdit" -> TeamChannelEdit(lang, team, teamVm, route.id)
                "triggerEdit" -> TeamTriggerEdit(lang, team, teamVm, route.id)
                "engineEdit" -> TeamEngineEdit(lang, team, teamVm, route.id)
                "computer" -> route.id?.let { TeamComputerScreen(lang, team, teamVm, it) }
                "memory" -> route.id?.let { TeamMemoryScreen(lang, team, teamVm, it) }
                else -> TeamHome(lang, team, teamVm)
            }
        }
    }
}

// ---- home -------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TeamHome(lang: String, team: TeamUiState, vm: TeamViewModel) {
    val snap = team.snapshot
    val pending = snap.approvals.count { it.pending }
    var query by remember { mutableStateOf(team.searchQuery) }

    LaunchedEffect(query) {
        delay(400)
        if (query != team.searchQuery) vm.search(query)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    Strings.t(lang, "team"),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    Strings.t(lang, "team_hint"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { vm.load() }) {
                Icon(Icons.Filled.Refresh, contentDescription = Strings.t(lang, "refresh"))
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = if (query.isNotEmpty()) {
                {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Filled.Close, contentDescription = Strings.t(lang, "close"))
                    }
                }
            } else null,
            placeholder = { Text(Strings.t(lang, "team_search")) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )

        if (query.isNotBlank()) {
            TeamSearchResults(lang, team, vm)
            return@Column
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            val tabs = listOf(
                "contacts" to Strings.t(lang, "team_contacts"),
                "channels" to Strings.t(lang, "team_channels"),
                "triggers" to Strings.t(lang, "team_triggers"),
                "approvals" to Strings.t(lang, "team_approvals") +
                    if (pending > 0) " ($pending)" else "",
                "more" to Strings.t(lang, "team_engines") + " · " + Strings.t(lang, "team_apps"),
            )
            tabs.forEach { (key, label) ->
                FilterChip(
                    selected = team.tab == key,
                    onClick = { vm.setTab(key) },
                    label = { Text(label, maxLines = 1) },
                )
            }
        }

        if (team.loading && snap.bots.isEmpty() && snap.channels.isEmpty()) {
            LoadingState(Strings.t(lang, "loading"))
            return@Column
        }

        when (team.tab) {
            "channels" -> TeamChannelList(lang, team, vm)
            "triggers" -> TeamTriggerList(lang, team, vm)
            "approvals" -> TeamApprovalList(lang, team, vm)
            "more" -> TeamMore(lang, team, vm)
            else -> TeamContactList(lang, team, vm, pending)
        }
    }
}

@Composable
private fun TeamSearchResults(lang: String, team: TeamUiState, vm: TeamViewModel) {
    val hits = team.searchHits
    when {
        team.searching && hits == null -> LoadingState(Strings.t(lang, "loading"))
        hits.isNullOrEmpty() -> EmptyState(Strings.t(lang, "team_search_empty"))
        else -> LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(hits, key = { i, it -> i.toString() + ":" + it.kind + ":" + it.id }) { _, hit ->
                TeamCard(onClick = {
                    when {
                        hit.kind == "bot" || hit.botId.isNotBlank() ->
                            vm.openBotChat(hit.botId.ifBlank { hit.id })
                        hit.kind == "channel" || hit.channelId.isNotBlank() ->
                            vm.openChannelChat(hit.channelId.ifBlank { hit.id })
                        hit.kind == "trigger" -> vm.go(TeamRoute.triggerEdit(hit.id))
                    }
                }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusChip(hit.kind)
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(hit.title, fontWeight = FontWeight.Bold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            if (hit.snippet.isNotBlank()) {
                                Text(
                                    hit.snippet, maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun TeamContactList(lang: String, team: TeamUiState, vm: TeamViewModel, pending: Int) {
    val bots = team.snapshot.bots
        .filter { team.showHidden || !it.hidden }
        .sortedWith(
            compareByDescending<TeamBot> { it.pinned }
                .thenByDescending { it.updatedAt }
                .thenBy { it.name.lowercase() }
        )
    val hiddenCount = team.snapshot.bots.count { it.hidden }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (pending > 0) {
            item {
                TeamCard(onClick = { vm.setTab("approvals") }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GlyphIcon(Glyph.CHECKLIST, size = 20.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "${Strings.t(lang, "team_approvals")}: $pending",
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        StatusChip("$pending", filled = true)
                    }
                }
            }
        }
        item {
            Button(
                onClick = { vm.go(TeamRoute.botProfile(null)) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(Strings.t(lang, "team_new_bot"))
            }
        }
        if (bots.isEmpty()) {
            item { EmptyState(Strings.t(lang, "team_no_bots")) }
        }
        itemsIndexed(bots, key = { i, it -> i.toString() + ":" + it.id }) { _, bot ->
            BotRow(lang, bot, vm)
        }
        if (hiddenCount > 0) {
            item {
                TextButton(onClick = { vm.setShowHidden(!team.showHidden) }) {
                    Text(
                        Strings.t(lang, "team_show_hidden") + " ($hiddenCount)",
                    )
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun BotRow(lang: String, bot: TeamBot, vm: TeamViewModel) {
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    TeamCard(onClick = { vm.openBotChat(bot.id) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TeamAvatar(bot.emoji, bot.name, bot.color)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        bot.name, fontWeight = FontWeight.Bold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (bot.pinned) {
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            Icons.Filled.Star, contentDescription = Strings.t(lang, "team_pin"),
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (bot.hidden) {
                        Spacer(Modifier.width(6.dp))
                        StatusChip(Strings.t(lang, "team_hidden"))
                    }
                }
                val sub = bot.lastMessage.ifBlank { bot.description }
                    .ifBlank { bot.personality }.ifBlank { bot.model }
                if (sub.isNotBlank()) {
                    Text(
                        sub, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (bot.unread > 0) {
                StatusChip("${bot.unread}", filled = true)
                Spacer(Modifier.width(4.dp))
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = Strings.t(lang, "team_edit"))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(Strings.t(lang, "team_profile")) },
                        onClick = { menu = false; vm.go(TeamRoute.botProfile(bot.id)) },
                    )
                    DropdownMenuItem(
                        text = { Text(Strings.t(lang, "team_duplicate")) },
                        onClick = { menu = false; vm.duplicateBot(bot.id) },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                Strings.t(
                                    lang,
                                    if (bot.pinned) "team_unpin" else "team_pin",
                                )
                            )
                        },
                        onClick = { menu = false; vm.toggleBotFlag(bot, "pinned") },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                Strings.t(
                                    lang,
                                    if (bot.hidden) "team_unhide" else "team_hide",
                                )
                            )
                        },
                        onClick = { menu = false; vm.toggleBotFlag(bot, "hidden") },
                    )
                    DropdownMenuItem(
                        text = { Text(Strings.t(lang, "delete")) },
                        onClick = { menu = false; confirmDelete = true },
                    )
                }
            }
        }
    }
    if (confirmDelete) {
        TeamConfirmDelete(lang, bot.name, onDismiss = { confirmDelete = false }) {
            confirmDelete = false
            vm.deleteBot(bot.id)
        }
    }
}

@Composable
private fun TeamChannelList(lang: String, team: TeamUiState, vm: TeamViewModel) {
    val channels = team.snapshot.channels
        .filter { team.showHidden || !it.hidden }
        .sortedWith(
            compareByDescending<TeamChannel> { it.pinned }
                .thenByDescending { it.updatedAt }
                .thenBy { it.name.lowercase() }
        )
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Button(
                onClick = { vm.go(TeamRoute.channelEdit(null)) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(Strings.t(lang, "team_new_channel"))
            }
        }
        if (channels.isEmpty()) item { EmptyState(Strings.t(lang, "team_no_channels")) }
        itemsIndexed(channels, key = { i, it -> i.toString() + ":" + it.id }) { _, channel ->
            TeamCard(onClick = { vm.openChannelChat(channel.id) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TeamAvatar(channel.emoji.ifBlank { "hash" }, channel.name, "")
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(channel.name, fontWeight = FontWeight.Bold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        val sub = channel.lastMessage.ifBlank { channel.description }
                            .ifBlank {
                                "${channel.memberIds.size} " +
                                    Strings.t(lang, "team_members_count")
                            }
                        Text(
                            sub, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (channel.unread > 0) StatusChip("${channel.unread}", filled = true)
                    IconButton(onClick = { vm.go(TeamRoute.channelEdit(channel.id)) }) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = Strings.t(lang, "team_edit"),
                        )
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun TeamTriggerList(lang: String, team: TeamUiState, vm: TeamViewModel) {
    val triggers = team.snapshot.triggers
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Button(
                onClick = { vm.go(TeamRoute.triggerEdit(null)) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(Strings.t(lang, "team_new_trigger"))
            }
        }
        if (triggers.isEmpty()) item { EmptyState(Strings.t(lang, "team_no_triggers")) }
        itemsIndexed(triggers, key = { i, it -> i.toString() + ":" + it.id }) { _, trigger ->
            val botName = team.snapshot.bots.firstOrNull { it.id == trigger.botId }?.name
            TeamCard(onClick = { vm.go(TeamRoute.triggerEdit(trigger.id)) }) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GlyphIcon(Glyph.BOLT, size = 18.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            trigger.name, fontWeight = FontWeight.Bold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        StatusChip(
                            Strings.t(
                                lang,
                                if (trigger.paused) "team_paused" else "team_active",
                            ),
                            filled = !trigger.paused,
                        )
                    }
                    val meta = listOf(
                        trigger.kind,
                        trigger.schedule,
                        botName ?: "",
                    ).filter { it.isNotBlank() }.joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(
                            meta, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (trigger.prompt.isNotBlank()) {
                        Text(
                            trigger.prompt, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmallOutlinedButton(
                            Strings.t(lang, "team_run_now"),
                            onClick = { vm.triggerAction(trigger.id, "run") },
                            enabled = trigger.id !in team.busyIds,
                        )
                        SmallOutlinedButton(
                            Strings.t(
                                lang,
                                if (trigger.paused) "team_resume" else "team_pause",
                            ),
                            onClick = {
                                vm.triggerAction(
                                    trigger.id,
                                    if (trigger.paused) "resume" else "pause",
                                )
                            },
                            enabled = trigger.id !in team.busyIds,
                        )
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
internal fun TeamApprovalCard(
    lang: String,
    approval: TeamApproval,
    busy: Boolean,
    botName: String = "",
    onDecide: (Boolean) -> Unit,
) {
    TeamCard(onClick = null) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlyphIcon(Glyph.CHECKLIST, size = 18.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    listOf(
                        approval.botName.ifBlank { botName },
                        Strings.t(lang, "team_approval_from"),
                    ).filter { it.isNotBlank() }.joinToString(" "),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (approval.createdAt > 0) {
                    Text(
                        teamTime(approval.createdAt),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (approval.title.isNotBlank()) Text(approval.title)
            if (approval.action.isNotBlank()) StatusChip(approval.action)
            if (approval.detail.isNotBlank()) {
                Surface(
                    color = CodeBg, shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        approval.detail,
                        color = CodeText, fontFamily = JetBrainsMono,
                        fontSize = 12.sp, lineHeight = 17.sp,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
            if (approval.pending) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onDecide(false) },
                        enabled = !busy,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Icon(
                            Icons.Filled.Close, contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            Strings.t(lang, "team_deny"),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Button(
                        onClick = { onDecide(true) },
                        enabled = !busy,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Icon(
                            Icons.Filled.Check, contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(Strings.t(lang, "team_allow"))
                    }
                }
            } else {
                StatusChip(approval.status)
            }
        }
    }
}

@Composable
private fun TeamApprovalList(lang: String, team: TeamUiState, vm: TeamViewModel) {
    val approvals = team.snapshot.approvals
        .sortedWith(
            compareByDescending<TeamApproval> { it.pending }
                .thenByDescending { it.createdAt }
        )
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (approvals.isEmpty()) item { EmptyState(Strings.t(lang, "team_no_approvals")) }
        itemsIndexed(approvals, key = { i, it -> i.toString() + ":" + it.id }) { _, approval ->
            TeamApprovalCard(
                lang, approval,
                busy = approval.id in team.busyIds,
                botName = team.snapshot.bots
                    .firstOrNull { it.id == approval.botId }?.name ?: "",
                onDecide = { allow -> vm.decideApproval(approval.id, allow) },
            )
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

// ---- chat -------------------------------------------------------------------

@Composable
private fun TeamChat(
    lang: String,
    team: TeamUiState,
    vm: TeamViewModel,
    title: String,
    subtitle: String,
    icon: String,
    colorHex: String,
    onProfile: () -> Unit,
) {
    var draft by rememberSaveable(team.route.kind, team.route.id) { mutableStateOf("") }
    val listState = rememberLazyListState()
    val pendingApprovals = team.snapshot.approvals.filter {
        it.pending && (team.route.kind != "botChat" || it.botId == team.route.id)
    }

    LaunchedEffect(team.messages.size, team.sending) {
        val count = team.messages.size + pendingApprovals.size
        if (count > 0) listState.animateScrollToItem(count - 1)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            IconButton(onClick = { vm.back() }) {
                Icon(Icons.Filled.ArrowBack, contentDescription = Strings.t(lang, "close"))
            }
            TeamAvatar(icon, title, colorHex, size = 36)
            Spacer(Modifier.width(10.dp))
            Column(
                modifier = Modifier.weight(1f).clickable { onProfile() },
            ) {
                Text(title, fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) {
                    Text(
                        subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = { vm.loadMessages() }) {
                Icon(Icons.Filled.Refresh, contentDescription = Strings.t(lang, "refresh"))
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                team.messagesLoading && team.messages.isEmpty() ->
                    LoadingState(Strings.t(lang, "loading"))
                team.messages.isEmpty() && pendingApprovals.isEmpty() ->
                    EmptyState(Strings.t(lang, "team_no_messages"))
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(team.messages, key = { i, it -> i.toString() + ":" + it.id }) { _, msg ->
                        TeamBubble(lang, msg, onSpeak = { vm.speak(msg.content) })
                    }
                    itemsIndexed(pendingApprovals, key = { i, it -> "approval-$i:" + it.id }) { _, approval ->
                        TeamApprovalCard(
                            lang, approval,
                            busy = approval.id in team.busyIds,
                            botName = team.snapshot.bots
                                .firstOrNull { it.id == approval.botId }?.name ?: "",
                            onDecide = { allow -> vm.decideApproval(approval.id, allow) },
                        )
                    }
                    if (team.sending) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp), strokeWidth = 2.dp,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    Strings.t(lang, "team_sending"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    item { Spacer(Modifier.height(8.dp)) }
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text(Strings.t(lang, "team_message_hint")) },
                modifier = Modifier.weight(1f),
                maxLines = 5,
            )
            Button(
                onClick = {
                    vm.send(draft)
                    draft = ""
                },
                enabled = draft.isNotBlank() && !team.sending,
                modifier = Modifier.heightIn(min = 52.dp),
            ) {
                Icon(Icons.Filled.Send, contentDescription = Strings.t(lang, "send"),
                    modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun TeamBubble(lang: String, msg: TeamMessage, onSpeak: () -> Unit) {
    val mine = msg.role == "user"
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            color = if (mine) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (!mine && msg.authorName.isNotBlank()) {
                    Text(
                        msg.authorName,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (msg.role == "system") {
                    Text(
                        msg.content,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    MarkdownText(msg.content, lang)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (msg.createdAt > 0) {
                        Text(
                            teamTime(msg.createdAt),
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!mine && msg.content.isNotBlank()) {
                        IconButton(
                            onClick = onSpeak,
                            modifier = Modifier.size(28.dp),
                        ) {
                            GlyphIcon(
                                Glyph.VOLUME, size = 15.dp,
                                description = Strings.t(lang, "team_speak"),
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---- shared pieces ------------------------------------------------------------

@Composable
internal fun TeamCard(onClick: (() -> Unit)?, content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(6.dp),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
    ) {
        Box(modifier = Modifier.padding(14.dp)) { content() }
    }
}

/**
 * Team avatar: a line glyph (see [teamIconGlyph]) on a quiet tinted tile —
 * same rounded-square shape as the web Team list. The stored value is an
 * icon key; legacy emoji values map to a glyph and never render as emoji.
 * A single typed letter still shows as an initial.
 */
@Composable
internal fun TeamAvatar(icon: String, name: String, colorHex: String, size: Int = 44) {
    val parsed = remember(colorHex) {
        runCatching { Color(android.graphics.Color.parseColor(colorHex)) }.getOrNull()
    }
    val bg = parsed?.copy(alpha = 0.16f) ?: MaterialTheme.colorScheme.primaryContainer
    val tint = parsed ?: MaterialTheme.colorScheme.onPrimaryContainer
    val initial = icon.trim().takeIf { it.length == 1 && it[0].isLetterOrDigit() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(size.dp)
            .background(bg, RoundedCornerShape((size * 0.3f).dp)),
    ) {
        if (initial != null) {
            Text(
                initial.uppercase(),
                fontSize = (size * 0.42f).sp,
                fontWeight = FontWeight.Bold,
                color = tint,
            )
        } else {
            GlyphIcon(
                teamIconGlyph(icon.ifBlank { "bot" }),
                size = (size * 0.52f).dp,
                tint = tint,
            )
        }
    }
}

@Composable
internal fun TeamConfirmDelete(
    lang: String,
    name: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(Strings.t(lang, "team_delete_confirm")) },
        text = { Text(name) },
        confirmButton = {
            Button(onClick = onConfirm) { Text(Strings.t(lang, "delete")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(Strings.t(lang, "cancel")) }
        },
    )
}

@Composable
internal fun TeamTopBar(lang: String, title: String, onBack: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.Filled.ArrowBack, contentDescription = Strings.t(lang, "close"))
        }
        Text(
            title, style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold, maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal fun teamTime(epoch: Long): String {
    val millis = if (epoch < 10_000_000_000L) epoch * 1000 else epoch
    val now = System.currentTimeMillis()
    val pattern = if (now - millis < 24 * 60 * 60 * 1000L) "HH:mm" else "MM-dd HH:mm"
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(millis))
}
