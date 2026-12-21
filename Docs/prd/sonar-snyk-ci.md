# SonarCloud & Snyk CI Integration — Product Requirements

> Enforce automated static code quality, JVM unit-test coverage (`>= 80.0%` on New Code), Android Lint ingestion, and dependency vulnerability (SCA) gates on every code pull request and `main` push via SonarCloud and Snyk Open Source within Free-Plan and GitHub Actions budgets.

Last updated: 2026-12-21

> **Status: IMPLEMENTED (Pending Runbook & PR Rollout).** This PRD records the groomed product, CI, and security requirements (`G1`–`G9`, `V1`–`V10` resolved). JaCoCo coverage, `org.sonarqube`, Snyk CLI gating, and `wiki/test_ci_workflow.py` contract checks are implemented alongside `Docs/psd/sonar-snyk-ci.md` and `Docs/tests/sonar-snyk-ci.md`; external SonarCloud/Snyk account setup and PR rollout follow `conductor/tracks/sonar_snyk_ci_20261208/runbook.md`.

## Overview

The baseline CI workflow in `.github/workflows/ci.yml` (`Docs/prd/github-ci-pipeline.md`) verifies vault and product-doc health, Android Lint (`:app:lintDebug`), JVM unit tests (`:app:testDebugUnitTest`), and R8-minified distribution assembly (`:app:assembleDist`) on Temurin JDK 25. However, three quality and security blind spots remain:

1. **No continuous static analysis or maintainability trend gate:** Android Lint executes without PR check annotations, cognitive-complexity tracking, duplication checks, Kotlin security-hotspot tracking, or historical technical-debt visibility.
2. **No automated code-coverage enforcement:** Although `AGENTS.md` and `conductor/workflow.md` mandate `>= 80.0%` unit-test coverage on New Code, `build.gradle.kts` and `app/build.gradle.kts` have no coverage plugin configured, leaving coverage verification manual.
3. **No Software Composition Analysis (SCA) for third-party dependencies:** `app/build.gradle.kts` packages network, cryptography, archive, PDF, barcode, and media libraries (OkHttp, Google Auth and Drive clients, Zip4j AES-256, iText7, Gson, ML Kit, Coil, RichEditor), yet nothing scans the resolved `distRuntimeClasspath` dependency graph for newly disclosed CVEs on pull requests or between commits.

This feature integrates **SonarCloud** (`https://sonarcloud.io`) and **Snyk Open Source** into `.github/workflows/ci.yml` as blocking quality and security gates for the public repository `https://github.com/sai0nara/health-journal` (`G1`) while preserving strict compute, cache, artifact, and monthly scan budgets (`V2`).

## Grooming Decisions (G1–G9, V1–V10)

All Definition-of-Ready gaps and imprecise terms audited prior to technical design are resolved below:

