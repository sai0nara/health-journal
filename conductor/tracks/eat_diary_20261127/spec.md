# Specification: Eat Diary (Nutrition, Barcode Catalog & Hydration Tracking)

## Overview
Introduce structured daily meal, calorie, macronutrient (`Protein`, `Carbs`, `Fat`, plus optional `Fiber` and `Sugar`), and water hydration tracking to `Health Journal` (`Docs/prd/eat-diary.md`, QA suite `qa-artifacts/2026-11-27-eat-diary/`). Eat Diary pairs a fast local food catalog (bilingual EN/RU seeded staples + user custom foods + per-profile recent/portion memory) with offline-ready CameraX + bundled ML Kit barcode scanning (`com.google.mlkit:barcode-scanning`) and Open Food Facts API v2 lookup, integrated across the Today Dashboard, `+ Log` Quick-Log sheet, History `#Nutrition` summaries, Sibling Profiles, Unit Conversion, Google Drive Sync, Full Backup/Restore, and PDF Export.

## Architecture & Technical Decisions
- **Database Schema (`JournalDatabase` v22 -> v23):** Versioned forward migration (`exportSchema = true`) adding `food_catalog` (`FoodCatalogItem`), `meal_logs` (`MealLogEntry` + sync tombstones), `water_logs` (`WaterLogEntry` + sync tombstones), and per-profile last-used portion recall (`food_portion_memory`), indexed by `(profileId, localDate)` / `(barcode)`.
- **Barcode & Online Lookup Stack:** Reuse existing `CameraX 1.4.0`, `OkHttp 4.12.0`, and `Gson 2.10.1`; add bundled **`com.google.mlkit:barcode-scanning`** (documented in `conductor/tech-stack.md` prior to coding) restricted to `EAN_13`, `EAN_8`, `UPC_A`, and `UPC_E` for instant offline decode on first launch.
- **Today Dashboard Placement:** Render a full-width **Nutrition & Water** card directly below the `Workouts | Measurements` 2-column row on `MainScreen` using semantic `TodayNutritionAccent` (`Color.kt`).
- **History & Recent Activity Projection:** Maintain **one consolidated daily `#Nutrition` `JournalEntry` per `(profileId, localDate)`** (upserted whenever meals on that date are added, edited, or undone, and removed/tombstoned when active meals on that date reach `0`) so `HistoryScreen` and the 5-item `Recent Activity` feed remain concise.

## Functional Requirements

### 1. Navigation & Today Dashboard Surfaces
- **FR-1 (Today Nutrition & Water Card):** Full-width card below `Workouts | Measurements` displaying `TodayNutritionAccent`, consumed vs. target calories (`X / Y kcal`), compact `P / C / F` gram pills, water progress (`A / B ml` or `fl oz`), and a 1-tap `+250 ml` (`+8 fl oz` in Imperial) button. Empty state shows `"No meals yet • Tap to log"` (RU: `"Нет записей • Нажмите, чтобы добавить"`). Tapping opens `EatDiaryScreen` (`route = "eat_diary"`).
- **FR-2 (Quick-Log Sheet & More Tab):** Add `"Log Meal"` (`Добавить приём пищи`) to `QuickLogBottomSheet` opening the Add Food flow pre-selected to the local time-of-day slot (`05:00–10:59` Breakfast, `11:00–15:59` Lunch, `16:00–20:59` Dinner, `21:00–04:59` Snack), and add `"Eat Diary"` (`Дневник питания`) to the `More` tab.

