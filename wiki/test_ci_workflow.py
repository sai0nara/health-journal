#!/usr/bin/env python3
"""
Contract tests for .github/ci-gradle.properties and .github/workflows/ci.yml.
Uses only Python standard library (no third-party YAML parser required).

Run:  python3 wiki/test_ci_workflow.py
Exit 0 => all pass; non-zero => failures printed.
"""

from __future__ import annotations

import os
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CI_GRADLE_PROPS = ROOT / ".github" / "ci-gradle.properties"
CI_WORKFLOW = ROOT / ".github" / "workflows" / "ci.yml"

PASS = 0
FAIL = 0


def check(name: str, cond: bool):
    global PASS, FAIL
    if cond:
        PASS += 1
        print(f"ok   - {name}")
    else:
        FAIL += 1
        print(f"FAIL - {name}")


def _extract_job_block(text: str, job_name: str) -> str:
    """Return the indented YAML block belonging to a top-level job under `jobs:`."""
    m = re.search(rf"^  {re.escape(job_name)}:\s*\n((?:(?:    .*|\s*)\n)*)", text, re.MULTILINE)
    return m.group(1) if m else ""


def test_ci_gradle_properties():
    exists = CI_GRADLE_PROPS.is_file()
    check(".github/ci-gradle.properties exists", exists)
    if not exists:
        return
    props = CI_GRADLE_PROPS.read_text(encoding="utf-8")
    check("ci-gradle.properties disables daemon", "org.gradle.daemon=false" in props)
    check("ci-gradle.properties enables build cache", "org.gradle.caching=true" in props)
    check("ci-gradle.properties enables parallel execution", "org.gradle.parallel=true" in props)
    jvm_line = next((l for l in props.splitlines() if l.startswith("org.gradle.jvmargs=")), "")
    check("ci-gradle.properties configures -Xmx3g", "-Xmx3g" in jvm_line)
    check("ci-gradle.properties configures -XX:MaxMetaspaceSize=1g", "-XX:MaxMetaspaceSize=1g" in jvm_line)


