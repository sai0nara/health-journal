# SonarCloud & Snyk CI Integration — Test Cases

> Maps `Docs/prd/sonar-snyk-ci.md` acceptance criteria (`AC-1`–`AC-8`), `Docs/psd/sonar-snyk-ci.md` failure modes, and `qa-artifacts/2026-12-08-sonar-snyk-ci/test-suite.md` (`85` cases, `50` `P0`) to automated Python/Gradle checks and GitHub rollout verification.

Last updated: 2026-12-19

## Automated coverage

| Stack | Test file | Scope |
|---|---|---|
| Python stdlib | `wiki/test_ci_workflow.py` | Verifies `app/build.gradle.kts` JaCoCo `0.8.14` + 16 exclusions + `android.lint` config, `build.gradle.kts` `org.sonarqube` `7.6.0.18749` properties & ordering, `.github/workflows/ci.yml` `changes` filters (`'.snyk'`, `'sonar-project.properties'`), `fetch-depth: 0`, `--continue` Gradle invocation, secret/fork guards, `15s` transient retry, `snyk-linux` `sha256` verification, `refs/heads/main`-only `snyk monitor`, 5-path `retention-days: 3` failure artifacts, and `.snyk` `reason >= 15` / `+1..+90d` UTC `expires` self-tests (`AC-1`–`AC-8`). |
| Python stdlib | `wiki/test_lint.py` | Self-tests for `wiki/lint.py` enforced by `docs-and-wiki`. |
| Python stdlib | `wiki/hooks/test_hooks.py` | Self-tests for wiki hooks enforced by `docs-and-wiki`. |
| Gradle + JDK 25 | `app/build.gradle.kts` | `:app:testDebugUnitTest :app:jacocoDebugUnitTestReport` and `:app:lintDebug` verify JDK 25 MockK/JaCoCo execution, single-pass XML/HTML generation, 16-pattern exclusion filtering, and `:app:compileDebugKotlin` `UP-TO-DATE` cache preservation (`AC-1`, `AC-2`). |

## Test cases

| ID | Scenario | Preconditions | Steps | Expected |
|---|---|---|---|---|
| T-1 | JDK 25 JaCoCo XML & 16 exclusions (`AC-1`) | `JAVA_HOME` points to JDK 25 | Run `./gradlew :app:testDebugUnitTest :app:jacocoDebugUnitTestReport`, inspect `jacocoDebugUnitTestReport.xml` and `html/index.html`, and run `:app:compileDebugKotlin` twice. | Single test pass exits `0`; XML & HTML are non-empty; `domain`, `viewmodel`, `sync`, `export`, `data`, `auth`, `util` appear while none of the 16 excluded UI/generated/device classes appear; `:app:compileDebugKotlin` stays `UP-TO-DATE`. |
| T-2 | Android Lint XML + `--continue` (`AC-2`) | `JAVA_HOME` points to JDK 25 | Run `./gradlew :app:lintDebug` and verify `wiki/test_ci_workflow.py` checks on `--continue` and `:sonar` ordering. | `lint-results-debug.xml` and `.html` are generated; `--continue` ensures JaCoCo XML and `:sonar` still run on Lint failure before `android-check` exits non-zero. |
| T-3 | SonarCloud config & branch/fork scoping (`AC-3`, `AC-5`, `AC-6`) | `build.gradle.kts` and `.github/workflows/ci.yml` present | Run `python3 wiki/test_ci_workflow.py` and `./gradlew tasks --group=verification`. | `org.sonarqube` `7.6.0.18749` configures `sai0nara_health-journal`, `sonar.qualitygate.wait=false`, and `mustRunAfter`; `ci.yml` uses `fetch-depth: 0`, skips `:sonar` on external forks (`::warning::`) and non-`main` `workflow_dispatch`, and fails `exit 1` on empty tokens for trusted runs. |
| T-4 | Checksum-verified Snyk CLI & `main`-only monitor (`AC-4`, `AC-5`) | `.github/workflows/ci.yml` present | Inspect `Snyk Open Source Scan` and `Snyk Monitor (main only)` via `wiki/test_ci_workflow.py`. | Pinned `snyk-linux` URL verifies `sha256sum` prior to execution; `snyk test` scans `^distRuntimeClasspath$` at `--severity-threshold=high`; `snyk monitor` runs strictly on `success() && github.ref == 'refs/heads/main'`; `--ignore-policy`/`--trust-policies` and `pull_request_target` are absent. |
| T-5 | `.snyk` policy validation & clock/Unicode/injection edges (`AC-8`) | `wiki/test_ci_workflow.py` validator suite | Run `python3 wiki/test_ci_workflow.py` exercising `validate_snyk_policy`. | Rejects `reason` `< 15` chars (`0`, `1`, `14`), `+0d`/`-1d`/`+91d` UTC `expires`, non-UTC offsets, and non-ISO dates; passes `15`/`16`-char `reason`, `+1d`..`+90d` UTC `expires`, UTC midnight rollover boundaries, multi-byte Unicode, and injection strings as inert data. |
| T-6 | Path filters, `15s` retry & 5-path failure artifacts (`AC-7`) | `.github/workflows/ci.yml` present | Run `python3 wiki/test_ci_workflow.py`. | `changes` watches `'.snyk'` and `'sonar-project.properties'`; transient scanner retry uses `sleep 15`; `Upload Reports on Failure` uploads the exact 5 paths (`retention-days: 3`) only `if: failure()`; passing PRs upload `0` artifacts. |

