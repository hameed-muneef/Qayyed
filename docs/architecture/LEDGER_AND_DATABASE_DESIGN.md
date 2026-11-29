# Financial ledger and database design

Status: **design proposal, not implemented, not tested.** Rules marked [ASSUMPTION]/[OPEN] depend on OPEN_DECISIONS.md. Financial correctness outranks every other concern (prompt section 9).

## 1. Principles
1. **Append-only ledger.** Money-bearing rows are never updated or deleted. Corrections are new rows that point to what they correct.
2. **Integer minor units** (`INTEGER` in SQLite, `Long` in Kotlin). Amount > 0 always; direction is expressed by entry type. Overflow: Long holds 9.2e18 minor units; amounts are capped by the domain at 10^13 minor units (documented, tested).
3. **Balances are derived.** `balance(account) = SUM(effect_minor)`. A cached table may exist but must equal the derived value and is verifiable (section 6).
4. **Original currency preserved** on every entry; no exchange rate ever touches a stored entry.
5. **Atomicity:** one use case = one Room `@Transaction` containing entry rows, allocation rows, cache updates, audit rows.
6. **Reconstructable:** deleting every cache table and recomputing from `ledger_entry` + `payment_allocation` yields identical results (tested).

## 2. Concepts
- **Party**: a person/business. Flags `is_customer`, `is_supplier` (at least one true); both allowed. Archived, never deleted.
- **Account** = (party, side, currency). `side` is `RECEIVABLE` (they owe the merchant; customer relationship) or `PAYABLE` (the merchant owes them; supplier relationship). A party with both roles has independent accounts; they are **never auto-netted** (OD-29). A party can have several currencies, each its own account.
- **Entry types** (same types on both sides):
  - `DEBT`: obligation increases (RECEIVABLE: customer takes goods on credit; PAYABLE: merchant buys on credit). `effect = +amount`.
  - `PAYMENT`: obligation decreases (customer pays; merchant pays supplier). `effect = -amount`.
  - `REVERSAL`: cancels exactly one earlier entry; `effect = -(effect of the reversed entry)`; same party/side/currency/amount.
  - `ADJUSTMENT`: reserved for write-offs/discounts, **not used in v1** (OD-7).
- **Allocation**: links a `PAYMENT` to a `DEBT` for a stated amount.

## 3. Schema (logical; SQLite types; Room entities map 1:1)
```
business(id=1 PK CHECK(id=1), name, phone, country, logo_ref, install_id, created_at)
currency(code PK, name_ar, minor_exponent, display_decimals, enabled, sort_order)  -- minor_exponent = 2 for all currencies (D-1); display_decimals may differ per currency later without changing stored values (D-2)
rate_context(id PK, name)                              -- market-specific rate contexts (OD-8)
party(id TEXT PK /*UUID*/, name, name_search, phone, phone_norm, notes,
      is_customer, is_supplier, archived_at NULL, created_at, updated_at,
      CHECK(is_customer=1 OR is_supplier=1))
ledger_entry(
  id TEXT PK /*UUID v4*/, reference TEXT UNIQUE NOT NULL,
  type TEXT CHECK(type IN ('DEBT','PAYMENT','REVERSAL','ADJUSTMENT')),
  party_id FK, side TEXT CHECK(side IN ('RECEIVABLE','PAYABLE')),
  currency FK, amount_minor INTEGER CHECK(amount_minor > 0),
  effect_minor INTEGER NOT NULL,                        -- signed, immutable
  entry_date TEXT /*ISO local date chosen by merchant*/, due_date TEXT NULL,
  description TEXT NULL, created_at INTEGER /*UTC ms, system*/,
  reverses_entry_id TEXT NULL UNIQUE FK,                -- at most one reversal per entry
  correction_of_id TEXT NULL FK,                        -- replacement entry points at the reversed one
  conversion_id TEXT NULL FK, actor TEXT NOT NULL,
  CHECK((type='DEBT' AND effect_minor= amount_minor) OR
        (type='PAYMENT' AND effect_minor=-amount_minor) OR
        (type='REVERSAL' AND reverses_entry_id IS NOT NULL AND ABS(effect_minor)=amount_minor) OR
        (type='ADJUSTMENT')))
payment_allocation(id TEXT PK, payment_entry_id FK, debt_entry_id FK,
  amount_minor CHECK(>0), created_at, voided_at NULL, voided_reason NULL)
conversion(id PK, reference UNIQUE, original_currency, original_minor,
  account_currency, account_minor, rate_num INTEGER, rate_den INTEGER,
  rate_date, rate_context_id NULL, created_at)          -- see 8
attachment(id PK, owner_type, owner_id, file_ref, mime, size_bytes, sha256, created_at)
reminder(id PK, party_id NULL, entry_id NULL, kind CHECK IN('DUE','OVERDUE','CUSTOM'),
  fire_at, message NULL, status CHECK IN('PENDING','FIRED','CANCELLED'), created_at)
statement(id PK, reference UNIQUE, party_id, side, period_start, period_end, generated_at, digest)
statement_total(statement_id, currency, opening_minor, closing_minor, PRIMARY KEY(statement_id,currency))
license(id PK, token TEXT, plan, kid, issued_at, not_before, expires_at, grace_until, verified_at, status)
backup_meta(id PK, kind CHECK IN('EXPORT','RESTORE'), at, app_version, schema_version, size_bytes, sha256, result)
reference_counter(kind PK, next_value)
audit_log(seq INTEGER PK AUTOINCREMENT, id TEXT UNIQUE, at, actor, action,
  entity_type, entity_id, before_json NULL, after_json NULL, prev_hash BLOB, hash BLOB)
account_balance(party_id, side, currency, balance_minor, entry_count, PRIMARY KEY(party_id,side,currency))  -- cache, section 6
```
Room does not declare triggers or `CHECK` on all constraints directly; they are created in `RoomDatabase.Callback`/migrations with `execSQL` and covered by tests.

