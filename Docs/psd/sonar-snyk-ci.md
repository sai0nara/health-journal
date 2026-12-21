# SonarCloud & Snyk CI Integration — Product Specification

> Technical design of JDK 25 JaCoCo coverage reporting, Android Lint XML ingestion, SonarScanner for Gradle (`org.sonarqube`), checksum-verified Snyk Open Source SCA scanning, and `.snyk` expiry contract enforcement inside `.github/workflows/ci.yml`.

Last updated: 2026-12-21

## Overview

This specification implements `Docs/prd/sonar-snyk-ci.md` on top of the baseline 3-job GitHub Actions workflow (`docs-and-wiki`, `changes`, `android-check`) defined in `Docs/psd/github-ci-pipeline.md`. Rather than splitting static analysis and SCA into extra cold-build jobs, `android-check` executes Gradle (`:app:lintDebug`, `:app:testDebugUnitTest`, `:app:jacocoDebugUnitTestReport`, `:app:assembleDist`, and conditional `:sonar`) in one warm-cache JDK 25 workspace with `--continue`, followed by a `sha256sum`-verified standalone `snyk-linux` CLI scan on `distRuntimeClasspath`.

**Build-toolchain compatibility note:** Root `build.gradle.kts` uses `org.sonarqube` version `7.6.0.18749` (updated from `6.0.1.5171` in the initial PRD draft) because Gradle `9.6.0` and AGP `9.4.0` removed legacy `AppExtension` and `SourceProvider.getCDirectories()` APIs relied upon by `6.x` scanners.

## Architecture

The pipeline spans four coordinated enforcement layers:

1. **Module Coverage & Lint Producers (`app/build.gradle.kts`):**
   - Applies core Gradle `jacoco` (`toolVersion = "0.8.14"`), configures `JacocoTaskExtension` (`isIncludeNoLocationClasses = true`, `excludes = listOf("jdk.internal.*")`) for JDK 25 + MockK runtime compatibility, and registers `:app:jacocoDebugUnitTestReport` (`JacocoReport`).
   - Targets AGP `9.4.0` built-in Kotlin and Java class directories (`intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes` and `intermediates/javac/debug/compileDebugJavaWithJavac/classes`) filtered by the closed 16-pattern exclusion list (`FR-2`), while setting `android.lint { xmlReport = true; htmlReport = true; abortOnError = true }`.
2. **SonarScanner for Gradle (`build.gradle.kts`):**
   - Applies `org.sonarqube` `7.6.0.18749` configured with `sonar.host.url = "https://sonarcloud.io"`, `sonar.organization = "sai0nara"`, `sonar.projectKey = "sai0nara_health-journal"`, `${projectDir}/app/build/reports/...` JaCoCo XML and Android Lint XML report paths, all 16 `sonar.coverage.exclusions` globs (`**/`-prefixed for `com/example/healthjournal/...`), and `sonar.qualitygate.wait = "false"`. Root `sonar.sources`/`sonar.tests` are intentionally omitted so `:app:sonarResolver` auto-discovers `:app`'s Android source and test sets without double-indexing.
   - Orders `:sonar` via `mustRunAfter(":app:lintDebug", ":app:testDebugUnitTest", ":app:jacocoDebugUnitTestReport")`. Blocking merge enforcement is handled externally by the `SonarCloud Code Analysis` GitHub App Check Run (`< 5s` webhook update on Security Hotspot review).
3. **Snyk Open Source & `.snyk` Policy Contract (`.github/workflows/ci.yml` + `wiki/test_ci_workflow.py`):**
   - Downloads pinned `snyk-linux` (`v1.1309.1`), verifies its `sha256sum` before `chmod +x` or execution, runs `snyk test --sub-project=app --configuration-matching='^distRuntimeClasspath$' --severity-threshold=high --json-file-output=app/build/reports/snyk/snyk-dist.json`, and runs `snyk monitor` strictly when `success() && github.ref == 'refs/heads/main'`.
   - `wiki/test_ci_workflow.py` enforces `.snyk` ignore rules (validates `reason >= 15` chars and ISO-8601 UTC `expires` strictly future `+1..+90` days) and forbids `--ignore-policy`, `--trust-policies`, and `pull_request_target`.
