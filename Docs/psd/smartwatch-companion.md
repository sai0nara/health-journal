# Wear OS Smartwatch Companion — Product Specification

> Multi-module architecture (`:app`, `:core-domain`, `:wear`), bidirectional Wearable Data Layer sync with `watchBindingEpoch` fencing, offline-first watch capture and MVI workout execution, single-producer Health Connect writes, and glanceable Today Tile/Complications on vendor-neutral Wear OS 3.0+.

Last updated: 2026-12-31

## Overview

This specification documents the implemented design behind `Docs/prd/smartwatch-companion.md`. The repository is organized into three Gradle modules declared in `settings.gradle.kts`:

- `:core-domain` — pure Kotlin/JVM library holding shared versioning (`CoreAppVersion`), unit conversions (`CoreUnitConverter`), validation (`CoreVitalValidation`, `CoreHydrationValidation`), workout helpers (`CoreWorkoutDomain`), tag/note formatting (`CoreTagIdentity`, `CoreJournalNoteFormatter`), sync contracts (`CoreWearSyncContract`), and wire DTO/GZIP codec (`WearPayloadCodec`).
- `:wear` — vendor-neutral Wear OS 3.0+ (`minSdk = 30`, `targetSdk = 35`) application sharing `applicationId = "com.example.healthjournal"` with `versionCode = 20_000_000 + baseVersionCode`, hosting the offline-first Room cache, `OutboundMutationQueue`, Compose OLED `#000000` screens, MVI workout runner, optional Health Services `ExerciseClient` adapter, `TodaySummaryTileService`, and two Watch Face Complications.
- `:app` — phone application retaining sole authority for Google Drive sync, backup/restore, PDF/ZIP exports, profile lifecycle, Health Connect reads/writes, and phone-watch binding settings (`SettingsScreen.kt`).

Zero Samsung/Galaxy SDKs or OEM `<uses-feature>` filters exist in `:wear` or `:core-domain`.

## Architecture

