# Manual Vitals — Product Requirements

> Record blood pressure, heart rate, blood glucose, body temperature, and SpO2
> directly on a journal entry — from the History card or the Add/Edit Entry
> screen — with or without Health Connect.

Last updated: 2026-12-07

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
  `selection = TextRange(text.length)` (`0` when empty, end-of-text with no
  upper character-length cap when prefilled so digits can be edited or
  backspaced without wiping on first keystroke), and invokes
  `SoftwareKeyboardController.show()` unless
  `AccessibilityManager.isTouchExplorationEnabled` is `true`. `ImeAction` order
  in `Blood Pressure` mode uses three `FocusRequester` nodes: `Systolic` (`Next`)
  -> `Diastolic` (`Next`) -> `Heart Rate` (`Done` saves when `canSave` is `true`,
  otherwise hides IME via `keyboardController?.hide()` without saving);
  single-field modes likewise use `Done` (saves when `canSave` is `true`,
  otherwise hides IME via `keyboardController?.hide()` without saving).
- **G5 (Resolved — Deterministic initial chip, `heartRate`-only BP handling & chip-switch draft retention):**
  When `VitalsEntrySheet` opens on an existing `JournalEntry`, it selects the
  first populated category in canonical order (`Blood Pressure` counts as stored
  only when both `bp_systolic != null && bp_diastolic != null`, else
  `Heart Rate`, `Blood Glucose`, `Body Temperature`, `SpO2`, falling back to
  `Blood Pressure` when none are populated — so an entry with only
  `heart_rate_avg = 72` opens directly on `Heart Rate`, and switching to `Blood
  Pressure` displays `"Add Blood Pressure"` / `"Добавить давление"` while
  prefilling `72` in the optional `Heart Rate` field). Unsaved draft edits are
  retained in `rememberSaveable` (`VitalsInputSaver`) across category-chip
  switches while the sheet remains open, and `Save` commits strictly the active
  category's patch (`bp_systolic`, `bp_diastolic`, and `heart_rate_avg` — `null`
  if cleared in BP mode — when saving `Blood Pressure`) while preserving all
  other 4 categories' stored columns.
- **G6 (Resolved — `#Health` tag & sync-state consistency on clear):** Adding or
  updating any vital ensures `EntryKindTag.forVitals()` (`#Health`) is attached
  and marks the row `PENDING_SYNC`; clearing a category that currently has a
  stored value keeps `Save` enabled in `VitalsEntrySheet`, `null`s strictly that
  category's column(s), and removes the auto `#Health` tag only when
  `sleep_hours == null`, no editable vitals remain, and `#Health` does not
  appear in `entry.description`.

### QA Specification Gap Resolutions (QA `G1`–`G8`)

- **QA-G1 (BP bounds & relation):** `Systolic` decimal `50.0..300.0` inclusive
  (`mmHg`), `Diastolic` decimal `30.0..200.0` inclusive (`mmHg`), strict
  `Systolic > Diastolic`, `.` and `,` accepted, no hard character-length cap
  (prefilled text length upper bound is unbounded).
- **QA-G2 (Other vitals bounds, precision & units):** `Heart Rate` whole integer
  `20..300` inclusive (`bpm`); `Blood Glucose` decimal canonical `1.0..50.0`
  inclusive (`mmol/L`, or Imperial `mg/dL` converted to `mmol/L` via
  `mgdl / 18.0182` rounded `HALF_UP` to 2 decimals, `.` and `,` accepted);
  `Body Temperature` decimal canonical `30.0..45.0` inclusive (`°C`, or Imperial
  `°F` converted to `°C` via `(f - 32.0) / 1.8` rounded `HALF_UP` to 1 decimal,
  `.` and `,` accepted); `SpO2` whole integer `0..100` inclusive (`%`).
- **QA-G3 (Empty & clearing semantics):** Blank active category disables `Save`
  in `VitalLogSheet` (and in `VitalsEntrySheet` when that category has no stored
  value); in `VitalsEntrySheet`, clearing a category that currently has a stored
  value keeps `Save` enabled and clears (`null`s) strictly that category's
  column(s).
