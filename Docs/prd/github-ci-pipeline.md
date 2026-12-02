# GitHub Actions CI Pipeline — Product Requirements

> Automate repository-wide documentation checks, Android Lint, JVM unit tests, and slim distribution APK verification on GitHub Actions with JDK 25 while staying strictly within GitHub Free Tier compute, cache, and artifact quotas.

Last updated: 2026-12-02

## Overview

Today, all verification for Health Journal — wiki and product-doc linting (`wiki/lint.py`), Android static analysis, JVM unit tests (`:app:testDebugUnitTest`), distribution builds (`:app:assembleDist` in `app/build.gradle.kts`), and Compose/Room instrumented tests — must be run manually on a developer workstation. Nothing blocks a pull request (`feat/<topic>` → `main`) when unit tests regress, R8 shrinking fails on the `dist` build type, or `Docs/` / `wiki/` citations drift out of sync.

At the same time, naive Android CI configurations quickly exhaust **GitHub Free Tier** allowances on private repositories (**2,000 Linux minutes/month**, **500 MB** artifact storage with a 90-day default retention window, **10 GB** Actions cache, and a **10x** minute multiplier on macOS runners) and suffer from poor Gradle cache hit rates caused by per-minute build timestamps in `app/build.gradle.kts`.

This feature introduces a fast, cost-bounded GitHub Actions CI pipeline modeled after production Android open-source practices (`android/nowinandroid`, `signalapp/Signal-Android`, `thunderbird/thunderbird-android`).

## Goals / Non-goals

**Goals**

- Gate every pull request to `main` and every push to `main` with automated verification of documentation/vault health, Android Lint, JVM unit tests, and `dist` APK compilation + R8 shrinking on **JDK 25**.
- Keep monthly compute, cache, and artifact usage comfortably inside GitHub Free Tier limits by using `ubuntu-latest` exclusively (`1x` multiplier), auto-canceling stale runs, skipping Gradle when only docs change, and bounding artifact retention.
- Maximize Gradle task and dependency cache hit rates across runs by eliminating minute-granularity `BuildConfig` cache busting during CI builds and isolating cache writes to `main`.

**Non-goals**

- Running Android emulators / instrumented UI tests (`connectedDebugAndroidTest`) in GitHub Actions — UI tests continue to run locally per `AGENTS.md`.
- Automated Google Play Store deployment, Fastlane integration, or production release keystore signing (the `dist` build type already uses debug signing for personal distribution).
- Paid GitHub larger runners, self-hosted runners, macOS runners, or third-party cloud device farms (Firebase Test Lab, BrowserStack).
- Auto-downloading JDK toolchains locally via `foojay-resolver-convention` (JDK 25 is required pre-installed locally as documented in `AGENTS.md`).

## User stories

- As a maintainer reviewing a `feat/<topic>` pull request, I want CI to automatically run wiki/docs lint, Android Lint, JVM unit tests, and R8 assembly so regressions and broken citations are caught before merge.
- As a contributor editing only `Docs/` or `wiki/` markdown files, I want CI to validate the vault and docs catalog in seconds without waiting on or paying for a full Android Gradle build.
- As a repository owner on the GitHub Free Tier, I want redundant workflow runs canceled automatically, caches kept under 10 GB, and build artifacts expired within days so workflows never fail mid-month from quota exhaustion.
- As a user installing test builds from `main`, I want CI to publish the minified `dist` APK with a short retention window so a verified artifact is downloadable directly from the workflow run.

## Functional requirements

### 1. Workflow Triggers, Concurrency & Permissions
- **FR-1 (Triggers):** The primary CI workflow triggers on `push` to `main`, `pull_request` targeting `main`, and manual `workflow_dispatch`.
- **FR-2 (Concurrency Cancellation):** Workflow runs are grouped by workflow name and Git ref (`${{ github.head_ref || github.ref }}`) with `cancel-in-progress: true` so rapid pushes to a branch immediately terminate superseded runs.
- **FR-3 (Least-Privilege Permissions & Timeouts):** Workflow jobs declare top-level `permissions: contents: read` and explicit per-job `timeout-minutes` ceilings (`<= 5` minutes for lightweight checks, `<= 25` minutes for Android build/unit-test jobs) rather than inheriting GitHub's 360-minute default.

