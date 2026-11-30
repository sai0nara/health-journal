# Eat Diary — Product Requirements

> Log daily meals, portions, calories, macronutrients, and water intake using a
> local and barcode-searchable food catalog, with per-profile daily targets,
> Today dashboard summaries, `#Nutrition` history entries, Drive sync, backup,
> and PDF export.

Last updated: 2026-11-30

> **Status: IMPLEMENTED.** This PRD records the researched and groomed requirements
> for the Eat Diary feature (`G1`–`G8`, `V1`–`V2` resolved). See
> `Docs/psd/eat-diary.md` for the technical specification and
> `Docs/tests/eat-diary.md` for automated and manual verification coverage.

## Overview

`Health Journal` already tracks vitals (`Docs/prd/vitals-trends.md`), workouts
(`Docs/prd/workout-presets.md`), body measurements (`Docs/prd/body-measurements.md`),
and free-form journal entries (`Docs/prd/entry-logging.md`), surfaced on the
glanceable Today dashboard (`app/src/main/java/com/example/healthjournal/ui/screens/MainScreen.kt`).
However, users currently have no structured way to track daily caloric intake,
macronutrients (protein, carbohydrates, fat), portion weights, or daily water
hydration alongside their weight trends, workouts, and blood glucose readings.

Eat Diary introduces structured nutrition and hydration tracking modeled on the
lowest-friction patterns from specialized nutrition apps (**MacroFactor**,
**Yazio**, and **Cronometer**) combined with **Open Food Facts API v2** barcode
and product lookup:

1. **Glanceable Today integration** — a **Nutrition & Water** overview card on
   `MainScreen`, a `Log Meal` shortcut in `QuickLogBottomSheet`, and a `Nutrition`
   entry in the `More` tab.
2. **Dedicated `EatDiaryScreen`** — date-navigable daily log displaying a
   calorie budget ring, protein/carbs/fat progress bars, a 1-tap hydration
   tracker, and four meal slots (`Breakfast`, `Lunch`, `Dinner`, `Snack`).
3. **Hybrid Food Catalog & Barcode Scanner** — instant offline search over a
   seeded staple catalog, user-created custom foods, and cached products,
   paired with CameraX + ML Kit barcode scanning and Open Food Facts API v2
   lookup normalized to canonical `per 100 g` / `per 100 ml` values.
4. **Full ecosystem parity** — sibling profile isolation (`profileId`),
   metric/imperial unit conversion (`g`/`ml` ↔ `oz`/`fl oz`), `#Nutrition`
   linked journal summaries, Google Drive sync, encrypted/ZIP full backup and
   restore, and doctor-ready PDF export.

## Research & Design Rationale

Competitive research across specialized apps identified four critical UX rules
that govern whether users sustain daily food logging past week two:

- **Eliminate repeat-item search friction (MacroFactor pattern):** Most users
  rotate through 15–30 recurring foods. Every food screen opens to **Recent &
  Frequent** items for the active meal slot before typing a query, and
  pre-populates the user's **last-used portion weight and unit** (`100 g`,
  `1 serving`, or custom `g`/`oz`) on selection.
- **Canonical `per 100 g` storage with instant portion scaling (Cronometer /
  Open Food Facts pattern):** External crowdsourced entries report inconsistent
  serving baselines. Normalizing every catalog and scanned food item to
  canonical metric `per 100 g` (or `per 100 ml` for liquids) plus an optional
  `servingWeightG` lets users toggle between `100 g`, `Serving`, and `g`/`oz`
  with deterministic, lossless macro arithmetic.
- **Zero dead-ends on missing barcodes or offline scans (MacroFactor / Yazio
  pattern):** Regional products are sometimes absent from Open Food Facts, or
  the user is offline in a grocery store or kitchen. A `404 Not Found` or
  network timeout immediately offers a 1-tap **"Create Custom Food"** sheet
  pre-filled with the scanned barcode and optional nutrition-label photo
  attachment, saving directly to the local Room catalog so the barcode resolves
  offline forever after.
