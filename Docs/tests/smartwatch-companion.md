# Wear OS Smartwatch Companion — Test Cases

> Maps the PRD acceptance criteria (`AC-1`–`AC-17`) and PSD edge cases to JVM unit, Compose UI, Room migration, and QA pipeline artifacts across `:core-domain`, `:wear`, and `:app`.

Last updated: 2026-12-31

## Automated coverage

| Stack | Test file | Scope |
|---|---|---|
| `:core-domain` JVM | `core-domain/src/test/kotlin/com/example/healthjournal/core/domain/CoreAppVersionTest.kt` | SemVer `0..99` bounds, `baseVersionCode`, `wearVersionCode = 20_000_000 + base` |
| `:core-domain` JVM | `core-domain/src/test/kotlin/com/example/healthjournal/core/domain/CoreSharedDomainTest.kt` | Unit conversion, vital/hydration validation, note escaping, tags, workout helpers |
| `:core-domain` JVM | `core-domain/src/test/kotlin/com/example/healthjournal/core/domain/CoreWearSyncContractTest.kt` | Epoch fencing, 30-day gap, clock-skew clamp/quarantine, LWW, queue thresholds |
| `:core-domain` JVM | `core-domain/src/test/kotlin/com/example/healthjournal/core/sync/WearPayloadCodecTest.kt` | JSON/GZIP ceilings (`64 KiB`/`2 MiB`), `500`-item chunking, workout filter |
| `:wear` JVM | `wear/src/test/java/com/example/healthjournal/wear/WearPlatformComplianceTest.kt` | Vendor-neutral manifest/Gradle, Tile/Complication declarations, EN/RU parity, viewport & rotary detent |
| `:wear` JVM | `wear/src/test/java/com/example/healthjournal/wear/sync/OutboundMutationQueueTest.kt` | UUID coalescing, `800`/`1,000` cap, ACK removal, `CACHE_RESET`, LWW snapshot merge |
| `:wear` JVM | `wear/src/test/java/com/example/healthjournal/wear/sync/WearSyncEngineTest.kt` | Reachability, chunked flush, `15 s` ACK timeout, `30 s -> 900 s` backoff |
| `:wear` JVM | `wear/src/test/java/com/example/healthjournal/wear/ui/WearOledPaletteTest.kt` | WCAG AA contrast ratios on `#000000` OLED palette |
| `:wear` JVM | `wear/src/test/java/com/example/healthjournal/wear/viewmodel/VitalEntryViewModelTest.kt` | 5 Vitals, Skip HR default, cancel draft discard, imperial/metric conversion |
| `:wear` JVM | `wear/src/test/java/com/example/healthjournal/wear/viewmodel/JournalNoteViewModelTest.kt` | Voice/text notes, native keyboard editor live bounds/cancel, HTML escaping, 2,000-char cap |
| `:wear` JVM | `wear/src/test/java/com/example/healthjournal/wear/workout/WorkoutSensorPolicyTest.kt` | Legacy `BODY_SENSORS` vs API 36 `READ_HEART_RATE`, `ACTIVITY_RECOGNITION` calorie gating, BPM sanitization |
| `:wear` JVM | `wear/src/test/java/com/example/healthjournal/wear/workout/WorkoutRunnerReducerTest.kt` | Warm-up, set progression, rest timer, ambient, local-only isolation, crash recovery |
| `:wear` JVM | `wear/src/test/java/com/example/healthjournal/wear/viewmodel/WorkoutViewModelTest.kt` | Sensor start/stop, fallback calories, haptic trigger, Room checkpoints |
| `:wear` JVM | `wear/src/test/java/com/example/healthjournal/wear/surfaces/WearSurfaceDataFormatterTest.kt` | Unpaired fallbacks, paired `0` counters, target bounds (`1..15_000 ml`, `1..14`), DST-safe ISO week, BP priority & tie-breaking, `WearSurfaceFallbackCache`, freshness range, refresh hook |
| `:wear` JVM | `wear/src/test/java/com/example/healthjournal/wear/surfaces/WearGlanceableSurfacesP0Test.kt` | Area 4 P0 suite (`TC-002`, `TC-003`, `TC-007`, `TC-008`, `TC-020`, `TC-033`, `TC-034`) over `WearGlanceableSurfacesPage` |
| `:wear` Compose UI | `wear/src/androidTest/java/com/example/healthjournal/wear/ui/WearCaptureScreensTest.kt` | Round `192`/`227 dp` & square `200x240 dp` capture screens |
| `:wear` Compose UI | `wear/src/androidTest/java/com/example/healthjournal/wear/ui/WearWorkoutScreenTest.kt` | Empty presets, denied HR fallback, ambient monochrome layout |
| `:wear` Compose UI | `wear/src/androidTest/java/com/example/healthjournal/wear/ui/WearDeepLinkNavigationTest.kt` | 6-case Tile/Complication deep-link suite: `WATER`, `WORKOUTS`, `VITALS`, unpaired `HOME` disabled-chip zero-write (`TC-002`), paired `WATER` seeded zero-write (`TC-008`), and local `ACTIVE` workout rehydration |
| `:app` JVM | `app/src/test/java/com/example/healthjournal/AppVersioningContractTest.kt` | `version.properties` bounds and multi-APK `versionCode` contract |
| `:app` JVM | `app/src/test/java/com/example/healthjournal/sync/wear/PhoneWearSyncProcessorTest.kt` | Epoch fence, 30-day gap, idempotency, skew clamp/quarantine, linked `#Exercises` |
| `:app` JVM | `app/src/test/java/com/example/healthjournal/sync/wear/PhoneWearBindingCoordinatorTest.kt` | Profile switch, disconnected warning, archive/delete/restore epoch advance |
| `:app` JVM | `app/src/test/java/com/example/healthjournal/sync/wear/WatchWorkoutHealthConnectWriterTest.kt` | Opt-out, ledger dedup, permission skip, 10 workout types + fallback |
| `:app` JVM | `app/src/test/java/com/example/healthjournal/sync/wear/PhoneWatchEndToEndSyncTest.kt` | Full wire codec -> processor -> HC at-most-once -> epoch switch fence round-trip |
| `:app` Instrumented | `app/src/androidTest/java/com/example/healthjournal/data/local/MigrationTest.kt` | Room migration `23 -> 24` (`processed_watch_batches` & `watch_workout_hc_ledger`) |
| `:app` Instrumented | `app/src/androidTest/java/com/example/healthjournal/ui/screens/SettingsScreenTest.kt` | Smartwatch Companion card status, bound profile switcher, disconnected confirm dialog |

