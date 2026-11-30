package com.example.healthjournal.export

import com.example.healthjournal.data.local.AttachmentData
import com.example.healthjournal.data.local.BodyMeasurementEntry
import com.example.healthjournal.data.local.DeletedEntry
import com.example.healthjournal.data.local.EntryTagCrossRef
import com.example.healthjournal.data.local.FoodCatalogItem
import com.example.healthjournal.data.local.FoodPortionMemory
import com.example.healthjournal.data.local.GoalEntity
import com.example.healthjournal.data.local.JournalEntry
import com.example.healthjournal.data.local.MealLogEntry
import com.example.healthjournal.data.local.PersonalCard
import com.example.healthjournal.data.local.ProfileEntity
import com.example.healthjournal.data.local.SELF_PROFILE_ID
import com.example.healthjournal.data.local.WaterLogEntry
import com.example.healthjournal.data.local.WorkoutPreset
import com.example.healthjournal.data.local.WorkoutSession
import com.example.healthjournal.data.local.sanitized
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.File
import kotlin.text.Charsets

/**
 * Loads a [BackupData] snapshot from the entity JSON files that [BackupWriter]
 * serialized, after they have been safely extracted to a staging directory.
 *
 * Pure JVM (no Android dependencies); tolerant of a missing or individually
 * malformed entity file, which defaults that collection to empty rather than
 * aborting the whole restore.
 */
class BackupDataReader(private val gson: Gson) {

