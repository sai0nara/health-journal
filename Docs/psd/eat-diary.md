# Eat Diary — Product Specification

> Profile-scoped nutrition and hydration tracking in Compose/Room (`EatDiaryScreen` + `EatDiaryViewModel`), CameraX + bundled ML Kit barcode scanning, Open Food Facts API v2 caching, Today dashboard summary, consolidated `#Nutrition` journal entries, Google Drive sync, ZIP backup/restore, and PDF export.

Last updated: 2026-11-30

## Overview

Eat Diary implements the requirements defined in `Docs/prd/eat-diary.md` on top of the existing MVVM repository stack without adding a DI framework. Key technical design decisions:

- **Canonical metric storage with unit-aware UI formatting**: Food definitions (`per 100 g` / `per 100 ml`), logged meal macros (`MealLogEntry`), portion recall (`FoodPortionMemory`), water logs (`WaterLogEntry`), and daily targets (`GoalsRepository`) are stored canonically in grams/milliliters/kcal. `ValidateEatDiary` and `UnitConverter` convert `oz` and `fl oz` at display and input boundaries using exact US conversion constants.
- **Snapshot immutability & soft-archive tombstones**: Logging a catalog meal copies `foodNameSnapshot` and scaled macros onto `MealLogEntry`, preventing later edits or archival of user custom foods from altering historical totals. Built-in bilingual staples (`BuiltInFoodCatalog`) reject edit/delete/archive operations. Meal, water, and custom-food deletions write sync tombstones (`deletedAt`) with a `5 s` Undo window and defer sandboxed photo cleanup until Undo expires.
- **Local-first hybrid barcode & online catalog**: Bundled ML Kit (`MlKitBarcodeAnalyzer`) decodes `EAN_13`, `EAN_8`, `UPC_A`, and `UPC_E` inside `BarcodeScannerSheet` using CameraX `PreviewView`. Barcodes resolve locally in Room `food_catalog` first and only call `OpenFoodFactsClient` (`fields`-filtered GET with `5 s` timeouts and `350 ms` online search debounce) on cache misses or stale entries; `404` or offline scans pivot directly into `CustomFoodSheet` pre-filled with the scanned barcode.
- **Consolidated `#Nutrition` history projection**: `EatDiaryRepository` maintains one consolidated `#Nutrition` `JournalEntry` per `(profileId, localDate)` using deterministic IDs (`nutrition_day_<profileId>_<date>`), updating or tombstoning the entry as meals are logged, edited, deleted, or restored so `HistoryScreen` and `Recent Activity` remain concise.

## Architecture

- **Domain (`domain/`)**: `ValidateEatDiary` validates decimal/integer bounds, sugar `<=` carbs, macro sums, timestamps, and wall-clock meal slot defaults (`BREAKFAST`, `LUNCH`, `DINNER`, `SNACK`). `EntryKindTag` / `JournalTag.NUTRITION` auto-tag daily nutrition journal projections.
- **Database (`data/local/`)**: Versioned Room migration (`MIGRATION_22_23`) in `JournalDatabase` (`exportSchema = true`) creates `food_catalog`, `meal_logs`, `water_logs`, and `food_portion_memory`, while `FoodCatalogSeeder` seeds built-in EN/RU staples (`BuiltInFoodCatalog`).
- **Repositories & Remote (`data/`, `data/remote/`)**: `EatDiaryRepository` owns profile-scoped reactive streams, `OpenFoodFactsClient` caching/background refresh, portion memory updates, and consolidated `#Nutrition` `JournalRepository` synchronization. `GoalsRepository` stores per-profile daily calorie, protein, carbs, fat, and water targets.
- **ViewModels (`viewmodel/`)**: `EatDiaryViewModel` drives daily budget state, Undo timers, deferred photo deletion (`MealPhotoCleaner`), debounced online search, and barcode lookup state; `TodayDashboardViewModel` aggregates today's `TodayNutritionCardState`, quick water logging, time-of-day slot preselection, and `TodayActivityCategory.NUTRITION` rows.
- **UI (`ui/`)**: `EatDiaryScreen`, `AddFoodBottomSheet`, `BarcodeScannerSheet`, `CustomFoodSheet`, `NutritionGoalsSheet`, plus `NutritionSummaryCard` on `MainScreen`, `"Log Meal"` in `QuickLogBottomSheet`, `"Eat Diary"` in `MoreScreen`, and `"eat_diary?date=...&slot=..."` routing in `MainActivity`.
- **Sync & Export (`sync/`, `export/`)**: `EatDiarySyncPayload` (`CustomFoodSyncPayload`, `MealLogSyncPayload`, `WaterLogSyncPayload`), `SyncMerge` LWW/tombstone merge helpers, `SyncWorker` (with meal photo Drive sync), `FullBackupUseCase` / `BackupWriter` / `BackupDataReader` / `RestoreRepository`, and `PdfExportUseCase`'s **Nutrition & Hydration Summary** section.

