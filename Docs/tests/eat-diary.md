# Eat Diary — Test Cases

> Maps the Eat Diary PRD (`Docs/prd/eat-diary.md`) and PSD (`Docs/psd/eat-diary.md`) across JVM unit tests, Room migration/DAO tests, and Compose UI instrumented tests.

Last updated: 2026-11-30

## Automated coverage

| Stack | Test file | Scope |
|---|---|---|
| JVM unit | `app/src/test/java/com/example/healthjournal/domain/ValidateEatDiaryTest.kt` | `g` ↔ `oz` & `ml` ↔ `fl oz` conversions, macro/sugar/kcal/portion/water/goal bounds, decimal separators, and wall-clock slot mapping |
| JVM unit | `app/src/test/java/com/example/healthjournal/data/EatDiaryRepositoryTest.kt` | Seeded staple immutability, custom food soft-archive & Undo, snapshot isolation, portion memory, and Water `"Undo last"` ordering |
| JVM unit | `app/src/test/java/com/example/healthjournal/data/remote/OpenFoodFactsClientTest.kt` | Custom `User-Agent`, `fields` projection, `per 100 g` normalization/clamping, `5 s` timeouts, `350 ms` debounce, local cache & `> 30` day background refresh |
| JVM unit | `app/src/test/java/com/example/healthjournal/data/EatDiaryNutritionJournalSyncTest.kt` | Consolidated daily `#Nutrition` `JournalEntry` upsert/update/tombstone/restore and sibling profile isolation |
| JVM unit | `app/src/test/java/com/example/healthjournal/viewmodel/EatDiaryValidationAndViewModelP0Test.kt` | P0 ViewModel validation, rapid double-tap guards, `5 s` Undo lifecycle, post-Undo photo cleanup, Goals bounds, and profile isolation |
| JVM unit | `app/src/test/java/com/example/healthjournal/viewmodel/EatDiaryOnlineAndBarcodeViewModelTest.kt` | Online search debounce (`< 2` chars / `>= 2` chars), barcode cache hit vs. stale background refresh vs. `404`/offline fallback |
| JVM unit | `app/src/test/java/com/example/healthjournal/viewmodel/TodayDashboardNutritionTest.kt` | Today Nutrition card empty/populated states, Metric/Imperial quick water, `#Nutrition` activity routing, and wall-clock meal slot defaults |
| JVM unit | `app/src/test/java/com/example/healthjournal/sync/EatDiarySyncTest.kt` | Sync codecs, `SyncMerge` LWW/tombstone resolution, custom foods sync, meal photo Drive upload/download/remap, and goals sync |
| JVM unit | `app/src/test/java/com/example/healthjournal/export/EatDiaryBackupAndPdfTest.kt` | Backup ZIP serialization/deserialization, legacy archive fallback, meal photo remap on restore, and PDF Nutrition & Hydration Summary rendering |
| JVM unit | `app/src/test/java/com/example/healthjournal/localization/LocalizationParityTest.kt` | 100% EN (`values`) and RU (`values-ru`) string parity |
| JVM unit | `app/src/test/java/com/example/healthjournal/localization/HardcodedStringAuditTest.kt` | Enforces resource-backed UI strings with zero hardcoded literals |
| JVM unit | `app/src/test/java/com/example/healthjournal/ui/theme/HardcodedColorAuditTest.kt` | Enforces `ui/theme/` semantic tokens across Eat Diary & Today composables |
| Instrumented | `app/src/androidTest/java/com/example/healthjournal/data/local/MigrationTest.kt` | Forward Room migration (`MIGRATION_22_23`) preserving pre-existing data and creating Eat Diary tables/indices |
| Instrumented | `app/src/androidTest/java/com/example/healthjournal/data/local/EatDiaryDaoTest.kt` | Room DAO profile isolation, soft-delete filtering, and seeded staple persistence |
| Instrumented | `app/src/androidTest/java/com/example/healthjournal/ui/screens/EatDiaryUiP0Test.kt` | Full `EatDiaryScreen` pairwise UI matrix, portion memory, photos + Undo, future-date blocking, Unicode/RTL, SQLi safety |
| Instrumented | `app/src/androidTest/java/com/example/healthjournal/ui/screens/EatDiaryBarcodeAndOnlineTest.kt` | Lazy `CAMERA` permission rationale, EAN/UPC scan + haptic feedback, offline local cache hit, `404` -> Custom Food pre-fill, Online search tab |
| Instrumented | `app/src/androidTest/java/com/example/healthjournal/ui/screens/EatDiaryTodayAndHistoryIntegrationTest.kt` | Today Nutrition card (empty, populated Metric/Imperial, quick water), `+ Log -> Log Meal`, `More -> Eat Diary`, and History `#Nutrition` filter |
| Instrumented | `app/src/androidTest/java/com/example/healthjournal/export/RestoreIntegrationTest.kt` | Full Room v23 backup & atomic restore of Eat Diary entities, sibling profiles, goals, and remapped meal photos |

## Test cases