## 4. Database-enforced invariants (triggers, in addition to domain checks)
- `BEFORE UPDATE`/`BEFORE DELETE` on `ledger_entry`: `RAISE(ABORT)` for any change to financial columns; no deletes at all. (Description/due date edits go through a narrow, audited path: **[OPEN OD-5]**; if the owner decides entries are fully immutable, these columns also lock.)
- `BEFORE INSERT` on `REVERSAL`: the reversed entry exists, is not itself a reversal, same party/side/currency/amount, and `effect_minor = -original.effect`.
- `BEFORE INSERT` on `payment_allocation`: payment is `PAYMENT`, debt is `DEBT`, same party/side/currency, neither reversed, and active allocated sums stay within `amount_minor` of both the payment and the debt.
- `audit_log`: no `UPDATE`/`DELETE`.
- `PRAGMA foreign_keys=ON` always; `ON DELETE RESTRICT` everywhere.
Triggers protect against app bugs, not against a rooted device with the key (see SECURITY_REQUIREMENTS).

## 5. Derived quantities (definitions to be tested against independent expected results)
For an account:
- `balance = SUM(effect_minor)`. Positive means obligation outstanding (customer owes / merchant owes). Negative means credit in the counterpart's favour (OD-6).
- Active debt = `DEBT` with no `REVERSAL` row pointing at it. Active payment likewise.
- `allocated(debt) = SUM(active allocations)`; `outstanding(debt) = amount - allocated`.
- `unallocated(payment) = amount - SUM(active allocations)`.
- **Identity (must always hold):** `balance = SUM(outstanding of active debts) - SUM(unallocated of active payments)`.
- **Overdue debt:** active `DEBT`, `due_date < today`, `outstanding > 0`. **Due today:** `due_date = today`, `outstanding > 0`. (Replaces legacy rule that guessed from net balance.)
- **Statement:** opening = SUM(effect) with `entry_date < period_start`; closing = opening + SUM(effect) in period; per currency, never combined.

## 6. Cached balances
`account_balance` is updated in the same transaction as the entry. A `LedgerVerifier` recomputes from `ledger_entry` and compares; run (a) in tests after every property-test step, (b) in the background after app start (cheap with indexes), (c) before backup export and after restore. Mismatch = the app shows a non-blocking "needs check" state, derived values win, cache is rebuilt, event audited. Whether the cache is needed at all will be decided by the 100,000-entry benchmark (ADR-009); the dashboard needs SUMs grouped by side and currency, which an index can serve.

## 7. Operations (use cases)
| Use case | Writes (one transaction) |
|---|---|
| RecordDebt | entry(DEBT), reference counter, balance cache, audit, optional attachment rows, optional reminder rows |
| RecordPayment(allocations?) | entry(PAYMENT), allocations (explicit; UI suggests oldest due first, merchant confirms; may be none = unallocated), counter, cache, audit |
| AllocateExistingPayment | allocation rows only (for unallocated credit), audit |
| ReverseEntry(reason) | REVERSAL entry; if reversing a PAYMENT: void its active allocations; if reversing a DEBT with active allocations: **refused** until those allocations are voided (UI explains) [ASSUMPTION]; cache; audit |
| CorrectEntry | ReverseEntry + new entry with `correction_of_id`; atomic |
| Undo (within window) | ReverseEntry with reason "undo" |
| ArchiveParty | `archived_at`, audit; allowed with nonzero balance? **[OPEN]** (proposal: allowed, party stays in reports, hidden from pickers) |
| GenerateStatement | statement + totals rows, audit |
Each returns a typed `Result` (success or an explicit domain error such as `AmountNotPositive`, `CurrencyDisabled`, `AllocationExceedsPayment`, `AlreadyReversed`); no exceptions for expected failures.

