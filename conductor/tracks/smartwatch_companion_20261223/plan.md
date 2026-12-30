# Implementation Plan: Wear OS Smartwatch Companion

Implements `Docs/prd/smartwatch-companion.md` across 5 TDD phases (`Red -> Green -> Refactor -> Blue UI test`, `>80%` JaCoCo coverage).

## Phase 1: Multi-Module Foundation, Shared `:core-domain` & Multi-APK Versioning (`FR-1`–`FR-3`, `FR-17`, `TC-001`–`TC-007`)

- [x] Task 1.1: Document Wear OS 3.0+ & `:core-domain` technology stack in `conductor/tech-stack.md`
  - [x] Append vendor-neutral Wear OS 3.0+ and `:core-domain` entries dated `2026-12-24`
- [x] Task 1.2: Multi-APK `AppVersion` (`0..99` bounds, `20_000_000 + baseVersionCode`) & Gradle config validation (`TC-001`–`TC-005`)
  - [x] Write failing unit tests in `:core-domain` (`CoreAppVersionTest`) and update `AppVersioningContractTest` for `MAX_MAJOR = 99` and `computeWearVersionCode`
  - [x] Implement `CoreAppVersion` in `:core-domain`, delegate from `app/.../AppVersion.kt`, tighten `app/build.gradle.kts` (`0..99`), update `version.properties` comment and `Docs/{prd,psd}/app-versioning.md`
  - [x] Refactor and confirm tests pass
- [x] Task 1.3: Scaffold `:core-domain` and `:wear` modules, extract shared pure domain contracts, add vendor-neutral manifest/viewport compliance tests (`TC-006`, `TC-007`), and wire CI path filters & build tasks
  - [x] Configure `settings.gradle.kts`, root `build.gradle.kts`, `core-domain/build.gradle.kts`, `wear/build.gradle.kts`, and `.github/workflows/ci.yml`
  - [x] Write failing unit tests for shared domain contracts (`CoreSharedDomainTest`), sync contracts (`CoreWearSyncContractTest`), and Wear platform compliance (`WearPlatformComplianceTest`)
  - [x] Implement `:core-domain` contracts, wire `:app` delegation (`UnitConverter`, `CalorieEstimator`, `TagIdentity`), and scaffold `:wear` baseline (`AndroidManifest.xml`, EN/RU `strings.xml`, `WearViewportPolicy`, `WearMainActivity`)
  - [x] Verify Gradle builds/lints/tests/JaCoCo (`>80%`) and `wiki/lint.py`, `wiki/test_lint.py`, `wiki/hooks/test_hooks.py`, `wiki/test_ci_workflow.py` all exit `0`
- [x] Task: Conductor - User Manual Verification 'Phase 1: Multi-Module Foundation, Shared :core-domain & Multi-APK Versioning' (Protocol in workflow.md)

## Phase 2: Bidirectional Wearable Data Layer Sync, `watchBindingEpoch` Fence & Phone Companion Settings (`FR-4`, `FR-13`, `FR-15`, `FR-17`, `FR-18`, `TC-008`–`TC-068`)

- [x] Task 2.1: Watch Room database & `OutboundMutationQueue` (1,000 cap, 800 warning, UUID coalescing)
  - [x] Red -> Green -> Refactor unit tests and implementation
- [x] Task 2.2: Phone Room migration (`processed_watch_batches` + Health Connect workout dedup ledger) & `WatchBindingSettings` DataStore
  - [x] Red -> Green -> Refactor migration tests and implementation
- [x] Task 2.3: Wearable Data Layer transport (`<= 64 KiB` DataClient/MessageClient, `> 64 KiB..2 MiB` gzip ChannelClient, `<= 500` items/batch, `15 s` ACK timeout, WorkManager `30 s -> 900 s` backoff, LWW + clock-skew `[2020-01-01, now + 5m]`)
  - [x] Red -> Green -> Refactor sync engine tests and implementation
- [x] Task 2.4: `ProfileRepository` / `SyncWorker` / `RestoreWorker` `watchBindingEpoch` fence hooks & Phone `SettingsScreen` `"Smartwatch Companion"` section
  - [x] Red -> Green -> Refactor unit tests and Blue Compose UI tests
- [x] Task: Conductor - User Manual Verification 'Phase 2: Bidirectional Wearable Data Layer Sync, watchBindingEpoch Fence & Phone Companion Settings' (Protocol in workflow.md)

## Phase 3: Watch Home, Hydration, Manual Vitals & Voice/Text Notes (`FR-5`, `FR-9`–`FR-11`, `FR-16`)

