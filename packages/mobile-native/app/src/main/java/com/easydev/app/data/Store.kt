package com.easydev.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.dataStore by preferencesDataStore(name = "easydev")

/** DataStore-backed persistence: server profiles, settings, local title aliases. */
class Store(private val context: Context) {

    private object Keys {
        val profiles = stringPreferencesKey("profiles_json")
        val activeProfile = stringPreferencesKey("active_profile_id")
        val language = stringPreferencesKey("language")
        val theme = stringPreferencesKey("theme")
        val fontScale = floatPreferencesKey("font_scale")
        val notifications = booleanPreferencesKey("notifications")
        val biometric = booleanPreferencesKey("biometric_lock")
        val autoApprove = booleanPreferencesKey("auto_approve")
        val agent = stringPreferencesKey("agent")
        val model = stringPreferencesKey("model")
        val aliases = stringPreferencesKey("title_aliases_json")
        val lastSession = stringPreferencesKey("last_session_id")
        val mode = stringPreferencesKey("connection_mode") // companion | direct
        val companionUrl = stringPreferencesKey("companion_url")
        val companionEmail = stringPreferencesKey("companion_email")
        val companionName = stringPreferencesKey("companion_name")
        val accessToken = stringPreferencesKey("companion_access_token")
        val refreshToken = stringPreferencesKey("companion_refresh_token")
        val companionServerId = stringPreferencesKey("companion_server_id")
        val providerKeys = stringPreferencesKey("provider_keys_json")
        val appMode = stringPreferencesKey("app_mode")
        val zenModel = stringPreferencesKey("zen_model")
        val ttsEnabled = booleanPreferencesKey("tts_enabled")
        val connectAiSeen = booleanPreferencesKey("connect_ai_seen")
    }

    data class CompanionSession(
        val url: String,
        val email: String,
        val name: String?,
        val accessToken: String,
        val refreshToken: String,
        val serverId: Long?,
    )

    val profiles: Flow<List<ServerProfile>> = context.dataStore.data.map { prefs ->
        parseProfiles(prefs[Keys.profiles])
    }

