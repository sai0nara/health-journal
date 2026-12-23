# Back to Top Button Across History Lists — Product Specification

> Hoist `LazyListState` and host a shared Material 3 `SmallFloatingActionButton` (`BackToTopFab`) governed by pure domain policy (`BackToTopPolicy`) across the four chronological history lists without touching persistence, ViewModels, or sync.

Last updated: 2026-12-22

## Overview

This specification defines the implementation that satisfies `Docs/prd/history-back-to-top.md`. All scroll state lives transiently in Jetpack Compose UI memory, paired with a pure Kotlin policy object so visibility, animator-scale fallback, scroll dispatch, and `Bundle`-safe context-reset comparisons are exhaustively unit-testable outside the UI exclusion rules in `app/build.gradle.kts`.

## Architecture

- **Pure Domain Policy (`app/src/main/java/com/example/healthjournal/domain/BackToTopPolicy.kt`):**
  - Centralizes visibility gating (`shouldShow`), `Settings.Global.ANIMATOR_DURATION_SCALE` fallback and reduced-motion detection (`effectiveAnimatorScale`, `isReducedMotion`, `enterDurationMs`, `exitDurationMs`), tap dispatch resolution (`resolveTapAction` returning `BackToTopScrollAction`), and collision-free `ArrayList<String>` context-key encoders plus `evaluateContextSync`.
  - Contains no Android or Compose imports, keeping it directly measurable under JVM JaCoCo coverage.
- **Shared Compose Component & Controller (`app/src/main/java/com/example/healthjournal/ui/components/BackToTopFab.kt`):**
  - `rememberBackToTopState` holds the hoisted `LazyListState`, wraps mutable boolean inputs (`listIsNotEmpty`, `isInlinePanelExpanded`) in `rememberUpdatedState` before reading them inside `remember(listState) { derivedStateOf { ... } }`, tracks a synchronous single-`Job` reference (`scrollToTopJob`), and persists the last-applied context key via `rememberSaveable` with a custom `Bundle`-safe `ContextKeySaver` (`ArrayList<String>?`).
  - `LocalAnimatorScaleOverride` and `AnimatorScaleOverride` provide a deterministic Compose test seam over `readSystemAnimatorDurationScale`.
  - `BackToTopFab` renders a Material 3 `SmallFloatingActionButton` inside `AnimatedVisibility` (fade + scale), binds semantic theme tokens (`secondaryContainer` / `onSecondaryContainer`), resolves `R.string.history_cd_back_to_top`, emits zero haptic feedback on tap, exposes `BACK_TO_TOP_FAB_TAG`, and releases focus only when the FAB itself held focus at hide time.
- **Four-Screen Integration:**
  - `HistoryScreen.kt`: hoists `rememberLazyListState()` above the empty-state branch, suppresses both FABs while `isCalendarExpanded` is true, stacks `BackToTopFab` above `history_add_entry_fab` via `BACK_TO_TOP_FAB_VISUAL_GAP`, and resets scroll on `(activeProfileId, searchQuery, selectedTags, dateFilter, isAscending)`.
  - `ArchiveScreen.kt`: hoists `rememberLazyListState()`, places `BackToTopFab` standalone in `Scaffold.floatingActionButton` for both normal and `isSelectionMode` browsing, and resets scroll on `(activeProfileId, archiveSearchQuery, selectedTags)` while preserving `selectedIds`.
  - `VitalsScreen.kt`: hoists `rememberLazyListState()`, stacks `BackToTopFab` above `vitals_fab_log` via `BACK_TO_TOP_FAB_VISUAL_GAP`, and resets scroll on `(activeProfileId, selectedMetric, selectedWindow)`.
  - `MeasurementsScreen.kt`: hoists `rememberLazyListState()`, stacks `BackToTopFab` above `measurements_add_fab` via `BACK_TO_TOP_FAB_VISUAL_GAP`, skips reset comparison while `activeProfile` is transiently `null`, resets scroll only when a non-null profile ID changes, and preserves scroll when switching chart tabs (`selectedTab`).
  - Material 3 `Scaffold` anchors the FAB or stacked FAB column above `TodayBottomBar` and positions `SnackbarHost` Undo bars above the entire FAB stack with zero overlap, while `FabPosition.End` and `Alignment.End` auto-mirror under RTL.

## Data flow