## Test cases

| ID | Scenario | Preconditions | Steps | Expected |
|---|---|---|---|---|
| T-1 | Vendor-neutral install & display parity (`AC-1`) | Non-Samsung & Galaxy Wear OS 3.0+ targets | Inspect manifest/Gradle & render `192`/`227` round and `200x240` square | Zero OEM tokens; zero clipped controls |
| T-2 | Touch & rotary input parity (`AC-2`) | Scrollable picker or stepper | Step via `>= 48x48 dp` buttons and `onRotaryScrollEvent` (`24 dp` detent) | Identical steps; sign reversal resets partial remainder |
| T-3 | Offline workout & reconnect sync (`AC-3`) | Disconnected watch with preset | Complete warm-up, sets, rest, finish; reconnect | `COMPLETED` session + `"workout_entry_${session_id}"` (with warm-up, routine name, exercises, dual-unit weights, and reps) sync within `<= 5 s` |
| T-4 | Workout crash recovery (`AC-4`) | Active workout mid-routine | Kill process & relaunch | Exact uncompleted set & elapsed time restored from watch Room |
| T-5 | Sensor denial & calorie fallback (`AC-5`) | `BODY_SENSORS` denied or unsupported | Run and finish workout | Live HR shows `"—"`; calories equal `CalorieEstimator` |
| T-6 | Hydration & tombstone Undo (`AC-6`) | Metric `2000 ml` target | Tap `+250 ml`, then `Undo Last` | Immediate local total + Tile/Complication refresh; tombstone prevents resurrection |
| T-7 | Manual vitals validation (`AC-7`) | Imperial unit system synced | Enter `Systolic <= Diastolic` then valid BP | Save blocked with error on invalid; canonical metric stored on valid |
| T-8 | Voice/text note escaping & tags (`AC-8`) | Note input opened | Enter HTML-special Cyrillic text + tags | Escaped body with `<br>` and canonicalized tags; blank rejected |
| T-9 | Profile isolation & switch wipe (`AC-9`) | Bound to child profile | Switch to `Me` in `SettingsScreen` | Epoch bumps, `CACHE_RESET` clears old cache, new snapshot loads |
| T-10 | Single-producer HC write (`AC-10`) | Health Sync enabled | Sync completed watch workout | Phone writes once with `hj_workout_${session_id}`; watch performs `0` HC writes |
| T-11 | Drive sync chain (`AC-11`) | Signed in to Google Drive | Merge watch batch on phone | Records marked `PENDING_SYNC` and `SyncWorker` triggered |
| T-12 | Localization & accessibility (`AC-12`) | Locale `EN` / `RU` | Render app, Tile, Complications | 100% EN/RU key parity, `>= 48x48 dp` targets, TalkBack labels |
| T-13 | Form-factor `versionCode` (`AC-13`) | `version.properties` set to `1.2.3` | Evaluate `:app` & `:wear` Gradle | `:app = 10203`, `:wear = 20010203`; `100` or `0.0.0` fails |
| T-14 | Offline dual-device workouts & retry (`AC-14`) | Both devices offline complete workouts | Reconnect and deliver watch batch twice | Both sessions kept; 1 linked entry; idempotent ACK; at-most-once HC write |
| T-15 | `watchBindingEpoch` fence (`AC-15`) | Bound at epoch `4` | Archive/delete/restore bound profile | Epoch bumps to `5`; stale/corrupt epochs rejected with `CACHE_RESET` |
| T-16 | Clock skew, queue cap, note bound & BP seed (`AC-16`) | Inbound skew + queue `800`/`1,000` + `2,001` chars | Execute batch & UI boundaries | Small skew clamped, extreme quarantined; `800` warns, `1,000` blocks; BP seeds `120/80` Skip HR |
| T-17 | Surface bounds, clamping, tie-breaking, DST week & fallback cache (`AC-17`) | Paired/unpaired Tile & Complications, DST weeks, tied vitals, invalid targets | Format summaries, trigger `CACHE_RESET`, simulate read failure | Zero-mutation taps; paired `0` counters & `2_000`/`4` fallbacks; over-goal clamps `RANGED_VALUE` only; deterministic BP/tie precedence; `CACHE_RESET` clears fallback cache; freshness `1,800,000 ms` |

