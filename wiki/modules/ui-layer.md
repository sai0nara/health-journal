# UI Layer

> The Jetpack Compose (Material 3) screens, reusable components, and theme that make up the app's interface.

Last updated: 2026-12-30

## What lives here

The `ui` package holds the entire interface: `ui/screens` for the full screens,
`ui/components` for reusable composables, and `ui/theme` for the Material 3 theme
and color system.

Screens are driven by the [[viewmodel-layer]]: they read state from a ViewModel's
`StateFlow` and forward user intentions (clicks, submits) back to it. Screens do not
touch repositories or DAOs directly.

## Workout hub session screen

`WorkoutScreen` is the single screen behind the catalog, configuration, the active
session, and the summary:

- **Catalog and configuration** — a scrollable catalog of the 10 workout types
  (source of truth: the `WorkoutType` catalog in the domain layer) and a per-type
  configuration step that asks for the type's target (distance or duration).
- **Active session** — a 3-2-1 countdown before the timer, then per-type controls:
  the HIIT screen shows the interval phase indicator and round counter with a
  "Next interval" button; the Fitness screen shows the set-matrix editor
  (add exercise, per-exercise weight/reps and "Add set") plus the between-sets rest
  timer; the rest rely on the elapsed-time timer and pause. A routine's optional
  warm-up appears as a timed panel with its name, remaining time, and Skip;
  Pause is disabled while the warm-up is running.
- **Preset routine execution** — starting a preset builds a planned set matrix
  (planned targets + catalog defaults per exercise); each set row edits
  weight/reps and checks off completion. Sets must complete in order (a skipped
  set blocks the ones after it), the +/- quick-increment pad acts on the last
  focused set even while its field is focused, swapping takes the swapped-in
  movement's catalog default plan, and the routine's preset name is stored on the
  session for its history/journal card. The preset editor carries an optional
  warm-up section (enable toggle, name, duration in minutes) with inline
  validation resolved through string resources; the library row shows a compact
  warm-up summary. Completing the
  last pending planned set opens a "Finish routine?" dialog: Finish runs the
  normal finish flow, Keep going only dismisses; the dialog is transient and
  never shown for manual strength, HIIT, or recovered sessions.
- **Summary** — elapsed time and calories, plus Fitness tonnage and HIIT
  rounds/intervals, with the finished session also journaled. When the routine
  had a warm-up, one line shows its name, planned minutes, and completed/skipped
  outcome.
- **Manual log** — logging a past workout, with per-type extras (laps for Swimming,
  movement counts for Calisthenics).

The summary and controls are driven from the viewmodel's `WorkoutUiState` (see
[[viewmodel-layer]]); the countdown and rest timer advance through the viewmodel's
`advanceTime`, keeping the composed UI deterministic under test.

## Profiles in the UI

Every root screen and the entry/personal-card/workout/preset/export surfaces receive
a `profileSwitcher` slot plus an `onSwitchProfile` callback. `MainActivity` supplies
the real switcher: the active profile's initials and name, a dropdown of active
profiles, and a Manage Profiles destination. The Manage Profiles screen owns create,
edit, archive/restore, typed-name permanent delete, relationship, and accent-color
flows; the last active profile and the one-Self rule are enforced by the
[[data-layer]] repository, not by the UI.

Switching is guarded when leaving would lose work or corrupt a session. `AddEntry`
and `PersonalCard` prompt before discarding a dirty draft; `PresetLibrary` does the
same while editing. `Workout` disables the chip outside idle/configuration/summary
states, `Export` disables it while generating, and `Archive` hides it in selection
mode. `PersonalCard` and `PresetLibrary` also disable it while a save is in flight.
An accepted switch navigates back to the dashboard so root tabs reload against the
new active profile.

## Key areas

- **Screens** — `MainScreen` (Today Dashboard), `EatDiaryScreen` (daily calorie ring, macro bars, hydration tracker, and 4 meal slots), `MoreScreen`, `AddEntryScreen`, `HistoryScreen`, `ArchiveScreen`, `VitalsScreen`,
  `MeasurementsScreen`, `PersonalCardScreen`, `WorkoutScreen`, plus the
  export and restore screens in the [[export-restore]] feature.
- **Components** — reusable pieces such as `TodayBottomBar`, `QuickLogBottomSheet` (with an in-sheet 5-vital picker launching `VitalLogSheet` directly over `MainScreen`), `AddFoodBottomSheet`, `BarcodeScannerSheet` (CameraX preview + bundled ML Kit EAN/UPC decoding via `MlKitBarcodeAnalyzer`), `CustomFoodSheet`, `NutritionGoalsSheet`, `ProfileSwitcher`, `JournalEntryItem`, `RichTextToolbar`, `AboutAppDialog`,
  `MeasurementEntrySheet`, `VitalLogSheet`, `VitalsEntrySheet`, `VitalsFieldsEditor` (plus `CategoryVitalsFieldsEditor`),
  `ParamTrendChart`, `SharedSearchBar`, and `BackToTopFab`.
