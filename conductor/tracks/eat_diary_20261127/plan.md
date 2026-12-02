# Implementation Plan: Eat Diary (Nutrition, Barcode Catalog & Hydration Tracking)

## Phase 1: Domain Validation, Unit Conversion, Room v22->v23 Schema & Repositories

- [x] Task: Extend `UnitConverter`, `JournalTag`, `HashtagParser`, and pure domain validation (`ValidateEatDiary`)
    - [x] Write failing JVM unit tests for `g <-> oz` (`28.349523125`) and `ml <-> fl oz` (`29.5735295625`) conversions, `Nutrition` tag mapping (`#nutrition` / `#питание`), and all `P1`–`P17` / `R1`–`R2` validation bounds (`0.01` float precision, `.`/`,` separators, `kcal <= 900`, `P+C+F <= 105 g`, `sugar <= carbs`, `(0, 5000] g`, `[0, now()]` timestamps, past-date slot hours `08:00/13:00/19:00/16:00`) incorporating validation cases from `qa-artifacts/2026-11-27-eat-diary/automated/EatDiaryValidationAndViewModelP0Test.kt` (Red)
    - [x] Implement `UnitConverter` gram/fluid-ounce helpers, `JournalTag.NUTRITION` + `EntryKindTag` mapping, and pure `ValidateEatDiary` + portion-scaling calculators (Green)
    - [x] Refactor domain helpers and verify `./gradlew :app:testDebugUnitTest` passes (>80% coverage)
- [x] Task: Add Room `MIGRATION_22_23` (`food_catalog`, `meal_logs`, `water_logs`, `food_portion_memory`, tombstones), `BuiltInFoodCatalog` seeder, and repositories
    - [x] Write failing instrumented Room migration (`22 -> 23`), DAO profile-isolation, `BuiltInFoodCatalog` EN/RU staple seeding, `GoalsRepository` nutrition/water target (`CALORIES/PROTEIN/CARBS/FAT/WATER`), snapshot immutability, seeded-staple edit/delete rejection (`R3-C1`), and soft-archive tombstone tests (Red)
    - [x] Implement `FoodCatalogItem`, `MealLogEntry`, `WaterLogEntry`, `FoodPortionMemory`, DAOs, `MIGRATION_22_23` in `JournalDatabase.kt` (`exportSchema = true`), `BuiltInFoodCatalog`, `EatDiaryRepository`, and `GoalsRepository` extensions (Green)
    - [x] Run JVM unit tests and instrumented Room DAO/migration tests on emulator (then `adb emu kill`) and verify green
- [x] Task: Conductor - User Manual Verification 'Phase 1: Domain Validation, Unit Conversion, Room v22->v23 Schema & Repositories' (Protocol in workflow.md)

## Phase 2: Core `EatDiaryViewModel`, `EatDiaryScreen`, Meal Slots, Goals & Hydration UI

- [x] Task: Implement `EatDiaryViewModel` + `Factory` with `5 s` Undo lifecycle, deferred photo cleanup, and portion memory
    - [x] Promote and wire all 50 JVM P0 cases in `EatDiaryValidationAndViewModelP0Test.kt` (`app/src/test/java/com/example/healthjournal/viewmodel/`) covering `R1`–`R5`, `S1`–`S5`, legal/illegal transitions `T1`–`T14`, `NutritionGoalsSheet` bounds, Water `"Undo last"` (`(timestamp DESC, createdAt DESC)`), and post-Undo `filesDir/photos` JPEG cleanup via `MediaCompressionService` (Red)
    - [x] Implement `EatDiaryViewModel` + `EatDiaryViewModelFactory` with unidirectional `StateFlow`, rapid double-tap guards, `5 s` coroutine Undo timers, and `ProfileRepository.activeProfileIdFlow` isolation (Green)
    - [x] Refactor ViewModel state reducers and verify all 50 JVM P0 tests pass (>80% coverage)
