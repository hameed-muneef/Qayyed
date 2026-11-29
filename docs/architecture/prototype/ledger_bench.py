"""Design check (not app code): timing of the main dashboard queries on 10,000 parties / 100,000 entries in plain SQLite on the
author's sandbox (1 vCPU). NOT representative of Android phones, SQLCipher or Room; only shows the schema/indexes are not pathological."""
import sqlite3, random, uuid, time, pathlib
c = sqlite3.connect(':memory:'); c.isolation_level = None
c.executescript((pathlib.Path(__file__).parent / 'ledger_prototype.sql').read_text())
for code in ('YER', 'SAR', 'USD'): c.execute("INSERT INTO currency VALUES (?,2,1)", (code,))
r = random.Random(1); c.execute("BEGIN")
parties = [f'p{i}' for i in range(10000)]
for i, p in enumerate(parties): c.execute("INSERT INTO party VALUES (?,?,1,0,NULL)", (p, f'عميل {i}'))
c.execute("DROP TRIGGER reversal_rules"); c.execute("DROP TRIGGER alloc_rules")  # bulk load only; rules were validated separately
for n in range(100000):
    p = r.choice(parties); cur = r.choice(('YER', 'SAR', 'USD')); a = r.randint(100, 10**7); d = r.random() < .6
    c.execute("INSERT INTO ledger_entry VALUES (?,?,?,?,?,?,?,?,?,?,?,?,NULL,NULL,'o')", (str(uuid.uuid4()), f'E{n}', 'DEBT' if d else 'PAYMENT', p, 'RECEIVABLE', cur, a, a if d else -a, f'2026-{r.randint(1,11):02d}-{r.randint(1,28):02d}', f'2026-{r.randint(11,12):02d}-{r.randint(1,28):02d}' if d else None, None, n))
c.execute("COMMIT")
def t(name, sql, args=()):
    s = time.perf_counter(); rows = c.execute(sql, args).fetchall(); ms = (time.perf_counter() - s) * 1000; print(f'{ms:8.1f} ms  {name}  ({len(rows)} rows)')
t('dashboard totals per side/currency (SUM of positive account balances)', "SELECT side,currency,SUM(CASE WHEN b>0 THEN b ELSE 0 END),SUM(CASE WHEN b<0 THEN -b ELSE 0 END) FROM (SELECT side,currency,party_id,SUM(effect_minor) b FROM ledger_entry GROUP BY 1,2,3) GROUP BY 1,2")
t('one party statement lines', "SELECT * FROM ledger_entry WHERE party_id='p77' AND side='RECEIVABLE' AND currency='YER' ORDER BY entry_date,rowid")
t('due today / overdue debts (no allocations in this dataset)', "SELECT id FROM ledger_entry WHERE type='DEBT' AND due_date<='2026-11-29'")
t('recent 20 transactions', "SELECT * FROM ledger_entry ORDER BY entry_date DESC, rowid DESC LIMIT 20")
t('name contains search', "SELECT id FROM party WHERE name LIKE '%عميل 99%' LIMIT 50")
print(c.execute("EXPLAIN QUERY PLAN SELECT * FROM ledger_entry WHERE party_id='p77' AND side='RECEIVABLE' AND currency='YER' ORDER BY entry_date,rowid").fetchall())
print(c.execute("EXPLAIN QUERY PLAN SELECT * FROM ledger_entry ORDER BY entry_date DESC, rowid DESC LIMIT 20").fetchall())
