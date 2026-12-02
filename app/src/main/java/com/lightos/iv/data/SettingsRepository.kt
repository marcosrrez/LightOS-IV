package com.lightos.iv.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.lightos.iv.design.Surface
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.net.URL

/** Agent provider config. Claude, or any OpenAI-compatible endpoint. */
data class AgentConfig(
    val baseUrl: String = CLAUDE_URL,
    val model: String = CLAUDE_MODEL,
    val apiKey: String = "",
    /** Turned off by the owner. A server on this phone needs no key, so removing the key isn't enough. */
    val off: Boolean = false,
) {
    private val address: URL? get() = runCatching { URL(baseUrl.trim()) }.getOrNull()

    /** The whole host: "localhost.example.com" is someone else's. */
    /** Anthropic's own address, and only over HTTPS. */
    val isClaude: Boolean get() = address?.let { it.protocol == "https" && it.host.lowercase() == "api.anthropic.com" } == true
    val isLocal: Boolean get() = address?.host?.lowercase() in ON_THIS_PHONE
    val isReady: Boolean
        get() = !off && baseUrl.isNotBlank() && model.isNotBlank() && (apiKey.isNotBlank() || isLocal)

    enum class Part { Address, Model, Key }

    /** What still needs the owner, and what to tell them. Null when it can be saved. */
    fun missing(): Pair<Part, String>? {
        val url = address
        val host = url?.host.orEmpty()
        val reachable = host.isNotEmpty() && host.none { it.isWhitespace() } &&
            (url?.protocol == "https" || (url?.protocol == "http" && isLocal))
        return when {
            baseUrl.isBlank() -> Part.Address to "Add a service address."
            !reachable -> Part.Address to "Use an https:// address, or http:// for a server on this phone."
            model.isBlank() -> Part.Model to "Add a model name."
            // Anthropic doesn't let other apps use a plan's sign-in, so only an API key will do.
            isClaude && apiKey.trim().startsWith("sk-ant-oat") ->
                Part.Key to "That’s a Claude sign-in token, not an API key. Create an API key in Claude Console."
            apiKey.isBlank() && !isLocal -> Part.Key to "Add an API key. It can only be blank for a server on this phone."
            else -> null
        }
    }

    /**
     * Early builds saved OpenAI's address as the default before anything was set up. Saving
     * needs a key, so that address with no key was never chosen: it becomes Claude's.
     */
    fun withoutOldDefault(): AgentConfig =
        if (baseUrl.trim().trimEnd('/') == OLD_DEFAULT_URL && apiKey.isBlank()) copy(baseUrl = CLAUDE_URL, model = CLAUDE_MODEL)
        else this

    companion object {
        private const val OLD_DEFAULT_URL = "https://api.openai.com/v1"
        const val CLAUDE_URL = "https://api.anthropic.com"
        const val CLAUDE_MODEL = "claude-sonnet-5-5"

        /** As in network_security_config.xml. */
        private val ON_THIS_PHONE = setOf("localhost", "127.0.0.1", "10.0.2.2")
    }
}

/**
 * Settings, read once synchronously at startup (a few ms) so the first frame already uses
 * the saved surface instead of flashing the default one.
 */
class SettingsRepository(context: Context) {
    private val store = safePreferences(context, "lightos_settings", mustKeepCopy = false)
    private val secrets = SecretStore(context)
    private val searchSecrets = SecretStore(context, "search_key")
    private val keyLock = Mutex()
    private var keyReplaced = false
    // With no space left, a change lasts until LightOS restarts. It must never crash home.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> })
    private val json = Json { ignoreUnknownKeys = true }
    private val slotSerializer = ListSerializer(HomeSlot.serializer())
    private val ritualSerializer = ListSerializer(Ritual.serializer())

    private val initial: Preferences = runBlocking { store.data.first() }

    private val _surface = MutableStateFlow(Surface.fromKey(initial[SURFACE]))
    val surface: StateFlow<Surface> = _surface.asStateFlow()

    private val _agentConfig = MutableStateFlow(
        AgentConfig(
            baseUrl = initial[BASE_URL] ?: AgentConfig().baseUrl,
            model = initial[MODEL] ?: AgentConfig().model,
            apiKey = initial[API_KEY] ?: "",
            off = initial[ASSISTANT_OFF] ?: false,
        )
    )
    val agentConfig: StateFlow<AgentConfig> = _agentConfig.asStateFlow()

