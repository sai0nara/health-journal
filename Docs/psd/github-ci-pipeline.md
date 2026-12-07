# GitHub Actions CI Pipeline — Product Specification

> Technical design of the 3-job GitHub Actions workflow, JDK 25 toolchain configuration, cache-safe build timestamp gating, and Free-Tier quota guardrails.

Last updated: 2026-12-07

## Overview

The pipeline implements `Docs/prd/github-ci-pipeline.md` using a lean 3-job workflow on standard `ubuntu-latest` runners (`1x` Free-Tier minute billing) backed by official Gradle wrapper validation and caching actions. To eliminate cold-build waste across consecutive commits, `app/build.gradle.kts` gates dynamic timestamp generation behind an explicit Gradle property and runs Gradle/KSP/JUnit directly on JDK 25 while keeping Android/Kotlin bytecode targets compatible with Android D8 and Kotlin 2.2.

## Architecture

The pipeline splits verification into three decoupled jobs inside `.github/workflows/ci.yml`:

1. **`docs-and-wiki` (always runs, `5` min ceiling):** Performs a full-history checkout (`fetch-depth: 0`) so `git log` commit dates remain available for `wiki/lint.py`, then executes the Python standard-library test suites and vault/docs linter.
2. **`changes` (always runs, `5` min ceiling):** Uses `dorny/paths-filter@v3` with scoped `contents: read` + `pull-requests: read` permissions to determine whether Android source, Gradle/version configuration (`version.properties`), or CI files changed.
3. **`android-check` (skipped on docs-only PRs, `25` min ceiling):** Validates the Gradle wrapper checksum, installs Temurin JDK 25, copies `.github/ci-gradle.properties` to `~/.gradle/gradle.properties`, configures `gradle/actions/setup-gradle@v4` with read-only cache access on non-`main` refs, and runs `:app:lintDebug`, `:app:testDebugUnitTest`, and `:app:assembleDist` in one Gradle invocation.

**Testing seams:**
- CI workflow structure, permissions, runner constraints, cache flags, and retention policies are statically verified offline by `wiki/test_ci_workflow.py` (standard library only, no third-party YAML dependency).
- `BuildConfig.BUILD_TIMESTAMP` and `-PincludeTimestamp` behavior are verified in JVM unit tests via `app/src/test/java/com/example/healthjournal/BuildConfigContractTest.kt`.

## Data flow

1. A `push` to `main`, `pull_request` to `main`, or `workflow_dispatch` triggers `.github/workflows/ci.yml`; GitHub immediately cancels any active run sharing the same workflow and ref (`concurrency` group with `cancel-in-progress: true`).
2. `docs-and-wiki` and `changes` start in parallel on `ubuntu-latest`.
3. `docs-and-wiki` runs `wiki/test_lint.py`, `wiki/hooks/test_hooks.py`, `wiki/test_ci_workflow.py`, and `wiki/lint.py`.
4. `changes` outputs `android == 'true'` if any watched Android/Gradle/CI path changed.
5. `android-check` runs when the event is not `pull_request` OR `changes.outputs.android == 'true'`.
6. `android-check` validates `gradle/wrapper/gradle-wrapper.jar` via `gradle/actions/wrapper-validation@v4`, provisions JDK 25 via `actions/setup-java@v4`, installs `.github/ci-gradle.properties` (`org.gradle.daemon=false`, `org.gradle.caching=true`, `org.gradle.parallel=true`, tuned JVM heap/metaspace), and restores `~/.gradle` caches via `gradle/actions/setup-gradle@v4` (`cache-read-only: true` outside `refs/heads/main`).
7. Gradle runs `:app:lintDebug :app:testDebugUnitTest :app:assembleDist` once, injecting `-PincludeTimestamp=true` only on `main` pushes and `workflow_dispatch` (defaulting to a constant `"dev"` in `app/build.gradle.kts` on PRs so Kotlin/R8 caches stay warm).
8. On failure, JUnit and Android Lint HTML reports are uploaded with `retention-days: 3`. On success for `main` or `workflow_dispatch`, the `dist` APK is uploaded with `retention-days: 5`.

## Components