- **Shared Domain Delegation:** `:app` facades (`AppVersion.kt`, `UnitConverter.kt`, `CalorieEstimator.kt`, `TagIdentity.kt`) delegate directly to `:core-domain`, keeping validation, formatting, and SemVer bounds single-sourced.
- **Bidirectional Sync Seam:** `WearSyncEngine` (`:wear`) dispatches chunked batches (`<= 500` items; `<= 64 KiB` Data/MessageClient or `> 64 KiB..2 MiB` gzip ChannelClient) with `15 s` ACK timeout and WorkManager retries (`30 s -> 900 s` cap). `PhoneWearSyncProcessor` (`:app`) executes inside a Room transaction, enforcing `watchBindingEpoch` fencing, 30-day offline-gap `CACHE_RESET`, batch idempotency (`processed_watch_batches`), `[2020-01-01, phoneNow + 5m]` clock-skew clamping/quarantine, LWW conflict resolution, and Drive sync triggering.
- **Profile Fencing (`watchBindingEpoch`):** `WatchBindingSettings` DataStore stores the single bound profile and monotonic epoch. `PhoneWearBindingCoordinator` advances the epoch and emits `CACHE_RESET` + fresh snapshot on manual profile switches, profile archive/delete (`ProfileRepository.kt`, `SyncWorker.kt`), and backup restore (`RestoreWorker.kt`).
- **Capture & Workout State:** `WearCaptureRepository` + Compose ViewModels drive `WatchHomeScreen` (including an always-enabled `About` chip and compact `BuildConfig.APK_BUILD_LABEL` footer, e.g. `v1.2-20261230-1111`, routing to `WearAboutScreen` at `WearRoutes.ABOUT`, which exposes `APK_BUILD_LABEL`, `VERSION_NAME`, `VERSION_CODE`, `BUILD_TIMESTAMP`, and `BUILD_TYPE`), `HydrationScreen`, `VitalEntryScreen` (with explicit `Cancel` actions on both category picker and entry steps), and `JournalNoteScreen` (separate `RecognizerIntent` voice capture and native `EditText` Wear OS IME keyboard editor) over round and square viewports (`192..480 dp`, `>= 48x48 dp` tap targets, `24 dp` rotary detent). `WorkoutRunnerReducer` + `WorkoutViewModel` run workouts strictly locally in `ACTIVE`/`PAUSED`/`DISCARDED` states (Room crash recovery), emitting sync mutations only on `COMPLETED` alongside deterministic `"workout_entry_${session_id}"` `#Exercises` entries formatted via `CoreWorkoutDomain.formatWorkoutJournalDescription` (type header, warm-up outcome, routine name, and performed sets with dual-unit weights/reps). Heart-rate sensing uses a vendor-neutral two-tier pipeline (`WorkoutSensorPolicy`): Health Services `ExerciseClient` (`CALORIES_TOTAL` gated by `ACTIVITY_RECOGNITION`) plus AOSP `SensorManager` `Sensor.TYPE_HEART_RATE` fallback, auto-prompting runtime `BODY_SENSORS` / `android.permission.health.READ_HEART_RATE` (API 36+) + `ACTIVITY_RECOGNITION` once per workout session and displaying live HR during `WARMUP`, `WORK_SET`, `REST`, and ambient mode.
- **Single-Producer Health Connect:** `PhoneWearableListenerService` delegates completed watch workouts to `WatchWorkoutHealthConnectWriter`, gated by `HealthSyncSettings`, `watch_workout_hc_ledger`, and `Metadata(clientRecordId = "hj_workout_${session_id}")` in `HealthConnectWorkoutDataSource.kt`.
- **Glanceable Surfaces:** `WearSurfaceDataFormatter` produces pure JVM `TodaySurfaceSummary` snapshots (unpaired `"Open phone app"` / `"—"` fallbacks, paired numeric `0` counters, target clamping `1..15_000 ml` -> `2_000` and `1..14` -> `4`, DST-accurate ISO Mon–Sun week bounds, metric/imperial formatting with integer `mg/dL` and `0.1 °F`, today's Blood Pressure priority omitting optional HR, and deterministic tie-breaking `timestampMs DESC`, `lastModifiedMs DESC`, `entryId ASC`, `BP -> HR -> Glucose -> Temp -> SpO2`). `WearSurfaceFallbackCache` serves bound-profile cached state on read exceptions and is purged on `CACHE_RESET` / epoch switches in `OutboundMutationQueue`. `TodaySummaryTileService` (`setFreshnessIntervalMillis` `1,800,000 ms` within `30..60 min`), `HydrationComplicationService`, and `WeeklyWorkoutsComplicationService` refresh within `<= 2 s` via `AndroidWearSurfaceRefreshDispatcher` on local commits, inbound snapshots, and `CACHE_RESET` events, with zero-mutation deep-link launches (`0` Room/queue writes on tap).

## Data flow

1. User triggers a watch capture (water, vital, note, or completed workout).
2. Watch repository validates via `:core-domain`, persists to watch Room (`WearDatabase`), and enqueues a coalesced UUID envelope in `OutboundMutationQueue` (warning at `800`, hard cap `1,000`).
3. `WearMainActivity` commit trigger invokes `AndroidWearSurfaceRefreshDispatcher` (updating Tile & Complications) and enqueues `WearSyncRetryWorker`.
4. `WearSyncEngine` chunks pending items via `WearPayloadCodec` and delivers them over `play-services-wearable` to `PhoneWearableListenerService`.
5. `PhoneWearSyncProcessor` verifies `watchBindingEpoch` and 30-day gap, deduplicates via `processed_watch_batches`, clamps/quarantines skewed timestamps, merges LWW records into `JournalDatabase` (`PENDING_SYNC`), creates deterministic `#Exercises` entries for completed workouts, records `ACK(batchId)`, triggers `WatchWorkoutHealthConnectWriter`, and requests `SyncWorker`.
6. Watch removes acknowledged rows only upon matching `ACK(batchId)` and triggers `AndroidWearSurfaceRefreshDispatcher` upon any inbound snapshot or `CACHE_RESET`.

## Components

| Component | File | Responsibility |
|---|---|---|
| Shared domain contracts | `core-domain/src/main/kotlin/com/example/healthjournal/core/domain/` | SemVer, units, vital/hydration/note validation, workout helpers, sync rules |
| Wire DTOs & gzip codec | `core-domain/src/main/kotlin/com/example/healthjournal/core/sync/WearPayloadCodec.kt` | Chunking (`<= 500` items), `64 KiB` / `2 MiB` ceilings, bounded gunzip |
| Watch Room & queue | `wear/src/main/java/com/example/healthjournal/wear/sync/OutboundMutationQueue.kt` | UUID coalescing, `800`/`1,000` thresholds, ACK deletion, `CACHE_RESET` |
| Watch sync engine | `wear/src/main/java/com/example/healthjournal/wear/sync/WearSyncEngine.kt` | Reachability, ACK timeout, exponential backoff, snapshot merge |
| Watch capture & workout UI | `wear/src/main/java/com/example/healthjournal/wear/viewmodel/` | Home, Hydration, Vitals, Note, MVI Workout runner |
| Watch Tile & Complications | `wear/src/main/java/com/example/healthjournal/wear/surfaces/` | `TodaySurfaceSummary`, TileService, `SHORT_TEXT`/`RANGED_VALUE` Complications |
| Phone sync processor | `app/src/main/java/com/example/healthjournal/sync/wear/PhoneWearSyncProcessor.kt` | Epoch fence, idempotency, skew clamp/quarantine, LWW merge |
| Phone binding coordinator | `app/src/main/java/com/example/healthjournal/sync/wear/PhoneWearBindingCoordinator.kt` | Profile binding, `CACHE_RESET` pushes, archive/delete/restore hooks |
| Phone HC workout writer | `app/src/main/java/com/example/healthjournal/sync/wear/WatchWorkoutHealthConnectWriter.kt` | Opt-in gated, at-most-once `clientRecordId` Health Connect writes |
| Phone DB migration v24 | `app/src/main/java/com/example/healthjournal/data/local/JournalDatabase.kt` | `processed_watch_batches` & `watch_workout_hc_ledger` tables |
| Phone Companion Settings | `app/src/main/java/com/example/healthjournal/ui/screens/SettingsScreen.kt` | Connection status, bound-profile switcher, disconnected warning, Sync Now |

## Edge cases & failure handling

| Failure mode | Behavior |
|---|---|
| `VERSION_MAJOR/MINOR/PATCH` out of `0..99` or `0.0.0` | Gradle fails configuration immediately in `:app` and `:wear` |
| Watch disconnected / queue reaches `800` or `1,000` | Warning badge at `800`; distinct-UUID writes blocked at `1,000` with zero silent drops; in-place UUID coalescing remains allowed |
| Stale or corrupt `watchBindingEpoch` | Phone rejects batch (`epochRejected = true`, `requiresCacheReset = true`) and sends corrective `CACHE_RESET` + snapshot |
| Offline gap `> 30` calendar days | Phone skips LWW merge and pushes `CACHE_RESET` so pruned tombstones cannot resurrect deleted rows |
| Timestamp skew (`<= +5 min` vs `> +5 min` / `< 2020-01-01`) | Small future clamped to `phoneNow`; out-of-bounds records quarantined individually without aborting valid sibling items |
| `BODY_SENSORS` / `READ_HEART_RATE` denied or unsupported `ExerciseClient` | Live HR falls back to AOSP `Sensor.TYPE_HEART_RATE` when permitted or degrades to `"—"`; timers, sets, rest, and `CalorieEstimator` fallback complete normally |
| Process death mid-workout | Active/paused session rehydrates exact uncompleted set & elapsed seconds from watch Room |
| Duplicate completed-workout delivery | `processed_watch_batches` returns idempotent ACK; `watch_workout_hc_ledger` + `clientRecordId` prevent duplicate HC records |
| Unpaired / never-synced Tile or Complication | Tile displays `"Open phone app"`; Complications render `"—"` with `0` ranged progress |

## Dependencies

- `androidx.wear.compose:compose-material3`, `compose-foundation`, `compose-navigation`
- `com.google.android.gms:play-services-wearable` (`DataClient`, `MessageClient`, `ChannelClient`, `CapabilityClient`)
- `androidx.health:health-services-client` (`ExerciseClient`, optional runtime probing)
- `androidx.wear.tiles:tiles`, `androidx.wear.protolayout:protolayout`, `androidx.wear.watchface:watchface-complications-data-source-ktx`
- `androidx.room:room-runtime`, `androidx.work:work-runtime-ktx`, `androidx.datastore:datastore-preferences`, `com.google.code.gson:gson`

## Cross-references

- `Docs/prd/smartwatch-companion.md` — requirements (`FR-1`–`FR-18`, `AC-1`–`AC-17`).
- `Docs/tests/smartwatch-companion.md` — automated and manual verification mapping.
- [[overview]], [[data-layer]], [[sync-engine]], [[health-connect]], [[ui-layer]], [[unit-tests]], [[instrumented]].

## Sources

- `settings.gradle.kts` — declares `:app`, `:core-domain`, and `:wear` modules.
- `build.gradle.kts` — root Gradle plugin and SonarCloud configuration across modules.
- `version.properties` — single SemVer source shared by phone and watch builds.
- `app/build.gradle.kts` — phone `:core-domain` dependency, `0..99` version validation, and `play-services-wearable`.
- `app/src/main/AndroidManifest.xml` — phone `PhoneWearableListenerService` declaration and security flags.
- `app/src/main/java/com/example/healthjournal/data/local/JournalDatabase.kt` — Room v24 migration for `processed_watch_batches` and `watch_workout_hc_ledger`.
- `app/src/main/java/com/example/healthjournal/data/ProfileRepository.kt` — profile lifecycle hook notifying watch binding epoch coordinator.
- `app/src/main/java/com/example/healthjournal/sync/SyncWorker.kt` — remote profile deletion watch-binding epoch fence hook.
- `app/src/main/java/com/example/healthjournal/sync/RestoreWorker.kt` — post-restore watch-binding epoch advance hook.
- `app/src/main/java/com/example/healthjournal/health/HealthConnectWorkoutDataSource.kt` — optional `clientRecordId` idempotent Health Connect workout writes (`WatchWorkoutHealthConnectWriter` in `sync/wear/`).
- `app/src/main/java/com/example/healthjournal/ui/screens/SettingsScreen.kt` — Smartwatch Companion settings card and bound-profile switcher.
- `.github/workflows/ci.yml` — multi-module path filters and CI verification command covering `:core-domain` and `:wear`.
