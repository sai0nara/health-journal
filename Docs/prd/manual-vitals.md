# Manual Vitals — Product Requirements

> Record blood pressure, heart rate, blood glucose, body temperature, and SpO2
> directly on a journal entry — from the History card or the Add/Edit Entry
> screen — with or without Health Connect.

Last updated: 2026-12-04

## Overview

An entry can carry five editable vitals: blood pressure (systolic/diastolic),
heart rate, blood glucose, body temperature, and SpO2. Sleep remains a
display-only value supplied by Health Connect. The user can add or edit vitals
from a single-category quick-add/edit sheet (`VitalsEntrySheet`) on the History
card — where vitals are logged one category at a time (only Blood Pressure and
optional Heart Rate may be submitted together) with the cursor automatically
focused in the first field on open — or inline across all five fields on the full
Add/Edit Entry screen (`AddEntryScreen`). Both paths write the same
canonical-metric columns and mark the entry pending sync. Manual input is not a
second source of truth: it occupies the same columns as synced data, so a saved
manual value replaces a synced one.

## Goals / Non-goals

**Goals**

- Capture the five vitals manually on any non-archived entry.
- Show each present value as a unit-aware chip on the History and Archive cards.
- Offer quick add/edit from the card without opening the full editor.
- Show the same fields inline in Add/Edit Entry, with inline validation.
- Store canonical metric values and display them in the app's unit system.

**Non-goals**

- A separate vitals entity, trend chart, or vitals history screen.
- Source badges or side-by-side manual-vs-synced values.
- Manual sleep entry (sleep stays display-only).
- Writing manual values back to Health Connect.

## User stories

- As a user without a wearable, I want to type my blood pressure on an entry so
  my journal still records it.
- As a user reading the feed, I want to see the vitals I recorded without
  opening the entry.
- As a user correcting a value, I want to edit it from the card in one tap with
  the cursor and numeric keyboard immediately active in that vital's field.
- As a user recording vitals from a card sheet, I want each vital category
  separated (allowing only Blood Pressure and optional Heart Rate together) so I
  do not scroll past five unrelated fields or accidentally overwrite other vitals
  already stored on the entry.
- As an imperial-units user, I want glucose in mg/dL and temperature in °F while
  the app stores metric values.

## Grooming Decisions — Separate Vital Sheet Logging & Auto-Focus (G1–G6)

- **G1 (Resolved — Sheet vs. inline editor scope):** Separate per-vital logging
  applies to `VitalsEntrySheet` (launched from `HistoryScreen` cards), matching
  `VitalLogSheet` and Today `+ Log` (`Docs/prd/vitals-trends.md`,
  `Docs/prd/today-dashboard.md`). The inline `Health metrics` section inside
  `AddEntryScreen` remains unchanged (all five vitals visible inline on a full
  journal entry, without stealing initial focus from the note editor).
- **G2 (Resolved — Blood Pressure + optional Heart Rate pairing):** Inside
  `VitalsEntrySheet`, a 5-chip category selector switches between `Blood Pressure`,
  `Heart Rate`, `Blood Glucose`, `Body Temperature`, and `SpO2`. Only
  `Blood Pressure` renders `Systolic`, `Diastolic`, and optional `Heart Rate`
  together; the other four categories render only their single field.
- **G3 (Resolved — Category-scoped partial update on Save):** Saving
  `VitalsEntrySheet` invokes a category-scoped patch (`updateVitalCategory`) that
  mutates only the active category's column(s) on the `JournalEntry`
  (`bp_systolic`, `bp_diastolic`, and `heart_rate_avg` in `Blood Pressure` mode;
  `heart_rate_avg` alone in `Heart Rate` mode; or the single column for
  `Blood Glucose`, `Body Temperature`, or `SpO2`), preserving all other vital
  columns already stored on that entry.
- **G4 (Resolved — `SheetValue.Expanded` focus timing & `TextFieldValue` cursor):**
  Inside `LaunchedEffect(sheetState.currentValue, selectedCategory)`, once
  `sheetState.currentValue == SheetValue.Expanded` (+ 1 frame via
  `withFrameNanos`), `FocusRequester` focuses the first visible
  `OutlinedTextField`, backed by `TextFieldValue` initialized with
  `selection = TextRange(text.length)` (`0` when empty, end-of-text when
  prefilled so digits can be edited or backspaced without wiping on first
  keystroke), and invokes `SoftwareKeyboardController.show()` unless
  `AccessibilityManager.isTouchExplorationEnabled` is `true`. `ImeAction` order
  in `Blood Pressure` mode uses three `FocusRequester` nodes: `Systolic` (`Next`)
  -> `Diastolic` (`Next`) -> `Heart Rate` (`Done` saves when valid); single-field
  modes use `Done` (saves when valid).
