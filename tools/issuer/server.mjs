#!/usr/bin/env node
// QAYYID issuer GUI server. Local only by default (127.0.0.1). No outgoing network calls. Node 18+, no packages.
// The signing logic is the same CLI (qayyid-issuer.mjs) so tokens and the ledger are identical. The passphrase lives in memory only.
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { execFile } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const HOST = process.env.QAYYID_HOST || '127.0.0.1';
const PORT = Number(process.env.QAYYID_PORT || 8787);
const DATA = path.resolve(process.env.QAYYID_DIR || path.join(process.env.HOME || '.', 'qayyid-issuer'));
const PLANS = path.join(DATA, 'plans.json');
const PW = process.env.QAYYID_GUI_PASSWORD || '';
const LOOPBACK = ['127.0.0.1', '::1', 'localhost'].includes(HOST);
if (!LOOPBACK && !PW && process.env.QAYYID_ALLOW_NO_LOGIN !== '1') {
  console.error('رفض التشغيل: العنوان ' + HOST + ' مش محلي وما فيش QAYYID_GUI_PASSWORD. حط كلمة دخول، أو لو الحاوية معمولة لها نشر على 127.0.0.1 بس حط QAYYID_ALLOW_NO_LOGIN=1.');
  process.exit(2);
}
fs.mkdirSync(DATA, { recursive: true, mode: 0o700 });
if (!fs.existsSync(PLANS)) fs.copyFileSync(path.join(HERE, 'plans.json'), PLANS);
const allowedHosts = (process.env.QAYYID_ALLOWED_HOSTS || 'localhost,127.0.0.1,[::1]').split(',').map((x) => x.trim().toLowerCase());
const hostOk = (h) => { const n = String(h || '').toLowerCase().replace(/:\d+$/, ''); return allowedHosts.includes(n); };

let passphrase = null; // in memory only
// Idle auto-lock: the passphrase is forgotten after 15 minutes without a request from the owner (they just unlock again).
const IDLE_MS = 15 * 60 * 1000; let lastUse = Date.now();
setInterval(() => { if (passphrase !== null && Date.now() - lastUse > IDLE_MS) passphrase = null; }, 30000).unref();
// Wrong-passphrase limit: 5 wrong tries pause unlocking for a while (1, 2, 4 ... up to 15 minutes). Never permanent: the owner can always try again after the pause.
let unlockFails = 0, unlockStrikes = 0, unlockPausedUntil = 0;
const sessions = new Map(); // token -> expiry
let fails = 0; let lockUntil = 0;

const cli = (cmdArgs, extra = {}) => new Promise((res) => {
  execFile(process.execPath, [path.join(HERE, 'qayyid-issuer.mjs'), ...cmdArgs, '--dir', DATA, '--plans', PLANS], { env: { ...process.env, QAYYID_DIR: DATA, QAYYID_PASSPHRASE: extra.pass ?? passphrase ?? '' }, timeout: 20000, maxBuffer: 4e6 }, (err, out, errout) => {
    res({ ok: !err, out: String(out).trim(), err: String(errout).replace(/^خطأ:\s*/, '').trim() });
  });
});
const send = (rs, code, body, type = 'application/json; charset=utf-8', extra = {}) => {
  rs.writeHead(code, { 'Content-Type': type, 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff', 'X-Frame-Options': 'DENY', 'Referrer-Policy': 'no-referrer',
    'Content-Security-Policy': "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; img-src 'self' data:; form-action 'self'; frame-ancestors 'none'; base-uri 'none'", ...extra });
  rs.end(typeof body === 'string' || Buffer.isBuffer(body) ? body : JSON.stringify(body));
};
const body = (rq) => new Promise((res, rej) => { let b = ''; rq.on('data', (c) => { b += c; if (b.length > 1e5) { rej(new Error('big')); rq.destroy(); } }); rq.on('end', () => { try { res(b ? JSON.parse(b) : {}); } catch { rej(new Error('json')); } }); });
const cookie = (rq) => Object.fromEntries(String(rq.headers.cookie || '').split(';').map((x) => x.trim().split('=')).filter((x) => x[0]));
const authed = (rq) => { if (!PW) return true; const t = cookie(rq).qs; const e = t && sessions.get(t); if (e && e > Date.now()) return true; if (t) sessions.delete(t); return false; };
const safeEq = (a, b) => { const x = crypto.createHash('sha256').update(a).digest(); const y = crypto.createHash('sha256').update(b).digest(); return crypto.timingSafeEqual(x, y); };
const DEV = /^[0-9a-fA-F\s-]{20,30}$/;
const hasKey = () => fs.existsSync(path.join(DATA, 'private-key.pem'));