- **Theme** — a custom material theme and the medical color system under `ui/theme`.

Long journal entries are truncated in the list with a "Show More" interaction point,
exercised by the truncation UI test on the instrumented stack.

Journal cards render each stored vital — blood pressure, heart rate, blood glucose,
body temperature, SpO2, and sleep — as a chip with its display unit, plus an
`Add vitals` / `Edit vitals` action on non-archived entries. The action opens
`VitalsEntrySheet` scoped to one `VitalCategory` at a time (defaulting to the
first populated category on the entry, allowing `Systolic`, `Diastolic`, and
optional `Heart Rate` together only in `Blood Pressure` mode, and auto-focusing
the cursor on the first field via `RequestFirstFieldFocusOnExpanded`); `VitalLogSheet`
shares `CategoryVitalsFieldsEditor` and adds Date + Time selection from `VitalsScreen`
and `MainScreen`. `AddEntryScreen` embeds the full multi-field `VitalsFieldsEditor`
inline without auto-focusing vitals on open, alongside a read-only sleep value, and
archived entries render the values read-only. All surfaces format through
`ValidateVitals` with the `UnitSettings` preference, keeping metric and imperial
display consistent.

The dashboard (`MainScreen`) top app bar carries the bundled app logo
(`app/src/main/res/drawable-nodpi/app_logo.png`) next to the title and `ProfileSwitcher` (which also exposes `Personal Card`); the same artwork
backs the launcher icon via the `mipmap-*` resources. `MainScreen` renders glanceable Today's Overview cards (Vitals carousel, Workouts weekly progress ring, Measurements sparkline, and the full-width `NutritionSummaryCard` with 1-tap quick water), a Recent Activity timeline (including consolidated `#Nutrition` rows), a `+ Log` FAB opening `QuickLogBottomSheet` (with `"Log Meal"` slot preselection), and the persistent 4-tab `TodayBottomBar` (`Today`, `History`, `Trends`, `More`). `MoreScreen` hosts `Settings`, `Export Data`, `Presets`, `Eat Diary`, and `About`, while the History top bar overflow exposes `Archive`. `AboutAppDialog` renders `BuildConfig.VERSION_NAME`, `BuildConfig.VERSION_CODE`, `BuildConfig.BUILD_TIMESTAMP`, and `BuildConfig.BUILD_TYPE` while launcher `app_name` stays version-free. Non-archived History cards use a custom `SwipeToArchiveWrapper`
backed by `SwipeArchivePolicy` (50% width threshold, horizontal axis lock, scroll
guard, armed haptic/visual state) alongside a card long-press `"Archive"` menu item,
a TalkBack custom accessibility action, and a long/indefinite Undo snackbar.

All four chronological history lists (`HistoryScreen`, `ArchiveScreen`, `VitalsScreen`,
and `MeasurementsScreen`) hoist `rememberLazyListState()` outside their empty branches
with stable `entry_id` keys and expose the shared `BackToTopFab` (`rememberBackToTopState`
in `ui/components/BackToTopFab.kt`) governed by `BackToTopPolicy`
(`domain/BackToTopPolicy.kt`). Visibility uses `derivedStateOf` over the entry-only
`LazyColumn`, plus inline `HistoryCalendarPanel` suppression on `HistoryScreen`.
History, Vitals, and Measurements stack the `SmallFloatingActionButton` above their
primary capture FABs, while Archive hosts it standalone (including selection mode).
`Bundle`-safe `rememberSaveable` context keys reset scroll on filter/sort/metric/window/profile
changes while preserving scroll across rotation, process death, Archive multi-select,
Measurements chart-tab switches, and transient `null` profiles on `MeasurementsScreen`.
Scroll dispatch reads `Settings.Global.ANIMATOR_DURATION_SCALE` (with a Compose test
override seam) to choose between instant reduced-motion jump, direct animation, and
deep-list pre-snap plus animation.

## Cross-references

- [[viewmodel-layer]] — the state and logic behind every screen.
- [[data-layer]] — the persistence the screens ultimately read.
- [[instrumented]] — screens are covered by Compose UI tests.

## Sources

