# App Versioning — Product Specification

> Configuration-time SemVer parsing in `app/build.gradle.kts`, shared arithmetic/bounds rules in `AppVersion`, clean resource strings, UI metadata exposure, and deterministic APK naming.

Last updated: 2026-12-24

## Overview

The design implements `Docs/prd/app-versioning.md` without adding third-party Gradle plugins or querying Git at build time. `version.properties` provides plain key-value integers that Gradle reads directly via `java.util.Properties`, ensuring reproducible configuration cache inputs and offline determinism across local workstations and GitHub Actions runners.

## Architecture

1. **Build Configuration Layer (`version.properties` + `app/build.gradle.kts`):** Reads and validates `VERSION_MAJOR`, `VERSION_MINOR`, and `VERSION_PATCH`, derives `resolvedVersionCode` and `resolvedVersionName`, resolves UTC or `"dev"` `BUILD_TIMESTAMP`, names variant APKs, and injects repo paths into JVM test tasks.
2. **Domain Validation Layer (`AppVersion.kt`):** Mirrors the exact range constraints (`0..99`, `0..99`, `0..99`) and `MAJOR * 10000 + MINOR * 100 + PATCH` formula (plus Wear OS `+20_000_000` multi-APK offset) in Kotlin so JVM unit tests can assert bounds and monotonicity without executing Gradle.
3. **UI & Resource Layer (`strings.xml`, `values-ru/strings.xml`, `AboutAppDialog.kt`):** Separates app identity (`app_name = "Health Journal"`) from version telemetry (`about_version_format` taking `%1$s`, `%2$d`, `%3$s`).
4. **CI Layer (`.github/workflows/ci.yml` + `wiki/test_ci_workflow.py`):** Watches `version.properties` in `dorny/paths-filter@v3` so version-only bumps trigger `android-check`.

**Testing seams:**
- `AppVersioningContractTest` reads `version.properties` and `strings.xml` via `Test` system properties (`healthjournal.versionPropertiesPath`, `healthjournal.projectRootDir`) and verifies parity with `BuildConfig.VERSION_NAME`, `BuildConfig.VERSION_CODE`, and `AppVersion`.
- `AboutAppDialogTest` renders `AboutAppDialog` in isolation and checks `about_version_text` and `about_build_type_text` tags.

## Data flow

1. Maintainer updates `VERSION_MAJOR`, `VERSION_MINOR`, and `VERSION_PATCH` in `version.properties`.
2. During Gradle configuration of `:app`, `app/build.gradle.kts` loads `version.properties`, validates integer parsing and component bounds (`0..99`, `0..99`, `0..99`, product `> 0`), computes `resolvedVersionCode` and `resolvedVersionName`, and assigns them to `android.defaultConfig`.
3. `resolvedBuildTimestamp` checks `-PincludeTimestamp=true`: if true, formats `Date()` in `UTC` with `yyyyMMdd-HHmm`; otherwise returns `"dev"`.
4. `androidComponents.onVariants` always assigns `app-<variant>-v<apkVersion>-<apkBuildTimestamp>.apk` using UTC `yyyyMMdd-HHmm` and compact `<apkVersion>` (`MAJOR.MINOR` when `VERSION_PATCH == 0`, otherwise `MAJOR.MINOR.PATCH`).
5. Compilation generates `BuildConfig` fields consumed at runtime by `AboutAppDialog` (`VERSION_NAME`, `VERSION_CODE`, `BUILD_TIMESTAMP`, `BUILD_TYPE`) and `OpenFoodFactsClient` (`VERSION_NAME`).

## Components

