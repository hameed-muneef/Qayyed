-- DESIGN PROTOTYPE (not app code). Executes the ledger rules from LEDGER_AND_DATABASE_DESIGN.md in plain SQLite.
-- Not SQLCipher, not Room. Validates rule logic only.
PRAGMA foreign_keys=ON;
CREATE TABLE currency(code TEXT PRIMARY KEY, minor_exponent INTEGER NOT NULL, enabled INTEGER NOT NULL DEFAULT 1);
CREATE TABLE party(id TEXT PRIMARY KEY, name TEXT NOT NULL, is_customer INTEGER NOT NULL, is_supplier INTEGER NOT NULL,
  archived_at INTEGER, CHECK(is_customer=1 OR is_supplier=1));
CREATE TABLE reference_counter(kind TEXT PRIMARY KEY, next_value INTEGER NOT NULL);
CREATE TABLE ledger_entry(
  id TEXT PRIMARY KEY, reference TEXT NOT NULL UNIQUE,
  type TEXT NOT NULL CHECK(type IN ('DEBT','PAYMENT','REVERSAL','ADJUSTMENT')),
  party_id TEXT NOT NULL REFERENCES party(id) ON DELETE RESTRICT,
  side TEXT NOT NULL CHECK(side IN ('RECEIVABLE','PAYABLE')),
  currency TEXT NOT NULL REFERENCES currency(code) ON DELETE RESTRICT,
  amount_minor INTEGER NOT NULL CHECK(amount_minor > 0),
  effect_minor INTEGER NOT NULL,
  entry_date TEXT NOT NULL, due_date TEXT, description TEXT, created_at INTEGER NOT NULL,
  reverses_entry_id TEXT UNIQUE REFERENCES ledger_entry(id) ON DELETE RESTRICT,
  correction_of_id TEXT REFERENCES ledger_entry(id) ON DELETE RESTRICT,
  actor TEXT NOT NULL,
  CHECK((type='DEBT' AND effect_minor=amount_minor) OR (type='PAYMENT' AND effect_minor=-amount_minor)
     OR (type='REVERSAL' AND reverses_entry_id IS NOT NULL AND ABS(effect_minor)=amount_minor) OR type='ADJUSTMENT'));
CREATE TABLE payment_allocation(id TEXT PRIMARY KEY,
  payment_entry_id TEXT NOT NULL REFERENCES ledger_entry(id) ON DELETE RESTRICT,
  debt_entry_id TEXT NOT NULL REFERENCES ledger_entry(id) ON DELETE RESTRICT,
  amount_minor INTEGER NOT NULL CHECK(amount_minor>0), created_at INTEGER NOT NULL, voided_at INTEGER);
CREATE TABLE audit_log(seq INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER NOT NULL, actor TEXT NOT NULL, action TEXT NOT NULL,
  entity_type TEXT NOT NULL, entity_id TEXT NOT NULL, before_json TEXT, after_json TEXT, prev_hash BLOB NOT NULL, hash BLOB NOT NULL);
CREATE INDEX ix_entry_acct ON ledger_entry(party_id, side, currency, entry_date);
CREATE INDEX ix_entry_due ON ledger_entry(type, due_date) WHERE type='DEBT';
CREATE INDEX ix_entry_date ON ledger_entry(entry_date);
CREATE INDEX ix_alloc_pay ON payment_allocation(payment_entry_id);
CREATE INDEX ix_alloc_debt ON payment_allocation(debt_entry_id);

CREATE TRIGGER entry_no_update BEFORE UPDATE ON ledger_entry BEGIN SELECT RAISE(ABORT,'ledger_entry is append-only'); END;
CREATE TRIGGER entry_no_delete BEFORE DELETE ON ledger_entry BEGIN SELECT RAISE(ABORT,'ledger_entry is append-only'); END;
CREATE TRIGGER audit_no_update BEFORE UPDATE ON audit_log BEGIN SELECT RAISE(ABORT,'audit_log is append-only'); END;
CREATE TRIGGER audit_no_delete BEFORE DELETE ON audit_log BEGIN SELECT RAISE(ABORT,'audit_log is append-only'); END;
CREATE TRIGGER alloc_no_delete BEFORE DELETE ON payment_allocation BEGIN SELECT RAISE(ABORT,'allocations are voided, not deleted'); END;
CREATE TRIGGER alloc_only_void BEFORE UPDATE ON payment_allocation
 WHEN NEW.id<>OLD.id OR NEW.payment_entry_id<>OLD.payment_entry_id OR NEW.debt_entry_id<>OLD.debt_entry_id
   OR NEW.amount_minor<>OLD.amount_minor OR NEW.created_at<>OLD.created_at OR OLD.voided_at IS NOT NULL
 BEGIN SELECT RAISE(ABORT,'only voiding an active allocation is allowed'); END;

