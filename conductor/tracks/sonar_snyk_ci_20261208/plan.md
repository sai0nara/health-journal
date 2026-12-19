# Plan: Integrate SonarCloud and Snyk into the CI pipeline

Spec: `./spec.md`. TDD per `conductor/workflow.md`: the red tests are Python contract checks in `wiki/test_ci_workflow.py` (stdlib only) plus Gradle build checks. Branch: `feat/sonar-snyk-ci`.

## Phase 1: Coverage and Lint report generation
- [x] Task: Write failing contract tests for JaCoCo and Lint configuration
    - [x] Add checks to `wiki/test_ci_workflow.py`: `jacoco` plugin applied with `toolVersion` `0.8.14`; `:app:jacocoDebugUnitTestReport` registered with xml and html required; all 16 exclusion globs present
    - [x] Add checks: `android.lint` `xmlReport = true`, `htmlReport = true`, `abortOnError = true`
    - [x] Run `python3 wiki/test_ci_workflow.py` and confirm the new checks fail (red)
- [x] Task: Implement JaCoCo and Lint configuration in `app/build.gradle.kts`
    - [x] Apply `jacoco`, register `jacocoDebugUnitTestReport` reading `testDebugUnitTest.exec`, with class dirs filtered by the 16 exclusions
    - [x] Add the `android.lint` block
    - [x] Re-run the contract tests (green)
- [x] Task: Verify locally on JDK 25
    - [x] Run `./gradlew :app:testDebugUnitTest :app:jacocoDebugUnitTestReport` and confirm XML + HTML exist and the excluded packages are absent from the XML (`TC-072`)
    - [x] Run `./gradlew :app:lintDebug` and confirm `lint-results-debug.xml` + `.html` exist
    - [x] Run `:app:compileDebugKotlin` twice and confirm `UP-TO-DATE` (no cache regression)
- [ ] Task: Conductor - User Manual Verification 'Phase 1: Coverage and Lint report generation' (Protocol in workflow.md)

## Phase 2: SonarCloud integration
- [x] Task: Write failing contract tests for Sonar
    - [x] Checks: root `build.gradle.kts` applies `org.sonarqube` `7.6.0.18749` (bumped from `6.0.1.5171` for Gradle `9.6.0` / AGP `9.4.0` compatibility); `sonar.organization`, `projectKey`, `host.url`, sources/tests, JaCoCo and Lint report paths, `qualitygate.wait=false`; `:sonar` `mustRunAfter` lint/test/jacoco
    - [x] Checks: `android-check` checkout uses `fetch-depth: 0` (`TC-066`); the `:sonar` condition excludes non-`main` dispatch and fork PRs (`TC-079`)
    - [x] Confirm red
- [x] Task: Implement the Sonar Gradle plugin configuration and `ci.yml` checkout/conditions
    - [x] Configure the `sonar` block in `build.gradle.kts`
    - [x] Set `fetch-depth: 0` in `android-check`; add ref/fork-scoped enablement of `:sonar` with a log notice when skipped
    - [x] Re-run the contract tests (green)
- [ ] Task: Conductor - User Manual Verification 'Phase 2: SonarCloud integration' (Protocol in workflow.md)

## Phase 3: Snyk SCA and .snyk policy
- [x] Task: Write failing contract tests for Snyk
    - [x] Checks: pinned `snyk-linux` URL + `sha256` verified before execution (`TC-080`); `snyk test` uses `--sub-project=app`, `^distRuntimeClasspath$`, `--severity-threshold=high`, `--json-file-output` path
    - [x] Checks: `snyk monitor` gated on `refs/heads/main` and success, never `always()` (`TC-076`, `TC-077`); `--ignore-policy`/`--trust-policies` forbidden (`TC-081`)
    - [x] Add a `.snyk` validator with unit-style self-tests for `reason` length 14/15/16 and empty, `expires` +0/+1/+2/+89/+90/+91 days, non-UTC dates, UTC midnight boundary, Unicode and injection strings (`TC-043`..`TC-050`, `TC-083`..`TC-085`)
    - [x] Confirm red
- [x] Task: Implement Snyk steps and `.snyk` validation
    - [x] Look up the latest stable `snyk-linux` release and its published `sha256`; add download + verify + `snyk test` + `main`-only `snyk monitor` steps
    - [x] Implement `.snyk` parsing/validation in `wiki/test_ci_workflow.py` (stdlib only; passes when `.snyk` is absent)
    - [x] Re-run the contract tests (green)
- [ ] Task: Conductor - User Manual Verification 'Phase 3: Snyk SCA and .snyk policy' (Protocol in workflow.md)

## Phase 4: CI orchestration, secrets and artifacts
- [x] Task: Write failing contract tests for orchestration
    - [x] Checks: `changes` filter watches `'.snyk'` and `'sonar-project.properties'` (`TC-010`, `TC-078`); single `./gradlew --continue` invocation including `jacocoDebugUnitTestReport`
    - [x] Checks: secret guard step with `exit 1` for `main`/dispatch/same-repo PR (`TC-074`); fork detection via `head.repo.full_name` and the exact `::warning::` text (`TC-070`); no `pull_request_target`
    - [x] Checks: 1 retry with a `15s` backoff for `:sonar` and `snyk` (`TC-058`); failure artifact has exactly the 5 paths and `retention-days: 3` (`TC-061`..`TC-063`); `timeout-minutes <= 25`
    - [x] Update the trusted-actions allow-list only if a new action is introduced (expected: none)
    - [x] Confirm red
- [x] Task: Implement `ci.yml` orchestration
    - [x] Restructure `android-check` steps: guard, Gradle `--continue`, retry wrapper, Snyk, artifacts; keep existing `INCLUDE_TIMESTAMP` and `cache-read-only` behaviour
    - [x] Re-run all four wiki checks (green)
- [ ] Task: Conductor - User Manual Verification 'Phase 4: CI orchestration, secrets and artifacts' (Protocol in workflow.md)

## Phase 5: Runbook, documentation and rollout verification
- [x] Task: Write the maintainer runbook (`conductor/tracks/sonar_snyk_ci_20261208/runbook.md`)
    - [x] SonarCloud org/project import, Quality Gate with the 6 New Code conditions, automatic analysis disabled
    - [x] SonarCloud GitHub App install; `SONAR_TOKEN` and `SNYK_TOKEN` repository secrets
    - [x] Branch protection: require `SonarCloud Code Analysis` and `android-check` on `main`
- [x] Task: Product docs
    - [x] Write `Docs/psd/sonar-snyk-ci.md` and `Docs/tests/sonar-snyk-ci.md` (from the QA suite) with valid `Sources` citations
    - [x] Change the `Docs/index.md` entry from `planned` to PRD/PSD/tests; bump the PRD status and `Last updated`
- [x] Task: Project docs and wiki
    - [x] Update `conductor/tech-stack.md` (Build & CI) and `AGENTS.md` (local coverage command)
    - [x] Update the affected wiki pages (`unit-tests`, `overview` if needed); run `python3 wiki/lint.py`, `wiki/test_lint.py` and `wiki/hooks/test_hooks.py` (exit `0`)
- [ ] Task: Rollout verification
    - [ ] Open a PR via `gh`; confirm `android-check` is green, the `SonarCloud Code Analysis` check is posted, `snyk monitor` is not run on the PR, and `0` artifacts are uploaded
    - [ ] Confirm a docs-only PR skips `android-check` (`TC-051`)
- [ ] Task: Conductor - User Manual Verification 'Phase 5: Runbook, documentation and rollout verification' (Protocol in workflow.md)