- **G1 (Resolved — Public Repository Visibility & SonarCloud Coordinates):** `https://github.com/sai0nara/health-journal` operates as a **public** GitHub repository eligible for the **SonarCloud Free plan** with fixed project coordinates `sonar.organization=sai0nara` and `sonar.projectKey=sai0nara_health-journal`. Workflow resource guardrails from `Docs/prd/github-ci-pipeline.md` (`ubuntu-latest` runners, `25`-minute job ceiling, failure-only PR artifacts, read-only PR Gradle caches) remain enforced.
- **G2 (Resolved — Core Gradle JaCoCo Coverage Engine on JDK 25):** Use Gradle's built-in `jacoco` plugin (`toolVersion = "0.8.14"`, compatible with JDK 25 runtime execution and MockK dynamic proxies over `JVM_21` compiled classfiles) with a registered `:app:jacocoDebugUnitTestReport` task reading `testDebugUnitTest.exec` and emitting `app/build/reports/jacoco/jacocoDebugUnitTestReport/jacocoDebugUnitTestReport.xml` plus HTML output under `app/build/reports/jacoco/jacocoDebugUnitTestReport/html/` (`V3`).
- **G3 (Resolved — Missing-Secret & External Fork PR Policy):** On `push` to `main`, `workflow_dispatch`, and same-repository pull requests (`github.event.pull_request.head.repo.full_name == github.repository`), missing or empty `SONAR_TOKEN` or `SNYK_TOKEN` fails the job (`exit 1`) with an explicit diagnostic error. On external fork pull requests (`github.event.pull_request.head.repo.full_name != github.repository`), where GitHub withholds repository secrets, CI still runs `:app:lintDebug`, `:app:testDebugUnitTest`, `:app:jacocoDebugUnitTestReport`, and `:app:assembleDist`, skips only the remote `:sonar` and `snyk test` steps with a GitHub Actions `::warning::` annotation, and never uses `pull_request_target` (`V10`).
- **G4 (Resolved — SonarCloud GitHub App Check Run Gate & Webhook Hotspot Flow):** Gradle runs `:sonar` with `sonar.qualitygate.wait=false` so the scanner uploads analysis results and exits `0` on transport/analysis completion; blocking merge enforcement is performed by the **SonarCloud GitHub App Check Run** (`SonarCloud Code Analysis`) configured as a required branch-protection check on `main`. Reviewing a new Security Hotspot in the SonarCloud web UI updates the GitHub PR check via webhook in `< 5` seconds without re-running `android-check` or consuming extra CI minutes.
- **G5 (Resolved — Closed Coverage Exclusion Set):** Coverage XML calculation applies an exact 16-pattern bytecode exclusion list covering generated Android/Room/Compose classes and device-only framework surfaces (`V4`), while keeping `domain/**`, `viewmodel/**`, `data/**` (excluding `*_Impl*`), `sync/**`, `export/**`, `auth/**`, `util/**`, `health/WorkoutHealthMapper*`, and `media/MediaCompressionService*` in coverage scope. SonarCloud static analysis and `:app:lintDebug` continue to scan `100%` of `app/src/main/`.
- **G6 (Resolved — Single-Job Gradle + Pinned Snyk CLI Orchestration & Lint Ordering):**
  1. `android-check` in `.github/workflows/ci.yml` sets `fetch-depth: 0` on `actions/checkout@v4`.
  2. `app/build.gradle.kts` configures `lint { xmlReport = true; htmlReport = true; abortOnError = true }`.
  3. Root `build.gradle.kts` registers `id("org.sonarqube") version "7.6.0.18749"` (`V5`, bumped from `6.0.1.5171` for Gradle `9.6.0` and AGP `9.4.0` compatibility), and task ordering declares `:sonar` `mustRunAfter` `:app:lintDebug`, `:app:testDebugUnitTest`, and `:app:jacocoDebugUnitTestReport`.
  4. `android-check` executes one `./gradlew` invocation with `--continue` so a `:app:lintDebug` failure still produces coverage XML, uploads lint and test findings to SonarCloud (when `SONAR_TOKEN` is available), and returns a non-zero Gradle exit code at the end of the invocation.
  5. Snyk runs in `android-check` via a version-pinned standalone `snyk-linux` release binary verified against its published `sha256` checksum before execution, scanning `distRuntimeClasspath` (`V7`) without adding unverified third-party Docker/composite GitHub Actions to `wiki/test_ci_workflow.py`.
- **G7 (Resolved — `workflow_dispatch` Branch Scoping):**
  - `:sonar` runs on `pull_request` targeting `main`, `push` to `main`, and `workflow_dispatch` when `github.ref == 'refs/heads/main'`. On `workflow_dispatch` triggered from a non-`main` branch (`github.ref != 'refs/heads/main'`), `:sonar` is skipped with a log notice so non-`main` manual runs never overwrite `main`'s SonarCloud baseline or fail SonarCloud Free single-branch limits.
  - `snyk test` runs on all code-touching `pull_request` runs, `push` to `main`, and `workflow_dispatch` runs (when `SNYK_TOKEN` is present per `G3`).
  - `snyk monitor` runs only after a passing `snyk test` when `github.ref == 'refs/heads/main'` (`push` to `main` or `workflow_dispatch` on `main`).
