# Vitals & Trends — Product Requirements

> Dedicated vitals hub to monitor blood pressure, blood glucose, heart rate, body temperature, and oxygen saturation with interactive trend charts, time-range statistics, and clinical reference bands.

Last updated: 2026-12-04

## Overview

Health Journal currently records five editable vitals (systolic/diastolic blood pressure, heart rate, blood glucose, body temperature, and SpO2) as optional columns on journal entries (`app/src/main/java/com/example/healthjournal/data/local/JournalEntry.kt`). Users can log these vitals from the History card or the Add/Edit Entry screen (`Docs/prd/manual-vitals.md`). However, there is no centralized dashboard to visualize chronological trends, observe fluctuations across weeks or months, evaluate clinical ranges, or inspect summary statistics (averages, min/max).

This feature introduces a dedicated `"vitals"` destination accessible from the main page dashboard (`Docs/prd/main-page-tiles.md`). It aggregates historical vitals across all journal records for the active profile, plots auto-scaled trend charts across selectable time windows (7D, 30D, 90D, 1Y, All), displays key stats (latest reading, period mean, min/max range), and provides a bottom sheet to log vitals directly without requiring a text entry.

## Grooming Decisions (G1–G7, V1–V3)

All grooming findings from the Definition-of-Ready review are recorded here with their resolution and cited across the requirements below:

- **G1 (Major): Data source & persistence layer.** Rather than introducing a redundant Room table, the vitals hub queries existing `journal_entries` where vital columns are non-null (`(systolic IS NOT NULL AND diastolic IS NOT NULL) OR bloodGlucose IS NOT NULL OR heartRate IS NOT NULL OR bodyTemperature IS NOT NULL OR spo2 IS NOT NULL`). Logging from the vitals hub creates a journal entry stamped with the active profile ID, current timestamp, and null content text. This ensures instant availability of all historical data, zero database migration risk, and automatic cloud sync (`Docs/prd/drive-sync.md`) and backup compatibility (`Docs/prd/restore-from-backup.md`).
- **G2 (Major): Scope of vitals parameters.** Exactly five vitals parameters are charted in canonical cardiovascular-first order:
  1. Blood Pressure (systolic / diastolic in mmHg, plus optional pulse in bpm)
  2. Heart Rate (bpm)
  3. Blood Glucose (mmol/L or mg/dL per `Docs/prd/unit-conversion.md`)
  4. Body Temperature (°C or °F per `Docs/prd/unit-conversion.md`)
  5. Oxygen Saturation (SpO2 in %)
  Sleep duration (hours) from Health Connect remains accessible as a supplemental read-only reference.
- **G3 (Major): Trend aggregation & point decimation.** For 7D and 30D windows, all individual readings are plotted at their exact timestamps. For 90D, 1Y, and All windows, multiple readings taken on the same calendar day are averaged into a daily mean point to preserve rendering performance, with the interactive scrubber tooltip revealing the day's min/max range and sample count.
- **G4 (Minor): Clinical reference bands.** Charts display standardized, subtle horizontal reference guideline bands based on medical consensus (e.g. Normal Blood Pressure <120/<80 mmHg, Normal Fasting Glucose 3.9–5.6 mmol/L / 70–99 mg/dL, Normal Resting HR 60–100 bpm, Normal SpO2 ≥95%, Normal Temperature 36.1–37.2 °C / 97.0–99.0 °F).
- **G5 (Minor): Navigation entry points.** A new `"Vitals"` tile is added to `MainScreen` (`route = "vitals"`). Additionally, tapping any vital chip on the History feed or the quick-add sheet provides a "View Trends" shortcut to the corresponding vital tab.
- **G6 (Minor): Multi-profile isolation.** All vitals queries, statistics, and charts strictly observe `ProfileRepository.activeProfileIdFlow`, instantly refreshing when switching sibling profiles (`Docs/prd/profiles-for-siblings.md`).
- **G7 (Minor): Deletion lifecycle & undo.** Individual vitals records can be deleted from the chronological list; deletion soft-deletes the underlying journal record or clears its vital columns, accompanied by a 5-second Snackbar with an Undo action.
- **V1: "Separate screen"** replaced with: Top-level composable `VitalsScreen` at route `"vitals"`, featuring `ProfileSwitcher`, metric tab selector, period chips (7D, 30D, 90D, 1Y, All), interactive Canvas trend chart, summary statistics card, and chronological log list.
- **V2: "Others vitals"** replaced with: The 5 discrete parameters validated in `app/src/main/java/com/example/healthjournal/domain/ValidateVitals.kt`.
- **V3: "With trends"** replaced with: Custom Compose Canvas auto-scaled line/band chart with touch scrubber tooltips, period averages, min/max extremes, and clinical reference threshold lines.

