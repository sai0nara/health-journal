# Specification: Wear OS Smartwatch Companion

Implements `Docs/prd/smartwatch-companion.md` (`Status: PLANNED (PRD Ready)`).

## Overview

Build a vendor-neutral Wear OS 3.0+ companion application (`:wear`) backed by a shared pure-Kotlin domain module (`:core-domain`) that integrates seamlessly with the existing Android phone app (`:app`). Users can glance at daily progress, run guided/standalone workouts with optional live sensors, log hydration with 1-tap undo, record single-category manual vitals, capture voice/text journal notes with category tags, and sync bidirectionally offline-first with the phone over Google Play Services Wearable Data Layer API.

## Vendor-Neutral Mandate

- **Zero OEM Exclusivity:** Target any Android smartwatch running Wear OS 3.0+ (`minSdk = 30`, `targetSdk = 35`, `compileSdk = 35`).
- **No Samsung / Galaxy SDKs:** Zero references to Samsung Health, One UI Watch, Galaxy-only rotary APIs, or vendor-specific `<uses-feature>` filters.
- **Viewport & Input Parity:** Support circular and rectangular viewports `192..480 dp` per axis, aspect ratio `1.0f..1.35f`, `240 dp` centered horizontal content cap above `240 dp`, `>= 48x48 dp` minimum touch targets, and standard Compose `Modifier.onRotaryScrollEvent` with `24 dp` detent stepping.

## Module Topology

- **`:app`** — Existing phone application; sole owner of Google Drive sync (`SyncWorker.kt`), backup/restore (`RestoreWorker.kt`), PDF/ZIP export, preset authoring, multi-profile management, `watchBindingEpoch` authority, Health Connect reads/writes, and watch-workout Health Connect deduplication ledger.
- **`:wear`** — New Wear OS 3.0+ Android application module (`applicationId = "com.example.healthjournal"`, `versionCode = 20_000_000 + baseVersionCode`, `com.google.android.wearable.standalone = false`).
- **`:core-domain`** — Pure Kotlin/JVM library module housing shared version math, unit conversion, vital/hydration validation, calorie estimation, tag canonicalization, note formatting, workout helpers, sync DTO contracts, clock-skew bounds, deterministic LWW merge, and outbound queue coalescing/cap rules. Existing tracked `:app` domain files remain in place and delegate to `:core-domain` where shared to preserve compatibility and `wiki/lint.py` citation integrity.

## Functional Requirements Summary (`FR-1`–`FR-18`)