- **G8 (Resolved — Automated `.snyk` Policy Schema & Expiry Enforcement):** `wiki/test_ci_workflow.py` (executed in `docs-and-wiki` on every PR and push) forbids `--ignore-policy` and `--trust-policies` flags in `.github/workflows/ci.yml` and, whenever `.snyk` exists at the repository root, parses every ignore rule to verify: (a) a non-empty `reason` (`>= 15` characters), (b) a valid ISO-8601 UTC `expires` date (`YYYY-MM-DD` or `YYYY-MM-DDTHH:MM:SSZ`), (c) `expires` is strictly in the future relative to current UTC date, and (d) `expires` is `<= 90` calendar days from current UTC date (`V8`).
- **G9 (Resolved — Snyk Free `200` Tests/Month Quota Alignment & Transient Outage Retry):** Monthly CI scan budget is capped at `<= 180` of Snyk Free's `200` Open Source CLI tests/month (`<= 150` code PR runs + `<= 30` `main` runs, reserving `>= 20` tests/month as `10%` operational headroom; `V2`). On transient network errors or HTTP `429` / `5xx` responses from SonarCloud or Snyk, the CI wrapper retries once after a `15`-second backoff and fails closed (`exit != 0`) if the retry also fails.
- **V1–V10 (Resolved — Testable Thresholds & Named Artifacts):**
  - **V1:** Coverage threshold standardized everywhere to `>= 80.0%` combined line and branch coverage on New Code (`new_coverage >= 80.0%`).
  - **V2:** Resource budgets quantified as `<= 10` minutes warm-cache wall-clock duration (`25`-minute hard job timeout), `<= 1,500` Linux minutes/month at `150` runs/month, `<= 180` of `200` Snyk Free CLI tests/month, `0` bytes uploaded on passing PRs, and `<= 50 MB` active failure/APK artifacts inside a `500 MB` storage budget.
  - **V3:** Coverage plugin and task fixed to core Gradle `jacoco` (`0.8.14`) and `:app:jacocoDebugUnitTestReport` writing `app/build/reports/jacoco/jacocoDebugUnitTestReport/jacocoDebugUnitTestReport.xml`.
  - **V4:** Coverage exclusions fixed to the exact 16 bytecode globs in `FR-2`.
  - **V5:** Sonar integration fixed to Gradle plugin `org.sonarqube` version `7.6.0.18749` (for Gradle `9.6.0` / AGP `9.4.0` compatibility) running `:sonar`.
  - **V6:** SonarCloud Quality Gate fixed to the exact 6 New Code conditions in `FR-6` (with `sonar.qualitygate.wait=false` per `G4`).
  - **V7:** Snyk Gradle target fixed to `--sub-project=app --configuration-matching='^distRuntimeClasspath$' --severity-threshold=high`.
  - **V8:** Watched config files added to `changes` in `.github/workflows/ci.yml` fixed to `'.snyk'` and `'sonar-project.properties'`.
  - **V9:** Failure artifact bundle (`retention-days: 3`) fixed to the exact 5 paths in `FR-14`.
  - **V10:** Conditional escape hatch `"unless escalated by policy"` removed from `AC-3`.

## Goals / Non-goals

**Goals**

- Gate every code-touching pull request targeting `main` and every `main` build with a **blocking SonarCloud Quality Gate** (`SonarCloud Code Analysis` GitHub App Check Run, `G4`) enforcing `>= 80.0%` unit-test coverage on New Code (`V1`), `A` ratings for Reliability, Security, and Maintainability, `100.0%` reviewed Security Hotspots, `<= 3.0%` Duplicated Lines on New Code, and imported `:app:lintDebug` XML findings.
- Generate deterministic JaCoCo `0.8.14` XML unit-test coverage reports on **JDK 25** via `:app:jacocoDebugUnitTestReport` (`G2`, `V3`) and feed both JaCoCo XML and `lint-results-debug.xml` into `:sonar` in one Gradle invocation without re-running unit tests (`G6`).
- Gate every code-touching pull request and `main` build with a **blocking Snyk Open Source SCA scan** (`distRuntimeClasspath`, `--severity-threshold=high`, `V7`) that fails CI when any **High** or **Critical** CVE exists in shipped application dependencies.
- Continuously monitor `main`'s resolved `distRuntimeClasspath` dependency snapshot in Snyk (`snyk monitor`) so newly disclosed CVEs trigger alerts between commits (`G7`).
- Keep wall-clock time (`<= 10` minutes warm cache), artifact storage (`<= 50 MB` active), cache usage (`<= 10 GB`), and monthly Snyk scans (`<= 180` of `200` tests/month) within quantified budgets (`G1`, `G9`, `V2`).

