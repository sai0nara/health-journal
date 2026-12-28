# Unit Tests

> The JVM test stack under `app/src/test` — fast, framework-level tests that run without a device.

Last updated: 2026-12-25

## What this stack is

`app/src/test` is the **JVM unit test stack** for `:app`, complemented by the
`:core-domain` JVM test suite and `:wear`'s `testDebugUnitTest` suite. It uses JUnit 4
plus MockK for mocking and kotlinx-coroutines-test for coroutine control, declared in
the module build file's `testImplementation` dependencies. These tests exercise
ViewModels, domain logic, sync merges/payloads, phone-watch sync processing, and
export/restore internals without an emulator or device, executing on the JDK 25
toolchain both locally and in `.github/workflows/ci.yml`.

This is one of **two test stacks** and must not be confused with the instrumented
stack described in [[instrumented]]. Roughly: logic that can run on the JVM lives
here; tests that need the Android framework, Room on-device, or Compose UI live in
`app/src/androidTest`.

## How it is selected

The JVM suite runs via Gradle's JVM test task for the `app` module, paired with a JaCoCo coverage report task defined in the module build file that excludes generated and device-only UI classes and feeds SonarCloud in CI. The instrumented stack, by contrast, requires a connected device/emulator and the `connected*` tasks. The two stacks are selected by which Gradle task you run, not by any in-file flag.

## Test data

There is no separate JVM fixture module; tests construct subject instances and
dependencies (often with MockK) inline. Sync tests build small payload/merge fixtures
in place.

## Cross-references

- [[instrumented]] — the other, on-device test stack.
- [[viewmodel-layer]], [[sync-engine]], [[export-restore]] — the code most heavily
  covered by this stack.

## Sources

- `app/src/test/java/com/example/healthjournal/viewmodel` — ViewModel unit tests live here, including the workout session engine: countdown, optional warm-up timer/skip/finish/recovery and history line, HIIT interval control, set-matrix ops, crash recovery, finish-flow summary/journaling, the end-of-routine finish-prompt lifecycle, and the Health Connect exercise-record write via the `WorkoutHealthDataSource` seam (denied/airplane-mode paths included).
- `app/src/test/java/com/example/healthjournal/export` — export/restore unit tests live here, including preset/session warm-up round-trips, legacy null-field reads, v2 all-profile backup, v1 Self-only restore, and multi-profile PDF section rendering.
- `app/src/test/java/com/example/healthjournal/sync` — Drive sync payload and merge unit tests live here, including `profiles.json` round-trips, composite `(profileId, recordId)` merges, tombstone propagation, and remote profile deletion.
- `app/src/test/java/com/example/healthjournal/data` — repository and profile-lifecycle tests live here, including active-profile flow switching, explicit-profile journal/personal-card/measurement/workout/preset writes, and profile erase rules.
- `app/src/test/java/com/example/healthjournal/viewmodel` — also covers `ProfileViewModel` lifecycle/error state, captured-profile journal/personal-card/measurement/workout/preset saves, Health Connect target capture, foreign-entry rejection, and the preset editor's saving flag alongside the existing screen ViewModel suites.
- `app/src/test/java/com/example/healthjournal/domain` — workout/manual-log validation, swipe-to-archive policy, `AppVersion` arithmetic/validation, and separate-vital-logging P0 domain/validation tests (`SeparateVitalLoggingP0Test`, `SeparateVitalLoggingArea2P0Test`, `SeparateVitalLoggingArea3P0Test`) live here.
- `app/src/test/java/com/example/healthjournal/AppVersioningContractTest.kt` — verifies `BuildConfig.VERSION_NAME`/`VERSION_CODE` parity with `version.properties`, `AppVersion` bounds/monotonicity, and clean `app_name` resources.
- `app/src/test/java/com/example/healthjournal/BuildConfigContractTest.kt` — verifies `BuildConfig.BUILD_TIMESTAMP` caching contract against `-PincludeTimestamp`.
- `app/build.gradle.kts` — the JVM test dependencies, JDK 25 toolchain, JaCoCo report task, and Android Lint XML config.
- `build.gradle.kts` — root SonarScanner plugin configuration consuming JaCoCo XML and Android Lint XML reports.
- `.github/workflows/ci.yml` — runs `:core-domain:test`, `:wear:lintDebug`, `:wear:testDebugUnitTest`, `:app:testDebugUnitTest`, JaCoCo coverage, SonarCloud analysis, and Snyk Open Source dependency checks on PRs and `main` pushes behind SHA-pinned actions and an always-run CI Gate job.

Back to [[overview]]
