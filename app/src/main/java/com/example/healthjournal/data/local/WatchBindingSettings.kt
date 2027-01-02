package com.example.healthjournal.data.local

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import android.content.Context
import com.example.healthjournal.core.domain.CoreWearSyncContract

data class WatchBindingState(
    val boundProfileId: String = SELF_PROFILE_ID,
    val watchBindingEpoch: Long = CoreWearSyncContract.INITIAL_EPOCH,
    val lastSyncTimestampMs: Long? = null,
    val connectedNodeName: String? = null
)

interface WatchBindingStore {
    val state: StateFlow<WatchBindingState>
    fun read(): WatchBindingState
    fun advanceBinding(newProfileId: String): WatchBindingState
    fun recordSyncSuccess(timestampMs: Long, nodeName: String? = null): WatchBindingState
    fun updateNodeName(nodeName: String?): WatchBindingState
}

/** In-memory store for deterministic JVM unit tests. */
class InMemoryWatchBindingStore(
    initial: WatchBindingState = WatchBindingState()
) : WatchBindingStore {
    private val _state = MutableStateFlow(WatchBindingSettings.sanitize(initial))
    override val state: StateFlow<WatchBindingState> = _state.asStateFlow()

    override fun read(): WatchBindingState = _state.value

    @Synchronized
    override fun advanceBinding(newProfileId: String): WatchBindingState {
        val current = _state.value
        val nextEpoch = CoreWearSyncContract.nextEpoch(current.watchBindingEpoch)
        val safeProfile = newProfileId.trim().takeIf { it.isNotEmpty() } ?: SELF_PROFILE_ID
        val updated = current.copy(boundProfileId = safeProfile, watchBindingEpoch = nextEpoch)
        _state.value = updated
        return updated
    }

    @Synchronized
    override fun recordSyncSuccess(timestampMs: Long, nodeName: String?): WatchBindingState {
        val updated = _state.value.copy(
            lastSyncTimestampMs = timestampMs,
            connectedNodeName = nodeName ?: _state.value.connectedNodeName
        )
        _state.value = updated
        return updated
    }

    @Synchronized
    override fun updateNodeName(nodeName: String?): WatchBindingState {
        val updated = _state.value.copy(connectedNodeName = nodeName)
        _state.value = updated
        return updated
    }
}

/** SharedPreferences-backed authoritative phone store for Wear OS binding & monotonic epoch fence. */
class SharedPreferencesWatchBindingStore(context: Context) : WatchBindingStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(loadFromPrefs())
    override val state: StateFlow<WatchBindingState> = _state.asStateFlow()

    override fun read(): WatchBindingState = _state.value

    @Synchronized
    override fun advanceBinding(newProfileId: String): WatchBindingState {
        val current = _state.value
        val nextEpoch = CoreWearSyncContract.nextEpoch(current.watchBindingEpoch)
        val safeProfile = newProfileId.trim().takeIf { it.isNotEmpty() } ?: SELF_PROFILE_ID
        val updated = current.copy(boundProfileId = safeProfile, watchBindingEpoch = nextEpoch)
        persist(updated)
        return updated
    }

    @Synchronized
    override fun recordSyncSuccess(timestampMs: Long, nodeName: String?): WatchBindingState {
        val updated = _state.value.copy(
            lastSyncTimestampMs = timestampMs,
            connectedNodeName = nodeName ?: _state.value.connectedNodeName
        )
        persist(updated)
        return updated
    }

    @Synchronized
    override fun updateNodeName(nodeName: String?): WatchBindingState {
        val updated = _state.value.copy(connectedNodeName = nodeName)
        persist(updated)
        return updated
    }

    private fun loadFromPrefs(): WatchBindingState {
        val profileId = prefs.getString(KEY_BOUND_PROFILE_ID, SELF_PROFILE_ID)
        val epoch = prefs.getLong(KEY_BINDING_EPOCH, CoreWearSyncContract.INITIAL_EPOCH)
        val lastSync = if (prefs.contains(KEY_LAST_SYNC_MS)) prefs.getLong(KEY_LAST_SYNC_MS, 0L) else null
        val nodeName = prefs.getString(KEY_NODE_NAME, null)
        return WatchBindingSettings.sanitize(
            WatchBindingState(
                boundProfileId = profileId ?: SELF_PROFILE_ID,
                watchBindingEpoch = epoch,
                lastSyncTimestampMs = lastSync,
                connectedNodeName = nodeName
            )
        )
    }

    private fun persist(state: WatchBindingState) {
        val editor = prefs.edit()
            .putString(KEY_BOUND_PROFILE_ID, state.boundProfileId)
            .putLong(KEY_BINDING_EPOCH, state.watchBindingEpoch)
        if (state.lastSyncTimestampMs != null) {
            editor.putLong(KEY_LAST_SYNC_MS, state.lastSyncTimestampMs)
        } else {
            editor.remove(KEY_LAST_SYNC_MS)
        }
        if (state.connectedNodeName != null) {
            editor.putString(KEY_NODE_NAME, state.connectedNodeName)
        } else {
            editor.remove(KEY_NODE_NAME)
        }
        editor.apply()
        _state.value = state
    }

    companion object {
        private const val PREFS_NAME = "watch_binding_settings"
        private const val KEY_BOUND_PROFILE_ID = "bound_watch_profile_id"
        private const val KEY_BINDING_EPOCH = "watch_binding_epoch"
        private const val KEY_LAST_SYNC_MS = "last_watch_sync_ms"
        private const val KEY_NODE_NAME = "connected_watch_node_name"
    }
}

object WatchBindingSettings {
    @Volatile
    private var singleton: WatchBindingStore? = null

    fun sanitize(raw: WatchBindingState): WatchBindingState = WatchBindingState(
        boundProfileId = raw.boundProfileId.trim().takeIf { it.isNotEmpty() } ?: SELF_PROFILE_ID,
        watchBindingEpoch = if (CoreWearSyncContract.isValidEpoch(raw.watchBindingEpoch)) {
            raw.watchBindingEpoch
        } else {
            CoreWearSyncContract.INITIAL_EPOCH
        },
        lastSyncTimestampMs = raw.lastSyncTimestampMs,
        connectedNodeName = raw.connectedNodeName
    )

    fun store(context: Context): WatchBindingStore =
        singleton ?: synchronized(this) {
            singleton ?: SharedPreferencesWatchBindingStore(context).also { singleton = it }
        }
}
