package com.example.healthjournal.wear.data

import com.example.healthjournal.core.domain.CoreHydrationValidation
import com.example.healthjournal.core.domain.CoreJournalNoteFormatter
import com.example.healthjournal.core.domain.CoreNoteResult
import com.example.healthjournal.core.domain.CoreUnitConverter
import com.example.healthjournal.core.domain.CoreUnitSystem
import com.example.healthjournal.core.domain.CoreVitalCategory
import com.example.healthjournal.core.domain.CoreVitalCheck
import com.example.healthjournal.core.domain.CoreVitalValidation
import com.example.healthjournal.core.domain.CoreWatchNoteTag
import com.example.healthjournal.core.sync.WearEntityType
import com.example.healthjournal.core.sync.WearJournalRecordDto
import com.example.healthjournal.core.sync.WearMutationEnvelopeDto
import com.example.healthjournal.core.sync.WearMutationOperation
import com.example.healthjournal.core.sync.WearWaterRecordDto
import com.example.healthjournal.wear.data.local.WearBindingStateEntity
import com.example.healthjournal.wear.data.local.WearDatabase
import com.example.healthjournal.wear.data.local.WearEntryTagCrossRef
import com.example.healthjournal.wear.data.local.WearJournalEntryEntity
import com.example.healthjournal.wear.data.local.WearWaterLogEntity
import com.example.healthjournal.wear.sync.EnqueueResult
import com.example.healthjournal.wear.sync.OutboundMutationQueue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.UUID

sealed interface CaptureWriteResult {
    data class Success(val id: String, val queuedCount: Int) : CaptureWriteResult
    data object QueueFull : CaptureWriteResult
    data class InvalidInput(val reason: String) : CaptureWriteResult
    data object NothingToUndo : CaptureWriteResult
}

data class VitalSeedValues(
    val category: CoreVitalCategory,
    val systolic: Int = CoreVitalValidation.DEFAULT_SYSTOLIC,
    val diastolic: Int = CoreVitalValidation.DEFAULT_DIASTOLIC,
    val heartRate: Int = CoreVitalValidation.DEFAULT_HEART_RATE,
    val glucoseDisplay: Double = CoreVitalValidation.DEFAULT_GLUCOSE_MMOL,
    val temperatureDisplay: Double = CoreVitalValidation.DEFAULT_TEMP_C,
    val spo2: Int = CoreVitalValidation.DEFAULT_SPO2
)

interface WearCaptureStore {
    fun observeBindingState(): Flow<WearBindingStateEntity?>
    fun observeQueueCount(): Flow<Int>
    fun observeActiveWaterLogs(profileId: String, localDate: String): Flow<List<WearWaterLogEntity>>
    fun observeCompletedWorkoutCount(profileId: String, weekStartMs: Long, weekEndMs: Long): Flow<Int>
    suspend fun getActiveWaterLogs(profileId: String, localDate: String): List<WearWaterLogEntity>
    suspend fun getLatestActiveWaterLog(profileId: String, localDate: String): WearWaterLogEntity?
    suspend fun upsertWaterLog(entry: WearWaterLogEntity)
    suspend fun getJournalEntries(profileId: String): List<WearJournalEntryEntity>
    suspend fun upsertJournalEntry(entry: WearJournalEntryEntity, tags: List<String>)
}

class RoomWearCaptureStore(private val db: WearDatabase) : WearCaptureStore {
    private val cache = db.wearCacheDao()
    private val queue = db.outboundMutationDao()

    override fun observeBindingState(): Flow<WearBindingStateEntity?> = cache.observeBindingState()
    override fun observeQueueCount(): Flow<Int> = queue.observeCount()
    override fun observeActiveWaterLogs(profileId: String, localDate: String): Flow<List<WearWaterLogEntity>> =
        cache.observeActiveWaterLogs(profileId, localDate)

    override fun observeCompletedWorkoutCount(profileId: String, weekStartMs: Long, weekEndMs: Long): Flow<Int> =
        cache.observeCompletedWorkoutCountInRange(profileId, weekStartMs, weekEndMs)

    override suspend fun getActiveWaterLogs(profileId: String, localDate: String): List<WearWaterLogEntity> =
        cache.getActiveWaterLogsForDate(profileId, localDate)

