# Overview

> What the health-journal app is, how it is laid out, and how a user-facing action flows through the MVVM layers.

Last updated: 2026-12-30

## What this app is

A three-module Android health journal (`:app`, `:core-domain`, `:wear` declared in
`settings.gradle.kts`) for personal event logging and health metric tracking across
phone and vendor-neutral Wear OS 3.0+ smartwatches. UI is Jetpack Compose (Material 3 /
Wear Compose Material 3), persistence is Room, and the code follows MVVM with a
repository layer (plus an MVI reducer for the watch workout runner). Shared pure domain
contracts and Wearable Data Layer codecs live in `:core-domain`; phone-only Drive sync,
backup/restore, exports, and Health Connect access stay in `:app`. App Semantic
Versioning (`versionName` / `versionCode`) is driven solely by `version.properties`,
with `:wear` applying a form-factor `versionCode` offset so both APKs share the same
`applicationId` without collision. Builds and JVM unit tests run on a JDK 25 Gradle
toolchain (targeting JVM 21 bytecode for Android D8/Kotlin compatibility), gated on
GitHub Actions by `.github/workflows/ci.yml` (docs lint, Android Lint, JVM unit tests
with JaCoCo coverage across `:core-domain`, `:wear`, and `:app`, SonarCloud static
analysis, Snyk dependency SCA, `dist` APK assembly, and an always-run CI Gate job with
SHA-pinned actions and non-persistent checkout credentials). Release and `dist` builds
are non-debuggable with R8 minification/resource shrinking; the manifest disables
unencrypted Auto Backup and enforces HTTPS-only cleartext restrictions via the network
security config.

Source of the module build: `app/build.gradle.kts`.

## Layered flow

A user-facing action follows MVVM top-to-bottom:

1. A Compose screen in [[ui-layer]] reads state and forwards intents to a ViewModel.
2. A ViewModel in [[viewmodel-layer]] exposes `StateFlow` state and calls into repositories.
3. Repositories in [[data-layer]] read and write Room entities and DAOs locally, or
   delegate to [[sync-engine]] for Drive.
4. Media-heavy or long-running work flows through [[auth]], [[export-restore]], and
   [[domain-media]] as needed.

## The hard parts a newcomer gets wrong

- **Google Drive sync is implemented, not aspirational.** Production code under `sync/`
  ([[sync-engine]]) holds real Drive REST clients and a WorkManager worker, even
  though the roadmap header in `AGENTS.md` lists it as open. Trust the [[sync-engine]]
  page, not the roadmap line.
- **There are two test stacks.** `app/src/test` is the JVM unit stack; `app/src/androidTest`
  is the instrumented Compose/Room stack. Commands differ and Compose tests need a
  special flag. See [[unit-tests]] and [[instrumented]].

## Cross-references

- [[data-layer]] — the persistence layer behind every screen.
- [[sync-engine]] — where the Drive integration actually lives.
- [[unit-tests]] and [[instrumented]] — the two test stacks.
- [[google-drive]] and [[health-connect]] — the two neighbour systems.

## Sources

- `version.properties` — single source of truth for app SemVer (`VERSION_MAJOR`, `VERSION_MINOR`, `VERSION_PATCH`) consumed by `app/build.gradle.kts`.
- `app/build.gradle.kts` — phone module build, `:core-domain` dependency, JDK 25 toolchain, SDK levels, runner, dependencies, non-debuggable `dist` build, and env-backed `release` signing/minification.
- `build.gradle.kts` — root plugin declarations and SonarCloud scanner configuration.
- `settings.gradle.kts` — Gradle module declarations (`:app`, `:core-domain`, `:wear`) and repository resolution (`google()` and `mavenCentral()` only).
- `app/src/main/AndroidManifest.xml` — permissions, backup disabled, `PhoneWearableListenerService` hook, and HTTPS-only network security config hook.
- `.github/workflows/ci.yml` — automated CI pipeline running docs lint, Android Lint, JVM unit tests, JaCoCo coverage, SonarCloud, Snyk SCA, `dist` APK assembly, and the always-run CI Gate job with SHA-pinned actions.
