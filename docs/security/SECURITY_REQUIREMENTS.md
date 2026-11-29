# Security and privacy requirements

Status: requirements and design intent; **no control below is implemented or verified yet.** The dedicated audit (`SECURITY_AUDIT_REPORT.md`) is a Stage I deliverable and must not be written before there is something to audit.

## 1. Assets and threats
Assets: ledger and party data (names, phones, balances), attachments (invoice photos), backups, PIN, license token, installation id. Realistic threats: lost/stolen/shared phone, curious family or staff with the unlocked phone, malicious or leaky other apps, file extraction from a locked device, tampering by the merchant or employee to hide entries, forged licenses, receipt/PII leakage on the license server, supply-chain compromise of dependencies, mistakes in sharing (wrong WhatsApp contact). Out of scope: fully compromised/rooted device with debugger access (documented limit), state-level adversaries.

## 2. Requirements
| ID | Requirement | Prompt ref |
|---|---|---|
| SR-1 | App lock: PIN, optional biometric, configurable auto-lock, throttling after failures, safe session handling (lock on background per setting, screen hidden in recents, `FLAG_SECURE` on sensitive screens by default, setting to allow screenshots) | 10 |
| SR-1a | PIN length: 6 digits by default, 4 digits allowed (owner decision D-8). Setup screen explains that 6 is safer. Throttling applies to both. | 10 |
| SR-2 | PIN never stored in plaintext; not used as an encryption key; salted slow hash + Keystore pepper; constant-time comparison (ADR-005) | 10 |
| SR-3 | Encrypted financial database; random key wrapped by Android Keystore; no hardcoded secrets (ADR-004/005) | 10 |
| SR-4 | Documented consequences of Keystore key loss/device replacement: DB unreadable on key loss (factory reset, some OS upgrades/OEM bugs, restore of app data to another device); only encrypted backups recover; app detects "key invalid" and routes to restore with clear message | 10 |
| SR-5 | No financial data or PII in logs, crash reports, analytics, notification text on lock screen (default hides amounts), clipboard, or screenshots of recents | 10 |
| SR-6 | Minimal permissions: none required at install. `POST_NOTIFICATIONS` requested in context (API 33+); `INTERNET` only for the license client; `CAMERA` not requested (use system camera intent/photo picker); no storage permissions (SAF, photo picker); no contacts permission in v1 (OD: contact picker could be optional later) | 10 |
| SR-7 | Audit trail for creation, modification, reversal, archiving, security actions, backup/restore events, with old and new values; hash-chained; limits documented, never described as "immutable" against a rooted device | 10 |
| SR-8 | File security: `FileProvider` with narrow paths and temporary grants; never expose DB files; internal files in no-backup storage; exports deleted after share; validate imported backups completely; no path traversal from file names inside containers | 10 |
| SR-9 | Backups: authenticated encryption, KDF, recovery, never store password, restore validates fully before replacing (BACKUP_AND_RESTORE_DESIGN) | 11 |
| SR-10 | Android components: `exported=false` by default; only launcher activity exported; no custom URL schemes in v1; intents from other apps (share into app) not accepted in v1; `allowBackup=false`; `usesCleartextTraffic=false`; network security config pinned to approved hosts (certificate pinning policy to decide, with rotation plan) | 18 |
| SR-11 | Network: default app sends no financial information. Only approved destinations: license service (staging/production). Verified by traffic capture in the audit, with the list of destinations documented | 18 |
| SR-12 | Dependencies: minimal; every library justified in an ADR; automated vulnerability scanning and licence checks in CI; pinned versions; dependency verification enabled | 19 |
| SR-13 | Release hygiene: no signing keys/passwords/tokens in repo; R8; debuggable false; no debug logging in release; secret scanning in CI | 19 |
| SR-14 | Privacy: no accounts, no analytics SDKs, no advertising IDs; privacy text states precisely what leaves the device (device id hash, activation key, app version, sent to the license server only when activating or renewing) **only after verification** | 18 |
| SR-15 | Sharing safety: WhatsApp/Share intents never auto-send; merchant sees recipient number and message before leaving the app | 13 |
| SR-16 | Attachments encrypted at rest (key derived from the DB key via HKDF context separation), downscaled, stored without EXIF location | 10 |

## 3. Known honest limitations (to appear in user-facing and audit docs)
- Android Keystore protects key extraction, not use by a process that already runs as the app on a rooted device.
- With the phone unlocked and the app unlocked, data is visible. PIN stops casual access only.
- Local audit chain can be rebuilt by a party holding the DB key.
- Offline licensing is honest-user enforcement.
- Screenshots and shared PDFs leave our control once shared.

## 4. Verification plan
Static (lint, dependency and secret scans), unit/instrumented tests for each SR, manifest review, `adb`-level checks for exported components and backup flags, traffic capture (proxy and `tcpdump`) with and without license flows, forensic check that DB and attachments are unreadable without the key, log scraping tests for sensitive strings, penetration-style tests for backup parser (fuzzing).
