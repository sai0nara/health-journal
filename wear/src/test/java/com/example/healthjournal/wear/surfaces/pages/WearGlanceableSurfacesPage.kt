package com.example.healthjournal.wear.surfaces.pages

import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.core.sync.WearCacheResetDto
import com.example.healthjournal.core.sync.WearProfileSnapshotDto
import com.example.healthjournal.wear.data.CaptureWriteResult
import com.example.healthjournal.wear.data.WearCaptureRepository
import com.example.healthjournal.wear.data.WearCaptureStore
import com.example.healthjournal.wear.data.local.OutboundMutationEntity
import com.example.healthjournal.wear.data.local.WearBindingStateEntity
import com.example.healthjournal.wear.data.local.WearJournalEntryEntity
import com.example.healthjournal.wear.data.local.WearWaterLogEntity
import com.example.healthjournal.wear.data.local.WearWorkoutPresetEntity
import com.example.healthjournal.wear.data.local.WearWorkoutSessionEntity
import com.example.healthjournal.wear.surfaces.TodaySurfaceSummary
import com.example.healthjournal.wear.surfaces.WearComplicationPayloadSpec
import com.example.healthjournal.wear.surfaces.WearSurfaceDataFormatter
import com.example.healthjournal.wear.surfaces.WearSurfaceDataSource
import com.example.healthjournal.wear.surfaces.WearSurfaceRefreshDispatcher
import com.example.healthjournal.wear.surfaces.WearSurfaceSnapshotResolver
import com.example.healthjournal.wear.surfaces.WearTileRenderSpec
import com.example.healthjournal.wear.sync.OutboundMutationQueue
import com.example.healthjournal.wear.sync.WearQueuePersistence
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.time.ZoneId

data class SurfaceTapResult(
    val selectorId: String,
    val destinationRoute: String,
    val hasActiveLocalWorkoutResumePrompt: Boolean
)

data class SurfaceStoreSnapshot(
    val waterLogCount: Int,
    val journalEntryCount: Int,
    val workoutSessionCount: Int,
    val outboundQueueCount: Int
)

/** Recording dispatcher mirroring `AndroidWearSurfaceRefreshDispatcher` latency tracking. */
class RecordingSurfaceRefreshDispatcher(
    private val nowMs: () -> Long
) : WearSurfaceRefreshDispatcher {
    var dispatchCount: Int = 0
        private set
    val recordedLatenciesMs: MutableList<Long> = mutableListOf()
    private var pendingCommitAtMs: Long? = null

    fun markCommitStart(commitAtMs: Long = nowMs()) {
        pendingCommitAtMs = commitAtMs
    }

    override fun requestRefresh() {
        dispatchCount += 1
        val start = pendingCommitAtMs
        if (start != null) {
            recordedLatenciesMs += (nowMs() - start)
            pendingCommitAtMs = null
        } else {
            recordedLatenciesMs += 0L
        }
    }
}

/**
 * Per-test isolated multi-profile store implementing [WearQueuePersistence], [WearCaptureStore],
 * and [WearSurfaceDataSource] with optional read-fault and suspension hooks.
 */