### Grooming Decisions — Separate Vital Logging & Auto-Focus (G8–G15, V4–V7)

- **G8 (Resolved — Sheet-wide single-category logging scope):** Separate per-vital logging applies to all vitals bottom sheets (`VitalLogSheet` on `VitalsScreen` and Today `+ Log`, plus `VitalsEntrySheet` on `HistoryScreen` cards; see `Docs/prd/manual-vitals.md` and `Docs/prd/today-dashboard.md`), while keeping the inline `Health metrics` section on `AddEntryScreen` unchanged.
- **G9 (Resolved — Active-tab preselection & in-sheet category chips):** Tapping `+` (`vitals_fab_log`) or `Log your first reading` (`vitals_empty_cta`) on `VitalsScreen` opens `VitalLogSheet` preselected to `state.selectedMetric`, with a 5-chip category selector (`Blood Pressure`, `Heart Rate`, `Blood Glucose`, `Body Temperature`, `SpO2`) inside the sheet to switch categories.
- **G10 (Resolved — Blood Pressure + optional Heart Rate pairing rule):** Only `Blood Pressure` mode allows two vital metrics in one submission: `Systolic` (required), `Diastolic` (required), and `Heart Rate` (optional). `Heart Rate` (standalone), `Blood Glucose`, `Body Temperature`, and `SpO2` modes each render and submit only their single respective field, saving all unselected vital columns as `null`.
- **G11 (Resolved — First-field cursor, `TextFieldValue` selection & Compose sheet focus timing):** Auto-focus applies to vital-logging sheets (`VitalLogSheet` and `VitalsEntrySheet`) inside `LaunchedEffect(sheetState.currentValue, selectedCategory)` only after `sheetState.currentValue == SheetValue.Expanded` and one composition frame (`withFrameNanos`), preventing dropped focus during `ModalBottomSheet` window attachment. `FocusRequester` focuses the first visible `OutlinedTextField` (`Systolic` for `Blood Pressure`; the sole field for the other 4 categories), backed by `TextFieldValue` initialized with `selection = TextRange(text.length)` (`0` when empty, end-of-text when prefilled), and invokes `SoftwareKeyboardController.show()` unless `AccessibilityManager.isTouchExplorationEnabled` is `true`. `ImeAction` order in `Blood Pressure` mode uses three `FocusRequester` nodes: `Systolic` (`Next`) -> `Diastolic` (`Next`) -> `Heart Rate` (`Done` submits when valid, else hides IME); all single-field modes use `ImeAction.Done` (submits when valid).
- **G12 (Resolved — Non-destructive column-clear vs. orphan-row soft-delete):** Deleting a history row on `VitalsScreen` (`VitalsViewModel.deleteVital`) never destroys user-authored journal content or unrelated vitals:
  1. Clear only the active tab's vital column(s): `bp_systolic = null, bp_diastolic = null` on `Blood Pressure` (preserving any `heart_rate_avg` so pulse history on the `Heart Rate` tab survives unless deleted there); `heart_rate_avg = null` on `Heart Rate`; `blood_glucose_mmol = null` on `Blood Glucose`; `body_temperature_c = null` on `Body Temperature`; `spo2_percent = null` on `SpO2`.
  2. If the mutated `JournalEntry` now has zero remaining vitals (`!hasEditableVitals() && sleep_hours == null`), zero photos/attachments, and is a standalone vitals placeholder (`description.isBlank() || description == EntryKindTag.VITALS_DESCRIPTION`), soft-delete the `JournalEntry` row (`JournalRepository.delete`). Otherwise, persist the cleared-column copy via `JournalRepository.insert` (`isSynced = false`, `syncStatus = "PENDING_SYNC"`, `lastModified = clock()`).
  3. Undo (5-second Snackbar) snapshots the pre-mutation `JournalEntry` and restores it verbatim via `JournalRepository.insert` for both column-clear updates and row soft-deletes.