    override suspend fun getLatestActiveWaterLog(profileId: String, localDate: String): WearWaterLogEntity? =
        cache.getLatestActiveWaterLogForDate(profileId, localDate)

    override suspend fun upsertWaterLog(entry: WearWaterLogEntity) = cache.upsertWaterLog(entry)
    override suspend fun getJournalEntries(profileId: String): List<WearJournalEntryEntity> =
        cache.getAllJournalEntries(profileId)

    override suspend fun upsertJournalEntry(entry: WearJournalEntryEntity, tags: List<String>) {
        cache.upsertJournalEntry(entry)
        cache.deleteTagsForEntry(entry.entryId)
        if (tags.isNotEmpty()) {
            cache.insertTags(tags.map { WearEntryTagCrossRef(entry.entryId, it) })
        }
    }
}

/** In-memory capture store for deterministic JVM unit tests. */
class InMemoryWearCaptureStore(
    initialBinding: WearBindingStateEntity = WearBindingStateEntity(
        boundProfileId = OutboundMutationQueue.DEFAULT_PROFILE_ID,
        boundProfileName = "Me",
        watchBindingEpoch = 1L,
        unitSystem = CoreUnitSystem.METRIC.name,
        dailyWaterTargetMl = 2_000,
        weeklyWorkoutTarget = 4,
        lastPhoneSyncAtMs = 1_000L
    )
) : WearCaptureStore {
    val bindingFlow = MutableStateFlow<WearBindingStateEntity?>(initialBinding)
    val queueCountFlow = MutableStateFlow(0)
    val waterFlow = MutableStateFlow<List<WearWaterLogEntity>>(emptyList())
    val journalEntries = mutableListOf<Pair<WearJournalEntryEntity, List<String>>>()
    val completedWorkoutCountFlow = MutableStateFlow(0)

    override fun observeBindingState(): Flow<WearBindingStateEntity?> = bindingFlow
    override fun observeQueueCount(): Flow<Int> = queueCountFlow
    override fun observeActiveWaterLogs(profileId: String, localDate: String): Flow<List<WearWaterLogEntity>> =
        waterFlow.map { list ->
            list.filter { it.profileId == profileId && it.localDate == localDate && it.deletedAtMs == null }
                .sortedWith(compareByDescending<WearWaterLogEntity> { it.timestampMs }.thenByDescending { it.createdAtMs })
        }

    override fun observeCompletedWorkoutCount(profileId: String, weekStartMs: Long, weekEndMs: Long): Flow<Int> =
        completedWorkoutCountFlow

    override suspend fun getActiveWaterLogs(profileId: String, localDate: String): List<WearWaterLogEntity> =
        waterFlow.value
            .filter { it.profileId == profileId && it.localDate == localDate && it.deletedAtMs == null }
            .sortedWith(compareByDescending<WearWaterLogEntity> { it.timestampMs }.thenByDescending { it.createdAtMs })

    override suspend fun getLatestActiveWaterLog(profileId: String, localDate: String): WearWaterLogEntity? =
        getActiveWaterLogs(profileId, localDate).firstOrNull()

    override suspend fun upsertWaterLog(entry: WearWaterLogEntity) {
        waterFlow.value = waterFlow.value.filterNot { it.id == entry.id } + entry
    }

    override suspend fun getJournalEntries(profileId: String): List<WearJournalEntryEntity> =
        journalEntries.map { it.first }
            .filter { it.profileId == profileId && it.deletedAtMs == null }
            .sortedByDescending { it.timestampMs }

    override suspend fun upsertJournalEntry(entry: WearJournalEntryEntity, tags: List<String>) {
        journalEntries.removeAll { it.first.entryId == entry.entryId }
        journalEntries += entry to tags
    }
}