class FakeMultiProfileSurfaceStore(
    initialBinding: WearBindingStateEntity? = null
) : WearQueuePersistence, WearCaptureStore, WearSurfaceDataSource {

    val bindingFlow = MutableStateFlow(initialBinding)
    val queueCountFlow = MutableStateFlow(0)
    val waterRows = linkedMapOf<String, WearWaterLogEntity>()
    val journalRows = linkedMapOf<String, Pair<WearJournalEntryEntity, List<String>>>()
    val workoutRows = linkedMapOf<String, WearWorkoutSessionEntity>()
    val presets = mutableListOf<WearWorkoutPresetEntity>()
    val mutations = linkedMapOf<String, OutboundMutationEntity>()

    var readFailure: Throwable? = null
    var domainQueryFailure: Throwable? = null
    var onBeforeWaterQuery: (suspend () -> Unit)? = null

    private val waterFlow = MutableStateFlow<List<WearWaterLogEntity>>(emptyList())

    override suspend fun <T> runInTransaction(block: suspend () -> T): T = block()

    override suspend fun getBindingState(): WearBindingStateEntity? {
        readFailure?.let { throw it }
        return bindingFlow.value
    }

    override suspend fun upsertBindingState(state: WearBindingStateEntity) {
        bindingFlow.value = state
    }

    override suspend fun getQueueCount(): Int = mutations.size

    override suspend fun getMutation(entityUuid: String): OutboundMutationEntity? = mutations[entityUuid]

    override suspend fun getAllMutations(): List<OutboundMutationEntity> = mutations.values.toList()

    override suspend fun upsertMutation(mutation: OutboundMutationEntity) {
        mutations[mutation.entityUuid] = mutation
        queueCountFlow.value = mutations.size
    }

    override suspend fun markInFlight(batchId: String, entityUuids: List<String>) {
        entityUuids.forEach { uuid ->
            mutations[uuid]?.let { mutations[uuid] = it.copy(inFlightBatchId = batchId) }
        }
    }

    override suspend fun clearInFlight(batchId: String) {
        mutations.keys.toList().forEach { uuid ->
            val current = mutations[uuid]!!
            if (current.inFlightBatchId == batchId) {
                mutations[uuid] = current.copy(inFlightBatchId = null)
            }
        }
    }

    override suspend fun deleteByInFlightBatch(batchId: String) {
        mutations.entries.removeAll { it.value.inFlightBatchId == batchId }
        queueCountFlow.value = mutations.size
    }

    override suspend fun clearAllMutations() {
        mutations.clear()
        queueCountFlow.value = 0
    }

    override suspend fun getJournalEntry(entryId: String): WearJournalEntryEntity? = journalRows[entryId]?.first

    override suspend fun upsertJournalEntry(entry: WearJournalEntryEntity, tags: List<String>) {
        journalRows[entry.entryId] = entry to tags
    }

    override suspend fun getWaterLog(id: String): WearWaterLogEntity? = waterRows[id]

    override suspend fun upsertWaterLog(entry: WearWaterLogEntity) {
        waterRows[entry.id] = entry
        waterFlow.value = waterRows.values.toList()
    }

    override suspend fun getWorkoutSession(sessionId: String): WearWorkoutSessionEntity? = workoutRows[sessionId]

    override suspend fun upsertWorkoutSession(session: WearWorkoutSessionEntity) {
        workoutRows[session.sessionId] = session
    }

    override suspend fun replacePresets(presets: List<WearWorkoutPresetEntity>) {
        this.presets.clear()
        this.presets.addAll(presets)
    }

    override suspend fun clearAllCachedDomainData() {
        journalRows.clear()
        waterRows.clear()
        waterFlow.value = emptyList()
        workoutRows.clear()
        presets.clear()
    }

    override fun observeBindingState(): Flow<WearBindingStateEntity?> = bindingFlow

    override fun observeQueueCount(): Flow<Int> = queueCountFlow

    override fun observeActiveWaterLogs(profileId: String, localDate: String): Flow<List<WearWaterLogEntity>> =
        waterFlow.map { list ->
            list.filter { it.profileId == profileId && it.localDate == localDate && it.deletedAtMs == null }
                .sortedWith(compareByDescending<WearWaterLogEntity> { it.timestampMs }.thenByDescending { it.createdAtMs })
        }

    override fun observeCompletedWorkoutCount(profileId: String, weekStartMs: Long, weekEndMs: Long): Flow<Int> =
        MutableStateFlow(
            workoutRows.values.count {
                it.profileId == profileId &&
                    it.status == "COMPLETED" &&
                    it.startTimestampMs in weekStartMs..weekEndMs
            }
        )

    override suspend fun getActiveWaterLogs(profileId: String, localDate: String): List<WearWaterLogEntity> =
        getActiveWaterLogsForDate(profileId, localDate)

    override suspend fun getLatestActiveWaterLog(profileId: String, localDate: String): WearWaterLogEntity? =
        getActiveWaterLogsForDate(profileId, localDate).firstOrNull()

    override suspend fun getJournalEntries(profileId: String): List<WearJournalEntryEntity> =
        getAllJournalEntries(profileId)

    override suspend fun getActiveWaterLogsForDate(
        profileId: String,
        localDate: String
    ): List<WearWaterLogEntity> {
        (readFailure ?: domainQueryFailure)?.let { throw it }
        onBeforeWaterQuery?.invoke()
        return waterRows.values
            .filter { it.profileId == profileId && it.localDate == localDate && it.deletedAtMs == null }
            .sortedWith(compareByDescending<WearWaterLogEntity> { it.timestampMs }.thenByDescending { it.createdAtMs })
    }

    override suspend fun getCompletedWorkoutCountInRange(
        profileId: String,
        startMs: Long,
        endMs: Long
    ): Int {
        (readFailure ?: domainQueryFailure)?.let { throw it }
        return workoutRows.values.count {
            it.profileId == profileId &&
                it.status == "COMPLETED" &&
                it.startTimestampMs in startMs..endMs
        }
    }

    override suspend fun getAllJournalEntries(profileId: String): List<WearJournalEntryEntity> {
        (readFailure ?: domainQueryFailure)?.let { throw it }
        return journalRows.values
            .map { it.first }
            .filter { it.profileId == profileId && it.deletedAtMs == null }
            .sortedByDescending { it.timestampMs }
    }

    fun snapshotCounts(): SurfaceStoreSnapshot = SurfaceStoreSnapshot(
        waterLogCount = waterRows.size,
        journalEntryCount = journalRows.size,
        workoutSessionCount = workoutRows.size,
        outboundQueueCount = mutations.size
    )

    fun hasActiveLocalWorkout(profileId: String): Boolean =
        workoutRows.values.any { it.profileId == profileId && (it.status == "ACTIVE" || it.status == "PAUSED") }
}

