# Specification: GitHub Actions CI Pipeline (JDK 25 & Free-Tier Optimized)

## Overview
Introduce an automated, quota-bounded GitHub Actions Continuous Integration pipeline (`.github/workflows/ci.yml` + `.github/ci-gradle.properties`) for `Health Journal` (`Docs/prd/github-ci-pipeline.md`). The pipeline gates every pull request and `main` push with vault/docs validation (`wiki/lint.py`), Android Lint (`:app:lintDebug`), JVM unit tests (`:app:testDebugUnitTest`), and slim R8-minified APK assembly (`:app:assembleDist`) running on **JDK 25** and `ubuntu-latest`, while eliminating the per-minute `buildTimestamp()` Gradle cache buster in `app/build.gradle.kts`.

## Architecture & Technical Decisions
- **JDK 25 Toolchain & Local Parity (No `foojay`):** Require JDK 25 pre-installed locally without adding `foojay-resolver-convention` (updating `AGENTS.md` `JAVA_HOME` instructions to `/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home`) and provision Temurin **JDK 25** (`java-version: '25'`) in CI via `actions/setup-java@v4`. Align `java.toolchain.languageVersion` in `app/build.gradle.kts` to `JavaLanguageVersion.of(25)` while keeping `compileOptions` (`JavaVersion.VERSION_21`) and `kotlin.compilerOptions.jvmTarget` (`JvmTarget.JVM_21`) at `21` for Android D8/Kotlin 2.2 bytecode compatibility — ensuring Gradle 9.6, KSP, and JVM unit tests execute directly on JDK 25 with zero secondary JDK downloads.
- **Trusted Major-Version Action Tags:** Pin official actions by major version (`actions/checkout@v4`, `actions/setup-java@v4`, `gradle/actions/wrapper-validation@v4`, `gradle/actions/setup-gradle@v4`, `dorny/paths-filter@v3`, `actions/upload-artifact@v4`) under least-privilege `permissions: contents: read`.
- **Lean 3-Job `ubuntu-latest` Topology (No Emulator Job):** Keep CI strictly to `docs-and-wiki`, `changes`, and `android-check` on standard `ubuntu-latest` (`1x` Free-Tier minute multiplier). Instrumented emulator jobs (`connectedDebugAndroidTest`) are omitted from CI and continue to run locally per `AGENTS.md`.
- **Deterministic Build Timestamp (`app/build.gradle.kts`):** Gate `SimpleDateFormat("yyyyMMdd-HHmm")` inside `buildTimestamp()` behind `-PincludeTimestamp=true` (emitting a constant `"dev"` otherwise) so `BuildConfig.BUILD_TIMESTAMP` and APK output filenames remain stable across builds and allow full Gradle task-cache hits (`FROM-CACHE` / `UP-TO-DATE`).

## Functional Requirements

### 1. Workflow Triggers, Concurrency & Security Guardrails
- **FR-1 (Triggers):** `.github/workflows/ci.yml` triggers on `push` to `main`, `pull_request` targeting `main`, and `workflow_dispatch`.
- **FR-2 (Concurrency Cancellation):** Group runs by `${{ github.workflow }}-${{ github.head_ref || github.ref }}` with `cancel-in-progress: true` to immediately cancel superseded branch/PR runs.
- **FR-3 (Permissions & Timeouts):** Enforce top-level `permissions: contents: read` and explicit per-job `timeout-minutes` (`5` min for `docs-and-wiki` and `changes`; `25` min for `android-check`).

### 2. Fast Documentation & Vault Gate
- **FR-4 (Wiki & Product Docs Verification):** `docs-and-wiki` checks out the repo with `fetch-depth: 0` (preserving git commit dates for `REVIEW` freshness checks) and runs `python3 wiki/test_lint.py`, `python3 wiki/hooks/test_hooks.py`, and `python3 wiki/lint.py` on every push and PR regardless of changed paths.