    /** Null until first run has chosen defaults. */
    private val _slots = MutableStateFlow(
        initial[SLOTS]?.let { raw ->
            // A word that can't be read is left out; only a list with nothing readable starts over.
            json.decodeEach(HomeSlot.serializer(), raw).let { d -> d.items.takeIf { it.isNotEmpty() || d.complete } }
        }
    )
    val slots: StateFlow<List<HomeSlot>?> = _slots.asStateFlow()

    private val _focusEndsAt = MutableStateFlow(initial[FOCUS_END] ?: 0L)
    val focusEndsAt: StateFlow<Long> = _focusEndsAt.asStateFlow()

    /** Where weather is for when no place is named. Typed by the owner, never from location. */
    private val _weatherPlace = MutableStateFlow(initial[WEATHER_PLACE])
    val weatherPlace: StateFlow<String?> = _weatherPlace.asStateFlow()

    /** The owner's Brave Search API key, for web results shown in LightOS. Null shows them in the browser. */
    private val _searchKey = MutableStateFlow<String?>(null)
    val searchKey: StateFlow<String?> = _searchKey.asStateFlow()

    /** False when it couldn't be saved securely; it then lasts until LightOS restarts. Null removes it. */
    @Volatile private var searchKeyReplaced = false

    suspend fun setSearchKey(key: String?): Boolean = withContext(Dispatchers.IO + NonCancellable) {
        searchKeyReplaced = true
        _searchKey.value = key
        searchSecrets.write(key.orEmpty())
    }

    /** Null or blank forgets it. */
    fun setWeatherPlace(place: String?) {
        val clean = place?.trim()?.takeIf { it.isNotEmpty() }
        _weatherPlace.value = clean
        scope.launch { store.edit { if (clean == null) it.remove(WEATHER_PLACE) else it[WEATHER_PLACE] = clean } }
    }

    var focusFinishedAt: Long = initial[FOCUS_FINISHED] ?: 0L
        private set

    fun setFocusFinishedAt(epochMs: Long) {
        focusFinishedAt = epochMs
        scope.launch { store.edit { it[FOCUS_FINISHED] = epochMs } }
    }

    private val _homeLayout = MutableStateFlow(
        initial[HOME_LAYOUT]?.let { runCatching { json.decodeFromString(HomeLayoutConfig.serializer(), it) }.getOrNull() }
            ?: HomeLayoutConfig()
    )
    val homeLayout: StateFlow<HomeLayoutConfig> = _homeLayout.asStateFlow()

    private val _rituals = MutableStateFlow(
        initial[RITUALS]?.let { json.decodeEach(Ritual.serializer(), it).items }.orEmpty()
    )
    val rituals: StateFlow<List<Ritual>> = _rituals.asStateFlow()

    /** Whether the daily report opens by itself each morning and evening. */
    private val _autoReport = MutableStateFlow(
        // Off until asked for. Anyone already using LightOS before 10.10 keeps what they had.
        initial[AUTO_REPORT] ?: (initial[SLOTS] != null)
    )
    val autoReport: StateFlow<Boolean> = _autoReport.asStateFlow()

    /** Packages the owner asked to pause before opening. */
    private val _paused = MutableStateFlow(initial[PAUSED].orEmpty())
    val paused: StateFlow<Set<String>> = _paused.asStateFlow()

    fun setPaused(packageName: String, on: Boolean) {
        _paused.update { if (on) it + packageName else it - packageName }
        scope.launch { store.edit { it[PAUSED] = _paused.value } }
    }

    /** Permissions the owner turned down. Android may not ask for them again. */
    private val _refused = MutableStateFlow(initial[REFUSED].orEmpty())
    val refused: StateFlow<Set<String>> = _refused.asStateFlow()

    fun setRefused(permission: String, on: Boolean) {
        _refused.update { if (on) it + permission else it - permission }
        scope.launch { store.edit { it[REFUSED] = _refused.value } }
    }

    /** Key of the last report that opened by itself. See [DailyReport.key]. */
    var lastReport: String? = initial[LAST_REPORT]
        private set