- **QA-G4 (Validation failure UI):** Invalid input sets
  `OutlinedTextField(isError = true)` with inline localized `supportingText`
  (exposed to TalkBack) and disables `Save` (`enabled = false`).
- **QA-G5 (EN/RU strings):** Sheet headers use EN
  `Log|Add|Edit {Blood Pressure, Heart Rate, Blood Glucose, Body Temperature, SpO2}`
  and RU
  `Записать|Добавить|Изменить {давление, пульс, глюкозу крови, температуру тела, SpO2}`;
  5-category selector chips/tabs use EN
  `Blood Pressure`, `Heart rate`, `Blood glucose`, `Body temperature`, `SpO2`
  and RU `Давление`, `Пульс`, `Глюкоза крови`, `Температура тела`, `SpO2`.
- **QA-G6 (`heartRate`-only entry in BP mode):** `Blood Pressure` counts as
  stored only when both `bpSystolic != null && bpDiastolic != null`
  (`"Add Blood Pressure"` / `"Добавить давление"`); existing `heartRate` is
  prefilled, and saving `Blood Pressure` writes `bpSystolic`, `bpDiastolic`, and
  `heartRate` (`null` if cleared in `Blood Pressure` mode).
- **QA-G7 (Invalid `ImeAction.Done` in single-field modes):** Hides IME
  (`keyboardController?.hide()`) without saving, matching `Blood Pressure` mode.
- **QA-G8 (Chip switch drafts & column preservation):** Unsaved drafts are
  retained in `rememberSaveable` across category-chip switches; saving in
  `VitalsEntrySheet` patches strictly the active category while preserving all
  other 4 categories' stored columns.
- **QA-A3-G1 (Imperial canonical range check, `OutOfRange` strings & `formatVitals` rounding):**
  Range validation converts Imperial display input to canonical metric first
  (`UnitConverter.mgdlToMmol`: `BigDecimal(v / 18.0182).setScale(2, HALF_UP)`
  checked against `1.0..50.0` inclusive `mmol/L`;
  `UnitConverter.fahrenheitToCelsius`:
  `BigDecimal((v - 32.0) / 1.8).setScale(1, HALF_UP)` checked against
  `30.0..45.0` inclusive `°C`). `OutOfRange` (`%1$s`, `%2$s`, `%3$s`) formats
  bounds via `mmolToMgdl` / `celsiusToFahrenheit` (`HALF_UP` scale `1`, `.0`
  stripped): Imperial Glucose `"18"`, `"900.9"`, `"mg/dL"` / `"мг/дл"` (Metric
  `"1"`, `"50"`, `"mmol/L"` / `"ммоль/л"`); Imperial Temperature `"86"`,
  `"113"`, `"°F"` (Metric `"30"`, `"45"`, `"°C"`); `Systolic` `"50"`..`"300"`
  (`"mmHg"` / `"мм рт. ст."`), `Diastolic` `"30"`..`"200"` (`"mmHg"` /
  `"мм рт. ст."`), `Heart Rate` `"20"`..`"300"` (`"bpm"` / `"уд/мин"`), `SpO2`
  `"0"`..`"100"` (`"%"`). `ValidateVitals.formatVitals(vitals, unitSystem)`
  formats `bpSystolic`/`bpDiastolic` via `UnitConverter.formatDouble` (`HALF_UP`
  scale `2`, trailing zeros stripped), `heartRate`/`spo2Percent` via
  `Int.toString()`, `bloodGlucoseMmol` via
  `UnitConverter.mmolToMgdl(mmol).roundToInt().toString()` (whole integer
  `mg/dL`) in `IMPERIAL` and `HALF_UP` scale `1` (`.0` stripped) in `METRIC`,
  and `bodyTemperatureC` via `HALF_UP` scale `1` (`.0` stripped) on
  `UnitConverter.celsiusToFahrenheit(c)` in `IMPERIAL` and on `c` in `METRIC`.