CREATE TRIGGER reversal_rules BEFORE INSERT ON ledger_entry WHEN NEW.type='REVERSAL'
BEGIN
  SELECT RAISE(ABORT,'reversal target missing or is itself a reversal') WHERE NOT EXISTS
    (SELECT 1 FROM ledger_entry o WHERE o.id=NEW.reverses_entry_id AND o.type IN ('DEBT','PAYMENT'));
  SELECT RAISE(ABORT,'reversal must mirror party/side/currency/amount/effect') WHERE NOT EXISTS
    (SELECT 1 FROM ledger_entry o WHERE o.id=NEW.reverses_entry_id AND o.party_id=NEW.party_id AND o.side=NEW.side
       AND o.currency=NEW.currency AND o.amount_minor=NEW.amount_minor AND o.effect_minor=-NEW.effect_minor);
  SELECT RAISE(ABORT,'cannot reverse a debt that still has active allocations; void them first') WHERE EXISTS
    (SELECT 1 FROM payment_allocation a WHERE a.debt_entry_id=NEW.reverses_entry_id AND a.voided_at IS NULL);
  SELECT RAISE(ABORT,'cannot reverse a payment that still has active allocations; void them first') WHERE EXISTS
    (SELECT 1 FROM payment_allocation a WHERE a.payment_entry_id=NEW.reverses_entry_id AND a.voided_at IS NULL);
END;
CREATE TRIGGER alloc_rules BEFORE INSERT ON payment_allocation
BEGIN
  SELECT RAISE(ABORT,'allocation needs a PAYMENT and a DEBT of same party/side/currency') WHERE NOT EXISTS
    (SELECT 1 FROM ledger_entry p JOIN ledger_entry d ON d.id=NEW.debt_entry_id
      WHERE p.id=NEW.payment_entry_id AND p.type='PAYMENT' AND d.type='DEBT'
        AND p.party_id=d.party_id AND p.side=d.side AND p.currency=d.currency);
  SELECT RAISE(ABORT,'payment or debt already reversed') WHERE EXISTS
    (SELECT 1 FROM ledger_entry r WHERE r.reverses_entry_id IN (NEW.payment_entry_id, NEW.debt_entry_id));
  SELECT RAISE(ABORT,'allocation exceeds payment amount') WHERE
    (SELECT COALESCE(SUM(amount_minor),0) FROM payment_allocation WHERE payment_entry_id=NEW.payment_entry_id AND voided_at IS NULL)
    + NEW.amount_minor > (SELECT amount_minor FROM ledger_entry WHERE id=NEW.payment_entry_id);
  SELECT RAISE(ABORT,'allocation exceeds debt amount') WHERE
    (SELECT COALESCE(SUM(amount_minor),0) FROM payment_allocation WHERE debt_entry_id=NEW.debt_entry_id AND voided_at IS NULL)
    + NEW.amount_minor > (SELECT amount_minor FROM ledger_entry WHERE id=NEW.debt_entry_id);
END;

-- Derived views (definitions from section 5)
CREATE VIEW v_balance AS SELECT party_id, side, currency, SUM(effect_minor) AS balance_minor FROM ledger_entry GROUP BY 1,2,3;
CREATE VIEW v_active_entry AS SELECT e.* FROM ledger_entry e WHERE e.type IN ('DEBT','PAYMENT')
  AND NOT EXISTS (SELECT 1 FROM ledger_entry r WHERE r.reverses_entry_id=e.id);
CREATE VIEW v_debt_open AS SELECT e.id, e.party_id, e.side, e.currency, e.due_date,
  e.amount_minor - COALESCE((SELECT SUM(a.amount_minor) FROM payment_allocation a WHERE a.debt_entry_id=e.id AND a.voided_at IS NULL),0) AS outstanding_minor
  FROM v_active_entry e WHERE e.type='DEBT';
CREATE VIEW v_payment_unalloc AS SELECT e.id, e.party_id, e.side, e.currency,
  e.amount_minor - COALESCE((SELECT SUM(a.amount_minor) FROM payment_allocation a WHERE a.payment_entry_id=e.id AND a.voided_at IS NULL),0) AS unallocated_minor
  FROM v_active_entry e WHERE e.type='PAYMENT';
CREATE VIEW v_identity AS SELECT k.party_id, k.side, k.currency, k.balance_minor,
  COALESCE((SELECT SUM(outstanding_minor) FROM v_debt_open d WHERE d.party_id=k.party_id AND d.side=k.side AND d.currency=k.currency),0)
 -COALESCE((SELECT SUM(unallocated_minor) FROM v_payment_unalloc p WHERE p.party_id=k.party_id AND p.side=k.side AND p.currency=k.currency),0) AS rebuilt_minor
 FROM v_balance k;