- **G13 (Resolved — Date + Time picker granularity in `VitalLogSheet`):** Because separate vitals (morning/evening Blood Pressure, pre-/post-prandial Blood Glucose) are logged multiple times per calendar day, `VitalLogSheet` exposes both a `DatePickerDialog` (`EEE, d MMM yyyy`) and a locale-aware `TimePicker` (`24h` / `12h` via `DateFormat.is24HourFormat`), defaulting to `clock()`. Changing the calendar date preserves the selected local `LocalTime` rather than resetting to midnight; combined timestamps `> clock() + 60_000 ms` block Save with `error_date_in_future`. Neither picker steals initial focus on sheet open.
- **G14 (Resolved — Per-category draft retention vs. single-category commit):** While `VitalLogSheet` remains open, `rememberSaveable` retains typed text per category so an accidental chip tap is reversible without retyping; however, `ValidateVitals` validation gating and `Save` serialization inspect and emit **only** the active category's field(s), setting all 4 inactive categories to `null`.
- **G15 (Resolved — Sync conflict atomicity on `JournalEntry`):** Drive sync continues to merge at `JournalEntry` granularity via `lastModified` (`SyncMerge`); every standalone vital log creates a distinct `UUID` `JournalEntry`, so logging `Blood Pressure` at 08:00 and `Blood Glucose` at 08:02 produces two independent rows that never collide during offline multi-device sync.
- **V4: "blood pressure, Hearth rate, Blood glucose and so one"** replaced with: The exact 5 editable vital categories (`Blood Pressure`, `Heart Rate`, `Blood Glucose`, `Body Temperature`, `SpO2`); `Sleep` remains read-only from Health Connect.
- **V5: "Only Blood pressure and Hearth rate could be done at once"** replaced with: `Blood Pressure` mode exposes `Systolic` (required), `Diastolic` (required), and `Heart Rate` (optional) in one form; each of the remaining 4 categories exposes exactly 1 required input field and sets all other vital columns to `null` on save.
- **V6: "on opening screen"** replaced with: When `VitalLogSheet` or `VitalsEntrySheet` transitions to `SheetValue.Expanded` (and when switching the active category chip inside the sheet).
- **V7: "place curson on first field"** replaced with: Programmatic `FocusRequester.requestFocus()` after `SheetValue.Expanded` + 1 frame on the first visible `OutlinedTextField`, `TextFieldValue` selection at `TextRange(value.length)` (`0` when empty), and `SoftwareKeyboardController.show()` with `KeyboardType.Decimal` or `KeyboardType.Number`.

## Goals / Non-goals

**Goals**

- Provide a dedicated Vitals dashboard reachable in one tap from the main page dashboard (`Docs/prd/main-page-tiles.md`).
- Render auto-scaled, high-performance Canvas trend charts for Blood Pressure (dual systolic/diastolic curves), Blood Glucose, Heart Rate, Body Temperature, and SpO2.
- Support selectable time windows: 7 Days (`7D`), 30 Days (`30D`), 90 Days (`90D`), 1 Year (`1Y`), and All Time (`All`).
- Display a summary statistics card per metric showing latest reading, period average, min/max values, and clinical category status.
- Allow direct logging of vitals via a bottom sheet without requiring note text or photo attachments.
- Full unit conversion support for glucose (mmol/L ↔ mg/dL) and temperature (°C ↔ °F) per `Docs/prd/unit-conversion.md`.
- Strict multi-profile separation per `Docs/prd/profiles-for-siblings.md`.

**Non-goals**

