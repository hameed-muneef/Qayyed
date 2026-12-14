# Old database files for the upgrade tests

`v1.db`, `v2.db`, `v3.db` and `v7.db` are database files as the released builds of those versions left them on a merchant's
phone.

They are not produced by the current code. Each file is built from the schema Room itself exported at that version
(`core/database/schemas/app.qayyid.database.QayyidDatabase/<version>.json`): the same `CREATE TABLE` and `CREATE INDEX`
statements, the same append-only and shape triggers those builds installed on create (taken from
`QayyidDatabase.TRIGGERS`), `PRAGMA user_version` set to that version, and a small fixed book in it: one shop, one
currency, one customer, one debt, one payment on it, and an allocation. `v7.db` also holds a shared box and one day the
book had already handed to that box.

They are in the clear because a file committed to git cannot be encrypted with a key only a device holds. The device test
rekeys each one with its own passphrase before opening it, so the upgrade runs on an encrypted file through the same
factory the app uses.

Regenerate with:

    python3 ci/make-old-db-assets.py          # all of them
    python3 ci/make-old-db-assets.py 7        # only the ones named

What each file is meant to prove:

| file | the case |
| --- | --- |
| `v1.db` | the stored FIFO spread of version 1 is voided and named automatic on the way to 2 |
| `v2.db` | a spread placed by hand in version 2 survives every later upgrade untouched |
| `v3.db` | the audit trail and every amount survive; the purpose column arrives empty |
| `v7.db` | the last release before this one opens: its ledger rows, its box and its handed-off day survive, `created_here` reads 0 for a box that existed before the column, and `box_sent_day` keeps its row |
