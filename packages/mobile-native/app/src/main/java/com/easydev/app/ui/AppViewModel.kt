package com.easydev.app.ui

import android.app.Application
import android.net.Uri
import android.util.Base64
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.easydev.app.data.AgentInfo
import com.easydev.app.data.CatalogItem
import com.easydev.app.data.OfflineAssetStore
import com.easydev.app.data.AppSettings
import com.easydev.app.data.ChatMessage
import com.easydev.app.data.ModelInfo
import com.easydev.app.CrashHandler
import com.easydev.app.data.MsgRole
import com.easydev.app.data.MessageAttachment
import com.easydev.app.data.OfflineCache
import com.easydev.app.data.ChatTarget
import com.easydev.app.data.PermissionRequest
import com.easydev.app.data.Screen
import com.easydev.app.data.ServerProfile
import com.easydev.app.data.SessionInfo
import com.easydev.app.data.Store
import com.easydev.app.data.TodoItem
import com.easydev.app.domain.Backoff
import com.easydev.app.domain.CompanionDefaults
import com.easydev.app.domain.CompanionServer
import com.easydev.app.domain.AttachmentKind
import com.easydev.app.domain.MediaUploadResult
import com.easydev.app.domain.ProviderStatus
import com.easydev.app.domain.QrImport
import com.easydev.app.domain.Urls
import com.easydev.app.domain.Zen
import com.easydev.app.domain.ZenApiKey
import com.easydev.app.domain.ZenModel
import com.easydev.app.domain.ZenProvider
import com.easydev.app.network.Api
import com.easydev.app.network.ApiException
import com.easydev.app.network.CompanionApi
import com.easydev.app.network.SseEvent
import com.easydev.app.network.TeamApi
import com.easydev.app.network.ZenApi
import com.easydev.app.network.TodoParser
import com.easydev.app.work.MonitorWorker
import com.easydev.app.work.Notifications
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.sse.EventSource
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class UiState(
    val loading: Boolean = true,
    val settings: AppSettings = AppSettings(),
    val profiles: List<ServerProfile> = emptyList(),
    val activeProfile: ServerProfile? = null,
    val screen: Screen = Screen.AUTH,
    /** Which conversation the one chat shows (not a user mode). */
    val target: ChatTarget = ChatTarget.ASSISTANT,
    /** /run command waiting for the in-chat approval card. */
    val pendingRunCommand: String? = null,
    /** Text shared into the app, prefilled into the composer once. */
    val sharedDraft: String? = null,
    val connected: Boolean = false,
    val serverVersion: String? = null,
    val error: String? = null,
    val notice: String? = null,
    val busy: Boolean = false,
    val sessions: List<SessionInfo> = emptyList(),
    val aliases: Map<String, String> = emptyMap(),
    val currentSessionId: String? = null,
    val messages: List<ChatMessage> = emptyList(),
    val agents: List<AgentInfo> = emptyList(),
    val models: List<ModelInfo> = emptyList(),
    val defaultModel: String = "",
    val sending: Boolean = false,
    val todos: List<TodoItem> = emptyList(),
    val permissions: List<PermissionRequest> = emptyList(),
    val files: List<String> = emptyList(),
    val filesLoading: Boolean = false,
    val fileContentPath: String? = null,
    val fileContent: String? = null,
    val diff: String? = null,
    val terminalLog: List<String> = emptyList(),
    val terminalBusy: Boolean = false,
    val terminalCwd: String = "~",
    val gitOutput: String = "",
    val gitBusy: Boolean = false,
    val shareUrl: String? = null,
    val statsText: String? = null,
    val unlocked: Boolean = true,
    val mode: String = "companion", // companion | direct
    val companionUrl: String = CompanionDefaults.DEFAULT_URL,
    val accountEmail: String? = null,
    val accountName: String? = null,
    val companionServers: List<CompanionServer> = emptyList(),
    val companionServerId: Long? = null,
    val providerKeys: Map<String, String> = emptyMap(),
    /** Showing cached sessions/messages because the server is unreachable. */
    val offline: Boolean = false,
    /** SSE stream dropped; auto-reconnect with backoff is in progress. */
    val reconnecting: Boolean = false,
    val reconnectAttempt: Int = 0,
    /** Stack trace recorded by the global crash handler on a previous run. */
    val lastCrash: String? = null,
    // ---- Zen (Assistant mode) ----
    val zenProviders: List<ZenProvider> = Zen.KNOWN_PROVIDERS,
    val zenModels: List<ZenModel> = emptyList(),
    val zenMessages: List<ChatMessage> = emptyList(),
    val zenSending: Boolean = false,
    val zenBusy: Boolean = false,
    val zenValidatingProvider: String? = null,
    val zenUsage: String? = null,
    val zenApiKeys: List<ZenApiKey> = emptyList(),
    /** Secret of a just-created Zen API key (shown once). */
    val newZenApiKeySecret: String? = null,
    val pendingAttachments: List<PendingAttachment> = emptyList(),
    val uploadingAttachment: Boolean = false,
    val codingAttachments: List<PendingAttachment> = emptyList(),
    val uploadingCodingAttachment: Boolean = false,
    // ---- Agents & tools catalogue ----
    val toolsTab: String = "agents", // agents | tools | mcp | skills | commands
    val catalogLoading: Boolean = false,
    val catalogNote: String? = null,
    val toolItems: List<CatalogItem> = emptyList(),
    val mcpItems: List<CatalogItem> = emptyList(),
    val skillItems: List<CatalogItem> = emptyList(),
    val commandItems: List<CatalogItem> = emptyList(),
    // ---- Media studio ----
    val mediaBusy: Boolean = false,
    val mediaImageBase64: String? = null,
    val mediaImageUrl: String? = null,
    val mediaResultText: String? = null,
    val mediaResultTitle: String? = null,
    // ---- Offline assets ----
    val offlineBusy: Boolean = false,
    val offlineStatuses: List<OfflineAssetStore.AssetStatus> = emptyList(),
) {
    val coding: Boolean get() = target == ChatTarget.CODING
    val zenModel: ZenModel? get() = Zen.defaultModel(zenModels, settings.zenModel)
    val currentSession: SessionInfo? get() = sessions.firstOrNull { it.id == currentSessionId }
    fun titleOf(session: SessionInfo): String = aliases[session.id] ?: session.title
}