/**
 * Page Object encapsulating Today Summary Tile and Watch Face Complication selectors,
 * actions, inbound sync hooks, and store state assertions with zero shared mutable state.
 */
class WearGlanceableSurfacesPage(
    initialBinding: WearBindingStateEntity? = null,
    initialNowMs: Long,
    private val zoneId: ZoneId = ZoneId.of("UTC")
) {
    private var currentTimeMs: Long = initialNowMs
    val store: FakeMultiProfileSurfaceStore = FakeMultiProfileSurfaceStore(initialBinding)
    val queue: OutboundMutationQueue = OutboundMutationQueue(store)
    val refreshDispatcher: RecordingSurfaceRefreshDispatcher = RecordingSurfaceRefreshDispatcher(nowMs = { currentTimeMs })

    private var nextIdCounter: Int = 1
    val captureRepository: WearCaptureRepository = WearCaptureRepository(
        store = store,
        queue = queue,
        onLocalMutationCommitted = { refreshDispatcher.requestRefresh() },
        nowMs = { currentTimeMs },
        zoneId = { zoneId },
        idGenerator = { "wear-id-${nextIdCounter++}" }
    )

    fun advanceTimeMs(deltaMs: Long) {
        currentTimeMs += deltaMs
    }

    fun currentTimeMs(): Long = currentTimeMs

    suspend fun seedBinding(
        profileId: String,
        profileName: String,
        epoch: Long = 1L,
        unitSystem: CoreUnitSystem = CoreUnitSystem.METRIC,
        dailyWaterTargetMl: Int = 2_000,
        weeklyWorkoutTarget: Int = 4,
        lastPhoneSyncAtMs: Long? = currentTimeMs
    ) {
        store.upsertBindingState(
            WearBindingStateEntity(
                boundProfileId = profileId,
                boundProfileName = profileName,
                watchBindingEpoch = epoch,
                unitSystem = unitSystem.name,
                dailyWaterTargetMl = dailyWaterTargetMl,
                weeklyWorkoutTarget = weeklyWorkoutTarget,
                lastPhoneSyncAtMs = lastPhoneSyncAtMs
            )
        )
    }

    suspend fun seedWater(
        id: String,
        profileId: String,
        localDate: String,
        amountMl: Int,
        timestampMs: Long = currentTimeMs,
        deletedAtMs: Long? = null
    ) {
        store.upsertWaterLog(
            WearWaterLogEntity(
                id = id,
                profileId = profileId,
                localDate = localDate,
                timestampMs = timestampMs,
                createdAtMs = timestampMs,
                amountMl = amountMl,
                deletedAtMs = deletedAtMs,
                lastModifiedMs = timestampMs
            )
        )
    }

    suspend fun seedJournal(
        entryId: String,
        profileId: String,
        description: String,
        timestampMs: Long = currentTimeMs,
        bpSystolic: Double? = null,
        bpDiastolic: Double? = null,
        heartRateAvg: Int? = null,
        bloodGlucoseMmol: Double? = null,
        bodyTemperatureC: Double? = null,
        spo2Percent: Int? = null,
        tags: List<String> = emptyList()
    ) {
        store.upsertJournalEntry(
            WearJournalEntryEntity(
                entryId = entryId,
                profileId = profileId,
                timestampMs = timestampMs,
                lastModifiedMs = timestampMs,
                description = description,
                bpSystolic = bpSystolic,
                bpDiastolic = bpDiastolic,
                heartRateAvg = heartRateAvg,
                bloodGlucoseMmol = bloodGlucoseMmol,
                bodyTemperatureC = bodyTemperatureC,
                spo2Percent = spo2Percent
            ),
            tags
        )
    }

    suspend fun seedWorkout(
        sessionId: String,
        profileId: String,
        status: String = "COMPLETED",
        startTimestampMs: Long = currentTimeMs
    ) {
        store.upsertWorkoutSession(
            WearWorkoutSessionEntity(
                sessionId = sessionId,
                profileId = profileId,
                type = "RUNNING",
                status = status,
                startTimestampMs = startTimestampMs,
                lastModifiedMs = startTimestampMs
            )
        )
    }

    suspend fun addPresetWater(dispatchDelayMs: Long = 0L): CaptureWriteResult {
        refreshDispatcher.markCommitStart(currentTimeMs)
        currentTimeMs += dispatchDelayMs
        return captureRepository.addPresetWater()
    }

    suspend fun undoLastWater(dispatchDelayMs: Long = 0L): CaptureWriteResult {
        refreshDispatcher.markCommitStart(currentTimeMs)
        currentTimeMs += dispatchDelayMs
        return captureRepository.undoLastWater()
    }

    suspend fun deliverInboundCacheReset(reset: WearCacheResetDto, dispatchDelayMs: Long = 0L): Boolean {
        refreshDispatcher.markCommitStart(currentTimeMs)
        val applied = queue.applyCacheReset(reset)
        if (applied) {
            currentTimeMs += dispatchDelayMs
            refreshDispatcher.requestRefresh()
        }
        return applied
    }

    suspend fun deliverInboundSnapshot(snapshot: WearProfileSnapshotDto, dispatchDelayMs: Long = 0L): Boolean {
        refreshDispatcher.markCommitStart(currentTimeMs)
        val applied = queue.applySnapshot(snapshot)
        if (applied) {
            currentTimeMs += dispatchDelayMs
            refreshDispatcher.requestRefresh()
        }
        return applied
    }

    suspend fun loadSummary(): TodaySurfaceSummary =
        WearSurfaceSnapshotResolver.load(dataSource = store, nowMs = currentTimeMs, zoneId = zoneId)

    suspend fun renderTile(): WearTileRenderSpec =
        WearSurfaceDataFormatter.buildTileRenderSpec(loadSummary())

    suspend fun renderHydrationComplication(typeName: String): WearComplicationPayloadSpec? =
        WearSurfaceDataFormatter.buildHydrationComplicationSpec(loadSummary(), typeName)

    suspend fun renderWeeklyWorkoutsComplication(typeName: String): WearComplicationPayloadSpec? =
        WearSurfaceDataFormatter.buildWeeklyWorkoutsComplicationSpec(loadSummary(), typeName)

    suspend fun tapTile(selectorId: String): SurfaceTapResult {
        val tile = renderTile()
        val target = (listOfNotNull(tile.rootClickable) + tile.actionChips)
            .firstOrNull { it.selectorId == selectorId }
            ?: error("Tile selector '$selectorId' not rendered (isPaired=${tile.isPaired})")
        val boundProfileId = store.bindingFlow.value?.boundProfileId
        val hasResume = boundProfileId != null && store.hasActiveLocalWorkout(boundProfileId)
        return SurfaceTapResult(selectorId, target.destinationRoute, hasResume)
    }

    suspend fun tapHydrationComplication(typeName: String): SurfaceTapResult {
        val spec = renderHydrationComplication(typeName)
            ?: error("Hydration complication type '$typeName' returned null")
        return SurfaceTapResult("complication_hydration_$typeName", spec.destinationRoute, false)
    }

    suspend fun tapWeeklyWorkoutsComplication(typeName: String): SurfaceTapResult {
        val spec = renderWeeklyWorkoutsComplication(typeName)
            ?: error("Weekly workouts complication type '$typeName' returned null")
        val boundProfileId = store.bindingFlow.value?.boundProfileId
        val hasResume = boundProfileId != null && store.hasActiveLocalWorkout(boundProfileId)
        return SurfaceTapResult("complication_workouts_$typeName", spec.destinationRoute, hasResume)
    }

    fun storeCounts(): SurfaceStoreSnapshot = store.snapshotCounts()

    companion object {
        const val TILE_OPEN_PHONE = WearSurfaceDataFormatter.SELECTOR_TILE_OPEN_PHONE
        const val TILE_WATER = WearSurfaceDataFormatter.SELECTOR_TILE_WATER
        const val TILE_WORKOUTS = WearSurfaceDataFormatter.SELECTOR_TILE_WORKOUTS
        const val TILE_VITALS = WearSurfaceDataFormatter.SELECTOR_TILE_VITALS
        const val COMPLICATION_SHORT_TEXT = "SHORT_TEXT"
        const val COMPLICATION_RANGED_VALUE = "RANGED_VALUE"
    }
}
