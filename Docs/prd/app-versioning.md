# App Versioning — Product Requirements

> Single-source-of-truth Semantic Versioning and monotonic Android `versionCode` derivation across Gradle builds, launcher naming, the About dialog, distribution APKs, HTTP user-agent headers, and CI change detection.

Last updated: 2026-12-24

## Overview

Previously, Health Journal duplicated its version string across `app/build.gradle.kts` and two localized string resources (`app/src/main/res/values/strings.xml` and `app/src/main/res/values-ru/strings.xml`), used an unpadded `MAJOR.MINOR` string and sequential integer `versionCode`, appended a hardcoded version suffix to the launcher `app_name`, omitted `BuildConfig.VERSION_CODE` from the About dialog, and leaked `-dev` into local `dist` APK filenames.

This feature centralizes SemVer components (`VERSION_MAJOR`, `VERSION_MINOR`, `VERSION_PATCH`) in `version.properties`, derives Android `versionCode` deterministically in `app/build.gradle.kts`, keeps the launcher name clean (`Health Journal`), and surfaces full version, build code, build timestamp, and build type inside `AboutAppDialog`.

## Goals / Non-goals

**Goals**

- Establish `version.properties` as the single source of truth for app `versionName` (`MAJOR.MINOR.PATCH`) and derived `versionCode`.
- Guarantee strict component range validation at Gradle configuration time so invalid or non-monotonic version definitions fail fast.
- Keep launcher and app-bar identity (`app_name`) clean without a hardcoded version suffix in EN or RU strings.
- Expose full version metadata (`VERSION_NAME`, `VERSION_CODE`, `BUILD_TIMESTAMP`, and `BUILD_TYPE`) in `AboutAppDialog`, cleanly name `dist` APKs without `-dev` when `-PincludeTimestamp` is unset, and preserve Gradle task cacheability on development/PR builds.
- Ensure CI path filtering triggers Android verification whenever `version.properties` changes.

**Non-goals**

- Automated Git tag creation, changelog generation, or commit-message-driven version bumping in GitHub Actions.
- Changing Room database schema versions or backup archive format versions (which remain independently versioned in `data/local/` and `export/`).

## User stories

- As a maintainer releasing a build, I want to edit one `version.properties` file so Gradle `versionName`, Android `versionCode`, `AboutAppDialog`, `OpenFoodFactsClient` HTTP `User-Agent`, and output APK names update together without manual edits across multiple files.
- As a user upgrading on an Android device, I want `versionCode` to grow strictly monotonically across every patch, minor, and major increment so sideloaded and Play-style updates never fail downgrade checks.
- As a user or tester inspecting an installed APK via **More -> About**, I want to see the semantic version, integer build code, build timestamp (`dev` or UTC `yyyyMMdd-HHmm`), and build type (`debug`, `dist`, `release`) in one dialog while the app launcher icon remains clean (`Health Journal`).

## Functional requirements

- **FR-1 (Single Source of Truth):** Root `version.properties` declares `VERSION_MAJOR`, `VERSION_MINOR`, and `VERSION_PATCH`. `app/build.gradle.kts` reads this file as the sole input for `defaultConfig.versionName` (`"$major.$minor.$patch"`) and `defaultConfig.versionCode` (`major * 10000 + minor * 100 + patch`).
- **FR-2 (Configuration-Time & Domain Validation):** Both `app/build.gradle.kts` and `AppVersion` in `app/src/main/java/com/example/healthjournal/domain/AppVersion.kt` enforce `VERSION_MAJOR in 0..99`, `VERSION_MINOR in 0..99`, `VERSION_PATCH in 0..99`, and `versionCode > 0` (`baseVersionCode` in `1..999_999`, leaving room for the Wear OS companion multi-APK offset `+20_000_000`), failing fast if `version.properties` is missing, malformed, or out of range.
- **FR-3 (Clean Launcher & App Bar Name):** `app_name` in `app/src/main/res/values/strings.xml` and `app/src/main/res/values-ru/strings.xml` is strictly `Health Journal` with no hardcoded version suffix.
- **FR-4 (Full Metadata in About & Network Client):** `AboutAppDialog` renders `BuildConfig.VERSION_NAME`, `BuildConfig.VERSION_CODE`, `BuildConfig.BUILD_TIMESTAMP`, and `BuildConfig.BUILD_TYPE`; `OpenFoodFactsClient` forwards `BuildConfig.VERSION_NAME` in its HTTP `User-Agent`.
- **FR-5 (UTC Timestamp Gating & Compact APK Naming):** `BuildConfig.BUILD_TIMESTAMP` defaults to `"dev"` unless `-PincludeTimestamp=true` is passed (which emits the current UTC `yyyyMMdd-HHmm` stamp) so compilation and R8 task caches remain warm. Output APKs (`debug`, `dist`, `release`) always follow `app-<variant>-v<apkVersion>-<UTC yyyyMMdd-HHmm>.apk`, where `<apkVersion>` omits `.0` when `VERSION_PATCH == 0` (e.g., `app-debug-v1.2-yyyyMMdd-HHmm.apk` and `app-dist-v1.2-yyyyMMdd-HHmm.apk`).
- **FR-6 (CI Change Detection):** `.github/workflows/ci.yml` includes `version.properties` in the `changes` job path filter so PRs that bump the app version always run the `android-check` job.