- **Pair hydration directly with meals (Yazio / mySugr pattern):** Water intake
  affects satiety, weight fluctuations, blood pressure, and blood glucose
  concentration. Placing 1-tap water increment chips (`+250 ml` / `+8 fl oz`)
  on the Eat Diary screen and Today summary card removes the need for a
  separate hydration app.

## Grooming Decisions (G1–G8, V1–V2)

All Definition-of-Ready gaps and imprecise terms audited prior to specification
are resolved below:

- **G1 (Resolved — Calorie & Macro Counter with Food Catalog & Barcode Lookup):**
  Track daily calories (`kcal`), macronutrients (`protein_g`, `carbs_g`,
  `fat_g`, plus optional `fiber_g` and `sugar_g`), portion weights, a local
  searchable catalog (seeded staples + user custom foods + cached online items),
  CameraX/ML Kit barcode scanning, and Open Food Facts API v2 search.
- **G2 (Resolved — Navigation & Surface Placement):** Surface Eat Diary via:
  (1) a **Nutrition** summary card on `MainScreen` (`Today` tab), (2) a
  `Log Meal` action in `QuickLogBottomSheet` (`+ Log` FAB), (3) a dedicated
  `EatDiaryScreen` (`route = "eat_diary"`), and (4) `#Nutrition` auto-tagged
  summary entries in `HistoryScreen` and `Recent Activity`.
- **G3 (Resolved — Daily Hydration Counter & Goal):** Include 1-tap daily water
  tracking stored canonically in `ml`, displayed in `ml` (Metric) or `fl oz`
  (Imperial) via `UnitConverter`, with a per-profile daily goal persisted in
  `GoalsRepository` (`WATER_DAILY_TARGET_ML`, default `2000 ml`).
- **G4 (Resolved — v1 Ecosystem Scope):** Ship full parity across Room
  persistence, Sibling Profiles (`profileId`), Google Drive Sync (`SyncWorker` /
  `SyncMerge`), Full Backup/Restore (`FullBackupUseCase` / `RestoreRepository`),
  and PDF Export (`PdfExportUseCase`). Defer Android Health Connect
  `NutritionRecord` and `HydrationRecord` read/write to v2.
- **G5 (Resolved — Portion & Macro Validation Bounds):** Enforce deterministic
  numeric bounds on food definitions, logged portions, water entries, and daily
  goals (see **Validation bounds** table below); block future calendar dates
  beyond today in local device timezone.
- **G6 (Resolved — Meal-Slot Defaults & Bilingual Parity):** Support four meal
  slots (`BREAKFAST`, `LUNCH`, `DINNER`, `SNACK`). Quick-logging preselects the
  slot from local wall-clock time (`05:00–10:59` Breakfast, `11:00–15:59`
  Lunch, `16:00–20:59` Dinner, `21:00–04:59` Snack) and allows manual override.
  All UI labels, slot names, seeded staple names, and validation errors provide
  full English (`values`) and Russian (`values-ru`) parity.
- **G7 (Resolved — Deletion, Tombstones & Media Cleanup):** Deleting a logged
  food item, custom catalog item (soft-archived if referenced by historical
  logs, or snapshot-copied on log), or water entry records a sync tombstone
  (`deletedAt`) and displays a `5 s` Snackbar with `Undo`. Meal photos stored
  via `MediaCompressionService` are deleted from `filesDir/photos` only after
  Undo expires.
- **G8 (Resolved — Semantic Color Accent):** Introduce a warm amber semantic
  accent token (`TodayNutritionAccent` in `Color.kt`) with `>= 4.5:1` WCAG AA
  contrast in both Light and Dark medical color schemes.
- **V1 (`"Eat diary"` clarified):** Defined concretely as per-profile logged
  food items (`MealLogEntry` snapshotting food name, slot, portion grams,
  computed `kcal`/`protein`/`carbs`/`fat`, and optional photo URIs), reusable
  catalog definitions (`FoodCatalogItem`), and timestamped hydration records
  (`WaterLogEntry`).
