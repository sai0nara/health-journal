package com.example.healthjournal.wear.viewmodel

import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.core.domain.CoreWearSyncContract
import com.example.healthjournal.core.domain.QueueBadgeState
import com.example.healthjournal.wear.data.WearCaptureRepository
import com.example.healthjournal.wear.surfaces.WearSurfaceDataFormatter
import com.example.healthjournal.wear.sync.WatchConnectionState
import com.example.healthjournal.wear.sync.WearSyncEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.ExperimentalCoroutinesApi

enum class WatchHomeAvailability {
    READY,
    UNPAIRED_NO_SNAPSHOT,
    PHONE_APP_MISSING
}

data class WatchHomeUiState(
    val availability: WatchHomeAvailability = WatchHomeAvailability.READY,
    val profileName: String = "Me",
    val profileInitials: String = "M",
    val connectionState: WatchConnectionState = WatchConnectionState.SYNCING,
    val queuedCount: Int = 0,
    val queueBadgeState: QueueBadgeState = QueueBadgeState.NORMAL,
    val unitSystem: CoreUnitSystem = CoreUnitSystem.METRIC,
    val hydrationConsumedMl: Int = 0,
    val hydrationTargetMl: Int = 2_000,
    val weeklyWorkoutsCompleted: Int = 0,
    val weeklyWorkoutsTarget: Int = 4
) {
    val actionsEnabled: Boolean get() = availability == WatchHomeAvailability.READY
}

@OptIn(ExperimentalCoroutinesApi::class)
class WatchHomeViewModel(
    private val repository: WearCaptureRepository,
    private val syncEngine: WearSyncEngine
) {
    private val _uiState = MutableStateFlow(WatchHomeUiState())
    val uiState: StateFlow<WatchHomeUiState> = _uiState.asStateFlow()

    suspend fun refreshOnce() {
        val state = syncEngine.refreshReachability()
        if (state == WatchConnectionState.CONNECTED) {
            syncEngine.flushPending()
        }
    }

    suspend fun observeState() {
        val profileSummaryFlow = repository.observeBindingState().flatMapLatest { binding ->
            if (binding == null) {
                flowOf(Triple(null, 0, 0))
            } else {
                combine(
                    repository.observeTodayWaterLogs(binding.boundProfileId),
                    repository.observeThisWeekCompletedWorkouts(binding.boundProfileId)
                ) { waters, workoutsDone ->
                    Triple(binding, waters.sumOf { it.amountMl }, workoutsDone)
                }
            }
        }
        combine(
            profileSummaryFlow,
            repository.observeQueueCount(),
            syncEngine.connectionState
        ) { (binding, waterMl, workoutsDone), queued, connection ->
            val hasSnapshot = binding?.lastPhoneSyncAtMs != null
            val availability = when {
                hasSnapshot -> WatchHomeAvailability.READY
                connection == WatchConnectionState.CONNECTED -> WatchHomeAvailability.READY
                connection == WatchConnectionState.SYNCING -> WatchHomeAvailability.READY
                connection == WatchConnectionState.OFFLINE -> WatchHomeAvailability.PHONE_APP_MISSING
                else -> WatchHomeAvailability.UNPAIRED_NO_SNAPSHOT
            }
            val name = binding?.boundProfileName ?: "Me"
            val unit = binding?.unitSystem?.let {
                runCatching { CoreUnitSystem.valueOf(it) }.getOrNull()
            } ?: CoreUnitSystem.METRIC
            WatchHomeUiState(
                availability = availability,
                profileName = name,
                profileInitials = initialsFor(name),
                connectionState = connection,
                queuedCount = queued,
                queueBadgeState = CoreWearSyncContract.queueBadgeState(queued),
                unitSystem = unit,
                hydrationConsumedMl = waterMl,
                hydrationTargetMl = WearSurfaceDataFormatter.sanitizeWaterTargetMl(binding?.dailyWaterTargetMl),
                weeklyWorkoutsCompleted = workoutsDone,
                weeklyWorkoutsTarget = WearSurfaceDataFormatter.sanitizeWeeklyWorkoutTarget(binding?.weeklyWorkoutTarget)
            )
        }.collect { next -> _uiState.value = next }
    }

    suspend fun onRetrySync() {
        val state = syncEngine.refreshReachability()
        if (state == WatchConnectionState.CONNECTED) {
            syncEngine.flushPending()
        } else {
            _uiState.update {
                it.copy(
                    connectionState = state,
                    availability = if (state == WatchConnectionState.OFFLINE && it.availability != WatchHomeAvailability.READY) {
                        WatchHomeAvailability.PHONE_APP_MISSING
                    } else if (state == WatchConnectionState.UNPAIRED && it.availability != WatchHomeAvailability.READY) {
                        WatchHomeAvailability.UNPAIRED_NO_SNAPSHOT
                    } else {
                        it.availability
                    }
                )
            }
        }
    }

    companion object {
        fun initialsFor(name: String): String {
            val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            return when {
                parts.isEmpty() -> "?"
                parts.size == 1 -> parts[0].take(1).uppercase()
                else -> (parts[0].take(1) + parts[1].take(1)).uppercase()
            }
        }
    }
}
