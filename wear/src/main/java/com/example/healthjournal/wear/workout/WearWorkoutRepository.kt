package com.example.healthjournal.wear.workout

import com.example.healthjournal.core.domain.CorePresetExercise
import com.example.healthjournal.core.domain.CoreStrengthExercise
import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.core.domain.CoreWarmupOutcome
import com.example.healthjournal.core.domain.CoreWorkoutDomain
import com.example.healthjournal.core.domain.CoreWorkoutType
import com.example.healthjournal.core.sync.WearEntityType
import com.example.healthjournal.core.sync.WearMutationEnvelopeDto
import com.example.healthjournal.core.sync.WearMutationOperation
import com.example.healthjournal.core.sync.WearWorkoutSessionDto
import com.example.healthjournal.wear.data.local.WearBindingStateEntity
import com.example.healthjournal.wear.data.local.WearDatabase
import com.example.healthjournal.wear.data.local.WearEntryTagCrossRef
import com.example.healthjournal.wear.data.local.WearJournalEntryEntity
import com.example.healthjournal.wear.data.local.WearWorkoutPresetEntity
import com.example.healthjournal.wear.data.local.WearWorkoutSessionEntity
import com.example.healthjournal.wear.sync.EnqueueResult
import com.example.healthjournal.wear.sync.OutboundMutationQueue
import com.google.gson.Gson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine

interface WearWorkoutStore {
    fun observeBindingState(): Flow<WearBindingStateEntity?>
    fun observePresets(): Flow<List<WearWorkoutPresetEntity>>
    suspend fun getBindingState(): WearBindingStateEntity?
    suspend fun getPresets(profileId: String): List<WearWorkoutPresetEntity>
    suspend fun getUnfinishedSession(profileId: String): WearWorkoutSessionEntity?
    suspend fun upsertSession(session: WearWorkoutSessionEntity)
    suspend fun deleteSession(sessionId: String)
    suspend fun upsertJournalEntry(entry: WearJournalEntryEntity, tags: List<String>)
}

class RoomWearWorkoutStore(private val db: WearDatabase) : WearWorkoutStore {
    private val cache = db.wearCacheDao()
    override fun observeBindingState(): Flow<WearBindingStateEntity?> = cache.observeBindingState()
    override fun observePresets(): Flow<List<WearWorkoutPresetEntity>> = cache.observePresets()
    override suspend fun getBindingState(): WearBindingStateEntity? = cache.getBindingState()
    override suspend fun getPresets(profileId: String): List<WearWorkoutPresetEntity> = cache.getAllPresets(profileId)
    override suspend fun getUnfinishedSession(profileId: String): WearWorkoutSessionEntity? =
        cache.getUnfinishedWorkoutSession(profileId)
    override suspend fun upsertSession(session: WearWorkoutSessionEntity) = cache.upsertWorkoutSession(session)
    override suspend fun deleteSession(sessionId: String) = cache.deleteWorkoutSession(sessionId)
    override suspend fun upsertJournalEntry(entry: WearJournalEntryEntity, tags: List<String>) {
        cache.upsertJournalEntry(entry)
        cache.deleteTagsForEntry(entry.entryId)
        if (tags.isNotEmpty()) cache.insertTags(tags.map { WearEntryTagCrossRef(entry.entryId, it) })
    }
}

class InMemoryWearWorkoutStore(
    var binding: WearBindingStateEntity? = WearBindingStateEntity(
        boundProfileId = OutboundMutationQueue.DEFAULT_PROFILE_ID,
        boundProfileName = "Me",
        watchBindingEpoch = 1L,
        unitSystem = CoreUnitSystem.METRIC.name,
        dailyWaterTargetMl = 2_000,
        weeklyWorkoutTarget = 4,
        lastPhoneSyncAtMs = 1_000L
    )
) : WearWorkoutStore {
    val presets = mutableListOf<WearWorkoutPresetEntity>()
    val bindingFlow = MutableStateFlow<WearBindingStateEntity?>(binding)
    val presetsFlow = MutableStateFlow<List<WearWorkoutPresetEntity>>(emptyList())
    val sessions = linkedMapOf<String, WearWorkoutSessionEntity>()
    val journals = linkedMapOf<String, Pair<WearJournalEntryEntity, List<String>>>()

    fun emitBinding(next: WearBindingStateEntity?) {
        binding = next
        bindingFlow.value = next
    }

    fun emitPresets(next: List<WearWorkoutPresetEntity>) {
        presets.clear()
        presets.addAll(next)
        presetsFlow.value = next
    }

    override fun observeBindingState(): Flow<WearBindingStateEntity?> = bindingFlow
    override fun observePresets(): Flow<List<WearWorkoutPresetEntity>> = presetsFlow
    override suspend fun getBindingState(): WearBindingStateEntity? = binding
    override suspend fun getPresets(profileId: String): List<WearWorkoutPresetEntity> =
        presets.filter { it.profileId == profileId }
    override suspend fun getUnfinishedSession(profileId: String): WearWorkoutSessionEntity? =
        sessions.values.firstOrNull { it.profileId == profileId && (it.status == "ACTIVE" || it.status == "PAUSED") }
    override suspend fun upsertSession(session: WearWorkoutSessionEntity) { sessions[session.sessionId] = session }
    override suspend fun deleteSession(sessionId: String) { sessions.remove(sessionId) }
    override suspend fun upsertJournalEntry(entry: WearJournalEntryEntity, tags: List<String>) {
        journals[entry.entryId] = entry to tags
    }
}

