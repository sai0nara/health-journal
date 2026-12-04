# Specification: Separate Vital Logging & First-Field Cursor Auto-Focus

## Overview
Refactor vitals bottom-sheet logging across `VitalLogSheet` (`VitalsScreen` and Today Quick-Log) and `VitalsEntrySheet` (`HistoryScreen` cards) so vitals are recorded one category at a time in canonical order (`Blood Pressure`, `Heart Rate`, `Blood Glucose`, `Body Temperature`, `SpO2`). Only `Blood Pressure` permits an optional `Heart Rate` alongside `Systolic` and `Diastolic` in a single submission; the other four categories render and persist only their single field. Opening any vitals sheet (or switching its category chip) automatically focuses the first visible input field, positions the cursor at the end of prefilled text (`0` when empty), and opens the numeric/decimal software keyboard. Inline multi-field vitals editing on `AddEntryScreen` remains unchanged.

## Functional Requirements

### 1. Canonical Category Ordering & Single-Category Vitals Editor
- **FR-1 (Canonical 5-Category Order):** Standardize `VitalMetricTab` and all vitals category selectors (`VitalsScreen` tabs, `VitalLogSheet` chips, `VitalsEntrySheet` chips, Today Vitals carousel, and `QuickLogBottomSheet` 5-vital picker) to: `Blood Pressure`, `Heart Rate`, `Blood Glucose`, `Body Temperature`, `SpO2`.
- **FR-2 (Single-Category Field Visibility & Pairing Rule):** Extend `VitalsFieldsEditor` and `ValidateVitals` with category-scoped rendering, validation, and conversion:
  - `Blood Pressure` renders three fields in order: `Systolic` (`mmHg`, required), `Diastolic` (`mmHg`, required), and `Heart Rate` (`bpm`, optional).
  - `Heart Rate`, `Blood Glucose`, `Body Temperature`, and `SpO2` each render strictly their single input field (all other vital fields hidden).
  - `AddEntryScreen` retains its existing inline multi-field `VitalsFieldsEditor` showing all five vitals without stealing focus on screen open.
- **FR-3 (Dynamic Localized Sheet Titles):** Render category-specific header titles with full `values` (EN) and `values-ru` (RU) string parity: `"Log <Category>"` in `VitalLogSheet` and `"Add <Category>"` / `"Edit <Category>"` in `VitalsEntrySheet` (reflecting whether that category currently has a stored value on the entry).

### 2. First-Field Cursor Placement & IME Traversal
- **FR-4 (`SheetValue.Expanded` Focus & `TextFieldValue` Cursor):** Inside `VitalLogSheet` and `VitalsEntrySheet`, trigger `FocusRequester.requestFocus()` in `LaunchedEffect(sheetState.currentValue, selectedCategory)` once `sheetState.currentValue == SheetValue.Expanded` plus one composition frame (`withFrameNanos`). Back the primary input field (`Systolic` for `Blood Pressure`; the sole field for the other 4 categories) with `TextFieldValue` initialized to `selection = TextRange(text.length)` (`0` when empty; end-of-text when prefilled so existing digits are not wiped on first keystroke), and call `SoftwareKeyboardController.show()` unless `AccessibilityManager.isTouchExplorationEnabled` is `true`.
- **FR-5 (Keyboard `ImeAction` Chain):** In `Blood Pressure` mode, wire three `FocusRequester` nodes: `Systolic` (`ImeAction.Next` -> `Diastolic`) -> `Diastolic` (`ImeAction.Next` -> `Heart Rate`) -> `Heart Rate` (`ImeAction.Done` triggers Save when valid, otherwise hides IME). In the four single-field modes, set `ImeAction.Done` on the sole field (triggers Save when valid).

### 3. Standalone Logging (`VitalLogSheet` & Today Quick-Log Picker)
- **FR-6 (`VitalLogSheet` Preselection, Draft Retention & Date+Time Picker):**
  - Opening `VitalLogSheet` from `VitalsScreen` (`vitals_fab_log` or `vitals_empty_cta`) preselects `state.selectedMetric` and renders the 5 category `FilterChip`s.
  - Retain per-category draft text in `rememberSaveable` while the sheet stays open so accidental chip taps do not lose typed digits, while `ValidateVitals` and Save inspect and serialize strictly the active category (`null` for all 4 inactive categories) onto a new `UUID` `JournalEntry` (`#Health` tag, `PENDING_SYNC`).
  - Expose both `DatePickerDialog` (`EEE, d MMM yyyy`) and locale-aware `TimePicker` (`DateFormat.is24HourFormat`), defaulting to `clock()`, preserving selected `LocalTime` across date changes, and blocking combined timestamps `> clock() + 60_000 ms` with `error_date_in_future` (neither picker steals focus on open).
- **FR-7 (Today Quick-Log In-Sheet 5-Vital Picker & Direct Save):**
  - Tapping `Log Vitals` (`quick_log_vitals`) inside `QuickLogBottomSheet` transitions the sheet in-place from its root view to a 5-vital category picker (`Blood Pressure`, `Heart Rate`, `Blood Glucose`, `Body Temperature`, `SpO2`) with a Back header button returning to the root Quick-Log list (avoiding stacked double `ModalBottomSheet` windows).
  - Selecting a category dismisses `QuickLogBottomSheet` and mounts `VitalLogSheet` directly over `MainScreen` preselected to that category. Saving calls `TodayDashboardViewModel.logVital(vitals, timestamp)` (sharing the canonical `JournalRepository` + `#Health` tag + `SyncManager` path scoped to the active profile) and refreshes Today's Vitals carousel and Recent Activity in place without leaving `MainScreen`.

