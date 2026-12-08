# GitHub Actions CI Pipeline — Test Cases

> Maps the PRD acceptance criteria (`AC-1`–`AC-8`) and PSD edge cases to automated JVM/Python contract checks and manual GitHub verification steps.

Last updated: 2026-12-07

## Automated coverage

| Stack | Test file | Scope |
|---|---|---|
| Python stdlib | `wiki/test_ci_workflow.py` | Verifies `.github/ci-gradle.properties` settings and `.github/workflows/ci.yml` triggers, concurrency, permissions, `ubuntu-latest`-only runners, timeouts, action pinning, `docs-and-wiki` lint commands, `dorny/paths-filter@v3` globs, Temurin JDK 25, read-only PR cache flag, single `./gradlew` invocation, and quota-safe artifact retention (`AC-1`–`AC-4`, `AC-6`–`AC-8`). |
| Python stdlib | `wiki/test_lint.py` | Self-tests for `wiki/lint.py` rules executed in `docs-and-wiki` (`AC-1`). |
| Python stdlib | `wiki/hooks/test_hooks.py` | Self-tests for wiki hooks executed in `docs-and-wiki` (`AC-1`). |
| JVM unit | `app/src/test/java/com/example/healthjournal/BuildConfigContractTest.kt` | Verifies `BuildConfig.BUILD_TIMESTAMP` defaults to `"dev"` when `-PincludeTimestamp` is omitted/false and matches `yyyyMMdd-HHmm` when `-PincludeTimestamp=true` (`AC-5`). |
| JVM unit | `app/src/test/java/com/example/healthjournal/export/RestoreViewModelTest.kt` | Verifies `RestoreViewModel.resolveCacheDir` and full restore state transitions pass under JDK 25 (`AC-4`). |

## Test cases

| ID | Scenario | Preconditions | Steps | Expected |
|---|---|---|---|---|
| T-1 | Fast docs & wiki CI gate (`AC-1`) | Valid repo checkout | Run `python3 wiki/test_lint.py`, `python3 wiki/hooks/test_hooks.py`, `python3 wiki/test_ci_workflow.py`, and `python3 wiki/lint.py`. | All scripts exit `0`; `docs-and-wiki` job invokes all four on `ubuntu-latest` with `fetch-depth: 0` and `timeout-minutes <= 5`. |
| T-2 | Concurrency & least-privilege guardrails (`AC-2`, `AC-8`) | `.github/workflows/ci.yml` present | Inspect workflow contract via `wiki/test_ci_workflow.py`. | Top-level `concurrency` cancels in-progress runs per `${{ github.workflow }}-${{ github.head_ref \|\| github.ref }}`; `permissions` is `contents: read` (`changes` adds `pull-requests: read`); zero `macos-*`/`windows-*`/emulator jobs; every job has `timeout-minutes`. |
| T-3 | Docs-only PR skips Gradle (`AC-3`) | `.github/workflows/ci.yml` present | Evaluate `changes` filters and `android-check` `if:` expression via `wiki/test_ci_workflow.py`. | `dorny/paths-filter@v3` watches Android/Gradle/version/CI paths (`app/**`, `gradle/**`, `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`, `version.properties`, `gradlew`, `.github/**`) and skips `android-check` on PRs touching only `Docs/` or `wiki/`. |
| T-4 | Single-invocation JDK 25 Gradle check (`AC-4`) | `JAVA_HOME` points to JDK 25 | Run `./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDist -PincludeTimestamp=false --stacktrace`. | Build, Android Lint, all JVM unit tests (incl. `RestoreViewModelTest`), and R8-minified `dist` packaging pass on JDK 25 without downloading a secondary JDK. |
| T-5 | Cache-safe `BUILD_TIMESTAMP` (`AC-5`) | `app/build.gradle.kts` gated on `-PincludeTimestamp` | Run `./gradlew :app:testDebugUnitTest` twice back-to-back without `-PincludeTimestamp=true`, then run `:app:testDebugUnitTest --tests com.example.healthjournal.BuildConfigContractTest :app:assembleDist -PincludeTimestamp=true`. | Repeat default run completes `:app:compileDebugKotlin` as `UP-TO-DATE` with `BuildConfig.BUILD_TIMESTAMP == "dev"`; `-PincludeTimestamp=true` passes `BuildConfigContractTest` and writes `app-dist-v*-YYYYMMDD-HHMM.apk`. |
| T-6 | Protected cache & bounded artifacts (`AC-6`, `AC-7`) | `.github/workflows/ci.yml` present | Verify `setup-gradle@v4` and `upload-artifact@v4` rules in `wiki/test_ci_workflow.py`. | `cache-read-only: ${{ github.ref != 'refs/heads/main' }}`; reports upload only `if: failure()` with `retention-days: 3`; `dist` APK uploads only on `main` or `workflow_dispatch` success with `retention-days: 5`. |

## Manual checks

1. Push `feat/github-ci-pipeline` and open a pull request to `main` on GitHub; verify `Wiki & Docs Lint`, `Detect Code Changes`, and `Build, Lint & Unit Tests` run and pass under the **Actions** tab with zero artifacts uploaded on a green PR.
2. Push two commits in quick succession on the PR and confirm GitHub automatically cancels the first in-progress run.
3. Confirm a docs-only PR runs `Wiki & Docs Lint` and skips `Build, Lint & Unit Tests`.
4. After merging to `main` (or triggering `workflow_dispatch`), verify the `health-journal-dist-apk` artifact is downloadable with a timestamped `dist` APK filename and 5-day retention.

## Cross-references

- `Docs/prd/github-ci-pipeline.md` — the requirements under test.
- `Docs/psd/github-ci-pipeline.md` — the technical design these cases verify.
- [[unit-tests]] — JVM unit test stack run by CI.

## Sources

- `wiki/test_ci_workflow.py` — automated contract tests for `.github/workflows/ci.yml` and `.github/ci-gradle.properties`.
- `wiki/test_lint.py` — self-tests for `wiki/lint.py`.
- `wiki/hooks/test_hooks.py` — self-tests for wiki hooks.
- `app/src/test/java/com/example/healthjournal/BuildConfigContractTest.kt` — unit test for `BuildConfig.BUILD_TIMESTAMP` caching contract.
- `app/src/test/java/com/example/healthjournal/export/RestoreViewModelTest.kt` — unit tests exercising `RestoreViewModel.resolveCacheDir` on JDK 25.
- `Docs/prd/github-ci-pipeline.md` — requirements under test.
- `Docs/psd/github-ci-pipeline.md` — design under test.
