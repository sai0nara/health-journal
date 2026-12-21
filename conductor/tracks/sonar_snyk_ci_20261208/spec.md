# Spec: Integrate SonarCloud and Snyk into the CI pipeline

Track type: Feature. Source of truth: `Docs/prd/sonar-snyk-ci.md` (`G1`–`G9`, `V1`–`V10` resolved). QA artifacts: `qa-artifacts/2026-12-08-sonar-snyk-ci/` (85 cases, 50 P0).

## Overview
Add blocking quality and security gates to `.github/workflows/ci.yml`: JaCoCo coverage + Android Lint XML fed into SonarCloud (Quality Gate enforced by the `SonarCloud Code Analysis` GitHub App check), and Snyk Open Source SCA on `distRuntimeClasspath` with `main`-only monitoring. Stay inside GitHub Free Tier and Snyk Free (`<= 180` of `200` tests/month).

## Functional Requirements
1. **Coverage and Lint (`FR-1`..`FR-3`):** core Gradle `jacoco` `0.8.14`; `:app:jacocoDebugUnitTestReport` writes XML + HTML under `app/build/reports/jacoco/jacocoDebugUnitTestReport/` in a single test pass on JDK 25; apply the closed 16-pattern exclusion list; `android.lint { xmlReport = true; htmlReport = true; abortOnError = true }`.
2. **SonarCloud (`FR-4`..`FR-7`):** root `build.gradle.kts` applies `org.sonarqube` `7.6.0.18749` (bumped from `6.0.1.5171` for Gradle `9.6.0` / AGP `9.4.0` compatibility; organization `sai0nara`, projectKey `sai0nara_health-journal`, JaCoCo + Lint report paths, `sonar.qualitygate.wait=false`, `:sonar` `mustRunAfter` lint/test/jacoco); `android-check` checkout uses `fetch-depth: 0`; `:sonar` runs on same-repo PRs, `push` to `main` and `workflow_dispatch` on `main`, and is skipped with a notice on non-`main` dispatch.
3. **Snyk (`FR-8`..`FR-10`):** download a pinned latest-stable `snyk-linux`, verify its published `sha256` before running it; `snyk test --sub-project=app --configuration-matching='^distRuntimeClasspath$' --severity-threshold=high --json-file-output=app/build/reports/snyk/snyk-dist.json`; `snyk monitor` only on `refs/heads/main` after a passing test; a root `.snyk` is validated by `wiki/test_ci_workflow.py` (`reason >= 15` chars, ISO-8601 UTC `expires` strictly future and `<= 90` days; `--ignore-policy` and `--trust-policies` forbidden).
4. **Orchestration and contracts (`FR-11`..`FR-14`):** add `'.snyk'` and `'sonar-project.properties'` to the `changes` `android` filter; one `./gradlew --continue` invocation (`lintDebug`, `testDebugUnitTest`, `jacocoDebugUnitTestReport`, `assembleDist`, plus `:sonar` when enabled); retry remote scanner calls once after `15s` on transport/`429`/`5xx` failures, then fail closed; secret guard exits `1` on empty `SONAR_TOKEN`/`SNYK_TOKEN` for `main`, dispatch and same-repo PRs; external fork PRs skip `:sonar`/`snyk` with the specified `::warning::`; the failure artifact keeps `retention-days: 3` with the exact 5 paths; passing PRs upload `0` artifacts; `wiki/test_ci_workflow.py` enforces all of the above.
5. **Maintainer runbook:** a step-by-step guide in the track (`runbook.md`) for creating the SonarCloud project and Quality Gate (6 New Code conditions), installing the SonarCloud GitHub App, adding `SONAR_TOKEN`/`SNYK_TOKEN` secrets, and making `SonarCloud Code Analysis` a required branch-protection check on `main`.
6. **Documentation:** `Docs/psd/sonar-snyk-ci.md` and `Docs/tests/sonar-snyk-ci.md` (derived from the QA suite); `Docs/index.md` entry changed from `planned` to PRD/PSD/tests; `conductor/tech-stack.md` Build & CI updated; affected wiki pages (e.g. `unit-tests`) updated; `AGENTS.md` documents the local coverage command.

## Non-Functional Requirements
- Warm-cache `android-check` `<= 10` min; `timeout-minutes: 25`; docs-only PRs `<= 30s`.
- No Gradle cache regression (`BUILD_TIMESTAMP` stays `"dev"` on PRs, `cache-read-only` outside `main`).
- Zero secrets in tracked files or logs; never `pull_request_target`; actions remain limited to the trusted allow-list.
- Only source, coverage/lint metadata and Maven coordinates leave the runner.

## Acceptance Criteria
- `AC-1`..`AC-8` from `Docs/prd/sonar-snyk-ci.md` pass.
- Every P0 case in `qa-artifacts/2026-12-08-sonar-snyk-ci/test-suite.md` that can be checked statically is enforced by `wiki/test_ci_workflow.py`.
- `./gradlew :app:testDebugUnitTest :app:jacocoDebugUnitTestReport` passes locally on JDK 25.
- `python3 wiki/test_lint.py`, `wiki/hooks/test_hooks.py`, `wiki/test_ci_workflow.py` and `wiki/lint.py` all exit `0`.
- One same-repo PR shows a green `android-check` and a `SonarCloud Code Analysis` check after the runbook is completed.

## Out of Scope
Self-hosted SonarQube; Snyk Code/Container/IaC; emulator/instrumented tests in CI; Dependabot/Renovate or auto-fix PRs; retrofitting legacy code to 80% overall coverage.
