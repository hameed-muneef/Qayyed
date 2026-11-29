"""Design-validation script (not app code). Runs random ledger operations against ledger_prototype.sql and compares every
step with an independent in-memory oracle written separately (plain Python ints). Also checks that forbidden operations are rejected.
Usage: python3 ledger_prototype_test.py [steps] [seeds]"""
import sqlite3, random, uuid, hashlib, json, sys, pathlib
SQL = (pathlib.Path(__file__).parent / 'ledger_prototype.sql').read_text()
CUR = ['YER', 'SAR', 'USD']
def fresh():
    c = sqlite3.connect(':memory:'); c.isolation_level = None; c.executescript(SQL)
    for code in CUR: c.execute("INSERT INTO currency VALUES (?,2,1)", (code,))
    c.execute("INSERT INTO party VALUES ('p1','A',1,1,NULL)"); c.execute("INSERT INTO party VALUES ('p2','B',1,0,NULL)"); c.execute("INSERT INTO party VALUES ('p3','C',0,1,NULL)")
    c.execute("INSERT INTO reference_counter VALUES ('E',1)")
    return c
class Oracle:  # independent model: no SQL, no shared code
    def __init__(s): s.e = {}; s.al = []; s.rev = {}
    def bal(s):
        out = {}
        for i, x in s.e.items():
            k = (x['p'], x['s'], x['c']); out[k] = out.get(k, 0) + x['eff']
        return out
    def alloc_sum(s, key, eid): return sum(a['amt'] for a in s.al if a['on'] and a[key] == eid)
    def active(s, i): return s.e[i]['t'] in ('DEBT', 'PAYMENT') and i not in s.rev
    def outstanding(s): return {i: x['amt'] - s.alloc_sum('d', i) for i, x in s.e.items() if x['t'] == 'DEBT' and s.active(i)}
    def unalloc(s): return {i: x['amt'] - s.alloc_sum('p', i) for i, x in s.e.items() if x['t'] == 'PAYMENT' and s.active(i)}
def ins(c, o, t, p, side, cur, amt, eff, rev=None, due=None):
    eid = str(uuid.uuid4()); n = c.execute("SELECT next_value FROM reference_counter WHERE kind='E'").fetchone()[0]
    c.execute("BEGIN")
    try:
        c.execute("INSERT INTO ledger_entry VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)", (eid, f'E-{n:06d}', t, p, side, cur, amt, eff, '2026-11-29', due, None, n, rev, None, 'owner'))
        c.execute("UPDATE reference_counter SET next_value=next_value+1 WHERE kind='E'"); c.execute("COMMIT")
    except Exception: c.execute("ROLLBACK"); raise
    o.e[eid] = dict(t=t, p=p, s=side, c=cur, amt=amt, eff=eff)
    if rev: o.rev[rev] = eid
    return eid
def check(c, o, ctx):
    got = {(p, s, cu): b for p, s, cu, b in c.execute("SELECT party_id,side,currency,balance_minor FROM v_balance")}
    exp = o.bal(); assert got == exp, (ctx, 'balance', got, exp)
    for p, s, cu, bal, rebuilt in c.execute("SELECT * FROM v_identity"): assert bal == rebuilt, (ctx, 'identity', p, s, cu, bal, rebuilt)
    for i, out in c.execute("SELECT id,outstanding_minor FROM v_debt_open"): assert o.outstanding()[i] == out, (ctx, 'outstanding')
    assert {i for (i,) in c.execute("SELECT id FROM v_debt_open")} == set(o.outstanding()), (ctx, 'open set')
    for i, u in c.execute("SELECT id,unallocated_minor FROM v_payment_unalloc"): assert o.unalloc()[i] == u, (ctx, 'unalloc')
    for i, out in o.outstanding().items(): assert 0 <= out <= o.e[i]['amt']
    for i, u in o.unalloc().items(): assert 0 <= u <= o.e[i]['amt']
def must_fail(c, sql, args=()):
    try: c.execute(sql, args)
    except sqlite3.DatabaseError: return
    raise AssertionError('should have failed: ' + sql[:60])