- `app/src/main/java/com/example/healthjournal/ui/screens/HistoryScreen.kt` — the main history feed screen, hoisted `LazyListState`, `BackToTopFab` stacking, and `SwipeToArchiveWrapper`; its empty state names the active profile.
- `app/src/main/java/com/example/healthjournal/ui/screens/ArchiveScreen.kt` — archived entries screen with hoisted `LazyListState`, standalone `BackToTopFab`, and multi-select preservation.
- `app/src/main/java/com/example/healthjournal/ui/screens/VitalsScreen.kt` — per-metric vitals trends and history screen with hoisted `LazyListState` and `BackToTopFab` stacking.
- `app/src/main/java/com/example/healthjournal/domain/SwipeArchivePolicy.kt` — pure swipe-to-archive threshold, release, and axis-lock policy.
- `app/src/main/java/com/example/healthjournal/domain/BackToTopPolicy.kt` — pure back-to-top visibility, scale, dispatch, and context-key policy.
- `app/src/main/java/com/example/healthjournal/ui/components/BackToTopFab.kt` — shared `SmallFloatingActionButton` and `rememberBackToTopState` controller.
- `app/src/main/java/com/example/healthjournal/ui/screens/AddEntryScreen.kt` — the entry create/edit/read-only screen with inline manual vitals; it captures the target profile when the form opens and confirms the target profile before Health Connect import.
- `app/src/main/java/com/example/healthjournal/ui/screens/MeasurementsScreen.kt` — body measurements and goals screen; its empty state names the active profile.
- `app/src/main/java/com/example/healthjournal/ui/components/JournalEntryItem.kt` — the entry card with vitals chips and the quick-add action.
- `app/src/main/java/com/example/healthjournal/ui/components/VitalLogSheet.kt` — standalone single-category vital logging sheet with Date+Time pickers and cursor auto-focus.
- `app/src/main/java/com/example/healthjournal/ui/components/VitalsEntrySheet.kt` — single-category card quick-add/edit sheet with partial patching.
- `app/src/main/java/com/example/healthjournal/ui/components/VitalsFieldsEditor.kt` — shared multi-field (`VitalsFieldsEditor`) and single-category (`CategoryVitalsFieldsEditor`) manual-vitals editors plus focus helper.
- `app/src/main/java/com/example/healthjournal/domain/ValidateVitals.kt` — vitals validation and display formatting.
- `app/src/main/java/com/example/healthjournal/ui/screens/MainScreen.kt` — the Today dashboard screen, overview cards (including Nutrition & Water), recent activity timeline, and branded top bar.
- `app/src/main/java/com/example/healthjournal/ui/screens/EatDiaryScreen.kt` — daily Eat Diary nutrition ring, macro bars, hydration tracker, and 4 meal slots.
- `app/src/main/java/com/example/healthjournal/ui/components/AddFoodBottomSheet.kt` — unified Add Food / Online Search / Quick Add / Scanner sheet.
- `app/src/main/java/com/example/healthjournal/ui/components/BarcodeScannerSheet.kt` — lazy `CAMERA` permission rationale and CameraX + ML Kit barcode scanner sheet.
- `app/src/main/java/com/example/healthjournal/media/MlKitBarcodeAnalyzer.kt` — CameraX `ImageAnalysis.Analyzer` wrapping bundled ML Kit EAN/UPC scanning.
- `app/src/main/java/com/example/healthjournal/ui/components/CustomFoodSheet.kt` — user custom food form with optional barcode pre-fill.
- `app/src/main/java/com/example/healthjournal/ui/components/NutritionGoalsSheet.kt` — daily calorie, macro, and water target bottom sheet.
- `app/src/main/java/com/example/healthjournal/ui/screens/MoreScreen.kt` — secondary tools destination under the `More` bottom tab.
- `app/src/main/java/com/example/healthjournal/ui/components/AboutAppDialog.kt` — About dialog showing version name, version code, build timestamp, and build type.
- `app/src/main/java/com/example/healthjournal/ui/components/TodayBottomBar.kt` — persistent 4-tab bottom navigation bar.
- `app/src/main/java/com/example/healthjournal/ui/components/QuickLogBottomSheet.kt` — quick-entry bottom sheet opened by the Today `+ Log` FAB.
- `app/src/main/java/com/example/healthjournal/ui/components/ProfileSwitcher.kt` — top-bar profile switcher chip and dropdown (`Personal Card` and `Manage Profiles`).
- `app/src/main/java/com/example/healthjournal/ui/screens/WorkoutScreen.kt` — the workout hub, session screen, warm-up panel, summary, and manual-log dialog; switching is blocked while a session is live.
- `app/src/main/java/com/example/healthjournal/ui/screens/PresetLibraryScreen.kt` — the preset library and warm-up editor.
- `app/src/main/java/com/example/healthjournal/ui/screens/PersonalCardScreen.kt` — the personal card and its edit/switch guard.
- `app/src/main/java/com/example/healthjournal/ui/screens/ExportScreen.kt` — export options including PDF active-profile selection; switching is blocked while an export generates.
- `app/src/main/java/com/example/healthjournal/MainActivity.kt` — owns the profile switcher slot, switch navigation, Manage Profiles route, and Smartwatch Companion settings wiring.
- `app/src/main/java/com/example/healthjournal/ui/screens/SettingsScreen.kt` — host screen for app settings including the Smartwatch Companion connection status, bound-profile switcher, disconnected confirmation dialog, and Sync Now action.
- `app/src/main/java/com/example/healthjournal/ui/format/AndroidWarmupHistoryFormatter.kt` — resource-backed formatter for the persisted warm-up history line.
- `app/src/main/java/com/example/healthjournal/ui/theme` — theme and color system sources.

Back to [[overview]]
