# Backup and restore design

Status: proposal; cryptographic primitives and libraries need verification (ADR-006, OD-16, OD-17, OD-18). Nothing implemented or tested. Backup is a core feature (prompt section 11): no accounts, no sync, so the backup is the only protection against phone loss.

## 1. Goals
Manual encrypted export; integrity verified; restore on the same or a different device; versioned and compatibility-checked; saved anywhere the merchant chooses through the Storage Access Framework (device, USB/OTG, SD card, a cloud provider that exposes a document provider); **never automatic upload**; never destroys existing data if import fails.

## 2. File format `.qyb` (QAYYID backup), version 1 (draft)
```
magic        8 bytes   "QYDBKUP\x01"
header_len   4 bytes
header       canonical JSON (UTF-8), authenticated as AEAD associated data:
             { format_version, created_at (UTC), app_version, db_schema_version,
               backup_id (random UUID), kdf:{alg,params,salt}, wraps:[{type:"password"|"recovery", nonce, wrapped_key}],
               cipher:{alg,chunk_size}, content_digest_alg }
body         streaming AEAD ciphertext of a container stream (see 3)
```
No merchant name, counts or any business data in the clear header. The password is never stored; recovery key is never stored.

## 3. Container content (inside the encrypted stream)
1. `manifest.json`: schema/version, table list with row counts, SHA-256 of each part, **per-account ledger balances and entry counts** (for independent verification after restore), audit-chain head hash, counters, license token **excluded** (licences are bound to an install id, see LICENSING_DESIGN).
2. `data/<table>.ndjson` canonical records, one per line, tables in dependency order (business, currency, rate_context, party, conversion, ledger_entry, payment_allocation, reminder, statement(+totals), audit_log, reference_counter, attachment metadata). Excluded: license, backup_meta (local history), PIN data, Keystore-derived material.
3. `attachments/<id>` raw attachment bytes (streamed, not loaded into memory).

## 4. Encryption (recommended design)
- Random 256-bit **data key** per backup.
- Owner requirement (D-14): a backup restores on a new phone and never depends on a key held only on the old phone, so no Keystore or device-bound key is ever used to protect backup content; only the password wrap and the recovery-key wrap below can open it. Two key-wraps: (a) **password**: KEK = KDF(password, salt) with Argon2id (memory/iterations tuned for low-end phones, params in header) or PBKDF2-HMAC-SHA256 >= 600,000 iterations if Argon2 library rejected; (b) **recovery key**: 256-bit random shown once as grouped characters with checksum, KEK = HKDF(recovery key). Either unlocks.
- Body: streaming AEAD (AES-256-GCM, 64 KiB chunks, per-chunk nonce derived from counter and last-chunk flag so truncation and reordering are detected), header bound as associated data. Use a maintained library; no custom primitives.
- Wrong password = authentication failure of the wrap, reported as "كلمة السر غير صحيحة" without distinguishing from corruption beyond what is safe.
- Password strength: minimum length and a warning for common passwords [numbers not invented; owner to confirm policy]. A merchant who loses both password and recovery key **cannot** recover the backup; the UI says so before first backup.

## 5. Backup procedure
1. Pre-check: free space estimate; DB not mid-migration.
2. Take a consistent read snapshot (single read transaction) and stream tables into the container while computing digests; stream attachments.
3. Write to the SAF `OutputStream`; flush and close; then **re-open and verify**: read header, authenticate all chunks, recompute digests, compare against the manifest (verification pass, no full restore). Only then record `backup_meta` result `SUCCESS` and show "تم التحقق".
4. Failure at any step: partial file reported and, if the provider permits, deleted; clear Arabic message with reason (space, permission, cancelled, I/O).
Heavy work runs in a WorkManager foreground-capable worker with progress; memory bounded by chunk size.