## 8. Currency conversion (design only; OD-8)
No automatic conversion anywhere. If a payment in USD settles a YER debt, the ledger entry is in the **account** currency (YER) with `conversion_id` pointing to a `conversion` row preserving original amount and currency, rate (as integer ratio, no float), rate date, market context and a reference. Totals are never summed across currencies. Rates are per-context because the Yemeni rial does not have one rate across markets. v1 builds the schema and domain rules; screens wait for the owner's workflow.

## 9. References and identifiers
UUID v4 `id` on every record. `reference` format per OD-4 from `reference_counter`, allocated inside the same transaction (no gaps guaranteed? Gaps are allowed after rollback is impossible because the counter is in the same transaction; gaps only arise from reversals, which have their own sequence). After restore, counters come from the backup so references stay unique.

## 10. Time
`created_at`: UTC ms from the system clock (monotonic ordering inside one transaction by `rowid`). `entry_date` and `due_date`: merchant-visible calendar dates (ISO). Dates are canonical ISO `yyyy-MM-dd`: the domain does not re-validate per call, the persistence layer (LedgerRepository) enforces it on every write. Device clock changes can reorder `created_at`; statements order by `(entry_date, rowid)`. Backdating policy: OD-5.

## 11. Indexes and pagination
`ledger_entry(party_id, side, currency, entry_date, rowid)`, `ledger_entry(type, due_date) WHERE type='DEBT'`, `ledger_entry(entry_date)`, unique `reference`, `ledger_entry(reverses_entry_id)` unique; `payment_allocation(payment_entry_id)`, `(debt_entry_id)`; `party(name_search)`, `party(phone_norm)`; `audit_log(entity_type, entity_id)`. Lists use keyset pagination (Paging 3), never OFFSET. Search: normalise Arabic (remove tashkeel/tatweel, unify alef/yaa/taa marbuta, digits) into `name_search`; prefix/contains `LIKE` first; FTS5 only if the 10,000-party benchmark misses its target. **Query plans must be checked with `EXPLAIN QUERY PLAN` in tests.**

## 12. Migrations
Room versioned schema exported to `schemas/`; every migration has an instrumented test from each earlier version, runs after an automatic pre-migration safety copy of the encrypted DB file (in no-backup storage), and never drops ledger columns in v1.

## 13. Not verified
Everything in this document is unexecuted design. First verification is the pure-Kotlin domain test suite (Stage D) and the Room/SQLite constraint tests (instrumented, CI).

## 14. Prototype results (actually executed, 2026-11-29)
Files: `prototype/ledger_prototype.sql`, `prototype/ledger_prototype_test.py`, `prototype/ledger_bench.py`. Environment: Python 3 + SQLite 3.37.2 in the assistant sandbox. **This validates rule logic only. It is not Room, not SQLCipher, not Android, and the Kotlin implementation does not exist yet.**
- Negative cases pass (all rejected by the database): update/delete of entries, zero amount, wrong sign for type, missing FK, party without a role, allocation larger than payment or debt, cross-currency allocation, editing/deleting allocations (only voiding allowed), update/delete of audit rows, reversal with active allocations, double reversal.
- Model-based test: 20 seeds x 400 steps = 8,000 random operations (debts, payments with allocations, late allocation, voiding, reversals of debts and payments, three currencies, a party with both roles). After **every** step the SQL-derived balances, outstanding per debt and unallocated per payment were compared with an independent plain-Python oracle, and the identity `balance = outstanding debts - unallocated payments` held. Result: all passed. Not covered: reversing a reversal (blocked by trigger but not asserted), `ADJUSTMENT`, conversions, time/day-boundary logic, concurrency.
- Audit hash chain (Python model of ADR-008): altered and removed records are detected; **truncating the tail is not detected** without an externally stored head hash. Hence the head hash must be recorded in backups and statements (done in the backup manifest design).
- Timing on 10,000 parties and 100,000 entries, one sandbox CPU, plain SQLite: dashboard totals (grouped SUM over all entries) about 93 ms; one party's statement lines 0.2 ms using `ix_entry_acct`; recent 20 transactions 0.2 ms once `ix_entry_date` was added (without it the plan was a scan plus temp sort); name `LIKE '%..%'` search 1 ms; overdue list over 30k rows about 25 ms. Phones are slower than this sandbox by an unmeasured factor, so the grouped SUM is a likely candidate for the cached `account_balance` table (ADR-009). To be re-measured on a low-end Android device.

## Owner decisions applied (Telegram 32693977)
- Max 2 decimals for all currencies, stored as integer minor units (exponent 2). Display hides `.00`. Per-currency display precision is a later setting and never changes stored values (D-1, D-2).
- Editable after posting: note and entry date, each edit writing an audit record (old value, new value, time) (D-3). Entry date edit changes only the merchant-visible date, never `created_at`; statements and balances as of a date must be recomputed from the current dates, and the audit trail keeps the old one.
- Not editable after posting: amount, currency, party (and direction). Correct by reversal, then a new entry (D-4). The prototype already enforces this for financial columns. The prototype does not yet cover date/note edit audit; that is a Stage D test.