**Non-goals**

- Deploying or operating a self-hosted SonarQube Server instance.
- Enabling Snyk Code (SAST), Snyk Container, or Snyk IaC scanning — SonarCloud owns Kotlin and Android static code analysis while Snyk owns Gradle dependency SCA.
- Running Android emulator or instrumented Compose/Room tests (`connectedDebugAndroidTest`) in GitHub Actions — UI tests run locally on device/emulator per `AGENTS.md`.
- Automated dependency-upgrade PR bots (Snyk auto-fix PRs, Dependabot, or Renovate).
- Executing credentialed SonarCloud or Snyk scans on untrusted external fork PRs via `pull_request_target` (`G3`).

## User stories

- As a maintainer reviewing a `feat/<topic>` pull request, I want SonarCloud to publish the `SonarCloud Code Analysis` check run and PR summary showing New Code coverage, bugs, vulnerabilities, security hotspots, code smells, duplications, and Android Lint findings so regressions and under-tested code cannot merge into `main`.
- As a developer following `conductor/workflow.md`'s TDD workflow, I want `./gradlew :app:testDebugUnitTest :app:jacocoDebugUnitTestReport` on JDK 25 to produce local XML and HTML coverage reports so I can verify `>= 80.0%` New Code coverage before pushing (`G2`, `V1`).
- As a maintainer shipping a health-data application with AES-256 backup encryption and Google Drive sync, I want Snyk Open Source to fail pull requests introducing High or Critical dependency CVEs in `distRuntimeClasspath` and to monitor `main` between commits (`V7`).
- As a contributor editing only `Docs/**`, `wiki/**`, `conductor/**`, or root Markdown files, I want Gradle, SonarCloud, and Snyk skipped on pull requests so documentation checks finish in `<= 30` seconds and consume `0` Snyk monthly scan credits.
- As a maintainer handling an unpatched transitive CVE with no reachable exploit path, I want `.snyk` exceptions validated automatically in CI for a written rationale and an expiry `<= 90` days ahead so temporary ignores cannot become permanent blind spots (`G8`).

## Functional requirements

### 1. JVM Unit-Test Coverage & Android Lint Report Generation
- **FR-1 (JDK 25 JaCoCo XML & HTML Generation):** `app/build.gradle.kts` applies Gradle's core `jacoco` plugin with `toolVersion = "0.8.14"` and registers `:app:jacocoDebugUnitTestReport` (`JacocoReport`), bound to `:app:testDebugUnitTest` execution data (`testDebugUnitTest.exec`), emitting `app/build/reports/jacoco/jacocoDebugUnitTestReport/jacocoDebugUnitTestReport.xml` (`xml.required.set(true)`) and `app/build/reports/jacoco/jacocoDebugUnitTestReport/html/` (`html.required.set(true)`) on JDK 25 in a single test pass (`G2`, `V3`).
- **FR-2 (Coverage Exclusions vs. Full Static Analysis Scope):**
  - `:app:jacocoDebugUnitTestReport` class directories and SonarCloud `sonar.coverage.exclusions` apply the exact closed 16-pattern exclusion list (`G5`, `V4`):
    1. `**/R.class`
    2. `**/R$*.class`
    3. `**/BuildConfig.*`
    4. `**/Manifest*.*`
    5. `**/*_Impl*.*`
    6. `**/ComposableSingletons$*.*`
    7. `com/example/healthjournal/MainActivity*`
    8. `com/example/healthjournal/HealthJournalApplication*`
    9. `com/example/healthjournal/PermissionsRationaleActivity*`
    10. `com/example/healthjournal/ui/screens/**`
    11. `com/example/healthjournal/ui/components/**`
    12. `com/example/healthjournal/ui/theme/**`
    13. `com/example/healthjournal/ui/format/**`
    14. `com/example/healthjournal/health/HealthConnectManager*`
    15. `com/example/healthjournal/health/HealthConnectWorkoutDataSource*`
    16. `com/example/healthjournal/media/MlKitBarcodeAnalyzer*`
  - All other packages under `app/src/main/java/com/example/healthjournal/` (`domain/**`, `viewmodel/**`, `data/**` excluding `*_Impl*`, `sync/**`, `export/**`, `auth/**`, `util/**`, `health/WorkoutHealthMapper*`, and `media/MediaCompressionService*`) remain included in coverage calculation.
  - SonarCloud static code rules and `:app:lintDebug` scan `100%` of production source files under `app/src/main/`, with zero source exclusions on `ui/**`.