- **V2 (`"similar app or specialized app"` clarified):** Benchmarked explicitly
  against MacroFactor, Yazio, Cronometer, mySugr, See How You Eat, and Open
  Food Facts API v2, with explicit Goals, Non-goals, and Out-of-scope boundaries.

## Goals / Non-goals

**Goals**

- Log meals into `Breakfast`, `Lunch`, `Dinner`, and `Snack` slots in under 3
  taps for repeat foods using Recent/Frequent memory and last-used serving
  recall.
- Track daily and per-meal totals for Calories (`kcal`), Protein (`g`),
  Carbohydrates (`g`), and Fat (`g`), plus optional Fiber (`g`) and Sugar (`g`),
  against per-profile daily targets.
- Provide an offline-capable local food catalog (seeded staples + user custom
  foods + cached barcode/search results) augmented by CameraX/ML Kit barcode
  scanning and Open Food Facts API v2 lookup.
- Track daily water intake (`ml` / `fl oz`) with 1-tap quick-add increments and
  a configurable daily target.
- Integrate seamlessly with the Today Dashboard, `+ Log` FAB bottom sheet,
  History `#Nutrition` tag filtering, Sibling Profiles, Unit Conversion, Google
  Drive Sync, ZIP Backup/Restore, and PDF Export.

**Non-goals**

- Android Health Connect `NutritionRecord` or `HydrationRecord` synchronization
  in v1 (`G4`).
- AI camera estimation of calories/macros from plate photos (photos are visual
  evidence only, stored via `MediaCompressionService`).
- Micronutrient vitamin/mineral RDI dashboards (e.g., 80+ vitamins/amino acids).
- Insulin bolus dosing calculations or medical dietary prescriptions.
- Requiring an account, API key, or active internet connection to log meals or
  water.

## User stories

- **As a macro-conscious user**, I want to see my remaining daily calories and
  protein/carbs/fat progress bars on the Today screen and Eat Diary screen so I
  can adjust my portions throughout the day.
- **As a busy shopper or home cook**, I want to scan a package barcode (EAN-13,
  EAN-8, UPC-A, UPC-E) to auto-fill its per-100g and per-serving macros, and
  fall back in one tap to creating a custom food if the barcode is unknown or
  offline.
- **As a habitual eater**, I want my frequent breakfasts and lunches surfaced
  at the top of the Add Food sheet with my last-used gram/ounce portion
  pre-filled so logging takes two taps.
- **As a user monitoring blood glucose or blood pressure**, I want my meals
  recorded with `#Nutrition` summaries in History alongside my vitals so I can
  review how high-carb meals or hydration correlate with my readings and share
  a unified PDF report with my doctor.
- **As an imperial-units user**, I want food portions accepted/displayed in
  `oz` and water in `fl oz` while canonical storage remains metric (`g`, `ml`)
  without rounding drift (`Docs/prd/unit-conversion.md`).
- **As a parent managing sibling profiles**, I want each profile's daily
  calorie/macro/water targets, meal logs, and recent food history isolated
  (`Docs/prd/profiles-for-siblings.md`).

## Functional requirements

### 1. Navigation & Today Dashboard Integration
- **FR-1 (Today Nutrition & Water Card):** Render a glanceable **Nutrition**
  card on `MainScreen` (`Today` tab) using `TodayNutritionAccent` (amber icon
  container), displaying today's logged vs. target calories (`X / Y kcal` with
  compact macro pills `P / C / F` in grams) and today's water progress
  (`A / B ml` or `fl oz`), plus a 1-tap `+250 ml` (`+8 fl oz` in Imperial)
  quick-water button. When zero meals and zero water are logged today, show
  `"No meals yet • Tap to log"` (RU: `"Нет записей • Нажмите, чтобы добавить"`).
  Tapping the card navigates to `EatDiaryScreen` (`route = "eat_diary"`).