### 2. `EatDiaryScreen`, Goals & Daily Hydration
- **FR-3 (Top Bar & Date Switcher):** Back navigation, title, `ProfileSwitcher`, and date switcher (`‹`, `Today` / `Yesterday` / `EEE, d MMM`, `›`, and calendar picker; dates `> Today` disabled).
- **FR-4 (Daily Calorie Ring & Macro Bars):** Circular calorie ring (`Consumed`, `Target`, `Remaining kcal` or `+X kcal over` with fill capped at `100%`), `Protein` / `Carbs` / `Fat` progress bars (`consumed / target g`), and `"Edit Goals"` opening `NutritionGoalsSheet`.
- **FR-5 (Hydration Tracker Card):** Daily water total vs. goal (`ml` or `fl oz`), progress bar, 3 quick-add chips (`+200, +250, +500 ml` Metric; `+8, +12, +16 fl oz` Imperial), custom water dialog, and `"Undo last"` (visible when `>= 1` entry exists on that date; deletes latest `(timestamp DESC, createdAt DESC)` entry with `5 s` Undo Snackbar).
- **FR-6 (Four Meal Slots):** `Breakfast`, `Lunch`, `Dinner`, and `Snack` sections showing slot subtotals (`kcal`, `P/C/F`), `+ Add` action, and logged meal rows (name/brand, portion `g`/`oz`/serving, `kcal` & `P/C/F`, photo thumbnails, tap-to-edit, and swipe/menu delete with `5 s` Undo Snackbar).

### 3. Local Catalog, Portion Scaling & Validation
- **FR-7 (Unified Add Food Sheet):** Single `LazyColumn` form with meal-slot chips, timestamp picker (default `now()` on `Today`; past-date slot defaults `08:00` Breakfast, `13:00` Lunch, `19:00` Dinner, `16:00` Snack), search bar + barcode button + Quick Add button, and `Recent` (default when blank), `My Foods`, and `Online` tabs.
- **FR-8 (Seeded Staples & Custom Foods):** Seed bilingual (EN/RU) staple foods via `BuiltInFoodCatalog` (`isUserAdded = false`, immutable against edit/delete/archive). Support creating, editing, and soft-archiving (`isArchived = true` + sync tombstone after `5 s` Undo) user custom foods (`isUserAdded = true`).
- **FR-9 (Quick Add & Meal Photos):** Log one-off meals (`title` `1..200` chars, integer `kcal` `[0, 10000]`, optional `P/C/F` `[0.00, 2000.00] g`, and `0..5` JPEG q80 photos via `MediaCompressionService` cleaned up from `filesDir/photos` only after `5 s` Undo expires) without creating a catalog item.
- **FR-10 (Portion Scaling, First-Time Default & Snapshot Integrity):** Support `100 g`, `Serving` (when `defaultServingWeightG != null`), `g`, and `oz` (`1 oz = 28.349523125 g`, `1 fl oz = 29.5735295625 ml`). Recall active profile's last-used unit & quantity for `foodId` (first-time selection defaults to `1.00 Serving` if present, else `100.00 g` / Imperial `oz`). Snapshot food name and computed `kcal, proteinG, carbsG, fatG, fiberG?, sugarG?` onto `MealLogEntry` so subsequent catalog edits never mutate historical logs.
- **FR-11 (Validation Bounds):** Accept `.` or `,` separators (`0.01` float step; integer `kcal` quick-add/goals & Metric `ml` water):
  - `name/title`: `1..200` trimmed chars; `brand/servingLabel`: `0..100` chars (`defaultServingWeightG in (0.00, 5000.00] g` required if `servingLabel` non-blank).
  - Per `100 g`: `kcal in [0.00, 900.00]`, `P/C/F/fiber/sugar in [0.00, 100.00]`, `P + C + F <= 105.00 g`, `sugar <= carbs`.
  - Portion: `(0.00, 5000.00] g` canonical (incl. `oz` and `Serving` `qty * servingWeightG <= 5000.00 g`).
  - Water: single `(0, 5000] ml`, goal `(0, 15000] ml` (default `2000 ml`).
  - Goals (`GoalsRepository`): `CALORIES_DAILY_TARGET_KCAL` `(0, 15000]` (default `2000`), `PROTEIN/CARBS/FAT_DAILY_TARGET_G` `(0.00, 2000.00]` (defaults `120 / 220 / 70 g`).
  - Timestamp: `[0, now()]` epoch ms (`ERROR_FUTURE_DATE` on `> now()`); rapid double-tap guarded on `Save`/`Delete`.