## Manual checks

- Pair a physical Wear OS smartwatch (circular or square, non-Samsung and/or Galaxy Watch) with the phone debug build and confirm `Connected` status in `Settings -> Smartwatch Companion`.
- Verify rotating crown/bezel scrolling and wrist-down monochrome ambient layout during an active workout.
- Pin the `Today` Tile and both Complications (`Daily hydration`, `Weekly workouts`) on a watch face and confirm tap-through opens the matching destination and refreshes immediately after logging water or finishing a workout.
- Measure cold launch, local write, reconnect convergence, and 60-minute battery draw on reference Wear OS 4+ hardware.

## Cross-references

- `Docs/prd/smartwatch-companion.md` — requirements under test.
- `Docs/psd/smartwatch-companion.md` — design specification verified.
- `qa-artifacts/2026-12-23-smartwatch-companion/` — QA Area 1 (Platform, Multi-APK, Sync & Profile Fencing).
- `qa-artifacts/2026-12-24-smartwatch-companion-capture-surfaces/` — QA Area 2 (Hydration, Vitals & Notes).
- `qa-artifacts/2026-12-24-smartwatch-companion-workouts/` — QA Area 3 (Workout Execution, Health Services & Health Connect).
- `qa-artifacts/2026-12-31-smartwatch-companion-surfaces/` — QA Area 4 (Today Summary Tile & Watch Face Complications).
- [[unit-tests]] and [[instrumented]].

## Sources

- `app/src/test/java/com/example/healthjournal/AppVersioningContractTest.kt` — phone/watch `version.properties` bounds and `versionCode` derivation tests.
- `app/src/androidTest/java/com/example/healthjournal/data/local/MigrationTest.kt` — Room migration `23 -> 24` verification for watch sync dedup and HC ledger tables.
- `app/src/androidTest/java/com/example/healthjournal/ui/screens/SettingsScreenTest.kt` — Smartwatch Companion settings card and profile-switch confirmation tests.
- `.github/workflows/ci.yml` — CI execution of `:core-domain:test`, `:wear:lintDebug`, and `:wear:testDebugUnitTest`.
- `wiki/test_ci_workflow.py` — automated CI pipeline contract checks (paired with `:core-domain` and `:wear` unit/Compose suites listed above).