- **QA-A3-G2 (Clearing BP with non-blank optional `Heart Rate`):** In
  `VitalsEntrySheet` `Blood Pressure` mode, clearing `systolic` and `diastolic`
  while leaving `heartRate` non-blank triggers `BloodPressurePairRequired` on
  both `SYSTOLIC` and `DIASTOLIC` (`Save` disabled); clearing `Blood Pressure`
  requires all three BP-mode fields (`systolic`, `diastolic`, `heartRate`) to
  be blank (`null`ing `bp_systolic`, `bp_diastolic`, and `heart_rate_avg`).
- **QA-A3-G3 (No timestamp gate in `VitalsEntrySheet` & archived card guard):**
  `VitalsEntrySheet` has no Date/Time picker and no future-timestamp gate
  (`entry.timestamp` is preserved verbatim; `lastModified` updates to
  `System.currentTimeMillis()`). Archived entries (`entry.isArchived == true`,
  including `ArchiveScreen`) do not appear in `HistoryScreen` (`isArchived = 0`)
  and `JournalEntryItem` omits `entry_vitals_action` (`"Add vitals"` /
  `"Edit vitals"`, RU `"Добавить показатели"` / `"Изменить показатели"`) from
  composition whenever `entry.isArchived == true`.
- **QA-A3-G4 (Shared `input.heartRate` draft slot & `entry_tags` `#Health` hygiene):**
  `VitalsInputSaver` holds one 6-field `VitalsInput` per sheet session, so
  `Heart Rate` mode and `Blood Pressure` mode's optional `Heart Rate` field
  share `input.heartRate` across chip switches before `Save`. Auto-tags are
  stored as canonical lowercase `"health"` in the Room `entry_tags` cross-ref
  table (`EntryTagCrossRef(entry_id, "health")`), separate from
  `journal_entries.description` (blank `description` becomes `"Vitals"` when
  vitals are added via `JournalViewModel`); clearing the last editable vital via
  `updateVitalCategory` removes `"health"` from `entry_tags` iff
  `entry.sleep_hours == null` and case-insensitive
  `HashtagParser.extractHashtags(updatedDescription)` (`.lowercase(Locale.ROOT)`)
  does not contain `"health"`.
- **QA-A3-G5 (Decimal precision/rounding, whitespace/`+` signs & BP error precedence):**
  `parseDecimal` (`raw.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }`)
  accepts arbitrary input fractional precision (rejecting `NaN`/`Infinity`),
  trims leading/trailing whitespace (whitespace-only = blank; internal spaces =
  `InvalidFormat`), and accepts leading `+`/`-` signs (`"+120"` valid; `"-5"`
  `OutOfRange`; `"+"`/`"-"` alone `InvalidFormat`). On Save, `bpSystolic` and
  `bpDiastolic` persist as unrounded `Double`, `bloodGlucoseMmol` rounds
  `HALF_UP` scale `2`, `bodyTemperatureC` rounds `HALF_UP` scale `1`, and
  `heartRate`/`spo2Percent` require `toIntOrNull()` (`IntegerRequired` when
  `parseDecimal != null`, else `InvalidFormat`). Per-field BP error precedence
  is `BloodPressurePairRequired` (early return before checking the paired field)
  `> InvalidFormat > OutOfRange > SystolicNotGreater` (evaluated on `SYSTOLIC`
  only when both `Systolic` and `Diastolic` are individually valid and
  in-range).

## Functional requirements

- FR-1: An entry stores optional systolic, diastolic, heart rate, blood glucose,
  body temperature, and SpO2 values.
- FR-2: The History and Archive cards render one chip per present value with its
  unit; sleep renders as a chip when present.
- FR-3: A non-archived card shows `Add vitals` when no
  editable vital exists and `Edit vitals` otherwise; tapping it opens
  `VitalsEntrySheet` with a 5-chip category selector (`Blood Pressure`,
  `Heart Rate`, `Blood Glucose`, `Body Temperature`, `SpO2`; EN chip labels
  `Blood Pressure`, `Heart rate`, `Blood glucose`, `Body temperature`, `SpO2`;
  RU chip labels `Давление`, `Пульс`, `Глюкоза крови`, `Температура тела`,
  `SpO2`), defaulting on open to the first populated category on the entry
  (`Blood Pressure` requires non-null `bp_systolic` and `bp_diastolic`;
  otherwise `Heart Rate`, `Blood Glucose`, `Body Temperature`, `SpO2`, or
  `Blood Pressure` when none exist) and rendering localized dynamic header
  titles (`Add|Edit {Blood Pressure, Heart Rate, Blood Glucose, Body Temperature, SpO2}`
  in EN; `Добавить|Изменить {давление, пульс, глюкозу крови, температуру тела, SpO2}`
  in RU) (`G1`, `G2`, `G5`, `QA-G5`, `QA-G6`).
