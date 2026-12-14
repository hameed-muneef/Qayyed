#!/usr/bin/env python3
"""Builds the old-schema database files the upgrade tests open.

Each file is made from the schema Room itself exported at that version (core/database/schemas/.../N.json): the same
CREATE TABLE and CREATE INDEX statements the released build created on a merchant's phone, with `PRAGMA user_version`
set to N. Nothing here comes from the current code, which is the point: the test must open a file that looks like a real
old install, not one this code produced.

The rows are fixed and small: one shop, one currency, one customer, one debt, one payment on it, and (from v2) one
hand-placed allocation. v7 also carries a shared box and one day already handed to it, because the 7 -> 8 step adds a
column to that box and must not lose either. Run from the repository root, all versions or only the ones named:

    python3 ci/make-old-db-assets.py
    python3 ci/make-old-db-assets.py 7
"""
import json
import os
import re
import sqlite3

SCHEMAS = "core/database/schemas/app.qayyid.database.QayyidDatabase"
DB_SOURCE = "core/database/src/main/kotlin/app/qayyid/database/QayyidDatabase.kt"
OUT = "core/database/src/androidTest/assets/old"
T = 1_764_000_000_000  # a fixed instant, so the files are byte-stable

SEEDS = {
    1: [
        "INSERT INTO business(id, name, country, created_at) VALUES(1, 'Shop', 'YE', %d)" % T,
        "INSERT INTO currency(code, minor_exponent, display_decimals, enabled) VALUES('YER', 0, 0, 1)",
        "INSERT INTO party(id, name, phone, is_customer, is_supplier, created_at, archived_at) VALUES('p1', 'Salem', NULL, 1, 0, %d, NULL)" % T,
        "INSERT INTO ledger_entry(id, reference, type, party_id, side, currency, amount_minor, effect_minor, entry_date, due_date, description, created_at, reverses_entry_id, correction_of_id, actor) VALUES('d1', 'D-1', 'DEBT', 'p1', 'RECEIVABLE', 'YER', 8000000, 8000000, '2026-11-25', NULL, NULL, %d, NULL, NULL, 'merchant')" % T,
        "INSERT INTO ledger_entry(id, reference, type, party_id, side, currency, amount_minor, effect_minor, entry_date, due_date, description, created_at, reverses_entry_id, correction_of_id, actor) VALUES('y1', 'P-1', 'PAYMENT', 'p1', 'RECEIVABLE', 'YER', 2000000, -2000000, '2026-11-28', NULL, NULL, %d, NULL, NULL, 'merchant')" % T,
        # A stored spread, written by the version 1 writer: the 1 -> 2 migration must void it and call it automatic.
        "INSERT INTO payment_allocation(id, payment_entry_id, debt_entry_id, amount_minor, created_at, voided_at) VALUES('a1', 'y1', 'd1', 2000000, %d, NULL)" % T,
    ],
    2: [
        "INSERT INTO business(id, name, country, created_at) VALUES(1, 'Shop', 'YE', %d)" % T,
        "INSERT INTO currency(code, minor_exponent, display_decimals, enabled) VALUES('YER', 0, 0, 1)",
        "INSERT INTO party(id, name, phone, is_customer, is_supplier, created_at, archived_at) VALUES('p1', 'Salem', NULL, 1, 0, %d, NULL)" % T,
        "INSERT INTO ledger_entry(id, reference, type, party_id, side, currency, amount_minor, effect_minor, entry_date, due_date, description, created_at, reverses_entry_id, correction_of_id, actor) VALUES('d1', 'D-1', 'DEBT', 'p1', 'RECEIVABLE', 'YER', 8000000, 8000000, '2026-11-25', NULL, NULL, %d, NULL, NULL, 'merchant')" % T,
        "INSERT INTO ledger_entry(id, reference, type, party_id, side, currency, amount_minor, effect_minor, entry_date, due_date, description, created_at, reverses_entry_id, correction_of_id, actor) VALUES('y1', 'P-1', 'PAYMENT', 'p1', 'RECEIVABLE', 'YER', 2000000, -2000000, '2026-11-28', NULL, NULL, %d, NULL, NULL, 'merchant')" % T,
        # Placed by hand in version 2: it must survive every later upgrade untouched.
        "INSERT INTO payment_allocation(id, payment_entry_id, debt_entry_id, amount_minor, created_at, voided_at, origin) VALUES('a1', 'y1', 'd1', 2000000, %d, NULL, 'manual')" % T,
    ],
    3: [
        "INSERT INTO business(id, name, country, created_at, default_currency, fx_base) VALUES(1, 'Shop', 'YE', %d, '', '')" % T,
        "INSERT INTO currency(code, minor_exponent, display_decimals, enabled) VALUES('YER', 0, 0, 1)",
        "INSERT INTO party(id, name, phone, is_customer, is_supplier, created_at, archived_at) VALUES('p1', 'Salem', NULL, 1, 0, %d, NULL)" % T,
        "INSERT INTO ledger_entry(id, reference, type, party_id, side, currency, amount_minor, effect_minor, entry_date, due_date, description, created_at, reverses_entry_id, correction_of_id, actor) VALUES('d1', 'D-1', 'DEBT', 'p1', 'RECEIVABLE', 'YER', 8000000, 8000000, '2026-11-25', NULL, NULL, %d, NULL, NULL, 'merchant')" % T,
        "INSERT INTO ledger_entry(id, reference, type, party_id, side, currency, amount_minor, effect_minor, entry_date, due_date, description, created_at, reverses_entry_id, correction_of_id, actor) VALUES('y1', 'P-1', 'PAYMENT', 'p1', 'RECEIVABLE', 'YER', 2000000, -2000000, '2026-11-28', NULL, NULL, %d, NULL, NULL, 'merchant')" % T,
        "INSERT INTO payment_allocation(id, payment_entry_id, debt_entry_id, amount_minor, created_at, voided_at, origin) VALUES('a1', 'y1', 'd1', 2000000, %d, NULL, 'manual')" % T,
        "INSERT INTO audit_log(at, actor, action, entity_type, entity_id, before_json, after_json, prev_hash, hash) VALUES(%d, 'merchant', 'party.create', 'party', 'p1', NULL, NULL, x'00', x'01')" % T,
    ],
    # The release build before this one: a book with a shared box, a day it already handed to that box, and the ledger rows.
    # The 7 -> 8 step adds box.created_here and nothing else, so this file is what proves the book still opens and still holds
    # its box, its handed-off day and its money.
    7: [
        "INSERT INTO business(id, name, country, created_at, default_currency, fx_base) VALUES(1, 'Shop', 'YE', %d, '', '')" % T,
        "INSERT INTO currency(code, minor_exponent, display_decimals, enabled) VALUES('YER', 0, 0, 1)",
        "INSERT INTO party(id, name, phone, is_customer, is_supplier, created_at, archived_at) VALUES('p1', 'Salem', NULL, 1, 0, %d, NULL)" % T,
        "INSERT INTO ledger_entry(id, reference, type, party_id, side, currency, amount_minor, effect_minor, entry_date, due_date, description, created_at, reverses_entry_id, correction_of_id, actor, purpose) VALUES('d1', 'D-1', 'DEBT', 'p1', 'RECEIVABLE', 'YER', 8000000, 8000000, '2026-11-25', NULL, NULL, %d, NULL, NULL, 'merchant', '')" % T,
        "INSERT INTO ledger_entry(id, reference, type, party_id, side, currency, amount_minor, effect_minor, entry_date, due_date, description, created_at, reverses_entry_id, correction_of_id, actor, purpose) VALUES('y1', 'P-1', 'PAYMENT', 'p1', 'RECEIVABLE', 'YER', 2000000, -2000000, '2026-11-28', NULL, NULL, %d, NULL, NULL, 'merchant', '')" % T,
        "INSERT INTO payment_allocation(id, payment_entry_id, debt_entry_id, amount_minor, created_at, voided_at, origin) VALUES('a1', 'y1', 'd1', 2000000, %d, NULL, 'manual')" % T,
        "INSERT INTO audit_log(at, actor, action, entity_type, entity_id, before_json, after_json, reason, prev_hash, hash) VALUES(%d, 'merchant', 'party.create', 'party', 'p1', NULL, NULL, NULL, x'00', x'01')" % T,
        "INSERT INTO box(id, name, created_at) VALUES('b1', 'Box', %d)" % T,
        "INSERT INTO box_sent_day(box_id, day) VALUES('b1', '2026-11-29')",
    ],
}