### 4. History Card Partial Patching & Non-Destructive Vitals Deletion
- **FR-8 (`VitalsEntrySheet` Initial Category, Partial Patch & `#Health` Tag Hygiene):**
  - Opening `VitalsEntrySheet` from a non-archived History card selects the first populated category on that `JournalEntry` (`Blood Pressure` requires non-null `bp_systolic` and `bp_diastolic`, otherwise `Heart Rate`, `Blood Glucose`, `Body Temperature`, `SpO2`, falling back to `Blood Pressure` when none exist).
  - Saving calls `JournalViewModel.updateVitalCategory(entryId, category, patch)` to update strictly the active category's column(s) (`bp_systolic`, `bp_diastolic`, and `heart_rate_avg` in `Blood Pressure` mode; `heart_rate_avg` alone in `Heart Rate` mode; or the single column for `Blood Glucose`, `Body Temperature`, `SpO2`) while leaving all other vital columns on that `JournalEntry` untouched. Clearing the active category's field(s) removes only that category's value(s) and removes the auto `#Health` tag only when `sleep_hours == null`, no editable vitals remain, and `#Health` is absent from `entry.description`.
- **FR-9 (Non-Destructive Category Deletion & Undo on `VitalsScreen`):**
  - Keep `VitalHistoryCard` on `VitalsScreen` focused on Delete + 5-second Undo (no row-tap edit sheet).
  - `VitalsViewModel.deleteVital(entry)` clears only the active tab's vital column(s) (`bp_systolic` + `bp_diastolic` on `Blood Pressure`, preserving any `heart_rate_avg`; `heart_rate_avg` on `Heart Rate`; or the single column for `Blood Glucose`, `Body Temperature`, `SpO2`) and updates the `JournalEntry` (`PENDING_SYNC`) whenever user note text, attachments, or other vitals remain; it soft-deletes the `JournalEntry` row only when zero vitals, zero attachments, and no user note text remain. Undo (5 s) snapshots and restores the exact pre-mutation `JournalEntry`.

## Non-Functional Requirements
- **Zero Schema Migration:** Reuses existing nullable vital columns on `journal_entries` with full backward/forward Google Drive sync and ZIP backup compatibility.
- **Offline-First & Multi-Profile Isolation:** All reads/writes operate locally against Room scoped to `ActiveProfileProvider` / `formProfileId` and mark rows `PENDING_SYNC`.
- **Accessibility & Theme Parity:** Respect `AccessibilityManager.isTouchExplorationEnabled` before showing the software keyboard; maintain `>= 48dp` touch targets, TalkBack semantics, semantic theme tokens (`HardcodedColorAuditTest`), and complete EN/RU localization (`EnumLabelResTest`).
- **Quality & Documentation Parity:** Achieve `>80%` unit test coverage on new/modified domain and ViewModel code, add Compose UI tests for sheet focus/picker/partial-patch flows, and update `Docs/prd|psd|tests` (`vitals-trends.md`, `manual-vitals.md`, `today-dashboard.md`) plus affected `wiki/` pages so `python3 wiki/lint.py` exits `0`.

## Acceptance Criteria
- **AC-1:** `VitalMetricTab`, `VitalsScreen` tabs, sheet chips, Today Vitals carousel, and Quick-Log picker follow `Blood Pressure`, `Heart Rate`, `Blood Glucose`, `Body Temperature`, `SpO2`.
- **AC-2:** `VitalLogSheet` and `VitalsEntrySheet` display dynamic localized titles (`Log <Category>` / `Add|Edit <Category>` in EN & RU), show `Systolic` + `Diastolic` + optional `Heart Rate` in `Blood Pressure` mode, and show strictly 1 field in the other 4 modes (`AddEntryScreen` still renders all 5 vitals inline without auto-focus).
- **AC-3:** Opening `VitalLogSheet` or `VitalsEntrySheet` (and switching category chips) places input focus on the first visible field with cursor at `TextRange(text.length)` (`0` when empty) and opens the numeric/decimal keyboard (unless TalkBack touch exploration is enabled), supporting `Next -> Next -> Done` in `Blood Pressure` mode and `Done` in single-field modes.
- **AC-4:** `VitalLogSheet` supports both Date and locale-aware Time selection (preserving `LocalTime` across date changes and blocking future timestamps `> 60 s`) and persists only the active category's column(s) onto a new `JournalEntry` even if text was typed under another chip.
- **AC-5:** On `MainScreen`, tapping `+ Log` -> `Log Vitals` transitions `QuickLogBottomSheet` in-place to the 5-vital picker (with Back navigation); choosing a vital opens `VitalLogSheet` directly on `MainScreen`, saves via `TodayDashboardViewModel.logVital`, and updates the Today Vitals carousel and Recent Activity without leaving `Today`.
- **AC-6:** Saving `VitalsEntrySheet` from a History card updates or clears only the active category's column(s) on the `JournalEntry`, preserving all other existing vitals on that entry.
- **AC-7:** Deleting a reading on `VitalsScreen` clears only the active tab's column(s) when paired vitals, note text, or attachments exist (soft-deleting only empty standalone vitals rows), and 5-second Undo restores the exact prior `JournalEntry`.
- **AC-8:** `./gradlew :app:testDebugUnitTest`, relevant `connectedAndroidTest` UI tests, and `python3 wiki/lint.py` all pass.

## Out of Scope
- Changing the inline multi-vital `Health metrics` card on `AddEntryScreen`.
- Auto-focusing cursor on `AddEntryScreen` or `MeasurementEntrySheet`.
- Tapping a `VitalHistoryCard` on `VitalsScreen` to open an edit sheet.
- Room database migrations or Bluetooth / CGM wearable streaming.
