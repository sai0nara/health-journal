package com.example.healthjournal.viewmodel

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.healthjournal.R
import com.example.healthjournal.auth.GoogleAuthManager
import com.example.healthjournal.auth.SessionManager
import com.example.healthjournal.data.JournalRepository
import com.example.healthjournal.data.ProfileRepository
import com.example.healthjournal.data.local.AttachmentData
import com.example.healthjournal.data.local.HealthSyncSettings
import com.example.healthjournal.data.local.JournalEntry
import com.example.healthjournal.data.local.ProfileEntity
import com.example.healthjournal.domain.EntryKindTag
import com.example.healthjournal.domain.EntryVitals
import com.example.healthjournal.domain.HashtagParser
import com.example.healthjournal.domain.TagIdentity
import com.example.healthjournal.domain.ValidateVitals
import com.example.healthjournal.domain.VitalCategory
import com.example.healthjournal.health.HealthConnectManager
import com.example.healthjournal.media.AndroidMediaCompressionService
import com.example.healthjournal.media.MediaCompressionService
import com.example.healthjournal.sync.SyncManager
import com.example.healthjournal.sync.SyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class HealthSyncResult(
    val bpSystolic: Double? = null,
    val bpDiastolic: Double? = null,
    val heartRate: Int? = null,
    val sleepHours: Float? = null,
    val targetProfileId: String = com.example.healthjournal.data.local.SELF_PROFILE_ID
)

interface IJournalViewModel {
    val allEntries: StateFlow<List<JournalEntry>>
    val archivedEntries: StateFlow<List<JournalEntry>>
    val reactiveArchivedEntries: StateFlow<List<JournalEntry>>
    val isUserSignedIn: StateFlow<Boolean>
    val syncStatus: StateFlow<String?>
    val userEmail: StateFlow<String?>
    val isManualSyncActive: StateFlow<Boolean>
    val authRequired: StateFlow<Boolean>
    val searchQuery: StateFlow<String>
    val archiveSearchQuery: StateFlow<String>
    val isAscending: StateFlow<Boolean>
    val selectedTags: StateFlow<Set<String>>
    val tagsByEntry: StateFlow<Map<String, List<String>>>
    val activeProfileId: StateFlow<String>
    val activeProfile: StateFlow<ProfileEntity?>
    val dateFilter: StateFlow<com.example.healthjournal.domain.HistoryDateFilter>
    val visibleMonth: StateFlow<java.time.YearMonth>
    val daysWithEntriesInVisibleMonth: StateFlow<Set<java.time.LocalDate>>

    fun addEntry(
        description: String,
        timestamp: Long = System.currentTimeMillis(),
        photoUrls: List<String> = emptyList(),
        attachments: List<AttachmentData> = emptyList(),
        bpSystolic: Double? = null,
        bpDiastolic: Double? = null,
        heartRate: Int? = null,
        sleepHours: Float? = null,
        bloodGlucoseMmol: Double? = null,
        bodyTemperatureC: Double? = null,
        spo2Percent: Int? = null,
        tags: Set<String> = emptySet(),
        profileId: String
    )
    /** Saves [entry] with exactly [tags] plus hashtags re-parsed from its text; callers must pass the complete chip selection. */
    fun updateEntry(entry: JournalEntry, tags: Set<String>, profileId: String)
    /** Replaces the five editable vitals on [entryId] and marks the row pending sync. */
    fun updateVitals(entryId: String, vitals: EntryVitals)
    /** Updates strictly [category]'s column(s) on [entryId] while preserving all other vitals. */
    fun updateVitalCategory(entryId: String, category: VitalCategory, vitals: EntryVitals)
    suspend fun getEntryById(entryId: String): JournalEntry?
    fun signIn(activityContext: Context, onResolutionRequired: (android.app.PendingIntent) -> Unit)
    fun requestDriveAuth(onResolutionRequired: (android.app.PendingIntent) -> Unit)
    fun syncNow()
    fun signOut()

