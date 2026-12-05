# Implementation Plan: Separate Vital Logging & First-Field Cursor Auto-Focus

## Phase 1: Domain Category Model, ViewModel Partial Patching & Non-Destructive Deletion [checkpoint: 70270fb]

- [x] Task: Reorder `VitalMetricTab` and add category-scoped validation, conversion, and initial-category resolution in `ValidateVitals` eb7f17a
    - [x] Write failing unit tests for canonical 5-category order (`Blood Pressure`, `Heart Rate`, `Blood Glucose`, `Body Temperature`, `SpO2`), single-category validation/conversion (`BP` + optional `HR` vs strict 1-field `HR`/`Glucose`/`Temperature`/`SpO2`), nulling inactive categories, and first-populated category resolution (Red)
    - [x] Update `VitalMetricTab` ordering and implement category-scoped helpers in `ValidateVitals` (Green)
    - [x] Refactor and verify JVM unit tests pass
- [x] Task: Implement non-destructive category deletion in `VitalsViewModel`, partial category patching in `JournalViewModel`, and direct `logVital` in `TodayDashboardViewModel` eb6e30e
    - [x] Write failing unit tests for `VitalsViewModel.deleteVital` column-clear vs orphan-row soft-delete + 5s Undo, `JournalViewModel.updateVitalCategory` partial patching + `#Health` tag cleanup, and `TodayDashboardViewModel.logVital` active-profile persistence + sync marking (Red)
    - [x] Implement non-destructive `deleteVital` in `VitalsViewModel`, `updateVitalCategory` in `IJournalViewModel` / `JournalViewModel` (and test fakes), and `logVital` in `TodayDashboardViewModel` (Green)
    - [x] Refactor shared vitals-entry creation logic and verify >80% unit test coverage
- [x] Task: Conductor - User Manual Verification 'Phase 1: Domain Category Model, ViewModel Partial Patching & Non-Destructive Deletion' (Protocol in workflow.md)

## Phase 2: Single-Category Vitals Sheets, First-Field Cursor Auto-Focus & Today 5-Vital Picker [checkpoint: e414e98]

- [x] Task: Add EN/RU localized category titles, picker labels, and time-picker strings with `EnumLabelResTest` parity be5dd08
    - [x] Write failing localization / resource parity unit test assertions for dynamic `Log`/`Add`/`Edit` category titles and picker labels in EN and RU (Red)
    - [x] Add string resources in `values/strings.xml` and `values-ru/strings.xml` and verify `EnumLabelResTest` passes (Green)
- [x] Task: Refactor `VitalsFieldsEditor`, `VitalLogSheet` (with Date + Time picker), and `VitalsEntrySheet` for single-category mode and first-field cursor auto-focus 6082d3a
    - [x] Write failing Compose UI tests verifying 5-chip category switching, `BP` + optional `HR` vs single-field visibility, dynamic titles, Date + Time picker preserving `LocalTime` and blocking `>60s` future timestamps, `TextFieldValue` cursor at `TextRange(text.length)` with `FocusRequester` + `ImeAction` traversal (`Next` -> `Next` -> `Done`), TalkBack IME suppression, and `AddEntryScreen` remaining multi-field without auto-focus (Red)
    - [x] Implement category-scoped `VitalsFieldsEditor` (retaining full 5-vital mode for `AddEntryScreen`), update `VitalLogSheet` and `VitalsEntrySheet` with `SheetValue.Expanded` + 1-frame `FocusRequester` / `TextFieldValue` / `TimePicker`, and wire `HistoryScreen` to `updateVitalCategory` (Green)
    - [x] Run Compose UI tests on emulator and verify green (Blue)
- [x] Task: Implement in-sheet 5-vital picker in `QuickLogBottomSheet` and direct `VitalLogSheet` host on `MainScreen` b897d10
    - [x] Write failing Compose UI tests verifying `+ Log` -> `Log Vitals` in-place transition to the 5-vital picker with Back button, launching `VitalLogSheet` directly on `MainScreen` with first-field focus, and refreshing Today Vitals carousel and Recent Activity on save (Red)
    - [x] Implement two-step `ROOT` / `VITALS_PICKER` state in `QuickLogBottomSheet` and wire `VitalLogSheet` + `TodayDashboardViewModel.logVital` in `MainScreen` and `MainActivity` (Green)
    - [x] Run instrumented UI tests on emulator and verify green (Blue)
- [x] Task: Conductor - User Manual Verification 'Phase 2: Single-Category Vitals Sheets, First-Field Cursor Auto-Focus & Today 5-Vital Picker' (Protocol in workflow.md)

## Phase 3: Product Documentation, Vault Sync & Full Regression Verification [checkpoint: 6db1fed]

- [x] Task: Update companion PSDs, test-case docs, and affected wiki pages, and run full verification 649abcd
    - [x] Update `Docs/prd|psd|tests/{vitals-trends,manual-vitals,today-dashboard}.md` for canonical category order, single-category sheets, partial patching, non-destructive delete, Date+Time picker, and Today 5-vital picker
    - [x] Update affected `wiki/` module pages (`ui-layer.md`, `viewmodel-layer.md`) and verify `python3 wiki/lint.py` exits `0` with zero new stale or review findings
    - [x] Run full `./gradlew :app:testDebugUnitTest` and `./gradlew connectedAndroidTest` on emulator (then shut down emulator via `adb emu kill`)
- [x] Task: Conductor - User Manual Verification 'Phase 3: Product Documentation, Vault Sync & Full Regression Verification' (Protocol in workflow.md)

## Phase: Review Fixes
- [x] Task: Apply review suggestions e8d9609
