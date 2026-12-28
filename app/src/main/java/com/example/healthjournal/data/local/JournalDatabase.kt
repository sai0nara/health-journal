package com.example.healthjournal.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.Locale

@Database(
    entities = [
        JournalEntry::class,
        DeletedEntry::class,
        EntryTagCrossRef::class,
        BodyMeasurementEntry::class,
        GoalEntity::class,
        PersonalCard::class,
        WorkoutSession::class,
        WorkoutPreset::class,
        ExerciseCatalogItem::class,
        ProfileEntity::class,
        ProfileDeletionEntity::class,
        FoodCatalogItem::class,
        MealLogEntry::class,
        WaterLogEntry::class,
        FoodPortionMemory::class,
        ProcessedWatchBatchEntity::class,
        WatchWorkoutHcLedgerEntity::class
    ],
    version = 24,
    exportSchema = true
)
@androidx.room.TypeConverters(JournalTypeConverters::class)
abstract class JournalDatabase : RoomDatabase() {
    abstract fun journalDao(): JournalDao

    abstract fun bodyMeasurementDao(): BodyMeasurementDao

    abstract fun goalDao(): GoalDao

    abstract fun personalCardDao(): PersonalCardDao

    abstract fun workoutSessionDao(): WorkoutSessionDao

    abstract fun workoutPresetDao(): WorkoutPresetDao

    abstract fun exerciseCatalogDao(): ExerciseCatalogDao

    abstract fun profileDao(): ProfileDao

    abstract fun profileDeletionDao(): ProfileDeletionDao

    abstract fun foodCatalogDao(): FoodCatalogDao

    abstract fun mealLogDao(): MealLogDao

    abstract fun waterLogDao(): WaterLogDao

    abstract fun foodPortionMemoryDao(): FoodPortionMemoryDao

    abstract fun processedWatchBatchDao(): ProcessedWatchBatchDao

    abstract fun watchWorkoutHcLedgerDao(): WatchWorkoutHcLedgerDao

