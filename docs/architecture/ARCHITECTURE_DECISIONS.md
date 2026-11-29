# Architecture decision records

Status values: **Proposed** (my recommendation, owner not yet reviewed), **Needs verification** (depends on a fact I have not checked), **Decided** (fixed by the master prompt). No ADR below is "Accepted" until the owner reviews this branch.

## ADR-001 Native Android, Kotlin, Compose, Material 3 customised: Decided
From the prompt. Material 3 is used as a component base with our own tokens (colour, type, shape); no stock M3 look.

## ADR-002 Few Gradle modules, strict layering: Proposed
Modules: `app`, `core:domain` (JVM-only), `core:data`, `core:security`, `core:backup`, `core:export`, `core:design`, `core:common`. Features as packages first. Why: prompt asks for strict separation but also no over-engineering; JVM-only domain gives fast tests; many micro-modules slow builds on modest CI/dev machines.

## ADR-003 Money as `Long` minor units; domain `Money(amount, currency)`: Proposed
No `Double`/`Float`/`BigDecimal` in persistence or arithmetic. Parsing/formatting at the edges only. Overflow guarded by `Math.addExact` and a documented ceiling.

## ADR-004 Encrypted DB: Room on SQLCipher via `SupportOpenHelperFactory`: Needs verification (OD-18)
Reason: mature, widely used with Room. To verify before acceptance: current maintenance and release status, licence (community edition BSD-style?), support for current Android versions and 16 KB page sizes, APK size impact, behaviour with WAL, and that Room's schema export/migration tests work with it. Alternatives if it fails: no encryption on the DB with only Android file-based encryption (rejected: prompt requires encrypted DB), or encrypting at the logical level (rejected: loses queries). Passphrase = random 32 bytes (see ADR-005).

## ADR-005 Key hierarchy and what the PIN protects: Proposed
- `DB key`: 32 random bytes generated on first launch, stored **wrapped** by an AES-256-GCM key in Android Keystore (hardware-backed/StrongBox when available; not user-auth-bound). Unwrapped into memory when the DB opens; never logged, never in backups.
- **PIN is not a key and not used to derive the DB key** (prompt). PIN protects the *app UI* (a lock screen gate) and sensitive actions. Consequence: the DB is protected at rest by the Keystore key (defends against file extraction from a non-rooted/ locked device, backups, forensic copies of the file without the key), while the PIN defends against someone using the unlocked phone. We **do not claim** the PIN encrypts data.
- Why not PIN-derived DB key: forgotten PIN = total loss; background reminders could not read the DB; weak PIN entropy gives little real protection offline. Revisit if owner prefers stronger-at-rest posture [OPEN].
- PIN verification (as built): salted PBKDF2-HMAC-SHA256, 100,000 iterations, constant-time compare. Argon2id is not used. **The Keystore HMAC "pepper" in the first proposal is NOT built** (Prefs.kt says "Not done yet"); a copied hash is therefore not bound to the device. Do not claim it.
- Throttling (as built, `PinLockout`): 5 wrong tries, then a wait of 30 s that doubles with each further wrong try, capped at 15 minutes. The wait is counted on `SystemClock.elapsedRealtime`, paired with a boot id (`Settings.Global.BOOT_COUNT`). After a reboot, or if the reading goes backwards, the full wait starts again, so rebooting never shortens it. **There is no wall-clock fallback**: the wall clock is never read, so changing the phone's date does not help. The counters are plain preference values; they are **not** HMAC-authenticated (the first proposal said they would be). They are no defence against a rooted attacker.
- Biometrics (as built): `BiometricPrompt` with `BIOMETRIC_STRONG`, **no CryptoObject and no Keystore-bound key** (the owner decided not to change key storage). A fingerprint only unlocks the lock screen, like entering the PIN. It cannot decrypt anything and does not protect the data if the app lock is bypassed. A PIN must exist first; the PIN always works as the fallback.
- Lost database key (as built): a database key is created only when no database file exists. If the database exists and the key file is missing or unreadable, no new key is made; the app explains it and offers (a) restore from a backup, which brings in a new key together with the data, the old files kept as `previous-*` for the grace period, or (b) "start over" after a typed confirmation, which moves the old database and key aside as `unreadable-*` and never deletes them. A passing Keystore fault (provider error) is shown as "try again" and never deletes or replaces the wrap key. Owner decisions recorded: never create a key over an existing database; start over only with typed confirmation and nothing deleted; the swap handles the key file as a companion of the database files.