/**
 * Coordinates watch-local workout crash recovery, checkpoint persistence (`ACTIVE`/`PAUSED` stay
 * strictly device-local), local discard (never synced), and terminal `COMPLETED` session + linked
 * `#Exercises` journal entry enqueueing.
 */
class WearWorkoutRepository(
    private val store: WearWorkoutStore,
    private val queue: OutboundMutationQueue,
    private val onLocalMutationCommitted: suspend () -> Unit = {},
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val gson: Gson = Gson()
) {
    fun observeAvailablePresetsAndUnits(): Flow<Pair<CoreUnitSystem, List<WorkoutPresetOption>>> =
        combine(store.observeBindingState(), store.observePresets()) { binding, presetEntities ->
            val unit = binding?.unitSystem
                ?.let { runCatching { CoreUnitSystem.valueOf(it) }.getOrNull() }
                ?: CoreUnitSystem.METRIC
            val profileId = binding?.boundProfileId ?: OutboundMutationQueue.DEFAULT_PROFILE_ID
            val options = presetEntities
                .filter { it.profileId == profileId }
                .map { it.toPresetOption() }
            unit to options
        }

    suspend fun loadInitialRunnerState(): WorkoutRunnerState {
        val binding = queue.getOrInitBindingState()
        val unit = runCatching { CoreUnitSystem.valueOf(binding.unitSystem) }.getOrDefault(CoreUnitSystem.METRIC)
        val presets = store.getPresets(binding.boundProfileId).map { it.toPresetOption() }
        val unfinished = store.getUnfinishedSession(binding.boundProfileId)
            ?: return WorkoutRunnerState(
                stage = WorkoutRunnerStage.PICKER,
                unitSystem = unit,
                availablePresets = presets
            )
        return rehydrate(unfinished, unit, presets)
    }

    /** Device-local checkpoint write; NEVER enqueues ACTIVE/PAUSED sessions to OutboundMutationQueue. */
    suspend fun checkpointLocalSession(state: WorkoutRunnerState) {
        val id = state.sessionId ?: return
        val binding = queue.getOrInitBindingState()
        val entity = state.toEntity(
            sessionId = id,
            profileId = binding.boundProfileId,
            status = if (state.isPaused) "PAUSED" else "ACTIVE",
            endTimestampMs = null,
            lastModifiedMs = nowMs()
        )
        store.upsertSession(entity)
    }

    /** Device-local delete; NEVER enqueues DISCARDED sessions to OutboundMutationQueue. */
    suspend fun deleteLocalSession(sessionId: String) {
        store.deleteSession(sessionId)
    }

    /**
     * Atomically enqueues a single `WORKOUT_SESSION` mutation (`PhoneWearSyncProcessor` creates
     * the linked `"workout_entry_${sessionId}"` deterministically on `:app`). If the queue is
     * full, leaves the active session untouched so no workout data is silently dropped.
     */
    suspend fun completeAndEnqueueSession(state: WorkoutRunnerState, summary: WorkoutSummaryData): EnqueueResult {
        val binding = queue.getOrInitBindingState()
        val now = nowMs()
        val completedEntity = state.toEntity(
            sessionId = summary.sessionId,
            profileId = binding.boundProfileId,
            status = "COMPLETED",
            endTimestampMs = now,
            caloriesOverride = summary.caloriesKcal,
            meanHrOverride = summary.meanHeartRateBpm,
            lastModifiedMs = now
        )
        val enqueueResult = queue.enqueue(
            WearMutationEnvelopeDto(
                entityType = WearEntityType.WORKOUT_SESSION,
                entityUuid = completedEntity.sessionId,
                operation = WearMutationOperation.UPSERT,
                clientLastModifiedMs = now,
                workout = WearWorkoutSessionDto(
                    sessionId = completedEntity.sessionId,
                    type = completedEntity.type,
                    status = completedEntity.status,
                    startTimestampMs = completedEntity.startTimestampMs,
                    endTimestampMs = completedEntity.endTimestampMs,
                    elapsedSeconds = completedEntity.elapsedSeconds,
                    calories = completedEntity.calories,
                    meanHeartRateBpm = completedEntity.meanHeartRateBpm,
                    notes = completedEntity.notes,
                    setMatrixJson = completedEntity.setMatrixJson,
                    intervalStateJson = completedEntity.intervalStateJson,
                    routineName = completedEntity.routineName,
                    warmupName = completedEntity.warmupName,
                    warmupDurationSeconds = completedEntity.warmupDurationSeconds,
                    warmupElapsedSeconds = completedEntity.warmupElapsedSeconds,
                    warmupOutcome = completedEntity.warmupOutcome,
                    lastModifiedMs = now
                )
            )
        )
        if (enqueueResult !is EnqueueResult.Enqueued) return enqueueResult

        store.upsertSession(completedEntity)
        val linkedEntryId = CoreWorkoutDomain.linkedJournalEntryId(summary.sessionId)
        val desc = CoreWorkoutDomain.formatWorkoutJournalDescription(
            type = completedEntity.type,
            elapsedSeconds = completedEntity.elapsedSeconds,
            caloriesKcal = summary.caloriesKcal,
            routineName = completedEntity.routineName,
            warmupName = completedEntity.warmupName,
            warmupDurationSeconds = completedEntity.warmupDurationSeconds,
            warmupOutcome = completedEntity.warmupOutcome,
            exercises = state.exercises,
            notes = completedEntity.notes
        )
        val linkedJournal = WearJournalEntryEntity(
            entryId = linkedEntryId,
            profileId = binding.boundProfileId,
            timestampMs = state.startTimestampMs.takeIf { it > 0L } ?: now,
            lastModifiedMs = now,
            description = desc,
            heartRateAvg = summary.meanHeartRateBpm
        )
        store.upsertJournalEntry(linkedJournal, listOf("exercises"))
        onLocalMutationCommitted()
        return enqueueResult
    }

    private fun WearWorkoutPresetEntity.toPresetOption(): WorkoutPresetOption {
        val exList: List<CorePresetExercise> = runCatching {
            gson.fromJson(exercisesJson, Array<CorePresetExercise>::class.java)?.toList()
        }.getOrNull().orEmpty()
        return WorkoutPresetOption(
            id = id,
            name = name,
            exercises = exList,
            warmupName = warmupName,
            warmupDurationSeconds = warmupDurationSeconds
        )
    }

    private fun rehydrate(
        entity: WearWorkoutSessionEntity,
        unit: CoreUnitSystem,
        presets: List<WorkoutPresetOption>
    ): WorkoutRunnerState {
        val exercises: List<CoreStrengthExercise> = entity.setMatrixJson?.let { raw ->
            runCatching { gson.fromJson(raw, Array<CoreStrengthExercise>::class.java)?.toList() }.getOrNull()
        }.orEmpty()
        val (exIdx, setIdx) = WorkoutRunnerReducer.findNextUncompletedSet(exercises) ?: (0 to 0)
        val currentSet = exercises.getOrNull(exIdx)?.sets?.getOrNull(setIdx)
        val warmupDur = entity.warmupDurationSeconds ?: 0
        val warmupOutcome = entity.warmupOutcome?.let { runCatching { CoreWarmupOutcome.valueOf(it) }.getOrNull() }
        val warmupRem = if (warmupDur > 0 && warmupOutcome == null) {
            (warmupDur - (entity.warmupElapsedSeconds ?: 0)).coerceAtLeast(0)
        } else {
            0
        }
        val stage = if (warmupRem > 0) WorkoutRunnerStage.WARMUP else WorkoutRunnerStage.WORK_SET
        return WorkoutRunnerState(
            stage = stage,
            unitSystem = unit,
            availablePresets = presets,
            sessionId = entity.sessionId,
            workoutType = runCatching { CoreWorkoutType.valueOf(entity.type) }.getOrDefault(CoreWorkoutType.FITNESS),
            routineName = entity.routineName,
            startTimestampMs = entity.startTimestampMs,
            elapsedSeconds = entity.elapsedSeconds,
            isPaused = entity.status == "PAUSED",
            warmupName = entity.warmupName,
            warmupDurationSeconds = warmupDur,
            warmupRemainingSeconds = warmupRem,
            warmupElapsedSeconds = entity.warmupElapsedSeconds ?: 0,
            warmupOutcome = warmupOutcome,
            exercises = exercises,
            currentExerciseIndex = exIdx,
            currentSetIndex = setIdx,
            editingWeightKg = currentSet?.kg ?: 0.0,
            editingReps = currentSet?.reps ?: 10
        )
    }

    private fun WorkoutRunnerState.toEntity(
        sessionId: String,
        profileId: String,
        status: String,
        endTimestampMs: Long?,
        caloriesOverride: Double? = measuredCaloriesKcal,
        meanHrOverride: Int? = meanHeartRateBpm,
        lastModifiedMs: Long
    ) = WearWorkoutSessionEntity(
        sessionId = sessionId,
        profileId = profileId,
        type = workoutType.name,
        status = status,
        startTimestampMs = startTimestampMs,
        endTimestampMs = endTimestampMs,
        elapsedSeconds = elapsedSeconds,
        calories = caloriesOverride,
        meanHeartRateBpm = meanHrOverride,
        setMatrixJson = if (exercises.isNotEmpty()) gson.toJson(exercises) else null,
        routineName = routineName,
        warmupName = warmupName,
        warmupDurationSeconds = warmupDurationSeconds.takeIf { it > 0 },
        warmupElapsedSeconds = warmupElapsedSeconds.takeIf { warmupDurationSeconds > 0 },
        warmupOutcome = warmupOutcome?.name,
        lastModifiedMs = lastModifiedMs
    )
}