- **G5 (Resolved — Deterministic initial chip & chip-switch draft isolation):**
  When `VitalsEntrySheet` opens on an existing `JournalEntry`, it selects the
  first populated category in canonical order (`Blood Pressure` when
  `bp_systolic != null && bp_diastolic != null`, else `Heart Rate`,
  `Blood Glucose`, `Body Temperature`, `SpO2`, falling back to `Blood Pressure`
  when none are populated — so an entry with only `heart_rate_avg = 72` opens
  directly on `Heart Rate`, not empty `Blood Pressure`). Switching chips seeds
  each category from the entry's stored columns in `rememberSaveable`, while
  `Save` commits strictly the currently selected category's patch.
- **G6 (Resolved — `#Health` tag & sync-state consistency on clear):** Adding or
  updating any vital ensures `EntryKindTag.forVitals()` (`#Health`) is attached
  and marks the row `PENDING_SYNC`; clearing the last remaining editable vital on
  an entry removes the auto `#Health` tag only when `sleep_hours == null` and
  `#Health` does not appear in `entry.description`.

## Functional requirements

- FR-1: An entry stores optional systolic, diastolic, heart rate, blood glucose,
  body temperature, and SpO2 values.
- FR-2: The History and Archive cards render one chip per present value with its
  unit; sleep renders as a chip when present.
- FR-3 (Updated — Planned): A non-archived card shows `Add vitals` when no
  editable vital exists and `Edit vitals` otherwise; tapping it opens
  `VitalsEntrySheet` with a 5-chip category selector (`Blood Pressure`,
  `Heart Rate`, `Blood Glucose`, `Body Temperature`, `SpO2`), defaulting on open
  to the first populated category on the entry (`Blood Pressure` requires
  non-null `bp_systolic` and `bp_diastolic`; otherwise `Heart Rate`,
  `Blood Glucose`, `Body Temperature`, `SpO2`, or `Blood Pressure` when none
  exist) (`G1`, `G2`, `G5`).
- FR-4 (Updated — Planned): `VitalsEntrySheet` renders only the active
  category's field(s): `Systolic`, `Diastolic`, and optional `Heart Rate` in
  `Blood Pressure` mode, or the sole value field in `Heart Rate`,
  `Blood Glucose`, `Body Temperature`, and `SpO2` modes (`G2`). Saving applies a
  category-scoped patch (`updateVitalCategory`) updating only the active
  category's column(s) on the `JournalEntry` while preserving all other vital
  columns untouched; clearing the active category's field(s) when a stored value
  existed removes only that category's value(s) from the entry and cleans up the
  auto `#Health` tag if no vitals or inline `#Health` hashtag remain (`G3`,
  `G5`, `G6`). Cancel writes nothing.
- FR-4a (Planned — First-field cursor & IME auto-focus): Once
  `VitalsEntrySheet` reaches `SheetValue.Expanded` (+ 1 frame) — and whenever
  switching category chips — `FocusRequester` focuses the first visible
  `OutlinedTextField` (`Systolic` in `Blood Pressure` mode; the sole field in
  the other 4 modes), backed by `TextFieldValue` with cursor at
  `TextRange(text.length)` (`0` when empty), and opens the numeric/decimal
  software keyboard unless `AccessibilityManager.isTouchExplorationEnabled` is
  `true` (`G4`). `ImeAction` progression is `Next` -> `Next` -> `Done` in
  `Blood Pressure` mode and `Done` in single-field modes (`G4`).
- FR-5: Add/Edit Entry (`AddEntryScreen`) continues to expose all five fields
  inline as-is (`G1`), does not auto-focus vital fields on screen open, shows a
  read-only sleep value when present, and blocks Save while any field is invalid.
- FR-6: Validation enforces a systolic/diastolic pair, systolic greater than
  diastolic, whole numbers for heart rate and SpO2, and plausible ranges for
  every field.