- FR-4: `VitalsEntrySheet` renders only the active
  category's field(s): `Systolic`, `Diastolic`, and optional `Heart Rate` in
  `Blood Pressure` mode, or the sole value field in `Heart Rate`,
  `Blood Glucose`, `Body Temperature`, and `SpO2` modes (`G2`). Unsaved draft
  edits are retained in `rememberSaveable` across category-chip switches while
  the sheet remains open (`QA-G8`). When the active category has no stored value
  and is blank, `Save` is disabled (`enabled = false`); clearing all field(s) of
  a category that currently has a stored value keeps `Save` enabled (`QA-G3`).
  Saving applies a category-scoped patch (`updateVitalCategory`) updating or
  clearing (`null`) strictly the active category's column(s) on the
  `JournalEntry` (`bp_systolic`, `bp_diastolic`, and `heart_rate_avg` — `null`
  if cleared in BP mode — for `Blood Pressure`; the single column for the other
  4 categories) while preserving all other 4 categories' stored vital columns
  untouched, and cleans up the auto `#Health` tag if no vitals or inline
  `#Health` hashtag remain (`G3`, `G5`, `G6`, `QA-G3`, `QA-G6`, `QA-G8`). Cancel
  writes nothing.
- FR-4a (First-field cursor & IME auto-focus): Once
  `VitalsEntrySheet` reaches `SheetValue.Expanded` (+ 1 frame) — and whenever
  switching category chips — `FocusRequester` focuses the first visible
  `OutlinedTextField` (`Systolic` in `Blood Pressure` mode; the sole field in
  the other 4 modes), backed by `TextFieldValue` with cursor at
  `TextRange(text.length)` (`0` when empty, unbounded length when prefilled),
  and opens the numeric/decimal software keyboard unless
  `AccessibilityManager.isTouchExplorationEnabled` is `true` (`G4`, `QA-G1`).
  `ImeAction` progression is `Next` -> `Next` -> `Done` in `Blood Pressure` mode
  and `Done` in single-field modes; in both `Blood Pressure` and single-field
  modes, `ImeAction.Done` triggers `Save` when `canSave` is `true` and otherwise
  hides the IME (`keyboardController?.hide()`) without saving (`G4`, `QA-G7`).
- FR-5: Add/Edit Entry (`AddEntryScreen`) continues to expose all five fields
  inline as-is (`G1`), does not auto-focus vital fields on screen open, shows a
  read-only sleep value when present, and blocks `Save` (`enabled = false`) with
  inline `OutlinedTextField(isError = true)` and `supportingText` while any
  field is invalid (`QA-G4`).
- FR-6: Validation (`ValidateVitals`) enforces (`QA-G1`, `QA-G2`, `QA-G4`):
  - `Systolic`: decimal `50.0..300.0` inclusive (`mmHg`, `.` and `,` accepted, no
    hard character-length cap).
  - `Diastolic`: decimal `30.0..200.0` inclusive (`mmHg`, `.` and `,` accepted,
    no hard character-length cap), paired with `Systolic` (`BloodPressurePairRequired`)
    and strict `Systolic > Diastolic` (`SystolicNotGreater`).
  - `Heart Rate`: whole integer `20..300` inclusive (`bpm`).
  - `Blood Glucose`: decimal canonical `1.0..50.0` inclusive (`mmol/L`, or
    Imperial `mg/dL` converted to `mmol/L`, `.` and `,` accepted).
  - `Body Temperature`: decimal canonical `30.0..45.0` inclusive (`°C`, or
    Imperial `°F` converted to `°C`, `.` and `,` accepted).
  - `SpO2`: whole integer `0..100` inclusive (`%`).
  - Any validation error sets `OutlinedTextField(isError = true)` with localized
    inline `supportingText` exposed to TalkBack (`"Enter a number"` /
    `"Введите число"`, `"Enter a whole number"` / `"Введите целое число"`,
    `"Enter both systolic and diastolic."` /
    `"Введите систолическое и диастолическое давление."`,
    `"Systolic must be higher than diastolic."` /
    `"Систолическое должно быть выше диастолического."`,
    `"Must be between %1$s and %2$s %3$s"` /
    `"Допустимо от %1$s до %2$s %3$s"`) and disables `Save` (`enabled = false`).