    fun setSearchQuery(query: String)
    fun setArchiveSearchQuery(query: String)
    fun setSortOrder(isAsc: Boolean)
    fun toggleTag(tag: String)
    fun setDateFilter(filter: com.example.healthjournal.domain.HistoryDateFilter)
    fun clearDateFilter()
    fun setVisibleMonth(yearMonth: java.time.YearMonth)

    // Health Connect
    val healthPermissions: Set<String>
    val isHealthSyncEnabled: StateFlow<Boolean>
    fun refreshHealthSyncSetting()
    fun setHealthSyncEnabled(enabled: Boolean)
    suspend fun hasHealthPermissions(): Boolean
    fun checkHealthAvailability(): Int
    suspend fun syncHealthData(
        timestamp: Long,
        targetProfileId: String = activeProfileId.value
    ): HealthSyncResult

    // Archive & Delete
    fun archiveEntry(entryId: String)
    fun restoreEntry(entryId: String)
    fun deleteEntries(entryIds: List<String>)
    fun emptyArchive()
    suspend fun savePersistentFile(uri: android.net.Uri, isPhoto: Boolean): String?
}

private data class FilterParams(
    val query: String,
    val isAsc: Boolean,
    val tags: Set<String>,
    val dateFilter: com.example.healthjournal.domain.HistoryDateFilter
)