## Data flow

1. Tapping `NutritionSummaryCard` (`MainScreen`), `+ Log -> Log Meal` (`QuickLogBottomSheet`), `More -> Eat Diary` (`MoreScreen`), or a `#Nutrition` entry (`HistoryScreen` / `Recent Activity`) navigates via `MainActivity` to `EatDiaryScreen`.
2. `EatDiaryViewModel` collects active-profile daily meals, water logs, portion memories, and `GoalsRepository.dailyNutritionGoals`, publishing `EatDiaryUiState` to `EatDiaryScreen`.
3. Adding a food opens `AddFoodBottomSheet` (`Recent`, `My Foods`, `Online` tabs, `Quick Add`, and `BarcodeScannerContent`), validating inputs through `ValidateEatDiary`, copying compressed JPEG photos via `MediaCompressionService`, persisting to Room, and syncing the consolidated `#Nutrition` `JournalEntry`.
4. Deleting a meal, custom food, or water entry writes `deletedAt` in Room, schedules a `5 s` Undo banner in `EatDiaryViewModel`, and only purges local sandboxed meal photo files after the timer expires; restoring clears the tombstone and re-syncs `#Nutrition`.
5. `SyncWorker` merges `custom_foods.json`, per-profile `meal_logs*.json`, `water_logs*.json`, nutrition goals, and meal photos via `SyncMerge`; `FullBackupUseCase` and `RestoreRepository` round-trip all Eat Diary tables and remapped meal photos inside encrypted/plain ZIP backups; `PdfExportUseCase` renders active meals and hydration totals into date-grouped clinical PDF reports.

## Components

| Component | File | Responsibility |
|---|---|---|
| Domain validator | `app/src/main/java/com/example/healthjournal/domain/ValidateEatDiary.kt` | Pure JVM validation bounds, unit scaling, slot defaults |
| Unit converter | `app/src/main/java/com/example/healthjournal/data/local/UnitConverter.kt` | Lossless `g` ↔ `oz` and `ml` ↔ `fl oz` conversions |
| Tags & hashtags | `app/src/main/java/com/example/healthjournal/domain/HashtagParser.kt` | `EntryKindTag.forNutrition()` canonical tag identifier |
| Eat Diary schema & migration | `app/src/main/java/com/example/healthjournal/data/local/JournalDatabase.kt` | Room tables and forward migration (`exportSchema = true`) |
| Catalog & entities | `app/src/main/java/com/example/healthjournal/data/local/BuiltInFoodCatalog.kt` | Bilingual EN/RU built-in staple food catalog & seeder |
| Open Food Facts client | `app/src/main/java/com/example/healthjournal/data/remote/OpenFoodFactsClient.kt` | API v2 product/search HTTP client and macro normalizer |
| Eat Diary repository | `app/src/main/java/com/example/healthjournal/data/EatDiaryRepository.kt` | Catalog, meal, water, cache, portion memory & `#Nutrition` sync |
| Goals repository | `app/src/main/java/com/example/healthjournal/data/GoalsRepository.kt` | Per-profile daily calorie, macro, and water target storage |
| Eat Diary ViewModel | `app/src/main/java/com/example/healthjournal/viewmodel/EatDiaryViewModel.kt` | Screen state, Undo timers, barcode/search orchestration |
| Today ViewModel | `app/src/main/java/com/example/healthjournal/viewmodel/TodayDashboardViewModel.kt` | Today Nutrition card state, quick water, slot & `#Nutrition` routing |
| Barcode analyzer | `app/src/main/java/com/example/healthjournal/media/MlKitBarcodeAnalyzer.kt` | Bundled ML Kit EAN/UPC `ImageAnalysis.Analyzer` |
| Eat Diary UI | `app/src/main/java/com/example/healthjournal/ui/screens/EatDiaryScreen.kt` | Calorie ring, macro bars, water card, and 4 meal slots |
| Add Food sheet | `app/src/main/java/com/example/healthjournal/ui/components/AddFoodBottomSheet.kt` | Search, `Recent`/`My Foods`/`Online` tabs, Portion Adjuster, Quick Add |
| Barcode scanner UI | `app/src/main/java/com/example/healthjournal/ui/components/BarcodeScannerSheet.kt` | Lazy `CAMERA` permission rationale, CameraX preview, haptics |
| Custom food & goals sheets | `app/src/main/java/com/example/healthjournal/ui/components/CustomFoodSheet.kt` | Custom food form with scanned barcode pre-fill |
| Goals bottom sheet | `app/src/main/java/com/example/healthjournal/ui/components/NutritionGoalsSheet.kt` | Metric/imperial daily calorie, macro, and water goals editor |
| Today / Quick-Log / More | `app/src/main/java/com/example/healthjournal/ui/screens/MainScreen.kt` | Today Nutrition & Water card and Quick-Log/More entry points |
| Drive sync & merge | `app/src/main/java/com/example/healthjournal/sync/SyncWorker.kt` | LWW + tombstone Drive sync for meals, water, custom foods & photos |
| Full backup & PDF export | `app/src/main/java/com/example/healthjournal/export/FullBackupUseCase.kt` | ZIP full backup of Eat Diary tables/media alongside restore & PDF |

