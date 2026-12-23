# Back to Top Button Across History Lists — Test Cases

> Maps the PRD acceptance criteria and PSD edge cases to JVM unit tests, static audits, Compose UI tests on the Android virtual device, and manual real-device checks.

Last updated: 2026-12-22

## Automated coverage

| Stack | Test file | Scope |
|---|---|---|
| JVM unit | `app/src/test/java/com/example/healthjournal/domain/BackToTopPolicyTest.kt` | Visibility threshold, animator-scale edge values, reduced motion, tap dispatch (`Ignore` / `InstantJump` / `AnimatedDirect` / `PreSnapThenAnimate`), `Bundle`-safe context keys, raw Unicode/SQL search equality, and `MeasurementsScreen` `null`-profile guard |
| JVM unit | `app/src/test/java/com/example/healthjournal/localization/LocalizationParityTest.kt` | EN/RU parity for `R.string.history_cd_back_to_top` |
| JVM unit | `app/src/test/java/com/example/healthjournal/localization/HardcodedStringAuditTest.kt` | Guards against hardcoded UI/accessibility strings |
| JVM unit | `app/src/test/java/com/example/healthjournal/ui/theme/HardcodedColorAuditTest.kt` | Guards against hardcoded color literals outside `ui/theme/` |
| Instrumented (P0 QA) | `app/src/androidTest/java/com/example/healthjournal/ui/screens/HistoryBackToTopUiP0Test.kt` | Dedicated Stage 4 AAA P0 suite (`TC-019`, `TC-028`, `TC-035`, `TC-038`) over real ViewModels, fresh in-memory Room DBs, and `BackToTopPage` (`app/src/androidTest/java/com/example/healthjournal/pages/BackToTopPage.kt`) |
| Instrumented | `app/src/androidTest/java/com/example/healthjournal/ui/screens/BackToTopHistoryArchiveTest.kt` | `HistoryScreen` & `ArchiveScreen` threshold, `40.dp` visual / `>= 48.dp` touch bounds, stacking gap, RTL mirroring, active-tab re-tap no-op, zero haptics, swipe safety, reduced-motion jump, rapid double-tap guard, calendar suppression, Undo `Snackbar` & `TodayBottomBar` non-occlusion, context resets, state restoration, and multi-select preservation |
| Instrumented | `app/src/androidTest/java/com/example/healthjournal/ui/screens/BackToTopVitalsMeasurementsTest.kt` | `VitalsScreen` & `MeasurementsScreen` entry-only threshold, stacking gap, context resets, `selectedTab` preservation, transient `null`-profile guard, dynamic prepend item-key anchoring, and 520-row deep-list pre-snap scroll-to-top |
| Instrumented regression | `app/src/androidTest/java/com/example/healthjournal/ui/screens/HistoryScreenTest.kt` | Existing History screen behavior remains intact |
| Instrumented regression | `app/src/androidTest/java/com/example/healthjournal/ui/screens/ArchiveScreenTest.kt` | Existing Archive screen behavior remains intact |
| Instrumented regression | `app/src/androidTest/java/com/example/healthjournal/ui/screens/VitalsScreenTest.kt` | Existing Vitals screen behavior remains intact |
| Instrumented regression | `app/src/androidTest/java/com/example/healthjournal/ui/screens/MeasurementScreenTest.kt` | Existing Measurements screen behavior remains intact |

## Test cases