- **FR-1 (Vendor-Neutral Platform Baseline):** `minSdk = 30`, `targetSdk = 35`, `192..480 dp` viewports, `1.0f..1.35f` aspect ratio, `240 dp` cap, zero Samsung/OEM SDKs or vendor `<uses-feature>` restrictions.
- **FR-2 (Shared Identity & Multi-APK `versionCode`):** Shared `applicationId = "com.example.healthjournal"` and `version.properties` with `VERSION_MAJOR`, `VERSION_MINOR`, `VERSION_PATCH` each in `0..99` (`baseVersionCode in 1..999_999`); `:wear` sets `versionCode = 20_000_000 + baseVersionCode` (`20_000_001..20_999_999`).
- **FR-3 (Shared `:core-domain` Module):** Pure-Kotlin validation, conversion, estimation, formatting, and sync contract logic consumed identically by `:app` and `:wear`.
- **FR-4 (Single Bound Profile & `watchBindingEpoch` Fence):** Monotonic `watchBindingEpoch: Long` (`>= 1L`, guarded `< Long.MAX_VALUE`), stale/corrupt batch rejection with corrective `CACHE_RESET`, manual switch warning/force-switch, deletion/archive/restore fallback to `SELF_PROFILE_ID` (or earliest active profile / `ensureSelfProfile()`).
- **FR-5 (Watch Home Dashboard):** Bound profile pill, sync/queue status indicator, daily hydration & weekly workout summary, and 4 navigation chips (`Workouts`, `Water`, `Vitals`, `Note`).
- **FR-6 (Workout Execution):** Cached `WorkoutPreset` + 10 standalone workout categories, warm-up countdown, ordered set progression, weight/rep editing, rest countdown, crash/reboot Room recovery.
- **FR-7 (Optional Live Sensors):** Wear Health Services `ExerciseClient` capability probing; `BODY_SENSORS` denial or unsupported sensor degrades cleanly to `"—"` + `CalorieEstimator` fallback.
- **FR-8 (Device-Local Active Workouts & Lossless Completion Sync):** `ACTIVE`/`PAUSED` sessions stay local; `DISCARDED` deletes locally; `COMPLETED` sessions carry UUID `session_id` and merge losslessly.
- **FR-9 (Hydration Logging & Tombstone Undo):** Daily ring vs target, `+250 ml` (`+8 fl oz` imperial), validated custom picker, `Undo Last` tombstone setting `deletedAt`.
- **FR-10 (Manual Vitals Capture):** 5 canonical categories with deterministic clinical defaults, BP step 3 `"Skip HR"` default behind `"Log HR"`, canonical-metric `#Health` `JournalEntry` persistence.
- **FR-11 (Voice & Text Journal Notes):** `RecognizerIntent` / `RemoteInput`, trim + blank reject, `2,000`-char cap (`1,800` live counter), UTF-8 preserving HTML escaping, `\n` -> `<br>`, 4 fixed category tags (`ILLNESS`, `CHECKUP`, `DOCTOR`, `EXERCISES`).
- **FR-12 (Today Tile & Complications):** 1 `TileService` + 2 `ComplicationDataSourceService` providers (`Hydration`, `Weekly Workouts`; `RANGED_VALUE` + `SHORT_TEXT`), `<= 2 s` refresh on local writes.
- **FR-13 (Bidirectional Wearable Data Layer Sync):** `<= 64 KiB` uncompressed DataClient/MessageClient, `> 64 KiB..2 MiB` gzip ChannelClient (`<= 500` items/batch), `15 s` ACK timeout, WorkManager backoff (`30 s` initial, `2.0x`, `900 s` cap), LWW tie-break (tombstone wins exact-ms tie; phone wins live-vs-live tie; `30-day` tombstone window -> `CACHE_RESET`), `processed_watch_batches` idempotency (`500` rows / `30 days`).
- **FR-14 (Single-Producer Health Connect Policy):** Phone remains sole Health Connect reader/writer; watch workouts write at-most-once using `clientRecordId = "hj_workout_${session_id}"` and deterministic entry UUID `"workout_entry_${session_id}"`.
- **FR-15 (Phone Companion Settings):** `"Smartwatch Companion"` section in `SettingsScreen.kt` (status, paired node, bound profile selector, last sync time, `"Sync Watch Now"`).
- **FR-16 (Localization, Unit Parity & OLED Palette):** EN/RU `100%` key parity (`ru-*` -> `values-ru`, others -> `values` with RTL mirroring), synchronous DataStore unit parity, `#000000` AMOLED dark palette, TalkBack descriptions, `>= 48x48 dp` targets, `24 dp` rotary detent.
- **FR-17 (Time Zone & Clock-Skew Handling):** Capture-time watch `ZoneId.systemDefault()` `localDate`; phone validates `[1_577_836_800_000L, phoneNow + 300_000L]`, clamping `(phoneNow, phoneNow + 300_000L]` and quarantining out-of-bounds records per record while returning `ACK(batchId)`.
- **FR-18 (Queue Coalescing & Saturation Guard):** Coalesce by entity UUID, warn at `>= 800`, hard-block new distinct-UUID writes at `1,000` (while allowing in-place coalescing updates/tombstones for already-queued UUIDs).

## Non-Functional Requirements

- Local watch Room persistence `<= 150 ms`.
- Connected phone-watch sync convergence `<= 5 s`.
- Tile / Complication refresh after local write `<= 2 s`.
- Code coverage `> 80%` JaCoCo instruction/line coverage on JVM unit tests for new modules.
- WCAG AA contrast on `#000000` OLED dark surfaces.

## Acceptance Criteria (`AC-1`–`AC-16`)

Mapped directly from `Docs/prd/smartwatch-companion.md` (`AC-1`–`AC-16`) and verified by QA Area 1 (`TC-001`–`TC-068` under `qa-artifacts/2026-12-23-smartwatch-companion/`) plus sibling Area 2 and Area 3 suites created in Phases 3–4.

## Out of Scope

- Samsung Health / One UI Watch / Galaxy-exclusive SDKs or hardware integrations.
- Direct watch-to-Google-Drive sync or backup/restore execution on `:wear`.
- Authoring/editing `WorkoutPreset` definitions on `:wear`.
- Multi-profile simultaneous caching on `:wear`.
- Automated git commits/tags or Play Store publishing automation.