## ADR-006 Backup crypto envelope: Needs verification (OD-16, OD-17)
Recommended: random 256-bit data key per backup; wrapped twice (user password via Argon2id/PBKDF2, and a generated recovery key); body encrypted with a vetted **streaming AEAD** (AES-256-GCM with chunked nonces, e.g. Google Tink's streaming AEAD) rather than hand-written crypto; header authenticated as associated data. Verify: Tink maintenance and size, Argon2 library choice. Full spec in BACKUP_AND_RESTORE_DESIGN.

## ADR-007 Backup content is a logical export, not the raw DB file: Proposed
The raw SQLCipher file is encrypted with a device-bound key, so it would not restore on another device. A versioned logical export (rows as canonical records plus attachments) is portable, lets old backup versions be read by version-specific readers, and restores into a **new** database that is fully validated before replacing the old one.

## ADR-008 Audit log: hash chain, append-only triggers: Proposed
Each record's hash = SHA-256(previous hash || canonical record). Detects accidental or casual tampering and truncation when the head hash is also recorded in backups/statements. **Does not** prevent tampering by a rooted device with the DB key (could rebuild the chain); stated plainly in docs and UI wording ("سجل التعديلات", not "غير قابل للتغيير").

## ADR-009 Cached balances only if proven necessary: Proposed
Start with derived SUMs and the right indexes; add `account_balance` only if the 100,000-entry benchmark misses the dashboard target. If added, it is updated in the same transaction and checked by `LedgerVerifier`.

## ADR-010 Statement/receipt PDFs via `android.graphics.pdf.PdfDocument` with embedded Arabic font: Needs verification
Platform API, no dependency; Arabic shaping and bidi come from the platform text stack. Must be verified on devices for shaping, number direction and pagination of long statements. Alternative: render Compose to bitmap (heavier, not selectable text).

## ADR-011 Excel via a small in-house OOXML writer: Proposed
Apache POI is too heavy and troublesome on Android. A minimal `.xlsx` (zip of XML parts: workbook, one sheet per currency, shared strings optional, RTL sheet view, number formats) is small. Compatibility to be verified by opening outputs in LibreOffice/Excel in CI. Alternative: CSV only (rejected, prompt asks Excel).

## ADR-012 Reminders with WorkManager, not exact alarms: Proposed
Daily periodic worker (plus on-change one-time work) posts notifications; avoids `SCHEDULE_EXACT_ALARM`. Accepts OS and OEM delays; user is told reminders may arrive late on aggressive battery managers.

## ADR-013 Licence: ES256 (ECDSA P-256) signed token, public key embedded: Proposed
P-256 is available through the platform `Signature` API on all supported API levels without a library; Ed25519 needs API 33 or a library. Format: compact JWS-like token. Details in LICENSING_DESIGN. Updated after the owner fixed the one-time device-bound key model: the key is a voucher, the server returns the signed token, and the device id is a hash of ANDROID_ID (unverified, see LICENSING_DESIGN section 3).

## ADR-014 Dependency injection: manual constructor injection (container in `app`) to start: Proposed
Hilt would be standard but adds KSP/Dagger build cost; the graph is small. Re-evaluate if ViewModel/WorkManager wiring grows. [OPEN: owner/engineering preference]

## ADR-015 Single-activity Compose navigation, bottom bar of 5, max depth 3: Proposed
See SCREEN_SPECS.

## ADR-016 Android Auto Backup and device transfer disabled: Proposed
`allowBackup=false` and explicit data-extraction exclusions: the only backups are the merchant's encrypted ones.

## ADR-017 Observability: none that leaves the device: Proposed
No analytics SDK, no crash reporter in v1 (OD-26). Local, non-sensitive diagnostic log shareable by the merchant on request (no amounts, names or phones).