def test_ci_workflow_contract():
    exists = CI_WORKFLOW.is_file()
    check(".github/workflows/ci.yml exists", exists)
    if not exists:
        return
    wf = CI_WORKFLOW.read_text(encoding="utf-8")

    # FR-1: Triggers
    check("trigger: push on main", bool(re.search(r"push:\s*\n\s+branches:\s*\[?\s*main", wf)))
    check("trigger: pull_request on main", bool(re.search(r"pull_request:\s*\n\s+branches:\s*\[?\s*main", wf)))
    check("trigger: workflow_dispatch", bool(re.search(r"^\s*workflow_dispatch:", wf, re.MULTILINE)))

    # FR-2: Concurrency cancellation
    check(
        "concurrency group scoped to workflow + ref",
        "${{ github.workflow }}-${{ github.head_ref || github.ref }}" in wf,
    )
    check("concurrency cancels in-progress runs", bool(re.search(r"cancel-in-progress:\s*true", wf)))

    # FR-3: Least-privilege permissions & no expensive/emulator runners
    check(
        "top-level permissions contents: read",
        bool(re.search(r"^permissions:\s*\n\s+contents:\s*read\b", wf, re.MULTILINE)),
    )
    check(
        "no write-all or contents: write permissions",
        "write-all" not in wf and not re.search(r"contents:\s*write", wf),
    )
    check(
        "no macOS, Windows, or emulator CI runners",
        all(bad not in wf for bad in ("macos-", "windows-", "android-emulator-runner", "connectedDebugAndroidTest")),
    )

    # Trusted major-version action pinning
    uses_lines = re.findall(r"^\s*-?\s*uses:\s*([^\s#]+)", wf, re.MULTILINE)
    allowed_prefixes = (
        "actions/checkout@v4",
        "actions/setup-java@v4",
        "actions/upload-artifact@v4",
        "gradle/actions/wrapper-validation@v4",
        "gradle/actions/setup-gradle@v4",
        "dorny/paths-filter@v3",
    )
    check(
        "all actions pinned to trusted major versions",
        bool(uses_lines) and all(u in allowed_prefixes for u in uses_lines),
    )

    # Job 1: docs-and-wiki
    docs_job = _extract_job_block(wf, "docs-and-wiki")
    check("docs-and-wiki job present on ubuntu-latest", "runs-on: ubuntu-latest" in docs_job)
    m_docs_to = re.search(r"timeout-minutes:\s*(\d+)", docs_job)
    check("docs-and-wiki timeout-minutes <= 5", bool(m_docs_to) and int(m_docs_to.group(1)) <= 5)
    check("docs-and-wiki uses fetch-depth: 0", bool(re.search(r"fetch-depth:\s*0\b", docs_job)))
    for script in (
        "python3 wiki/test_lint.py",
        "python3 wiki/hooks/test_hooks.py",
        "python3 wiki/test_ci_workflow.py",
        "python3 wiki/lint.py",
    ):
        check(f"docs-and-wiki runs {script}", script in docs_job)

    # Job 2: changes
    changes_job = _extract_job_block(wf, "changes")
    check("changes job runs only on pull_request", "if: github.event_name == 'pull_request'" in changes_job)
    check("changes job present on ubuntu-latest", "runs-on: ubuntu-latest" in changes_job)
    m_chg_to = re.search(r"timeout-minutes:\s*(\d+)", changes_job)
    check("changes timeout-minutes <= 5", bool(m_chg_to) and int(m_chg_to.group(1)) <= 5)
    check(
        "changes grants pull-requests: read for dorny/paths-filter",
        bool(re.search(r"permissions:\s*\n\s+contents:\s*read\s*\n\s+pull-requests:\s*read", changes_job)),
    )
    check("changes uses dorny/paths-filter@v3", "dorny/paths-filter@v3" in changes_job)
    for glob in (
        "'app/**'",
        "'gradle/**'",
        "'build.gradle.kts'",
        "'settings.gradle.kts'",
        "'gradle.properties'",
        "'version.properties'",
        "'gradlew'",
        "'.github/**'",
    ):
        check(f"changes watches {glob}", glob in changes_job)

    # Job 3: android-check
    android_job = _extract_job_block(wf, "android-check")
    check("android-check job present on ubuntu-latest", "runs-on: ubuntu-latest" in android_job)
    m_and_to = re.search(r"timeout-minutes:\s*(\d+)", android_job)
    check("android-check timeout-minutes <= 25", bool(m_and_to) and int(m_and_to.group(1)) <= 25)
    check(
        "android-check skips docs-only PRs and runs when changes is skipped",
        "!failure() && !cancelled()" in android_job
        and "(github.event_name != 'pull_request' || needs.changes.outputs.android == 'true')" in android_job,
    )
    check("android-check validates Gradle wrapper", "gradle/actions/wrapper-validation@v4" in android_job)
    check(
        "android-check sets up Temurin JDK 25",
        "actions/setup-java@v4" in android_job
        and bool(re.search(r"distribution:\s*'?temurin'?", android_job))
        and bool(re.search(r"java-version:\s*'?25'?", android_job)),
    )
    check(
        "android-check copies .github/ci-gradle.properties to ~/.gradle/gradle.properties",
        "cp .github/ci-gradle.properties ~/.gradle/gradle.properties" in android_job,
    )
    check(
        "android-check configures setup-gradle@v4 read-only outside main",
        "gradle/actions/setup-gradle@v4" in android_job
        and "cache-read-only: ${{ github.ref != 'refs/heads/main' }}" in android_job,
    )
    gradlew_calls = re.findall(r"\./gradlew\s+[^\n]+", android_job)
    check(
        "android-check runs lintDebug, testDebugUnitTest, assembleDist in one ./gradlew invocation",
        len(gradlew_calls) == 1
        and ":app:lintDebug" in gradlew_calls[0]
        and ":app:testDebugUnitTest" in gradlew_calls[0]
        and ":app:assembleDist" in gradlew_calls[0]
        and "-PincludeTimestamp=" in gradlew_calls[0],
    )
    check(
        "android-check sets INCLUDE_TIMESTAMP only for main or workflow_dispatch",
        "INCLUDE_TIMESTAMP: ${{ github.ref == 'refs/heads/main' || github.event_name == 'workflow_dispatch' }}"
        in android_job,
    )
    check(
        "android-check uploads reports only on failure with retention-days: 3",
        bool(
            re.search(
                r"if:\s*failure\(\).*?retention-days:\s*3\b",
                android_job,
                re.DOTALL,
            )
        ),
    )
    check(
        "android-check uploads dist APK only on main/workflow_dispatch with retention-days: 5",
        bool(
            re.search(
                r"if:\s*success\(\)\s*&&\s*\(github\.ref == 'refs/heads/main' \|\| github\.event_name == 'workflow_dispatch'\).*?app/build/outputs/apk/dist/\*\.apk.*?retention-days:\s*5\b",
                android_job,
                re.DOTALL,
            )
        ),
    )


def main() -> int:
    test_ci_gradle_properties()
    test_ci_workflow_contract()
    print(f"\n{PASS} passed, {FAIL} failed")
    return 1 if FAIL else 0


if __name__ == "__main__":
    sys.exit(main())