class JournalViewModel(
    application: Application,
    private val repository: JournalRepository,
    private val authManager: GoogleAuthManager,
    private val sessionManager: SessionManager,
    private val healthManager: HealthConnectManager,
    private val mediaService: MediaCompressionService,
    private val ioContext: kotlin.coroutines.CoroutineContext = Dispatchers.IO,
    healthSyncEnabledInitial: Boolean? = null,
    profileRepository: ProfileRepository? = null
) : AndroidViewModel(application), IJournalViewModel {

    override val activeProfileId: StateFlow<String> = repository.activeProfileId
    override val activeProfile: StateFlow<ProfileEntity?> =
        profileRepository?.activeProfile?.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        ) ?: MutableStateFlow(null)

    private val _searchQuery = MutableStateFlow("")
    override val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _isAscending = MutableStateFlow(false) // Default Descending (newest first)
    override val isAscending: StateFlow<Boolean> = _isAscending.asStateFlow()

    private val _selectedTags = MutableStateFlow(setOf<String>())
    override val selectedTags: StateFlow<Set<String>> = _selectedTags.asStateFlow()

    private val _dateFilter = MutableStateFlow<com.example.healthjournal.domain.HistoryDateFilter>(com.example.healthjournal.domain.HistoryDateFilter.All)
    override val dateFilter: StateFlow<com.example.healthjournal.domain.HistoryDateFilter> = _dateFilter.asStateFlow()

    private val _visibleMonth = MutableStateFlow(java.time.YearMonth.now())
    override val visibleMonth: StateFlow<java.time.YearMonth> = _visibleMonth.asStateFlow()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override val daysWithEntriesInVisibleMonth: StateFlow<Set<java.time.LocalDate>> = _visibleMonth
        .flatMapLatest { ym ->
            val zone = java.time.ZoneId.systemDefault()
            val startMillis = ym.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val endMillis = ym.atEndOfMonth().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1L
            repository.getActiveEntryTimestampsInDateRange(startMillis, endMillis).map { timestamps ->
                timestamps.map { ts ->
                    java.time.Instant.ofEpochMilli(ts).atZone(zone).toLocalDate()
                }.toSet()
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptySet()
        )

    override val tagsByEntry: StateFlow<Map<String, List<String>>> =
        repository.allTags.map { refs -> refs.groupBy({ it.entryId }, { it.tag }) }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyMap()
            )

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override val allEntries: StateFlow<List<JournalEntry>> = combine(
        _searchQuery, _isAscending, _selectedTags, _dateFilter
    ) { query, isAsc, tags, dateFilter ->
        FilterParams(query, isAsc, tags, dateFilter)
    }.flatMapLatest { params ->
        val baseFlow = if (params.tags.isEmpty()) {
            if (params.query.isBlank()) {
                repository.getEntriesSortedByDate(params.isAsc)
            } else {
                repository.searchEntries(params.query, params.isAsc)
            }
        } else {
            repository.searchEntriesWithTags(params.query, params.tags.toList(), params.isAsc)
        }

        when (val filter = params.dateFilter) {
            is com.example.healthjournal.domain.HistoryDateFilter.All -> baseFlow
            is com.example.healthjournal.domain.HistoryDateFilter.SingleDay,
            is com.example.healthjournal.domain.HistoryDateFilter.Period -> {
                val epochRange = filter.toEpochRange()
                baseFlow.map { entries ->
                    entries.filter { epochRange.contains(it.timestamp) }
                }
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    override val archivedEntries: StateFlow<List<JournalEntry>> = repository.archivedEntries
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private val _archiveSearchQuery = MutableStateFlow("")
    override val archiveSearchQuery: StateFlow<String> = _archiveSearchQuery.asStateFlow()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override val reactiveArchivedEntries: StateFlow<List<JournalEntry>> = combine(_archiveSearchQuery, _selectedTags) { query, tags ->
        query to tags
    }.flatMapLatest { (query, tags) ->
        if (tags.isEmpty()) {
            if (query.isBlank()) {
                repository.archivedEntries
            } else {
                repository.searchArchivedEntries(query)
            }
        } else {
            repository.searchArchivedEntriesWithTags(query, tags.toList())
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _isUserSignedIn = MutableStateFlow(sessionManager.getUserEmail() != null)
    override val isUserSignedIn: StateFlow<Boolean> = _isUserSignedIn.asStateFlow()

    private val _userEmail = MutableStateFlow(sessionManager.getUserEmail())
    override val userEmail: StateFlow<String?> = _userEmail.asStateFlow()

    private val _syncStatus = MutableStateFlow<String?>(null)
    override val syncStatus: StateFlow<String?> = _syncStatus.asStateFlow()

    /**
     * True while a user-initiated sync is still in flight. Drives the
     * pull-to-refresh indicator; false as soon as the manual work reaches a
     * terminal state or blocks on re-authorization (an endless spinner while
     * waiting for the user to act is exactly the defect this avoids).
     */
    private val _isManualSyncActive = MutableStateFlow(false)
    override val isManualSyncActive: StateFlow<Boolean> = _isManualSyncActive.asStateFlow()

    /**
     * Mirrors [SyncWorker.KEY_AUTH_REQUIRED] from the observed work: true when
     * the last run could not obtain a Drive token silently, meaning the user
     * must (re-)grant consent — including accounts that restored a signed-in
     * session but lost the Play-services authorization. Drives the Settings
     * re-authorize action; [isManualSyncActive] already excludes this state so
     * the pull-to-refresh spinner is not stuck waiting on the user.
     */
    private val _authRequired = MutableStateFlow(false)
    override val authRequired: StateFlow<Boolean> = _authRequired.asStateFlow()

    /** Combined UI observation of the periodic and manual sync work. */
    private data class SyncObservation(
        val status: String?,
        val manualActive: Boolean,
        val failedMessage: String?,
        val authRequired: Boolean
    )

    private val TAG = "JournalViewModel"

    init {
        // Observe WorkManager for the sync work names actually used by SyncManager.
        // Manual work is evaluated first and wins over periodic work: the merged
        // firstOrNull() approach let a periodic ENQUEUED emission overwrite a
        // manual "Synced" before the UI ever observed it (StateFlow conflation).
        viewModelScope.launch {
            val workManager = WorkManager.getInstance(getApplication())
            var failureToastShown = false
            combine(
                workManager.getWorkInfosForUniqueWorkFlow(SyncManager.PERIODIC_WORK_NAME),
                workManager.getWorkInfosForUniqueWorkFlow(SyncManager.MANUAL_WORK_NAME)
            ) { periodicInfos, manualInfos ->
                val manual = manualInfos.firstOrNull()
                val periodic = periodicInfos.firstOrNull()

                fun WorkInfo?.authRequired(): Boolean =
                    this?.progress?.getBoolean(SyncWorker.KEY_AUTH_REQUIRED, false) == true

                val app = getApplication<Application>()
                val status: String? = when {
                    manual?.state == WorkInfo.State.RUNNING -> app.getString(R.string.sync_status_syncing)
                    manual?.state == WorkInfo.State.ENQUEUED ->
                        if (manual.authRequired()) app.getString(R.string.sync_status_reauth)
                        else if (manual.runAttemptCount > 0) app.getString(R.string.sync_status_retrying) else app.getString(R.string.sync_status_queued)
                    manual?.state == WorkInfo.State.SUCCEEDED -> app.getString(R.string.sync_status_synced)
                    manual?.state == WorkInfo.State.FAILED -> app.getString(R.string.sync_status_failed)
                    manual?.state == WorkInfo.State.CANCELLED -> app.getString(R.string.sync_status_cancelled)
                    periodic?.state == WorkInfo.State.RUNNING -> app.getString(R.string.sync_status_syncing)
                    periodic?.state == WorkInfo.State.ENQUEUED ->
                        if (periodic.authRequired()) app.getString(R.string.sync_status_reauth)
                        else if (periodic.runAttemptCount > 0) app.getString(R.string.sync_status_retrying) else app.getString(R.string.sync_status_queued)
                    else -> null
                }

                val manualActive = when (manual?.state) {
                    WorkInfo.State.RUNNING -> true
                    WorkInfo.State.ENQUEUED -> !manual.authRequired()
                    else -> false
                }

                val failedMessage = if (manual?.state == WorkInfo.State.FAILED) {
                    manual.outputData.getString("error_message") ?: app.getString(R.string.sync_status_failed)
                } else null

                // Manual work wins, mirroring the status precedence above: a
                // token that satisfied the latest manual run is proof consent
                // is back, even if a stale periodic retry still carries the flag.
                val authRequired = manual?.authRequired() ?: periodic.authRequired()

                SyncObservation(status, manualActive, failedMessage, authRequired)
            }.collect { (status, manualActive, failedMessage, authRequired) ->
                _syncStatus.value = status
                _isManualSyncActive.value = manualActive
                _authRequired.value = authRequired
                if (failedMessage != null) {
                    if (!failureToastShown) {
                        failureToastShown = true
                        viewModelScope.launch(Dispatchers.Main) {
                            android.widget.Toast.makeText(getApplication(), getApplication<Application>().getString(R.string.sync_toast_failed_format, failedMessage), android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                } else {
                    failureToastShown = false
                }
            }
        }
    }

    override fun addEntry(
        description: String, 
        timestamp: Long, 
        photoUrls: List<String>,
        attachments: List<AttachmentData>,
        bpSystolic: Double?,
        bpDiastolic: Double?,
        heartRate: Int?,
        sleepHours: Float?,
        bloodGlucoseMmol: Double?,
        bodyTemperatureC: Double?,
        spo2Percent: Int?,
        tags: Set<String>,
        profileId: String
    ) {
        if (timestamp > System.currentTimeMillis()) {
            Log.w(TAG, "Attempted to add entry in the future. Ignoring.")
            return
        }
        viewModelScope.launch {
            val newEntry = JournalEntry(
                description = description,
                timestamp = timestamp,
                photo_urls = photoUrls,
                attachments = attachments,
                bp_systolic = bpSystolic,
                bp_diastolic = bpDiastolic,
                heart_rate_avg = heartRate,
                sleep_hours = sleepHours,
                blood_glucose_mmol = bloodGlucoseMmol,
                body_temperature_c = bodyTemperatureC,
                spo2_percent = spo2Percent,
                lastModified = System.currentTimeMillis()
            )
            repository.insert(profileId, newEntry)

            val finalTags = TagIdentity.canonicalDistinct(
                tags + HashtagParser.extractHashtags(description)
            )
            finalTags.forEach { tag ->
                repository.addTag(profileId, newEntry.entry_id, tag)
            }

            if (_isUserSignedIn.value) {
                SyncManager.enqueuePeriodicSync(getApplication())
            }
        }
    }

    override fun updateEntry(entry: JournalEntry, tags: Set<String>, profileId: String) {
        // A stale edit screen must never write into whichever profile is active now.
        if (entry.profileId != profileId) return
        viewModelScope.launch {
            // Update lastModified to ensure local edits "win" in sync conflict resolution
            // Keep the original timestamp (creation date)
            repository.insert(
                profileId,
                entry.copy(isSynced = false, syncStatus = "PENDING_SYNC", lastModified = System.currentTimeMillis())
            )

            // Refresh tags: remove all existing and add the current chip
            // selection plus re-parsed hashtags. Inline text still wins: a
            // #word left in the text keeps its tag even if the chip is off.
            val existingTags = repository.getTagsForEntry(profileId, entry.entry_id)
            existingTags.forEach { tag ->
                repository.removeTag(profileId, entry.entry_id, tag)
            }
            val finalTags = TagIdentity.canonicalDistinct(
                tags + HashtagParser.extractHashtags(entry.description)
            )
            finalTags.forEach { tag ->
                repository.addTag(profileId, entry.entry_id, tag)
            }

            if (_isUserSignedIn.value) {
                SyncManager.enqueuePeriodicSync(getApplication())
            }
        }
    }

    override fun updateVitals(entryId: String, vitals: EntryVitals) {
        viewModelScope.launch {
            val entry = repository.getEntryById(entryId) ?: return@launch
            persistUpdatedVitals(
                entry = entry,
                merged = vitals,
                useExplicitProfileId = false,
                pruneAutoHealthTag = false
            )
        }
    }

    override fun updateVitalCategory(entryId: String, category: VitalCategory, vitals: EntryVitals) {
        viewModelScope.launch {
            val entry = repository.getEntryById(entryId) ?: return@launch
            val existingVitals = EntryVitals(
                bpSystolic = entry.bp_systolic,
                bpDiastolic = entry.bp_diastolic,
                heartRate = entry.heart_rate_avg,
                bloodGlucoseMmol = entry.blood_glucose_mmol,
                bodyTemperatureC = entry.body_temperature_c,
                spo2Percent = entry.spo2_percent
            )
            val merged = ValidateVitals.applyCategoryPatch(existingVitals, vitals, category)
            persistUpdatedVitals(
                entry = entry,
                merged = merged,
                useExplicitProfileId = true,
                pruneAutoHealthTag = true
            )
        }
    }

    private suspend fun persistUpdatedVitals(
        entry: JournalEntry,
        merged: EntryVitals,
        useExplicitProfileId: Boolean,
        pruneAutoHealthTag: Boolean
    ) {
        val hasUpdatedVitals = merged.hasAny()
        val updatedDescription = if (hasUpdatedVitals && entry.description.isBlank()) {
            EntryKindTag.VITALS_DESCRIPTION
        } else {
            entry.description
        }
        val updatedEntry = entry.copy(
            description = updatedDescription,
            bp_systolic = merged.bpSystolic,
            bp_diastolic = merged.bpDiastolic,
            heart_rate_avg = merged.heartRate,
            blood_glucose_mmol = merged.bloodGlucoseMmol,
            body_temperature_c = merged.bodyTemperatureC,
            spo2_percent = merged.spo2Percent,
            isSynced = false,
            syncStatus = "PENDING_SYNC",
            lastModified = System.currentTimeMillis()
        )
        if (useExplicitProfileId) {
            repository.insert(entry.profileId, updatedEntry)
        } else {
            repository.insert(updatedEntry)
        }

        if (hasUpdatedVitals) {
            repository.addTag(entry.profileId, entry.entry_id, EntryKindTag.forVitals())
        } else if (
            pruneAutoHealthTag &&
            entry.sleep_hours == null &&
            EntryKindTag.HEALTH !in HashtagParser.extractHashtags(updatedDescription)
        ) {
            repository.removeTag(entry.profileId, entry.entry_id, EntryKindTag.forVitals())
        }

        if (_isUserSignedIn.value) {
            SyncManager.enqueuePeriodicSync(getApplication())
        }
    }

    override suspend fun getEntryById(entryId: String): JournalEntry? {
        return repository.getEntryById(entryId)
    }

    override fun signIn(activityContext: Context, onResolutionRequired: (android.app.PendingIntent) -> Unit) {
        viewModelScope.launch(ioContext) {
            try {
                Log.d(TAG, "Sign in initiated")
                val credential = authManager.signIn(activityContext)
                Log.d(TAG, "Sign in successful for ${credential.id}")
                sessionManager.saveUserEmail(credential.id)
                _isUserSignedIn.value = true
                _userEmail.value = credential.id
                
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(getApplication(), getApplication<Application>().getString(R.string.sync_toast_signed_in_format, credential.id), android.widget.Toast.LENGTH_SHORT).show()
                }

                requestDriveAuth(onResolutionRequired)
            } catch (e: Exception) {
                Log.e(TAG, "Sign in failed", e)
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(getApplication(), getApplication<Application>().getString(R.string.sync_toast_sign_in_failed_format, e.localizedMessage), android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun requestDriveAuth(onResolutionRequired: (android.app.PendingIntent) -> Unit) {
        val email = sessionManager.getUserEmail() ?: return
        
        Log.d(TAG, "Requesting Drive authorization for $email")
        authManager.requestDriveAuthorization(
            onResolutionRequired = { pendingIntent ->
                Log.d(TAG, "Resolution required for Drive access")
                onResolutionRequired(pendingIntent)
            },
            onSuccess = { _ ->
                Log.d(TAG, "Drive authorization successful")
                _syncStatus.value = getApplication<Application>().getString(R.string.sync_status_authenticated)
                viewModelScope.launch(Dispatchers.Main) {
                    android.widget.Toast.makeText(getApplication(), getApplication<Application>().getString(R.string.sync_toast_drive_auth), android.widget.Toast.LENGTH_SHORT).show()
                }
                syncNow()
            }
        )
    }

    override fun syncNow() {
        val email = sessionManager.getUserEmail() ?: return
        Log.d(TAG, "Sync now triggered for $email")
        SyncManager.triggerManualSync(getApplication())
        _syncStatus.value = getApplication<Application>().getString(R.string.sync_status_requested)
        android.widget.Toast.makeText(getApplication(), getApplication<Application>().getString(R.string.sync_toast_syncing_drive), android.widget.Toast.LENGTH_SHORT).show()
    }

    override fun signOut() {
        viewModelScope.launch {
            Log.d(TAG, "Sign out initiated")
            authManager.signOut()
            sessionManager.clearSession()
            _isUserSignedIn.value = false
            _userEmail.value = null
            _syncStatus.value = null
            android.widget.Toast.makeText(getApplication(), getApplication<Application>().getString(R.string.sync_toast_signed_out), android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    override fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    override fun setArchiveSearchQuery(query: String) {
        _archiveSearchQuery.value = query
    }

    override fun setSortOrder(isAsc: Boolean) {
        _isAscending.value = isAsc
    }

    override fun setDateFilter(filter: com.example.healthjournal.domain.HistoryDateFilter) {
        _dateFilter.value = filter
    }

    override fun clearDateFilter() {
        _dateFilter.value = com.example.healthjournal.domain.HistoryDateFilter.All
    }

    override fun setVisibleMonth(yearMonth: java.time.YearMonth) {
        _visibleMonth.value = yearMonth
    }

    override fun toggleTag(tag: String) {
        val canonical = TagIdentity.canonical(tag)
        val current = _selectedTags.value
        if (current.contains(canonical)) {
            _selectedTags.value = current - canonical
        } else {
            _selectedTags.value = current + canonical
        }
    }

    fun toggleEntryTag(entryId: String, tag: String) {
        viewModelScope.launch {
            val canonical = TagIdentity.canonical(tag)
            val tags = repository.getTagsForEntry(entryId)
            if (tags.contains(canonical)) {
                repository.removeTag(entryId, canonical)
            } else {
                repository.addTag(entryId, canonical)
            }
            // Spec §4: tag changes must set PENDING_SYNC and bump lastModified
            repository.markEntryDirty(entryId)
            if (_isUserSignedIn.value) {
                SyncManager.enqueuePeriodicSync(getApplication())
            }
        }
    }

    suspend fun getTagsForEntry(entryId: String): List<String> {
        return repository.getTagsForEntry(entryId)
    }

    // Health Connect Implementation

    /**
     * User opt-in gate for every Health Connect call. Defaults to disabled
     * (privacy-first): an explicit [healthSyncEnabledInitial] wins (used by
     * tests), otherwise the persisted [HealthSyncSettings] value is read and
     * any unreadable state falls back to disabled.
     */
    private val _isHealthSyncEnabled = MutableStateFlow(
        healthSyncEnabledInitial
            ?: runCatching {
                HealthSyncSettings.read(getApplication())
            }.getOrDefault(false)
    )
    override val isHealthSyncEnabled: StateFlow<Boolean> = _isHealthSyncEnabled.asStateFlow()

    override fun refreshHealthSyncSetting() {
        _isHealthSyncEnabled.value = runCatching {
            HealthSyncSettings.read(getApplication())
        }.getOrDefault(false)
    }

    override fun setHealthSyncEnabled(enabled: Boolean) {
        HealthSyncSettings.write(getApplication(), enabled)
        _isHealthSyncEnabled.value = enabled
    }

    override val healthPermissions: Set<String>
        get() = healthManager.requiredPermissions.toSet()

    override suspend fun hasHealthPermissions(): Boolean {
        if (!_isHealthSyncEnabled.value) return false
        return healthManager.hasAllPermissions()
    }

    override fun checkHealthAvailability(): Int {
        return healthManager.checkAvailability()
    }

    override suspend fun syncHealthData(
        timestamp: Long,
        targetProfileId: String
    ): HealthSyncResult = withContext(ioContext) {
        if (!_isHealthSyncEnabled.value || targetProfileId.isBlank()) {
            return@withContext HealthSyncResult(targetProfileId = targetProfileId)
        }
        val instant = Instant.ofEpochMilli(timestamp)
        val zoneId = ZoneId.systemDefault()
        val startOfDay = instant.atZone(zoneId).toLocalDate().atStartOfDay(zoneId).toInstant()
        val endOfDay = startOfDay.plus(1, java.time.temporal.ChronoUnit.DAYS)

        val bp = healthManager.getLatestBloodPressure(startOfDay, endOfDay)
        val hr = healthManager.getAverageHeartRate(startOfDay, endOfDay)
        val sleep = healthManager.getSleepDurationHours(startOfDay.minus(12, java.time.temporal.ChronoUnit.HOURS), endOfDay)

        HealthSyncResult(
            bpSystolic = bp?.first,
            bpDiastolic = bp?.second,
            heartRate = hr?.toInt(),
            sleepHours = sleep,
            targetProfileId = targetProfileId
        )
    }

    // Archive & Delete
    override fun archiveEntry(entryId: String) {
        viewModelScope.launch {
            repository.archiveEntry(entryId)
            if (_isUserSignedIn.value) {
                SyncManager.enqueuePeriodicSync(getApplication())
            }
        }
    }

    override fun restoreEntry(entryId: String) {
        Log.d(TAG, "Restoring entry: $entryId")
        viewModelScope.launch {
            repository.restoreEntry(entryId)
            if (_isUserSignedIn.value) {
                SyncManager.enqueuePeriodicSync(getApplication())
            }
        }
    }

    override fun deleteEntries(entryIds: List<String>) {
        viewModelScope.launch {
            // Capture file paths before the rows (and their attachment lists) are gone
            val doomedEntries = repository.getEntriesByIds(entryIds)
            deleteLocalFiles(doomedEntries)
            repository.deleteEntries(entryIds)
            if (_isUserSignedIn.value) {
                SyncManager.enqueuePeriodicSync(getApplication())
            }
        }
    }

    override fun emptyArchive() {
        viewModelScope.launch {
            val doomedEntries = repository.getArchivedEntriesList()
            deleteLocalFiles(doomedEntries)
            repository.deleteAllArchived()
            if (_isUserSignedIn.value) {
                SyncManager.enqueuePeriodicSync(getApplication())
            }
        }
    }

    /**
     * Best-effort removal of photo/attachment files that belonged to deleted
     * entries. Only paths inside the app's private filesDir are touched, so a
     * stale or foreign URI can never delete anything outside the sandbox.
     */
    private fun deleteLocalFiles(entries: List<JournalEntry>) {
        // Resolve filesDir lazily: only needed when there is actually something to remove
        if (entries.none { !it.photo_urls.isNullOrEmpty() || !it.attachments.isNullOrEmpty() }) return
        val filesDirPath = getApplication<Application>().filesDir.absolutePath
        entries.forEach { entry ->
            entry.photo_urls?.forEach { url -> deleteSandboxedFile(url, filesDirPath) }
            entry.attachments?.forEach { att -> deleteSandboxedFile(att.uri, filesDirPath) }
        }
    }

    private fun deleteSandboxedFile(uriString: String, filesDirPath: String) {
        runCatching {
            // Parse manually instead of android.net.Uri, which is a stub in JVM
            // unit tests. Local files are always plain "file://" URIs created by
            // savePersistentFile; anything else (https, content) fails the
            // prefix check below and is ignored.
            val rawPath = if (uriString.startsWith("file://")) uriString.removePrefix("file://") else uriString
            val path = java.net.URLDecoder.decode(rawPath, "UTF-8")
            if (path.startsWith(filesDirPath)) {
                java.io.File(path).delete()
            }
        }
    }

    override suspend fun savePersistentFile(uri: android.net.Uri, isPhoto: Boolean): String? = withContext(ioContext) {
        val context = getApplication<Application>()
        try {
            val inputStream = context.contentResolver.openInputStream(uri) ?: return@withContext null
            if (isPhoto) {
                mediaService.compressAndSaveImage(inputStream, uri.lastPathSegment)
            } else {
                val fileName = "doc_${System.currentTimeMillis()}_${java.util.UUID.randomUUID()}"
                val dir = java.io.File(context.filesDir, "attachments")
                dir.mkdirs()
                val persistentFile = java.io.File(dir, fileName)
                inputStream.use { input ->
                    persistentFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                "file://${persistentFile.absolutePath}"
            }
        } catch (e: Exception) {
            Log.e("JournalViewModel", "Error saving persistent file for URI: $uri", e)
            null
        }
    }
}

class JournalViewModelFactory(
    private val application: Application,
    private val repository: JournalRepository,
    private val profileRepository: ProfileRepository
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(JournalViewModel::class.java)) {
            val authManager = GoogleAuthManager(application)
            val sessionManager = SessionManager(application)
            val healthManager = HealthConnectManager(application)
            val mediaService = AndroidMediaCompressionService(application)
            @Suppress("UNCHECKED_CAST")
            return JournalViewModel(
                application,
                repository,
                authManager,
                sessionManager,
                healthManager,
                mediaService,
                profileRepository = profileRepository
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