class WearCaptureRepository(
    private val store: WearCaptureStore,
    private val queue: OutboundMutationQueue,
    private val onLocalMutationCommitted: suspend () -> Unit = {},
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val zoneId: () -> ZoneId = ZoneId::systemDefault,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() }
) {
    fun observeBindingState(): Flow<WearBindingStateEntity?> = store.observeBindingState()
    fun observeQueueCount(): Flow<Int> = store.observeQueueCount()
    fun observeTodayWaterLogs(profileId: String): Flow<List<WearWaterLogEntity>> =
        store.observeActiveWaterLogs(profileId, todayLocalDate())

    fun observeThisWeekCompletedWorkouts(profileId: String): Flow<Int> {
        val zone = zoneId()
        val nowInstant = Instant.ofEpochMilli(nowMs()).atZone(zone)
        val weekStart = nowInstant.toLocalDate()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            .atStartOfDay(zone)
            .toInstant().toEpochMilli()
        val weekEnd = weekStart + 7L * 24L * 60L * 60L * 1_000L - 1L
        return store.observeCompletedWorkoutCount(profileId, weekStart, weekEnd)
    }

    fun todayLocalDate(): String = CoreHydrationValidation.captureLocalDate(nowMs(), zoneId())

    suspend fun currentUnitSystem(): CoreUnitSystem {
        val name = queue.getOrInitBindingState().unitSystem
        return runCatching { CoreUnitSystem.valueOf(name) }.getOrDefault(CoreUnitSystem.METRIC)
    }

    suspend fun addWater(amountMl: Int): CaptureWriteResult {
        if (!CoreHydrationValidation.validateAmountMl(amountMl)) {
            return CaptureWriteResult.InvalidInput("water_out_of_range")
        }
        val binding = queue.getOrInitBindingState()
        val now = nowMs()
        val localDate = CoreHydrationValidation.captureLocalDate(now, zoneId())
        val entry = WearWaterLogEntity(
            id = idGenerator(),
            profileId = binding.boundProfileId,
            localDate = localDate,
            timestampMs = now,
            createdAtMs = now,
            amountMl = amountMl,
            deletedAtMs = null,
            lastModifiedMs = now
        )
        val result = queue.enqueue(entry.toEnvelope(WearMutationOperation.UPSERT))
        return when (result) {
            is EnqueueResult.Enqueued -> {
                store.upsertWaterLog(entry)
                onLocalMutationCommitted()
                CaptureWriteResult.Success(entry.id, result.queuedCount)
            }
            is EnqueueResult.QueueFull -> CaptureWriteResult.QueueFull
            is EnqueueResult.RejectedNonSyncable -> CaptureWriteResult.InvalidInput(result.reason)
        }
    }

    suspend fun addPresetWater(): CaptureWriteResult =
        addWater(CoreHydrationValidation.presetAmountMl(currentUnitSystem()))

    suspend fun undoLastWater(): CaptureWriteResult {
        val binding = queue.getOrInitBindingState()
        val localDate = CoreHydrationValidation.captureLocalDate(nowMs(), zoneId())
        val latest = store.getLatestActiveWaterLog(binding.boundProfileId, localDate)
            ?: return CaptureWriteResult.NothingToUndo
        val now = nowMs()
        val tombstoned = latest.copy(deletedAtMs = now, lastModifiedMs = now)
        val result = queue.enqueue(tombstoned.toEnvelope(WearMutationOperation.TOMBSTONE))
        return when (result) {
            is EnqueueResult.Enqueued -> {
                store.upsertWaterLog(tombstoned)
                onLocalMutationCommitted()
                CaptureWriteResult.Success(tombstoned.id, result.queuedCount)
            }
            is EnqueueResult.QueueFull -> CaptureWriteResult.QueueFull
            is EnqueueResult.RejectedNonSyncable -> CaptureWriteResult.InvalidInput(result.reason)
        }
    }

    suspend fun latestSeedFor(category: CoreVitalCategory, unitSystem: CoreUnitSystem): VitalSeedValues {
        val binding = queue.getOrInitBindingState()
        val entries = store.getJournalEntries(binding.boundProfileId).filter { !it.isArchived }
        val latestBp = entries.firstOrNull { it.bpSystolic != null && it.bpDiastolic != null }
        val latestHr = entries.firstOrNull { it.heartRateAvg != null }?.heartRateAvg
        val latestGlucose = entries.firstOrNull { it.bloodGlucoseMmol != null }?.bloodGlucoseMmol
        val latestTemp = entries.firstOrNull { it.bodyTemperatureC != null }?.bodyTemperatureC
        val latestSpo2 = entries.firstOrNull { it.spo2Percent != null }?.spo2Percent

        val glucoseMmol = latestGlucose ?: CoreVitalValidation.DEFAULT_GLUCOSE_MMOL
        val tempC = latestTemp ?: CoreVitalValidation.DEFAULT_TEMP_C
        val glucoseDisplay = if (unitSystem == CoreUnitSystem.IMPERIAL) {
            kotlin.math.round(CoreUnitConverter.mmolToMgdl(glucoseMmol))
        } else {
            glucoseMmol
        }
        val tempDisplay = if (unitSystem == CoreUnitSystem.IMPERIAL) {
            CoreUnitConverter.celsiusToFahrenheit(tempC)
        } else {
            tempC
        }
        return VitalSeedValues(
            category = category,
            systolic = latestBp?.bpSystolic?.toInt() ?: CoreVitalValidation.DEFAULT_SYSTOLIC,
            diastolic = latestBp?.bpDiastolic?.toInt() ?: CoreVitalValidation.DEFAULT_DIASTOLIC,
            heartRate = latestHr ?: CoreVitalValidation.DEFAULT_HEART_RATE,
            glucoseDisplay = glucoseDisplay,
            temperatureDisplay = tempDisplay,
            spo2 = latestSpo2 ?: CoreVitalValidation.DEFAULT_SPO2
        )
    }

    suspend fun saveBloodPressure(systolic: Int, diastolic: Int, optionalHr: Int?): CaptureWriteResult {
        val check = CoreVitalValidation.validateBloodPressure(systolic, diastolic, optionalHr)
        if (check is CoreVitalCheck.Invalid) return CaptureWriteResult.InvalidInput(check.reason)
        val desc = if (optionalHr != null) {
            "BP $systolic/$diastolic mmHg · HR $optionalHr bpm"
        } else {
            "BP $systolic/$diastolic mmHg"
        }
        return persistVitalEntry(
            description = desc,
            bpSystolic = systolic.toDouble(),
            bpDiastolic = diastolic.toDouble(),
            heartRateAvg = optionalHr
        )
    }

    suspend fun saveHeartRate(bpm: Int): CaptureWriteResult {
        val check = CoreVitalValidation.validateHeartRate(bpm)
        if (check is CoreVitalCheck.Invalid) return CaptureWriteResult.InvalidInput(check.reason)
        return persistVitalEntry(description = "Heart Rate $bpm bpm", heartRateAvg = bpm)
    }

    suspend fun saveGlucose(displayValue: Double, unitSystem: CoreUnitSystem): CaptureWriteResult {
        val check = CoreVitalValidation.validateGlucose(displayValue, unitSystem)
        if (check is CoreVitalCheck.Invalid) return CaptureWriteResult.InvalidInput(check.reason)
        val canonical = CoreVitalValidation.toCanonicalGlucoseMmol(displayValue, unitSystem)
        val unitLabel = if (unitSystem == CoreUnitSystem.IMPERIAL) "mg/dL" else "mmol/L"
        return persistVitalEntry(
            description = "Glucose ${CoreUnitConverter.formatDouble(displayValue)} $unitLabel",
            bloodGlucoseMmol = canonical
        )
    }

    suspend fun saveTemperature(displayValue: Double, unitSystem: CoreUnitSystem): CaptureWriteResult {
        val check = CoreVitalValidation.validateTemperature(displayValue, unitSystem)
        if (check is CoreVitalCheck.Invalid) return CaptureWriteResult.InvalidInput(check.reason)
        val canonical = CoreVitalValidation.toCanonicalTempC(displayValue, unitSystem)
        val unitLabel = if (unitSystem == CoreUnitSystem.IMPERIAL) "°F" else "°C"
        return persistVitalEntry(
            description = "Temperature ${CoreUnitConverter.formatDouble(displayValue)} $unitLabel",
            bodyTemperatureC = canonical
        )
    }

    suspend fun saveSpo2(percent: Int): CaptureWriteResult {
        val check = CoreVitalValidation.validateSpo2(percent)
        if (check is CoreVitalCheck.Invalid) return CaptureWriteResult.InvalidInput(check.reason)
        return persistVitalEntry(description = "SpO2 $percent%", spo2Percent = percent)
    }

    suspend fun saveNote(rawText: String, tags: Iterable<CoreWatchNoteTag>): CaptureWriteResult =
        when (val formatted = CoreJournalNoteFormatter.validateAndFormat(rawText, tags)) {
            CoreNoteResult.Blank -> CaptureWriteResult.InvalidInput("blank_note")
            is CoreNoteResult.TooLong -> CaptureWriteResult.InvalidInput("note_too_long")
            is CoreNoteResult.Valid -> persistJournalEntry(
                description = formatted.htmlBody,
                tags = formatted.canonicalTags
            )
        }

    private suspend fun persistVitalEntry(
        description: String,
        bpSystolic: Double? = null,
        bpDiastolic: Double? = null,
        heartRateAvg: Int? = null,
        bloodGlucoseMmol: Double? = null,
        bodyTemperatureC: Double? = null,
        spo2Percent: Int? = null
    ): CaptureWriteResult = persistJournalEntry(
        description = description,
        tags = listOf("health"),
        bpSystolic = bpSystolic,
        bpDiastolic = bpDiastolic,
        heartRateAvg = heartRateAvg,
        bloodGlucoseMmol = bloodGlucoseMmol,
        bodyTemperatureC = bodyTemperatureC,
        spo2Percent = spo2Percent
    )

    private suspend fun persistJournalEntry(
        description: String,
        tags: List<String>,
        bpSystolic: Double? = null,
        bpDiastolic: Double? = null,
        heartRateAvg: Int? = null,
        bloodGlucoseMmol: Double? = null,
        bodyTemperatureC: Double? = null,
        spo2Percent: Int? = null
    ): CaptureWriteResult {
        val binding = queue.getOrInitBindingState()
        val now = nowMs()
        val entity = WearJournalEntryEntity(
            entryId = idGenerator(),
            profileId = binding.boundProfileId,
            timestampMs = now,
            lastModifiedMs = now,
            description = description,
            bpSystolic = bpSystolic,
            bpDiastolic = bpDiastolic,
            heartRateAvg = heartRateAvg,
            bloodGlucoseMmol = bloodGlucoseMmol,
            bodyTemperatureC = bodyTemperatureC,
            spo2Percent = spo2Percent
        )
        val envelope = WearMutationEnvelopeDto(
            entityType = WearEntityType.JOURNAL_ENTRY,
            entityUuid = entity.entryId,
            operation = WearMutationOperation.UPSERT,
            clientLastModifiedMs = now,
            journal = WearJournalRecordDto(
                entryId = entity.entryId,
                timestampMs = now,
                lastModifiedMs = now,
                description = description,
                tags = tags,
                bpSystolic = bpSystolic,
                bpDiastolic = bpDiastolic,
                heartRateAvg = heartRateAvg,
                bloodGlucoseMmol = bloodGlucoseMmol,
                bodyTemperatureC = bodyTemperatureC,
                spo2Percent = spo2Percent
            )
        )
        return when (val result = queue.enqueue(envelope)) {
            is EnqueueResult.Enqueued -> {
                store.upsertJournalEntry(entity, tags)
                onLocalMutationCommitted()
                CaptureWriteResult.Success(entity.entryId, result.queuedCount)
            }
            is EnqueueResult.QueueFull -> CaptureWriteResult.QueueFull
            is EnqueueResult.RejectedNonSyncable -> CaptureWriteResult.InvalidInput(result.reason)
        }
    }

    private fun WearWaterLogEntity.toEnvelope(operation: WearMutationOperation) = WearMutationEnvelopeDto(
        entityType = WearEntityType.WATER_LOG,
        entityUuid = id,
        operation = operation,
        clientLastModifiedMs = lastModifiedMs,
        water = WearWaterRecordDto(
            id = id,
            localDate = localDate,
            timestampMs = timestampMs,
            createdAtMs = createdAtMs,
            amountMl = amountMl,
            deletedAtMs = deletedAtMs,
            lastModifiedMs = lastModifiedMs
        )
    )
}
