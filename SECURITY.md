# Security Policy

## Supported Versions

Only the latest release on the `main` branch receives security updates.

| Version | Supported |
| --- | --- |
| Latest on `main` | Yes |
| Older commits / tags | No |

## Reporting a Vulnerability

Please **do not** report security vulnerabilities through public GitHub Issues, discussions, or pull requests.

Report vulnerabilities privately using GitHub **Private Vulnerability Reporting**:

- https://github.com/sai0nara/health-journal/security/advisories/new

Include as much detail as possible to help reproduce and triage the issue:

- Affected component or file path
- Steps to reproduce or proof of concept
- Potential impact (e.g., data exposure, auth bypass, supply-chain risk)
- Suggested fix or mitigation, if available

## Scope

In scope for security reports:

- Android application code (`app/src/main/`)
- Local Room database and file storage handling
- Google Drive `appDataFolder` sync and OAuth integration (`auth/`, `sync/`)
- AES-256 encrypted full backup and restore (`export/`)
- GitHub Actions CI workflows and supply-chain configuration (`.github/`, Gradle config)

### Public Identifiers vs. Secrets

The Google OAuth Web Client ID configured in `app/src/main/res/values/strings.xml` (`google_web_client_id`) is a public OAuth identifier, **not** a secret. Access is constrained in Google Cloud Console by the Android package name and signing certificate SHA-1 fingerprint.

Signing keystores, CI tokens (`SONAR_TOKEN`, `SNYK_TOKEN`), and service-account credentials are secrets and must never be committed to this repository.

## Response Targets

- **Initial acknowledgement:** within 72 hours
- **Triage and severity assessment:** within 7 days
- **Fix / advisory target (High & Critical):** within 30 days

We appreciate responsible disclosure and will coordinate credit if desired once a fix is released.