- **FR-3 (Deterministic Android Lint XML & HTML Output):** `app/build.gradle.kts` explicitly configures `android.lint` with `xmlReport = true`, `htmlReport = true`, and `abortOnError = true`, producing `app/build/reports/lint-results-debug.xml` and `app/build/reports/lint-results-debug.html` during `:app:lintDebug` (`G6`).

### 2. SonarCloud Static Analysis & Quality Gate
- **FR-4 (Full Git History Checkout):** `android-check` in `.github/workflows/ci.yml` configures `actions/checkout@v4` with `fetch-depth: 0` so Git blame data and merge-base diffing against `main` accurately classify New Code (`G6`).
- **FR-5 (SonarScanner for Gradle Configuration):** Root `build.gradle.kts` applies `id("org.sonarqube") version "7.6.0.18749"` (`V5`) configured with:
  - `sonar.host.url = "https://sonarcloud.io"`,
  - `sonar.organization = "sai0nara"` and `sonar.projectKey = "sai0nara_health-journal"` (`G1`),
  - `:app:sonarResolver` auto-discovering `:app`'s Android source and test sets (`app/src/main/java`, `app/src/main/res`, `app/src/test/java`) without duplicating `sonar.sources`/`sonar.tests` on the root project,
  - `sonar.coverage.jacoco.xmlReportPaths` pointing to `app/build/reports/jacoco/jacocoDebugUnitTestReport/jacocoDebugUnitTestReport.xml`,
  - `sonar.androidLint.reportPaths` pointing to `app/build/reports/lint-results-debug.xml`, and
  - `sonar.qualitygate.wait = "false"` (`G4`), with `:sonar` ordered via `mustRunAfter` after `:app:lintDebug`, `:app:testDebugUnitTest`, and `:app:jacocoDebugUnitTestReport` (`G6`).
- **FR-6 (Blocking Quality Gate Policy via GitHub App Check Run):** The SonarCloud project Quality Gate enforces these 6 conditions on **New Code** (`V6`) and publishes the `SonarCloud Code Analysis` GitHub App Check Run as a required status check for merging to `main` (`G4`):
  1. `new_coverage >= 80.0%` (evaluated by SonarCloud when New Code contains `>= 20` coverable lines, `V1`),
  2. `new_reliability_rating == A` (`0` new Bugs),
  3. `new_security_rating == A` (`0` new Vulnerabilities),
  4. `new_maintainability_rating == A`,
  5. `new_security_hotspots_reviewed == 100.0%`, and
  6. `new_duplicated_lines_density <= 3.0%`.
- **FR-7 (Trigger & Branch Baseline Scoping):**
  - On same-repo `pull_request` events targeting `main`, `:sonar` analyzes the PR diff against `main` and triggers SonarCloud PR decoration and the `SonarCloud Code Analysis` check run.
  - On `push` to `main` and `workflow_dispatch` where `github.ref == 'refs/heads/main'`, `:sonar` updates the `main` branch baseline.
  - On `workflow_dispatch` where `github.ref != 'refs/heads/main'`, `:sonar` is skipped with a log notice (`G7`).

### 3. Snyk Open Source Dependency (SCA) Gate
- **FR-8 (Checksum-Verified Snyk CLI & `distRuntimeClasspath` Gate):** On code-touching pull requests targeting `main`, pushes to `main`, and `workflow_dispatch` runs (subject to `G3` fork handling), `android-check` downloads a version-pinned `snyk-linux` CLI binary from `https://downloads.snyk.io/cli/`, verifies its `sha256sum`, and executes:
  `snyk test --sub-project=app --configuration-matching='^distRuntimeClasspath$' --severity-threshold=high --json-file-output=app/build/reports/snyk/snyk-dist.json`
  failing the workflow (`exit != 0`) whenever any **High** or **Critical** vulnerability unignored by `.snyk` is detected (`G6`, `V7`, `V9`).