| Component | File | Responsibility |
|---|---|---|
| Version Properties | `version.properties` | Stores `VERSION_MAJOR`, `VERSION_MINOR`, `VERSION_PATCH`. |
| Gradle Build Config | `app/build.gradle.kts` | Validates properties, computes `versionCode`/`versionName`, formats UTC timestamp, sets APK filenames, exports test system properties. |
| Domain Version Helper | `app/src/main/java/com/example/healthjournal/domain/AppVersion.kt` | Pure Kotlin `computeVersionCode` and `formatVersionName` validation and arithmetic. |
| About Dialog | `app/src/main/java/com/example/healthjournal/ui/components/AboutAppDialog.kt` | Renders `VERSION_NAME`, `VERSION_CODE`, `BUILD_TIMESTAMP`, and `BUILD_TYPE` with stable test tags. |
| Localized Strings | `app/src/main/res/values/strings.xml` | EN clean `app_name` and 3-argument `about_version_format`. |
| Russian Strings | `app/src/main/res/values-ru/strings.xml` | RU clean `app_name` and 3-argument `about_version_format`. |
| Remote User-Agent | `app/src/main/java/com/example/healthjournal/data/remote/OpenFoodFactsClient.kt` | Embeds `BuildConfig.VERSION_NAME` in HTTP `User-Agent`. |
| CI Workflow | `.github/workflows/ci.yml` | Includes `version.properties` in `dorny/paths-filter@v3` `android` filter. |

## Edge cases & failure handling

| Scenario | Handling | Outcome |
|---|---|---|
| `version.properties` missing | `app/build.gradle.kts` throws `GradleException` | Build fails immediately instead of falling back to stale defaults. |
| Component non-integer, missing, negative, or `>= 100` (`minor`/`patch`) | `readRequiredVersionComponent` / `AppVersion.computeVersionCode` throws | Prevents `versionCode` rollover collisions across minor/major bumps. |
| `0.0.0` version configured | `resolvedVersionCode <= 0` check fails | Prevents invalid non-positive Android `versionCode`. |
| Major version ceiling (`MAJOR >= 100`) | Bounded by `0..99` (`max 999_999` phone, `20_999_999` wear) | Reserves disjoint multi-APK `versionCode` space for `:wear` (`+20_000_000`). |
| Developer builds across minutes | `-PincludeTimestamp` defaults to false -> `BuildConfig.BUILD_TIMESTAMP = "dev"` | Kotlin and R8 build caches remain warm while APK filenames carry `app-<variant>-v<apkVersion>-<UTC yyyyMMdd-HHmm>.apk`. |
| Local vs. CI timezone differences | `SimpleDateFormat` sets `TimeZone.getTimeZone("UTC")` | Timestamped release/main APKs share consistent UTC stamps across machines and runners. |

## Dependencies

- Android Gradle Plugin (`defaultConfig`, `BuildConfig`, `androidComponents.onVariants`) and Java `Properties` / `SimpleDateFormat` in `app/build.gradle.kts`.
- Jetpack Compose Material 3 in `AboutAppDialog.kt`.

## Cross-references

- `Docs/prd/app-versioning.md` — product requirements implemented by this design.
- `Docs/tests/app-versioning.md` — verification cases.
- `Docs/psd/github-ci-pipeline.md` — CI timestamp and path-filter orchestration.
- [[overview]], [[ui-layer]], [[unit-tests]], [[instrumented]].

## Sources

- `version.properties` — single source of truth for SemVer components.
- `app/build.gradle.kts` — build-time property parsing, validation, timestamping, APK naming.
- `app/src/main/java/com/example/healthjournal/domain/AppVersion.kt` — domain validation helpers.
- `app/src/main/java/com/example/healthjournal/ui/components/AboutAppDialog.kt` — About dialog UI and tags.
- `app/src/main/res/values/strings.xml` — EN strings.
- `app/src/main/res/values-ru/strings.xml` — RU strings.
- `app/src/main/java/com/example/healthjournal/data/remote/OpenFoodFactsClient.kt` — HTTP `User-Agent` version wiring.
- `.github/workflows/ci.yml` — CI path filter watching `version.properties`.
- `Docs/prd/app-versioning.md` — requirements under test.
- `Docs/tests/app-versioning.md` — test cases.
