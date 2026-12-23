# App Versioning — Test Cases

> Maps the PRD acceptance criteria (`AC-1`–`AC-6`) and PSD edge cases to automated JVM contract checks, Compose UI tests, and CI workflow policy assertions.

Last updated: 2026-12-23

## Automated coverage

| Stack | Test file | Scope |
|---|---|---|
| JVM unit | `app/src/test/java/com/example/healthjournal/AppVersioningContractTest.kt` | Verifies `AppVersion` arithmetic/bounds/monotonicity, parity between `version.properties` and `BuildConfig.VERSION_NAME`/`VERSION_CODE`, and clean `app_name` in EN/RU `strings.xml` (`AC-1`–`AC-3`). |
| JVM unit | `app/src/test/java/com/example/healthjournal/BuildConfigContractTest.kt` | Verifies `BuildConfig.BUILD_TIMESTAMP` defaults to `"dev"` and emits `yyyyMMdd-HHmm` when `-PincludeTimestamp=true` (`AC-5`). |
| Instrumented UI | `app/src/androidTest/java/com/example/healthjournal/ui/components/AboutAppDialogTest.kt` | Renders `AboutAppDialog` and asserts `VERSION_NAME`, `VERSION_CODE`, `BUILD_TIMESTAMP`, and `BUILD_TYPE` are displayed (`AC-4`). |
| Python stdlib | `wiki/test_ci_workflow.py` | Verifies `.github/workflows/ci.yml` includes `version.properties` in the `changes` job path filter (`AC-6`). |

## Test cases

| ID | Scenario | Preconditions | Steps | Expected |
|---|---|---|---|---|
| T-1 | SemVer arithmetic & monotonicity (`AC-1`) | None | Invoke `AppVersion.computeVersionCode` and `AppVersion.formatVersionName` in `AppVersioningContractTest`. | Computes `MAJOR * 10000 + MINOR * 100 + PATCH`, formats `MAJOR.MINOR.PATCH`, and preserves strict monotonicity across legacy and SemVer increments. |
| T-2 | Boundary & invalid input rejection (`AC-2`) | None | Pass `0.0.0`, negative components, minor/patch `>= 100`, and overflowing major to `AppVersion`. | Every invalid combination throws `IllegalArgumentException`. |
| T-3 | `BuildConfig` matches `version.properties` (`AC-1`) | Valid `version.properties` | Run `:app:testDebugUnitTest` executing `AppVersioningContractTest`. | `BuildConfig.VERSION_NAME` matches strict `^\d+\.\d+\.\d+$` from `version.properties`, and `BuildConfig.VERSION_CODE` equals the derived integer code. |
| T-4 | Clean `app_name` strings (`AC-3`) | EN and RU `strings.xml` present | Assert `<string name="app_name">` contents in `AppVersioningContractTest`. | Both EN and RU declare strictly `Health Journal` with no hardcoded version suffix. |
| T-5 | `AboutAppDialog` metadata (`AC-4`) | Connected Android device/emulator | Run `AboutAppDialogTest` with `-PcomposeRunner=true`. | Dialog displays `BuildConfig.VERSION_NAME`, `BuildConfig.VERSION_CODE`, `BuildConfig.BUILD_TIMESTAMP`, and `BuildConfig.BUILD_TYPE`. |
| T-6 | Default cacheable & timestamped `BUILD_TIMESTAMP` (`AC-5`) | Gradle project configured | Run `:app:testDebugUnitTest` without and with `-PincludeTimestamp=true`. | Default run has `"dev"`; `-PincludeTimestamp=true` matches `^\d{8}-\d{4}$`. |
| T-7 | Timestamped compact `debug` & `dist` APK outputs (`AC-5`) | JDK 25 toolchain configured | Run `./gradlew :app:assembleDebug :app:assembleDist`. | Succeeds and produces `app-debug-v<apkVersion>-<UTC yyyyMMdd-HHmm>.apk` and `app-dist-v<apkVersion>-<UTC yyyyMMdd-HHmm>.apk` (e.g., `v1.2` when `VERSION_PATCH=0`) under `app/build/outputs/apk/{debug,dist}/`. |
| T-8 | CI `version.properties` filter (`AC-6`) | `.github/workflows/ci.yml` present | Run `python3 wiki/test_ci_workflow.py`. | Asserts `'version.properties'` is watched by `dorny/paths-filter@v3` in `changes`. |

## Manual checks

1. Install the assembled `dist` APK on an Android device over a previous build (`versionCode = 2`) and confirm the OS performs an in-place upgrade without signature/version-downgrade errors, shows `Health Journal` under the launcher icon, and shows full version/code/timestamp/type under **More -> About**.

## Cross-references

- `Docs/prd/app-versioning.md` — requirements under test.
- `Docs/psd/app-versioning.md` — technical design verified by these cases.
- [[unit-tests]] and [[instrumented]] — test stacks executing the contract and UI suites.

## Sources

- `app/src/test/java/com/example/healthjournal/AppVersioningContractTest.kt` — unit and `BuildConfig`/resource contract tests.
- `app/src/test/java/com/example/healthjournal/BuildConfigContractTest.kt` — `BUILD_TIMESTAMP` flag contract tests.
- `app/src/androidTest/java/com/example/healthjournal/ui/components/AboutAppDialogTest.kt` — Compose UI test for `AboutAppDialog`.
- `wiki/test_ci_workflow.py` — CI path-filter assertion including `version.properties`.
- `Docs/prd/app-versioning.md` — requirements under test.
- `Docs/psd/app-versioning.md` — technical design under test.