- **FR-9 (Continuous Dependency Monitoring on `main` Only):** When `github.ref == 'refs/heads/main'` (`push` to `main` or `workflow_dispatch` on `main`) and `snyk test` exits `0`, `android-check` executes `snyk monitor --sub-project=app --configuration-matching='^distRuntimeClasspath$'` to update `main`'s monitored dependency snapshot in Snyk. Pull requests and non-`main` `workflow_dispatch` runs never invoke `snyk monitor` (`G7`).
- **FR-10 (Tracked & Lint-Enforced `.snyk` Ignore Policy):** Temporary CVE exceptions are stored exclusively in a root `.snyk` file. `wiki/test_ci_workflow.py` rejects `--ignore-policy` and `--trust-policies` in `.github/workflows/ci.yml` and validates every ignore block in `.snyk` (when the file exists) for a non-empty `reason` (`>= 15` characters) and an ISO-8601 UTC `expires` timestamp strictly in the future and `<= 90` calendar days from the check execution date (`G8`).

### 4. CI Pipeline Orchestration, Path Filtering & Security
- **FR-11 (Docs-Only Skip & Watched Config Paths):** The `changes` job (`dorny/paths-filter@v3`) in `.github/workflows/ci.yml` continues to skip `android-check` (comprising Gradle, SonarCloud, and Snyk) when a PR modifies only `Docs/**`, `wiki/**`, `conductor/**`, `qa-artifacts/**`, or root `*.md` files. The `android` filter in `changes` adds `'.snyk'` and `'sonar-project.properties'` alongside `build.gradle.kts` and `app/build.gradle.kts` (`V8`).
- **FR-12 (Single-Workspace Execution with `--continue` & Transient Retry):** Inside `android-check`, Gradle runs `:app:lintDebug :app:testDebugUnitTest :app:jacocoDebugUnitTestReport :app:assembleDist` (plus `:sonar` when enabled by `G3` and `G7`) using `--continue` in a single warm-cache workspace so Lint errors still reach coverage generation and SonarCloud ingestion before failing the step (`G6`). Remote scanner network calls (`:sonar` and `snyk`) retry `1` time after `15` seconds on transient transport/`429`/`5xx` failures before failing closed (`G9`).
- **FR-13 (Secret Verification & External Fork Isolation):**
  - `SONAR_TOKEN` and `SNYK_TOKEN` are read solely from GitHub Actions repository secrets and passed via step-scoped environment variables; zero secrets are written to tracked files, Gradle properties files, or stdout.
  - Before invoking Gradle/Snyk on `main`, `workflow_dispatch`, or same-repository PRs (`github.event.pull_request.head.repo.full_name == github.repository`), a guard step verifies `SONAR_TOKEN` (when `:sonar` is scheduled) and `SNYK_TOKEN` are non-empty and exits `1` with a clear missing-secret message if either is unset (`G3`).
  - On external fork PRs (`github.event.pull_request.head.repo.full_name != github.repository`), `android-check` executes `:app:lintDebug :app:testDebugUnitTest :app:jacocoDebugUnitTestReport :app:assembleDist` without `:sonar` or `snyk` and emits `::warning::Skipping SonarCloud and Snyk on external fork PR (secrets unavailable)` (`G3`).
- **FR-14 (Failure Diagnostics & Static CI Contract Tests):**
  - On `if: failure()`, `actions/upload-artifact@v4` uploads `test-and-lint-reports` (`retention-days: 3`) comprising the exact 5 paths (`V9`):
    1. `app/build/reports/tests/testDebugUnitTest/`
    2. `app/build/reports/lint-results-debug.html`
    3. `app/build/reports/lint-results-debug.xml`
    4. `app/build/reports/jacoco/jacocoDebugUnitTestReport/`
    5. `app/build/reports/snyk/snyk-dist.json`
  - Passing PR runs continue to upload `0` artifacts.
  - `wiki/test_ci_workflow.py` enforces `fetch-depth: 0` in `android-check`, watched `'.snyk'` and `'sonar-project.properties'` paths in `changes`, secret guard presence, pinned Snyk CLI `sha256` verification, `.snyk` 90-day expiry validation (`G8`), least-privilege permissions, and existing Free-Tier invariants.