def run(seed, steps):
    r = random.Random(seed); c = fresh(); o = Oracle(); refused = 0
    for n in range(steps):
        p = r.choice(['p1', 'p2', 'p3']); side = 'PAYABLE' if p == 'p3' else r.choice(['RECEIVABLE', 'PAYABLE'] if p == 'p1' else ['RECEIVABLE']); cur = r.choice(CUR)
        op = r.choice(['debt', 'debt', 'pay', 'pay', 'revpay', 'revdebt', 'void', 'alloc'])
        if op == 'debt':
            a = r.randint(1, 10**9); ins(c, o, 'DEBT', p, side, cur, a, a, due=f'2026-12-{r.randint(1,28):02d}')
        elif op == 'pay':
            a = r.randint(1, 10**9); pid = ins(c, o, 'PAYMENT', p, side, cur, a, -a); left = a
            for d, out in sorted(o.outstanding().items()):
                x = o.e[d]
                if (x['p'], x['s'], x['c']) == (p, side, cur) and left and out and r.random() < .8:
                    amt = min(left, out, r.randint(1, out)); aid = str(uuid.uuid4())
                    c.execute("INSERT INTO payment_allocation VALUES (?,?,?,?,?,NULL)", (aid, pid, d, amt, n)); o.al.append(dict(id=aid, p=pid, d=d, amt=amt, on=True)); left -= amt
        elif op == 'alloc':
            ps = [i for i, u in o.unalloc().items() if u]; ds = list(o.outstanding())
            if ps and ds:
                pi = r.choice(ps); di = r.choice(ds); x, y = o.e[pi], o.e[di]
                if (x['p'], x['s'], x['c']) == (y['p'], y['s'], y['c']) and o.outstanding()[di]:
                    amt = min(o.unalloc()[pi], o.outstanding()[di]); aid = str(uuid.uuid4())
                    c.execute("INSERT INTO payment_allocation VALUES (?,?,?,?,?,NULL)", (aid, pi, di, amt, n)); o.al.append(dict(id=aid, p=pi, d=di, amt=amt, on=True))
        elif op == 'void':
            act = [a for a in o.al if a['on']]
            if act:
                a = r.choice(act); c.execute("UPDATE payment_allocation SET voided_at=? WHERE id=?", (n, a['id'])); a['on'] = False
        elif op in ('revpay', 'revdebt'):
            t = 'PAYMENT' if op == 'revpay' else 'DEBT'; cand = [i for i, x in o.e.items() if x['t'] == t and o.active(i)]
            if cand:
                i = r.choice(cand); x = o.e[i]; has = any(a['on'] and (a['p'] == i or a['d'] == i) for a in o.al)
                if has:  # DB must refuse; then do the documented use-case: void first
                    try: ins(c, o, 'REVERSAL', x['p'], x['s'], x['c'], x['amt'], -x['eff'], rev=i); raise AssertionError('reversal with active allocations accepted')
                    except sqlite3.DatabaseError: refused += 1
                    for a in o.al:
                        if a['on'] and (a['p'] == i or a['d'] == i): c.execute("UPDATE payment_allocation SET voided_at=? WHERE id=?", (n, a['id'])); a['on'] = False
                ins(c, o, 'REVERSAL', x['p'], x['s'], x['c'], x['amt'], -x['eff'], rev=i)
        check(c, o, (seed, n, op))
    return c, o, refused
