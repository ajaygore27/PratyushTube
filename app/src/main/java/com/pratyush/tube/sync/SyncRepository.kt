package com.pratyush.tube.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.pratyush.tube.VideoUtils
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Talks to Supabase:
 *  - every change goes through atomic Postgres functions (RPC), so phones never race,
 *  - Realtime pushes changes to all phones, a 20 s poll is the safety net,
 *  - [online] is false whenever the network is down OR Supabase cannot be reached,
 *    which makes the app show the fake "No Internet" screen (anti-cheat).
 */
class SyncRepository(context: Context, private val scope: CoroutineScope) {

    private val appContext = context.applicationContext
    val prefs = LocalPrefs(appContext)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val connectivity: ConnectivityManager? =
        appContext.getSystemService(ConnectivityManager::class.java)

    private val _state = MutableStateFlow(loadCachedState())
    val state: StateFlow<FamilyState?> = _state.asStateFlow()

    private val _online = MutableStateFlow(false)
    val online: StateFlow<Boolean> = _online.asStateFlow()

    /** True after the first connection attempt finished (success or failure). */
    private val _checked = MutableStateFlow(false)
    val checked: StateFlow<Boolean> = _checked.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private var client: SupabaseClient? = null
    private var pollJob: Job? = null
    private var realtimeJob: Job? = null
    private var needsRestart = false
    private val flushMutex = Mutex()

    // ---------- lifecycle ----------

    fun start() {
        registerNetworkCallback()
        restart()
    }

    @Synchronized
    fun restart() {
        stopInternal()
        val url = prefs.supabaseUrl
        val key = prefs.supabaseAnonKey
        if (url.isBlank() || key.isBlank()) {
            fail("Supabase URL / anon key not set. Open Parent Settings to add them.")
            return
        }
        if (!url.startsWith("https://")) {
            fail("Supabase URL must start with https://")
            return
        }
        val newClient = try {
            createSupabaseClient(url, key) {
                install(Postgrest)
                install(Realtime)
            }
        } catch (e: Exception) {
            fail("Invalid Supabase settings: ${e.message}")
            return
        }
        client = newClient
        pollJob = scope.launch {
            while (isActive) {
                refresh()
                delay(if (_online.value) 20_000L else 4_000L)
            }
        }
        realtimeJob = scope.launch { listenRealtime(newClient) }
    }

    @Synchronized
    private fun stopInternal() {
        pollJob?.cancel()
        realtimeJob?.cancel()
        pollJob = null
        realtimeJob = null
        val old = client
        client = null
        if (old != null) {
            scope.launch {
                try {
                    old.close()
                } catch (e: Exception) {
                    // ignore: old client is being discarded
                }
            }
        }
    }

    fun saveConfig(url: String, anonKey: String, familyId: String) {
        prefs.supabaseUrl = url
        prefs.supabaseAnonKey = anonKey
        prefs.familyId = familyId
        _state.value = null
        _online.value = false
        _checked.value = false
        restart()
    }

