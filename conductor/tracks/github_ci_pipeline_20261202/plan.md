# Implementation Plan: GitHub Actions CI Pipeline (JDK 25 & Free-Tier Optimized)

## Phase 1: Tech Stack, JDK 25 Toolchain & Cache-Safe Build Timestamp [checkpoint: f40e47d]

- [x] Task: Document JDK 25 and GitHub Actions CI in `conductor/tech-stack.md` and `AGENTS.md` (91839a4)
    - [x] Add dated entry to `conductor/tech-stack.md` documenting GitHub Actions CI (`ubuntu-latest`, `gradle/actions/setup-gradle@v4`) and the JDK 25 build toolchain per `conductor/workflow.md`
    - [x] Update `AGENTS.md` local `JAVA_HOME` instructions from JDK 21 to Homebrew JDK 25 (`/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home`)
- [x] Task: Migrate `app/build.gradle.kts` `java.toolchain` to JDK 25 and gate `buildTimestamp()` behind `-PincludeTimestamp=true` (acd5596)
    - [x] Write failing JVM unit test (`app/src/test/java/com/example/healthjournal/BuildConfigContractTest.kt`) asserting `BuildConfig.BUILD_TIMESTAMP` equals `"dev"` during standard verification builds rather than a changing `yyyyMMdd-HHmm` string (Red)
    - [x] Update `app/build.gradle.kts` to set `java.toolchain.languageVersion` to `JavaLanguageVersion.of(25)` (retaining `JavaVersion.VERSION_21` / `JvmTarget.JVM_21` bytecode targets for Android D8/Kotlin compatibility) and gate `buildTimestamp()` dynamic formatting behind `project.findProperty("includeTimestamp") == "true"` (defaulting to `"dev"`) (Green)
    - [x] Verify `./gradlew :app:testDebugUnitTest` on JDK 25 passes, confirm back-to-back runs achieve `UP-TO-DATE` / cache hits on `:app:compileDebugKotlin`, and verify `-PincludeTimestamp=true` still produces timestamped `dist` APK filenames (`:app:assembleDist -PincludeTimestamp=true`)
- [x] Task: Conductor - User Manual Verification 'Phase 1: Tech Stack, JDK 25 Toolchain & Cache-Safe Build Timestamp' (Protocol in workflow.md) (f40e47d)

## Phase 2: GitHub Actions CI Workflow, CI Gradle Properties & Automated Policy Tests [checkpoint: cfb0ed9]

- [x] Task: Create `.github/ci-gradle.properties` and `.github/workflows/ci.yml` with Free-Tier guardrails (349d480)
    - [x] Write failing Python CI contract test suite (`wiki/test_ci_workflow.py`, standard library only) asserting all `FR-1`–`FR-11` / `AC-1`–`AC-7` invariants on `.github/ci-gradle.properties` and `.github/workflows/ci.yml`: triggers (`push`/`pull_request` on `main` + `workflow_dispatch`), ref-scoped `concurrency` `cancel-in-progress: true`, `permissions: contents: read`, explicit `timeout-minutes` and `ubuntu-latest`-only runners (zero `macos-*` / `windows-*` / emulator jobs), `docs-and-wiki` `fetch-depth: 0` + lint invocations, `dorny/paths-filter@v3` path globs, `gradle/actions/wrapper-validation@v4`, `actions/setup-java@v4` with `java-version: '25'`, `gradle/actions/setup-gradle@v4` `cache-read-only` expression, single-invocation `:app:lintDebug :app:testDebugUnitTest :app:assembleDist`, failure-only report uploads (`retention-days: 3`), and `main`/`workflow_dispatch` APK upload (`retention-days: 5`) (Red)
    - [x] Author `.github/ci-gradle.properties` (`org.gradle.daemon=false`, `org.gradle.caching=true`, `org.gradle.parallel=true`, `-Xmx3g -XX:MaxMetaspaceSize=1g -Dfile.encoding=UTF-8`) and `.github/workflows/ci.yml` implementing the 3-job pipeline (`docs-and-wiki`, `changes`, `android-check`), and wire `wiki/test_ci_workflow.py` into the `docs-and-wiki` CI job (Green)
    - [x] Refactor workflow expressions/comments for clarity and run `python3 wiki/test_ci_workflow.py` to confirm all checks pass
- [x] Task: Conductor - User Manual Verification 'Phase 2: GitHub Actions CI Workflow, CI Gradle Properties & Automated Policy Tests' (Protocol in workflow.md) (cfb0ed9)

## Phase 3: Product Documentation, Vault Updates & Full Verification [checkpoint: fcf7e21]

- [x] Task: Complete `Docs/` triad (`PRD`, `PSD`, `Tests`), promote catalog entry, and update affected `wiki/` pages (8b5f0b5)
    - [x] Update `Docs/prd/github-ci-pipeline.md` to align with the approved specification (requiring local JDK 25 without `foojay` and moving CI emulator jobs to Out of Scope)
    - [x] Author `Docs/psd/github-ci-pipeline.md` and `Docs/tests/github-ci-pipeline.md`, and promote `github-ci-pipeline` in `Docs/index.md` from `— planned` to full `PRD` / `PSD` / `tests` entries
    - [x] Review and update `wiki/` pages citing `app/build.gradle.kts` (`wiki/service/overview.md`, `wiki/tests/unit-tests.md`) if affected by the JDK 25 / `buildTimestamp()` changes
    - [x] Run end-to-end local verification on JDK 25: `python3 wiki/test_lint.py`, `python3 wiki/hooks/test_hooks.py`, `python3 wiki/test_ci_workflow.py`, `python3 wiki/lint.py` (must exit `0`), and `./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDist --stacktrace`
- [x] Task: Conductor - User Manual Verification 'Phase 3: Product Documentation, Vault Updates & Full Verification' (Protocol in workflow.md) (fcf7e21)

## Phase: Review Fixes
- [x] Task: Apply review suggestions 9277576