- **FR-2 (Quick-Log FAB & More Tab):** Add a `"Log Meal"` (`Добавить приём пищи`)
  shortcut to `QuickLogBottomSheet` that navigates directly to the Add Food
  flow pre-selected to the current time-of-day meal slot (`G6`), and add an
  `"Eat Diary"` (`Дневник питания`) entry inside the `More` tab (`G2`).

### 2. Dedicated `EatDiaryScreen` & Daily Budget Summary
- **FR-3 (Header, Date Switcher & Profile Switcher):** `EatDiaryScreen`
  displays a top bar with back navigation, screen title, and `ProfileSwitcher`,
  followed by a horizontal day navigator (`‹`, formatted date label `Today` /
  `Yesterday` / `EEE, d MMM`, `›`, and calendar date-picker tap; future dates
  disabled per `G5`).
- **FR-4 (Daily Calorie & Macro Summary Card):** Render a top summary card for
  the selected date showing:
  - Circular progress ring for consumed calories (`Consumed kcal`, `Target kcal`,
    and `Remaining kcal` — or `+X kcal over` when consumed exceeds target; ring
    fill caps at `100%`).
  - Three horizontal progress bars for **Protein**, **Carbs**, and **Fat**
    showing `consumed / target g`.
  - `"Edit Goals"` action opening `NutritionGoalsSheet` to configure per-profile
    daily targets stored in `GoalsRepository`.
- **FR-5 (Hydration Tracker Card):** Render a compact **Water** card on
  `EatDiaryScreen` displaying daily total vs. goal (`ml` or `fl oz`), visual
  progress bar, 3 quick-add chips (`+200 ml`, `+250 ml`, `+500 ml` in Metric;
  `+8 fl oz`, `+12 fl oz`, `+16 fl oz` in Imperial), a custom amount dialog,
  and an `"Undo last"` button when `>= 1` water entry exists on that date (`G3`).
- **FR-6 (Meal Slots Accordion / List):** Render four ordered meal sections:
  `Breakfast`, `Lunch`, `Dinner`, and `Snack`. Each slot header displays the
  slot title, aggregate `kcal` and `P / C / F` subtotals for that slot, and an
  inline `+ Add` button. Logged items within a slot display food name (and
  brand if present), portion size (`g` or `oz`, plus serving label if used),
  computed `kcal` and `P / C / F`, optional photo thumbnail, tap-to-edit
  portion/slot/time/photos, and swipe/menu delete with `5 s` Undo (`G7`).

### 3. Food Catalog, Search & Quick-Add
- **FR-7 (Unified Add Food Sheet / Screen):** Opening `+ Add` for a meal slot
  presents a unified `LazyColumn` form (following the scroll architecture in
  `Docs/prd/workout-presets.md` S1/S2) with:
  - Meal-slot selector chip (`Breakfast`, `Lunch`, `Dinner`, `Snack`) and
    editable timestamp (defaulting to current time when viewing `Today`, or
    slot default hour on past dates).
  - Search bar with trailing **Scan Barcode** icon button and **Quick Calorie
    Add** action.
  - Three filter tabs below search: `Recent` (default when search query is
    blank — sorted by recency/frequency for the active profile), `My Foods`
    (seeded staples + user-created custom foods), and `Online` (Open Food Facts
    search results).
- **FR-8 (Seeded Local Catalog & Custom Foods):** Seed a bilingual (EN/RU)
  offline staple catalog on database creation/migration (following the pattern
  of `BuiltInExerciseCatalog.kt` — e.g., eggs, oats, chicken breast, rice,
  buckwheat, apple, banana, olive oil, milk, cottage cheese/tvorog, bread) with
  canonical `per 100 g` macros and standard serving weights. Users can create,
  edit, and archive custom foods (`FoodCatalogItem` with `name`, optional
  `brand`, optional `barcode`, `kcalPer100g`, `proteinPer100g`, `carbsPer100g`,
  `fatPer100g`, optional `fiberPer100g`, optional `sugarPer100g`, optional
  `defaultServingLabel`, and `defaultServingWeightG`).