def triggers() -> list:
    """The append-only and shape triggers the released builds installed on create, read from the app's own list.

    They belong in the asset: without them the migration would run against a file that accepts anything, and a migration
    that only works because the rules are missing is exactly the failure this test exists to catch.
    """
    text = open(DB_SOURCE).read()
    start = text.index("val TRIGGERS")
    end = text.index("\n        )", start)
    found = [a or b for a, b in re.findall(r'"""(.*?)"""|"([^"]*)"', text[start:end], re.S)]
    out = [x for x in found if x.strip().upper().startswith("CREATE TRIGGER")]
    assert len(out) == 9, "expected 9 triggers in QayyidDatabase.TRIGGERS, found %d" % len(out)
    return out


def build(version: int) -> None:
    schema = json.load(open(os.path.join(SCHEMAS, "%d.json" % version)))["database"]
    assert schema["version"] == version
    path = os.path.join(OUT, "v%d.db" % version)
    if os.path.exists(path):
        os.remove(path)
    con = sqlite3.connect(path)
    cur = con.cursor()
    for entity in schema["entities"]:
        cur.execute(entity["createSql"].replace("${TABLE_NAME}", entity["tableName"]))
        for index in entity.get("indices", []):
            cur.execute(index["createSql"].replace("${TABLE_NAME}", entity["tableName"]))
    for view in schema.get("views", []):
        cur.execute(view["createSql"].replace("${VIEW_NAME}", view["viewName"]))
    for statement in SEEDS[version]:
        cur.execute(statement)
    for statement in triggers():
        cur.execute(statement)
    cur.execute("PRAGMA user_version = %d" % version)
    con.commit()
    # What Room would find: no room_master_table. The app writes the identity itself after the migrations run, which is
    # exactly the state a file from an old install is in.
    tables = [r[0] for r in cur.execute("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name")]
    assert "room_master_table" not in tables, tables
    trigs = [r[0] for r in cur.execute("SELECT name FROM sqlite_master WHERE type='trigger' ORDER BY name")]
    assert len(trigs) == 9, trigs
    rows = cur.execute("SELECT count(*) FROM ledger_entry").fetchone()[0]
    assert rows == 2, rows
    con.close()
    print("wrote %s (%d tables, %d triggers, user_version %d)" % (path, len(tables), len(trigs), version))


if __name__ == "__main__":
    import sys
    wanted = [int(a) for a in sys.argv[1:]] or sorted(SEEDS)
    for v in wanted:
        build(v)