- [x] Task 3.1: Generate sibling QA Area 2 suite (`Hydration, Vitals & Notes`)
  - [x] Stage 1–2: Author Test Model (`qa-artifacts/2026-12-24-smartwatch-companion-capture-surfaces/test-model.md`) and present for human gate review
  - [x] Stage 3 & 5: Generate `test-suite.md` and `coverage-report.md` after human gate approval
- [x] Task 3.2: Semantic `#000000` OLED theme, round/square adaptive scaffold, `24 dp` rotary detent modifier, and EN/RU string parity
- [x] Task 3.3: `WatchHomeScreen` & `HydrationScreen` (`+250 ml` / `+8 fl oz`, custom picker, tombstone `Undo Last`)
  - [x] Red -> Green -> Refactor + Blue Compose UI tests across `192 dp`, `227 dp` round and `200x240 dp` square viewports
- [x] Task 3.4: `VitalEntryScreen` (5 categories, clinical default seeding, BP `"Skip HR"` default) & `JournalNoteScreen` (`RecognizerIntent`/`RemoteInput`, 2,000-char cap, 1,800 counter, UTF-8 HTML escaping, 4 category tags)
  - [x] Red -> Green -> Refactor + Blue Compose UI tests across round and square viewports
- [x] Task: Conductor - User Manual Verification 'Phase 3: Watch Home, Hydration, Manual Vitals & Voice/Text Notes' (Protocol in workflow.md)

## Phase 4: MVI Workout Runner, Optional Health Services & Single-Producer Health Connect (`FR-6`–`FR-8`, `FR-14`)

- [x] Task 4.1: Generate sibling QA Area 3 suite (`Workout Execution & Health Services`)
  - [x] Stage 1–2: Author Test Model (`qa-artifacts/2026-12-24-smartwatch-companion-workouts/test-model.md`) and present for human gate review
  - [x] Stage 3 & 5: Generate `test-suite.md` and `coverage-report.md` after human gate approval
- [x] Task 4.2: MVI `WorkoutRunnerReducer` (preset warm-up, ordered sets, weight/rep edit, rest timer + haptics, 10 standalone categories, crash/reboot Room recovery, local-only `ACTIVE`/`PAUSED`/`DISCARDED` isolation)
  - [x] Red -> Green -> Refactor unit tests
- [x] Task 4.3: Optional `ExerciseClient` HR/calorie adapter with `BODY_SENSORS` runtime degradation to `"—"` + `CalorieEstimator` fallback, `AmbientLifecycleObserver` low-bit monochrome layout & `OngoingActivity`
  - [x] Red -> Green -> Refactor + Blue Compose UI tests
- [x] Task 4.4: Phone-side idempotent Health Connect workout writer (`clientRecordId = "hj_workout_${session_id}"`)
  - [x] Red -> Green -> Refactor unit tests
- [x] Task: Conductor - User Manual Verification 'Phase 4: MVI Workout Runner, Optional Health Services & Single-Producer Health Connect' (Protocol in workflow.md)

## Phase 5: Today Tile, Watch Face Complications, Full Regression, Docs & Wiki Closure (`FR-12`, `AC-1`–`AC-16`)

- [x] Task 5.1: `TodaySummaryTileService` + `HydrationComplicationService` & `WeeklyWorkoutsComplicationService` (`RANGED_VALUE` + `SHORT_TEXT`, `<= 2 s` local refresh, unpaired/empty fallbacks)
  - [x] Red -> Green -> Refactor unit and integration tests
- [x] Task 5.2: End-to-end phone-watch integration & Compose UI regression tests
- [x] Task 5.3: Author `Docs/psd/smartwatch-companion.md` & `Docs/tests/smartwatch-companion.md`, promote `Docs/index.md`, update affected `wiki/` pages, pass `>80%` JaCoCo coverage and `wiki/lint.py`
- [x] Task: Conductor - User Manual Verification 'Phase 5: Today Tile, Watch Face Complications, Full Regression, Docs & Wiki Closure' (Protocol in workflow.md)

## Phase: Review Fixes

- [x] Task: Apply review suggestions (cross-instance ACK wakeup & synchronous `WearableListenerService` callbacks, atomic 1-slot workout completion with queue-full guard, single focused rotary detent wiring, pure list collection, and full EN/RU standalone workout & custom water localization) `1aa749a`
- [x] Task: Apply review suggestions (protect queued mutations & preserve workout `meanHeartRateBpm` on snapshot merge, bounded `ChannelClient` reads, phone `connectedNodes` fallback, ellipsized Tile chips, `:wear:assembleDist` CI gate, and `.gitignore` `bin/`) `ee8c7bd`