- FR-7: A manual save replaces synced values in the same columns. Importing from
  Health Connect fills blood pressure, heart rate, and sleep without clearing
  manual glucose, temperature, or SpO2.
- FR-8: Display follows the app unit system (mmol/L and °C, or mg/dL and °F);
  storage stays metric.
- FR-9: Archived entries render the values read-only and offer no vitals action.
- FR-10: Any vitals write marks the entry pending sync.
- FR-11: The PDF export lists every present vital for the entry.

## Non-functional requirements

- Manual entry is offline-first and needs no additional permissions.
- Validation is pure and maps typed errors to localized messages.
- Adding the columns is a forward-only Room migration; existing entries read as
  null vitals and older cloud/backup payloads remain readable.

## Acceptance criteria

- AC-1: An entry with all five vitals renders BP, heart rate, glucose,
  temperature, and SpO2 chips with units on the History card.
- AC-2 (Updated — Planned): Tapping `Add vitals` or `Edit vitals` on a History
  card opens `VitalsEntrySheet` on the first populated vital category (or
  `Blood Pressure` when empty), places focus and the cursor in the first visible
  field (`text.length` if prefilled, `0` if empty) with the numeric/decimal
  keyboard open, and renders only that category's field(s) (`Systolic` +
  `Diastolic` + optional `Heart Rate` for `Blood Pressure`; a single field for
  `Heart Rate`, `Blood Glucose`, `Body Temperature`, or `SpO2`).
- AC-2a (Planned): Saving `VitalsEntrySheet` updates only the active category's
  vital column(s) on the entry without clearing or altering other vitals already
  present on that entry (e.g., saving `Blood Glucose` preserves existing
  `Blood Pressure` and `SpO2`); clearing the active category's field(s) removes
  only that category's value(s); Cancel changes nothing.
- AC-3: Add/Edit Entry (`AddEntryScreen`) continues to show all five vital
  fields inline without auto-focusing them on open, prefills stored values, saves
  new values on create and update, and blocks Save on invalid input with an
  inline message.
- AC-4: Switching the unit system converts glucose and temperature labels,
  values, bounds, and input parsing; blood pressure and heart rate are unchanged.
- AC-5: An archived entry shows the values but no edit action and read-only
  fields on the entry screen.
- AC-6: Health Connect import fills BP/HR/sleep while preserving manually entered
  glucose, temperature, and SpO2.
- AC-7: A vitals write sets the entry pending sync.

## Out of scope

- Health Connect specifics (see `Docs/prd/health-connect.md`).
- Card layout and feed behavior beyond the vitals chips (see
  `Docs/prd/history-feed.md`).
- Capture fields unrelated to vitals (see `Docs/prd/entry-logging.md`).

## Cross-references

- `Docs/psd/manual-vitals.md` — the specification that implements these requirements.
- `Docs/tests/manual-vitals.md` — the test cases that verify them.
- `Docs/prd/vitals-trends.md` — standalone single-category `VitalLogSheet` and trend hub requirements.
- `Docs/prd/today-dashboard.md` — Today `+ Log` 5-vital picker flow.
- `Docs/psd/unit-conversion.md` — the shared display-unit system.
- [[data-layer]] — the entry schema and migration.
- [[ui-layer]] — the card, sheet, and entry screen.

## Sources

- `app/src/main/java/com/example/healthjournal/domain/ValidateVitals.kt` — validation, parsing, and display formatting of the five vitals.
- `app/src/main/java/com/example/healthjournal/ui/components/VitalsFieldsEditor.kt` — shared field editor used by the sheet and the entry screen.
- `app/src/main/java/com/example/healthjournal/ui/components/VitalsEntrySheet.kt` — card quick-add/edit sheet.
- `app/src/main/java/com/example/healthjournal/ui/components/JournalEntryItem.kt` — entry-card vitals chips and action.
- `app/src/main/java/com/example/healthjournal/ui/screens/AddEntryScreen.kt` — inline manual vitals and read-only archived rendering.
- `app/src/main/java/com/example/healthjournal/viewmodel/JournalViewModel.kt` — vitals persistence and pending-sync marking.
- `app/src/main/java/com/example/healthjournal/data/local/JournalEntry.kt` — the persisted vitals columns.
- `Docs/psd/manual-vitals.md` — specification.
- `Docs/tests/manual-vitals.md` — test cases.