/** A file picked/recorded for the next assistant message. */
data class PendingAttachment(
    val id: String,
    val name: String,
    val kind: AttachmentKind,
    val mime: String,
    val uri: Uri? = null,
    val file: File? = null,
    val sizeBytes: Long = 0,
    val uploaded: MediaUploadResult? = null,
    val dataUri: String? = null,
    val error: String? = null,
    val uploading: Boolean = false,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)
    private val offlineCache = OfflineCache(app)

    /** Cache scope: per server profile (+ account in companion mode). */
    private fun cacheScope(): String? {
        val profile = _state.value.activeProfile ?: return null
        val account = if (_state.value.mode == "companion") {
            "|" + (_state.value.accountEmail ?: "")
        } else ""
        return "${profile.id}|${profile.url}$account"
    }

    private suspend fun persistSessions(sessions: List<SessionInfo>) {
        cacheScope()?.let { offlineCache.saveSessions(it, sessions) }
    }

    private suspend fun persistMessages(sessionId: String, messages: List<ChatMessage>) {
        cacheScope()?.let { offlineCache.saveMessages(it, sessionId, messages) }
    }
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var api: Api? = null
    private var eventSource: EventSource? = null
    private var eventsJob: Job? = null
    private var permissionPollJob: Job? = null
    private var sendJob: Job? = null
    private var streamMessageId: String? = null
    private var lastPrompt: String? = null
    private var lastImageBase64: String? = null
    private var lastImageMime: String = "image/jpeg"

    init {
        viewModelScope.launch {
            val settings = store.settings.first()
            val profiles = store.profiles.first()
            val activeId = store.activeProfileId.first()
            val aliases = store.titleAliases.first()
            val active = profiles.firstOrNull { it.id == activeId } ?: profiles.firstOrNull()
            val mode = store.connectionMode.first()
            val companionSession = store.companionSession.first()
            companionAccessToken = companionSession?.accessToken.orEmpty()
            _state.update {
                it.copy(
                    settings = settings,
                    profiles = profiles,
                    activeProfile = active,
                    aliases = aliases,
                    loading = false,
                    unlocked = !settings.biometricLock,
                    mode = mode,
                    companionUrl = companionSession?.url ?: CompanionDefaults.DEFAULT_URL,
                    accountEmail = companionSession?.email,
                    accountName = companionSession?.name,
                    companionServerId = companionSession?.serverId,
                    target = if (mode == "direct" && active != null) {
                        ChatTarget.CODING
                    } else ChatTarget.ASSISTANT,
                    screen = when {
                        mode == "direct" && active != null -> Screen.CHAT
                        companionSession != null && !settings.connectAiSeen ->
                            Screen.CONNECT_AI
                        companionSession != null -> Screen.CHAT
                        else -> Screen.AUTH
                    },
                )
            }
            _state.update {
                it.copy(lastCrash = CrashHandler.readLastCrash(getApplication()))
            }
            preloadCache(mode, active, companionSession)
            when {
                mode == "companion" && companionSession != null ->
                    restoreCompanion(companionSession)
                mode == "direct" && active != null -> connect(active, silent = true)
                else -> _state.update { it.copy(screen = Screen.AUTH) }
            }
        }
        viewModelScope.launch {
            store.settings.collect { s -> _state.update { it.copy(settings = s) } }
        }
        viewModelScope.launch {
            store.titleAliases.collect { a -> _state.update { it.copy(aliases = a) } }
        }
        viewModelScope.launch {
            store.providerKeys.collect { keys -> _state.update { it.copy(providerKeys = keys) } }
        }
    }

    /**
     * Offline-first start: show cached sessions/messages immediately while
     * the connection is established; live data replaces them on success and
     * they stay on screen (offline mode) when the server is unreachable.
     */
    private suspend fun preloadCache(
        mode: String,
        active: ServerProfile?,
        companionSession: Store.CompanionSession?,
    ) {
        val serverId = companionSession?.serverId
        val scope = when {
            mode == "companion" && companionSession != null && serverId != null ->
                "companion-$serverId|" +
                    CompanionDefaults.proxyBase(companionSession.url, serverId) +
                    "|" + companionSession.email
            mode == "direct" && active != null -> "${active.id}|${active.url}"
            else -> return
        }
        val cached = offlineCache.loadSessions(scope)
        if (cached.isEmpty()) return
        val last = store.lastSessionId.first()
        val target = cached.firstOrNull { it.id == last } ?: cached.first()
        val messages = offlineCache.loadMessages(scope, target.id)
        _state.update {
            if (it.sessions.isNotEmpty()) it else it.copy(
                sessions = cached,
                currentSessionId = target.id,
                messages = messages,
                offline = true,
            )
        }
    }

    /** Retry whatever the visible error most likely came from. */
    fun retryError() {
        val state = _state.value
        _state.update { it.copy(error = null) }
        if (state.target == ChatTarget.ASSISTANT && state.accountEmail != null) {
            loadZen()
            return
        }
        val profile = state.activeProfile
        val sessionId = state.currentSessionId
        when {
            !state.connected && profile != null -> connect(profile)
            sessionId != null -> {
                refreshSessionsAsync()
                openSession(sessionId)
            }
            else -> refreshSessionsAsync()
        }
    }

    fun dismissCrash() {
        CrashHandler.clearLastCrash(getApplication())
        _state.update { it.copy(lastCrash = null) }
    }

    // ---- settings / profiles ---------------------------------------------

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val next = transform(_state.value.settings)
        _state.update { it.copy(settings = next) }
        viewModelScope.launch { store.saveSettings(next) }
    }

    fun setUnlocked() = _state.update { it.copy(unlocked = true) }
    fun clearError() = _state.update { it.copy(error = null) }
    fun clearNotice() = _state.update { it.copy(notice = null) }
    fun go(screen: Screen) = _state.update { it.copy(screen = screen) }

    suspend fun testConnection(url: String, token: String): Result<String?> {
        val normalized = Urls.normalize(url)
            ?: return Result.failure(ApiException(Strings.t(_state.value.settings.language, "invalid_url")))
        return try {
            val health = Api(ServerProfile("test", "test", normalized, token)).health()
            Result.success(health.version)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun saveAndConnect(name: String, url: String, token: String) {
        val normalized = Urls.normalize(url)
        if (normalized == null) {
            _state.update { it.copy(error = Strings.t(it.settings.language, "invalid_url")) }
            return
        }
        val existing = _state.value.profiles.firstOrNull { it.url == normalized }
        val profile = existing?.copy(name = name.ifBlank { existing.name }, token = token)
            ?: ServerProfile(
                id = UUID.randomUUID().toString(),
                name = name.ifBlank { normalized.removePrefix("http://").removePrefix("https://") },
                url = normalized,
                token = token,
            )
        val profiles = (_state.value.profiles.filter { it.id != profile.id } + profile)
        _state.update { it.copy(profiles = profiles, activeProfile = profile) }
        viewModelScope.launch { store.saveProfiles(profiles, profile.id); store.setConnectionMode("direct") }
        _state.update { it.copy(mode = "direct") }
        connect(profile)
    }

    fun importQr(payload: String): Boolean {
        val imported = QrImport.parse(payload) ?: return false
        saveAndConnect(imported.name ?: "", imported.url, imported.token ?: "")
        return true
    }

    fun deleteProfile(profile: ServerProfile) {
        val profiles = _state.value.profiles.filter { it.id != profile.id }
        val active = if (_state.value.activeProfile?.id == profile.id) profiles.firstOrNull()
        else _state.value.activeProfile
        _state.update { it.copy(profiles = profiles, activeProfile = active) }
        viewModelScope.launch { store.saveProfiles(profiles, active?.id) }
        if (active != null && active.id != profile.id) connect(active)
        if (profiles.isEmpty()) disconnect()
    }

    fun selectProfile(profile: ServerProfile) {
        _state.update { it.copy(activeProfile = profile) }
        viewModelScope.launch { store.setActiveProfile(profile.id) }
        connect(profile)
    }

    fun disconnect() {
        stopEvents()
        api = null
        _state.update {
            it.copy(connected = false, offline = false, reconnecting = false,
                screen = when {
                    it.accountEmail != null && it.target == ChatTarget.ASSISTANT ->
                        Screen.CHAT
                    it.accountEmail != null -> Screen.SETTINGS
                    it.mode == "companion" -> Screen.AUTH
                    else -> Screen.CONNECT
                },
                sessions = emptyList(),
                messages = emptyList(), currentSessionId = null, permissions = emptyList())
        }
    }

    // ---- companion account -------------------------------------------------

    private var refreshJob: Job? = null

    /** Latest companion access token, read synchronously by ZenApi's provider. */
    @Volatile
    private var companionAccessToken: String = ""

    @Volatile
    private var lastTokenExpiresInSeconds: Long = 3600

    /** Serializes refresh-token rotation (401 retries + scheduled refresh). */
    private val tokenRefreshMutex = Mutex()

    fun showDirectMode() {
        _state.update { it.copy(mode = "direct", screen = Screen.CONNECT) }
        viewModelScope.launch { store.setConnectionMode("direct") }
    }

    fun showCompanionMode() {
        _state.update { it.copy(mode = "companion", screen = Screen.AUTH) }
        viewModelScope.launch { store.setConnectionMode("companion") }
    }

    fun login(companionUrl: String, email: String, password: String) =
        authenticate(companionUrl, email, password, null, register = false)

    fun register(companionUrl: String, email: String, password: String, name: String?) =
        authenticate(companionUrl, email, password, name, register = true)

    private fun authenticate(
        companionUrl: String,
        email: String,
        password: String,
        name: String?,
        register: Boolean,
    ) {
        val lang = _state.value.settings.language
        if (!CompanionDefaults.isValidEmail(email)) {
            _state.update { it.copy(error = Strings.t(lang, "invalid_email")) }
            return
        }
        if (password.length < 8) {
            _state.update { it.copy(error = Strings.t(lang, "password_short")) }
            return
        }
        val base = Urls.normalize(companionUrl) ?: CompanionDefaults.DEFAULT_URL
        _state.update { it.copy(busy = true, error = null, companionUrl = base) }
        viewModelScope.launch {
            try {
                val companion = CompanionApi(base)
                val tokens = if (register) {
                    companion.register(email, password, name)
                } else {
                    companion.login(email, password)
                }
                onAuthenticated(base, tokens, email.trim())
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = e.message, screen = Screen.AUTH) }
            }
        }
    }


    fun showGoogleNotConfigured() {
        _state.update {
            it.copy(notice = Strings.t(it.settings.language, "google_disabled"))
        }
    }

    fun showGoogleError(message: String) {
        _state.update {
            it.copy(error = "${Strings.t(it.settings.language, "google_failed")}: $message")
        }
    }

    /** Continue with Google: exchange the Credential Manager ID token. */
    fun googleLogin(companionUrl: String, idToken: String) {
        val base = Urls.normalize(companionUrl) ?: CompanionDefaults.DEFAULT_URL
        _state.update { it.copy(busy = true, error = null, companionUrl = base) }
        viewModelScope.launch {
            try {
                val tokens = CompanionApi(base).loginWithGoogle(idToken)
                onAuthenticated(base, tokens, tokens.user.email)
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = e.message, screen = Screen.AUTH) }
            }
        }
    }

    /** Browser OAuth return (easydev://auth?code=...): exchange for session. */
    fun googleBrowserLogin(code: String) {
        val base = _state.value.companionUrl
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val tokens = CompanionApi(base).exchangeOAuthCode(code)
                onAuthenticated(base, tokens, tokens.user.email)
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = e.message, screen = Screen.AUTH) }
            }
        }
    }

    /**
     * Shared post-login path (email + Google): persist the session, then
     * onboarding — Connect AI (skippable) the first time, straight to the
     * Assistant chat after that. Coding servers load in the background so
     * Assistant mode works with zero setup even with no coding server.
     */
    private suspend fun onAuthenticated(
        base: String,
        tokens: com.easydev.app.domain.AuthTokens,
        fallbackEmail: String,
    ) {
        val previous = store.companionSession.first()
        val switchingAccount = previous != null &&
            !previous.email.equals(tokens.user.email.ifBlank { fallbackEmail }, ignoreCase = true)
        if (switchingAccount) {
            // New account must never see the previous account's sessions,
            // messages, assistant chat or cached data.
            stopEvents()
            api = null
            offlineCache.clearAll()
            store.clearAccountLocalState()
            _state.update {
                it.copy(
                    connected = false, offline = false, reconnecting = false,
                    sessions = emptyList(), messages = emptyList(),
                    currentSessionId = null, permissions = emptyList(),
                    aliases = emptyMap(), companionServers = emptyList(),
                    companionServerId = null, zenMessages = emptyList(),
                    zenUsage = null, zenApiKeys = emptyList(),
                    pendingAttachments = emptyList(), terminalLog = emptyList(),
                    terminalCwd = "~",
                )
            }
        }
        val session = Store.CompanionSession(
            url = base,
            email = tokens.user.email.ifBlank { fallbackEmail },
            name = tokens.user.name,
            accessToken = tokens.accessToken,
            refreshToken = tokens.refreshToken,
            serverId = previous?.takeIf { it.email == tokens.user.email }?.serverId,
        )
        store.saveCompanionSession(session)
        companionAccessToken = session.accessToken
        lastTokenExpiresInSeconds = tokens.expiresInSeconds
        store.setConnectionMode("companion")
        _state.update {
            it.copy(
                mode = "companion", accountEmail = session.email,
                accountName = session.name, companionUrl = base, busy = false,
                target = ChatTarget.ASSISTANT,
                screen = if (!it.settings.connectAiSeen) {
                    Screen.CONNECT_AI
                } else Screen.CHAT,
            )
        }
        scheduleRefresh(tokens.expiresInSeconds)
        loadZen()
        viewModelScope.launch {
            runCatching {
                loadCompanionServers(session, navigate = _state.value.target == ChatTarget.CODING)
            }
        }
    }

    private suspend fun restoreCompanion(session: Store.CompanionSession) {
        _state.update { it.copy(busy = true, error = null) }
        try {
            // Validate the token against /servers; Assistant opens either way
            // once we know the session is alive (coding server is optional).
            loadCompanionServers(session, navigate = _state.value.target == ChatTarget.CODING)
            _state.update {
                it.copy(
                    busy = false,
                    screen = if (!it.settings.connectAiSeen) {
                        Screen.CONNECT_AI
                    } else Screen.CHAT,
                )
            }
            loadZen()
        } catch (e: Exception) {
            // Access token may have expired: try one refresh, then ask to log in.
            val refreshed = runCatching {
                CompanionApi(session.url).refresh(session.refreshToken)
            }.getOrNull()
            if (refreshed != null) {
                val next = session.copy(
                    accessToken = refreshed.accessToken,
                    refreshToken = refreshed.refreshToken,
                )
                store.saveCompanionSession(next)
                companionAccessToken = next.accessToken
                lastTokenExpiresInSeconds = refreshed.expiresInSeconds
                scheduleRefresh(refreshed.expiresInSeconds)
                runCatching {
                    loadCompanionServers(next, navigate = _state.value.target == ChatTarget.CODING)
                }.onSuccess {
                    _state.update {
                        it.copy(
                            busy = false,
                            screen = if (it.settings.connectAiSeen) {
                                Screen.CHAT
                            } else Screen.CONNECT_AI,
                        )
                    }
                    loadZen()
                }.onFailure {
                    _state.update { s -> s.copy(busy = false, screen = Screen.AUTH, error = it.message) }
                }
            } else {
                _state.update { it.copy(busy = false, screen = Screen.AUTH) }
            }
        }
    }

    /**
     * Fetches /servers, auto-selects the first (or remembered) and connects
     * via proxy. With navigate=false (Assistant mode) a missing/unreachable
     * coding server never blocks or hijacks the Assistant chat.
     */
    private suspend fun loadCompanionServers(
        session: Store.CompanionSession,
        navigate: Boolean = true,
    ) {
        val companion = CompanionApi(session.url)
        val servers = companion.servers(session.accessToken)
        _state.update { it.copy(companionServers = servers, busy = false) }
        val chosen = servers.firstOrNull { it.id == session.serverId } ?: servers.firstOrNull()
        if (chosen == null) {
            if (navigate) {
                _state.update {
                    it.copy(screen = Screen.AUTH, error = Strings.t(it.settings.language, "no_servers"))
                }
            }
            return
        }
        connectCompanionServer(session, chosen, navigate)
    }

    fun selectCompanionServer(server: CompanionServer) {
        _state.update { it.copy(target = ChatTarget.CODING) }
        viewModelScope.launch {
            val session = store.companionSession.first() ?: return@launch
            connectCompanionServer(session, server, navigate = true)
        }
    }

    private suspend fun connectCompanionServer(
        session: Store.CompanionSession,
        server: CompanionServer,
        navigate: Boolean = true,
    ) {
        val updated = session.copy(serverId = server.id)
        store.saveCompanionSession(updated)
        _state.update { it.copy(companionServerId = server.id, mode = "companion") }
        val profile = ServerProfile(
            id = "companion-${server.id}",
            name = server.name,
            url = CompanionDefaults.proxyBase(session.url, server.id),
            token = session.accessToken,
        )
        connect(profile, navigate = navigate)
    }

    fun addCompanionServer(name: String, url: String, token: String) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null) }
            try {
                val session = store.companionSession.first()
                    ?: throw ApiException("Not logged in")
                val normalized = Urls.normalize(url)
                    ?: throw ApiException(Strings.t(_state.value.settings.language, "invalid_url"))
                val created = CompanionApi(session.url)
                    .createServer(session.accessToken, name.ifBlank { normalized }, normalized, token)
                _state.update { it.copy(target = ChatTarget.CODING) }
                loadCompanionServers(session.copy(serverId = created.id), navigate = true)
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = e.message) }
            }
        }
    }

    fun logout() {
        refreshJob?.cancel()
        viewModelScope.launch {
            val session = store.companionSession.first()
            if (session != null) CompanionApi(session.url).logout(session.refreshToken)
            store.clearCompanionSession()
            store.clearAccountLocalState()
            companionAccessToken = ""
            offlineCache.clearAll()
            _state.update {
                it.copy(accountEmail = null, accountName = null,
                    companionServers = emptyList(), companionServerId = null,
                    zenMessages = emptyList(), zenModels = emptyList(),
                    zenProviders = Zen.KNOWN_PROVIDERS, zenUsage = null,
                    zenApiKeys = emptyList(), pendingAttachments = emptyList(),
                    terminalLog = emptyList(), terminalCwd = "~")
            }
            disconnect()
        }
    }

    /**
     * Refresh the companion JWT once (serialized): persist rotated tokens,
     * update the synchronous token holder ZenApi reads, swap the coding
     * proxy client token live when connected, and reschedule the proactive
     * refresh. [staleToken] is the token that just got a 401 — if the stored
     * token already differs, another caller refreshed first and that token
     * is returned without burning the (rotating) refresh token again.
     */
    private suspend fun refreshCompanionToken(
        staleToken: String?,
        reschedule: Boolean = true,
    ): String? = tokenRefreshMutex.withLock {
        val session = store.companionSession.first() ?: return@withLock null
        if (!staleToken.isNullOrBlank() && session.accessToken.isNotBlank() &&
            session.accessToken != staleToken
        ) {
            companionAccessToken = session.accessToken
            return@withLock session.accessToken
        }
        if (session.refreshToken.isBlank()) return@withLock null
        val tokens = try {
            CompanionApi(session.url).refresh(session.refreshToken)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withLock null
        }
        if (tokens.accessToken.isBlank()) return@withLock null
        val next = session.copy(
            accessToken = tokens.accessToken,
            refreshToken = tokens.refreshToken.ifBlank { session.refreshToken },
        )
        store.saveCompanionSession(next)
        companionAccessToken = next.accessToken
        lastTokenExpiresInSeconds = tokens.expiresInSeconds
        swapCompanionProxyToken(next)
        if (reschedule) scheduleRefresh(tokens.expiresInSeconds)
        next.accessToken
    }

    /** Point the live coding-proxy client at a freshly refreshed token. */
    private fun swapCompanionProxyToken(session: Store.CompanionSession) {
        val serverId = session.serverId ?: return
        if (_state.value.mode != "companion") return
        val active = _state.value.activeProfile
        if (active?.id != "companion-$serverId" || !_state.value.connected) return
        val profile = ServerProfile(
            id = "companion-$serverId",
            name = active.name,
            url = CompanionDefaults.proxyBase(session.url, serverId),
            token = session.accessToken,
        )
        val client = Api(profile)
        api = client
        _state.update { it.copy(activeProfile = profile) }
        startEvents(client)
        startPermissionPolling(client)
    }

    /** Refreshes the JWT before expiry and swaps the proxy client token live. */
    private fun scheduleRefresh(expiresInSeconds: Long) {
        refreshJob?.cancel()
        val delayMs = ((expiresInSeconds - 120).coerceAtLeast(60)) * 1000
        refreshJob = viewModelScope.launch {
            delay(delayMs)
            // reschedule=false: this job must not cancel itself under the
            // refresh mutex; the next timer is armed after it returns.
            val fresh = refreshCompanionToken(staleToken = null, reschedule = false)
            if (fresh != null) scheduleRefresh(lastTokenExpiresInSeconds)
        }
    }

    // ---- provider API keys ---------------------------------------------------

    fun saveProviderKey(provider: String, key: String) {
        if (provider.isBlank() || key.isBlank()) return
        viewModelScope.launch {
            store.saveProviderKey(provider, key.trim(), _state.value.providerKeys)
            val lang = _state.value.settings.language
            var sent = runCatching { api?.setProviderKey(provider, key.trim()) ?: false }
                .getOrDefault(false)
            // Zen: validate + store the key on the user's gateway account.
            val zenSent = runCatching {
                val zen = zenApi() ?: return@runCatching false
                val providers = zen.connectProvider(provider, key.trim())
                _state.update { it.copy(zenProviders = providers) }
                reloadZenModels(zen, providers)
                true
            }.getOrDefault(false)
            sent = sent || zenSent
            _state.update {
                it.copy(notice = Strings.t(lang, if (sent) "key_saved_server" else "key_saved_local"))
            }
        }
    }

    // ---- Zen: Connect AI / Assistant chat --------------------------------

    private var zenSendJob: Job? = null
    private var ttsSpeaker: TtsSpeaker? = null

    /**
     * Open a conversation in the one chat: the assistant, a coding
     * session, or team bots/channels. This is conversation selection
     * (drawer / @mention), not a mode switch — nothing is persisted and
     * the composer never asks the user to pick a mode.
     */
    fun openTarget(target: ChatTarget) {
        if (target == ChatTarget.CODING) ensureStrongCodingModel()
        val state = _state.value
        when (target) {
            ChatTarget.ASSISTANT -> {
                if (state.accountEmail == null) {
                    _state.update { it.copy(screen = Screen.AUTH) }
                } else {
                    _state.update {
                        it.copy(screen = Screen.CHAT, target = ChatTarget.ASSISTANT)
                    }
                    loadZen()
                }
            }
            ChatTarget.TEAM -> {
                if (state.accountEmail == null) {
                    _state.update { it.copy(screen = Screen.AUTH) }
                } else {
                    _state.update {
                        it.copy(screen = Screen.CHAT, target = ChatTarget.TEAM)
                    }
                }
            }
            ChatTarget.CODING -> {
                when {
                    state.connected || state.offline ->
                        _state.update {
                            it.copy(screen = Screen.CHAT, target = ChatTarget.CODING)
                        }
                    state.accountEmail != null -> {
                        _state.update {
                            it.copy(screen = Screen.CHAT, target = ChatTarget.CODING)
                        }
                        viewModelScope.launch {
                            val session = store.companionSession.first() ?: return@launch
                            runCatching { loadCompanionServers(session, navigate = true) }
                                .onFailure { e ->
                                    _state.update { it.copy(error = e.message, busy = false) }
                                }
                        }
                    }
                    state.activeProfile != null -> {
                        _state.update { it.copy(target = ChatTarget.CODING) }
                        connect(state.activeProfile)
                    }
                    else -> _state.update {
                        it.copy(screen = Screen.CONNECT, target = ChatTarget.CODING)
                    }
                }
            }
        }
    }

    fun showConnectAi() {
        _state.update { it.copy(screen = Screen.CONNECT_AI) }
        loadZen()
    }

    /** Skip / finish Connect AI onboarding -> Assistant chat. */
    fun finishConnectAi() {
        updateSettings { it.copy(connectAiSeen = true) }
        _state.update { it.copy(screen = Screen.CHAT, target = ChatTarget.ASSISTANT) }
        loadZen()
    }

    /** Returned from the OpenRouter OAuth browser flow. */
    fun onOAuthReturn() {
        _state.update {
            it.copy(
                screen = Screen.CONNECT_AI,
                notice = Strings.t(it.settings.language, "provider_connected"),
            )
        }
        loadZen()
    }

    private suspend fun zenApi(): ZenApi? {
        val session = store.companionSession.first() ?: return null
        if (companionAccessToken.isBlank()) companionAccessToken = session.accessToken
        return ZenApi(
            companionUrl = session.url,
            tokenProvider = { companionAccessToken.ifBlank { session.accessToken } },
            onUnauthorized = { stale -> refreshCompanionToken(stale) },
        )
    }

    /**
     * Team workspace client on the same companion session as Zen.
     * Null when signed out (Team needs an account).
     */
    suspend fun teamApi(): TeamApi? {
        val session = store.companionSession.first() ?: return null
        if (companionAccessToken.isBlank()) companionAccessToken = session.accessToken
        return TeamApi(
            companionUrl = session.url,
            tokenProvider = { companionAccessToken.ifBlank { session.accessToken } },
            onUnauthorized = { stale -> refreshCompanionToken(stale) },
        )
    }

    /** Snackbar notice from the Team screen (shares the app notice channel). */
    fun teamNotice(message: String) = _state.update { it.copy(notice = message) }

    /** Providers + models + usage + API keys; each part fails independently. */
    fun loadZen() {
        viewModelScope.launch {
            val zen = zenApi() ?: return@launch
            _state.update { it.copy(zenBusy = true) }
            val providers = runCatching { zen.providers() }.getOrNull()
            if (providers != null) {
                // A working (possibly just-refreshed) session clears any
                // stale "unauthorized" banner from before the refresh.
                _state.update { it.copy(zenProviders = providers, error = null) }
            }
            reloadZenModels(zen, providers ?: _state.value.zenProviders)
            runCatching { zen.usage() }.getOrNull()?.takeIf { it.isNotBlank() }?.let { usage ->
                _state.update { it.copy(zenUsage = usage) }
            }
            runCatching { zen.apiKeys() }.getOrNull()?.let { keys ->
                _state.update { it.copy(zenApiKeys = keys) }
            }
            _state.update { it.copy(zenBusy = false) }
        }
    }

    private suspend fun reloadZenModels(zen: ZenApi, providers: List<ZenProvider>) {
        val connectedIds = providers
            .filter { it.status == ProviderStatus.CONNECTED }
            .map { it.id }.toSet()
        val models = runCatching { zen.models(connectedIds) }.getOrNull()
        val wasLatest = _state.value.settings.zenModel == "latest"
        _state.update {
            it.copy(
                zenModels = Zen.withBuiltinModels(models ?: it.zenModels),
                // Never leave the picker stuck on the stray "latest" alias.
                settings = if (it.settings.zenModel == "latest") {
                    it.settings.copy(zenModel = "auto")
                } else it.settings,
            )
        }
        if (wasLatest) {
            val current = _state.value.settings
            viewModelScope.launch { store.saveSettings(current) }
        }
    }

    /** Paste-a-key connect with backend validation. */
    fun connectZenProvider(providerId: String, apiKey: String) {
        if (apiKey.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(zenValidatingProvider = providerId, error = null) }
            try {
                val zen = zenApi() ?: throw ApiException("Not logged in")
                val providers = zen.connectProvider(providerId, apiKey)
                val result = providers.firstOrNull { it.id == providerId }
                _state.update {
                    it.copy(
                        zenProviders = providers,
                        notice = if (result?.status == ProviderStatus.CONNECTED) {
                            Strings.t(it.settings.language, "provider_connected")
                        } else null,
                        error = if (result?.status == ProviderStatus.ERROR) {
                            result.detail ?: Strings.t(it.settings.language, "error_status")
                        } else null,
                    )
                }
                reloadZenModels(zen, providers)
            } catch (e: Exception) {
                _state.update { s ->
                    s.copy(
                        error = e.message,
                        zenProviders = s.zenProviders.map { p ->
                            if (p.id == providerId) {
                                p.copy(status = ProviderStatus.ERROR, detail = e.message)
                            } else p
                        },
                    )
                }
            } finally {
                _state.update { it.copy(zenValidatingProvider = null) }
            }
        }
    }

    fun connectOllama(baseUrl: String) {
        if (baseUrl.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(zenValidatingProvider = "ollama", error = null) }
            try {
                val zen = zenApi() ?: throw ApiException("Not logged in")
                val providers = zen.connectOllama(baseUrl)
                _state.update {
                    it.copy(
                        zenProviders = providers,
                        notice = Strings.t(it.settings.language, "provider_connected"),
                    )
                }
                reloadZenModels(zen, providers)
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            } finally {
                _state.update { it.copy(zenValidatingProvider = null) }
            }
        }
    }

    fun disconnectZenProvider(provider: ZenProvider) {
        viewModelScope.launch {
            try {
                val zen = zenApi() ?: return@launch
                val providers = zen.disconnectProvider(provider)
                _state.update { it.copy(zenProviders = providers) }
                reloadZenModels(zen, providers)
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    /** OpenRouter OAuth: backend PKCE start returns the browser auth URL. */
    fun openRouterStartUrl(onReady: (String?) -> Unit) {
        viewModelScope.launch {
            try {
                val zen = zenApi() ?: throw ApiException("Not logged in")
                onReady(zen.openRouterAuthUrl())
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
                onReady(null)
            }
        }
    }

    fun selectZenModel(modelId: String) {
        updateSettings { it.copy(zenModel = if (modelId == "latest") "auto" else modelId) }
    }

    fun createZenApiKey(name: String) {
        viewModelScope.launch {
            try {
                val zen = zenApi() ?: throw ApiException("Not logged in")
                val created = zen.createApiKey(name.ifBlank { "Easy Dev" })
                _state.update { it.copy(newZenApiKeySecret = created?.secret) }
                runCatching { zen.apiKeys() }.getOrNull()?.let { keys ->
                    _state.update { it.copy(zenApiKeys = keys) }
                }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    fun deleteZenApiKey(id: String) {
        viewModelScope.launch {
            try {
                val zen = zenApi() ?: return@launch
                zen.deleteApiKey(id)
                _state.update { s -> s.copy(zenApiKeys = s.zenApiKeys.filter { it.id != id }) }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    fun clearNewZenApiKeySecret() = _state.update { it.copy(newZenApiKeySecret = null) }

    // ---- Agents & tools catalogue / Media studio / Offline assets ----

    fun openTools(tab: String = "agents") {
        _state.update { it.copy(screen = Screen.TOOLS, toolsTab = tab) }
        loadCatalog()
    }

    /** Media lives inside the chat now — no separate studio screen. */
    fun openMedia() {
        _state.update { it.copy(screen = Screen.CHAT) }
    }

    /**
     * Coding mode default: strongest free coding agent
     * (easydev-free-code, local qwen2.5-coder:7b fallback). Upgrades a
     * blank/weak (3b) pick; never overrides a strong user choice.
     */
    fun ensureStrongCodingModel() {
        val state = _state.value
        val zenIds = Zen.withBuiltinModels(state.zenModels).map { it.id }
        val strongZen = Zen.strongCodingModelId(zenIds) ?: "easydev-free-code"
        if (Zen.isWeakCodingModel(state.settings.zenModel)) {
            updateSettings { it.copy(zenModel = strongZen) }
        }
        val serverIds = state.models.map { it.fullId } + state.models.map { it.id }
        val strongServer = Zen.strongCodingModelId(serverIds)
        if (strongServer != null && Zen.isWeakCodingModel(state.settings.model)) {
            val full = state.models.firstOrNull {
                it.fullId == strongServer || it.id == strongServer
            }?.fullId ?: strongServer
            updateSettings { it.copy(model = full) }
        }
    }

    fun addCustomCatalog(kind: String, name: String, description: String, detail: String, mode: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            try {
                val zen = zenApi() ?: throw ApiException(
                    Strings.t(_state.value.settings.language, "login_required_assistant")
                )
                val item = zen.addCustomCatalog(kind, name.trim(), description.trim(), detail.trim(), mode)
                _state.update { state ->
                    if (kind == "skill") state.copy(skillItems = listOf(item) + state.skillItems)
                    else state.copy(mcpItems = listOf(item) + state.mcpItems)
                }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    fun toggleCustomCatalog(item: com.easydev.app.data.CatalogItem) {
        val id = item.id ?: return
        viewModelScope.launch {
            try {
                val zen = zenApi() ?: return@launch
                zen.setCustomCatalogEnabled(item.kind, id, !item.enabled)
                _state.update { state ->
                    fun flip(list: List<com.easydev.app.data.CatalogItem>) =
                        list.map { if (it.id == id && it.kind == item.kind) it.copy(enabled = !it.enabled) else it }
                    state.copy(skillItems = flip(state.skillItems), mcpItems = flip(state.mcpItems))
                }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    fun deleteCustomCatalog(item: com.easydev.app.data.CatalogItem) {
        val id = item.id ?: return
        viewModelScope.launch {
            try {
                val zen = zenApi() ?: return@launch
                zen.deleteCustomCatalog(item.kind, id)
                _state.update { state ->
                    state.copy(
                        skillItems = state.skillItems.filterNot { it.id == id && it.kind == item.kind },
                        mcpItems = state.mcpItems.filterNot { it.id == id && it.kind == item.kind },
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    /**
     * Loads agents (/agent), custom commands (/command) and the
     * tools/MCP/skills catalogue (probed endpoints, /config fallback).
     * Each part fails independently; without a coding server the screen
     * explains itself instead of erroring.
     */
    fun loadCatalog() {
        viewModelScope.launch {
            _state.update { it.copy(catalogLoading = true, catalogNote = null) }
            // Companion catalog (custom skills/MCP + builtin) works in
            // BOTH modes, even without a coding server connected.
            var customSkills = emptyList<com.easydev.app.data.CatalogItem>()
            var customMcp = emptyList<com.easydev.app.data.CatalogItem>()
            var builtinMcp = emptyList<com.easydev.app.data.CatalogItem>()
            var builtinSkills = emptyList<com.easydev.app.data.CatalogItem>()
            runCatching {
                val zen = zenApi()
                if (zen != null) {
                    customSkills = runCatching { zen.customCatalog("skill") }.getOrDefault(emptyList())
                    customMcp = runCatching { zen.customCatalog("mcp") }.getOrDefault(emptyList())
                    val features = runCatching { zen.featuresCatalog() }.getOrNull()
                    if (features != null) {
                        builtinMcp = features.first
                        builtinSkills = features.second
                    }
                }
            }
            val client = api
            if (client == null) {
                _state.update {
                    it.copy(
                        catalogLoading = false,
                        skillItems = customSkills + builtinSkills,
                        mcpItems = customMcp + builtinMcp,
                        catalogNote = if (customSkills.isEmpty() && builtinSkills.isEmpty()) {
                            Strings.t(it.settings.language, "catalog_no_server")
                        } else null,
                    )
                }
                return@launch
            }
            runCatching { client.agents() }.getOrNull()?.takeIf { it.isNotEmpty() }
                ?.let { agents -> _state.update { it.copy(agents = agents) } }
            val commands = runCatching { client.commands() }.getOrDefault(emptyList())
            val (tools, toolsLive) = runCatching { client.tools() }
                .getOrDefault(emptyList<com.easydev.app.data.CatalogItem>() to false)
            val (serverMcp, mcpLive) = runCatching { client.mcpServers() }
                .getOrDefault(emptyList<com.easydev.app.data.CatalogItem>() to false)
            val (serverSkills, skillsLive) = runCatching { client.skills() }
                .getOrDefault(emptyList<com.easydev.app.data.CatalogItem>() to false)
            fun merge(
                custom: List<com.easydev.app.data.CatalogItem>,
                server: List<com.easydev.app.data.CatalogItem>,
                builtin: List<com.easydev.app.data.CatalogItem>,
            ): List<com.easydev.app.data.CatalogItem> {
                val seen = mutableSetOf<String>()
                return (custom + server + builtin).filter {
                    seen.add(it.kind + ":" + it.name.lowercase())
                }
            }
            _state.update {
                it.copy(
                    catalogLoading = false,
                    commandItems = commands,
                    toolItems = tools,
                    mcpItems = merge(customMcp, serverMcp, builtinMcp),
                    skillItems = merge(customSkills, serverSkills, builtinSkills),
                    catalogNote = if (!toolsLive && !mcpLive && !skillsLive &&
                        customSkills.isEmpty() && customMcp.isEmpty()
                    ) {
                        Strings.t(it.settings.language, "catalog_not_exposed")
                    } else null,
                )
            }
        }
    }

    /** POST /media/generate-image; result lands inline in the current chat. */
    fun generateImage(prompt: String) {
        if (prompt.isBlank() || _state.value.mediaBusy) return
        val coding = _state.value.target == ChatTarget.CODING
        val userMsg = ChatMessage(
            id = "img_user_" + UUID.randomUUID().toString(),
            role = MsgRole.USER, content = prompt.trim(),
            created = System.currentTimeMillis(),
        )
        val streamId = "img_stream_" + UUID.randomUUID().toString()
        val streamMsg = ChatMessage(
            id = streamId, role = MsgRole.ASSISTANT, content = "",
            created = System.currentTimeMillis(), streaming = true,
        )
        _state.update {
            if (coding) it.copy(mediaBusy = true, error = null, messages = it.messages + userMsg + streamMsg)
            else it.copy(mediaBusy = true, error = null, zenMessages = it.zenMessages + userMsg + streamMsg)
        }
        viewModelScope.launch {
            try {
                val zen = zenApi() ?: throw ApiException(
                    Strings.t(_state.value.settings.language, "login_required_assistant")
                )
                val image = zen.generateImage(prompt.trim())
                val attachment = MessageAttachment(
                    kind = "image", name = "generated.png", mime = "image/png",
                    imageBase64 = image.base64, imageUrl = image.url, generated = true,
                )
                _state.update { state ->
                    fun done(list: List<ChatMessage>) = list.map { m ->
                        if (m.id == streamId) m.copy(
                            content = image.revisedPrompt ?: "",
                            streaming = false,
                            attachments = listOf(attachment),
                            routeModel = image.model,
                        ) else m
                    }
                    state.copy(
                        mediaBusy = false,
                        mediaImageBase64 = image.base64,
                        mediaImageUrl = image.url,
                        messages = if (coding) done(state.messages) else state.messages,
                        zenMessages = if (coding) state.zenMessages else done(state.zenMessages),
                    )
                }
            } catch (e: Exception) {
                _state.update { state ->
                    fun fail(list: List<ChatMessage>) = list.map { m ->
                        if (m.id == streamId) m.copy(
                            streaming = false, error = true,
                            content = e.message ?: "Error",
                        ) else m
                    }
                    state.copy(
                        mediaBusy = false, error = e.message,
                        messages = if (coding) fail(state.messages) else state.messages,
                        zenMessages = if (coding) state.zenMessages else fail(state.zenMessages),
                    )
                }
            }
        }
    }

    /** POST /media/upload analysis for one picked file (any media kind). */
    fun analyzeMedia(uri: Uri) {
        if (_state.value.mediaBusy) return
        viewModelScope.launch {
            _state.update { it.copy(mediaBusy = true, error = null) }
            try {
                val (name, mime, bytes) = readUriBytes(uri)
                val zen = zenApi() ?: throw ApiException(
                    Strings.t(_state.value.settings.language, "login_required_assistant")
                )
                val result = zen.uploadMedia(name, mime, bytes)
                _state.update {
                    it.copy(
                        mediaBusy = false,
                        mediaResultTitle = name,
                        mediaResultText = result.extractedText
                            ?: result.url
                            ?: Strings.t(it.settings.language, "catalog_empty"),
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(mediaBusy = false, error = e.message) }
            }
        }
    }

    /** POST /v1/audio/transcriptions for a picked audio file. */
    fun transcribeMedia(uri: Uri) {
        if (_state.value.mediaBusy) return
        viewModelScope.launch {
            _state.update { it.copy(mediaBusy = true, error = null) }
            try {
                val (name, mime, bytes) = readUriBytes(uri)
                transcribeBytes(name, mime, bytes)
            } catch (e: Exception) {
                _state.update { it.copy(mediaBusy = false, error = e.message) }
            }
        }
    }

    /** POST /v1/audio/transcriptions for an in-app recording. */
    fun transcribeRecorded(file: File) {
        if (_state.value.mediaBusy) return
        viewModelScope.launch {
            _state.update { it.copy(mediaBusy = true, error = null) }
            try {
                val bytes = kotlinx.coroutines.withContext(
                    kotlinx.coroutines.Dispatchers.IO,
                ) { file.readBytes() }
                transcribeBytes(file.name, "audio/mp4", bytes)
            } catch (e: Exception) {
                _state.update { it.copy(mediaBusy = false, error = e.message) }
            }
        }
    }

    private suspend fun transcribeBytes(name: String, mime: String, bytes: ByteArray) {
        val zen = zenApi() ?: throw ApiException(
            Strings.t(_state.value.settings.language, "login_required_assistant")
        )
        val lang = _state.value.settings.language
        val text = zen.transcribe(name, mime, bytes, language = if (lang == "fa") "fa" else "en")
        _state.update {
            it.copy(
                mediaBusy = false,
                mediaResultTitle = Strings.t(lang, "media_transcribe"),
                mediaResultText = text,
            )
        }
    }

    private suspend fun readUriBytes(uri: Uri): Triple<String, String, ByteArray> {
        val resolver = getApplication<Application>().contentResolver
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        var name = "file"
        runCatching {
            resolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(
                    android.provider.OpenableColumns.DISPLAY_NAME,
                )
                if (cursor.moveToFirst() && nameIdx >= 0) {
                    name = cursor.getString(nameIdx) ?: name
                }
            }
        }
        val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            resolver.openInputStream(uri)?.use { it.readBytes() }
        } ?: throw ApiException("Cannot read $name")
        if (bytes.size > MAX_ATTACHMENT_BYTES) {
            throw ApiException("$name is too large (${bytes.size / 1024 / 1024} MB, max 25 MB)")
        }
        return Triple(name, mime, bytes)
    }

    fun clearMediaResult() = _state.update {
        it.copy(
            mediaImageBase64 = null, mediaImageUrl = null,
            mediaResultText = null, mediaResultTitle = null,
        )
    }

    /** Attach the generated image to the next assistant message. */
    fun attachGeneratedImage() {
        val base64 = _state.value.mediaImageBase64 ?: return
        val pending = PendingAttachment(
            id = UUID.randomUUID().toString(),
            name = "generated.png",
            kind = AttachmentKind.IMAGE,
            mime = "image/png",
            sizeBytes = base64.length * 3L / 4,
            dataUri = "data:image/png;base64,$base64",
        )
        _state.update {
            it.copy(
                pendingAttachments = it.pendingAttachments + pending,
            )
        }
    }

    /** Send the media result text to the assistant as a new message. */
    fun sendMediaResultToAssistant() {
        val text = _state.value.mediaResultText?.takeIf { it.isNotBlank() } ?: return
        _state.update { it.copy(screen = Screen.CHAT, target = ChatTarget.ASSISTANT) }
        sendAssistant(text)
    }

    /** Markdown export of the current assistant chat (/export, /share). */
    fun exportAssistantChat(): String {
        val lang = _state.value.settings.language
        return buildString {
            appendLine("# ${Strings.t(lang, "assistant_export_title")}")
            appendLine()
            _state.value.zenMessages
                .filter { !it.streaming }
                .forEach { message ->
                    appendLine(if (message.role == MsgRole.USER) "## User" else "## Assistant")
                    appendLine()
                    appendLine(message.content)
                    appendLine()
                }
        }
    }

    /** Cheap offline-asset status (presence + size, no hashing). */
    fun refreshOfflineStatus() {
        _state.update {
            it.copy(offlineStatuses = OfflineAssetStore.status(getApplication()))
        }
    }

    /** Extract bundled models to filesDir and verify SHA-256 + headers. */
    fun extractOfflineAssets() {
        if (_state.value.offlineBusy) return
        viewModelScope.launch {
            _state.update { it.copy(offlineBusy = true, error = null) }
            try {
                val statuses = OfflineAssetStore.extractAndVerify(getApplication())
                _state.update { it.copy(offlineBusy = false, offlineStatuses = statuses) }
                val failed = statuses.firstOrNull { !it.extracted || !it.verified }
                if (failed != null) {
                    _state.update {
                        it.copy(error = "${failed.asset.displayName}: ${failed.detail ?: "verify failed"}")
                    }
                }
            } catch (e: Exception) {
                _state.update { it.copy(offlineBusy = false, error = e.message) }
            }
        }
    }

    // ---- attachments (multimodal) ----

    fun addAttachment(uri: Uri, coding: Boolean = false) {
        val resolver = getApplication<Application>().contentResolver
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        var name = "file"
        var size = 0L
        runCatching {
            resolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                if (cursor.moveToFirst()) {
                    if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
        }
        val pending = PendingAttachment(
            id = UUID.randomUUID().toString(),
            name = name,
            kind = Zen.classify(mime, name),
            mime = mime,
            uri = uri,
            sizeBytes = size,
        )
        _state.update {
            if (coding) it.copy(codingAttachments = it.codingAttachments + pending)
            else it.copy(pendingAttachments = it.pendingAttachments + pending)
        }
        uploadAttachment(pending, coding)
    }

    /** Photo taken with the in-app camera button (cache JPEG). */
    fun addCameraPhoto(file: File, coding: Boolean = false) {
        val pending = PendingAttachment(
            id = UUID.randomUUID().toString(),
            name = file.name,
            kind = AttachmentKind.IMAGE,
            mime = "image/jpeg",
            file = file,
            sizeBytes = file.length(),
        )
        _state.update {
            if (coding) it.copy(codingAttachments = it.codingAttachments + pending)
            else it.copy(pendingAttachments = it.pendingAttachments + pending)
        }
        uploadAttachment(pending, coding)
    }

    fun addRecordedAudio(file: File, coding: Boolean = false) {
        val pending = PendingAttachment(
            id = UUID.randomUUID().toString(),
            name = file.name,
            kind = AttachmentKind.AUDIO,
            mime = "audio/mp4",
            file = file,
            sizeBytes = file.length(),
        )
        _state.update {
            if (coding) it.copy(codingAttachments = it.codingAttachments + pending)
            else it.copy(pendingAttachments = it.pendingAttachments + pending)
        }
        uploadAttachment(pending, coding)
    }

    fun retryAttachment(id: String, coding: Boolean = false) {
        val pending = (if (coding) _state.value.codingAttachments
            else _state.value.pendingAttachments).firstOrNull { it.id == id } ?: return
        uploadAttachment(pending.copy(error = null), coding)
    }

    private fun updatePending(coding: Boolean, id: String, change: (PendingAttachment) -> PendingAttachment) {
        _state.update { s ->
            if (coding) s.copy(codingAttachments = s.codingAttachments.map {
                if (it.id == id) change(it) else it
            }) else s.copy(pendingAttachments = s.pendingAttachments.map {
                if (it.id == id) change(it) else it
            })
        }
    }

    private fun uploadAttachment(pending: PendingAttachment, coding: Boolean = false) {
        viewModelScope.launch {
            updatePending(coding, pending.id) { it.copy(uploading = true, error = null) }
            _state.update {
                if (coding) it.copy(uploadingCodingAttachment = true)
                else it.copy(uploadingAttachment = true)
            }
            try {
                val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    when {
                        pending.file != null -> pending.file.readBytes()
                        pending.uri != null -> getApplication<Application>().contentResolver
                            .openInputStream(pending.uri)?.use { it.readBytes() }
                        else -> null
                    }
                } ?: throw ApiException("Cannot read ${pending.name}")
                if (bytes.size > MAX_ATTACHMENT_BYTES) {
                    throw ApiException(
                        "${pending.name} is too large (${bytes.size / 1024 / 1024} MB, max 25 MB)"
                    )
                }
                val zen = zenApi() ?: throw ApiException(
                    Strings.t(_state.value.settings.language, "login_required_assistant")
                )
                val uploaded = zen.uploadMedia(pending.name, pending.mime, bytes)
                // Vision fallback: if the backend returns no URL for an image,
                // send it inline as a data URI with the chat request.
                val dataUri = if (pending.kind == AttachmentKind.IMAGE &&
                    uploaded.url.isNullOrBlank() && bytes.size <= 4 * 1024 * 1024
                ) {
                    "data:${pending.mime};base64," +
                        Base64.encodeToString(bytes, Base64.NO_WRAP)
                } else null
                updatePending(coding, pending.id) {
                    it.copy(uploaded = uploaded, dataUri = dataUri, uploading = false, error = null)
                }
            } catch (e: CancellationException) {
                updatePending(coding, pending.id) { it.copy(uploading = false) }
                throw e
            } catch (e: Exception) {
                updatePending(coding, pending.id) {
                    it.copy(error = e.message, uploading = false)
                }
                _state.update { it.copy(error = e.message) }
            } finally {
                _state.update { s ->
                    if (coding) s.copy(
                        uploadingCodingAttachment = s.codingAttachments.any { it.uploading },
                    ) else s.copy(
                        uploadingAttachment = s.pendingAttachments.any { it.uploading },
                    )
                }
            }
        }
    }

    fun removeAttachment(id: String, coding: Boolean = false) {
        _state.update { s ->
            if (coding) s.copy(codingAttachments = s.codingAttachments.filter { it.id != id })
            else s.copy(pendingAttachments = s.pendingAttachments.filter { it.id != id })
        }
    }

    // ---- Assistant chat ----

    fun showNotice(text: String) = _state.update { it.copy(notice = text) }

    /** /undo in Assistant: drop the last user+assistant exchange. */
    fun undoAssistantChat() {
        _state.update { state ->
            val messages = state.zenMessages.filter { !it.streaming }
            val lastUser = messages.indexOfLast { it.role == MsgRole.USER }
            state.copy(
                zenMessages = if (lastUser >= 0) messages.take(lastUser) else messages,
            )
        }
    }

    /** /fork in Assistant: keep the history, mark the branch point. */
    fun forkAssistantChat() {
        val lang = _state.value.settings.language
        _state.update {
            it.copy(
                zenMessages = it.zenMessages + ChatMessage(
                    id = "zen_fork_" + UUID.randomUUID().toString(),
                    role = MsgRole.SYSTEM,
                    content = "— ${Strings.t(lang, "fork")} —",
                    created = System.currentTimeMillis(),
                ),
            )
        }
    }

    fun newAssistantChat() {
        zenSendJob?.cancel()
        _state.update {
            it.copy(zenMessages = emptyList(), zenSending = false, pendingAttachments = emptyList())
        }
    }

    fun abortAssistant() {
        zenSendJob?.cancel()
        _state.update { s ->
            s.copy(
                zenSending = false,
                zenMessages = s.zenMessages.map { m ->
                    if (m.streaming) m.copy(streaming = false, content = m.content + "\n[stopped]")
                    else m
                },
            )
        }
    }

    fun sendAssistant(text: String) {
        val prompt = text.trim()
        val attachments = _state.value.pendingAttachments
        if (prompt.isEmpty() && attachments.isEmpty()) return
        // Unified-chat routing (spec section 3): the composer decides,
        // the user never picks a mode. Attachments always go to the model.
        if (attachments.isEmpty()) {
            when {
                prompt.startsWith("/run ") -> {
                    requestRun(prompt.removePrefix("/run ").trim())
                    return
                }
                prompt.startsWith("/image ") -> {
                    generateImage(prompt.removePrefix("/image ").trim())
                    return
                }
                prompt.startsWith("@") || prompt.startsWith("#") -> {
                    routeTeamMention(prompt)
                    return
                }
                isImageRequest(prompt) -> {
                    generateImage(prompt)
                    return
                }
            }
        }
        if (_state.value.uploadingAttachment) {
            _state.update {
                it.copy(notice = Strings.t(it.settings.language, "uploading"))
            }
            return
        }
        zenSendJob?.cancel()
        zenSendJob = viewModelScope.launch {
            val lang = _state.value.settings.language
            val zen = zenApi()
            if (zen == null) {
                _state.update {
                    it.copy(error = Strings.t(lang, "login_required_assistant"), screen = Screen.AUTH)
                }
                return@launch
            }
            if (_state.value.zenModels.isEmpty()) {
                val providers = runCatching { zen.providers() }.getOrDefault(_state.value.zenProviders)
                _state.update { it.copy(zenProviders = providers) }
                reloadZenModels(zen, providers)
            }
            val model = _state.value.zenModel
            if (model == null) {
                _state.update { it.copy(error = Strings.t(lang, "no_models")) }
                return@launch
            }
            val history = _state.value.zenMessages
                .filter { !it.streaming && !it.error }
                .map { m ->
                    (if (m.role == MsgRole.USER) "user" else "assistant") to m.content
                }
            val uploaded = attachments.mapNotNull { it.uploaded }
            val dataUris = attachments.mapNotNull { p ->
                p.dataUri?.let { p.name to it }
            }.toMap()
            val userMsg = ChatMessage(
                id = "zen_user_" + UUID.randomUUID().toString(),
                role = MsgRole.USER, content = prompt,
                created = System.currentTimeMillis(),
                attachments = attachments.map { att ->
                    MessageAttachment(
                        kind = when (att.kind) {
                            AttachmentKind.IMAGE -> "image"
                            AttachmentKind.VIDEO -> "video"
                            AttachmentKind.AUDIO -> "audio"
                            else -> "file"
                        },
                        name = att.name, mime = att.mime,
                        uri = att.uri?.toString(),
                        imageBase64 = att.dataUri
                            ?.substringAfter("base64,", "")?.takeIf { it.isNotBlank() },
                    )
                },
            )
            val streamId = "zen_stream_" + UUID.randomUUID().toString()
            val streamMsg = ChatMessage(
                id = streamId, role = MsgRole.ASSISTANT, content = "",
                created = System.currentTimeMillis(), streaming = true,
            )
            _state.update {
                it.copy(
                    zenSending = true, error = null,
                    zenMessages = it.zenMessages + userMsg + streamMsg,
                    pendingAttachments = emptyList(),
                )
            }
            try {
                val request = Zen.buildChatRequest(
                    model = model.id,
                    history = history,
                    prompt = prompt,
                    attachments = uploaded,
                    imageDataUris = dataUris,
                )
                val startedAt = System.currentTimeMillis()
                var firstTokenAt: Long? = null
                val result = zen.chatStream(request) { delta ->
                    if (firstTokenAt == null && delta.isNotEmpty()) {
                        firstTokenAt = System.currentTimeMillis()
                    }
                    _state.update { s ->
                        s.copy(zenMessages = s.zenMessages.map { m ->
                            if (m.id == streamId) m.copy(content = m.content + delta) else m
                        })
                    }
                }
                val answer = result.answer
                val latencyMs = System.currentTimeMillis() - startedAt
                val ttftMs = firstTokenAt?.let { it - startedAt }
                val badge = when (model.group) {
                    com.easydev.app.domain.ModelGroup.LOCAL -> "LOCAL"
                    com.easydev.app.domain.ModelGroup.CONNECTED -> "CONNECTED"
                    com.easydev.app.domain.ModelGroup.FREE -> "FREE"
                }
                _state.update { s ->
                    s.copy(zenMessages = s.zenMessages.map { m ->
                        if (m.id == streamId) {
                            m.copy(
                                content = m.content.ifBlank { answer },
                                streaming = false,
                                routeModel = result.model ?: model.name,
                                routeLatencyMs = latencyMs,
                                routeTtftMs = ttftMs,
                                routeTokens = result.tokens,
                                routeBadge = badge,
                                routeHops = result.hops,
                            )
                        } else m
                    })
                }
                if (_state.value.settings.ttsEnabled && answer.isNotBlank()) {
                    speak(answer)
                }
                runCatching { zen.usage() }.getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { usage -> _state.update { it.copy(zenUsage = usage) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { s ->
                    s.copy(
                        error = e.message,
                        zenMessages = s.zenMessages.map { m ->
                            if (m.id == streamId) {
                                m.copy(
                                    streaming = false, error = true,
                                    content = m.content.ifBlank { e.message ?: "Error" },
                                )
                            } else m
                        },
                    )
                }
            } finally {
                _state.update { it.copy(zenSending = false) }
            }
        }
    }

    // ---- TTS ----

    fun speak(text: String) {
        val speaker = ttsSpeaker ?: TtsSpeaker(getApplication()).also { ttsSpeaker = it }
        speaker.speak(text, _state.value.settings.language)
    }

    fun stopSpeaking() {
        ttsSpeaker?.stop()
    }

    // ---- connection --------------------------------------------------------

    fun connect(profile: ServerProfile, silent: Boolean = false, navigate: Boolean = true) {
        val client = Api(profile)
        api = client
        val previousProfile = _state.value.activeProfile
        val profileChanged = previousProfile != null &&
            (previousProfile.id != profile.id || previousProfile.url != profile.url)
        _state.update {
            it.copy(
                busy = true, error = null, activeProfile = profile,
                // Switching server/account: drop the old session list at
                // once instead of showing it until the refresh lands.
                sessions = if (profileChanged) emptyList() else it.sessions,
                messages = if (profileChanged) emptyList() else it.messages,
                currentSessionId = if (profileChanged) null else it.currentSessionId,
                permissions = if (profileChanged) emptyList() else it.permissions,
            )
        }
        viewModelScope.launch {
            try {
                val health = client.health()
                val agents = runCatching { client.agents() }.getOrDefault(emptyList())
                val models = runCatching { client.models() }.getOrDefault(emptyList())
                val defaultModel = runCatching { client.configModel() }.getOrDefault("")
                _state.update {
                    it.copy(
                        connected = true, offline = false, reconnecting = false,
                        busy = false, serverVersion = health.version,
                        agents = agents, models = models, defaultModel = defaultModel,
                        screen = if (navigate) Screen.CHAT else it.screen,
                        target = if (navigate) ChatTarget.CODING else it.target,
                        notice = if (silent || !navigate) null
                        else Strings.t(it.settings.language, "connected"),
                    )
                }
                if (_state.value.target == ChatTarget.CODING) ensureStrongCodingModel()
                startEvents(client)
                startPermissionPolling(client)
                refreshSessions(openFirst = true)
            } catch (e: Exception) {
                // Offline fallback: cached sessions/messages stay usable
                // (read-only) with a retry banner instead of a dead end.
                val scope = cacheScope()
                val cached = if (scope != null) offlineCache.loadSessions(scope)
                else emptyList()
                if (cached.isNotEmpty() && scope != null) {
                    val last = store.lastSessionId.first()
                    val target = cached.firstOrNull { it.id == last } ?: cached.first()
                    val messages = offlineCache.loadMessages(scope, target.id)
                    _state.update {
                        it.copy(
                            connected = false, offline = true, busy = false,
                            sessions = cached, currentSessionId = target.id,
                            messages = messages,
                            screen = if (navigate) Screen.CHAT else it.screen,
                            target = if (navigate) ChatTarget.CODING else it.target,
                            error = if (navigate) e.message ?: "Connection failed" else null,
                        )
                    }
                } else if (navigate) {
                    _state.update {
                        it.copy(
                            connected = false, offline = false, busy = false,
                            screen = when {
                                it.accountEmail != null &&
                                    it.target == ChatTarget.ASSISTANT -> Screen.CHAT
                                it.mode == "companion" -> Screen.AUTH
                                else -> Screen.CONNECT
                            },
                            error = e.message ?: "Connection failed",
                        )
                    }
                } else {
                    // Background coding connect (Assistant mode): stay quiet.
                    _state.update { it.copy(connected = false, busy = false) }
                }
            }
        }
    }

    /**
     * SSE with auto-reconnect: exponential backoff (1s -> 30s cap, +/-25%
     * jitter via [Backoff]). The attempt counter only resets when a stream
     * survived at least 15s, so a flapping server backs off instead of
     * hammering. Reconnect state is exposed for the UI banner.
     */
    private fun startEvents(client: Api) {
        stopEvents()
        eventsJob = viewModelScope.launch {
            var attempt = 0
            try {
                while (isActive && api === client) {
                    val openedAt = AtomicLong(0L)
                    val failed = kotlinx.coroutines.CompletableDeferred<Throwable?>()
                    eventSource = client.openEvents(
                        onOpen = {
                            openedAt.set(System.currentTimeMillis())
                            _state.update {
                                it.copy(connected = true, offline = false,
                                    reconnecting = false, reconnectAttempt = 0)
                            }
                        },
                        onEvent = { event -> handleEvent(event) },
                        onFailure = { t -> if (!failed.isCompleted) failed.complete(t) },
                    )
                    failed.await()
                    eventSource?.cancel()
                    if (!isActive || api !== client) break
                    val opened = openedAt.get()
                    val uptimeMs = if (opened > 0) System.currentTimeMillis() - opened else 0L
                    if (uptimeMs >= 15_000L) attempt = 0
                    attempt++
                    _state.update {
                        it.copy(connected = false, reconnecting = true,
                            reconnectAttempt = attempt)
                    }
                    delay(Backoff.delayMs(attempt, random = Random.nextDouble()))
                }
            } finally {
                if (api === client) {
                    _state.update { it.copy(reconnecting = false, reconnectAttempt = 0) }
                }
            }
        }
    }

    private fun stopEvents() {
        eventsJob?.cancel()
        eventsJob = null
        permissionPollJob?.cancel()
        permissionPollJob = null
        eventSource?.cancel()
        eventSource = null
    }

    private fun startPermissionPolling(client: Api) {
        permissionPollJob?.cancel()
        permissionPollJob = viewModelScope.launch {
            var pollDelayMs = 10_000L
            while (isActive) {
                val result = runCatching { client.pendingPermissions() }
                result.onSuccess { pending ->
                    val known = _state.value.permissions.map { it.id }.toSet()
                    val fresh = pending.filter { it.id !in known }
                    _state.update { it.copy(permissions = pending) }
                    if (fresh.isNotEmpty() && _state.value.settings.notifications) {
                        fresh.forEach { perm ->
                            Notifications.notify(
                                getApplication(), perm.id.hashCode(),
                                "Easy Dev — permission requested",
                                "${perm.tool} → ${perm.target}",
                            )
                        }
                    }
                }
                pollDelayMs = if (result.isSuccess) 10_000L
                else (pollDelayMs * 2).coerceAtMost(60_000L)
                delay(pollDelayMs)
            }
        }
    }

    private fun handleEvent(event: SseEvent) {
        val current = _state.value.currentSessionId
        when (event.type) {
            "message.token" -> {
                if (event.sessionId != null && current != null && event.sessionId != current) return
                val token = event.data?.optString("token") ?: return
                val id = streamMessageId ?: return
                _state.update { s ->
                    s.copy(messages = s.messages.map { m ->
                        if (m.id == id) m.copy(content = m.content + token) else m
                    })
                }
            }
            "tool.called" -> {
                if (event.sessionId != null && current != null && event.sessionId != current) return
                val data = event.data ?: return
                val name = data.optString("name", "tool")
                val args = data.optJSONObject("args")?.toString(1) ?: data.optString("args")
                if (name == "todowrite") {
                    val todos = TodoParser.parseTodos(
                        data.optJSONObject("args") ?: JSONObject().put("todos", data.optJSONArray("args"))
                    )
                    if (todos.isNotEmpty()) _state.update { it.copy(todos = todos) }
                }
                val msg = ChatMessage(
                    id = "tool_" + data.optString("id", UUID.randomUUID().toString()),
                    role = MsgRole.TOOL, content = args, toolName = name, toolOutput = args,
                )
                _state.update { s ->
                    // Keep tool cards above the still-streaming assistant bubble.
                    val streamIdx = s.messages.indexOfFirst { it.id == streamMessageId }
                    val next = if (streamIdx >= 0) {
                        s.messages.toMutableList().apply { add(streamIdx, msg) }
                    } else s.messages + msg
                    s.copy(messages = next)
                }
            }
            "tool.result" -> {
                if (event.sessionId != null && current != null && event.sessionId != current) return
                val data = event.data ?: return
                val toolId = "tool_" + data.optString("id")
                val output = data.optString("output")
                _state.update { s ->
                    s.copy(messages = s.messages.map { m ->
                        if (m.id == toolId) m.copy(content = output, toolOutput = output) else m
                    })
                }
            }
            "todo.updated" -> {
                val todos = TodoParser.parseTodos(event.data)
                if (todos.isNotEmpty()) _state.update { it.copy(todos = todos) }
            }
            "permission.request" -> {
                val data = event.data ?: return
                val perm = PermissionRequest(
                    id = data.optString("id"),
                    sessionId = event.sessionId ?: "",
                    tool = data.optString("tool"),
                    target = data.optString("target"),
                )
                if (perm.id.isBlank()) return
                _state.update { s ->
                    if (s.permissions.any { it.id == perm.id }) s
                    else s.copy(permissions = s.permissions + perm)
                }
                if (_state.value.settings.notifications) {
                    Notifications.notify(
                        getApplication(), perm.id.hashCode(),
                        "Easy Dev — permission requested", "${perm.tool} → ${perm.target}",
                    )
                }
            }
            "permission.resolved" -> {
                val id = event.data?.optString("id") ?: return
                _state.update { s -> s.copy(permissions = s.permissions.filter { it.id != id }) }
            }
            "session.idle" -> {
                viewModelScope.launch { refreshSessions(openFirst = false) }
            }
        }
    }

    // ---- sessions ----------------------------------------------------------

    suspend fun refreshSessions(openFirst: Boolean) {
        val client = api
        if (client == null) {
            // Offline with no client (e.g. after disconnect): serve cache.
            val scope = cacheScope() ?: return
            val cached = offlineCache.loadSessions(scope)
            if (cached.isNotEmpty()) {
                _state.update { it.copy(sessions = cached, offline = true) }
            }
            return
        }
        runCatching { client.sessions() }.onSuccess { list ->
            _state.update { it.copy(sessions = list, offline = false) }
            persistSessions(list)
            if (openFirst && _state.value.currentSessionId == null && list.isNotEmpty()) {
                val last = store.lastSessionId.first()
                val target = list.firstOrNull { it.id == last } ?: list.first()
                openSession(target.id)
            } else if (openFirst && _state.value.currentSessionId != null &&
                _state.value.messages.isEmpty()
            ) {
                // Cache preload picked the session; fetch its live messages.
                openSession(_state.value.currentSessionId!!)
            }
        }.onFailure { e ->
            val scope = cacheScope()
            val cached = if (_state.value.sessions.isEmpty() && scope != null) {
                offlineCache.loadSessions(scope)
            } else _state.value.sessions
            _state.update {
                it.copy(
                    sessions = cached,
                    offline = cached.isNotEmpty() || it.offline,
                    error = e.message,
                )
            }
        }
    }

    fun refreshSessionsAsync() {
        viewModelScope.launch { refreshSessions(openFirst = false) }
    }

    fun newSession() {
        val client = api ?: return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null) }
            try {
                val s = client.createSession(
                    _state.value.settings.agent,
                    _state.value.settings.model.ifBlank { null },
                )
                refreshSessions(openFirst = false)
                _state.update {
                    it.copy(busy = false, currentSessionId = s.id, messages = emptyList(),
                        todos = emptyList(), screen = Screen.CHAT)
                }
                store.setLastSession(s.id)
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = e.message) }
            }
        }
    }

    fun openSession(id: String) {
        val client = api
        _state.update { it.copy(currentSessionId = id, screen = Screen.CHAT, busy = true, todos = emptyList()) }
        viewModelScope.launch {
            store.setLastSession(id)
            // Cache-first: paint instantly, then replace with live data.
            val scope = cacheScope()
            val cached = if (scope != null) offlineCache.loadMessages(scope, id)
            else emptyList()
            if (cached.isNotEmpty() && _state.value.currentSessionId == id) {
                _state.update { it.copy(messages = cached) }
            }
            if (client == null) {
                _state.update {
                    it.copy(busy = false, offline = cached.isNotEmpty() || it.offline,
                        messages = cached)
                }
                return@launch
            }
            try {
                val msgs = client.messages(id)
                if (_state.value.currentSessionId == id) {
                    _state.update { it.copy(messages = msgs, busy = false, offline = false) }
                } else {
                    _state.update { it.copy(busy = false) }
                }
                persistMessages(id, msgs)
            } catch (e: Exception) {
                // Keep cached messages on screen instead of blanking the chat.
                _state.update {
                    it.copy(
                        busy = false, error = e.message,
                        offline = cached.isNotEmpty() || it.offline,
                        messages = if (it.currentSessionId == id) cached else it.messages,
                    )
                }
            }
        }
    }

    fun deleteSession(session: SessionInfo) {
        val client = api ?: return
        viewModelScope.launch {
            try {
                client.deleteSession(session.id)
                cacheScope()?.let { offlineCache.removeSession(it, session.id) }
                if (_state.value.currentSessionId == session.id) {
                    _state.update { it.copy(currentSessionId = null, messages = emptyList()) }
                }
                refreshSessions(openFirst = false)
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    fun renameSession(session: SessionInfo, title: String) {
        if (title.isBlank()) return
        viewModelScope.launch {
            store.saveAlias(session.id, title.trim(), _state.value.aliases)
            // Server may not support rename yet; local alias keeps it working.
            runCatching { api?.renameSession(session.id, title.trim()) }
            refreshSessions(openFirst = false)
        }
    }

    fun forkSession(session: SessionInfo) {
        val client = api ?: return
        viewModelScope.launch {
            try {
                val forked = client.forkSession(session.id)
                refreshSessions(openFirst = false)
                openSession(forked.id)
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    fun shareSession(session: SessionInfo) {
        val client = api ?: return
        viewModelScope.launch {
            try {
                val url = client.shareSession(session.id)
                _state.update { it.copy(shareUrl = url) }
                refreshSessions(openFirst = false)
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    fun unshareSession(session: SessionInfo) {
        val client = api ?: return
        viewModelScope.launch {
            try {
                client.unshareSession(session.id)
                _state.update { it.copy(shareUrl = null) }
                refreshSessions(openFirst = false)
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    fun clearShareUrl() = _state.update { it.copy(shareUrl = null) }

    suspend fun exportSession(session: SessionInfo, format: String): Result<String> {
        val client = api ?: return Result.failure(ApiException("Not connected"))
        return runCatching { client.exportSession(session.id, format) }
    }

    fun revertSession(session: SessionInfo, redo: Boolean = false) {
        val client = api ?: return
        viewModelScope.launch {
            try {
                if (redo) client.redoSession(session.id) else client.undoSession(session.id)
                loadDiff()
                _state.update { it.copy(notice = if (redo) "Redo done" else "Reverted") }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    fun compactSession(session: SessionInfo) {
        val client = api ?: return
        viewModelScope.launch {
            try {
                client.compactSession(session.id)
                refreshSessions(openFirst = false)
                _state.update { it.copy(notice = "Compacted") }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    fun loadDiff() {
        val client = api ?: return
        val id = _state.value.currentSessionId ?: return
        viewModelScope.launch {
            try {
                val diff = client.sessionDiff(id)
                _state.update { it.copy(diff = diff) }
            } catch (e: Exception) {
                _state.update { it.copy(diff = null, error = e.message) }
            }
        }
    }

    fun clearDiff() = _state.update { it.copy(diff = null) }

    fun loadStats() {
        val client = api ?: return
        viewModelScope.launch {
            runCatching { client.stats() }.onSuccess { stats ->
                _state.update {
                    it.copy(
                        statsText = "sessions=${stats.optLong("sessions")} " +
                            "messages=${stats.optLong("messages")} " +
                            "cost=$${"%.4f".format(stats.optDouble("cost"))} " +
                            "in=${stats.optLong("inputTokens")} out=${stats.optLong("outputTokens")}"
                    )
                }
            }.onFailure { e -> _state.update { it.copy(error = e.message) } }
        }
    }

    // ---- chat --------------------------------------------------------------

    fun send(text: String, imageUri: Uri? = null) {
        var prompt = text.trim()
        val codingAtts = _state.value.codingAttachments
        if (prompt.isEmpty() && imageUri == null && codingAtts.isEmpty()) return
        if (_state.value.uploadingCodingAttachment) {
            _state.update {
                it.copy(notice = Strings.t(it.settings.language, "uploading"))
            }
            return
        }
        // Non-image attachments (video/voice/file) were analyzed on
        // upload; fold their extracted text into the coding prompt.
        val extracted = codingAtts.mapNotNull { att ->
            att.uploaded?.extractedText?.takeIf { it.isNotBlank() }
                ?.let { "[${att.name}]\n$it" }
        }
        if (extracted.isNotEmpty()) {
            prompt = (prompt + "\n\n" + extracted.joinToString("\n\n")).trim()
        }
        val firstImage = codingAtts.firstOrNull { it.kind == AttachmentKind.IMAGE }
        val effectiveImageUri = imageUri ?: firstImage?.uri
        val messageAttachments = codingAtts.map { att ->
            MessageAttachment(
                kind = when (att.kind) {
                    AttachmentKind.IMAGE -> "image"
                    AttachmentKind.VIDEO -> "video"
                    AttachmentKind.AUDIO -> "audio"
                    else -> "file"
                },
                name = att.name, mime = att.mime, uri = att.uri?.toString(),
                imageBase64 = att.dataUri
                    ?.substringAfter("base64,", "")?.takeIf { it.isNotBlank() },
            )
        } + listOfNotNull(imageUri?.let {
            MessageAttachment(kind = "image", uri = it.toString())
        })
        if (codingAtts.isNotEmpty()) {
            _state.update { it.copy(codingAttachments = emptyList()) }
        }
        if (prompt.startsWith("!") && prompt.length > 1) {
            requestRun(prompt.drop(1).trim())
            return
        }
        if (prompt.startsWith("/run ") && prompt.length > 5) {
            requestRun(prompt.removePrefix("/run ").trim())
            return
        }
        lastPrompt = prompt
        sendJob?.cancel()
        sendJob = viewModelScope.launch {
            val client = api
            if (client == null) {
                _state.update { it.copy(error = "Not connected") }
                return@launch
            }
            var imageBase64: String? = null
            var imageMime = "image/jpeg"
            if (effectiveImageUri != null) {
                val encoded = encodeImage(effectiveImageUri)
                imageBase64 = encoded?.first
                imageMime = encoded?.second ?: imageMime
            }
            lastImageBase64 = imageBase64
            lastImageMime = imageMime
            doSend(client, prompt, imageBase64, imageMime, messageAttachments)
        }
    }

    fun retryLast() {
        val prompt = lastPrompt ?: return
        val client = api ?: return
        sendJob?.cancel()
        sendJob = viewModelScope.launch { doSend(client, prompt, lastImageBase64, lastImageMime) }
    }

    private suspend fun doSend(
        client: Api, prompt: String, imageBase64: String?, imageMime: String,
        messageAttachments: List<MessageAttachment> = emptyList(),
    ) {
        _state.update { it.copy(sending = true, error = null) }
        try {
            var sessionId = _state.value.currentSessionId
            if (sessionId == null) {
                val created = client.createSession(
                    _state.value.settings.agent,
                    _state.value.settings.model.ifBlank { null },
                )
                sessionId = created.id
                _state.update { it.copy(currentSessionId = sessionId) }
                store.setLastSession(sessionId)
                refreshSessions(openFirst = false)
            }
            val userMsg = ChatMessage(
                id = "local_" + UUID.randomUUID().toString(),
                role = MsgRole.USER, content = prompt,
                created = System.currentTimeMillis(),
                attachments = messageAttachments,
            )
            val streamId = "stream_" + UUID.randomUUID().toString()
            streamMessageId = streamId
            val streamMsg = ChatMessage(
                id = streamId, role = MsgRole.ASSISTANT, content = "",
                created = System.currentTimeMillis(), streaming = true,
            )
            _state.update { it.copy(messages = it.messages + userMsg + streamMsg) }

            val profile = _state.value.activeProfile
            val startUpdated = _state.value.currentSession?.updated ?: System.currentTimeMillis()
            if (profile != null && _state.value.settings.notifications) {
                MonitorWorker.enqueue(getApplication(), profile, sessionId, startUpdated)
            }

            val sendStartedAt = System.currentTimeMillis()
            val finalContent = client.sendMessage(
                sessionId = sessionId,
                text = prompt.ifBlank { "Describe this image." },
                agent = _state.value.settings.agent,
                model = _state.value.settings.model.ifBlank { null },
                autoApprove = _state.value.settings.autoApprove,
                imageBase64 = imageBase64,
                imageMime = imageMime,
            )
            _state.update { s ->
                s.copy(messages = s.messages.map { m ->
                    if (m.id == streamId) {
                        m.copy(
                            content = m.content.ifBlank { finalContent },
                            streaming = false,
                            routeModel = _state.value.settings.model.ifBlank {
                                _state.value.currentSession?.model
                                    ?: _state.value.defaultModel.ifBlank { null }
                            },
                            routeLatencyMs =
                                System.currentTimeMillis() - sendStartedAt,
                        )
                    } else m
                }.filter { !(it.id == streamId && it.content.isBlank()) })
            }
            persistMessages(sessionId, _state.value.messages)
            if (_state.value.settings.notifications) {
                Notifications.notify(
                    getApplication(), sessionId.hashCode(),
                    "Easy Dev — finished",
                    finalContent.take(140).ifBlank { "Done" },
                )
            }
            refreshSessions(openFirst = false)
        } catch (e: CancellationException) {
            _state.update { s ->
                s.copy(messages = s.messages.map { m ->
                    if (m.streaming) m.copy(streaming = false, content = m.content + "\n[stopped]") else m
                })
            }
            throw e
        } catch (e: Exception) {
            val streamId = streamMessageId
            // status 0 = transport failure (timeout/unreachable), not an
            // HTTP/model error from a reachable server.
            val networkFailure = (e as? ApiException)?.status == 0
            _state.update { s ->
                s.copy(
                    error = e.message,
                    offline = networkFailure || s.offline,
                    messages = s.messages.map { m ->
                        if (m.id == streamId) {
                            m.copy(streaming = false, error = true,
                                content = m.content.ifBlank { e.message ?: "Error" })
                        } else m
                    },
                )
            }
            _state.value.currentSessionId?.let { persistMessages(it, _state.value.messages) }
        } finally {
            streamMessageId = null
            _state.update { it.copy(sending = false) }
        }
    }

    fun abort() {
        val sessionId = _state.value.currentSessionId
        sendJob?.cancel()
        _state.update { it.copy(sending = false) }
        if (sessionId != null) {
            viewModelScope.launch { runCatching { api?.abortSession(sessionId) } }
        }
    }

    private fun encodeImage(uri: Uri): Pair<String, String>? {
        return try {
            val resolver = getApplication<Application>().contentResolver
            val mime = resolver.getType(uri) ?: "image/jpeg"
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            // Cap at ~4 MB to keep the request sane.
            val capped = if (bytes.size > 4 * 1024 * 1024) bytes.copyOf(4 * 1024 * 1024) else bytes
            Base64.encodeToString(capped, Base64.NO_WRAP) to mime
        } catch (e: Exception) {
            null
        }
    }

    // ---- permissions ---------------------------------------------------------

    fun answerPermission(perm: PermissionRequest, reply: String) {
        _state.update { s -> s.copy(permissions = s.permissions.filter { it.id != perm.id }) }
        viewModelScope.launch {
            try {
                api?.answerPermission(perm.id, reply)
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    // ---- files ---------------------------------------------------------------

    fun loadFiles(query: String = "") {
        val client = api ?: return
        _state.update { it.copy(filesLoading = true) }
        viewModelScope.launch {
            try {
                val files = client.files(query)
                _state.update { it.copy(files = files, filesLoading = false) }
            } catch (e: Exception) {
                _state.update { it.copy(filesLoading = false, error = e.message) }
            }
        }
    }

    suspend fun searchFiles(query: String): List<String> =
        runCatching { api?.files(query) ?: emptyList() }.getOrDefault(emptyList())

    fun openFile(path: String) {
        val client = api ?: return
        _state.update { it.copy(fileContentPath = path, fileContent = null, busy = true) }
        viewModelScope.launch {
            try {
                val content = client.fileContent(path)
                _state.update { it.copy(fileContent = content, busy = false) }
            } catch (e: Exception) {
                _state.update { it.copy(fileContent = e.message ?: "Error", busy = false) }
            }
        }
    }

    fun closeFile() = _state.update { it.copy(fileContentPath = null, fileContent = null) }

    // ---- terminal --------------------------------------------------------------

    fun clearTerminal() =
        _state.update { it.copy(terminalLog = emptyList(), terminalBusy = false) }

    /**
     * /run approval card: nothing executes until the user confirms in
     * the chat (UnifiedChat shows the dialog for [UiState.pendingRunCommand]).
     */
    fun requestRun(command: String) {
        val cmd = command.trim().removePrefix("!")
        if (cmd.isBlank()) return
        _state.update { it.copy(pendingRunCommand = cmd) }
    }

    fun confirmRun() {
        val cmd = _state.value.pendingRunCommand ?: return
        _state.update { it.copy(pendingRunCommand = null) }
        runTerminal(cmd, fromChat = true)
    }

    fun cancelRun() = _state.update { it.copy(pendingRunCommand = null) }

    /** Text shared into the app: prefill the composer, never auto-send. */
    fun onSharedText(text: String) {
        if (text.isBlank()) return
        _state.update {
            it.copy(
                sharedDraft = text,
                screen = if (it.screen == Screen.AUTH) it.screen else Screen.CHAT,
                target = if (it.accountEmail != null) {
                    ChatTarget.ASSISTANT
                } else it.target,
            )
        }
    }

    fun consumeSharedDraft(): String? {
        val draft = _state.value.sharedDraft
        if (draft != null) _state.update { it.copy(sharedDraft = null) }
        return draft
    }

    /**
     * Clear image intent only («یه عکس از ... بساز/بکش», "draw/generate
     * an image of ..."). Ambiguous mentions of a picture stay text chat.
     */
    private fun isImageRequest(prompt: String): Boolean {
        val p = prompt.lowercase()
        val fa = ("عکس" in p || "تصویر" in p) &&
            ("بساز" in p || "بکش" in p || "درست کن" in p || "تولید کن" in p)
        val en = Regex(
            "^(please )?(draw|generate|create|make) (an? )?(image|picture|photo)\\b",
        ).containsMatchIn(p)
        return fa || en
    }

    /**
     * @bot-name message / #channel-name message from the assistant
     * composer: resolve by (longest) name against the team snapshot,
     * send, and show the reply inline in this chat. Approvals the bot
     * raises stay in the team conversation (drawer), as on the web.
     */
    private fun routeTeamMention(prompt: String) {
        val isChannel = prompt.startsWith("#")
        val body = prompt.drop(1).trim()
        if (body.isBlank()) return
        viewModelScope.launch {
            val lang = _state.value.settings.language
            try {
                val team = teamApi() ?: throw ApiException(
                    Strings.t(lang, "login_required_assistant"),
                )
                val snapshot = team.snapshot()
                // Longest name that prefixes the text wins, so bot names
                // with spaces still route; the rest is the message.
                fun match(name: String): String? {
                    if (!body.startsWith(name, ignoreCase = true)) return null
                    val rest = body.drop(name.length)
                    return if (rest.isEmpty() || rest.first().isWhitespace()) {
                        rest.trim()
                    } else null
                }
                val userMsg = ChatMessage(
                    id = "team_user_" + UUID.randomUUID().toString(),
                    role = MsgRole.USER, content = prompt,
                    created = System.currentTimeMillis(),
                )
                val replies: List<com.easydev.app.data.TeamMessage>
                val author: String
                if (isChannel) {
                    val channel = snapshot.channels
                        .filter { match(it.name) != null }
                        .maxByOrNull { it.name.length }
                        ?: throw ApiException(Strings.t(lang, "team_not_found"))
                    author = channel.name
                    replies = team.sendChannelMessage(
                        channel.id, match(channel.name).orEmpty(),
                    )
                } else {
                    val bot = snapshot.bots
                        .filter { match(it.name) != null }
                        .maxByOrNull { it.name.length }
                        ?: throw ApiException(Strings.t(lang, "team_not_found"))
                    author = bot.name
                    replies = team.sendBotMessage(bot.id, match(bot.name).orEmpty())
                }
                val replyText = replies
                    .filter { it.role != "user" && it.content.isNotBlank() }
                    .joinToString("\n\n") { it.content }
                _state.update {
                    it.copy(
                        zenMessages = it.zenMessages + userMsg + ChatMessage(
                            id = "team_reply_" + UUID.randomUUID().toString(),
                            role = MsgRole.ASSISTANT,
                            content = replyText.ifBlank { "…" },
                            created = System.currentTimeMillis(),
                            routeModel = author,
                        ),
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    fun runTerminal(command: String, fromChat: Boolean = false) {
        val cmd = command.trim().removePrefix("!")
        if (cmd.isBlank() || _state.value.terminalBusy) return
        if (cmd == "clear") {
            clearTerminal()
            return
        }
        val client = api
        // Assistant conversation: run on the companion shell
        // (POST /terminal/run). Coding conversation: the session server.
        val assistantTerminal =
            _state.value.target == ChatTarget.ASSISTANT &&
            _state.value.accountEmail != null
        _state.update {
            it.copy(
                terminalBusy = true,
                terminalLog = it.terminalLog + "$ $cmd",
                screen = if (fromChat) it.screen else Screen.TERMINAL,
            )
        }
        viewModelScope.launch {
            try {
                if (assistantTerminal) {
                    // Termux-style tab: companion shell via
                    // POST /terminal/run (ZenApi adds auth + 401 refresh).
                    val zen = zenApi() ?: throw ApiException("Not logged in")
                    val result = zen.terminalRun(cmd)
                    val lines = buildList {
                        if (result.output.isNotBlank()) add(result.output)
                        if (result.exitCode != null && result.exitCode != 0) {
                            add("[exit ${result.exitCode}]")
                        }
                        if (isEmpty()) add("(no output)")
                    }
                    _state.update {
                        it.copy(
                            terminalBusy = false,
                            terminalLog = it.terminalLog + lines,
                            terminalCwd = result.cwd?.takeIf { c -> c.isNotBlank() }
                                ?: it.terminalCwd,
                            zenMessages = if (fromChat) {
                                it.zenMessages + ChatMessage(
                                    id = "term_" + UUID.randomUUID().toString(),
                                    role = MsgRole.TOOL,
                                    content = lines.joinToString("\n"),
                                    toolName = "\$ $cmd",
                                    toolOutput = lines.joinToString("\n"),
                                )
                            } else it.zenMessages,
                        )
                    }
                    return@launch
                }
                if (client == null) throw ApiException("Not connected")
                val output = try {
                    client.terminal(cmd, _state.value.currentSessionId, _state.value.settings.autoApprove)
                } catch (e: ApiException) {
                    if (e.status == 404) {
                        // Fallback: ask the agent to run it in the session.
                        var sessionId = _state.value.currentSessionId
                        if (sessionId == null) {
                            val created = client.createSession(_state.value.settings.agent, null)
                            sessionId = created.id
                            _state.update { it.copy(currentSessionId = sessionId) }
                        }
                        client.sendMessage(
                            sessionId,
                            "Run this shell command and reply with only its output:\n```sh\n$cmd\n```",
                            _state.value.settings.agent,
                            _state.value.settings.model.ifBlank { null },
                            autoApprove = _state.value.settings.autoApprove,
                        )
                    } else throw e
                }
                _state.update {
                    it.copy(terminalBusy = false, terminalLog = it.terminalLog + output.ifBlank { "(no output)" })
                }
                if (fromChat) {
                    val msg = ChatMessage(
                        id = "term_" + UUID.randomUUID().toString(),
                        role = MsgRole.TOOL, content = output,
                        toolName = "!$cmd", toolOutput = output,
                    )
                    _state.update { it.copy(messages = it.messages + msg) }
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(terminalBusy = false, terminalLog = it.terminalLog + (e.message ?: "Error"))
                }
            }
        }
    }

    // ---- git -------------------------------------------------------------------

    fun git(action: String, commitMessage: String = "") {
        val client = api ?: return
        _state.update { it.copy(gitBusy = true, error = null) }
        viewModelScope.launch {
            try {
                val output = when (action) {
                    "status" -> client.gitStatus()
                    "diff" -> client.gitDiff()
                    "branch" -> client.gitBranches()
                    "commit" -> client.gitCommit(commitMessage, _state.value.settings.autoApprove)
                    "push" -> client.gitPush(_state.value.settings.autoApprove)
                    else -> ""
                }
                _state.update { it.copy(gitBusy = false, gitOutput = output.ifBlank { "(empty)" }) }
            } catch (e: ApiException) {
                val hint = if (e.status == 404) {
                    "\n\nThis server version has no /git endpoint yet. " +
                        "Use the session Diff button, or ask the agent / terminal to run git."
                } else ""
                _state.update { it.copy(gitBusy = false, gitOutput = "${e.message}$hint") }
            } catch (e: Exception) {
                _state.update { it.copy(gitBusy = false, gitOutput = e.message ?: "Error") }
            }
        }
    }

    // ---- misc --------------------------------------------------------------------

    fun clearCache() {
        viewModelScope.launch {
            store.clearCache()
            offlineCache.clearAll()
            _state.update {
                it.copy(aliases = emptyMap(), notice = Strings.t(it.settings.language, "cache_cleared"))
            }
        }
    }

    override fun onCleared() {
        stopEvents()
        ttsSpeaker?.shutdown()
        super.onCleared()
    }

    private companion object {
        const val MAX_ATTACHMENT_BYTES = 25 * 1024 * 1024
    }
}