- [x] Task: Build `EatDiaryScreen`, `AddFoodBottomSheet`, `CustomFoodSheet`, `NutritionGoalsSheet`, and `TodayNutritionAccent` theme tokens
    - [x] Promote `EatDiaryPage.kt` (`app/src/androidTest/java/com/example/healthjournal/pages/`) and all 26 Compose UI P0 cases in `EatDiaryUiP0Test.kt` (`app/src/androidTest/java/com/example/healthjournal/ui/screens/`) covering Pairwise `PW-01`–`PW-16`, `R4` photo delete/undo, disabled future dates, Unicode/RTL, SQLi safety, and `< 30 ms` double-tap guards (Red)
    - [x] Implement `TodayNutritionAccent` in `Color.kt`, `EatDiaryScreen` (date switcher, calorie ring capped at `100%`, `P/C/F` bars, Water card, 4 meal slots), unified `LazyColumn` `AddFoodBottomSheet` (`Recent` & `My Foods` tabs, `PortionAdjuster`, `Quick Add`, `0..5` photos), `CustomFoodSheet`, and `NutritionGoalsSheet` wired into `MainActivity` (`route = "eat_diary"`) (Green)
    - [x] Execute Compose UI P0 suite (`-PcomposeRunner=true`) on emulator, refine until green, and shut down emulator (`adb emu kill`) (Blue)
- [x] Task: Conductor - User Manual Verification 'Phase 2: Core EatDiaryViewModel, EatDiaryScreen, Meal Slots, Goals & Hydration UI' (Protocol in workflow.md)

## Phase 3: Bundled ML Kit Barcode Scanner & Open Food Facts API v2 Integration

- [x] Task: Document bundled ML Kit in `conductor/tech-stack.md` and implement `OpenFoodFactsClient` + Room 30-day cache
    - [x] Update `conductor/tech-stack.md` with dated entry for bundled `com.google.mlkit:barcode-scanning` and Open Food Facts API v2 (`OkHttp` + `Gson`) per `workflow.md`, and add dependency to `app/build.gradle.kts`
    - [x] Write failing JVM unit tests for `OpenFoodFactsClient`: custom `User-Agent: HealthJournal/<version> (Android)` header, `fields` query parameter, `per 100 g` nutriment normalization & bounds clamping/validation, `350 ms` search debounce (`>= 2` chars), `5 s` timeout, local Room cache hit (`< 20 ms`), `> 30`-day stale background refresh, and `404`/offline fallback state (Red)
    - [x] Implement `OpenFoodFactsClient` and repository caching/lookup pipeline on `Dispatchers.IO` (Green)
    - [x] Refactor parser/normalizer and verify unit tests pass (>80% coverage)
- [x] Task: Implement CameraX + bundled ML Kit `BarcodeScannerSheet`, `CAMERA` permission rationale, and `"Create Custom Food"` fallback UI
    - [x] Write failing Compose UI tests (with fake `BarcodeAnalyzer` & fake `OpenFoodFactsClient`) verifying `CAMERA` permission grant/denial rationale, `EAN_13`/`EAN_8`/`UPC_A`/`UPC_E` decode + haptic feedback, `Online` search tab, and 1-tap `"Create Custom Food"` sheet pre-filled with unknown/offline barcode (Red)
    - [x] Implement `BarcodeScannerSheet` (CameraX `PreviewView` + bundled ML Kit `BarcodeScannerOptions`) and `Online` tab integration in `AddFoodBottomSheet` (Green)
    - [x] Run instrumented UI tests on emulator and verify green (then `adb emu kill`) (Blue)
- [x] Task: Conductor - User Manual Verification 'Phase 3: Bundled ML Kit Barcode Scanner & Open Food Facts API v2 Integration' (Protocol in workflow.md)

## Phase 4: Today Dashboard Card, Quick-Log Sheet, More Tab & Consolidated `#Nutrition` History