## Non-functional requirements

- **Compute & Latency Budget (`V2`):** Warm-cache `android-check` runs (build + lint + unit tests + JaCoCo XML + `:sonar` + `snyk test`) finish in `<= 10` minutes on `ubuntu-latest` with a hard `timeout-minutes: 25` job ceiling, consuming `<= 1,500` Linux minutes/month across `150` monthly runs. Docs-only PR runs finish in `<= 30` seconds.
- **Snyk Free & Artifact Storage Budgets (`G9`, `V2`):** Concurrency cancellation (`cancel-in-progress: true`), docs-only path filtering, and `main`-only `snyk monitor` keep monthly Snyk CLI executions at `<= 180` of the `200` tests/month Snyk Free ceiling (`<= 150` code PR runs + `<= 30` `main` runs). Combined active failure (`3`-day retention) and `main` APK (`5`-day retention) artifacts remain `<= 50 MB` inside a `500 MB` storage cap.
- **Gradle Build-Cache Determinism:** Adding `jacoco` and `org.sonarqube` preserves `UP-TO-DATE` / `FROM-CACHE` hits on `:app:compileDebugKotlin` across consecutive PR commits (`BuildConfig.BUILD_TIMESTAMP` stays `"dev"` on PRs and `cache-read-only` stays active outside `refs/heads/main`).
- **Privacy & Health-Data Isolation:** SonarCloud and Snyk transmit only repository source code, coverage/lint XML metadata, and Maven dependency coordinates; zero personal health entries, user backups, signing keys, or OAuth tokens exist in the workspace or scan payloads.
- **Supply-Chain Pinning:** GitHub Actions remain restricted to the 6 trusted major-version prefixes enforced by `wiki/test_ci_workflow.py`, Gradle plugins (`org.sonarqube` `7.6.0.18749`, `jacoco` `0.8.14`) are version-pinned in Gradle build scripts, and the standalone `snyk-linux` binary is verified via `sha256sum` prior to execution (`G6`).

## Acceptance criteria

- **AC-1 (Local & CI JaCoCo XML Report on JDK 25):** Running `./gradlew :app:testDebugUnitTest :app:jacocoDebugUnitTestReport` on JDK 25 exits `0` in a single test execution and writes `app/build/reports/jacoco/jacocoDebugUnitTestReport/jacocoDebugUnitTestReport.xml` excluding the exact 16 bytecode patterns in `FR-2` (`G2`, `G5`, `V3`, `V4`).
- **AC-2 (Android Lint XML Ingestion):** Running `./gradlew :app:lintDebug` generates both `app/build/reports/lint-results-debug.xml` and `app/build/reports/lint-results-debug.html`; when a Lint error occurs in CI, `--continue` still generates JaCoCo XML and executes `:sonar` before `android-check` exits non-zero (`FR-3`, `G6`).
- **AC-3 (SonarCloud Quality Gate Enforcement):** Opening a same-repo code PR against `main` uploads coverage XML and `lint-results-debug.xml` to SonarCloud (`sai0nara_health-journal`), posts PR decoration and the `SonarCloud Code Analysis` check run, and marks the check run failed whenever `new_coverage < 80.0%` (on `>= 20` new coverable lines), `new_duplicated_lines_density > 3.0%`, any new Security Hotspot is unreviewed, or Reliability/Security/Maintainability on New Code drops below `A` (`G1`, `G4`, `V1`, `V6`).
- **AC-4 (Snyk Blocking `distRuntimeClasspath` Gate):** A dependency in `distRuntimeClasspath` with a **High** or **Critical** CVE unignored by `.snyk` causes `snyk test` (`--severity-threshold=high`) to exit non-zero and fail `android-check`; Low and Medium advisories exit `0` and write findings to `app/build/reports/snyk/snyk-dist.json` (`V7`, `V9`, `V10`).
- **AC-5 (Snyk Monitor & Non-`main` `workflow_dispatch` Scoping):** Pushing to `main` (or running `workflow_dispatch` on `main`) executes `:sonar` baseline analysis and `snyk monitor`; `pull_request` runs never invoke `snyk monitor`; `workflow_dispatch` on a `feat/*` branch runs `snyk test` and skips both `:sonar` and `snyk monitor` (`G7`).
- **AC-6 (Missing-Secret & External Fork Handling):** If `SONAR_TOKEN` or `SNYK_TOKEN` is empty on `main`, `workflow_dispatch`, or a same-repo PR, `android-check` fails with exit code `1`; on an external fork PR without secrets, `android-check` runs Gradle build/lint/test/coverage/dist and skips `:sonar` and `snyk` with a `::warning::` annotation (`G3`).
- **AC-7 (Docs-Only Skip Path & Config Triggers):** A PR modifying only `Docs/` or `wiki/` skips `android-check`; a PR modifying `.snyk` or `sonar-project.properties` triggers `android-check` via `changes` (`FR-11`, `V8`).
- **AC-8 (`.snyk` Expiry Enforcement & CI Contract Suite):** `python3 wiki/test_ci_workflow.py` and `python3 wiki/lint.py` exit `0`, and `wiki/test_ci_workflow.py` fails whenever `.snyk` contains an ignore entry missing a `>= 15`-character `reason` or carrying an expired or `> 90`-day `expires` timestamp (`G8`).