### 4. Barcode Scanning, Open Food Facts & Ecosystem Parity
- **FR-12 (Barcode Scanner & Open Food Facts v2):** Request `CAMERA` lazily with rationale on denial. Scan `EAN_13`/`EAN_8`/`UPC_A`/`UPC_E` via CameraX + bundled ML Kit, fire haptic confirmation, query local Room by `barcode` first (`< 20 ms`), and on miss/stale (`> 30` days) call `GET https://world.openfoodfacts.net/api/v2/product/{barcode}.json` (`fields` filter + `User-Agent: HealthJournal/<version> (Android)`, `5 s` timeout). Debounce `Online` text search (`>= 2` chars) at `350 ms`. Normalize nutriments to `per 100 g`, cache in Room, and on `404` / incomplete data / offline pivot in 1 tap to `"Create Custom Food"` with `barcode` pre-filled.
- **FR-13 (History `#Nutrition` & Recent Activity):** Upsert a consolidated daily `#Nutrition` (`#nutrition` / `#питание`) `JournalEntry` per `(profileId, localDate)` (and remove when day reaches `0` active meals); tapping a Nutrition item in `Recent Activity` opens `EatDiaryScreen` on that date.
- **FR-14 (Drive Sync, Backup/Restore & PDF Export):** Sync `MealLogEntry`, custom `FoodCatalogItem` (`isUserAdded = true`), `WaterLogEntry`, nutrition goals, and tombstones via `SyncWorker` / `SyncMerge` (`lastModified` LWW, cloud wins ties, `profileId`-scoped); include all tables + meal photos in `FullBackupUseCase` / `RestoreRepository`; append a **Nutrition & Hydration Summary** section to `PdfExportUseCase`.

## Non-Functional Requirements
- **Offline-First:** Local catalog, recent recall, custom foods, cached barcodes, Quick Add, goals, and water work with zero network.
- **Performance:** Local catalog search `<= 100 ms` for `5,000` items on `Dispatchers.IO`; `EatDiaryScreen` renders within `16 ms` (`60 fps`).
- **Accessibility & Parity:** Full EN (`values`) and RU (`values-ru`) resource parity, Light/Dark medical color contrast (`>= 4.5:1`), TalkBack semantics, and `>= 48dp` touch targets.
- **Quality Gate:** `> 80%` unit test coverage, passing P0 TDD suites (`qa-artifacts/2026-11-27-eat-diary/automated/`), emulator UI tests, and `python3 wiki/lint.py` exit `0`.

## Acceptance Criteria
- AC-1: Today Nutrition & Water card, `+ Log -> Log Meal` time-of-day slot preselection, and `More -> Eat Diary` work in Light/Dark & EN/RU.
- AC-2: Seeded/custom catalog foods pre-fill `1.00 Serving` or `100 g` on first selection and recall the active profile's last-used portion thereafter.
- AC-3: Bundled ML Kit scans EAN/UPC barcodes, caches Open Food Facts v2 responses in Room, resolves repeat scans offline, and offers `"Create Custom Food"` with pre-filled barcode on `404`/offline.
- AC-4: All validation bounds (`<= 900 kcal/100g`, `P+C+F <= 105 g`, `sugar <= carbs`, `(0, 5000] g`, `[0, now()]` timestamps) block invalid saves with localized inline errors.
- AC-5: Editing or soft-archiving a custom food preserves historical `MealLogEntry` macro/fiber/sugar snapshots; seeded staples reject edit/delete/archive.
- AC-6: Metric/Imperial toggles convert `g ↔ oz` and `ml ↔ fl oz` losslessly via `UnitConverter`.
- AC-7: Meal and water deletions trigger a `5 s` Undo Snackbar and defer `filesDir/photos` JPEG deletion until Undo expires.
- AC-8: Consolidated daily `#Nutrition` entry filters in `HistoryScreen` and `Recent Activity`; sibling profiles isolate logs, goals, water, and recent foods.
- AC-9: Drive sync, ZIP backup/restore, and PDF export round-trip all Eat Diary entities and photos; `wiki/lint.py` exits `0`.

## Out of Scope
- Android Health Connect `NutritionRecord` / `HydrationRecord` sync (deferred to v2).
- AI vision photo-to-calorie estimation, micronutrient vitamin RDI tables, fasting timers, and home-screen AppWidgets.