- [x] Task: Integrate consolidated daily `#Nutrition` `JournalEntry` projection and `TodayDashboardViewModel` nutrition/water state
    - [x] Write failing unit tests for upserting one consolidated `#Nutrition` `JournalEntry` per `(profileId, localDate)` on meal create/edit/delete/undo (and tombstoning/removing it when day reaches `0` active meals), `Recent Activity` routing to `EatDiaryScreen` for that date, time-of-day slot preselection (`05:00/11:00/16:00/21:00`), and `TodayDashboardUiState` nutrition/water card state (Red)
    - [x] Implement daily `#Nutrition` journal sync helper in `EatDiaryRepository` / `JournalRepository` and extend `TodayDashboardViewModel` (Green)
    - [x] Verify unit tests pass (>80% coverage)
- [x] Task: Render full-width Today Nutrition & Water card on `MainScreen`, `QuickLogBottomSheet` `"Log Meal"` shortcut, and `More` tab entry
    - [x] Write failing Compose UI tests for full-width Nutrition & Water card below `Workouts | Measurements` (empty state, populated `kcal` + `P/C/F` + water + 1-tap `+250 ml` / `+8 fl oz` button, tap -> `EatDiaryScreen`), `+ Log -> Log Meal` shortcut, `More -> Eat Diary`, and `#Nutrition` chip filtering in `HistoryScreen` (Red)
    - [x] Implement `NutritionSummaryCard` in `MainScreen.kt`, `"Log Meal"` row in `QuickLogBottomSheet.kt`, and `"Eat Diary"` item in `MoreScreen` (Green)
    - [x] Run instrumented UI tests on emulator and verify green (then `adb emu kill`) (Blue)
- [x] Task: Conductor - User Manual Verification 'Phase 4: Today Dashboard Card, Quick-Log Sheet, More Tab & Consolidated #Nutrition History' (Protocol in workflow.md)

## Phase 5: Google Drive Sync, Full Backup/Restore, PDF Export, Localization & Documentation

- [x] Task: Extend Google Drive Sync (`SyncWorker` / `SyncMerge`), Full Backup/Restore, and `PdfExportUseCase`
    - [x] Write failing unit and integration tests (`SyncMergeTest`, `FullBackupUseCaseTest`, `RestoreIntegrationTest`, `PdfExportUseCaseTest`) for `profileId`-scoped LWW merge (cloud wins ties) + tombstones of `meal_logs`, `water_logs`, custom `food_catalog` (`isUserAdded = true`), nutrition goals, meal photo URI remapping, and PDF **Nutrition & Hydration Summary** rendering (Red)
    - [x] Implement sync payload codecs & `SyncMerge` rules, `FullBackupUseCase` / `RestoreRepository` v2 archive extensions, and `PdfExportUseCase` nutrition summary table (Green)
    - [x] Verify JVM unit tests and `RestoreIntegrationTest` on emulator pass (then `adb emu kill`)
- [x] Task: Finalize EN/RU localization parity, TalkBack accessibility, PSD/Test docs, and vault lint verification
    - [x] Audit and complete 100% `values/strings.xml` (EN) and `values-ru/strings.xml` (RU) parity plus TalkBack content descriptions and `>= 48dp` touch targets
    - [x] Author `Docs/psd/eat-diary.md` and `Docs/tests/eat-diary.md`, update `Docs/index.md` (promoting `eat-diary` from `— planned` to `PRD / PSD / tests`), and update affected `wiki/modules/` pages (`data-layer.md`, `ui-layer.md`, `viewmodel-layer.md`, `sync-engine.md`, `export-restore.md`)
    - [x] Run `python3 wiki/lint.py` (must exit `0`), `./gradlew :app:testDebugUnitTest`, and targeted `./gradlew :app:connectedDebugAndroidTest -PcomposeRunner=true` suites (then `adb emu kill`)
- [x] Task: Conductor - User Manual Verification 'Phase 5: Google Drive Sync, Full Backup/Restore, PDF Export, Localization & Documentation' (Protocol in workflow.md)