- Continuous CGM / Bluetooth medical device streaming (all manual or Health Connect pull).
- AI diagnostic interpretations or medical advice warnings.
- Custom user-defined medical threshold lines (v1 uses standard clinical reference bands).
- Modifying Room database tables or sync payload schemas (v1 reuses `journal_entries`).

## User Stories

- As a user monitoring hypertension, I want a dedicated screen to view my systolic and diastolic blood pressure over the past 30 and 90 days so I can see if lifestyle changes are lowering my pressure.
- As a diabetic user, I want to track blood glucose trends in mg/dL or mmol/L with clear indicators of fasting normal ranges so I can share my readings with my endocrinologist.
- As a user managing asthma or recovery, I want to review my resting heart rate and SpO2 trends over time.
- As a parent caring for sibling profiles, I want to switch profiles and immediately inspect my child's temperature and vitals history independently of my own.
- As a user on the main dashboard, I want a "Vitals" tile so I can jump directly to my vitals without scrolling through the journal feed.
- As a user logging a reading with a blood pressure cuff, I want to enter Systolic, Diastolic, and optional Heart Rate on one screen without scrolling past unrelated Glucose, Temperature, and SpO2 fields.
- As a user logging Blood Glucose, standalone Heart Rate, Body Temperature, or SpO2, I want a focused single-field form with the cursor and numeric keyboard already active in that field as soon as the sheet opens so I can type immediately.

## Functional Requirements

- **FR-1:** The main dashboard (`MainScreen`) displays Vitals navigation that routes to `"vitals"` (`G5`).
- **FR-2:** The top bar of `VitalsScreen` includes the screen title, back navigation arrow, and the standard `ProfileSwitcher` dropdown (`G6`).
- **FR-3 (Updated — Planned):** A scrollable tab row allows switching between the five vital parameters in canonical order: `Blood Pressure`, `Heart Rate`, `Blood Glucose`, `Body Temperature`, and `SpO2` (`G2`).
- **FR-4:** A time-range filter row provides five toggle chips: `7D`, `30D`, `90D`, `1Y`, and `All` (`G3`). The default selection is `30D`.
- **FR-5:** Above the chart, a summary metrics card displays:
  - Latest reading value with relative/formatted timestamp and clinical status badge.
  - Period average (mean of all readings in the selected window).
  - Minimum and Maximum readings within the window.
- **FR-6:** The trend chart is rendered via Compose Canvas:
  - For `Blood Pressure`, two distinct colored lines are plotted: Systolic (coral/red) and Diastolic (teal/blue).
  - For single-value vitals, a primary brand curve with filled area gradient or datapoint dots is rendered.
  - Horizontal dashed reference lines/bands represent normal clinical healthy thresholds (`G4`).
  - Dragging or tapping along the chart activates a vertical cursor with a tooltip popup showing exact timestamp and recorded value(s), accompanied by haptic feedback.
- **FR-7 (Updated — Planned):** Below the chart, a chronological history list displays all readings within the selected window with timestamp, formatted values with active units, and a delete action (`G7`, `G12`). Deleting clears only the active tab's vital column(s) and updates the `JournalEntry` (`PENDING_SYNC`) whenever user note text, attachments, or any other vitals remain on that row (e.g., deleting from `Heart Rate` preserves `bp_systolic`/`bp_diastolic`, and deleting from `Blood Pressure` preserves `heart_rate_avg` or journal prose); it soft-deletes the `JournalEntry` row only when zero vitals, zero attachments, and no user note text remain (`G12`). A 5-second Undo Snackbar restores the exact pre-mutation `JournalEntry` (`G12`).
- **FR-8 (Updated — Planned):** Tapping `+` (`vitals_fab_log`) or `Log your first reading` (`vitals_empty_cta`) opens `VitalLogSheet` scoped to a single vital category at a time (`G8`, `G9`):
  - The sheet preselects `state.selectedMetric` (`Blood Pressure`, `Heart Rate`, `Blood Glucose`, `Body Temperature`, or `SpO2`), renders a dynamic localized header (`Log <Category>`), and renders a 5-chip category selector row in that canonical order allowing the user to switch the active category in place (`G9`).
  - Date and Time controls (`DatePickerDialog` + locale-aware `TimePicker`) default to `clock()`, preserve the chosen time-of-day across date changes, and block timestamps more than `60_000 ms` in the future (`G13`).
  - In `Blood Pressure` category, the sheet renders exactly three fields in order: `Systolic` (`mmHg`, required), `Diastolic` (`mmHg`, required), and `Heart Rate` (`bpm`, optional) (`G10`).
  - In `Heart Rate`, `Blood Glucose`, `Body Temperature`, and `SpO2` categories, the sheet renders only that category's single required input field; all other vital fields are hidden (`G10`).
  - Per-category draft text is retained in `rememberSaveable` while the sheet is open, while validation and Save inspect and write strictly the active category's column(s) (`null` for all 4 inactive categories) onto a new `UUID` `JournalEntry` (`G10`, `G14`, `G15`).
