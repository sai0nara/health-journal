#!/usr/bin/env python3
"""
Contract tests for .github/ci-gradle.properties and .github/workflows/ci.yml.
Uses only Python standard library (no third-party YAML parser required).

Run:  python3 wiki/test_ci_workflow.py
Exit 0 => all pass; non-zero => failures printed.
"""

from __future__ import annotations

from datetime import datetime, timedelta, timezone
import os
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CI_GRADLE_PROPS = ROOT / ".github" / "ci-gradle.properties"
CI_WORKFLOW = ROOT / ".github" / "workflows" / "ci.yml"
ROOT_BUILD_GRADLE = ROOT / "build.gradle.kts"
APP_BUILD_GRADLE = ROOT / "app" / "build.gradle.kts"
SNYK_POLICY_FILE = ROOT / ".snyk"

SECURITY_MD = ROOT / "SECURITY.md"
CODEOWNERS = ROOT / ".github" / "CODEOWNERS"
DEPENDABOT = ROOT / ".github" / "dependabot.yml"
CODEQL_WORKFLOW = ROOT / ".github" / "workflows" / "codeql.yml"
SETTINGS_GRADLE = ROOT / "settings.gradle.kts"
ANDROID_MANIFEST = ROOT / "app" / "src" / "main" / "AndroidManifest.xml"
NETWORK_SECURITY_CONFIG = ROOT / "app" / "src" / "main" / "res" / "xml" / "network_security_config.xml"

_SHA_PIN_RE = re.compile(r"^([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+(?:/[A-Za-z0-9_.-]+)?)@([0-9a-f]{40})$")

SNYK_CLI_URL = "https://downloads.snyk.io/cli/v1.1309.1/snyk-linux"
SNYK_CLI_SHA256 = "728976a87371c5c631bd51a2d6f7d8dfcdcb59033cb020894c2ea85acb498d15"