## Edge cases & failure handling

| Case | Expected behaviour |
|---|---|
| Future log date or timestamp | Blocked by `ValidateEatDiary.validateTimestamp`; future dates disabled in date switcher |
| Unknown barcode (`404`) or offline lookup | Non-blocking banner offers 1-tap `"Create Custom Food"` with scanned barcode pre-filled |
| Camera permission denied | Inline rationale banner explains camera usage while keeping manual & online search usable |
| Rapid double-tap on Save / Delete | Atomic guards in `EatDiaryViewModel` prevent duplicate DB rows or Undo timers |
| Legacy ZIP backup without Eat Diary JSONs | `BackupDataReader` defaults missing files to empty lists; `RestoreRepository` re-seeds staples |
| `> 30`-day stale cached barcode | Resolves immediately from Room while refreshing from Open Food Facts in background |

## Dependencies

- Room + exported schema JSONs, Kotlin Coroutines / `StateFlow`, CameraX, bundled `com.google.mlkit:barcode-scanning`, OkHttp + Gson, Jetpack Compose Material 3, iText PDF, and Zip4j.

## Cross-references

- `Docs/prd/eat-diary.md` — product requirements implemented by this specification.
- `Docs/tests/eat-diary.md` — automated and manual test coverage.
- [[data-layer]] — Room schema and repositories.
- [[viewmodel-layer]] — MVVM state holders.
- [[ui-layer]] — Compose screens and Material 3 theme tokens.
- [[sync-engine]] — Google Drive LWW merge and tombstones.
- [[export-restore]] — Full ZIP backup/restore and PDF export.

## Sources