1. **User scrolls:** `LazyListState.firstVisibleItemIndex` updates inside `derivedStateOf` without recomposing the screen on intra-item pixel deltas; `BackToTopPolicy.shouldShow` transitions `BackToTopFab` visibility once past the threshold.
2. **User taps `BackToTopFab`:** `rememberBackToTopState` invokes `BackToTopPolicy.resolveTapAction` with current visibility, active `scrollToTopJob` state, `firstVisibleItemIndex`, and resolved animator scale.
   - Hidden or active job: tap is ignored (`BackToTopScrollAction.Ignore`).
   - Reduced motion (`effectiveAnimatorScale <= 0.0f`): launches `scrollToItem(0, 0)` with zero animation (`InstantJump`).
   - Shallow scroll: launches `animateScrollToItem(0, 0)` (`AnimatedDirect`).
   - Deep scroll: snaps to the pre-snap index before calling `animateScrollToItem(0, 0)` (`PreSnapThenAnimate`).
3. **Manual drag interruption:** Starting a touch drag or fling during programmatic scrolling cancels `scrollToTopJob` in place via Compose `MutatorMutex` (`MutatePriority.UserInput`); `CancellationException` is not swallowed, so the list remains where the user dragged it.
4. **Context change or recreation:** `LaunchedEffect(contextKey)` evaluates `BackToTopPolicy.evaluateContextSync(savedContextKey, contextKey)`:
   - Transient `null` key (`MeasurementsScreen`) or initial mount: stores/retains saved key with no scroll reset.
   - Matching saved key (rotation, process death, detail push/Back, bottom-tab `saveState`/`restoreState`): preserves scroll position and FAB visibility.
   - Differing saved key: persists the new key, cancels any active `scrollToTopJob`, and executes `listState.scrollToItem(0, 0)`.

## Components

| Component | File | Responsibility |
|---|---|---|
| Pure domain policy | `app/src/main/java/com/example/healthjournal/domain/BackToTopPolicy.kt` | Visibility threshold, animator-scale resolution, scroll dispatch plan, and `Bundle`-safe context-key encoding/comparison |
| Shared FAB & controller | `app/src/main/java/com/example/healthjournal/ui/components/BackToTopFab.kt` | `rememberBackToTopState`, `ContextKeySaver`, `LocalAnimatorScaleOverride`, `BACK_TO_TOP_FAB_VISUAL_GAP`, and `BackToTopFab` composable |
| History feed host | `app/src/main/java/com/example/healthjournal/ui/screens/HistoryScreen.kt` | Hoisted `LazyListState`, `history_list` tag, calendar suppression, stacked FAB, Undo snackbar, and `SwipeToArchiveWrapper` scroll lock |
| Archive host | `app/src/main/java/com/example/healthjournal/ui/screens/ArchiveScreen.kt` | Hoisted `LazyListState`, standalone FAB, and multi-select preservation |
| Vitals host | `app/src/main/java/com/example/healthjournal/ui/screens/VitalsScreen.kt` | Hoisted `LazyListState`, `vitals_history_list` tag, stacked FAB above `vitals_fab_log`, and metric/window reset |
| Measurements host | `app/src/main/java/com/example/healthjournal/ui/screens/MeasurementsScreen.kt` | Hoisted `LazyListState`, `measurements_list` and `measurements_add_fab` tags, stacked FAB, `null`-profile guard, and chart-tab preservation |
| Localized label | `app/src/main/res/values/strings.xml`, `app/src/main/res/values-ru/strings.xml` | EN/RU `history_cd_back_to_top` accessibility label |

## Edge cases & failure handling

