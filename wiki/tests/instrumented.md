# Instrumented Tests

> The on-device test stack under `app/src/androidTest` — Compose UI tests plus Room DAO and migration tests that need the Android framework.

Last updated: 2027-01-02

## What this stack is

`app/src/androidTest` is the **instrumented test stack** that runs on a connected
device or emulator. It includes Compose UI tests (exercising screens under
`ui/screens` and `ui/components`), Room DAO tests, and database migration tests
under `data/local`. Its dependencies come from the module build file's
`androidTestImplementation` block.

The workout session screens are exercised end-to-end here: the catalog,
per-type configuration, preset warm-up editor/panel/timer, active-session
controls (countdown, HIIT phase/round, set-matrix editor with rest timer), the
end-of-routine finish prompt, summary composition, and manual-log extras, driven
deterministically through the viewmodel's `advanceTime`. The migration tests
alongside verify the full schema chain up to the current version, including the
workout set-matrix (14→15), interval-state (15→16), warm-up (19→20), and
profile ownership (21→22) columns. DAO suites also verify that profile-scoped
reads, writes, tags, tombstones, and unfinished-session guards do not leak
between profiles.

Profile UI coverage includes the avatar/switcher components, the Manage Profiles
screen (create/edit, archive/restore, typed-name delete, active limit), and the
switch guards: dirty Add Entry, personal-card, and preset drafts prompt for
discard; an active workout and a generating export disable switching. Add Entry
also keeps the profile captured when the form opened, including when the user
switches before saving, and the History empty state names the active profile.
These are Compose tests with fake repositories/DAOs, so they assert visible state
and callbacks rather than persisted effects. DAO coverage also checks that two
profiles can reference attachments with the same filename without crossing
entry associations.

This is the second of two test stacks. Unlike the [[unit-tests]] JVM stack, it
requires a running device and cannot run in a plain JVM context.

The History/Archive deletion P0 suite (`ui/screens/HistoryFeedDeletionP0Test`)
runs the real `JournalViewModel` over a fresh in-memory Room database, so oracles
read persisted rows, tombstones and files rather than mock call logs. Selectors
live in page objects under `pages`, and gesture haptics are captured with a
recording `LocalHapticFeedback` under `util`.

## The compose runner flag (important)

Compose instrumented tests set the Allure JUnit4 test listener as the instrumentation
runner by default, which can break Compose UI tests with a "no compose hierarchies
found" error. To run Compose tests, pass the project property that switches that
listener off. This is the single most frequent reason a Compose test "passes in my
head but fails on device."

The exact flag and its wiring to the runner are in the module build file's default
config block.

## How it is selected / executed

Instrumented tests run through the Gradle `connected*` tasks (which need a device and
a running `adb`). The Compose-runner test property must be supplied for the Compose
suites. The JVM suite is a different task and needs no device.

## Running the emulator for this stack

The stack needs exactly one booted device. With an AVD already configured in the SDK,
boot it headless, wait for boot, and freeze animations before running:

- Boot: `emulator -avd <avd-name> -no-window -no-audio -no-snapshot` (binary under
  the SDK `emulator/` directory).
- Wait: poll `adb shell getprop sys.boot_completed` until it prints `1`.
- Freeze animations: `adb shell settings put global window_animation_scale 0` (and the
  same for `transition_animation_scale` and `animator_duration_scale`) — animated
  transitions otherwise flake Compose assertions.
- Disable radios on Play Store AVDs: `adb shell svc wifi disable` and
  `adb shell svc data disable` — background `com.google.android.gms` auto-updates
  can otherwise `SIGKILL` (`signal 9`) the `:app` instrumentation process mid-suite.
- Run: `./gradlew :app:connectedDebugAndroidTest`, narrowing to one suite with the
  class-filter project property. Every Gradle command needs the JDK 21 `JAVA_HOME`
  from `AGENTS.md`. `:wear:connectedDebugAndroidTest` executes the watch Compose UI
  suites under `wear/src/androidTest` against a Wear OS AVD.
- Shut down: `adb emu kill`.

If no system image is installed, fetch one matching an existing AVD with the SDK
manager before booting. Missing images surface as a "Cannot find AVD system path"
fatal at boot, not as a test failure.

## Cross-references

- [[unit-tests]] — the sibling JVM stack.
- [[ui-layer]] — the screens these Compose tests exercise.
- [[data-layer]] — the DAO and migration tests.
- [[export-restore]] — restore UI and integration tests live on this stack.

## Sources

- `app/src/androidTest/java/com/example/healthjournal/ui/screens` — Compose screen tests live here, including the workout hub/session screens, preset warm-up editor, execution panel, summary, Manage Profiles flows, Add Entry Health Connect confirmation, Export PDF profile selector, and History swipe-to-archive safety/fallback tests.
- `app/src/androidTest/java/com/example/healthjournal/ui/components` — Compose component tests live here, including `AboutAppDialogTest` (version/code/timestamp/type metadata rendering) and the separate-vital-logging P0 suites (`SeparateVitalLoggingUiP0Test`, `SeparateVitalLoggingArea2UiP0Test`, `SeparateVitalLoggingArea3UiP0Test`).
- `app/src/androidTest/java/com/example/healthjournal/export/RestoreIntegrationTest.kt` — full v2 multi-profile and v1 legacy restore against a real Room database, including preset warm-up fields and profile-scoped media remapping.
- `app/src/androidTest/java/com/example/healthjournal/pages` — page objects for the deletion suites and vitals sheet P0 suites (`VitalsSheetPage`, selectors and actions only).
- `app/src/androidTest/java/com/example/healthjournal/util/RecordingHapticFeedback.kt` — recording `LocalHapticFeedback` used to assert gesture feedback.
- `app/src/androidTest/java/com/example/healthjournal/data/local` — DAO and migration tests live here, including the migration chain through the watch sync dedup and Health Connect ledger tables (`MigrationTest.kt`).
- `app/src/androidTest/java/com/example/healthjournal/ui/screens/SettingsScreenTest.kt` — covers the Smartwatch Companion settings card, bound-profile switcher, and disconnected confirmation dialog (alongside `:wear`'s Compose UI suites under `wear/src/androidTest/`).
- `app/build.gradle.kts` — the instrumented test dependencies and the compose-runner listener switch.
- `wear/build.gradle.kts` — Wear OS Compose UI instrumented test dependencies and `testInstrumentationRunner`.

Back to [[overview]]