function validPlans(p) {
  if (!p || typeof p !== 'object' || !p.plans || typeof p.plans !== 'object') return 'شكل الخطط غلط';
  if (!Number.isInteger(p.grace_days) || p.grace_days < 0 || p.grace_days > 30) return 'أيام السماح من 0 إلى 30';
  if (!['YER', 'EGP', 'SAR', 'USD'].includes(p.currency)) return 'عملة غير مدعومة';
  const ks = Object.keys(p.plans); if (!ks.length || ks.length > 30) return 'عدد الخطط من 1 إلى 30';
  const out = {};
  for (const k of ks) {
    const v = p.plans[k];
    if (!/^[a-z][a-z0-9_]{0,19}$/.test(k) || k === 'custom') return 'اسم داخلي غلط: ' + k;
    if (!Number.isInteger(v.days) || v.days < 1 || v.days > 36500) return 'أيام غلط في ' + k;
    if (!Number.isInteger(v.price) || v.price < 0 || v.price > 1e9) return 'سعر غلط في ' + k;
    if (typeof v.label !== 'string' || !v.label.trim() || v.label.length > 40) return 'اسم ظاهر غلط في ' + k;
    out[k] = { days: v.days, price: v.price, label: v.label.trim() }; if (v.trial) out[k].trial = true; if (v.lifetime) out[k].lifetime = true;
  }
  return { _note: 'قيم مؤقتة (placeholders) لم يعتمدها المالك (OD-9). تتعدل من شاشة الخطط.', grace_days: p.grace_days, currency: p.currency, expiring_soon_days: Number.isInteger(p.expiring_soon_days) ? p.expiring_soon_days : 7, plans: out };
}

const FILES = { '/': ['index.html', 'text/html; charset=utf-8'], '/app.js': ['app.js', 'text/javascript; charset=utf-8'], '/style.css': ['style.css', 'text/css; charset=utf-8'] };