JACOCO_EXCLUSIONS = (
    "**/R.class",
    "**/R$*.class",
    "**/BuildConfig.*",
    "**/Manifest*.*",
    "**/*_Impl*.*",
    "**/ComposableSingletons$*.*",
    "com/example/healthjournal/MainActivity*",
    "com/example/healthjournal/HealthJournalApplication*",
    "com/example/healthjournal/PermissionsRationaleActivity*",
    "com/example/healthjournal/ui/screens/**",
    "com/example/healthjournal/ui/components/**",
    "com/example/healthjournal/ui/theme/**",
    "com/example/healthjournal/ui/format/**",
    "com/example/healthjournal/health/HealthConnectManager*",
    "com/example/healthjournal/health/HealthConnectWorkoutDataSource*",
    "com/example/healthjournal/media/MlKitBarcodeAnalyzer*",
)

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

    # Full 40-char commit SHA pinning to trusted actions
    uses_lines = re.findall(r"^\s*-?\s*uses:\s*([^\s#]+)", wf, re.MULTILINE)
    allowed_actions = {
        "actions/checkout",
        "actions/setup-java",
        "actions/upload-artifact",
        "gradle/actions/wrapper-validation",
        "gradle/actions/setup-gradle",
        "dorny/paths-filter",
    }
    parsed_uses = [_SHA_PIN_RE.match(u) for u in uses_lines]
    check(
        "all actions pinned to full 40-char commit SHAs of trusted actions",
        bool(uses_lines)
        and all(m is not None and m.group(1) in allowed_actions for m in parsed_uses),
    )
    checkout_blocks = re.findall(
        r"-\s*uses:\s*actions/checkout@[0-9a-f]{40}[^\n]*\n(.*?)(?=\n\s*-\s*(?:name|uses):|\Z)",
        wf,
        re.DOTALL,
    )
    check(
        "every actions/checkout sets persist-credentials: false",
        len(checkout_blocks) == 3
        and all("persist-credentials: false" in blk for blk in checkout_blocks),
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
    check(
        "changes uses SHA-pinned dorny/paths-filter",
        bool(re.search(r"dorny/paths-filter@[0-9a-f]{40}", changes_job)),
    )
    for glob in (
        "'app/**'",
        "'gradle/**'",
        "'build.gradle.kts'",
        "'settings.gradle.kts'",
        "'gradle.properties'",
        "'version.properties'",
        "'gradlew'",
        "'.github/**'",
        "'.snyk'",
        "'sonar-project.properties'",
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
    check(
        "android-check validates Gradle wrapper",
        bool(re.search(r"gradle/actions/wrapper-validation@[0-9a-f]{40}", android_job)),
    )
    check(
        "android-check sets up Temurin JDK 25",
        bool(re.search(r"actions/setup-java@[0-9a-f]{40}", android_job))
        and bool(re.search(r"distribution:\s*'?temurin'?", android_job))
        and bool(re.search(r"java-version:\s*'?25'?", android_job)),
    )
    check(
        "android-check copies .github/ci-gradle.properties to ~/.gradle/gradle.properties",
        "cp .github/ci-gradle.properties ~/.gradle/gradle.properties" in android_job,
    )
    check(
        "android-check configures SHA-pinned setup-gradle read-only outside main",
        bool(re.search(r"gradle/actions/setup-gradle@[0-9a-f]{40}", android_job))
        and "cache-read-only: ${{ github.ref != 'refs/heads/main' }}" in android_job,
    )
    gradlew_calls = re.findall(r"\./gradlew\s+[^\n]+", android_job)
    check(
        "android-check runs lintDebug, testDebugUnitTest, jacocoDebugUnitTestReport, assembleDist in one ./gradlew --continue invocation",
        len(gradlew_calls) == 1
        and ":app:lintDebug" in gradlew_calls[0]
        and ":app:testDebugUnitTest" in gradlew_calls[0]
        and ":app:jacocoDebugUnitTestReport" in gradlew_calls[0]
        and ":app:assembleDist" in gradlew_calls[0]
        and ":wear:assembleDist" in gradlew_calls[0]
        and "-PincludeTimestamp=" in gradlew_calls[0]
        and "--continue" in gradlew_calls[0],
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


def test_jacoco_and_lint_config():
    exists = APP_BUILD_GRADLE.is_file()
    check("app/build.gradle.kts exists", exists)
    if not exists:
        return
    gradle = APP_BUILD_GRADLE.read_text(encoding="utf-8")
    check("app/build.gradle.kts applies core jacoco plugin", 'id("jacoco")' in gradle)
    check(
        "app/build.gradle.kts pins jacoco toolVersion 0.8.14",
        bool(re.search(r'jacoco\s*\{\s*toolVersion\s*=\s*"0\.8\.14"', gradle, re.DOTALL)),
    )
    check(
        "app/build.gradle.kts configures JacocoTaskExtension for JDK 25",
        "isIncludeNoLocationClasses = true" in gradle and '"jdk.internal.*"' in gradle,
    )
    check(
        "app/build.gradle.kts registers jacocoDebugUnitTestReport JacocoReport task",
        'register<org.gradle.testing.jacoco.tasks.JacocoReport>("jacocoDebugUnitTestReport")' in gradle
        or 'register<JacocoReport>("jacocoDebugUnitTestReport")' in gradle,
    )
    check(
        "jacocoDebugUnitTestReport enables XML report at expected path",
        "xml.required.set(true)" in gradle
        and "reports/jacoco/jacocoDebugUnitTestReport/jacocoDebugUnitTestReport.xml" in gradle,
    )
    check(
        "jacocoDebugUnitTestReport enables HTML report at expected path",
        "html.required.set(true)" in gradle
        and "reports/jacoco/jacocoDebugUnitTestReport/html" in gradle,
    )
    for pattern in JACOCO_EXCLUSIONS:
        check(f"jacoco exclusions include {pattern}", f'"{pattern}"' in gradle)
    check(
        "app/build.gradle.kts configures android.lint xmlReport, htmlReport, abortOnError",
        bool(
            re.search(
                r"lint\s*\{[^}]*xmlReport\s*=\s*true[^}]*htmlReport\s*=\s*true[^}]*abortOnError\s*=\s*true",
                gradle,
                re.DOTALL,
            )
        ),
    )


def test_sonar_config():
    exists = ROOT_BUILD_GRADLE.is_file()
    check("build.gradle.kts exists", exists)
    if not exists:
        return
    root_gradle = ROOT_BUILD_GRADLE.read_text(encoding="utf-8")
    check(
        "build.gradle.kts applies org.sonarqube 7.6.0.18749",
        'id("org.sonarqube") version "7.6.0.18749"' in root_gradle,
    )
    for prop, expected in (
        ("sonar.host.url", "https://sonarcloud.io"),
        ("sonar.organization", "sai0nara"),
        ("sonar.projectKey", "sai0nara_health-journal"),
        (
            "sonar.coverage.jacoco.xmlReportPaths",
            "${projectDir}/app/build/reports/jacoco/jacocoDebugUnitTestReport/jacocoDebugUnitTestReport.xml",
        ),
        ("sonar.androidLint.reportPaths", "${projectDir}/app/build/reports/lint-results-debug.xml"),
        ("sonar.qualitygate.wait", "false"),
    ):
        check(
            f"build.gradle.kts sets {prop} = {expected}",
            bool(
                re.search(
                    rf'property\(\s*"{re.escape(prop)}"\s*,\s*"{re.escape(expected)}"\s*\)',
                    root_gradle,
                    re.DOTALL,
                )
            ),
        )
    check(
        "build.gradle.kts does not set root sonar.sources (avoids :app:sonarResolver double-indexing)",
        not re.search(r'property\(\s*"sonar\.sources"\s*,', root_gradle),
    )
    check(
        "build.gradle.kts does not set root sonar.tests (avoids :app:sonarResolver double-indexing)",
        not re.search(r'property\(\s*"sonar\.tests"\s*,', root_gradle),
    )
    check(
        "build.gradle.kts configures sonar.coverage.exclusions with all 16 patterns",
        bool(re.search(r'property\(\s*"sonar\.coverage\.exclusions"', root_gradle))
        and all((p in root_gradle or p.replace("$", r"\$") in root_gradle) for p in JACOCO_EXCLUSIONS),
    )
    check(
        "build.gradle.kts prefixes com/example coverage exclusions with **/",
        all(
            f'"**/{p}"' in root_gradle
            for p in JACOCO_EXCLUSIONS
            if p.startswith("com/example/")
        ),
    )
    check(
        "build.gradle.kts orders :sonar mustRunAfter lintDebug, testDebugUnitTest, jacocoDebugUnitTestReport",
        'mustRunAfter(":app:lintDebug", ":app:testDebugUnitTest", ":app:jacocoDebugUnitTestReport")'
        in root_gradle,
    )

    if CI_WORKFLOW.is_file():
        wf = CI_WORKFLOW.read_text(encoding="utf-8")
        android_job = _extract_job_block(wf, "android-check")
        check("android-check uses fetch-depth: 0 (TC-066)", bool(re.search(r"fetch-depth:\s*0\b", android_job)))
        check(
            "android-check gates :sonar on non-fork PRs or main push/dispatch (TC-079)",
            "github.ref == 'refs/heads/main'" in android_job
            and "github.event.pull_request.head.repo.full_name == github.repository" in android_job
            and ":sonar" in android_job
            and "Skipping :sonar" in android_job,
        )


def _unquote_yaml_scalar(raw: str) -> str:
    val = raw.strip()
    if len(val) >= 2 and val[0] == '"' and val[-1] == '"':
        return val[1:-1].replace(r'\"', '"').replace(r"\\", "\\")
    if len(val) >= 2 and val[0] == "'" and val[-1] == "'":
        return val[1:-1].replace("''", "'")
    # Strip trailing unquoted YAML comment (whitespace + #)
    val = re.sub(r"\s+#.*$", "", val).strip()
    return val


def _parse_utc_expires(raw: str) -> tuple[datetime | None, str | None]:
    val = _unquote_yaml_scalar(raw)
    if not val:
        return None, "missing expires timestamp"
    if re.fullmatch(r"\d{4}-\d{2}-\d{2}", val):
        try:
            dt = datetime.strptime(val, "%Y-%m-%d").replace(tzinfo=timezone.utc)
            return dt, None
        except ValueError:
            return None, f"invalid calendar date in expires: {val}"
    m = re.fullmatch(r"(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2}:\d{2})(?:\.\d+)?Z", val)
    if m:
        try:
            dt = datetime.strptime(f"{m.group(1)}T{m.group(2)}", "%Y-%m-%dT%H:%M:%S").replace(
                tzinfo=timezone.utc
            )
            return dt, None
        except ValueError:
            return None, f"invalid UTC datetime in expires: {val}"
    return None, f"expires must be ISO-8601 UTC (YYYY-MM-DD or ...Z), got: {val}"


def validate_snyk_policy(text: str, now_utc: datetime | None = None) -> list[str]:
    """Validate every ignore rule in a .snyk file using Python stdlib only."""
    if now_utc is None:
        now_utc = datetime.now(timezone.utc)
    errors: list[str] = []
    lines = text.splitlines()

    in_ignore = False
    ignore_indent = 0
    current_rule: dict[str, str] | None = None
    rule_idx = 0

    def finalize_rule():
        nonlocal current_rule, rule_idx
        if current_rule is None:
            return
        rule_idx += 1
        reason = _unquote_yaml_scalar(current_rule.get("reason", ""))
        if len(reason.strip()) < 15:
            errors.append(
                f"ignore rule #{rule_idx}: reason must be >= 15 characters (got {len(reason.strip())})"
            )
        expires_raw = current_rule.get("expires", "")
        exp_dt, parse_err = _parse_utc_expires(expires_raw)
        if parse_err:
            errors.append(f"ignore rule #{rule_idx}: {parse_err}")
        else:
            assert exp_dt is not None
            delta_days = (exp_dt.date() - now_utc.date()).days
            if delta_days <= 0:
                errors.append(
                    f"ignore rule #{rule_idx}: expires ({exp_dt.date()}) must be strictly in the future relative to UTC date {now_utc.date()}"
                )
            elif delta_days > 90:
                errors.append(
                    f"ignore rule #{rule_idx}: expires ({exp_dt.date()}) exceeds 90 calendar days from UTC date {now_utc.date()} (delta={delta_days}d)"
                )
        current_rule = None

    for raw in lines:
        stripped = raw.strip()
        if not stripped or stripped.startswith("#"):
            continue
        indent = len(raw) - len(raw.lstrip(" "))
        if not in_ignore:
            if re.match(r"^ignore:\s*(?:\{\s*\})?$", stripped):
                if stripped.endswith("{}"):
                    continue
                in_ignore = True
                ignore_indent = indent
            continue

        if indent <= ignore_indent:
            finalize_rule()
            in_ignore = False
            continue

        # New list item under an advisory id starts a rule block
        if re.match(r"^-\s+", stripped):
            finalize_rule()
            current_rule = {}
            after_dash = stripped[1:].strip()
            kv_inline = re.match(r"^(reason|expires):\s*(.*)$", after_dash)
            if kv_inline:
                current_rule[kv_inline.group(1)] = kv_inline.group(2)
            continue

        if current_rule is not None:
            kv = re.match(r"^(reason|expires):\s*(.*)$", stripped)
            if kv:
                current_rule[kv.group(1)] = kv.group(2)

    finalize_rule()
    return errors


def test_snyk_policy_validator():
    # Live repository .snyk check (passes when .snyk is absent)
    if SNYK_POLICY_FILE.is_file():
        live_errors = validate_snyk_policy(SNYK_POLICY_FILE.read_text(encoding="utf-8"))
        check(f"root .snyk policy passes validation ({'; '.join(live_errors) or 'ok'})", not live_errors)
    else:
        check("root .snyk absent (passes cleanly until policy exceptions are added)", True)

    anchor = datetime(2026, 12, 8, 12, 0, 0, tzinfo=timezone.utc)

    def make_policy(reason_line: str, expires_line: str) -> str:
        body = ["version: v1.25.0", "ignore:", "  SNYK-JAVA-EXAMPLE-1:", "    - '*':"]
        if reason_line is not None:
            body.append(f"        {reason_line}")
        if expires_line is not None:
            body.append(f"        {expires_line}")
        return "\n".join(body) + "\n"

    # Reason lengths: 0 (empty/missing), 1, 14 fail; 15, 16 pass
    check("snyk validator rejects missing reason (TC-046)", bool(validate_snyk_policy(make_policy(None, "expires: 2027-01-01"), anchor)))
    check("snyk validator rejects whitespace reason (TC-046)", bool(validate_snyk_policy(make_policy('reason: "   "', "expires: 2027-01-01"), anchor)))
    check("snyk validator rejects 1-char reason (TC-045)", bool(validate_snyk_policy(make_policy('reason: "x"', "expires: 2027-01-01"), anchor)))
    check("snyk validator rejects 14-char reason (TC-044)", bool(validate_snyk_policy(make_policy('reason: "Unpatched dep."', "expires: 2027-01-01"), anchor)))
    check("snyk validator accepts 15-char reason (TC-011)", not validate_snyk_policy(make_policy('reason: "123456789012345"', "expires: 2027-03-08"), anchor))
    check("snyk validator accepts 16-char reason (TC-043)", not validate_snyk_policy(make_policy('reason: "1234567890123456"', "expires: 2026-12-09"), anchor))

    # Expiry offsets: +0d, -1d, +91d, non-UTC fail; +1d, +2d, +89d, +90d pass
    check("snyk validator rejects +0d UTC expires (TC-047)", bool(validate_snyk_policy(make_policy('reason: "Valid long reason"', "expires: 2026-12-08"), anchor)))
    check("snyk validator rejects -1d UTC expires (TC-047)", bool(validate_snyk_policy(make_policy('reason: "Valid long reason"', "expires: 2026-12-07"), anchor)))
    check("snyk validator accepts +1d UTC expires (TC-043)", not validate_snyk_policy(make_policy('reason: "Valid long reason"', "expires: 2026-12-09T00:00:00Z"), anchor))
    check("snyk validator accepts +2d UTC expires (TC-048)", not validate_snyk_policy(make_policy('reason: "Valid long reason"', "expires: 2026-12-10"), anchor))
    check("snyk validator accepts +89d UTC expires (TC-048)", not validate_snyk_policy(make_policy('reason: "Valid long reason"', "expires: 2027-03-07"), anchor))
    check("snyk validator accepts +90d UTC expires (TC-011)", not validate_snyk_policy(make_policy('reason: "Valid long reason"', "expires: 2027-03-08T23:59:59.000Z"), anchor))
    check("snyk validator rejects +91d UTC expires (TC-049)", bool(validate_snyk_policy(make_policy('reason: "Valid long reason"', "expires: 2027-03-09"), anchor)))
    check("snyk validator rejects non-UTC offset expires (TC-050)", bool(validate_snyk_policy(make_policy('reason: "Valid long reason"', 'expires: "2027-01-15T12:00:00+05:30"'), anchor)))
    check("snyk validator rejects non-ISO date format (TC-050)", bool(validate_snyk_policy(make_policy('reason: "Valid long reason"', 'expires: "15/01/2027"'), anchor)))

    # UTC midnight rollover across spring-forward DST (TC-085)
    before_midnight = datetime(2027, 3, 14, 23, 59, 59, tzinfo=timezone.utc)
    at_midnight = datetime(2027, 3, 15, 0, 0, 0, tzinfo=timezone.utc)
    check("snyk validator passes 23:59:59Z before expiry date (TC-085)", not validate_snyk_policy(make_policy('reason: "Valid long reason"', "expires: 2027-03-15"), before_midnight))
    check("snyk validator fails 00:00:00Z on expiry date (TC-085)", bool(validate_snyk_policy(make_policy('reason: "Valid long reason"', "expires: 2027-03-15"), at_midnight)))

    # Unicode & injection payloads parsed safely as inert strings (TC-083, TC-084)
    check("snyk validator handles Unicode emoji/CJK/RTL safely (TC-083)", not validate_snyk_policy(make_policy('reason: "健康日記 🩺 transitive CVE \u200f unpatched"', "expires: 2027-01-07"), anchor))
    inj_policy = make_policy("reason: \"' OR '1'='1; $(touch /tmp/pwn_test_snyk)\"", "expires: 2027-01-07")
    check("snyk validator handles SQL/shell injection as inert text (TC-084)", not validate_snyk_policy(inj_policy, anchor) and not Path("/tmp/pwn_test_snyk").exists())


def test_snyk_and_orchestration_contracts():
    if not CI_WORKFLOW.is_file():
        return
    wf = CI_WORKFLOW.read_text(encoding="utf-8")
    android_job = _extract_job_block(wf, "android-check")

    # Supply-chain & fork safety
    check("ci.yml never uses pull_request_target (TC-081)", "pull_request_target" not in wf)
    check(
        "ci.yml forbids --ignore-policy and --trust-policies (TC-081)",
        "--ignore-policy" not in wf and "--trust-policies" not in wf,
    )

    # Pinned Snyk binary & sha256 verification before execution (TC-080)
    check(f"android-check pins Snyk CLI URL {SNYK_CLI_URL}", SNYK_CLI_URL in android_job)
    check(
        "android-check enforces HTTPS/TLS 1.2 on Snyk CLI curl download (S6506)",
        bool(
            re.search(
                rf"curl\s+--proto\s+'=https'\s+--tlsv1\.2\s+[^\n]*{re.escape(SNYK_CLI_URL)}",
                android_job,
            )
        ),
    )
    check(
        "android-check verifies snyk-linux sha256 before chmod/execution (TC-080)",
        bool(
            re.search(
                rf"{re.escape(SNYK_CLI_SHA256)}.*?sha256sum\s+-c.*?chmod\s+\+x",
                android_job,
                re.DOTALL,
            )
        ),
    )
    check(
        "android-check runs snyk test on distRuntimeClasspath with high threshold and JSON output",
        "--sub-project=app" in android_job
        and "--configuration-matching='^distRuntimeClasspath$'" in android_job
        and "--severity-threshold=high" in android_job
        and "--json-file-output=app/build/reports/snyk/snyk-dist.json" in android_job,
    )

    # snyk monitor gated strictly on refs/heads/main and success (TC-076, TC-077)
    snyk_monitor_match = re.search(
        r"-\s*name:[^\n]*Snyk Monitor[^\n]*\n(.*?)(?=\n\s*-\s*name:|\Z)",
        android_job,
        re.DOTALL,
    )
    check("android-check defines Snyk Monitor step", bool(snyk_monitor_match))
    if snyk_monitor_match:
        mon_block = snyk_monitor_match.group(1)
        check(
            "snyk monitor gated on success() and refs/heads/main, never always()/failure() (TC-076, TC-077)",
            "success()" in mon_block
            and "github.ref == 'refs/heads/main'" in mon_block
            and "always()" not in mon_block
            and "failure()" not in mon_block
            and "snyk monitor" in mon_block,
        )

    # Secret guard & external fork isolation (TC-070, TC-074)
    check(
        "android-check guards missing SONAR_TOKEN/SNYK_TOKEN with exit 1 on trusted runs (TC-074)",
        "SONAR_TOKEN" in android_job
        and "SNYK_TOKEN" in android_job
        and "exit 1" in android_job,
    )
    check(
        "android-check detects external fork PRs and emits required ::warning:: (TC-070)",
        "github.event.pull_request.head.repo.full_name != github.repository" in android_job
        and "::warning::Skipping SonarCloud and Snyk on external fork PR (secrets unavailable)" in android_job,
    )

    # Transient retry with 15s backoff (TC-058)
    check("android-check retries transient scanner failures with 15s backoff (TC-058)", "sleep 15" in android_job)

    # 5-path failure artifact bundle with retention-days: 3 (TC-061..TC-063)
    failure_match = re.search(
        r"-\s*name:\s*Upload Reports on Failure\n(.*?)(?=\n\s*-\s*name:|\Z)",
        android_job,
        re.DOTALL,
    )
    check("android-check defines Upload Reports on Failure step", bool(failure_match))
    if failure_match:
        fail_block = failure_match.group(1)
        check("failure artifact uses if: failure()", "if: failure()" in fail_block)
        check("failure artifact keeps retention-days: 3", bool(re.search(r"retention-days:\s*3\b", fail_block)))
        expected_paths = (
            "app/build/reports/tests/testDebugUnitTest/",
            "app/build/reports/lint-results-debug.html",
            "app/build/reports/lint-results-debug.xml",
            "app/build/reports/jacoco/jacocoDebugUnitTestReport/",
            "app/build/reports/snyk/snyk-dist.json",
        )
        for ep in expected_paths:
            check(f"failure artifact includes {ep}", ep in fail_block)

    # Always-run ci-gate job for GitHub Rulesets
    gate_job = _extract_job_block(wf, "ci-gate")
    check("ci-gate job defined in ci.yml", bool(gate_job))
    if gate_job:
        check(
            "ci-gate runs with if: always() and depends on docs-and-wiki, changes, android-check",
            "if: always()" in gate_job
            and "docs-and-wiki" in gate_job
            and "changes" in gate_job
            and "android-check" in gate_job,
        )


def test_repo_security_contracts():
    # Governance files
    for label, path in (
        ("SECURITY.md", SECURITY_MD),
        ("Docs/security-runbook.md", ROOT / "Docs" / "security-runbook.md"),
        (".github/CODEOWNERS", CODEOWNERS),
        (".github/dependabot.yml", DEPENDABOT),
        (".github/workflows/codeql.yml", CODEQL_WORKFLOW),
    ):
        check(f"{label} exists", path.is_file())

    # CodeQL workflow contract
    if CODEQL_WORKFLOW.is_file():
        cql = CODEQL_WORKFLOW.read_text(encoding="utf-8")
        check("codeql.yml never uses pull_request_target", "pull_request_target" not in cql)
        check(
            "codeql.yml top-level permissions contents: read",
            bool(re.search(r"^permissions:\s*\n\s+contents:\s*read\b", cql, re.MULTILINE)),
        )
        cql_uses = re.findall(r"^\s*-?\s*uses:\s*([^\s#]+)", cql, re.MULTILINE)
        cql_allowed = {
            "actions/checkout",
            "github/codeql-action/init",
            "github/codeql-action/analyze",
        }
        cql_parsed = [_SHA_PIN_RE.match(u) for u in cql_uses]
        check(
            "codeql.yml pins all actions to full 40-char commit SHAs of trusted actions",
            bool(cql_uses)
            and all(m is not None and m.group(1) in cql_allowed for m in cql_parsed),
        )
        cql_checkouts = re.findall(
            r"uses:\s*actions/checkout@[0-9a-f]{40}[^\n]*\n(.*?)(?=\n\s*-\s*(?:name|uses):|\Z)",
            cql,
            re.DOTALL,
        )
        check(
            "codeql.yml checkout sets persist-credentials: false",
            len(cql_checkouts) == 1 and "persist-credentials: false" in cql_checkouts[0],
        )

    # Supply-chain repository scope
    if SETTINGS_GRADLE.is_file():
        settings = SETTINGS_GRADLE.read_text(encoding="utf-8")
        check("settings.gradle.kts removes unconstrained jitpack.io", "jitpack.io" not in settings)

    # Android manifest & network security baseline
    if ANDROID_MANIFEST.is_file():
        manifest = ANDROID_MANIFEST.read_text(encoding="utf-8")
        check('AndroidManifest sets allowBackup="false"', 'android:allowBackup="false"' in manifest)
        check(
            'AndroidManifest sets networkSecurityConfig="@xml/network_security_config"',
            'android:networkSecurityConfig="@xml/network_security_config"' in manifest,
        )
        check(
            "AndroidManifest bounds READ_EXTERNAL_STORAGE with maxSdkVersion",
            bool(
                re.search(
                    r'<uses-permission[^>]*android:name="android\.permission\.READ_EXTERNAL_STORAGE"[^>]*android:maxSdkVersion="\d+"',
                    manifest,
                    re.DOTALL,
                )
            ),
        )
        check(
            "AndroidManifest bounds WRITE_EXTERNAL_STORAGE with maxSdkVersion",
            bool(
                re.search(
                    r'<uses-permission[^>]*android:name="android\.permission\.WRITE_EXTERNAL_STORAGE"[^>]*android:maxSdkVersion="\d+"',
                    manifest,
                    re.DOTALL,
                )
            ),
        )
        check(
            "AndroidManifest omits requestLegacyExternalStorage",
            "requestLegacyExternalStorage" not in manifest,
        )

    if NETWORK_SECURITY_CONFIG.is_file():
        nsc = NETWORK_SECURITY_CONFIG.read_text(encoding="utf-8")
        check(
            'network_security_config.xml sets cleartextTrafficPermitted="false"',
            'cleartextTrafficPermitted="false"' in nsc,
        )

    # App Gradle build hardening
    if APP_BUILD_GRADLE.is_file():
        gradle = APP_BUILD_GRADLE.read_text(encoding="utf-8")
        dist_block = re.search(r'create\("dist"\)\s*\{([^}]*)\}', gradle, re.DOTALL)
        check(
            "app/build.gradle.kts sets isDebuggable = false on dist",
            bool(dist_block) and "isDebuggable = false" in dist_block.group(1),
        )
        rel_block = re.search(r"\brelease\s*\{((?:[^{}]|\{[^{}]*\})*)\}", gradle, re.DOTALL)
        check(
            "app/build.gradle.kts enables minify + shrinkResources on release",
            bool(rel_block)
            and "isMinifyEnabled = true" in rel_block.group(1)
            and "isShrinkResources = true" in rel_block.group(1),
        )
        check(
            "app/build.gradle.kts removes unused deprecated security-crypto dependency",
            "androidx.security:security-crypto" not in gradle,
        )


def main() -> int:
    test_ci_gradle_properties()
    test_ci_workflow_contract()
    test_jacoco_and_lint_config()
    test_sonar_config()
    test_snyk_policy_validator()
    test_snyk_and_orchestration_contracts()
    test_repo_security_contracts()
    print(f"\n{PASS} passed, {FAIL} failed")
    return 1 if FAIL else 0


if __name__ == "__main__":
    sys.exit(main())