### 3. Path Filtering & Gradle Setup
- **FR-5 (PR Path Filtering):** `changes` uses `dorny/paths-filter@v3` to check whether Android/CI inputs changed (`app/**`, `gradle/**`, `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`, `gradlew`, `.github/**`). On `pull_request`, `android-check` is skipped when only docs/wiki/conductor files changed; on `push` to `main` and `workflow_dispatch`, `android-check` always runs.
- **FR-6 (Wrapper Validation & JDK 25 Setup):** `android-check` runs `gradle/actions/wrapper-validation@v4` prior to invoking Gradle and sets up Temurin JDK 25 via `actions/setup-java@v4`.
- **FR-7 (CI Gradle Properties):** Copy `.github/ci-gradle.properties` to `~/.gradle/gradle.properties` configuring `org.gradle.daemon=false`, `org.gradle.caching=true`, `org.gradle.parallel=true`, and `org.gradle.jvmargs=-Xmx3g -XX:MaxMetaspaceSize=1g -Dfile.encoding=UTF-8` without modifying the tracked root `gradle.properties`.
- **FR-8 (Protected Gradle Cache):** Configure `gradle/actions/setup-gradle@v4` with `cache-read-only: ${{ github.ref != 'refs/heads/main' }}` so PRs read warm caches from `main` without polluting or evicting entries in GitHub's 10 GB cache pool.
- **FR-9 (Cache-Safe Build Timestamp):** Update `buildTimestamp()` in `app/build.gradle.kts` to return `"dev"` by default and format `yyyyMMdd-HHmm` only when `-PincludeTimestamp=true` is supplied.

### 4. Android Verification & Quota-Safe Artifacts
- **FR-10 (Single-Invocation Gradle Verification):** Execute `./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDist --stacktrace` in a single step (passing `-PincludeTimestamp=true` on `main` pushes and `workflow_dispatch` so downloadable APKs carry build timestamps, while PR runs keep `"dev"` for maximum cache reuse).
- **FR-11 (Artifact Retention Discipline):**
  - Upload unit-test and lint reports (`app/build/reports/tests/testDebugUnitTest/`, `app/build/reports/lint-results-debug.html`) **only on failure** (`if: failure()`) with `retention-days: 3`.
  - Upload `app/build/outputs/apk/dist/*.apk` **only on `main` pushes and `workflow_dispatch`** (`if: success() && (github.ref == 'refs/heads/main' || github.event_name == 'workflow_dispatch')`) with `retention-days: 5`.

## Non-Functional Requirements
- **Free-Tier Compute Budget:** Exclusively use `ubuntu-latest` (`1x` multiplier); warm-cache PR runs target `<= 6` minutes and docs-only PRs target `<= 30` seconds.
- **Storage & Cache Quotas:** Keep artifact storage well below GitHub Free Tier's `500 MB` limit (`0 MB` uploaded on green PRs; `3–5` day retention elsewhere) and keep Gradle cache inside the `10 GB` repo limit.
- **Documentation & Tech-Stack Parity:** Document GitHub Actions + JDK 25 in `conductor/tech-stack.md` and `AGENTS.md`, align `Docs/prd/github-ci-pipeline.md` (removing the deferred emulator job), author `Docs/psd/github-ci-pipeline.md` and `Docs/tests/github-ci-pipeline.md`, and promote `github-ci-pipeline` in `Docs/index.md` with `python3 wiki/lint.py` exiting `0`.

## Acceptance Criteria
- **AC-1:** `docs-and-wiki` runs on every PR/push and fails on any non-zero exit from `wiki/test_lint.py`, `wiki/hooks/test_hooks.py`, or `wiki/lint.py`.
- **AC-2:** Rapid consecutive pushes on the same PR/ref automatically cancel in-progress runs.
- **AC-3:** Docs/wiki-only PRs run `docs-and-wiki` and skip `android-check`.
- **AC-4:** Code PRs run `:app:lintDebug`, `:app:testDebugUnitTest`, and `:app:assembleDist` in one Gradle invocation on `ubuntu-latest` + **JDK 25** with zero secondary JDK downloads.
- **AC-5:** Running `./gradlew :app:testDebugUnitTest` twice across consecutive minutes without `-PincludeTimestamp=true` hits `UP-TO-DATE` / `FROM-CACHE` on `:app:compileDebugKotlin`, while `-PincludeTimestamp=true` emits a `yyyyMMdd-HHmm` timestamp.
- **AC-6:** `setup-gradle@v4` runs with `cache-read-only: true` on PRs and writes caches only on `main`.
- **AC-7:** Passing PRs upload zero artifacts; failing runs upload reports (`retention-days: 3`); `main` / `workflow_dispatch` runs upload the `dist` APK (`retention-days: 5`).
- **AC-8:** Automated workflow/build configuration verification tests pass locally on JDK 25, and `python3 wiki/lint.py` exits `0`.

## Out of Scope
- Android emulator / instrumented tests (`connectedDebugAndroidTest`) in GitHub Actions.
- Google Play Console publishing, production release keystore signing, and GitHub Releases tagging.
- JaCoCo/Kover coverage comment bots and Dependabot/Renovate automation.
