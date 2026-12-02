package com.example.healthjournal.export

import android.net.Uri
import com.example.healthjournal.data.BodyMeasurementRepository
import com.example.healthjournal.data.GoalsRepository
import com.example.healthjournal.data.JournalRepository
import com.example.healthjournal.data.PersonalCardRepository
import com.example.healthjournal.data.local.DeletedEntry
import com.example.healthjournal.data.local.JournalDatabase
import com.example.healthjournal.data.local.PersonalCard
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.google.gson.Gson
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first

/**
 * Produces a full, round-trippable database backup archive that extends the
 * legacy shareable export with every Room entity plus the schema version and a
 * [BackupManifest]. Media referenced by journal entries is written under
 * `media/<filename>`, keyed by the file's last path segment so restore can
 * re-import and remap URIs (mirroring SyncWorker's remap convention).
 */
class FullBackupUseCase(
    private val database: JournalDatabase,
    private val journalRepository: JournalRepository,
    private val bodyMeasurementRepository: BodyMeasurementRepository,
    private val goalsRepository: GoalsRepository,
    private val personalCardRepository: PersonalCardRepository,
    private val filesDir: File,
    private val exportsDir: File,
    private val gson: Gson = Gson()
) {

    suspend fun execute(): File = execute(passphrase = null)

    /**
     * Produces a full backup archive. When [passphrase] is non-blank, the plain
     * backup is wrapped by [BackupEncryptor] into an AES-256 encrypted outer
     * archive (single `backup.zip` entry), so restore must be given the same
     * passphrase. When null/blank, the archive is plain.
     */
    suspend fun execute(passphrase: String?): File {
        exportsDir.mkdirs()
        val schemaVersion = database.openHelper.readableDatabase.version
        val archive = File(exportsDir, "health_journal_backup_${System.currentTimeMillis()}.zip")

        val journalDao = database.journalDao()
        val bodyMeasurementDao = database.bodyMeasurementDao()
        val profiles = database.profileDao().getAll().ifEmpty {
            listOf(
                com.example.healthjournal.data.local.ProfileEntity(
                    id = SELF_PROFILE_ID,
                    name = "Me",
                    relationship = "SELF"
                )
            )
        }
        val profileIds = profiles.map { it.id }.distinct()

        val journalEntries = profileIds.flatMap { profileId ->
            journalRepository.getAllEntriesInDateRange(profileId, 0L, Long.MAX_VALUE)
                .map { if (it.profileId == profileId) it else it.copy(profileId = profileId).also { copy -> copy.tags = it.tags } }
        }
        val bodyMeasurements = profileIds.flatMap { profileId ->
            bodyMeasurementRepository.getAllEntriesList(profileId)
                .map { if (it.profileId == profileId) it else it.copy(profileId = profileId) }
        }
        val goals = profileIds.flatMap { profileId ->
            goalsRepository.getAll(profileId)
                .map { if (it.profileId == profileId) it else it.copy(profileId = profileId) }
        }
        val workouts = profileIds.flatMap { profileId ->
            database.workoutSessionDao().getAllSessions(profileId).first()
                .map { if (it.profileId == profileId) it else it.copy(profileId = profileId) }
        }
        val presets = profileIds.flatMap { profileId ->
            database.workoutPresetDao().getAllPresets(profileId).first()
                .map { if (it.profileId == profileId) it else it.copy(profileId = profileId) }
        }

        val personalCards = profileIds.mapNotNull { profileId ->
            personalCardRepository.getPersonalCardSnapshot(profileId)
                ?.let { if (it.profileId == profileId) it else it.copy(profileId = profileId) }
        }

        val deletedEntries = mergeTombstones(
            profileIds.flatMap { pid -> journalDao.getAllDeletedEntries(pid).map { if (it.profileId == pid) it else it.copy(profileId = pid) } },
            profileIds.flatMap { pid -> bodyMeasurementDao.getAllDeletedEntries(pid).map { if (it.profileId == pid) it else it.copy(profileId = pid) } }
        )

        val foodCatalog = runCatching {
            database.foodCatalogDao().getAllUserAdded()
        }.getOrDefault(emptyList())
        val mealLogs = profileIds.flatMap { profileId ->
            runCatching {
                database.mealLogDao().getAllForProfile(profileId)
                    .map { if (it.profileId == profileId) it else it.copy(profileId = profileId) }
            }.getOrDefault(emptyList())
        }
        val waterLogs = profileIds.flatMap { profileId ->
            runCatching {
                database.waterLogDao().getAllForProfile(profileId)
                    .map { if (it.profileId == profileId) it else it.copy(profileId = profileId) }
            }.getOrDefault(emptyList())
        }
        val foodPortionMemories = profileIds.flatMap { profileId ->
            runCatching {
                database.foodPortionMemoryDao().getAllForProfile(profileId)
                    .map { if (it.profileId == profileId) it else it.copy(profileId = profileId) }
            }.getOrDefault(emptyList())
        }

        val data = BackupData(
            journalEntries = journalEntries,
            bodyMeasurements = bodyMeasurements,
            goals = goals,
            personalCards = personalCards,
            deletedEntries = deletedEntries,
            entryTags = profileIds.flatMap { journalDao.getAllTags(it) },
            workoutSessions = workouts,
            presets = presets,
            profiles = profiles,
            foodCatalog = foodCatalog,
            mealLogs = mealLogs,
            waterLogs = waterLogs,
            foodPortionMemories = foodPortionMemories
        )

        val writer = BackupWriter(gson = gson, schemaVersion = schemaVersion)

        val plain = File(exportsDir, "health_journal_plain_${System.currentTimeMillis()}.zip")
        try {
            ZipOutputStream(FileOutputStream(plain)).use { zos ->
                writer.writeBackup(zos, data, collectMedia(journalEntries, mealLogs))
            }

            if (passphrase.isNullOrBlank()) {
                if (!plain.renameTo(archive)) {
                    archive.delete()
                    plain.copyTo(archive)
                    plain.delete()
                }
            } else {
                BackupEncryptor().encrypt(plain, archive, passphrase)
            }
            return archive
        } finally {
            if (plain.exists()) {
                plain.delete()
            }
        }
    }

    private fun mergeTombstones(
        journal: List<DeletedEntry>,
        measurements: List<DeletedEntry>
    ): List<DeletedEntry> {
        val byId = LinkedHashMap<String, DeletedEntry>()
        journal.forEach { byId["${it.profileId}:${it.entry_id}"] = it }
        measurements.forEach { byId.putIfAbsent("${it.profileId}:${it.entry_id}", it) }
        return byId.values.toList()
    }

    /**
     * Resolves every unique attachment/photo file referenced by [entries] and [mealLogs]
     * into `media/<filename>` pairs, deduplicated by filename.
     */
    private fun collectMedia(
        entries: List<com.example.healthjournal.data.local.JournalEntry>,
        mealLogs: List<com.example.healthjournal.data.local.MealLogEntry>
    ): List<Pair<String, File>> {
        val seen = LinkedHashSet<String>()
        val result = mutableListOf<Pair<String, File>>()

        for (entry in entries) {
            val profileId = entry.profileId.ifBlank { SELF_PROFILE_ID }
            entry.attachments?.forEach { attachment ->
                val file = resolveFile(attachment.uri)
                val fileName = attachment.name.ifBlank { attachment.uri.substringAfterLast("/") }
                val name = mediaEntryName(profileId, fileName)
                if (file != null && seen.add(name)) result.add(name to file)
            }
            entry.photo_urls?.forEach { photoUrl ->
                val file = resolveFile(photoUrl)
                val fileName = photoUrl.substringAfterLast("/")
                val name = mediaEntryName(profileId, fileName)
                if (file != null && seen.add(name)) result.add(name to file)
            }
        }

        for (meal in mealLogs) {
            val profileId = meal.profileId.ifBlank { SELF_PROFILE_ID }
            meal.photoUrls.forEach { photoUrl ->
                val file = resolveFile(photoUrl)
                val fileName = photoUrl.substringAfterLast("/")
                val name = mediaEntryName(profileId, fileName)
                if (file != null && seen.add(name)) result.add(name to file)
            }
        }

        return result
    }

    private fun mediaEntryName(profileId: String, fileName: String): String =
        if (profileId == SELF_PROFILE_ID) {
            MEDIA_PREFIX + fileName
        } else {
            "$MEDIA_PREFIX$profileId/$fileName"
        }

    private fun resolveFile(fileUri: String): File? {
        val path = if (fileUri.startsWith("file://")) {
            runCatching { java.net.URI(fileUri).path }.getOrNull() ?: fileUri.removePrefix("file://")
        } else {
            val uri = runCatching { Uri.parse(fileUri) }.getOrNull()
            if (uri?.scheme == "file") uri.path else fileUri
        }
        if (path.isNullOrBlank()) return null
        val file = File(path)
        return if (file.isFile) file else null
    }

    companion object {
        private const val MEDIA_PREFIX = "media/"
    }
}