| Component | File | Responsibility |
|---|---|---|
| CI Workflow | `.github/workflows/ci.yml` | Orchestrates concurrency, permissions, `docs-and-wiki`, `changes`, `android-check`, and bounded artifact uploads. |
| CI Gradle Properties | `.github/ci-gradle.properties` | Supplies runner-only non-daemon, build-cache, parallel, and JVM heap settings copied to `~/.gradle/gradle.properties`. |
| Module Build Config | `app/build.gradle.kts` | Sets `java.toolchain` to JDK 25 (retaining `JVM_21` target), gates `resolvedBuildTimestamp` on `-PincludeTimestamp=true`, and forwards `healthjournal.includeTimestamp` to `Test` tasks. |
| Cache Dir Guard | `app/src/main/java/com/example/healthjournal/export/RestoreViewModel.kt` | Checks `application.cacheDir` and `it.path` inside `runCatching` in `resolveCacheDir` so relaxed MockK `File` instances on JDK 25 fall back cleanly to `java.io.tmpdir`. |
| CI Contract Suite | `wiki/test_ci_workflow.py` | Verifies Free-Tier, security, JDK 25, caching, and retention invariants in `.github/workflows/ci.yml` and `.github/ci-gradle.properties`. |
| BuildConfig Contract Test | `app/src/test/java/com/example/healthjournal/BuildConfigContractTest.kt` | Verifies `BuildConfig.BUILD_TIMESTAMP` matches the `-PincludeTimestamp` flag. |

## Edge cases & failure handling

| Scenario | Handling | Outcome |
|---|---|---|
| Rapid consecutive commits pushed to an open PR | `concurrency` `cancel-in-progress: true` grouped by workflow + ref | Superseded runs terminate immediately instead of burning Linux minutes. |
| PR touches only `Docs/`, `wiki/`, or `conductor/` | `dorny/paths-filter@v3` outputs `android == 'false'` | `docs-and-wiki` runs; `android-check` is skipped cleanly. |
| `dorny/paths-filter@v3` inspects PR files under restricted `GITHUB_TOKEN` | Job-level `permissions` on `changes` adds `pull-requests: read` while top-level stays `contents: read` | API call succeeds without elevating write permissions anywhere. |
| Relaxed `MockK` `Application.cacheDir` `File` on JDK 25 | `RestoreViewModel.resolveCacheDir` guards both `cacheDir` and `it.path` inside `runCatching` | Unit tests fall back to `java.io.tmpdir` instead of throwing `NullPointerException`. |
| Gradle/Kotlin task cache invalidation across minutes | `resolvedBuildTimestamp` emits `"dev"` unless `-PincludeTimestamp=true` | `:app:compileDebugKotlin` hits `UP-TO-DATE` / `FROM-CACHE` on repeated PR builds. |
| Hung Gradle build or artifact storage bloat | Explicit per-job `timeout-minutes` (`5` / `25`), failure-only reports (`3` days), `main`/manual APKs (`5` days) | Protects the 2,000-minute and 500 MB Free-Tier caps. |

## Dependencies

- GitHub Actions hosted `ubuntu-latest` runners and official actions (`actions/checkout@v4`, `actions/setup-java@v4`, `actions/upload-artifact@v4`, `gradle/actions/wrapper-validation@v4`, `gradle/actions/setup-gradle@v4`, `dorny/paths-filter@v3`).
- Gradle 9.x wrapper (`gradle/wrapper/gradle-wrapper.properties`) running on Temurin JDK 25 (locally pre-installed per `AGENTS.md`, without `foojay-resolver-convention`).
- Stock `python3` + `git` for `wiki/` lint and CI contract checks.

## Cross-references

- `Docs/prd/github-ci-pipeline.md` — the requirements this specification implements.
- `Docs/tests/github-ci-pipeline.md` — the test cases that verify these requirements and edge cases.
- `Docs/prd/app-versioning.md` — single-source-of-truth SemVer and `dist` APK naming requirements.
- `Docs/psd/app-versioning.md` — single-source-of-truth SemVer and `dist` APK naming design.
- [[unit-tests]] — JVM unit suite executed in `android-check`.
- [[overview]] — single-module project layout and build configuration overview.

## Sources

- `.github/workflows/ci.yml` — workflow definition, job graph, triggers, permissions, and artifact rules.
- `.github/ci-gradle.properties` — runner-scoped Gradle tuning flags.
- `app/build.gradle.kts` — JDK 25 `java.toolchain`, `resolvedBuildTimestamp`, and `Test` system property wiring.
- `app/src/main/java/com/example/healthjournal/export/RestoreViewModel.kt` — JDK 25 relaxed-mock `resolveCacheDir` safety fix.
- `app/src/test/java/com/example/healthjournal/BuildConfigContractTest.kt` — unit test for `BuildConfig.BUILD_TIMESTAMP`.
- `wiki/test_ci_workflow.py` — automated Python contract checks for CI configuration.
- `AGENTS.md` — local JDK 25 `JAVA_HOME` setup instructions.
- `Docs/prd/github-ci-pipeline.md` — requirements this specification implements.
- `Docs/tests/github-ci-pipeline.md` — verification test cases.