    /** Reads every entity collection present in [stagingDir] into a [BackupData]. */
    @Suppress("UNNECESSARY_SAFE_CALL", "UNNECESSARY_ELVIS", "USELESS_ELVIS")
    fun read(stagingDir: File): BackupData {
        val profiles = readList(stagingDir, BackupWriter.EntityFile.PROFILES, ProfileEntity::class.java)
            .mapNotNull { p ->
                val id = (p.id as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val name = (p.name as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val rel = (p.relationship as String?)?.takeIf { it.isNotBlank() } ?: "OTHER"
                if (p.id == id && p.name == name && p.relationship == rel) p else p.copy(id = id, name = name, relationship = rel)
            }
        val journalEntries = readList(stagingDir, BackupWriter.EntityFile.JOURNAL, JournalEntry::class.java)
            .map { e ->
                val pid = (e.profileId as String?)?.takeIf { it.isNotBlank() } ?: SELF_PROFILE_ID
                e.copy(
                    entry_id = (e.entry_id as String?) ?: "",
                    description = (e.description as String?) ?: "",
                    photo_urls = (e.photo_urls as List<String>?)?.filterNotNull() ?: emptyList(),
                    attachments = (e.attachments as List<AttachmentData>?)?.mapNotNull { att ->
                        att?.copy(
                            syncStatus = att.syncStatus ?: "PENDING",
                            isLocalOnly = att.isLocalOnly ?: true
                        )
                    } ?: emptyList(),
                    isArchived = e.isArchived ?: false,
                    isSynced = e.isSynced ?: false,
                    syncStatus = e.syncStatus ?: "PENDING_SYNC",
                    profileId = pid
                ).also { it.tags = e.tags }
            }
        val bodyMeasurements = readList(stagingDir, BackupWriter.EntityFile.BODY_MEASUREMENTS, BodyMeasurementEntry::class.java)
            .map { m ->
                val pid = (m.profileId as String?)?.takeIf { it.isNotBlank() } ?: SELF_PROFILE_ID
                m.copy(
                    entry_id = (m.entry_id as String?) ?: "",
                    isSynced = m.isSynced ?: false,
                    syncStatus = (m.syncStatus as String?) ?: "PENDING_SYNC",
                    profileId = pid
                )
            }
        val goals = readList(stagingDir, BackupWriter.EntityFile.GOALS, GoalEntity::class.java)
            .map { g ->
                val pid = (g.profileId as String?)?.takeIf { it.isNotBlank() } ?: SELF_PROFILE_ID
                g.copy(
                    parameterId = (g.parameterId as String?) ?: "",
                    profileId = pid
                )
            }
        val personalCards = readList(stagingDir, BackupWriter.EntityFile.PERSONAL_CARD, PersonalCard::class.java)
            .map { c ->
                val pid = (c.profileId as String?)?.takeIf { it.isNotBlank() } ?: SELF_PROFILE_ID
                c.sanitized(pid)
            }
        val deletedEntries = readList(stagingDir, BackupWriter.EntityFile.DELETED_ENTRIES, DeletedEntry::class.java)
            .map { d ->
                val pid = (d.profileId as String?)?.takeIf { it.isNotBlank() } ?: SELF_PROFILE_ID
                d.copy(
                    entry_id = (d.entry_id as String?) ?: "",
                    profileId = pid
                )
            }
        val entryTags = readList(stagingDir, BackupWriter.EntityFile.ENTRY_TAGS, EntryTagCrossRef::class.java)
        val workoutSessions = readList(stagingDir, BackupWriter.EntityFile.WORKOUTS, WorkoutSession::class.java)
            .map { w ->
                val pid = (w.profileId as String?)?.takeIf { it.isNotBlank() } ?: SELF_PROFILE_ID
                w.copy(
                    session_id = (w.session_id as String?) ?: "",
                    type = (w.type as String?) ?: "RUN",
                    status = (w.status as String?) ?: "ACTIVE",
                    notes = (w.notes as String?) ?: "",
                    profileId = pid
                )
            }
        val presets = readList(stagingDir, BackupWriter.EntityFile.PRESETS, WorkoutPreset::class.java)
            .map { p ->
                val pid = (p.profileId as String?)?.takeIf { it.isNotBlank() } ?: SELF_PROFILE_ID
                p.copy(
                    id = (p.id as String?) ?: "",
                    name = (p.name as String?) ?: "",
                    scheduledDay = (p.scheduledDay as String?) ?: "ANY",
                    exercises = p.exercises ?: emptyList(),
                    profileId = pid
                )
            }
        val foodCatalog = readList(stagingDir, BackupWriter.EntityFile.FOOD_CATALOG, FoodCatalogItem::class.java)
            .mapNotNull { item ->
                val id = (item.id as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val name = (item.name as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                item.copy(id = id, name = name)
            }
        val mealLogs = readList(stagingDir, BackupWriter.EntityFile.MEAL_LOGS, MealLogEntry::class.java)
            .mapNotNull { m ->
                val id = (m.id as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val localDate = (m.localDate as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val pid = (m.profileId as String?)?.takeIf { it.isNotBlank() } ?: SELF_PROFILE_ID
                m.copy(
                    id = id,
                    profileId = pid,
                    localDate = localDate,
                    mealSlot = (m.mealSlot as String?)?.takeIf { it.isNotBlank() } ?: "SNACK",
                    foodNameSnapshot = (m.foodNameSnapshot as String?) ?: "",
                    photoUrls = (m.photoUrls as List<String>?)?.filterNotNull() ?: emptyList()
                )
            }
        val waterLogs = readList(stagingDir, BackupWriter.EntityFile.WATER_LOGS, WaterLogEntry::class.java)
            .mapNotNull { w ->
                val id = (w.id as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val localDate = (w.localDate as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val pid = (w.profileId as String?)?.takeIf { it.isNotBlank() } ?: SELF_PROFILE_ID
                w.copy(id = id, profileId = pid, localDate = localDate)
            }
        val foodPortionMemories = readList(stagingDir, BackupWriter.EntityFile.FOOD_PORTION_MEMORY, FoodPortionMemory::class.java)
            .mapNotNull { mem ->
                val fid = (mem.foodId as String?)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val pid = (mem.profileId as String?)?.takeIf { it.isNotBlank() } ?: SELF_PROFILE_ID
                mem.copy(profileId = pid, foodId = fid)
            }
        return BackupData(
            journalEntries = journalEntries,
            bodyMeasurements = bodyMeasurements,
            goals = goals,
            personalCards = personalCards,
            deletedEntries = deletedEntries,
            entryTags = entryTags,
            workoutSessions = workoutSessions,
            presets = presets,
            profiles = profiles,
            foodCatalog = foodCatalog,
            mealLogs = mealLogs,
            waterLogs = waterLogs,
            foodPortionMemories = foodPortionMemories
        )
    }

    private fun <T> readList(stagingDir: File, fileName: String, clazz: Class<T>): List<T> {
        val file = File(stagingDir, fileName)
        if (!file.isFile) return emptyList()
        val json = file.readText(Charsets.UTF_8)
        if (json.isBlank()) return emptyList()
        return try {
            val token = TypeToken.getParameterized(List::class.java, clazz).type
            gson.fromJson<List<T>>(json, token) ?: emptyList()
        } catch (e: Exception) {
            throw RestoreError.CorruptedFile("Malformed $fileName in backup.", e)
        }
    }
}