- FR-7: A manual save replaces synced values in the same columns. Importing from
  Health Connect fills blood pressure, heart rate, and sleep without clearing
  manual glucose, temperature, or SpO2.
- FR-8: Display follows the app unit system (mmol/L and °C, or mg/dL and °F via
  `ValidateVitals.formatVitals` — whole-integer `mg/dL` via `roundToInt()` and
  1-decimal `°F` with `.0` stripped); canonical metric range checks run after
  `mgdlToMmol` (`HALF_UP` scale `2`) / `fahrenheitToCelsius` (`HALF_UP` scale
  `1`), and storage stays metric (`QA-A3-G1`, `QA-A3-G5`).
- FR-9: Archived entries (`entry.isArchived == true`) are excluded from
  `HistoryScreen`, omit `entry_vitals_action` (`Add vitals` / `Edit vitals`) from
  `JournalEntryItem` composition so `VitalsEntrySheet` cannot be opened, and
  render read-only vitals chips/summaries (`QA-A3-G3`). `VitalsEntrySheet`
  exposes no Date/Time picker or future-timestamp gate, preserving
  `entry.timestamp` unchanged (`QA-A3-G3`).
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
- AC-2: Tapping `Add vitals` or `Edit vitals` on a History
  card opens `VitalsEntrySheet` on the first populated vital category (or
  `Blood Pressure` when empty), places focus and the cursor in the first visible
  field (`text.length` if prefilled, `0` if empty) with the numeric/decimal
  keyboard open, and renders only that category's field(s) (`Systolic` +
  `Diastolic` + optional `Heart Rate` for `Blood Pressure`; a single field for
  `Heart Rate`, `Blood Glucose`, `Body Temperature`, or `SpO2`).
- AC-2a: Saving `VitalsEntrySheet` updates only the active category's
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
- `app/src/main/java/com/example/healthjournal/domain/HashtagParser.kt` — case-insensitive `#health` hashtag extraction and `EntryKindTag` definitions.
- `app/src/main/java/com/example/healthjournal/data/local/UnitConverter.kt` — glucose (`mmol/L` ↔ `mg/dL`) and temperature (`°C` ↔ `°F`) unit conversions.
- `app/src/main/java/com/example/healthjournal/ui/components/VitalsFieldsEditor.kt` — shared field editor used by the sheet and the entry screen.
- `app/src/main/java/com/example/healthjournal/ui/components/VitalsEntrySheet.kt` — card quick-add/edit sheet.
- `app/src/main/java/com/example/healthjournal/ui/components/JournalEntryItem.kt` — entry-card vitals chips and action.
- `app/src/main/java/com/example/healthjournal/ui/screens/AddEntryScreen.kt` — inline manual vitals and read-only archived rendering.
- `app/src/main/java/com/example/healthjournal/viewmodel/JournalViewModel.kt` — vitals persistence and pending-sync marking.
- `app/src/main/java/com/example/healthjournal/data/local/JournalEntry.kt` — the persisted vitals columns.
- `app/src/main/res/values/strings.xml` — EN localized vitals labels, sheet titles, and validation messages.
- `app/src/main/res/values-ru/strings.xml` — RU localized vitals labels, sheet titles, and validation messages.
- `Docs/psd/manual-vitals.md` — specification.
- `Docs/tests/manual-vitals.md` — test cases.