    companion object {
        @Volatile
        private var INSTANCE: JournalDatabase? = null

        /** Current Room database schema version; single-sourced for restore validation. */
        const val CURRENT_SCHEMA_VERSION: Int = 24

        // v1 -> v2: add isSynced
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `journal_entries` ADD COLUMN `isSynced` INTEGER NOT NULL DEFAULT 0")
            }
        }

        // v2 -> v3: photo_url -> photo_urls + attachments, add lastModified
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `journal_entries_new` (" +
                        "`entry_id` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, " +
                        "`lastModified` INTEGER NOT NULL, `description` TEXT NOT NULL, " +
                        "`photo_urls` TEXT NOT NULL, `attachments` TEXT NOT NULL, " +
                        "`steps` INTEGER, `heart_rate_avg` INTEGER, `sleep_hours` REAL, " +
                        "`ai_advice` TEXT, `isSynced` INTEGER NOT NULL DEFAULT 0, " +
                        "PRIMARY KEY(`entry_id`))"
                )
                db.execSQL(
                    "INSERT INTO `journal_entries_new` (`entry_id`, `timestamp`, `lastModified`, `description`, `photo_urls`, `attachments`, `steps`, `heart_rate_avg`, `sleep_hours`, `ai_advice`, `isSynced`) " +
                        "SELECT `entry_id`, `timestamp`, `timestamp`, `description`, '[]', '[]', `steps`, `heart_rate_avg`, `sleep_hours`, `ai_advice`, `isSynced` FROM `journal_entries`"
                )
                db.execSQL("DROP TABLE `journal_entries`")
                db.execSQL("ALTER TABLE `journal_entries_new` RENAME TO `journal_entries`")
            }
        }

        // v3 -> v4: steps -> bp_systolic + bp_diastolic
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `journal_entries_new` (" +
                        "`entry_id` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, " +
                        "`lastModified` INTEGER NOT NULL, `description` TEXT NOT NULL, " +
                        "`photo_urls` TEXT NOT NULL, `attachments` TEXT NOT NULL, " +
                        "`bp_systolic` REAL, `bp_diastolic` REAL, `heart_rate_avg` INTEGER, " +
                        "`sleep_hours` REAL, `ai_advice` TEXT, `isSynced` INTEGER NOT NULL DEFAULT 0, " +
                        "PRIMARY KEY(`entry_id`))"
                )
                db.execSQL(
                    "INSERT INTO `journal_entries_new` (`entry_id`, `timestamp`, `lastModified`, `description`, `photo_urls`, `attachments`, `bp_systolic`, `bp_diastolic`, `heart_rate_avg`, `sleep_hours`, `ai_advice`, `isSynced`) " +
                        "SELECT `entry_id`, `timestamp`, `lastModified`, `description`, `photo_urls`, `attachments`, NULL, NULL, `heart_rate_avg`, `sleep_hours`, `ai_advice`, `isSynced` FROM `journal_entries`"
                )
                db.execSQL("DROP TABLE `journal_entries`")
                db.execSQL("ALTER TABLE `journal_entries_new` RENAME TO `journal_entries`")
            }
        }

        // v4 -> v6: add isArchived + deleted_entries table
        val MIGRATION_4_6 = object : Migration(4, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `journal_entries` ADD COLUMN `isArchived` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `deleted_entries` (`entry_id` TEXT NOT NULL, `deletedAt` INTEGER NOT NULL, PRIMARY KEY(`entry_id`))"
                )
            }
        }

        // v6 -> v8: make list/archive/sync columns nullable, add syncStatus
        val MIGRATION_6_8 = object : Migration(6, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `journal_entries_new` (" +
                        "`entry_id` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, " +
                        "`lastModified` INTEGER NOT NULL, `description` TEXT NOT NULL, " +
                        "`photo_urls` TEXT, `attachments` TEXT, `bp_systolic` REAL, " +
                        "`bp_diastolic` REAL, `heart_rate_avg` INTEGER, `sleep_hours` REAL, " +
                        "`ai_advice` TEXT, `isArchived` INTEGER, `isSynced` INTEGER, " +
                        "`syncStatus` TEXT, PRIMARY KEY(`entry_id`))"
                )
                db.execSQL(
                    "INSERT INTO `journal_entries_new` (`entry_id`, `timestamp`, `lastModified`, `description`, `photo_urls`, `attachments`, `bp_systolic`, `bp_diastolic`, `heart_rate_avg`, `sleep_hours`, `ai_advice`, `isArchived`, `isSynced`, `syncStatus`) " +
                        "SELECT `entry_id`, `timestamp`, `lastModified`, `description`, `photo_urls`, `attachments`, `bp_systolic`, `bp_diastolic`, `heart_rate_avg`, `sleep_hours`, `ai_advice`, `isArchived`, `isSynced`, 'PENDING_SYNC' FROM `journal_entries`"
                )
                db.execSQL("DROP TABLE `journal_entries`")
                db.execSQL("ALTER TABLE `journal_entries_new` RENAME TO `journal_entries`")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `EntryTagCrossRef` (`entryId` TEXT NOT NULL, `tag` TEXT NOT NULL, PRIMARY KEY(`entryId`, `tag`))"
                )
            }
        }

        // v9 -> v10: add body_measurements table for body-composition tracking
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `body_measurements` (" +
                        "`entry_id` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, " +
                        "`lastModified` INTEGER NOT NULL, `weight_kg` REAL, " +
                        "`chest_cm` REAL, `waist_cm` REAL, `glute_cm` REAL, " +
                        "`thigh_cm` REAL, `calf_cm` REAL, `bicep_cm` REAL, " +
                        "`isSynced` INTEGER, `syncStatus` TEXT, PRIMARY KEY(`entry_id`))"
                )
            }
        }

        // v10 -> v11: add goals table for Body Analytics per-parameter targets
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `goals` (" +
                        "`parameterId` TEXT NOT NULL, `target` REAL NOT NULL, " +
                        "`lastModified` INTEGER NOT NULL, PRIMARY KEY(`parameterId`))"
                )
            }
        }

        // v11 -> v12: add personal_card table for medical profile
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `personal_card` (" +
                        "`id` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, " +
                        "`lastModified` INTEGER NOT NULL, `isSynced` INTEGER, " +
                        "`syncStatus` TEXT, `demographics` TEXT NOT NULL, " +
                        "`medicalProfile` TEXT NOT NULL, `medicalHistory` TEXT NOT NULL, " +
                        "`emergencyContacts` TEXT NOT NULL, PRIMARY KEY(`id`))"
                )
            }
        }

        // v12 -> v13: add workout_sessions table for workout tracking
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `workout_sessions` (" +
                        "`session_id` TEXT NOT NULL, `type` TEXT NOT NULL, " +
                        "`status` TEXT NOT NULL, `startTimestamp` INTEGER NOT NULL, " +
                        "`endTimestamp` INTEGER, `elapsedSeconds` INTEGER NOT NULL, " +
                        "`targetDistanceM` REAL, `targetDurationMin` REAL, " +
                        "`calories` REAL, `notes` TEXT NOT NULL, " +
                        "`lastModified` INTEGER NOT NULL, PRIMARY KEY(`session_id`))"
                )
            }
        }

        // v13 -> v14: drop the orphaned isSynced/syncStatus columns that an
        // early workout build shipped on workout_sessions and that were later
        // declared dead; the schema changed at v13 without a version bump, so
        // this migration realigns on-disk DBs with the recompiled identity.
        // Recreate-and-copy, matching the pattern used by the older migrations,
        // because ALTER TABLE ... DROP COLUMN needs SQLite >= 3.35 and would
        // crash app startup on API 26-31 devices on the shipped-early build.
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val columns = db.query("PRAGMA table_info(`workout_sessions`)").use { cursor ->
                    buildSet {
                        while (cursor.moveToNext()) {
                            add(cursor.getString(cursor.getColumnIndexOrThrow("name")))
                        }
                    }
                }
                val hasOrphans = "isSynced" in columns || "syncStatus" in columns
                if (hasOrphans) {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `workout_sessions_new` (" +
                            "`session_id` TEXT NOT NULL, `type` TEXT NOT NULL, " +
                            "`status` TEXT NOT NULL, `startTimestamp` INTEGER NOT NULL, " +
                            "`endTimestamp` INTEGER, `elapsedSeconds` INTEGER NOT NULL, " +
                            "`targetDistanceM` REAL, `targetDurationMin` REAL, " +
                            "`calories` REAL, `notes` TEXT NOT NULL, " +
                            "`lastModified` INTEGER NOT NULL, PRIMARY KEY(`session_id`))"
                    )
                    db.execSQL(
                        "INSERT OR IGNORE INTO `workout_sessions_new` (`session_id`, `type`, `status`, `startTimestamp`, `endTimestamp`, `elapsedSeconds`, `targetDistanceM`, `targetDurationMin`, `calories`, `notes`, `lastModified`) " +
                            "SELECT `session_id`, `type`, `status`, `startTimestamp`, `endTimestamp`, `elapsedSeconds`, `targetDistanceM`, `targetDurationMin`, `calories`, `notes`, `lastModified` FROM `workout_sessions`"
                    )
                    db.execSQL("DROP TABLE `workout_sessions`")
                    db.execSQL("ALTER TABLE `workout_sessions_new` RENAME TO `workout_sessions`")
                }
            }
        }

        // v14 -> v15: add setMatrix column holding the strength set/reps matrix
        // (exercises with sets) as Gson JSON, keeping sets atomic with the session
        // row for crash recovery.
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `workout_sessions` ADD COLUMN `setMatrix` TEXT")
            }
        }

        // v15 -> v16: add intervalState column holding the manual HIIT interval
        // phase/round tracker as Gson JSON, persisted for crash recovery just
        // like the strength set matrix.
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `workout_sessions` ADD COLUMN `intervalState` TEXT")
            }
        }

        // v16 -> v17: add the workout-preset library and searchable exercise
        // catalog. RPE on logged sets rides inside the existing setMatrix Gson
        // JSON column, so no column change is needed there. Both tables are
        // brand new; nothing pre-existing is recreated.
        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `workout_presets` (" +
                        "`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                        "`scheduledDay` TEXT NOT NULL, `exercises` TEXT NOT NULL, " +
                        "`lastModified` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_workout_presets_name` ON `workout_presets` (`name`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `exercise_catalog` (" +
                        "`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                        "`muscleCategory` TEXT NOT NULL, `alternativeIds` TEXT NOT NULL, " +
                        "`isUserAdded` INTEGER NOT NULL, `lastModified` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_exercise_catalog_name` ON `exercise_catalog` (`name`)"
                )
            }
        }

        // v17 -> v18: allow a routine session to remember which preset it came
        // from, so its history/journal card can name the routine instead of
        // listing a bare tonnage figure.
        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `workout_sessions` ADD COLUMN `routineName` TEXT"
                )
            }
        }

        // v18 -> v19: fold case variants of a tag onto one canonical lowercase
        // value per entry. The canonical form is computed in Kotlin with
        // Locale.ROOT because SQLite's LOWER is ASCII-only; the logic is
        // deliberately frozen here so later helper changes cannot alter what
        // this migration does to already-upgraded databases.
        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val rows = mutableListOf<Pair<String, String>>()
                db.query("SELECT `entryId`, `tag` FROM `EntryTagCrossRef`").use { cursor ->
                    while (cursor.moveToNext()) {
                        rows += cursor.getString(0) to cursor.getString(1)
                    }
                }

                db.beginTransaction()
                try {
                    rows.forEach { (entryId, tag) ->
                        val canonical = tag.trim().lowercase(Locale.ROOT)
                        if (canonical.isEmpty()) {
                            db.execSQL(
                                "DELETE FROM `EntryTagCrossRef` WHERE `entryId` = ? AND `tag` = ?",
                                arrayOf(entryId, tag)
                            )
                        } else {
                            db.execSQL(
                                "INSERT OR IGNORE INTO `EntryTagCrossRef` (`entryId`, `tag`) VALUES (?, ?)",
                                arrayOf(entryId, canonical)
                            )
                            if (canonical != tag) {
                                db.execSQL(
                                    "DELETE FROM `EntryTagCrossRef` WHERE `entryId` = ? AND `tag` = ?",
                                    arrayOf(entryId, tag)
                                )
                            }
                        }
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }
        }

        // v19 -> v20: optional timed warm-up per routine preset, plus the
        // warm-up metadata copied onto the executed session for history.
        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `workout_presets` ADD COLUMN `warmupName` TEXT"
                )
                db.execSQL(
                    "ALTER TABLE `workout_presets` ADD COLUMN `warmupDurationSeconds` INTEGER"
                )
                db.execSQL(
                    "ALTER TABLE `workout_sessions` ADD COLUMN `warmupName` TEXT"
                )
                db.execSQL(
                    "ALTER TABLE `workout_sessions` ADD COLUMN `warmupDurationSeconds` INTEGER"
                )
                db.execSQL(
                    "ALTER TABLE `workout_sessions` ADD COLUMN `warmupElapsedSeconds` INTEGER"
                )
                db.execSQL(
                    "ALTER TABLE `workout_sessions` ADD COLUMN `warmupOutcome` TEXT"
                )
            }
        }

        // v20 -> v21: manual vitals captured from the History card or the
        // entry editor. BP, heart rate, and sleep reuse the existing columns.
        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `journal_entries` ADD COLUMN `blood_glucose_mmol` REAL"
                )
                db.execSQL(
                    "ALTER TABLE `journal_entries` ADD COLUMN `body_temperature_c` REAL"
                )
                db.execSQL(
                    "ALTER TABLE `journal_entries` ADD COLUMN `spo2_percent` INTEGER"
                )
            }
        }

        // v21 -> v22: multi-profile ownership. Existing rows belong to the
        // migrated Self profile; the profile ids are stable strings because
        // sync payloads address rows by (profileId, key).
        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val now = System.currentTimeMillis()
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `profiles` (" +
                        "`id` TEXT NOT NULL, `name` TEXT NOT NULL, `relationship` TEXT NOT NULL, " +
                        "`accentColor` INTEGER, `isArchived` INTEGER NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, `lastModified` INTEGER NOT NULL, " +
                        "`isSynced` INTEGER, `syncStatus` TEXT, PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `profile_deletions` (" +
                        "`profileId` TEXT NOT NULL, `deletedAt` INTEGER NOT NULL, PRIMARY KEY(`profileId`))"
                )
                db.execSQL(
                    "INSERT OR IGNORE INTO `profiles` " +
                        "(`id`, `name`, `relationship`, `accentColor`, `isArchived`, `createdAt`, `lastModified`, `isSynced`, `syncStatus`) " +
                        "VALUES ('self', 'Me', 'SELF', NULL, 0, $now, $now, 0, 'PENDING_SYNC')"
                )

                db.execSQL(
                    "ALTER TABLE `journal_entries` ADD COLUMN `profileId` TEXT NOT NULL DEFAULT 'self'"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_journal_entries_profileId_timestamp` " +
                        "ON `journal_entries` (`profileId`, `timestamp`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_journal_entries_profileId_isArchived` " +
                        "ON `journal_entries` (`profileId`, `isArchived`)"
                )

                db.execSQL(
                    "ALTER TABLE `body_measurements` ADD COLUMN `profileId` TEXT NOT NULL DEFAULT 'self'"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_body_measurements_profileId_timestamp` " +
                        "ON `body_measurements` (`profileId`, `timestamp`)"
                )

                db.execSQL(
                    "ALTER TABLE `workout_sessions` ADD COLUMN `profileId` TEXT NOT NULL DEFAULT 'self'"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_workout_sessions_profileId_startTimestamp` " +
                        "ON `workout_sessions` (`profileId`, `startTimestamp`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_workout_sessions_profileId_status` " +
                        "ON `workout_sessions` (`profileId`, `status`)"
                )

                db.execSQL(
                    "ALTER TABLE `workout_presets` ADD COLUMN `profileId` TEXT NOT NULL DEFAULT 'self'"
                )
                db.execSQL("DROP INDEX IF EXISTS `index_workout_presets_name`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_workout_presets_profileId_name` " +
                        "ON `workout_presets` (`profileId`, `name`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_workout_presets_profileId_lastModified` " +
                        "ON `workout_presets` (`profileId`, `lastModified`)"
                )

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `goals_new` (" +
                        "`parameterId` TEXT NOT NULL, `target` REAL NOT NULL, " +
                        "`lastModified` INTEGER NOT NULL, `profileId` TEXT NOT NULL, " +
                        "PRIMARY KEY(`profileId`, `parameterId`))"
                )
                db.execSQL(
                    "INSERT INTO `goals_new` (`parameterId`, `target`, `lastModified`, `profileId`) " +
                        "SELECT `parameterId`, `target`, `lastModified`, 'self' FROM `goals`"
                )
                db.execSQL("DROP TABLE `goals`")
                db.execSQL("ALTER TABLE `goals_new` RENAME TO `goals`")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `personal_card_new` (" +
                        "`id` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, " +
                        "`lastModified` INTEGER NOT NULL, `isSynced` INTEGER, " +
                        "`syncStatus` TEXT, `demographics` TEXT NOT NULL, " +
                        "`medicalProfile` TEXT NOT NULL, `medicalHistory` TEXT NOT NULL, " +
                        "`emergencyContacts` TEXT NOT NULL, `profileId` TEXT NOT NULL, " +
                        "PRIMARY KEY(`profileId`, `id`))"
                )
                db.execSQL(
                    "INSERT INTO `personal_card_new` " +
                        "(`id`, `timestamp`, `lastModified`, `isSynced`, `syncStatus`, `demographics`, `medicalProfile`, `medicalHistory`, `emergencyContacts`, `profileId`) " +
                        "SELECT `id`, `timestamp`, `lastModified`, `isSynced`, `syncStatus`, `demographics`, `medicalProfile`, `medicalHistory`, `emergencyContacts`, 'self' FROM `personal_card`"
                )
                db.execSQL("DROP TABLE `personal_card`")
                db.execSQL("ALTER TABLE `personal_card_new` RENAME TO `personal_card`")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `deleted_entries_new` (" +
                        "`entry_id` TEXT NOT NULL, `deletedAt` INTEGER NOT NULL, " +
                        "`profileId` TEXT NOT NULL, PRIMARY KEY(`profileId`, `entry_id`))"
                )
                db.execSQL(
                    "INSERT INTO `deleted_entries_new` (`entry_id`, `deletedAt`, `profileId`) " +
                        "SELECT `entry_id`, `deletedAt`, 'self' FROM `deleted_entries`"
                )
                db.execSQL("DROP TABLE `deleted_entries`")
                db.execSQL("ALTER TABLE `deleted_entries_new` RENAME TO `deleted_entries`")
            }
        }

        // v22 -> v23: Eat Diary tables (food_catalog, meal_logs, water_logs, food_portion_memory).
        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `food_catalog` (" +
                        "`id` TEXT NOT NULL, `name` TEXT NOT NULL, `nameRu` TEXT, `brand` TEXT, " +
                        "`barcode` TEXT, `kcalPer100g` REAL NOT NULL, `proteinPer100g` REAL NOT NULL, " +
                        "`carbsPer100g` REAL NOT NULL, `fatPer100g` REAL NOT NULL, " +
                        "`fiberPer100g` REAL, `sugarPer100g` REAL, " +
                        "`defaultServingLabel` TEXT, `defaultServingLabelRu` TEXT, " +
                        "`defaultServingWeightG` REAL, `isUserAdded` INTEGER NOT NULL, " +
                        "`isArchived` INTEGER NOT NULL, `deletedAt` INTEGER, `cachedAt` INTEGER, " +
                        "`lastModified` INTEGER NOT NULL, `isSynced` INTEGER, `syncStatus` TEXT, " +
                        "PRIMARY KEY(`id`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_food_catalog_name` ON `food_catalog` (`name`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_food_catalog_barcode` ON `food_catalog` (`barcode`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_food_catalog_isArchived` ON `food_catalog` (`isArchived`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `meal_logs` (" +
                        "`id` TEXT NOT NULL, `profileId` TEXT NOT NULL, `localDate` TEXT NOT NULL, " +
                        "`timestamp` INTEGER NOT NULL, `mealSlot` TEXT NOT NULL, `foodId` TEXT, " +
                        "`foodNameSnapshot` TEXT NOT NULL, `brandSnapshot` TEXT, `portionGrams` REAL NOT NULL, " +
                        "`servingLabelSnapshot` TEXT, `servingQuantitySnapshot` REAL, " +
                        "`kcal` REAL NOT NULL, `proteinG` REAL NOT NULL, `carbsG` REAL NOT NULL, " +
                        "`fatG` REAL NOT NULL, `fiberG` REAL, `sugarG` REAL, " +
                        "`photoUrls` TEXT NOT NULL, `deletedAt` INTEGER, `lastModified` INTEGER NOT NULL, " +
                        "`isSynced` INTEGER, `syncStatus` TEXT, PRIMARY KEY(`id`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_meal_logs_profileId_localDate` ON `meal_logs` (`profileId`, `localDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_meal_logs_profileId_timestamp` ON `meal_logs` (`profileId`, `timestamp`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_meal_logs_profileId_deletedAt` ON `meal_logs` (`profileId`, `deletedAt`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `water_logs` (" +
                        "`id` TEXT NOT NULL, `profileId` TEXT NOT NULL, `localDate` TEXT NOT NULL, " +
                        "`timestamp` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `amountMl` INTEGER NOT NULL, " +
                        "`deletedAt` INTEGER, `lastModified` INTEGER NOT NULL, `isSynced` INTEGER, " +
                        "`syncStatus` TEXT, PRIMARY KEY(`id`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_water_logs_profileId_localDate` ON `water_logs` (`profileId`, `localDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_water_logs_profileId_deletedAt` ON `water_logs` (`profileId`, `deletedAt`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `food_portion_memory` (" +
                        "`profileId` TEXT NOT NULL, `foodId` TEXT NOT NULL, `lastQuantity` REAL NOT NULL, " +
                        "`lastUnit` TEXT NOT NULL, `lastPortionGrams` REAL NOT NULL, `useCount` INTEGER NOT NULL, " +
                        "`lastUsedAt` INTEGER NOT NULL, PRIMARY KEY(`profileId`, `foodId`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_food_portion_memory_profileId_lastUsedAt` ON `food_portion_memory` (`profileId`, `lastUsedAt`)")
            }
        }

        // v23 -> v24: Wearable Data Layer idempotency ledger and watch-workout Health Connect dedup ledger.
        val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `processed_watch_batches` (" +
                        "`batchId` TEXT NOT NULL, `watchBindingEpoch` INTEGER NOT NULL, " +
                        "`processedAt` INTEGER NOT NULL, PRIMARY KEY(`batchId`))"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_processed_watch_batches_processedAt` " +
                        "ON `processed_watch_batches` (`processedAt`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `watch_workout_hc_ledger` (" +
                        "`sessionId` TEXT NOT NULL, `profileId` TEXT NOT NULL, " +
                        "`clientRecordId` TEXT NOT NULL, `writtenAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`sessionId`))"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_watch_workout_hc_ledger_profileId` " +
                        "ON `watch_workout_hc_ledger` (`profileId`)"
                )
            }
        }

        fun getDatabase(context: Context): JournalDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    JournalDatabase::class.java,
                    "journal_database"
                ).addMigrations(
                    MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4,
                    MIGRATION_4_6, MIGRATION_6_8, MIGRATION_8_9, MIGRATION_9_10,
                    MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13,
                    MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16,
                    MIGRATION_16_17,
                    MIGRATION_17_18,
                    MIGRATION_18_19,
                    MIGRATION_19_20,
                    MIGRATION_20_21,
                    MIGRATION_21_22,
                    MIGRATION_22_23,
                    MIGRATION_23_24
                ).build()
                INSTANCE = instance
                instance
            }
        }
    }
}