### 2. Fast Documentation & Vault Gate
- **FR-4 (Wiki & Product Docs Verification):** Every CI run executes a dedicated lightweight `ubuntu-latest` job (using full git history `fetch-depth: 0` so commit-date freshness checks work) that runs `wiki/test_lint.py`, `wiki/hooks/test_hooks.py`, and `wiki/lint.py`, failing the build if any failing lint finding (`STALE`, `UNTRACKED`, `BROKEN`, `DUPLICATE`, `STAMP`, `MISSING`) is reported.

### 3. Change Detection & Conditional Android Execution
- **FR-5 (Path Filtering on Pull Requests):** Pull requests evaluate changed file paths before launching Gradle. When a PR modifies only non-code paths (e.g., `Docs/**`, `wiki/**`, `conductor/**`, `qa-artifacts/**`, `*.md`), the Android Gradle build job is skipped while the `FR-4` documentation gate still runs. Pushes to `main` and `workflow_dispatch` always run the Android build job.

### 4. Reproducible & Cache-Friendly Gradle Setup
- **FR-6 (Wrapper Validation & JDK 25 Toolchain):** The Android job validates the Gradle wrapper checksum via `gradle/actions/wrapper-validation@v4` before executing any Gradle code, provisions Temurin **JDK 25** (`java-version: '25'`) via `actions/setup-java@v4` (supported by the repository's Gradle 9.x wrapper in `gradle/wrapper/gradle-wrapper.properties`), and aligns `java.toolchain` in `app/build.gradle.kts` to `JavaLanguageVersion.of(25)` (requiring JDK 25 pre-installed locally without `foojay-resolver-convention`, documented in `AGENTS.md`) while keeping Android/Kotlin bytecode targets (`compileOptions` / `jvmTarget`) at `21` so Gradle, KSP, and JVM unit tests execute on JDK 25 without downloading a secondary JDK.
- **FR-7 (CI-Specific Gradle Properties):** Before invoking Gradle, CI writes runner-scoped properties (`~/.gradle/gradle.properties`) disabling the single-use Gradle daemon (`org.gradle.daemon=false`), enabling the Gradle build cache (`org.gradle.caching=true`) and parallel execution (`org.gradle.parallel=true`), and sizing JVM heap/metaspace appropriately for standard 7 GB `ubuntu-latest` runners without mutating the tracked `gradle.properties`.
- **FR-8 (Protected Gradle Caching):** Dependency and build caches are managed via the official `gradle/actions/setup-gradle` action with `cache-read-only: true` on all non-`main` refs so pull requests benefit from `main`'s warm cache without polluting or evicting cache entries.
- **FR-9 (Deterministic Build Timestamp for Cacheability):** `buildTimestamp()` in `app/build.gradle.kts` gates dynamic `yyyyMMdd-HHmm` formatting behind an explicit Gradle property (e.g., `-PincludeTimestamp=true`), emitting a stable constant during standard CI verification so `BuildConfig.BUILD_TIMESTAMP` and variant output names do not invalidate Kotlin compilation and R8 task caches every minute.

### 5. Android Verification & Artifacts
- **FR-10 (Single-Invocation Lint, Unit Test & Slim APK Build):** The Android verification job runs Android Lint (`:app:lintDebug`), JVM unit tests (`:app:testDebugUnitTest`), and minified distribution packaging (`:app:assembleDist`) in a single `./gradlew` invocation to avoid repeated cold JVM/KSP startup overhead.
- **FR-11 (Quota-Safe Artifact Uploads):**
  - Unit test and Android Lint HTML/XML reports are uploaded **only when the job fails** (`if: failure()`) with `retention-days: 3`.
  - The compiled `dist` APK (`-PincludeTimestamp=true` when packaging downloadable artifacts) is uploaded **only on `main` pushes and `workflow_dispatch`** with `retention-days: 5`.

## Non-functional requirements

- **Free-Tier Minute Budget:** Standard PR verification (warm cache) targets `<= 6` minutes of `ubuntu-latest` wall-clock time (`1x` billing multiplier), allowing `> 300` full Android PR builds per month within a 2,000-minute private-repo budget; docs-only PRs target `<= 30` seconds.
- **Storage Ceiling Compliance:** Combined active workflow artifacts remain well below the **500 MB** GitHub Free Tier storage cap under daily development cadence via short retention windows (`3–5` days) and failure-only report uploads.
- **Cache Ceiling Compliance:** No `app/build/` intermediate directories are manually cached; `setup-gradle@v4` manages `~/.gradle/caches` and `~/.gradle/wrapper` within GitHub's **10 GB** repository cache limit.
- **Supply-Chain & Fork Safety:** Third-party GitHub Actions use major-version tags from trusted publishers (`actions/*@v4`, `gradle/actions/*@v4`, `dorny/paths-filter@v3`), run with read-only `GITHUB_TOKEN` permissions, and never expose write caches or secrets to untrusted pull requests.

## Acceptance criteria

- **AC-1:** Opening or updating a pull request against `main` automatically runs the Wiki & Docs Lint job and fails if `python3 wiki/lint.py`, `python3 wiki/test_lint.py`, or `python3 wiki/hooks/test_hooks.py` returns a non-zero exit code.
- **AC-2:** Pushing a new commit to an open PR while a previous CI run is still executing cancels the older run automatically within seconds.
- **AC-3:** Opening a PR that modifies only files under `Docs/` or `wiki/` runs `Wiki & Docs Lint` and skips `Build, Lint & Unit Tests`.
- **AC-4:** Opening a PR that modifies files under `app/` or `gradle/` runs `:app:lintDebug`, `:app:testDebugUnitTest`, and `:app:assembleDist` on `ubuntu-latest` with **JDK 25** in a single Gradle invocation without downloading a secondary JDK.
- **AC-5:** Running `./gradlew :app:testDebugUnitTest` twice back-to-back across two minutes with no source changes achieves Gradle `FROM-CACHE` / `UP-TO-DATE` hits on `:app:compileDebugKotlin` (proving `BUILD_TIMESTAMP` no longer busts the cache on every minute).
- **AC-6:** On PR runs, `setup-gradle@v4` operates in `cache-read-only` mode; on `main` pushes, `setup-gradle@v4` writes updated cache entries.
- **AC-7:** Passing PR runs upload **zero** artifacts; failing runs upload lint/test reports with `retention-days: 3`; `main` / manual runs upload the `dist` APK with `retention-days: 5`.
- **AC-8:** No workflow file specifies `macos-*` or `windows-*` runners, and every job declares an explicit `timeout-minutes` value and read-only default `permissions`.

## Out of scope

- Android emulator / instrumented UI test execution (`connectedDebugAndroidTest`) in GitHub Actions.
- Automated Play Console uploads, AAB signing with production release keys, or GitHub Releases tagging workflows.
- Code coverage enforcement gates (e.g., JaCoCo/Kover PR comment bots) — can be layered onto the unit-test job in a follow-up track.
- Automated dependency-update bots (Dependabot / Renovate) configuration.

## Cross-references

- `Docs/psd/github-ci-pipeline.md` — the technical specification that implements these requirements.
- `Docs/tests/github-ci-pipeline.md` — the verification test cases that cover them.
- [[unit-tests]] — the JVM and MockK unit test suite executed on every code PR.

## Sources

- `.github/workflows/ci.yml` — defines the 3-job GitHub Actions workflow (`docs-and-wiki`, `changes`, `android-check`).
- `.github/ci-gradle.properties` — defines runner-scoped Gradle daemon, caching, and JVM heap settings.
- `app/build.gradle.kts` — owns JDK 25 `java.toolchain`, `JVM_21` bytecode target, the `dist` minified build type, `-PincludeTimestamp` gating, and the `-PcomposeRunner=true` instrumentation guard.
- `app/src/main/java/com/example/healthjournal/export/RestoreViewModel.kt` — guards `resolveCacheDir` against null/throwing relaxed-mock `File.path` on JDK 25.
- `build.gradle.kts` — owns root Android Gradle Plugin, Kotlin Compose, and KSP plugin versions.
- `gradle/wrapper/gradle-wrapper.properties` — owns the Gradle distribution version supporting execution on JDK 25.
- `settings.gradle.kts` — owns Gradle plugin/dependency repositories and module inclusion.
- `gradle.properties` — owns baseline Gradle JVM arguments and AndroidX/KSP properties.
- `gradlew` — Gradle wrapper entrypoint validated and invoked in CI.
- `wiki/lint.py` — deterministic vault and `Docs/` linter enforced by the fast CI gate.
- `wiki/test_lint.py` — unit self-tests for the vault and docs linter.
- `wiki/hooks/test_hooks.py` — self-tests for the repository's wiki hooks.
- `wiki/test_ci_workflow.py` — contract tests verifying CI workflow and Gradle property invariants.
- `Docs/index.md` — feature documentation catalog checked for completeness by the lint job.
- `Docs/psd/github-ci-pipeline.md` — technical specification.
- `Docs/tests/github-ci-pipeline.md` — verification test cases.
