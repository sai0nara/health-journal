# Maintainer Security Setup & Operations Runbook

> Step-by-step GitHub UI, secret, signing, and local-developer setup to enforce the security rulebook for `sai0nara/health-journal`.

Last updated: 2026-12-22

## 1. Prerequisites & Scope

This runbook configures the repository-level controls that live outside Git and documents how they pair with the in-repo hardening implemented on `feat/repo-security`.

- **Repository:** `https://github.com/sai0nara/health-journal` (public)
- **Companion runbook:** `conductor/tracks/sonar_snyk_ci_20261208/runbook.md` (SonarCloud project/Quality Gate, GitHub App installation, Snyk account, and initial `SONAR_TOKEN`/`SNYK_TOKEN` setup)
- **Vulnerability disclosure policy:** `SECURITY.md`

---

## 2. GitHub Repository Rulesets

Open **Settings → Rules → Rulesets** and create two active rulesets.

### 2.1 `protect-main`

- **Target:** Default branch (`main`)
- **Enforcement:** `Active`
- **Bypass list:** Empty *(or Repository Admin for break-glass only — remove after emergency use)*

Enable these rules:

| Rule | Setting | Purpose |
| --- | --- | --- |
| **Restrict deletions** | Enabled | Prevents accidental or malicious deletion of `main`. |
| **Block force pushes** | Enabled | Preserves audit history and SonarCloud blame (`fetch-depth: 0`). |
| **Require a pull request before merging** | Enabled (`0` approvals while solo; set to `1+` and enable **Require review from Code Owners** once collaborators join) | Routes all changes through CI checks and review. |
| **Require status checks to pass** | Enabled + **Require branches to be up to date before merging** | Add exact checks: `CI Gate`, `SonarCloud Code Analysis`. |
| **Require signed commits** | Enabled | Prevents author spoofing on a public repository. |
| **Require linear history** | Enabled (Squash or Rebase merge) | Keeps reverts and history audits simple. |

> **Why `CI Gate` instead of `Build, Lint & Unit Tests`?**
> `android-check` is intentionally skipped on docs-only PRs. The always-run `ci-gate` job (`CI Gate`) in `.github/workflows/ci.yml` passes only when `docs-and-wiki` succeeds and `changes`/`android-check` either succeed or skip cleanly, so required checks never stall on docs-only PRs.

### 2.2 `protect-release-tags`

- **Target:** Tag pattern `v*`
- **Enforcement:** `Active`
- **Rules:** Enable **Restrict deletions** and **Block force pushes / updates** so published release tags are immutable.

### 2.3 Branch Hygiene

Open **Settings → General → Pull Requests** and enable **Automatically delete head branches**. Prune any stale merged `feat/*` / `fix/*` branches from `origin`.

---

## 3. GitHub Code Security & Analysis

Open **Settings → Code security** and enable all free public-repository protections:

1. **Dependency graph:** Enabled
2. **Dependabot alerts:** Enabled
3. **Dependabot security updates:** Enabled
4. **Secret scanning:** Enabled
5. **Push protection:** Enabled *(blocks accidental commits of `SONAR_TOKEN`, `SNYK_TOKEN`, signing credentials, or service-account keys)*
6. **Private vulnerability reporting:** Enabled *(backing endpoint for `SECURITY.md`)*

Once `feat/repo-security` is merged to `main`, the following in-repo automations activate automatically:

- **`.github/dependabot.yml`:** Weekly update PRs for `github-actions` (`chore(ci)`) and `gradle` (`chore(deps)`, minor/patch grouped under `gradle-minor-and-patch`).
- **`.github/workflows/codeql.yml`:** `CodeQL (GitHub Actions)` scanning `.github/workflows/**` on push/PR, manual dispatch, and weekly schedule (`cron: '17 3 * * 1'`).

---

## 4. GitHub Actions Repository Policy

Open **Settings → Actions → General**:

1. **Actions permissions:** Select **Allow `sai0nara`, and select non-`sai0nara`, actions and reusable workflows**; enable **Allow actions created by GitHub** and **Allow actions by Marketplace verified creators**; add explicit pattern:
   - `dorny/paths-filter@*`
2. **Fork pull request workflows from outside collaborators:** Select **Require approval for all outside collaborators** *(minimum: first-time contributors)*.
3. **Workflow permissions:**
   - Select **Read repository contents and packages permissions**.
   - Leave **Allow GitHub Actions to create and approve pull requests** **unchecked**.

---

## 5. Secrets, Release Signing & OAuth Lockdown

### 5.1 CI Secrets & Rotation

Under **Settings → Secrets and variables → Actions → Repository secrets**:

| Secret | Owner | Rotation cadence |
| --- | --- | --- |
| `SONAR_TOKEN` | SonarCloud scoped token | Every 90–180 days |
| `SNYK_TOKEN` | Snyk API token | Every 90–180 days |

See `conductor/tracks/sonar_snyk_ci_20261208/runbook.md` for initial creation steps.

### 5.2 Optional Android Release Signing