4. **Orchestration, Secret Guard & Fault Handling (`.github/workflows/ci.yml`):**
   - `changes` (`dorny/paths-filter@v3`) adds `'.snyk'` and `'sonar-project.properties'` to the `android` filter while keeping docs-only PRs fast (`<= 30s`).
   - `android-check` checks out with `fetch-depth: 0`, guards secrets/forks in `Verify Secrets and Fork Context` (`gate_ctx`), runs the single `./gradlew --continue` invocation, verifies non-empty XML reports, applies a single `15`-second backoff retry on transient `:sonar` / Snyk `429`/`5xx` failures, and uploads the exact 5-path `test-and-lint-reports` artifact only `if: failure()` (`retention-days: 3`).

## Data flow

1. A `push` to `main`, `pull_request` to `main`, or `workflow_dispatch` triggers `.github/workflows/ci.yml`; `concurrency` cancels superseded runs on the same ref.
2. `docs-and-wiki` runs `wiki/test_lint.py`, `wiki/hooks/test_hooks.py`, `wiki/test_ci_workflow.py` (including `.snyk` policy validation), and `wiki/lint.py`.
3. On PRs, `changes` evaluates modified files; docs-only PRs skip `android-check` (`0` Snyk scans, `0` artifacts), while code, Gradle, CI, `.snyk`, or `sonar-project.properties` changes set `android == 'true'`.
4. `android-check` checks out full history (`fetch-depth: 0`), validates the Gradle wrapper, sets up Temurin JDK 25, copies `.github/ci-gradle.properties`, and configures `setup-gradle@v4` (`cache-read-only: true` outside `main`).
5. `Verify Secrets and Fork Context` (`gate_ctx`) determines `run_sonar` and `run_snyk`: external fork PRs skip both with `::warning::Skipping SonarCloud and Snyk on external fork PR (secrets unavailable)`; non-`main` `workflow_dispatch` skips `:sonar`; trusted runs with missing `SONAR_TOKEN` or `SNYK_TOKEN` exit `1`.
6. `./gradlew :app:lintDebug :app:testDebugUnitTest :app:jacocoDebugUnitTestReport :app:assembleDist ${SONAR_TASK} -PincludeTimestamp=${INCLUDE_TIMESTAMP} --continue --stacktrace` runs once; transient `:sonar` failures retry once after `15s` via `${GITHUB_WORKSPACE:-$PWD}/gradlew :sonar --stacktrace`.
7. If `run_snyk == 'true'`, CI downloads and `sha256sum`-verifies `snyk-linux`, executes `snyk test` on `distRuntimeClasspath` (retrying `1` time on exit `>= 2` after `15s`, failing immediately on exit `1` High/Critical CVEs), and executes `snyk monitor` only on `refs/heads/main`.
8. On failure, `Upload Reports on Failure` uploads the 5-path diagnostic bundle (`retention-days: 3`); passing PRs upload `0` artifacts.

## Components

| Component | File | Responsibility |
|---|---|---|
| CI Workflow | `.github/workflows/ci.yml` | Orchestrates path filtering (incl. `.snyk`, `sonar-project.properties`), `fetch-depth: 0`, secret/fork guard, `--continue` Gradle run, transient `15s` retries, pinned Snyk CLI, `main`-only `snyk monitor`, and 5-path failure artifacts. |
| Root Build Config | `build.gradle.kts` | Registers `org.sonarqube` `7.6.0.18749`, SonarCloud properties, 16 coverage exclusions, `sonar.qualitygate.wait=false`, and `:sonar` `mustRunAfter` task ordering. |
| Module Build Config | `app/build.gradle.kts` | Configures `jacoco` `0.8.14`, JDK 25 `JacocoTaskExtension`, `:app:jacocoDebugUnitTestReport` XML/HTML output + 16 exclusions, and `android.lint` XML/HTML/`abortOnError`. |
| CI & `.snyk` Contract Suite | `wiki/test_ci_workflow.py` | Verifies JaCoCo, Lint, Sonar, Snyk SHA-256, `snyk monitor` branch gating, secret/fork guards, 5-path failure artifacts, and root `.snyk` `reason >= 15` / `+1..+90d` UTC `expires` policy rules. |

