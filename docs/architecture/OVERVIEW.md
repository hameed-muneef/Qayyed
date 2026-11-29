# Architecture overview (developer view)

Written from the code at the time of writing. The design documents next to this file hold the reasons and the options that were rejected. Where code and a design document disagree, the code is what ships; please fix the document.

## Modules and dependencies
```
app  ──►  core:database  ──►  core:backup
 │              │
 ├──────────────┴──►  core:domain
 └──►  core:export
```
- `core:domain`: money (`Minor`), ledger math, `License` verifier, `PinLockout`, `CollectionReminders`, `FxEstimate`, `StatementPeriod`, phone normalisation. No Android classes.
- `core:backup`: `.qyb` writer and reader (`Qyb`), PBKDF2 and AES-GCM helpers (`Crypto`), recovery key encoding, bounded reads, disk-full detection.
- `core:database`: Room entities and DAOs, `LedgerRepository`, `AuditChain`, `BackupService` (export and verified restore into a staging database), `DatabaseSwap`, key wrapping (`Encryption`). SQLCipher via `net.zetetic:sqlcipher-android`.
- `core:export`: CSV and xlsx statements. The PDF is drawn in `app/data/StatementPdf.kt` with the Tajawal font.
- `app`: `QayyidApp` (process-wide holders), `MainActivity` (route stack, lock screen), Compose screens, `Store` (snapshot and write helpers), reminders, licence manager, biometric unlock.

## Data flow (normal use)
1. Screen calls a `Store` or repository method on `Dispatchers.IO` (the `io {}` helper in `MainActivity`).
2. The repository writes inside a Room transaction: ledger row, allocations of payments to the oldest open debts, reference counter, audit row (hash chained to the previous one).
3. The app rebuilds an in-memory `Snapshot` (all parties and entries) and the screens read balances, aging and the collection list from it. If the refresh fails after a successful write, the write result is still reported.
4. Cancelling an entry adds a `REVERSAL` entry. Nothing is edited or deleted.

## Database encryption
A random 256-bit key is generated once, wrapped by a non-exportable Android Keystore AES-GCM key and stored in no-backup storage. SQLCipher uses that key. The PIN is not involved in encryption: it is a screen lock (`PinLockout` gives the wait times after wrong tries). `allowBackup` is false, so Android cloud backup never copies the database. A wrapped key that cannot be opened (for example after a device change) means the data cannot be read: the user's own `.qyb` backup is the recovery path.

## Backup and restore
- Export: `BackupService.export` writes JSON lines of every table, `Qyb` encrypts them in 64 KiB AES-256-GCM chunks. Header JSON holds the PBKDF2-HMAC-SHA256 parameters (600,000 iterations by default) and the data key wrapped twice: once by the password, once by the recovery key (32 random bytes shown as 11 groups of 5 base32 characters plus a 2-byte check). Chunk AAD binds the header hash, a counter and a last-chunk flag, so edits, reordering and truncation fail. No key from the phone is used, so a backup restores on another phone.
- Restore: the file is read with size limits, decrypted and loaded into a **staging** database, checked (row counts, per-account balances, audit head hash, a SHA-256 over the content), summarised to the user, and only then swapped in by `DatabaseSwap`. The old database files stay as `previous-*` for a grace period (proposed 7 days) and are put back if any step fails.
- The user picks where the file goes through the system file picker. The app never uploads it.

## Licence (Pro) flow
1. The owner runs `tools/issuer` on their own computer. It holds the ES256 (ECDSA P-256) private key, encrypted at rest, and signs tokens.
2. A token is `base64url(header).base64url(payload).base64url(signature)` with a key id, a licence id, a device id, plan, not-before, expiry, grace seconds and a sequence number.
3. The customer sends their device id (SHA-256 based, derived from ANDROID_ID) and pastes the token in the app. `License.verify` is a pure function with time passed in: signature, kid, device, dates, clock rollback.
4. The app holds public keys only (`LicenseManager`, `kid → X.509 key`). With no key configured every token is rejected and the free plan applies. The Free plan never blocks reading, existing customers' payments, backup, restore or CSV.
5. No network is used at any step.

## Reminders
`Reminders` sets one inexact alarm for the next 09:00 local time (no exact-alarm permission). `ReminderReceiver` looks at the books and posts one notification naming customers with an open debt. `BootReceiver` re-arms the alarm after reboot and app update. Needs POST_NOTIFICATIONS on Android 13+.

## Permissions (manifest)
`POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED`. Fingerprint uses androidx.biometric, which may add `USE_BIOMETRIC` in the merged manifest (check the built APK). No INTERNET, storage, contacts, location or camera permission.

## Build and CI
Gradle 8.9 wrapper, JDK 17, compileSdk and targetSdk 35, minSdk 26. Release builds use R8 and resource shrinking; `proguard-rules.pro` keeps the SQLCipher classes (without it the encrypted database fails to open in release only).

`.github/workflows/ci.yml` jobs:
- **build**: JVM unit tests for all modules, lint, debug APK, unsigned release APK and AAB.
- **instrumented**: emulator (API 30) runs the encrypted database tests and a release smoke (throwaway-signed R8 build installs, starts and opens the database).
- **secret-scan**: gitleaks over the full history.
- **issuer-docker**: builds the issuer image, checks it refuses to start exposed without a login, issues a token with a throwaway key and checks the app verifier accepts it.

## Known limits
See `docs/product/KNOWN_GAPS.md`. Not verified by this overview: anything on a real phone, and the Play-signed device id behaviour.