## Manual checks

1. Complete the maintainer setup in `conductor/tracks/sonar_snyk_ci_20261208/runbook.md` (SonarCloud project import, Quality Gate with 6 New Code conditions, GitHub App install, `SONAR_TOKEN`/`SNYK_TOKEN` secrets, and `main` branch protection).
2. Open a same-repo PR on GitHub (`feat/sonar-snyk-ci` → `main`) and verify `Wiki & Docs Lint`, `Build, Lint & Unit Tests`, and `SonarCloud Code Analysis` all pass with `0` artifacts uploaded and `snyk monitor` skipped.
3. Introduce (in a temporary test PR) `< 80.0%` coverage on `>= 20` coverable new lines, an unreviewed Security Hotspot (then mark Safe in SonarCloud UI to confirm `< 5s` webhook update), or a High CVE dependency to verify live merge blocking.
4. Confirm a docs-only PR touching only `Docs/` or `wiki/` skips `android-check`, and confirm merging to `main` executes `snyk monitor` and updates SonarCloud's `main` baseline.

## Cross-references

- `Docs/prd/sonar-snyk-ci.md` — requirements under test (`AC-1`–`AC-8`).
- `Docs/psd/sonar-snyk-ci.md` — technical design verified by these cases.
- `Docs/tests/github-ci-pipeline.md` — baseline CI pipeline test cases.
- [[unit-tests]] — JVM unit-test stack generating JaCoCo execution data.

## Sources

- `wiki/test_ci_workflow.py` — automated Python contract tests and `.snyk` policy validator.
- `wiki/test_lint.py` — self-tests for `wiki/lint.py`.
- `wiki/hooks/test_hooks.py` — self-tests for wiki hooks.
- `app/build.gradle.kts` — JaCoCo `0.8.14`, `:app:jacocoDebugUnitTestReport`, 16 exclusions, and `android.lint` configuration.
- `build.gradle.kts` — `org.sonarqube` `7.6.0.18749` properties and `:sonar` ordering.
- `.github/workflows/ci.yml` — CI orchestration, fork/secret guards, retry logic, Snyk CLI verification, and failure-only artifact uploads.
- `Docs/prd/github-ci-pipeline.md` — baseline CI requirements extended by this feature.
- `Docs/psd/github-ci-pipeline.md` — baseline CI workflow design.