| ID | Scenario | Preconditions | Steps | Expected |
|---|---|---|---|---|
| T-1 | Hidden on empty list and below threshold (AC-1) | History, Archive, Vitals, or Measurements open | Render empty state, populated list at index `0`, and scroll to index `2` | `back_to_top_fab` does not exist / is not displayed |
| T-2 | Visible past 3 entry cards with touch target (AC-2, AC-9) | Populated list on any of the four screens | Scroll `LazyColumn` to `firstVisibleItemIndex >= 3` | `back_to_top_fab` displays localized `"Back to top"` / `"Наверх"`, `40.dp` visual container, and `>= 48.dp × 48.dp` touch bounds |
| T-3 | Stacking gap, standalone Archive, and RTL (AC-3) | `back_to_top_fab` visible | Measure bounds against primary FABs in LTR and `LayoutDirection.Rtl`; open Archive in normal and selection modes | Visual gap `>= 12.dp` and touch gap `>= 8.dp` on History/Vitals/Measurements; standalone on Archive; mirrored to left half in RTL |
| T-4 | Scroll-to-top, state preservation, zero haptics, and tab re-tap guard (AC-4, AC-9) | History scrolled deep with active search/tags/sort and `TodayBottomBar` | Re-tap active History tab; then tap `back_to_top_fab` | Tab re-tap is a no-op; FAB tap returns to entry `0`, hides FAB, emits `0` haptics, archives `0` entries, and preserves filters/sort |
| T-5 | Reduced motion & slow-motion scale domain (AC-5) | `BackToTopPolicy` unit tests + `LocalAnimatorScaleOverride` set to `0.0f` | Evaluate `null`, `NaN`, `<= 0.0f`, `1.0f`, and `> 1.0f`; tap FAB at `0.0f` | `null`/`NaN` default cleanly; `<= 0.0f` jumps instantly with `0 ms` transitions; `> 1.0f` selects animated path |
| T-6 | Rapid duplicate-tap guard and drag cancellation (AC-10) | Scrolled list with active animation | Tap `back_to_top_fab` twice across frames; verify policy ignores active job | At most one scroll job executes; no crash; list ends cleanly at entry `0` |
| T-7 | Calendar panel suppression and in-panel reset (AC-6, AC-8) | History scrolled past threshold | Toggle `history_calendar_toggle` open/closed; repeat while changing `dateFilter` inside panel | Both FABs hide while expanded; unchanged close restores both; `dateFilter` change resets to `(0, 0)` so only primary FAB returns |
| T-8 | Undo `Snackbar` and `TodayBottomBar` clearance (AC-7) | History scrolled past threshold with `TodayBottomBar` | Long-press an entry and trigger Archive Undo `Snackbar` | FAB stack stays above `TodayBottomBar` and `Snackbar` renders above the full FAB stack with zero overlap |
| T-9 | Context-change auto-reset and Unicode/SQL safety (AC-8) | Scrolled past threshold across History, Archive, Vitals, Measurements | Mutate search (including `' OR '1'='1 🚀`), tags, sort, Vitals metric/window, or active profile | Active `LazyColumn` resets to `(0, 0)` and hides `back_to_top_fab` |
| T-10 | Rotation / state restoration preservation (AC-8, AC-12) | History scrolled past threshold | Run `StateRestorationTester.emulateSavedInstanceStateRestore()` | Scroll position and `back_to_top_fab` visibility persist without resetting |
| T-11 | `ArchiveScreen` multi-select preservation (AC-3, AC-4, AC-8) | Archive scrolled past threshold with selected entry | Enter selection mode, tap `back_to_top_fab` | Returns to entry `0` while keeping selection count intact |
| T-12 | `MeasurementsScreen` chart-tab preservation and `null`-profile guard (AC-8, AC-12) | Measurements scrolled past threshold | Switch chart tab (`Waist`); emit transient `null` `activeProfile`; then emit a new profile ID | Tab switch and transient `null` keep `back_to_top_fab` visible; real profile switch resets to `(0, 0)` |
| T-13 | Dynamic prepend / Undo item-key anchoring (AC-11) | Measurements scrolled past threshold | Prepend a new entry at index `0` without changing profile | `LazyListState` stays anchored to the visible key and `back_to_top_fab` remains visible |
| T-14 | Deep list `>= 500`-row pre-snap scroll-to-top (AC-4) | Measurements seeded with 520 rows | Scroll to index `400`, tap `back_to_top_fab` | Returns cleanly to entry `0` via pre-snap + animate and hides `back_to_top_fab` |

## Manual checks

- On a physical device with TalkBack enabled: verify top-to-bottom focus order (`Back to top` before primary FAB), EN (`"Back to top"`) and RU (`"Наверх"`) announcements, and safe focus release when scrolling to `(0, 0)` hides the button.
- Toggle system Settings → Accessibility → "Remove animations" on a device and verify tapping `BackToTopFab` jumps immediately with zero enter/exit fade.
- Scroll a large real dataset (e.g., 500+ entries) and verify smooth 60 fps scrolling and responsive return to top.
- Exercise live navigation round-trips (History/Archive → detail → Back, `TodayBottomBar` tab switching, and popped non-tab re-entry to Measurements/Archive) and `SharedSearchBar` IME focus behavior.

## Cross-references

- `Docs/prd/history-back-to-top.md` — the requirements under test.
- `Docs/psd/history-back-to-top.md` — the design the cases verify.
- [[ui-layer]] — Compose screen, component, and theme architecture.
- [[instrumented]] — Compose UI test runner and emulator guidance.

## Sources

- `app/src/test/java/com/example/healthjournal/domain/BackToTopPolicyTest.kt` — pure policy unit tests.
- `app/src/test/java/com/example/healthjournal/localization/LocalizationParityTest.kt` — EN/RU string parity check for `history_cd_back_to_top`.
- `app/src/test/java/com/example/healthjournal/localization/HardcodedStringAuditTest.kt` — hardcoded UI string audit.
- `app/src/test/java/com/example/healthjournal/ui/theme/HardcodedColorAuditTest.kt` — hardcoded color audit.
- `app/src/androidTest/java/com/example/healthjournal/ui/screens/HistoryBackToTopUiP0Test.kt` — dedicated Stage 4 AAA P0 suite (`TC-019`, `TC-028`, `TC-035`, `TC-038`).
- `app/src/androidTest/java/com/example/healthjournal/ui/screens/BackToTopHistoryArchiveTest.kt` — `HistoryScreen` & `ArchiveScreen` Compose UI tests.
- `app/src/androidTest/java/com/example/healthjournal/ui/screens/BackToTopVitalsMeasurementsTest.kt` — `VitalsScreen` & `MeasurementsScreen` Compose UI tests.
- `app/src/androidTest/java/com/example/healthjournal/pages/BackToTopPage.kt` — page object encapsulating selectors and interactions.
- `Docs/prd/history-back-to-top.md` — requirements under test.
- `Docs/psd/history-back-to-top.md` — design the cases verify.
- `app/src/androidTest/java/com/example/healthjournal/ui/screens/HistoryScreenTest.kt` — History regression coverage.
- `app/src/androidTest/java/com/example/healthjournal/ui/screens/ArchiveScreenTest.kt` — Archive regression coverage.
- `app/src/androidTest/java/com/example/healthjournal/ui/screens/VitalsScreenTest.kt` — Vitals regression coverage.
- `app/src/androidTest/java/com/example/healthjournal/ui/screens/MeasurementScreenTest.kt` — Measurements regression coverage.
- `Docs/index.md` — feature documentation catalog.