- **FR-8a (Planned — First-field cursor & IME auto-focus):** Once `VitalLogSheet` reaches `SheetValue.Expanded` (+ 1 frame) — and whenever the user selects a different category chip — `FocusRequester` focuses the first visible `OutlinedTextField` (`Systolic` in `Blood Pressure` mode; the sole field in the other 4 modes, backed by `TextFieldValue` with cursor at `TextRange(text.length)`), and `SoftwareKeyboardController.show()` opens the numeric/decimal keyboard unless `AccessibilityManager.isTouchExplorationEnabled` is `true` (`G11`). Keyboard action progression is `ImeAction.Next` (`Systolic` -> `Diastolic` -> `Heart Rate`) with `ImeAction.Done` on `Heart Rate` in `Blood Pressure` mode, and `ImeAction.Done` on the sole field in the other 4 modes (`G11`).
- **FR-9:** Saving from `VitalLogSheet` persists a new `JournalEntry` (`description = EntryKindTag.VITALS_DESCRIPTION`, `#Health` tag) to `JournalRepository` with the active profile ID and marks it pending sync (`G1`, `G15`).
- **FR-10:** Blood glucose and body temperature display in the active unit system selected in `Settings` (`mmol/L` vs `mg/dL`, `°C` vs `°F`), with storage strictly canonical metric per `Docs/prd/unit-conversion.md`.
- **FR-11:** If no vitals are logged in the selected window, the screen renders an empty state illustration with an action button `Log your first reading`.

## Non-functional Requirements

- **Performance:** Chart rendering and time-window filtering must calculate on the Default coroutine dispatcher and render within 16 ms (60 fps) without UI jank.
- **Offline First:** All queries execute against local Room database; zero network calls required for rendering or logging.
- **Data Integrity:** Pure validation via `app/src/main/java/com/example/healthjournal/domain/ValidateVitals.kt` prevents malformed inputs before database insertion.
- **Accessibility:** All tabs, filter chips, chart summary metrics, and history items must have complete TalkBack semantics and content descriptions.
- **Theme Consistency:** Colors for blood pressure, glucose, and chart lines must use semantic tokens from `app/src/main/java/com/example/healthjournal/ui/theme/Color.kt` supporting both Light and Dark themes.

## Acceptance Criteria

