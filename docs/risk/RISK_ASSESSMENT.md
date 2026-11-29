# Risk assessment

Likelihood/impact: H/M/L are my judgement, not measured. Owner = who must act.

| ID | Risk | L | I | Mitigation | Owner |
|---|---|---|---|---|---|
| R-1 | **Phone loss/Keystore loss = total data loss** (no cloud) | H | H | Backup nagging, recovery key, first-run backup prompt, clear wording, easy restore, warnings before reset | Product |
| R-2 | Merchants forget backup password and recovery key | M | H | Recovery key printable/shareable, forced confirmation, plain statement that it is unrecoverable | Product |
| R-3 | Financial calculation defect | M | H | Integer money, append-only ledger, DB triggers, property tests vs independent oracle, verifier at runtime | Eng |
| R-4 | Ambiguous business rules (OD-2..OD-9 and D-1..D-14) lead to wrong behaviour | H | M | Decisions list, owner sign-off before Stage C, no invented rules | Owner |
| R-5 | SQLCipher/Tink/Argon2 choices fail verification (licence, maintenance, size, 16 KB pages) | M | M | ADR "needs verification" gates; fallbacks listed | Eng |
| R-6 | OEM battery managers kill reminders (common on low-end devices) | H | M | WorkManager, in-app "reminders may be late" guidance, daily collection screen as primary surface | Eng |
| R-7 | Arabic PDF shaping/number direction wrong on some devices | M | M | Device test matrix, embedded font, PDF text-extraction tests | Eng |
| R-8 | Google Play policy conflicts with manual receipt subscriptions; Play unavailable in some markets | M | H | Verify policy early (OD-24); keep APK distribution path; design payment flow flexible | Owner |
| R-9 | Offline license bypass (clock, patched APK) | H | L-M | Accept; rollback guard; short validity; do not over-invest | Owner |
| R-10 | License private key leak | L | H | KMS/HSM, rotation, minimal blast radius | Eng |
| R-11 | Receipt images contain PII on the license server | M | M | Retention limits, access control, encryption at rest, privacy text | Owner/Eng |
| R-12 | Over-engineering and scope growth (this is a large prompt) | H | M | Stage gates, minimal modules/deps, defer BUSINESS tier, no sync | PM |
| R-13 | No build/test capability in the assistant's sandbox | H | M | CI-first (Stage D), claims cite CI runs only; owner access to CI minutes | Eng |
| R-14 | Low-end devices (2 GB RAM, Android 8): slowness, OOM on backup/PDF | M | M | Streaming, bounded memory, paging, benchmarks on real low-end phone | Eng |
| R-15 | Wrong WhatsApp number/country code format sends reminder to wrong person | M | M | Show number before sending, per-country normalisation rules, never auto-send | Eng |
| R-16 | Merchant tampers with records (employee/dispute) and relies on "audit" as proof | M | M | Honest wording; chain limits; statements carry reference and totals digest | Product |
| R-17 | Dialect/terminology misunderstood (Yemen vs Egypt vs Gulf) | M | M | Native review, user testing, configurable templates | Product |
| R-18 | Time/date issues (device clock changes, time zones, day boundary) | M | M | `entry_date` vs `created_at` separation, tests | Eng |
| R-19 | Signing-key loss prevents app updates | L | H | Offline backups of keystore, documented custody | Owner |
| R-20 | Restore replaces good data with older backup by mistake | M | H | Summary and confirmation, `previous/` retention, dates shown prominently | Eng |
| R-21 | Legacy PWA deleted: loss of reference | L | L | Head SHA recorded (`2eeb7ed`), restorable from closed PR; knowledge captured in LEGACY_DISCOVERY | Eng |

## Top three to watch
R-1/R-2 (data loss), R-3 (money correctness), R-8 (distribution and payment policy).