- **FR-9 (Quick Macro Entry without Catalog Item):** Provide a `"Quick Add"`
  mode allowing the user to log a one-off meal title (`1..200` chars) and
  direct `kcal` (plus optional `protein`, `carbs`, `fat` grams and up to `5`
  compressed photos via `MediaCompressionService`) without cluttering the
  reusable food catalog.

### 4. Barcode Scanning & Open Food Facts Lookup
- **FR-10 (Barcode Scanner):** Tapping the barcode icon requests `CAMERA`
  permission with a clear inline rationale on denial (never crashing or
  blocking manual search). When granted, open a CameraX preview with bundled
  ML Kit Barcode Scanning supporting `EAN_13`, `EAN_8`, `UPC_A`, and `UPC_E`.
  On first valid decode, fire subtle haptic confirmation, check local Room
  `food_catalog` by `barcode` first (`< 20 ms`), and only query Open Food Facts
  API v2 (`GET https://world.openfoodfacts.net/api/v2/product/{barcode}.json`
  with restricted `fields` parameter and descriptive `User-Agent:
  HealthJournal/<version> (Android)`) on a local cache miss or stale cache
  entry (`> 30` days old, background refresh).
- **FR-11 (Online Text Search & Local Caching):** Typing `>= 2` characters in
  the `Online` tab queries Open Food Facts search after a `350 ms` debounce
  with a `5 s` timeout. Selecting or scanning any online product normalizes its
  nutriments (`energy-kcal_100g`, `proteins_100g`, `carbohydrates_100g`,
  `fat_100g`, `fiber_100g`, `sugars_100g`, and parsed `serving_quantity`) into
  canonical `per 100 g` metric values and caches it in Room `food_catalog` so
  subsequent lookups work 100% offline.
- **FR-12 (Graceful Offline / Not-Found Fallback):** If a barcode returns `404`
  / incomplete nutriments, or the device has no network connectivity, display a
  non-blocking prompt (`"Product not found — Create Custom Food"`) that opens
  the Custom Food sheet with the scanned `barcode` pre-filled.

### 5. Portion Scaling, Snapshot Integrity & Ecosystem Parity
- **FR-13 (Portion Scaling & Last-Used Memory):** Selecting a catalog food
  opens the portion adjuster offering unit toggles (`100 g`, `Serving` when
  `defaultServingWeightG != null`, `g`, or `oz` in Imperial mode via
  `UnitConverter`), quantity input, and live-calculated `kcal / P / C / F`
  preview. Pre-populate the last portion weight and unit mode the active
  profile logged for that `foodId`. Saving snapshots the food name and computed
  metric values onto `MealLogEntry` so later edits to a catalog item never
  corrupt historical daily calorie totals.