## Non-functional requirements

- **Cacheability:** Development and PR builds without `-PincludeTimestamp=true` must emit deterministic `BuildConfig` fields so Gradle build/compilation caches remain valid across minutes.
- **Monotonic Upgrade Safety:** Any SemVer increment compliant with `version.properties` bounds produces a strictly higher Android `versionCode` than both prior SemVer values and earlier legacy single-digit codes.

## Acceptance criteria

- **AC-1:** Changing `version.properties` updates `BuildConfig.VERSION_NAME` (`MAJOR.MINOR.PATCH`) and `BuildConfig.VERSION_CODE` (`MAJOR * 10000 + MINOR * 100 + PATCH`) automatically on the next Gradle build without editing Kotlin or XML files.
- **AC-2:** Missing or invalid (`< 0`, minor/patch `>= 100`, major exceeding upper bound, or `0.0.0`) components fail Gradle configuration and fail `AppVersion.computeVersionCode` validation.
- **AC-3:** `app_name` in both EN and RU resource files equals `Health Journal` (no version suffix).
- **AC-4:** `AboutAppDialog` renders `BuildConfig.VERSION_NAME`, `BuildConfig.VERSION_CODE`, `BuildConfig.BUILD_TIMESTAMP`, and `BuildConfig.BUILD_TYPE`.
- **AC-5:** Running `./gradlew :app:assembleDebug` or `./gradlew :app:assembleDist` without `-PincludeTimestamp=true` keeps `BuildConfig.BUILD_TIMESTAMP == "dev"` and produces `app-debug-v<apkVersion>-<UTC yyyyMMdd-HHmm>.apk` / `app-dist-v<apkVersion>-<UTC yyyyMMdd-HHmm>.apk` (e.g. `app-debug-v1.2-yyyyMMdd-HHmm.apk`, `app-dist-v1.2-yyyyMMdd-HHmm.apk` when `VERSION_PATCH=0`); passing `-PincludeTimestamp=true` also sets `BuildConfig.BUILD_TIMESTAMP` to the matching UTC `yyyyMMdd-HHmm`.
- **AC-6:** `.github/workflows/ci.yml` watches `version.properties` under the `changes` job filter and passes `wiki/test_ci_workflow.py`.

## Out of scope

- Multi-flavor Store vs. FOSS version suffixes.
- Automated version bump commits/tags in GitHub Actions.

## Cross-references

- `Docs/psd/app-versioning.md` — technical design implementing these requirements.
- `Docs/tests/app-versioning.md` — automated and manual verification cases.
- `Docs/prd/github-ci-pipeline.md` — `-PincludeTimestamp` cacheability and CI workflow requirements.
- [[overview]] — single-module build configuration overview.

## Sources

- `version.properties` — single source of truth holding SemVer components.
- `app/build.gradle.kts` — Gradle parsing, validation, `defaultConfig` wiring, UTC timestamp gating, APK naming, and test property injection.
- `app/src/main/java/com/example/healthjournal/domain/AppVersion.kt` — pure domain validation and `versionCode`/`versionName` computation helpers.
- `app/src/main/java/com/example/healthjournal/ui/components/AboutAppDialog.kt` — About dialog displaying `VERSION_NAME`, `VERSION_CODE`, `BUILD_TIMESTAMP`, and `BUILD_TYPE`.
- `app/src/main/res/values/strings.xml` — EN `app_name` and `about_version_format` resources.
- `app/src/main/res/values-ru/strings.xml` — RU `app_name` and `about_version_format` resources.
- `app/src/main/java/com/example/healthjournal/data/remote/OpenFoodFactsClient.kt` — consumes `BuildConfig.VERSION_NAME` in HTTP `User-Agent`.
- `.github/workflows/ci.yml` — includes `version.properties` in Android change detection.
- `Docs/psd/app-versioning.md` — product specification.
- `Docs/tests/app-versioning.md` — verification test cases.