    val activeProfileId: Flow<String?> = context.dataStore.data.map { it[Keys.activeProfile] }

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            language = prefs[Keys.language] ?: "fa",
            theme = prefs[Keys.theme] ?: "dark",
            fontScale = prefs[Keys.fontScale] ?: 1.0f,
            notifications = prefs[Keys.notifications] ?: true,
            biometricLock = prefs[Keys.biometric] ?: false,
            autoApprove = prefs[Keys.autoApprove] ?: false,
            agent = prefs[Keys.agent] ?: "build",
            model = prefs[Keys.model] ?: "",
            appMode = prefs[Keys.appMode] ?: "assistant",
            zenModel = prefs[Keys.zenModel] ?: "",
            ttsEnabled = prefs[Keys.ttsEnabled] ?: false,
            connectAiSeen = prefs[Keys.connectAiSeen] ?: false,
        )
    }

    val titleAliases: Flow<Map<String, String>> = context.dataStore.data.map { prefs ->
        parseAliases(prefs[Keys.aliases])
    }

    val lastSessionId: Flow<String?> = context.dataStore.data.map { it[Keys.lastSession] }

    val connectionMode: Flow<String> = context.dataStore.data.map { it[Keys.mode] ?: "companion" }

    val companionSession: Flow<CompanionSession?> = context.dataStore.data.map { prefs ->
        val access = prefs[Keys.accessToken]
        val email = prefs[Keys.companionEmail]
        if (access.isNullOrBlank() || email.isNullOrBlank()) null
        else CompanionSession(
            url = com.easydev.app.domain.CompanionDefaults.migrate(prefs[Keys.companionUrl] ?: com.easydev.app.domain.CompanionDefaults.DEFAULT_URL),
            email = email,
            name = prefs[Keys.companionName],
            accessToken = access,
            refreshToken = prefs[Keys.refreshToken] ?: "",
            serverId = prefs[Keys.companionServerId]?.toLongOrNull(),
        )
    }

    val providerKeys: Flow<Map<String, String>> = context.dataStore.data.map { prefs ->
        parseAliases(prefs[Keys.providerKeys])
    }

    suspend fun saveCompanionSession(session: CompanionSession) {
        context.dataStore.edit { prefs ->
            prefs[Keys.mode] = "companion"
            prefs[Keys.companionUrl] = session.url
            prefs[Keys.companionEmail] = session.email
            if (session.name != null) prefs[Keys.companionName] = session.name
            else prefs.remove(Keys.companionName)
            prefs[Keys.accessToken] = session.accessToken
            prefs[Keys.refreshToken] = session.refreshToken
            // Never inherit the previous account's selected server id.
            if (session.serverId != null) prefs[Keys.companionServerId] = session.serverId.toString()
            else prefs.remove(Keys.companionServerId)
        }
    }

    suspend fun clearCompanionSession() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.accessToken)
            prefs.remove(Keys.refreshToken)
            prefs.remove(Keys.companionServerId)
            prefs.remove(Keys.companionEmail)
            prefs.remove(Keys.companionName)
        }
    }

    /** Per-account leftovers that must not leak into the next account. */
    suspend fun clearAccountLocalState() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.lastSession)
            prefs.remove(Keys.aliases)
        }
    }

    suspend fun setConnectionMode(mode: String) {
        context.dataStore.edit { it[Keys.mode] = mode }
    }

    suspend fun saveProviderKey(provider: String, key: String, current: Map<String, String>) {
        val next = if (key.isBlank()) current - provider else current + (provider to key)
        val obj = JSONObject()
        for ((k, v) in next) obj.put(k, v)
        context.dataStore.edit { it[Keys.providerKeys] = obj.toString() }
    }

    suspend fun saveProfiles(list: List<ServerProfile>, activeId: String?) {
        val arr = JSONArray()
        for (p in list) {
            arr.put(JSONObject().put("id", p.id).put("name", p.name).put("url", p.url).put("token", p.token))
        }
        context.dataStore.edit { prefs ->
            prefs[Keys.profiles] = arr.toString()
            if (activeId != null) prefs[Keys.activeProfile] = activeId else prefs.remove(Keys.activeProfile)
        }
    }

    suspend fun setActiveProfile(id: String?) {
        context.dataStore.edit { prefs ->
            if (id != null) prefs[Keys.activeProfile] = id else prefs.remove(Keys.activeProfile)
        }
    }

    suspend fun saveSettings(s: AppSettings) {
        context.dataStore.edit { prefs ->
            prefs[Keys.language] = s.language
            prefs[Keys.theme] = s.theme
            prefs[Keys.fontScale] = s.fontScale
            prefs[Keys.notifications] = s.notifications
            prefs[Keys.biometric] = s.biometricLock
            prefs[Keys.autoApprove] = s.autoApprove
            prefs[Keys.agent] = s.agent
            prefs[Keys.model] = s.model
            prefs[Keys.appMode] = s.appMode
            prefs[Keys.zenModel] = s.zenModel
            prefs[Keys.ttsEnabled] = s.ttsEnabled
            prefs[Keys.connectAiSeen] = s.connectAiSeen
        }
    }

    suspend fun saveAlias(sessionId: String, title: String, current: Map<String, String>) {
        val next = current + (sessionId to title)
        val obj = JSONObject()
        for ((k, v) in next) obj.put(k, v)
        context.dataStore.edit { it[Keys.aliases] = obj.toString() }
    }

    suspend fun setLastSession(id: String?) {
        context.dataStore.edit { prefs ->
            if (id != null) prefs[Keys.lastSession] = id else prefs.remove(Keys.lastSession)
        }
    }

    /** Clears cached data (aliases/last session + app cache dir), keeps profiles/settings. */
    suspend fun clearCache() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.aliases)
            prefs.remove(Keys.lastSession)
        }
        runCatching { context.cacheDir.deleteRecursively() }
        runCatching { context.externalCacheDir?.deleteRecursively() }
    }

    private fun parseProfiles(json: String?): List<ServerProfile> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                ServerProfile(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    url = o.optString("url"),
                    token = o.optString("token"),
                )
            }.filter { it.id.isNotEmpty() && it.url.isNotEmpty() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun parseAliases(json: String?): Map<String, String> {
        if (json.isNullOrBlank()) return emptyMap()
        return try {
            val obj = JSONObject(json)
            obj.keys().asSequence().associateWith { obj.optString(it) }
        } catch (e: Exception) {
            emptyMap()
        }
    }
}
