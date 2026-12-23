# Implementation Plan: Back to Top Button Across History Lists

Spec: `./spec.md`. Source PRD: `Docs/prd/history-back-to-top.md`. TDD per `conductor/workflow.md` (`>80%` JaCoCo New Code coverage on JDK 25 + emulator Compose UI tests). Branch: `feat/history-back-to-top`.

## Phase 1: QA Suite Finalization, Pure Domain Policy & Localization
- [x] Task: Finalize QA Stage 3–5 artifacts (`test-suite.md` and `coverage-report.md`) from approved `qa-artifacts/2026-12-22-history-back-to-top/test-model.md`
    - [x] Approve Stage 2 gate and generate risk-scored test cases and RTM coverage audit in `qa-artifacts/2026-12-22-history-back-to-top/`
- [x] Task: Implement pure `BackToTopPolicy` in `domain/BackToTopPolicy.kt` with TDD unit tests
    - [x] Write failing JUnit 4 unit tests (`BackToTopPolicyTest.kt`) covering visibility (`index < 3` vs `>= 3`, empty list, `isCalendarExpanded`), animator-scale resolution (`null`->`1f`, `<= 0f` instant, `3..15` direct animate, `> 15` pre-snap `15`, duplicate-job/hidden ignore), and `Bundle`-safe context-key comparison (raw Unicode/SQL search strings, `MeasurementsScreen` `null`-profile guard `G21`, rotation match vs filter/profile/tab transition) (Red)
    - [x] Implement `BackToTopPolicy` in `app/src/main/java/com/example/healthjournal/domain/BackToTopPolicy.kt` (Green)
    - [x] Refactor and verify `>= 80%` JaCoCo coverage via `./gradlew :app:testDebugUnitTest :app:jacocoDebugUnitTestReport`
- [x] Task: Add EN/RU `history_cd_back_to_top` string resources and resource parity checks
    - [x] Write failing localization/audit unit test assertions for `R.string.history_cd_back_to_top` (`"Back to top"` / `"Наверх"`) (Red)
    - [x] Add `history_cd_back_to_top` to `values/strings.xml` and `values-ru/strings.xml` and verify unit + hardcoded-string/color audit tests pass (Green)
- [x] Task: Conductor - User Manual Verification 'Phase 1: QA Suite Finalization, Pure Domain Policy & Localization' (Protocol in workflow.md)

## Phase 2: Shared `BackToTopFab` Component & Four-Screen Compose Integration
- [x] Task: Build shared `BackToTopFab` composable and integrate into `HistoryScreen` and `ArchiveScreen`
    - [x] Write failing Compose UI tests (`BackToTopFabTest` / `HistoryScreenTest` / `ArchiveScreenTest`) covering `index >= 3` threshold, `12.dp` stacking (`8.dp` hit-gap) above `history_add_entry_fab`, standalone placement & `isSelectionMode` preservation on `ArchiveScreen`, calendar expansion suppression, filter/sort/profile reset vs rotation/navigation preservation, reduced-motion `0f` instant jump, duplicate-tap guard, Undo `Snackbar` clearance, and active-tab re-tap no-op (Red)
    - [x] Create `app/src/main/java/com/example/healthjournal/ui/components/BackToTopFab.kt` and wire hoisted `rememberLazyListState()` + `rememberSaveable` context reset into `HistoryScreen.kt` and `ArchiveScreen.kt` (Green)
    - [x] Execute instrumented UI tests on emulator until green (Blue)
- [x] Task: Integrate `BackToTopFab` and hoisted `LazyListState` into `VitalsScreen` and `MeasurementsScreen`
    - [x] Write failing Compose UI tests (`VitalsScreenTest` / `MeasurementScreenTest`) covering `index >= 3` visibility below trend charts, `12.dp` stacking above `vitals_fab_log` and add-measurement FAB, `VitalsScreen` metric/window auto-reset, `MeasurementsScreen` `selectedTab` preservation & `null`-profile guard (`G21`), dynamic vital/measurement log & Undo item-key anchoring, and `>= 500`-row `<= 500 ms` pre-snap scroll-to-top (Red)
    - [x] Wire hoisted `rememberLazyListState()` (`key = { it.entry_id }`), `rememberSaveable` context reset, and `BackToTopFab` into `VitalsScreen.kt` and `MeasurementsScreen.kt` (Green)
    - [x] Execute instrumented UI tests on emulator until green, then shut down emulator with `adb emu kill` (Blue)
- [x] Task: Conductor - User Manual Verification 'Phase 2: Shared BackToTopFab Component & Four-Screen Compose Integration' (Protocol in workflow.md)

## Phase 3: Product Documentation Promotion, Wiki Sync & Full Quality Gate
- [x] Task: Author PSD and test docs, promote `Docs/index.md`, and sync `wiki/modules/ui-layer.md`
    - [x] Create `Docs/psd/history-back-to-top.md` and `Docs/tests/history-back-to-top.md`, promote `history-back-to-top` from `planned` to PRD/PSD/tests in `Docs/index.md`, and update `Docs/prd/history-back-to-top.md` status to `BUILT`
    - [x] Update `wiki/modules/ui-layer.md` to cite `BackToTopFab.kt` and hoisted `LazyListState` across the four screens
    - [x] Run `python3 wiki/lint.py`, `python3 wiki/test_lint.py`, and `python3 wiki/hooks/test_hooks.py` (all exit `0`)
- [x] Task: Run full local Android verification gate
    - [x] Run `./gradlew :app:lintDebug :app:testDebugUnitTest :app:jacocoDebugUnitTestReport` on JDK 25 and `./gradlew connectedAndroidTest` (followed by `adb emu kill`)
- [x] Task: Conductor - User Manual Verification 'Phase 3: Product Documentation Promotion, Wiki Sync & Full Quality Gate' (Protocol in workflow.md)