    init {
        // Off the main thread, so the key never delays the first frame.
        // Written down now, so a new owner isn't mistaken for an earlier one next time.
        if (initial[AUTO_REPORT] == null) {
            val start = _autoReport.value
            scope.launch { store.edit { if (it[AUTO_REPORT] == null) it[AUTO_REPORT] = start } }
        }
        scope.launch { keyLock.withLock { if (!keyReplaced) loadKey() } }
        scope.launch {
            val saved = searchSecrets.read()
            if (!searchKeyReplaced) _searchKey.value = saved
            if (initial[SEARCH_SERVER] != null) store.edit { it.remove(SEARCH_SERVER) }
        }
    }

    private suspend fun loadKey() {
        // Up to 10.7 the key sat unencrypted beside the other settings. It's only removed
        // from there once the encrypted copy reads back.
        val plain = initial[API_KEY]
        if (plain == null) {
            secrets.read()?.let { key -> _agentConfig.update { it.copy(apiKey = key) } }
        } else if (secrets.write(plain)) {
            store.edit { it.remove(API_KEY) }
        }
        _agentConfig.update { it.withoutOldDefault() }
    }

    fun setRituals(rituals: List<Ritual>) {
        _rituals.value = rituals
        scope.launch { store.edit { it[RITUALS] = json.encodeToString(ritualSerializer, rituals) } }
    }

    fun setAutoReport(on: Boolean) {
        _autoReport.value = on
        scope.launch { store.edit { it[AUTO_REPORT] = on } }
    }

    fun markReportShown(key: String) {
        lastReport = key
        scope.launch { store.edit { it[LAST_REPORT] = key } }
    }

    fun setSurface(surface: Surface) {
        _surface.value = surface
        scope.launch { store.edit { it[SURFACE] = surface.key } }
    }

    fun setHomeLayout(config: HomeLayoutConfig) {
        _homeLayout.value = config
        scope.launch { store.edit { it[HOME_LAYOUT] = json.encodeToString(HomeLayoutConfig.serializer(), config) } }
    }

    fun updateHomeLayout(transform: (HomeLayoutConfig) -> HomeLayoutConfig) {
        setHomeLayout(transform(_homeLayout.value))
    }

    /** False when it couldn't all be saved securely. It then lasts until LightOS restarts. */
    suspend fun setAgentConfig(config: AgentConfig): Boolean = withContext(Dispatchers.IO + NonCancellable) {
        keyLock.withLock {
            keyReplaced = true
            _agentConfig.value = config
            val secured = secrets.write(config.apiKey)
            val saved = runCatching {
                store.edit {
                    it[BASE_URL] = config.baseUrl
                    it[MODEL] = config.model
                    it[ASSISTANT_OFF] = config.off
                    it.remove(API_KEY)
                }
            }.isSuccess
            secured && saved
        }
    }

    fun setSlots(slots: List<HomeSlot>) {
        _slots.value = slots
        scope.launch { store.edit { it[SLOTS] = json.encodeToString(slotSerializer, slots) } }
    }

    fun setFocusEndsAt(epochMs: Long) {
        _focusEndsAt.value = epochMs
        scope.launch { store.edit { it[FOCUS_END] = epochMs } }
    }

    companion object {
        private val SURFACE = stringPreferencesKey("surface")
        private val BASE_URL = stringPreferencesKey("base_url")
        private val MODEL = stringPreferencesKey("model")
        private val ASSISTANT_OFF = booleanPreferencesKey("assistant_off")
        private val API_KEY = stringPreferencesKey("api_key")
        private val SLOTS = stringPreferencesKey("home_slots_v1")
        private val FOCUS_END = longPreferencesKey("focus_ends_at")
        private val FOCUS_FINISHED = longPreferencesKey("focus_finished_at")
        private val RITUALS = stringPreferencesKey("rituals_v1")
        private val AUTO_REPORT = booleanPreferencesKey("auto_report")
        private val LAST_REPORT = stringPreferencesKey("last_report")
        private val REFUSED = stringSetPreferencesKey("refused_permissions")
        private val WEATHER_PLACE = stringPreferencesKey("weather_place")
        /** 10.23.0 only: a SearXNG address, replaced by a Brave key. */
        private val SEARCH_SERVER = stringPreferencesKey("search_server")
        private val PAUSED = stringSetPreferencesKey("paused_apps")
        private val HOME_LAYOUT = stringPreferencesKey("home_layout_v1")
    }
}