## Out of scope

- Self-hosted SonarQube Server deployment, database maintenance, or custom webhook relays.
- Snyk Code (SAST), container image scanning, or APK binary DAST scanning (MobSF).
- Combining on-device `androidTest` `.ec` execution files with JVM `testDebugUnitTest.exec` in GitHub Actions (requires an Android emulator in CI).
- Automated vulnerability remediation pull requests or auto-merging dependency upgrades.
- Retroactive refactoring of untouched legacy classes to `>= 80.0%` historical overall coverage prior to rollout — enforcement applies to **New Code** (`new_coverage >= 80.0%`) per SonarCloud Clean as You Code.

## Cross-references

- `Docs/psd/sonar-snyk-ci.md` — technical specification (added when the feature is built).
- `Docs/tests/sonar-snyk-ci.md` — verification test cases (added when the feature is built).
- `Docs/prd/github-ci-pipeline.md` — baseline GitHub Actions CI requirements and resource guardrails extended by this feature.
- `Docs/psd/github-ci-pipeline.md` — baseline 3-job CI workflow architecture (`docs-and-wiki`, `changes`, `android-check`).
- [[unit-tests]] — the JVM and MockK unit-test suite whose execution data feeds `:app:jacocoDebugUnitTestReport` and SonarCloud.
- [[overview]] — project module layout distinguishing JVM-tested packages from Compose UI and device framework entrypoints.

## Sources

- `.github/workflows/ci.yml` — baseline 3-job GitHub Actions workflow (`docs-and-wiki`, `changes`, `android-check`) extended by JaCoCo, SonarCloud, and Snyk gates.
- `.github/ci-gradle.properties` — runner-scoped Gradle heap, non-daemon, parallel, and build-cache properties shared by coverage and Sonar tasks.
- `build.gradle.kts` — root Gradle plugin declarations where `org.sonarqube` (`7.6.0.18749`) is registered.
- `app/build.gradle.kts` — module build script owning JDK 25 toolchain, `jacoco` (`0.8.14`), `:app:lintDebug`, `:app:testDebugUnitTest`, `:app:assembleDist`, and dependencies scanned via `distRuntimeClasspath`.
- `gradle/wrapper/gradle-wrapper.properties` — Gradle `9.6.0` wrapper distribution executing build, JaCoCo, and SonarScanner tasks on JDK 25.
- `wiki/test_ci_workflow.py` — automated Python contract suite enforcing CI workflow security, action pinning, `.snyk` expiry policy, and resource invariants.
- `AGENTS.md` — project rules establishing JDK 25 setup, PR workflow, and the `80%` coverage requirement.
- `conductor/workflow.md` — engineering quality gates requiring unit-test coverage verification, zero static-analysis errors, and zero introduced security vulnerabilities.
- `Docs/prd/github-ci-pipeline.md` — parent CI pipeline product requirements.
- `Docs/psd/github-ci-pipeline.md` — parent CI pipeline product specification.