## 6. Restore procedure (safe by construction)
1. Pick file (SAF). Validate magic, version, size sanity. Refuse files claiming a newer `format_version` than supported ("حدّث التطبيق"). Older versions go through version-specific readers.
2. Ask password or recovery key. Derive/unwrap; authenticate header+body progressively.
3. **Restore into a new, separate, encrypted database** (fresh DB key). Apply triggers/constraints exactly as in production; any violation aborts.
4. Validate: manifest counts and digests match; every FK resolves; `LedgerVerifier` recomputes all account balances and compares with the manifest values; audit chain verifies end to end and head hash equals manifest; attachments present and hashes match.
5. Show a summary (business name, date, counts, balances per currency) for confirmation, including a warning that it **replaces** current data.
6. **Swap**: close current DB; atomically rename (old -> `previous/`, new -> active); open and run quick verification; on any failure roll back the rename. Keep `previous/` for a grace period (proposed 7 days or until next successful backup) so a mistaken restore is recoverable, then securely delete. Record `backup_meta` RESTORE and an audit event in the new DB.
7. After restore: device id is derived from the phone, so a restore on a new phone is not licensed (no automatic transfer, LICENSING_DESIGN section 3); a restore on the same phone keeps the license; reminders rescheduled; the merchant is prompted to set a PIN again [PIN data is not in backups: OPEN whether it should be].
Interrupted restore (kill, power loss) at any point before step 6 leaves the old DB untouched; during 6 the rename is performed so recovery on next start checks for both states (tested by fault injection).

## 7. Compatibility rules
`format_version` is independent of the DB `schema_version`. Each app release declares the oldest backup version it can read; the project keeps a corpus of historic backups in test resources and every release restores all of them (tests below).

## 8. Android specifics
SAF `ACTION_CREATE_DOCUMENT` / `ACTION_OPEN_DOCUMENT`, no storage permissions. Suggested file name `QAYYID-backup-YYYY-MM-DD.qyb` (no business name). Files produced for sharing elsewhere (PDF/Excel) go through `FileProvider` with temporary read grants, never internal DB paths.

## 9. Tests required (from prompt, plus mine)
Corrupted byte at start/middle/end; truncated file; wrong password; wrong recovery key; incomplete backup; old format versions; newer format; 100 MB+ attachments (memory stays bounded); cross-device (restore a backup created under a different Keystore key); interrupted restore at each step; low storage; backup verification detects deliberately flipped chunk; ledger mismatch injection; 100,000-entry dataset time and memory.

## 10. Honest limits
A backup protects against loss, not against a merchant who shares the password. A backup taken after the device was compromised preserves the compromised data. Audit chain inside backups is tamper-evident only against casual edits.

## 11. Implementation status (stage "backup")
Implemented and tested in CI: `core:backup` (the `.qyb` container) and `BackupService` / `DatabaseSwap` in `core:database`.
- KDF: **PBKDF2-HMAC-SHA256, own implementation, 600,000 iterations by default** (stored in the header). Argon2id is not used (OD-16 closed with the fallback: no extra native library). Tests use 1,000 iterations.
- Key model: random data key, wrapped twice (password, 32-byte recovery key shown as 11 groups of 5 base32 characters with a 2-byte typo check). No key of the phone is in or needed by the file. Restore uses the new phone's own database key.
- Content: one JSON line per row, then a manifest line (row counts, SHA-256 of all earlier bytes, balances per account, audit head hash). Restore loads into an empty staging database WITHOUT triggers, checks everything (counts, digest, ledger rules, balances equal to entries and allocations, audit chain, head hash), and only then installs the triggers. Any failure: the staging database is thrown away and the current data is untouched.
- Swap: `DatabaseSwap` moves the current database files to `previous-*`, puts the staged one in place, and rolls back on failure. Wiring to screens is not done.
- NOT done: attachments (no attachment table exists yet); the PIN is deliberately not in the backup (new phone = new PIN); the snapshot is built in memory (fine for thousands of entries, not tested for very large data); file picker / share UI; reminders; verified only on emulator API 30 and Robolectric.