| Condition | Behaviour |
|---|---|
| Empty list, short list, or tall viewport | `derivedStateOf` keeps `BackToTopFab` hidden whenever fewer than the threshold number of entry cards have scrolled off-screen; headers and charts stay outside `LazyColumn` |
| Unset, `null`, `NaN`, or unreadable `Settings.Global.ANIMATOR_DURATION_SCALE` | `runCatching` catches failures and `BackToTopPolicy.effectiveAnimatorScale` falls back to default scale |
| Reduced motion (`<= 0.0f`) or slow motion (`> 1.0f`) | Reduced motion uses instant `scrollToItem(0, 0)` and zero-duration transitions; slow motion runs the animated path honoring Android's duration multiplier |
| Deep list scrolling | `PreSnapThenAnimate` snaps near the top before animating to `(0, 0)` to bound travel time |
| Duplicate or exit-frame taps and manual drags | Single `scrollToTopJob` plus visibility check ignores duplicate/exit taps; `MutatorMutex` cancels programmatic scroll in place on drag without crash or snap-back |
| `HistoryCalendarPanel` expansion vs separate-window modals | Inline calendar panel suppresses both FABs; context edits while open still reset scroll; modal sheets, dialogs, and dropdowns trap input/focus in separate Android windows |
| `MeasurementsScreen` transient `null` profile and tab switches | `measurementsContextKey` returns `null` when `activeProfile` is `null`, skipping reset comparison; switching chart tabs does not change the context key |
| `ArchiveScreen` multi-select mode | `selectedIds` is excluded from `archiveContextKey`, so toggling selection or tapping `BackToTopFab` preserves selected items |
| Dynamic insertions, sync updates, and `Undo` | Stable `entry_id` item keys anchor `LazyListState` to the visible item without resetting when context keys are unchanged |
| `SwipeToArchiveWrapper` during programmatic scroll | Programmatic scroll keeps `listState.isScrollInProgress == true`, locking horizontal swipe-to-archive gestures |
| Undo `Snackbar` and `TodayBottomBar` | Material 3 `Scaffold` anchors the FAB stack above `TodayBottomBar` and lifts the `Snackbar` above the full FAB stack with zero overlap |
| Focus release on hide | `BackToTopFab` calls `focusManager.clearFocus()` only if it held focus when transitioning hidden, preventing focus loss while typing in `SharedSearchBar` |

## Dependencies

- Jetpack Compose Foundation (`LazyColumn`, `LazyListState`, `rememberSaveable`).
- Jetpack Compose Animation (`AnimatedVisibility`, `fadeIn`/`fadeOut`, `scaleIn`/`scaleOut`).
- Jetpack Compose Material 3 (`SmallFloatingActionButton`, `Scaffold`, `SnackbarHost`, `MaterialTheme`).
- Android platform API `Settings.Global.ANIMATOR_DURATION_SCALE` (no permissions, network calls, Room migrations, or new libraries).

## Cross-references

- `Docs/prd/history-back-to-top.md` — the requirements this specification implements.
- `Docs/tests/history-back-to-top.md` — the test cases that verify this design.
- `Docs/prd/history-feed.md` — baseline History and Archive feed requirements.
- `Docs/prd/calendar-history.md` — inline `HistoryCalendarPanel` behavior on `HistoryScreen`.
- `Docs/prd/swipe-to-archive-safety.md` — `SwipeToArchiveWrapper` scroll lock during programmatic scroll.
- `Docs/prd/vitals-trends.md` — Vitals & Trends readings list and `vitals_fab_log`.
- `Docs/prd/body-measurements.md` — Body Measurements history list requirements.
- `Docs/prd/move-add-measurement-button.md` — primary add-measurement FAB placement on `MeasurementsScreen`.
- [[ui-layer]] — Compose screen, component, and theme architecture.

## Sources

- `app/src/main/java/com/example/healthjournal/domain/BackToTopPolicy.kt` — pure visibility, scale resolution, scroll dispatch, and context-key policy.
- `app/src/main/java/com/example/healthjournal/ui/components/BackToTopFab.kt` — shared FAB, `rememberBackToTopState`, `ContextKeySaver`, and animator-scale seam.
- `Docs/prd/history-back-to-top.md` — requirements this specification implements.
- `Docs/tests/history-back-to-top.md` — test cases verifying this design.
- `app/src/main/java/com/example/healthjournal/ui/screens/HistoryScreen.kt` — hoisted `LazyListState`, calendar suppression, stacked FAB, and Undo snackbar.
- `app/src/main/java/com/example/healthjournal/ui/screens/ArchiveScreen.kt` — hoisted `LazyListState`, standalone FAB, and multi-select preservation.
- `app/src/main/java/com/example/healthjournal/ui/screens/VitalsScreen.kt` — hoisted `LazyListState`, stacked FAB above `vitals_fab_log`, and metric/window reset.
- `app/src/main/java/com/example/healthjournal/ui/screens/MeasurementsScreen.kt` — hoisted `LazyListState`, stacked FAB above `measurements_add_fab`, `null`-profile guard, and chart-tab preservation.
- `app/src/main/java/com/example/healthjournal/ui/components/TodayBottomBar.kt` — persistent bottom bar cleared by `Scaffold` with no-op active-tab re-tap.
- `app/src/main/java/com/example/healthjournal/ui/theme/Color.kt` — semantic Light/Dark Material 3 color schemes.
- `app/src/main/res/values/strings.xml` — English `history_cd_back_to_top` string resource.
- `app/src/main/res/values-ru/strings.xml` — Russian `history_cd_back_to_top` string resource.
- `Docs/index.md` — feature documentation catalog.