const server = http.createServer(async (rq, rs) => {
  try {
    if (!hostOk(rq.headers.host)) return send(rs, 403, { error: 'host not allowed' });
    const url = new URL(rq.url, 'http://x'); const p = url.pathname;
    if (rq.method === 'GET' && FILES[p]) return send(rs, 200, fs.readFileSync(path.join(HERE, 'gui', FILES[p][0])), FILES[p][1]);
    if (!p.startsWith('/api/')) return send(rs, 404, { error: 'not found' });
    if (rq.method === 'POST') {
      if (rq.headers['x-requested-with'] !== 'qayyid') return send(rs, 403, { error: 'bad request' });
      if (rq.headers.origin && !hostOk(new URL(rq.headers.origin).host)) return send(rs, 403, { error: 'bad origin' });
    }
    if (p === '/api/state' && rq.method === 'GET') return send(rs, 200, { loginRequired: !!PW, authed: authed(rq), hasKey: hasKey(), unlocked: passphrase !== null });
    if (p === '/api/login' && rq.method === 'POST') {
      if (Date.now() < lockUntil) return send(rs, 429, { error: 'محاولات كتير. استنى دقيقة.' });
      const b = await body(rq);
      if (PW && safeEq(String(b.password || ''), PW)) {
        fails = 0; const t = crypto.randomBytes(32).toString('hex'); sessions.set(t, Date.now() + 8 * 3600e3);
        const sec = rq.headers['x-forwarded-proto'] === 'https' ? '; Secure' : '';
        return send(rs, 200, { ok: true }, undefined, { 'Set-Cookie': 'qs=' + t + '; HttpOnly; SameSite=Strict; Path=/; Max-Age=28800' + sec });
      }
      if (++fails >= 5) { lockUntil = Date.now() + 60000; fails = 0; }
      return send(rs, 401, { error: 'كلمة الدخول غلط' });
    }
    if (!authed(rq)) return send(rs, 401, { error: 'login' });
    lastUse = Date.now();
    if (p === '/api/setup' && rq.method === 'POST') { // create key pair (first run) or unlock
      const b = await body(rq); const pw = String(b.passphrase || '');
      if (pw.length < 8) return send(rs, 400, { error: 'كلمة السر قصيرة (8 أحرف على الأقل)' });
      if (!hasKey()) {
        if (pw !== String(b.confirm || '')) return send(rs, 400, { error: 'كلمتا السر مختلفتان' });
        const r = await cli(['keygen'], { pass: pw }); if (!r.ok) return send(rs, 500, { error: r.err || 'فشل إنشاء المفتاح' });
      } else {
        if (Date.now() < unlockPausedUntil) return send(rs, 429, { error: 'محاولات خاطئة كثيرة. انتظر ' + Math.ceil((unlockPausedUntil - Date.now()) / 60000) + ' دقيقة ثم حاول مرة أخرى.' });
        const r = await cli(['check'], { pass: pw });
        if (!r.ok) { if (++unlockFails >= 5) { unlockFails = 0; unlockPausedUntil = Date.now() + Math.min(15, 2 ** unlockStrikes++) * 60000; } return send(rs, 401, { error: 'كلمة السر غلط' }); }
        unlockFails = 0; unlockStrikes = 0;
      }
      passphrase = pw; lastUse = Date.now(); return send(rs, 200, { ok: true });
    }
    if (p === '/api/lock' && rq.method === 'POST') { passphrase = null; return send(rs, 200, { ok: true }); }
    if (p === '/api/public' && rq.method === 'GET') { const r = await cli(['public']); return send(rs, r.ok ? 200 : 500, { text: r.out, error: r.err }); }
    if (p === '/api/plans' && rq.method === 'GET') { const r = await cli(['plans']); return send(rs, 200, JSON.parse(r.out)); }
    if (p === '/api/plans' && rq.method === 'POST') {
      const v = validPlans(await body(rq)); if (typeof v === 'string') return send(rs, 400, { error: v });
      fs.writeFileSync(PLANS + '.tmp', JSON.stringify(v, null, 2), { mode: 0o600 }); fs.renameSync(PLANS + '.tmp', PLANS); return send(rs, 200, { ok: true });
    }
    if (p === '/api/report' && rq.method === 'GET') {
      const a = ['report', '--json']; const d = url.searchParams.get('soon'); if (d && /^\d{1,3}$/.test(d)) a.push('--soon', d);
      const r = await cli(a); return send(rs, r.ok ? 200 : 500, r.ok ? JSON.parse(r.out) : { error: r.err });
    }
    if (p === '/api/backup' && rq.method === 'GET') {
      const f = path.join(DATA, 'ledger.json'); const data = fs.existsSync(f) ? fs.readFileSync(f) : Buffer.from('{"version":1,"devices":{}}');
      return send(rs, 200, data, 'application/json', { 'Content-Disposition': 'attachment; filename="qayyid-ledger-' + new Date().toISOString().slice(0, 10) + '.json"' });
    }
    if (['/api/issue', '/api/move'].includes(p) && rq.method === 'POST') {
      if (passphrase === null) return send(rs, 401, { error: 'locked' });
      const b = await body(rq); let a;
      if (p === '/api/move') {
        if (!DEV.test(String(b.from)) || !DEV.test(String(b.to))) return send(rs, 400, { error: 'رمز الهاتف غلط (20 حرف وأرقام)' });
        a = ['move', '--from', String(b.from), '--to', String(b.to), '--json'];
      } else {
        if (!DEV.test(String(b.device))) return send(rs, 400, { error: 'رمز الهاتف غلط (20 حرف وأرقام)' });
        if (!['issue', 'renew'].includes(b.mode)) return send(rs, 400, { error: 'نوع العملية غلط' });
        if (!/^[a-z][a-z0-9_]{0,19}$/.test(String(b.plan))) return send(rs, 400, { error: 'خطة غلط' });
        a = [b.mode, '--device', String(b.device), '--plan', String(b.plan), '--json'];
        if (b.plan === 'custom') { if (!Number.isInteger(b.days)) return send(rs, 400, { error: 'عدد الأيام غلط' }); a.push('--days', String(b.days)); if (Number.isInteger(b.price) && b.price >= 0) a.push('--price', String(b.price)); }
      }
      if (typeof b.note === 'string' && b.note.trim()) a.push('--note', b.note.trim().slice(0, 100).replace(/^-+/, ''));
      const r = await cli(a); if (!r.ok) return send(rs, 400, { error: r.err || 'فشل الإصدار' });
      return send(rs, 200, JSON.parse(r.out.split('\n').filter((l) => l.startsWith('{')).pop()));
    }
    return send(rs, 404, { error: 'not found' });
  } catch (e) { return send(rs, 500, { error: 'خطأ داخلي' }); }
});
server.listen(PORT, HOST, () => console.log('QAYYID issuer GUI: http://' + (HOST === '0.0.0.0' ? 'localhost' : HOST) + ':' + PORT + '  (data: ' + DATA + ')' + (PW ? '  [login required]' : '')));