- `Docs/prd/eat-diary.md` — requirements this specification implements.
- `Docs/tests/eat-diary.md` — test cases verifying this design.
- `app/build.gradle.kts` — dependencies including bundled ML Kit barcode scanning.
- `app/src/main/java/com/example/healthjournal/domain/ValidateEatDiary.kt` — pure domain validation, scaling, and slot mapping.
- `app/src/main/java/com/example/healthjournal/domain/HashtagParser.kt` — `EntryKindTag` nutrition tag identity.
- `app/src/main/java/com/example/healthjournal/data/JournalTag.kt` — canonical `NUTRITION` tag enum.
- `app/src/main/java/com/example/healthjournal/data/local/UnitConverter.kt` — gram/ounce and ml/fl oz conversions.
- `app/src/main/java/com/example/healthjournal/data/local/JournalDatabase.kt` — Room entities and forward migration.
- `app/schemas/com.example.healthjournal.data.local.JournalDatabase/23.json` — exported v23 Room schema snapshot.
- `app/src/main/java/com/example/healthjournal/data/local/FoodCatalogItem.kt` — food catalog Room entity.
- `app/src/main/java/com/example/healthjournal/data/local/FoodCatalogDao.kt` — food catalog DAO queries.
- `app/src/main/java/com/example/healthjournal/data/local/MealLogEntry.kt` — immutable meal snapshot entity.
- `app/src/main/java/com/example/healthjournal/data/local/MealLogDao.kt` — meal log DAO queries.
- `app/src/main/java/com/example/healthjournal/data/local/WaterLogEntry.kt` — hydration log entity.
- `app/src/main/java/com/example/healthjournal/data/local/WaterLogDao.kt` — hydration log DAO queries.
- `app/src/main/java/com/example/healthjournal/data/local/FoodPortionMemory.kt` — last-used portion recall entity.
- `app/src/main/java/com/example/healthjournal/data/local/FoodPortionMemoryDao.kt` — portion memory DAO queries.
- `app/src/main/java/com/example/healthjournal/data/local/BuiltInFoodCatalog.kt` — EN/RU staple catalog and seeder.
- `app/src/main/java/com/example/healthjournal/data/remote/OpenFoodFactsClient.kt` — Open Food Facts v2 client & normalizer.
- `app/src/main/java/com/example/healthjournal/data/EatDiaryRepository.kt` — repository, barcode caching & `#Nutrition` sync.
- `app/src/main/java/com/example/healthjournal/data/GoalsRepository.kt` — daily calorie/macro/water targets.
- `app/src/main/java/com/example/healthjournal/data/JournalRepository.kt` — consolidated entry tombstone clearing.
- `app/src/main/java/com/example/healthjournal/data/RoomProfileDataEraser.kt` — profile-scoped Eat Diary erasure.
- `app/src/main/java/com/example/healthjournal/viewmodel/EatDiaryViewModel.kt` — Eat Diary state & Undo lifecycle.
- `app/src/main/java/com/example/healthjournal/viewmodel/TodayDashboardViewModel.kt` — Today Nutrition card & activity integration.
- `app/src/main/java/com/example/healthjournal/media/MlKitBarcodeAnalyzer.kt` — bundled ML Kit EAN/UPC analyzer.
- `app/src/main/java/com/example/healthjournal/ui/screens/EatDiaryScreen.kt` — Eat Diary Compose screen.
- `app/src/main/java/com/example/healthjournal/ui/components/AddFoodBottomSheet.kt` — unified Add Food / Online / Quick Add / Scanner sheet.
- `app/src/main/java/com/example/healthjournal/ui/components/BarcodeScannerSheet.kt` — CameraX + ML Kit barcode scanner content.
- `app/src/main/java/com/example/healthjournal/ui/components/CustomFoodSheet.kt` — custom food creation sheet.
- `app/src/main/java/com/example/healthjournal/ui/components/NutritionGoalsSheet.kt` — daily nutrition goals bottom sheet.
- `app/src/main/java/com/example/healthjournal/ui/screens/MainScreen.kt` — Today Nutrition & Water overview card.
- `app/src/main/java/com/example/healthjournal/ui/components/QuickLogBottomSheet.kt` — `+ Log -> Log Meal` shortcut.
- `app/src/main/java/com/example/healthjournal/ui/screens/MoreScreen.kt` — `More -> Eat Diary` destination.
- `app/src/main/java/com/example/healthjournal/ui/theme/Color.kt` — semantic nutrition/macro/water color tokens.
- `app/src/main/java/com/example/healthjournal/MainActivity.kt` — navigation routes and manual factory wiring.
- `app/src/main/java/com/example/healthjournal/sync/EatDiarySyncPayload.kt` — meal, water & custom food sync codecs.
- `app/src/main/java/com/example/healthjournal/sync/DriveServiceHelper.kt` — Drive file naming & deletion list.
- `app/src/main/java/com/example/healthjournal/sync/SyncMerge.kt` — LWW + tombstone merge helpers.
- `app/src/main/java/com/example/healthjournal/sync/SyncWorker.kt` — WorkManager Eat Diary Drive sync.
- `app/src/main/java/com/example/healthjournal/export/BackupDataManifest.kt` — Eat Diary fields in `BackupData`.
- `app/src/main/java/com/example/healthjournal/export/BackupWriter.kt` — backup JSON serialization.
- `app/src/main/java/com/example/healthjournal/export/BackupDataReader.kt` — backup JSON deserialization & sanitization.
- `app/src/main/java/com/example/healthjournal/export/FullBackupUseCase.kt` — full backup including Eat Diary tables & photos.
- `app/src/main/java/com/example/healthjournal/export/RestoreRepository.kt` — atomic Eat Diary restore, photo remap & staple re-seed.
- `app/src/main/java/com/example/healthjournal/export/PdfExportUseCase.kt` — clinical PDF **Nutrition & Hydration Summary**.
- `app/src/main/java/com/example/healthjournal/export/ExportViewModel.kt` — export orchestration passing meal/water DAOs.