    private fun registerNetworkCallback() {
        try {
            connectivity?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (needsRestart) {
                        needsRestart = false
                        restart()
                    } else {
                        scope.launch { refresh() }
                    }
                }

                override fun onLost(network: Network) {
                    needsRestart = true
                    _online.value = false
                }
            })
        } catch (e: Exception) {
            // Callback unavailable: polling + per-call connectivity check still protect the limit.
        }
    }

    private fun isNetworkConnected(): Boolean {
        val cm = connectivity ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    // ---------- realtime ----------

    private suspend fun listenRealtime(c: SupabaseClient) {
        try {
            coroutineScope {
                val channel = c.channel("family-state-watch")
                val changes = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
                    table = "family_state"
                }
                launch { changes.collect { refresh() } }
                channel.subscribe(blockUntilSubscribed = true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Realtime failed; the 20 s poll keeps phones in sync.
        }
    }

    // ---------- reads / writes ----------

    /** Fetches the latest state (and rolls the day over on the server). */
    suspend fun refresh(): Boolean {
        val result = callRpc("fs_get_or_create", params(), affectsConnectivity = true)
        if (result != null) flushPending()
        return result != null
    }

    /** Counts one finished video atomically. Returns false if it could not be sent. */
    suspend fun recordWatched(entryId: String): Boolean {
        val result = callRpc(
            "fs_increment",
            params { put("p_entry_id", entryId) },
            affectsConnectivity = true
        )
        if (result == null) {
            addPending(entryId)
            return false
        }
        return true
    }

    suspend fun addBonus(): Boolean =
        callRpc("fs_add_bonus", params(), affectsConnectivity = false) != null

    suspend fun resetCount(): Boolean =
        callRpc("fs_reset_count", params(), affectsConnectivity = false) != null

    suspend fun updateSettings(
        limit: Int? = null,
        pin: String? = null,
        random: Boolean? = null,
        videos: List<VideoItem>? = null
    ): Boolean {
        val videosJson = videos?.let { json.encodeToString(it) }
        val p = params {
            if (limit != null) put("p_limit", limit)
            if (pin != null) put("p_pin", pin)
            if (random != null) put("p_random", random)
            if (videosJson != null) put("p_videos", videosJson)
        }
        return callRpc("fs_update_settings", p, affectsConnectivity = false) != null
    }

    fun videosOf(state: FamilyState?): List<VideoItem> {
        if (state == null) return emptyList()
        return try {
            json.decodeFromString<List<VideoItem>>(state.videosJson)
        } catch (e: Exception) {
            emptyList()
        }
    }

    // ---------- internals ----------

    private fun params(extra: JsonObjectBuilder.() -> Unit = {}): JsonObject = buildJsonObject {
        put("p_family_id", prefs.familyId)
        extra()
    }

    private suspend fun callRpc(
        function: String,
        parameters: JsonObject,
        affectsConnectivity: Boolean
    ): FamilyState? {
        if (!isNetworkConnected()) {
            if (affectsConnectivity) fail("No network connection")
            else _lastError.value = "No network connection"
            return null
        }
        val c = client
        if (c == null) {
            if (affectsConnectivity) fail("Supabase is not configured")
            return null
        }
        return try {
            val result = withTimeoutOrNull(8_000L) {
                c.postgrest.rpc(function, parameters).decodeAs<FamilyState>()
            }
            if (result == null) {
                if (affectsConnectivity) fail("Supabase did not answer in time")
                else _lastError.value = "Supabase did not answer in time"
                null
            } else {
                publish(result)
                result
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = e.message?.take(160) ?: e.javaClass.simpleName
            if (affectsConnectivity) fail(message) else _lastError.value = message
            null
        }
    }

    private fun publish(newState: FamilyState) {
        _state.value = newState
        prefs.cachedState = try {
            json.encodeToString(newState)
        } catch (e: Exception) {
            null
        }
        _lastError.value = null
        _online.value = true
        _checked.value = true
    }

    private fun fail(message: String) {
        _lastError.value = message
        _online.value = false
        _checked.value = true
    }

    private fun loadCachedState(): FamilyState? {
        val raw = prefs.cachedState ?: return null
        return try {
            json.decodeFromString<FamilyState>(raw)
        } catch (e: Exception) {
            null
        }
    }

    private fun addPending(entryId: String) {
        val today = VideoUtils.todayKey()
        if (prefs.pendingDay != today) {
            prefs.pendingDay = today
            prefs.pendingIds = ""
        }
        prefs.pendingIds = if (prefs.pendingIds.isEmpty()) entryId else prefs.pendingIds + "," + entryId
    }

    private suspend fun flushPending() {
        flushMutex.withLock {
            if (prefs.pendingIds.isEmpty()) return
            if (prefs.pendingDay != VideoUtils.todayKey()) {
                prefs.pendingIds = ""
                return
            }
            while (prefs.pendingIds.isNotEmpty()) {
                val ids = prefs.pendingIds.split(",")
                val first = ids.first()
                callRpc(
                    "fs_increment",
                    params { put("p_entry_id", first) },
                    affectsConnectivity = false
                ) ?: return
                prefs.pendingIds = ids.drop(1).joinToString(",")
            }
        }
    }
}