## Edge cases & failure handling

| Scenario | Handling | Outcome |
|---|---|---|
| `:app:lintDebug` finds a Lint error on a trusted PR | `./gradlew --continue` continues to `testDebugUnitTest`, `jacocoDebugUnitTestReport`, and `:sonar`, then exits non-zero | SonarCloud receives Lint + JaCoCo XML; job fails and uploads 5-path `3d` diagnostics; `snyk monitor` does not run. |
| External fork PR lacks repository secrets | `gate_ctx` detects `head.repo.full_name != github.repository` | Runs local Gradle build/lint/tests/coverage/dist with `cache-read-only`; skips `:sonar` & Snyk with `::warning::`. |
| Missing `SONAR_TOKEN` or `SNYK_TOKEN` on `main`, dispatch, or same-repo PR | `gate_ctx` checks token presence before Gradle/Snyk | Fails immediately with `exit 1` and diagnostic error; zero secrets logged. |
| Transient `429` or `5xx` from SonarCloud or Snyk | Wrapper detects `:sonar`-only failure or Snyk exit `>= 2` and sleeps `15s` for 1 retry | Recovers transparently on transient glitches; fails closed on 2nd consecutive error. |
| Tampered `snyk-linux` download | `sha256sum -c -` runs before `chmod +x` and execution | Aborts immediately with non-zero exit before running untrusted binary. |
| `.snyk` ignore lacks `>= 15`-char rationale or has expired / `> 90`-day date | `validate_snyk_policy` runs inside `docs-and-wiki` (`wiki/test_ci_workflow.py`) | Blocks merge in seconds before `android-check` even runs. |

## Dependencies

- Core Gradle `jacoco` plugin (`0.8.14`) and `org.sonarqube` Gradle plugin (`7.6.0.18749`) running on Gradle `9.6.0` + Temurin JDK `25`.
- SonarCloud SaaS (`https://sonarcloud.io`) + SonarCloud GitHub App (`SonarCloud Code Analysis` check run).
- Checksum-pinned standalone `snyk-linux` CLI (`v1.1309.1`) and Snyk Open Source Free plan (`<= 180` of `200` tests/month).

## Cross-references

- `Docs/prd/sonar-snyk-ci.md` — product requirements and `G1`–`G9` / `V1`–`V10` grooming decisions implemented by this design.
- `Docs/tests/sonar-snyk-ci.md` — automated contract checks, Gradle checks, and manual rollout verification cases.
- `Docs/prd/github-ci-pipeline.md` — parent CI pipeline requirements.
- `Docs/psd/github-ci-pipeline.md` — parent 3-job CI workflow specification.
- [[unit-tests]] — JVM unit test stack producing `testDebugUnitTest.exec` for JaCoCo and SonarCloud.
- [[overview]] — single-module architecture and CI quality/security gate overview.

## Sources

- `.github/workflows/ci.yml` — workflow jobs, path filters, secret/fork guards, `--continue` Gradle + `:sonar` execution, Snyk CLI download/verification/scan/monitor, and 5-path failure artifacts.
- `.github/ci-gradle.properties` — runner-scoped Gradle heap, daemon, parallel, and build-cache settings.
- `build.gradle.kts` — `org.sonarqube` `7.6.0.18749` plugin configuration, SonarCloud properties, exclusions, and `:sonar` ordering.
- `app/build.gradle.kts` — `jacoco` `0.8.14`, `:app:jacocoDebugUnitTestReport` task, 16 bytecode exclusions, and `android.lint` report configuration.
- `gradle/wrapper/gradle-wrapper.properties` — Gradle `9.6.0` distribution supporting JDK 25 execution.
- `wiki/test_ci_workflow.py` — automated Python contract suite and `.snyk` policy validator.
- `Docs/prd/github-ci-pipeline.md` — baseline CI requirements extended by this design.
- `Docs/psd/github-ci-pipeline.md` — baseline 3-job CI workflow specification.