- **AC-1:** Tapping the "Vitals" tile on `MainScreen` navigates to `"vitals"`, displaying the active profile's vitals.
- **AC-2:** Switching between metric tabs (`Blood Pressure`, `Blood Glucose`, etc.) smoothly updates the chart, summary card, and history list for the selected metric.
- **AC-3:** Changing the time filter (`7D`, `30D`, `90D`, `1Y`, `All`) filters readings and recalculates period average, min, and max accurately.
- **AC-4:** For Blood Pressure, both systolic and diastolic values appear on the chart with distinct colors, and the summary card displays both averages (e.g. `118/76 mmHg`).
- **AC-5:** Switching unit system in Settings between Metric and Imperial updates Glucose (`mmol/L` ↔ `mg/dL`) and Temperature (`°C` ↔ `°F`) values, bounds, chart axis labels, and statistics without loss of precision.
- **AC-6 (Updated — Planned):** Given `VitalsScreen` has any metric tab selected, when the user taps `+` (`vitals_fab_log`) or `Log your first reading` (`vitals_empty_cta`), then `VitalLogSheet` opens preselected to that tab, places focus and the cursor in the first visible field with the numeric/decimal keyboard open, and enables Save only when that category's required field(s) are valid (`Systolic` + `Diastolic` with optional `Heart Rate` for `Blood Pressure`; the single field for `Heart Rate`, `Blood Glucose`, `Body Temperature`, or `SpO2`).
- **AC-6a (Planned):** Given `VitalLogSheet` is open in `Blood Pressure` mode, when the user enters valid `Systolic` (`120`), `Diastolic` (`80`), and optional `Heart Rate` (`65`) (or leaves `Heart Rate` blank) and taps Save, then one `JournalEntry` is persisted with those values and `null` for `blood_glucose_mmol`, `body_temperature_c`, and `spo2_percent`, marked pending cloud sync; no UI path in `VitalLogSheet` allows submitting any other combination of two vital categories at once.
- **AC-6b (Planned):** Given `VitalLogSheet` is open, when the user taps another category chip (e.g. `Blood Glucose`), then only the `Blood Glucose` field is rendered, focus and cursor move immediately to `Blood Glucose`, and tapping Save writes only `blood_glucose_mmol` (`null` for BP, HR, Temperature, and SpO2).
- **AC-7 (Updated — Planned):** Deleting a reading from the history list removes it from the active tab's chart and list by clearing only that tab's column(s) when note text, attachments, or other vitals exist on the `JournalEntry`, or soft-deleting the standalone vitals `JournalEntry` when none remain (`G12`); tapping Undo within 5 seconds restores the exact pre-mutation `JournalEntry`.
- **AC-8:** Switching profiles via `ProfileSwitcher` updates the vitals view to the newly selected profile without leaking data from other profiles.
- **AC-9:** An empty state with call-to-action is displayed when no data exists for the selected metric and window.

## Out of Scope

- Direct Bluetooth pairing with pulse oximeters, blood pressure cuffs, or glucometers.
- Automated medical diagnostic alerts or clinical condition classification.
- Exporting dedicated standalone vitals CSV/PDF reports (covered in general PDF/backup export).
- Custom user-defined goal lines on vitals charts (deferred to a follow-up feature).

## Cross-references

- `Docs/prd/manual-vitals.md` — requirements for the underlying vitals data model and validation.
- `Docs/prd/unit-conversion.md` — unit system conversions for glucose and temperature.
- `Docs/prd/profiles-for-siblings.md` — profile-scoping requirements.
- `Docs/prd/main-page-tiles.md` — main screen tile dashboard.
- `Docs/prd/drive-sync.md` — cloud synchronization of entries.

## Sources

- `app/src/main/java/com/example/healthjournal/data/local/JournalEntry.kt` — database entity storing vitals columns.
- `app/src/main/java/com/example/healthjournal/domain/ValidateVitals.kt` — validation rules and bounds for vitals inputs.
- `app/src/main/java/com/example/healthjournal/data/local/UnitConverter.kt` — metric/imperial conversion logic.
- `app/src/main/java/com/example/healthjournal/data/JournalRepository.kt` — repository providing journal and vitals data access.
- `app/src/main/java/com/example/healthjournal/ui/screens/MainScreen.kt` — dashboard hosting the navigation tile and Quick-Log vitals trigger.
- `app/src/main/java/com/example/healthjournal/ui/screens/VitalsScreen.kt` — vitals trends screen and `+` FAB sheet host.
- `app/src/main/java/com/example/healthjournal/ui/components/VitalLogSheet.kt` — modal bottom sheet for standalone single-category vital logging.
- `Docs/prd/manual-vitals.md` — baseline requirements for manual vitals capture and card sheet editing.
- `Docs/prd/today-dashboard.md` — Today `+ Log` 5-vital picker flow launching `VitalLogSheet`.