def negatives():
    c = fresh(); o = Oracle(); d = ins(c, o, 'DEBT', 'p2', 'RECEIVABLE', 'YER', 1000, 1000); p = ins(c, o, 'PAYMENT', 'p2', 'RECEIVABLE', 'YER', 400, -400)
    must_fail(c, "UPDATE ledger_entry SET amount_minor=1 WHERE id=?", (d,)); must_fail(c, "DELETE FROM ledger_entry WHERE id=?", (d,))
    must_fail(c, "INSERT INTO ledger_entry VALUES ('x','R1','DEBT','p2','RECEIVABLE','YER',0,0,'2026-11-29',NULL,NULL,1,NULL,NULL,'o')")      # zero amount
    must_fail(c, "INSERT INTO ledger_entry VALUES ('x','R2','DEBT','p2','RECEIVABLE','YER',5,-5,'2026-11-29',NULL,NULL,1,NULL,NULL,'o')")    # wrong sign
    must_fail(c, "INSERT INTO ledger_entry VALUES ('x','R3','DEBT','nope','RECEIVABLE','YER',5,5,'2026-11-29',NULL,NULL,1,NULL,NULL,'o')")   # FK
    must_fail(c, "INSERT INTO payment_allocation VALUES ('a1',?,?,401,1,NULL)", (p, d))                                                      # exceeds payment
    c.execute("INSERT INTO payment_allocation VALUES ('a1',?,?,400,1,NULL)", (p, d))
    ins(c, o, 'PAYMENT', 'p2', 'RECEIVABLE', 'SAR', 50, -50)
    must_fail(c, "INSERT INTO payment_allocation VALUES ('a2',?,?,10,1,NULL)", (list(o.e)[2], d))                                              # cross-currency
    q = ins(c, o, 'PAYMENT', 'p2', 'RECEIVABLE', 'YER', 700, -700)
    must_fail(c, "INSERT INTO payment_allocation VALUES ('a3',?,?,601,1,NULL)", (q, d))                                                      # exceeds debt (600 left)
    must_fail(c, "UPDATE payment_allocation SET amount_minor=1 WHERE id='a1'"); must_fail(c, "DELETE FROM payment_allocation WHERE id='a1'")
    c.execute("INSERT INTO audit_log(at,actor,action,entity_type,entity_id,prev_hash,hash) VALUES (1,'o','x','e','1',x'00',x'01')")
    must_fail(c, "UPDATE audit_log SET actor='z'"); must_fail(c, "DELETE FROM audit_log")
    must_fail(c, "INSERT INTO party VALUES ('p9','Z',0,0,NULL)")                                                                             # needs a role
    r1 = None
    try: ins(c, o, 'REVERSAL', 'p2', 'RECEIVABLE', 'YER', 1000, -1000, rev=d)
    except sqlite3.DatabaseError: r1 = 'refused (active allocation)'
    assert r1
    c.execute("UPDATE payment_allocation SET voided_at=2 WHERE id='a1'"); ins(c, o, 'REVERSAL', 'p2', 'RECEIVABLE', 'YER', 1000, -1000, rev=d)
    try: ins(c, o, 'REVERSAL', 'p2', 'RECEIVABLE', 'YER', 1000, -1000, rev=d); raise AssertionError('double reversal accepted')
    except sqlite3.DatabaseError: pass
    check(c, o, 'neg'); return 'ok'
def audit_chain():
    c = fresh(); prev = b'\x00' * 32
    for i in range(50):
        rec = json.dumps({'seq': i + 1, 'a': 'create', 'e': str(i)}, sort_keys=True, separators=(',', ':')).encode(); h = hashlib.sha256(prev + rec).digest()
        c.execute("INSERT INTO audit_log(at,actor,action,entity_type,entity_id,after_json,prev_hash,hash) VALUES (?,?,?,?,?,?,?,?)", (i, 'o', 'create', 'e', str(i), rec.decode(), prev, h)); prev = h
    def verify(rows):
        p = b'\x00' * 32
        for seq, aj, ph, h in rows:
            if ph != p or hashlib.sha256(p + aj.encode()).digest() != h: return seq
            p = h
        return None
    rows = c.execute("SELECT seq,after_json,prev_hash,hash FROM audit_log ORDER BY seq").fetchall(); assert verify(rows) is None
    t = list(rows); t[20] = (t[20][0], t[20][1].replace('"e":"20"', '"e":"99"'), t[20][2], t[20][3]); assert verify(t) == 21      # altered record detected
    g = rows[:10] + rows[11:]; assert verify(g) == 12                                                                                        # removed record detected
    assert verify(rows[:30]) is None                                                                                                       # truncation NOT detected without a stored head hash
    return 'ok (truncation only detectable with an externally stored head hash, as documented)'
if __name__ == '__main__':
    steps = int(sys.argv[1]) if len(sys.argv) > 1 else 400; seeds = int(sys.argv[2]) if len(sys.argv) > 2 else 20
    print('negative cases:', negatives()); print('audit chain:', audit_chain())
    tot = ref = 0
    for s in range(seeds): c, o, rf = run(s, steps); tot += steps; ref += rf
    print(f'random model-based: {seeds} seeds x {steps} steps = {tot} operations, every step compared with oracle; DB refused {ref} reversals-with-active-allocations as designed; ALL PASSED')
