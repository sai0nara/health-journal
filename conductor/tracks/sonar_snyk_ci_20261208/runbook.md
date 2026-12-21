# Maintainer Setup & Rollout Runbook — SonarCloud & Snyk CI

> One-time external SaaS, GitHub App, secret, and branch-protection setup required before opening and verifying the rollout PR for `feat/sonar-snyk-ci`.

## 1. SonarCloud Project & Quality Gate Setup

1. Sign in to [SonarCloud](https://sonarcloud.io) with GitHub (`sai0nara`).
2. Import the public repository `sai0nara/health-journal` into organization **`sai0nara`** with project key **`sai0nara_health-journal`**.
3. Open **Administration → Analysis Method** on `sai0nara_health-journal` and **disable Automatic Analysis** (CI-based Gradle analysis owns submissions via `.github/workflows/ci.yml`).
4. Open **Quality Gates**, create or assign a custom Quality Gate (`Health Journal New Code`) for `sai0nara_health-journal` with these exact **6 New Code** conditions:
   - **Coverage on New Code:** `is less than 80.0%` (SonarCloud evaluates automatically when New Code has `>= 20` coverable lines)
   - **Reliability Rating on New Code:** `is worse than A` (`0` new Bugs)
   - **Security Rating on New Code:** `is worse than A` (`0` new Vulnerabilities)
   - **Maintainability Rating on New Code:** `is worse than A`
   - **Security Hotspots Reviewed on New Code:** `is less than 100.0%`
   - **Duplicated Lines (%) on New Code:** `is greater than 3.0%`
5. Generate a SonarCloud user/project analysis token under **My Account → Security → Generate Tokens** (`SONAR_TOKEN`).

## 2. SonarCloud GitHub App Installation

1. In SonarCloud (**Organization Settings → GitHub App** or via GitHub Marketplace), ensure the **SonarCloud GitHub App** is installed and granted access to `sai0nara/health-journal`.
2. Verify PR decoration and the `SonarCloud Code Analysis` check run are enabled so reviewing a Security Hotspot in the SonarCloud web UI updates the GitHub PR check via webhook (`< 5` seconds) without re-running GitHub Actions.

## 3. Snyk Open Source Account & API Token

1. Sign in to [Snyk](https://app.snyk.io) with GitHub (Free plan: `200` Open Source CLI tests/month; CI budget capped at `<= 180`).
2. Under **Account Settings → General → Auth Token**, copy your API token (`SNYK_TOKEN`).
3. Ensure Snyk email/Slack alerts are enabled for the monitored `main` project snapshot (`snyk monitor`).

## 4. GitHub Repository Secrets

1. In GitHub, open **sai0nara/health-journal → Settings → Secrets and variables → Actions → Repository secrets**.
2. Create both secrets:
   - `SONAR_TOKEN` — token from Section 1.5.
   - `SNYK_TOKEN` — token from Section 3.2.

## 5. GitHub Branch Protection (`main`)

1. Open **Settings → Branches** (or **Rules → Rulesets**) targeting `main`.
2. Require pull request before merging, and enable **Require status checks to pass before merging** with these exact required checks:
   - `Wiki & Docs Lint`
   - `Build, Lint & Unit Tests`
   - `SonarCloud Code Analysis`

## 6. Post-Rollout PR Verification Checklist

1. Open a PR from `feat/sonar-snyk-ci` → `main` via `gh pr create`.
2. Confirm `Wiki & Docs Lint`, `Build, Lint & Unit Tests` (`android-check`), and `SonarCloud Code Analysis` all report green on the PR.
3. Confirm in the `Build, Lint & Unit Tests` logs that:
   - `:app:jacocoDebugUnitTestReport` and `:sonar` ran inside the single `./gradlew --continue` invocation,
   - `snyk-linux` passed `sha256sum` verification and ran `snyk test` on `^distRuntimeClasspath$`,
   - `Snyk Monitor (main only)` was **skipped** on the PR, and
   - **0** artifacts were uploaded on the passing PR.
4. Open (or test) a docs-only PR touching only `Docs/` or `wiki/` and confirm `Build, Lint & Unit Tests` (`android-check`) is skipped.
5. After merging to `main`, confirm `Snyk Monitor (main only)` runs on the `main` push and updates the Snyk dashboard snapshot alongside SonarCloud's `main` baseline.
