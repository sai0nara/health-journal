# ViewModel Layer

> The MVVM state holders: each feature's ViewModel exposes `StateFlow` state and orchestrates calls into the data layer.

Last updated: 2026-12-05

## What lives here

The `viewmodel` package holds the architecture's business-logic layer. Each ViewModel
owns the UI state for a screen (or feature), exposes it as a `StateFlow`, and turns
user intents into calls against repositories in [[data-layer]] or helpers from
[[domain-media]] and the [[export-restore]] feature.

Per the project convention, ViewModels never render UI and screens never call the
data layer directly — ViewModels are the only path between the two.

## Key components

- `TodayDashboardViewModel` — aggregates active-profile vitals slides in canonical cardiovascular-first order, rolling 7-day workout progress against `GoalsRepository.workoutWeeklyTarget`, weight sparkline and weekly delta, today's Eat Diary calories/macros/water summary (`TodayNutritionCardState`), recent workout presets, quick water / wall-clock meal slot helpers, direct standalone vital logging (`logVital`), and the 5-item Recent Activity timeline (including `TodayActivityCategory.NUTRITION`) into `TodayDashboardUiState`.
- `VitalsViewModel` — drives `VitalsScreen` trend points, time-window decimation, summary stats, standalone vital logging (`logVital`), and non-destructive category-scoped deletion (`deleteVital` clears only the active tab's columns when prose, attachments, or other vitals remain, soft-deleting only empty standalone rows) with 5-second Undo restoration.
- `EatDiaryViewModel` — drives Eat Diary daily calorie/macro/water aggregation, 4 meal slots, rapid double-tap guards, `5 s` Undo deletion timers with deferred sandboxed meal photo cleanup, debounced online food search, and barcode lookup states.
- `JournalViewModel` — the journal feed and entry editing flows, plus the
  Drive-sync state mapped from WorkManager progress: status text, the
  manual-sync spinner gate, and an auth-required flag the Settings screen
  turns into an in-place re-authorize action. It also owns manual-vitals writes
  (`updateVitals`, category-scoped `updateVitalCategory` partial patching with `#Health` tag hygiene, and the create/update vitals fields), marking the entry
  pending sync while preserving its text, tags, media, and archive state.
- `BodyMeasurementViewModel` / `BodyAnalyticsViewModel` — measurement capture and
  the weight/trend analytics the measurements screens render.
- `PersonalCardViewModel` — the personal-card feature.
- `ProfileViewModel` — profile lifecycle intents and `ProfileUiState`: the active
  profile, active/archived lists, busy/error state, and suspend actions returning
  `Result` so screens render typed errors. It delegates all invariants to
  `ProfileRepository`; it does not own persistence.
- `PresetViewModel` — the routine library/editor: draft validation, load/save/delete,
  the optional warm-up fields (`warmupEnabled`, name, duration), and an `isSaving`
  flag that keeps the profile switcher disabled until the write completes.
- `WorkoutViewModel` — the workout hub and session state machine: countdown, active
  timer, routine set matrix, finish prompt, crash recovery, journaling, and the
  optional routine warm-up. A warm-up is copied from the preset at start, runs
  after the countdown, and records planned/actual elapsed time plus a
  `COMPLETED`/`SKIPPED` outcome. Skip, Finish, and recovery mark it skipped; Pause
  is blocked while it runs. It is never a strength set, so it contributes no
  tonnage, PR input, finish-prompt trigger, or Health Connect record. The
  persisted history line is produced through an injected
  `WarmupHistoryFormatter`, so it follows the device locale at finish time.
- The export/restore feature adds its own ViewModels (export and restore), which the
  [[export-restore]] page describes.
- Journal writes carry the profile captured when the form opened, not whichever
  profile is active at save time: `JournalViewModel.addEntry`/`updateEntry` take an
  explicit `profileId`, and an update whose entry owner differs is rejected.
  `JournalViewModel.syncHealthData` also accepts an explicit `targetProfileId` so
  a Health Connect import stays bound to the profile confirmed when the dialog
  opened. The personal-card editor, measurement sheet, workout session, and preset
  editor likewise capture their target `profileId` when editing or a session starts.

## Cross-references

- [[ui-layer]] — the screens that consume this state.
- [[data-layer]] — the repositories these ViewModels drive.
- [[unit-tests]] — ViewModel logic is covered by the JVM unit stack.

## Sources

- `app/src/main/java/com/example/healthjournal/viewmodel/TodayDashboardViewModel.kt` — Today dashboard state aggregation across vitals, workouts, measurements, nutrition/water, goals, presets, direct `logVital`, and recent activity.
- `app/src/main/java/com/example/healthjournal/viewmodel/VitalsViewModel.kt` — vitals trends state pipeline, `VitalMetricTab` order, standalone logging, and non-destructive deletion + Undo.
- `app/src/main/java/com/example/healthjournal/viewmodel/EatDiaryViewModel.kt` — Eat Diary screen state, Undo timers, online search debounce, and barcode lookup state machine.
- `app/src/main/java/com/example/healthjournal/viewmodel/JournalViewModel.kt` — journal feed state, explicit-profile writes, and Health Connect target capture.
- `app/src/main/java/com/example/healthjournal/viewmodel/BodyMeasurementViewModel.kt` — measurement capture state and explicit-profile writes.
- `app/src/main/java/com/example/healthjournal/viewmodel/BodyAnalyticsViewModel.kt` — profile-scoped measurement trends and goal analytics.
- `app/src/main/java/com/example/healthjournal/viewmodel/PersonalCardViewModel.kt` — profile-scoped personal card state and editor drafts.
- `app/src/main/java/com/example/healthjournal/viewmodel/ProfileViewModel.kt` — profile switcher and Manage Profiles state.
- `app/src/main/java/com/example/healthjournal/viewmodel/PresetViewModel.kt` — routine preset editor state.
- `app/src/main/java/com/example/healthjournal/viewmodel/WorkoutViewModel.kt` — workout session and warm-up state machine.
- `app/src/main/java/com/example/healthjournal/domain/WarmupHistoryFormatter.kt` — formatter seam for the persisted warm-up history line.

Back to [[overview]]