- **FR-14 (History `#Nutrition` Summary & Recent Activity):** Logging, editing,
  or deleting meals on a calendar day maintains a linked daily/meal journal
  representation auto-tagged with `Nutrition` (`#nutrition` / `#питание` via
  `HashtagParser.kt` and `JournalTag.kt`) so meals are searchable and filterable
  in `HistoryScreen` and appear in `MainScreen`'s `Recent Activity` timeline
  (capped within the 5-item feed; tapping a Nutrition activity row navigates to
  `EatDiaryScreen` for that entry's date).
- **FR-15 (Goals Persistence):** Persist per-profile daily nutrition and water
  targets in `GoalsRepository`:
  - `CALORIES_DAILY_TARGET_KCAL` (default `2000 kcal`)
  - `PROTEIN_DAILY_TARGET_G` (default `120 g`)
  - `CARBS_DAILY_TARGET_G` (default `220 g`)
  - `FAT_DAILY_TARGET_G` (default `70 g`)
  - `WATER_DAILY_TARGET_ML` (default `2000 ml`)
- **FR-16 (Sync, Backup/Restore & PDF Export):** Sync `MealLogEntry`,
  user-created `FoodCatalogItem` (`isUserAdded = true`), `WaterLogEntry`,
  nutrition goals, and deletion tombstones across devices via `SyncWorker` /
  `SyncMerge` (`lastModified` LWW, cloud wins ties, scoped by `profileId`).
  Include all tables and meal photos in `FullBackupUseCase` /
  `RestoreRepository`, and append a **Nutrition & Hydration Summary** section
  (daily `kcal`, `P/C/F`, water total, and meal slot breakdown) to
  `PdfExportUseCase` reports.

## Validation bounds

All numeric inputs accept `.` or `,` decimal separators, validate in the active
display unit (`UnitSystem.METRIC` or `UnitSystem.IMPERIAL` using exact US
conversion constants `1 oz = 28.349523125 g` and `1 fl oz = 29.5735295625 ml`
against canonical metric caps), and store canonically in metric (`g`, `ml`,
`kcal`). Float inputs accept up to `2` decimal places (`0.01` precision);
quick-add calories, calorie goals, and metric `ml` water logs/goals use whole
integers (imperial `fl oz` water inputs accept up to `2` decimals and round to
integer `ml`).

| Field | Canonical Unit | Capture / Entry Range (inclusive) | Goal Range | Notes |
|---|---|---|---|---|
| Food name / Quick title | chars | `1..200` (trimmed, non-blank) | — | Required on catalog & quick-add items |
| Brand / Serving label | chars | `0..100` | — | Optional; if `defaultServingLabel` is non-blank, `defaultServingWeightG` is required |
| Default serving weight | `g` | `(0.0, 5000.0]` (`0.01` step) | — | Optional unless serving label is non-blank; first-time food selection defaults to `1 Serving` when present, else `100 g` |
| Energy (`per 100 g`) | `kcal` | `[0.0, 900.0]` (`0.01` step) | — | Pure lipid physical cap is `900 kcal / 100 g` |
| Protein / Carbs / Fat (`per 100 g`) | `g` | `[0.0, 100.0]` (`0.01` step) | — | Sum `protein + carbs + fat <= 105.0 g` (allows label rounding) |
| Fiber / Sugar (`per 100 g`) | `g` | `[0.0, 100.0]` (`0.01` step) | — | Optional, snapshotted onto `MealLogEntry`; `sugarPer100g <= carbsPer100g` when provided |
| Portion weight | `g` (`oz` / `Serving`) | `(0.0, 5000.0]` (`0.01` step) | — | Strictly positive; `Serving` mode validates `quantity * defaultServingWeightG <= 5000.0 g` |
| Quick-add meal energy | `kcal` (int) | `[0, 10000]` | `(0, 15000]` | Whole integer; default goal `2000 kcal` |
| Daily macro goals (`P`, `C`, `F`) | `g` | `[0.0, 2000.0]` (`0.01` step, quick-add) | `(0.0, 2000.0]` | Defaults `120 / 220 / 70 g` |
| Single water log | `ml` (`fl oz` display) | `(0, 5000]` (int `ml`) | `(0, 15000]` (int `ml`) | Default daily goal `2000 ml`; `"Undo last"` removes latest entry by `(timestamp DESC, createdAt DESC)` with `5 s` Snackbar Undo |
| Photos per meal entry | count | `0..5` | — | JPEG q80 via `MediaCompressionService` |
| Log date / timestamp | epoch ms | `[0, now()]` | — | Dates `>= 1970-01-01` and `<=` current wall-clock `now()` (`ERROR_FUTURE_DATE`); past-date slot defaults: `08:00` Breakfast, `13:00` Lunch, `19:00` Dinner, `16:00` Snack |

Built-in seeded staples (`isUserAdded = false`) reject edit, delete, and archive
operations; deleting any user-created custom food (`isUserAdded = true`) soft-archives
it (`isArchived = true`) and records a sync tombstone after the `5 s` Undo window.

## Non-functional requirements

- **Offline-first & Degradation:** Creating/editing meals from seeded staples,
  `Recent` foods, `My Foods`, cached barcodes, `Quick Add`, and `Water` works
  with zero network connectivity. Network failures on Open Food Facts never
  crash, block the UI thread, or lose in-progress input.
- **Performance:** Local catalog/recent search queries execute on `Dispatchers.IO`
  and emit results within `<= 100 ms` for `5 000` cached items; online search
  debounces at `350 ms` with a `5 s` socket/read timeout; `EatDiaryScreen`
  renders within the `16 ms` (`60 fps`) frame budget.
- **Privacy & Compliance:** Open Food Facts requests transmit only the scanned
  barcode or typed search query and the app `User-Agent` — never user profile
  data, timestamps, or health metrics. `CAMERA` permission is requested lazily
  only when the user taps **Scan Barcode**.
- **Database Migration Safety:** New Room entities and indices are introduced
  via a versioned, forward-compatible migration in
  `app/src/main/java/com/example/healthjournal/data/local/JournalDatabase.kt`
  with exported schema JSON (`exportSchema = true`) and migration tests.
- **Accessibility & Theme Parity:** Every progress ring, macro bar, meal slot
  header, barcode scanner button, and quick-water chip exposes TalkBack
  semantics, `>= 48dp` touch targets, and Light/Dark contrast parity.

## Acceptance criteria

- **AC-1 (Today & Navigation):** `MainScreen` renders the Nutrition & Water
  summary card with live `kcal`, `P/C/F`, and water progress for the active
  profile; tapping `+250 ml` (`+8 fl oz`) increments today's water in place;
  tapping the card or `More -> Eat Diary` opens `EatDiaryScreen`; tapping
  `+ Log -> Log Meal` opens the Add Food flow pre-selected to the time-of-day
  meal slot.
- **AC-2 (Catalog & Last-Used Portion Recall):** Searching a seeded or custom
  food, logging `150 g` into `Breakfast`, and selecting the same food the next
  day pre-fills `150 g` and recalculates `kcal / P / C / F` accurately.
- **AC-3 (Barcode Scan & Cache):** Scanning a valid EAN/UPC barcode fetches the
  product from Open Food Facts (with custom `User-Agent`), normalizes macros to
  `per 100 g`, caches it in Room, and resolves the second scan offline from
  Room without a network request.
- **AC-4 (Unknown Barcode / Offline Fallback):** Scanning an unknown barcode or
  scanning in airplane mode displays the `"Create Custom Food"` action with the
  barcode pre-populated; saving the custom food logs the meal and makes the
  barcode available offline.
- **AC-5 (Validation Bounds):** Inputs violating the **Validation bounds**
  table (e.g., `> 900 kcal/100g`, `protein + carbs + fat > 105 g/100g`,
  non-positive portion weight, or future date) block Save with localized inline
  error messages.
- **AC-6 (Snapshot Integrity):** Editing a custom food's `per 100 g` macros in
  `My Foods` affects future meal logs without altering `kcal / P / C / F` of
  meals logged on prior days.
- **AC-7 (Hydration & Unit Conversion):** Toggling `Settings` between Metric
  and Imperial converts food portions (`g` ↔ `oz`) and water intake/goals
  (`ml` ↔ `fl oz`) cleanly through `UnitConverter` without mutating stored
  metric values.
- **AC-8 (Delete & Undo):** Deleting a meal item or tapping `"Undo last"` on
  water updates daily totals immediately and restores the record if undone
  within `5 s`.
- **AC-9 (History & Profile Isolation):** Logged meals surface `#Nutrition`
  filtering in `HistoryScreen` and `Recent Activity`; switching sibling
  profiles via `ProfileSwitcher` isolates meal logs, water logs, recent foods,
  and daily nutrition goals.
- **AC-10 (Sync, Backup & PDF Export):** Meal logs, user custom foods, water
  logs, and nutrition goals round-trip across Google Drive sync and full ZIP
  backup/restore, and render in exported PDF summaries; EN and RU string
  resources have 100% parity.

## Out of scope

- Android Health Connect `NutritionRecord` and `HydrationRecord` two-way sync
  (deferred to v2).
- AI vision calorie/macro estimation from meal photographs.
- Multi-ingredient recipe yield weight loss (cooking evaporation math) beyond
  custom food definitions.
- Intermittent fasting timers and push-notification meal reminders.
- Home-screen Android AppWidgets or Wear OS tiles.

## Cross-references

- `Docs/psd/eat-diary.md` — the specification (added when the feature is built).
- `Docs/tests/eat-diary.md` — the test cases (added when the feature is built).
- `Docs/prd/today-dashboard.md` — Today overview cards, Recent Activity, `+ Log` FAB, and `More` tab.
- `Docs/prd/workout-presets.md` — seeded local catalog and unified `LazyColumn` form patterns.
- `Docs/prd/unit-conversion.md` — display-layer Metric/Imperial conversion contract.
- `Docs/prd/hashtags.md` — entry-kind auto-tagging (`#Nutrition`).
- `Docs/prd/photos-media.md` — `MediaCompressionService` photo capture, sync remap, and cleanup.
- `Docs/prd/profiles-for-siblings.md` — multi-profile data isolation via `profileId`.
- `Docs/prd/drive-sync.md` — Google Drive LWW merge and tombstone sync.
- `Docs/prd/export.md` — PDF report and ZIP export integration.
- `Docs/prd/restore-from-backup.md` — full backup and restore schema contract.
- [[data-layer]] — Room database, DAOs, entities, and migrations.
- [[ui-layer]] — Compose screens, bottom sheets, and medical color theme.
- [[sync-engine]] — Drive sync payload codecs and merge rules.
- [[export-restore]] — PDF/ZIP export and full backup/restore pipeline.

## Sources

- `app/src/main/java/com/example/healthjournal/ui/screens/MainScreen.kt` — Today dashboard hosting the Nutrition overview card and Recent Activity feed.
- `app/src/main/java/com/example/healthjournal/ui/components/QuickLogBottomSheet.kt` — `+ Log` quick-entry bottom sheet hosting the `Log Meal` shortcut.
- `app/src/main/java/com/example/healthjournal/MainActivity.kt` — navigation graph and manual ViewModel factory wiring.
- `app/src/main/java/com/example/healthjournal/data/local/JournalDatabase.kt` — Room database and versioned schema migration owner.
- `app/src/main/java/com/example/healthjournal/data/local/BuiltInExerciseCatalog.kt` — reference pattern (`ExerciseCatalogSeeder`) for seeding the offline food catalog.
- `app/src/main/java/com/example/healthjournal/data/GoalsRepository.kt` — per-profile goal persistence extended for daily calorie, macro, and water targets.
- `app/src/main/java/com/example/healthjournal/data/local/UnitConverter.kt` — shared Metric/Imperial converter to extend with `g`/`oz` and `ml`/`fl oz` helpers.
- `app/src/main/java/com/example/healthjournal/ui/theme/Color.kt` — light/dark medical color tokens hosting `TodayNutritionAccent`.
- `app/src/main/java/com/example/healthjournal/domain/HashtagParser.kt` — entry-kind auto-tag mapping extended for `Nutrition`.
- `app/src/main/java/com/example/healthjournal/data/JournalTag.kt` — canonical tag enum extended for `Nutrition`.
- `app/src/main/java/com/example/healthjournal/media/MediaCompressionService.kt` — JPEG quality-80 compression and sandboxed `filesDir/photos` storage for meal photos.
- `app/src/main/java/com/example/healthjournal/sync/SyncWorker.kt` — Google Drive sync worker extended for nutrition, custom catalog, and water payloads.
- `app/src/main/java/com/example/healthjournal/export/FullBackupUseCase.kt` — full backup archive producer extended for Eat Diary tables.
- `app/src/main/java/com/example/healthjournal/export/RestoreRepository.kt` — backup restore importer extended for Eat Diary tables.
- `app/src/main/java/com/example/healthjournal/export/PdfExportUseCase.kt` — clinical PDF report generator extended with Nutrition & Hydration summaries.