`app/build.gradle.kts` enables R8 minification, resource shrinking, and `isDebuggable = false` for `release`, and applies a signing config **only** when all four environment variables are set and the keystore file exists (never commit keystores or passwords):

Generate a dedicated release keystore locally (store in a password manager / encrypted backup):

```sh
keytool -genkeypair -v \
  -keystore health-journal-release.jks \
  -alias health-journal \
  -keyalg RSA -keysize 4096 -validity 10000
```

Set these environment variables in your local shell or release CI environment when building a signed release:

| Variable | Value |
| --- | --- |
| `SIGNING_KEYSTORE_PATH` | Path to `.jks` keystore (relative to repo root or absolute) |
| `SIGNING_STORE_PASSWORD` | Keystore password |
| `SIGNING_KEY_ALIAS` | Key alias (e.g., `health-journal`) |
| `SIGNING_KEY_PASSWORD` | Private key password |

*(CI `assembleDist` continues using debug signing with `isDebuggable = false` so PR builds require zero signing secrets.)*

### 5.3 Google Cloud Console OAuth Restriction

The `google_web_client_id` value in `app/src/main/res/values/strings.xml` (and `values-ru/strings.xml`) is a public identifier, not a secret. In **Google Cloud Console → APIs & Services → Credentials**:

1. Verify every Android OAuth client ID is restricted to package name **`com.example.healthjournal`**.
2. Add **only** your controlled debug/release keystore **SHA-1** certificate fingerprints.
3. Keep the OAuth consent screen restricted to intended scopes (`drive.appdata` only for Drive sync).

---

## 6. Local Developer Setup

### 6.1 Enable SSH Commit Signing

Required by the `protect-main` **Require signed commits** rule:

```sh
git config --global gpg.format ssh
git config --global user.signingkey ~/.ssh/id_ed25519.pub
git config --global commit.gpgsign true
```

Add `~/.ssh/id_ed25519.pub` in GitHub **Settings → SSH and GPG keys → New SSH key** with Key type set to **Signing Key**.

Verify locally:

```sh
git log -1 --show-signature
```

### 6.2 Pre-PR Verification Commands

Run these checks before opening a PR:

```sh
python3 wiki/test_lint.py
python3 wiki/hooks/test_hooks.py
python3 wiki/test_ci_workflow.py
python3 wiki/lint.py
```

And Android checks with JDK 25:

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home
./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDist
```

---

## 7. In-Repo Controls Reference

| Control | Owning File |
| --- | --- |
| Disclosure policy & public-ID clarification | `SECURITY.md` |
| Owner review requirements for sensitive paths | `.github/CODEOWNERS` |
| Automated dependency & action updates | `.github/dependabot.yml` |
| SHA-pinned CI actions, `persist-credentials: false`, `ci-gate`, Snyk/Sonar gates | `.github/workflows/ci.yml` |
| GitHub Actions workflow static analysis | `.github/workflows/codeql.yml` |
| Secret & keystore ignore rules | `.gitignore` |
| Maven repository hardening (`jitpack.io` removed) | `settings.gradle.kts` |
| Auto Backup disabled, cleartext blocked, storage permissions bounded | `app/src/main/AndroidManifest.xml` |
| HTTPS-only base config | `app/src/main/res/xml/network_security_config.xml` |
| Non-debuggable `dist`/`release`, R8/shrinking, env-backed signing, removed `security-crypto` | `app/build.gradle.kts` |
| Strip `Log.v` / `Log.d` from minified builds | `app/proguard-rules.pro` |
| Offline CI, `.snyk` expiry (`<= 90d`), and security contract tests | `wiki/test_ci_workflow.py` |

---

## 8. Post-Setup Verification Checklist

- [ ] `protect-main` ruleset is **Active** with `CI Gate` and `SonarCloud Code Analysis` required.
- [ ] `protect-release-tags` ruleset is **Active** on `v*`.
- [ ] **Automatically delete head branches** is enabled.
- [ ] Dependency graph, Dependabot alerts/security updates, Secret scanning, Push protection, and Private vulnerability reporting are all **Enabled**.
- [ ] Actions policy restricts allowed actions to GitHub-owned, verified creators, and `dorny/paths-filter@*`, with read-only default `GITHUB_TOKEN`.
- [ ] A direct force-push to `main` is rejected by GitHub.
- [ ] An unsigned commit pushed to a PR targeting `main` is blocked by the ruleset.
- [ ] A docs-only PR skips `android-check` and still passes `CI Gate`.
- [ ] A code/CI PR runs `Wiki & Docs Lint`, `Build, Lint & Unit Tests`, `SonarCloud Code Analysis`, `CodeQL (GitHub Actions)`, and `CI Gate` green.
- [ ] **Security → Code scanning** displays the `CodeQL` results for `/language:actions`.
- [ ] **Security → Advisories** allows opening a private report draft (confirm URL linked in `SECURITY.md`).
- [ ] **Insights → Dependency graph → Dependabot** lists `github-actions` and `gradle` update configs without errors.
- [ ] Rotate reminders set for `SONAR_TOKEN` and `SNYK_TOKEN` (90–180 days).
