# Spec: Back to Top Button Across History Lists

Track type: Feature. Source of truth: `Docs/prd/history-back-to-top.md` (`G1`–`G23`, `V1`–`V3` resolved). QA artifacts: `qa-artifacts/2026-12-22-history-back-to-top/`. Branch: `feat/history-back-to-top`.

## Overview
Hoist `LazyListState` across the four non-paginated chronological history `LazyColumn` screens (`HistoryScreen`, `ArchiveScreen`, `VitalsScreen`, `MeasurementsScreen`) and add a shared Material 3 `SmallFloatingActionButton` (`BackToTopFab`) in each screen's `Scaffold.floatingActionButton` slot to return to `(index = 0, scrollOffset = 0)` in one tap.

## Functional Requirements
1. **Shared `BackToTopFab` (`FR-1`, `FR-8`):** `SmallFloatingActionButton` (`40.dp` container, `>= 48.dp × 48.dp` touch target, `secondaryContainer` / `onSecondaryContainer`, `Icons.Default.KeyboardArrowUp`, `testTag = "back_to_top_fab"`, `history_cd_back_to_top` EN `"Back to top"` / RU `"Наверх"`, zero tap haptics). `AnimatedVisibility` uses `fadeIn() + scaleIn(0.8f)` (`150 ms`) and `fadeOut() + scaleOut(0.8f)` (`100 ms`), or `0 ms` when `effectiveAnimatorScale <= 0.0f`. Clicks are ignored when `!showBackToTop` or `scrollToTopJob?.isActive == true`.
2. **Entry-Only `LazyColumn` & `Scaffold` Stacking (`FR-2`, `FR-3`, `G23`):** Hoist `rememberLazyListState()` to screen scope on all 4 screens with stable `key = { it.entry_id }` (headers/charts stay outside `LazyColumn`). Stack `BackToTopFab` `12.dp` above the `56.dp` primary FAB (`8.dp` touch-target gap) on `HistoryScreen`, `VitalsScreen`, and `MeasurementsScreen`; place standalone at bottom-end on `ArchiveScreen` (normal & `isSelectionMode`). `FabPosition.End` / `Alignment.End` auto-mirror in RTL; `Scaffold` clears `TodayBottomBar`, shifts above Undo `Snackbar`s, and keeps default window-inset behavior when `SharedSearchBar` opens the IME (`G23`).
3. **Visibility & Suppression (`FR-4`):** `derivedStateOf { listIsNotEmpty && listState.firstVisibleItemIndex >= 3 }` (and `!isCalendarExpanded` on `HistoryScreen`). Separate-window modal sheets, dialogs, and `DropdownMenu` scrim input and trap focus without extra flags.
4. **Scroll Dispatch, Scale Domain & Drag Cancel (`FR-5`):** Explicit button tap only (`TodayBottomBar` active-tab re-tap stays a no-op). Default unset/`null` `Settings.Global.ANIMATOR_DURATION_SCALE` to `1.0f`; `<= 0.0f` calls `scrollToItem(0, 0)` (`0 ms`); `> 0.0f` cancels active fling and runs `scrollToItem(15, 0)` + `animateScrollToItem(0, 0)` when `index > 15` or `animateScrollToItem(0, 0)` for `3..15`. Manual user drag cancels `scrollToTopJob` in place via `MutatePriority.UserInput`.
5. **Context Reset, Lifecycle & Null-Profile Guard (`FR-6`, `FR-7`, `G21`, `G22`):** Auto-reset `scrollToItem(0, 0)` when `Bundle`-safe `rememberSaveable` context key changes: `HistoryScreen` `(activeProfileId, searchQuery, selectedTags, dateFilter, isAscending)`, `ArchiveScreen` `(activeProfileId, archiveSearchQuery, selectedTags)`, `VitalsScreen` `(activeProfileId, selectedMetric, selectedWindow)`, `MeasurementsScreen` `activeProfile?.id` (skipping comparison while `activeProfile == null` per `G21`; switching `MeasurementsScreen` `selectedTab` preserves scroll). Preserve scroll across rotation, OS process death, detail push/Back (`AddEntryScreen`, `EatDiaryScreen`, `ArchiveScreen`), bottom-tab `saveState`/`restoreState` (`G22`), `ArchiveScreen` `selectedIds` toggles, and item-key-anchored insertions/sync/`Undo`. Popped non-tab destinations (`MeasurementsScreen`, `ArchiveScreen`) start at `(0, 0)` on fresh forward entry (`G22`).

## Non-Functional Requirements
- Zero intra-item pixel scroll recomposition (`<= 16 ms` / `60 fps`); `<= 500 ms` completion on `>= 500` rows at `0.0f < scale <= 1.0f`; `> 1.0f` honors system multiplier.
- `>= 80%` JaCoCo New Code unit-test coverage via pure domain helper `domain/BackToTopPolicy.kt`; zero Room, DAO, ViewModel `StateFlow`, or sync changes.

## Acceptance Criteria
- `AC-1`..`AC-12` in `Docs/prd/history-back-to-top.md` pass across JVM unit tests and emulator Compose UI tests; `wiki/lint.py` exits `0`.

## Out of Scope
Active bottom-tab re-tap scroll-to-top; non-history screens; thumb scrubbers or sticky date headers.