| ID | Scenario | Preconditions | Steps | Expected |
|---|---|---|---|---|
| T-1 | Portion scaling & repeat memory (AC-2, AC-6) | Seeded staple & custom food exist | Log `150 g` on Day 1, edit custom food macros, select food on Day 2 | Day 1 snapshot stays unchanged; Day 2 pre-fills `150 g` with updated macros |
| T-2 | Validation bounds & future dates (AC-5) | Add Food / Custom Food / Goals sheets open | Enter `> 900 kcal/100g`, `P+C+F > 105 g`, `sugar > carbs`, `<= 0` or `> 5000 g`, or future timestamp | Save is blocked with localized inline error; future dates disabled in picker |
| T-3 | Barcode scan, cache & custom fallback (AC-3, AC-4) | Fake analyzer & fake Open Food Facts client | Deny then grant permission; scan cached, live, and unknown barcodes | Rationale does not block search; first online scan caches in Room; second scan makes zero remote calls; unknown/offline pivots to Custom Food with barcode pre-filled |
| T-4 | Hydration, Unit Conversion & Undo (AC-7, AC-8) | Active profile logs water and meal with photo | Quick-add water, tap `"Undo last"`, delete meal with photo, switch Metric <-> Imperial | Totals update immediately; Undo restores within `5 s`; expired Undo deletes sandboxed JPEG; units convert cleanly via `UnitConverter` |
| T-5 | Today card, Quick-Log, More & `#Nutrition` History (AC-1, AC-9) | Multiple meals and journal entries | Open Today, tap quick water, open `+ Log -> Log Meal`, open `More -> Eat Diary`, filter History by `Nutrition` | Consolidated `#Nutrition` entry reflects daily totals, opens matching date in `EatDiaryScreen`, and disappears when last meal is deleted; sibling profiles stay isolated |
| T-6 | Drive sync, ZIP backup/restore & PDF export (AC-10) | Multi-profile Eat Diary + photo records | Merge via `SyncWorker`, export ZIP & restore on clean DB, export PDF | LWW (cloud wins ties) & tombstones round-trip; meal photos remap to `filesDir/photos`; PDF renders Nutrition & Hydration Summary; EN/RU strings match 100% |

## Manual checks

- Live device camera autofocus and haptic feel when scanning retail `EAN_13` / `UPC_A` food packaging against Open Food Facts API v2.
- Visual Light/Dark theme review of `MainScreen` Nutrition card (`TodayNutritionAccent`) and `EatDiaryScreen` scroll ergonomics on physical devices (`SM-F936B`).

## Cross-references

- `Docs/prd/eat-diary.md` — product requirements under test.
- `Docs/psd/eat-diary.md` — technical design verified by this suite.
- [[unit-tests]] — JVM test conventions.
- [[instrumented]] — AndroidX / Compose instrumented test conventions.

## Sources

- `Docs/prd/eat-diary.md` — requirements under test.
- `Docs/psd/eat-diary.md` — design the cases verify.
- `app/src/test/java/com/example/healthjournal/domain/ValidateEatDiaryTest.kt` — pure domain validation & conversion unit tests.
- `app/src/test/java/com/example/healthjournal/data/EatDiaryRepositoryTest.kt` — repository snapshot, immutability & Undo tests.
- `app/src/test/java/com/example/healthjournal/data/remote/OpenFoodFactsClientTest.kt` — Open Food Facts v2 client & normalization tests.
- `app/src/test/java/com/example/healthjournal/data/EatDiaryNutritionJournalSyncTest.kt` — consolidated daily `#Nutrition` projection tests.
- `app/src/test/java/com/example/healthjournal/viewmodel/EatDiaryValidationAndViewModelP0Test.kt` — P0 ViewModel & validation suite.
- `app/src/test/java/com/example/healthjournal/viewmodel/EatDiaryOnlineAndBarcodeViewModelTest.kt` — ViewModel online search & barcode cache tests.
- `app/src/test/java/com/example/healthjournal/viewmodel/TodayDashboardNutritionTest.kt` — Today dashboard nutrition & slot tests.
- `app/src/test/java/com/example/healthjournal/sync/EatDiarySyncTest.kt` — Drive sync payload, merge & worker tests.
- `app/src/test/java/com/example/healthjournal/sync/DriveServiceHelperTest.kt` — per-profile Drive filename tests.
- `app/src/test/java/com/example/healthjournal/export/EatDiaryBackupAndPdfTest.kt` — ZIP backup/restore & PDF Nutrition Summary tests.
- `app/src/test/java/com/example/healthjournal/localization/LocalizationParityTest.kt` — EN/RU string parity check.
- `app/src/test/java/com/example/healthjournal/localization/HardcodedStringAuditTest.kt` — hardcoded UI string audit.
- `app/src/test/java/com/example/healthjournal/ui/theme/HardcodedColorAuditTest.kt` — hardcoded UI color audit.
- `app/src/androidTest/java/com/example/healthjournal/data/local/MigrationTest.kt` — Room v22 -> v23 migration test.
- `app/src/androidTest/java/com/example/healthjournal/data/local/EatDiaryDaoTest.kt` — Room DAO integration tests.
- `app/src/androidTest/java/com/example/healthjournal/ui/screens/EatDiaryUiP0Test.kt` — core Eat Diary Compose UI P0 suite.
- `app/src/androidTest/java/com/example/healthjournal/ui/screens/EatDiaryBarcodeAndOnlineTest.kt` — barcode scanner & Online search Compose UI tests.
- `app/src/androidTest/java/com/example/healthjournal/ui/screens/EatDiaryTodayAndHistoryIntegrationTest.kt` — Today card, Quick-Log, More & History `#Nutrition` UI tests.
- `app/src/androidTest/java/com/example/healthjournal/export/RestoreIntegrationTest.kt` — end-to-end Room v23 backup & restore test.
