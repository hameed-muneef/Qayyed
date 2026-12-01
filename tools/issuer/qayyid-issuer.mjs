#!/usr/bin/env node
// QAYYID licence issuer. Runs on the OWNER's computer only. Node 18+, no packages.
// Private key: stays in the data folder (default ~/qayyid-issuer), encrypted with a passphrase. Never commit it, never send it.
import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import readline from 'node:readline';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const args = process.argv.slice(2);
const cmd = args[0];
const opt = (n, d) => { const i = args.indexOf('--' + n); return i > -1 && args[i + 1] !== undefined ? args[i + 1] : d; };
const DIR = path.resolve(opt('dir', process.env.QAYYID_DIR || path.join(os.homedir(), 'qayyid-issuer')));
const KEY = path.join(DIR, 'private-key.pem');
const PUB = path.join(DIR, 'public-key.txt');
const LEDGER = path.join(DIR, 'ledger.json');
const KID = opt('kid', 'k1');
const DAY = 86400;
const now = () => process.env.QAYYID_NOW ? Number(process.env.QAYYID_NOW) : Math.floor(Date.now() / 1000);
const b64u = (b) => Buffer.from(b).toString('base64url');
const die = (m) => { console.error('خطأ: ' + m); process.exit(1); };
const plans = () => JSON.parse(fs.readFileSync(opt('plans', path.join(HERE, 'plans.json')), 'utf8'));
const CUR = { YER: 'ريال يمني', EGP: 'جنيه مصري' };
const cur = (c) => CUR[c] || c || '';
const date = (t) => new Date(t * 1000).toISOString().slice(0, 10);

let RL = null; let muted = false; const lines = []; const waiters = []; let closed = false;
function ask(q, hidden) {
  if (!RL) {
    RL = readline.createInterface({ input: process.stdin, output: process.stdout, terminal: !!process.stdin.isTTY });
    RL._writeToOutput = function (t) { if (!muted) process.stdout.write(t); };
    RL.on('line', (l) => { const w = waiters.shift(); if (w) w(l); else lines.push(l); });
    RL.on('close', () => { closed = true; while (waiters.length) waiters.shift()(''); });
  }
  process.stdout.write(q);
  muted = !!hidden && !!process.stdin.isTTY;
  return new Promise((res) => {
    const done = (l) => { muted = false; if (hidden) console.log(''); res(l); };
    if (lines.length) done(lines.shift()); else if (closed) done(''); else waiters.push(done);
  });
}
async function pass(confirm) {
  if (process.env.QAYYID_PASSPHRASE) return process.env.QAYYID_PASSPHRASE;
  const p = await ask('كلمة سر المفتاح الخاص: ', true);
  if (confirm && p !== await ask('أعد كتابتها: ', true)) die('كلمتا السر مختلفتان');
  if (!p || p.length < 8) die('كلمة السر قصيرة (8 أحرف على الأقل)');
  return p;
}
function loadLedger() { return fs.existsSync(LEDGER) ? JSON.parse(fs.readFileSync(LEDGER, 'utf8')) : { version: 1, devices: {} }; }
function saveLedger(l) {
  const t = LEDGER + '.tmp'; fs.writeFileSync(t, JSON.stringify(l, null, 2), { mode: 0o600 }); fs.renameSync(t, LEDGER);
}
function normDevice(c) {
  const d = String(c || '').toLowerCase().replace(/[\s-]/g, '');
  if (!/^[0-9a-f]{20}$/.test(d)) die('كود الهاتف لازم يكون 20 حرف وأرقام (0-9 و a-f) زي ما هو ظاهر في شاشة حالة النسخة.');
  return d;
}

// Private key file formats. v2 (new): JSON envelope, scrypt (N=2^17, r=8, p=1) + AES-256-GCM, params stored in the file so they can be raised later.
// v1 (old): OpenSSL PKCS8 PEM with Node's default PBKDF2 (only 2048 rounds, too weak against offline guessing). v1 is still read, and rewritten as v2 on the next successful unlock.
const SCRYPT = { N: 1 << 17, r: 8, p: 1 };
function scryptKey(pw, salt, P) { return crypto.scryptSync(String(pw), salt, 32, { N: P.N, r: P.r, p: P.p, maxmem: 512 * 1024 * 1024 }); }
function sealKey(privateKey, pw) {
  const salt = crypto.randomBytes(16), iv = crypto.randomBytes(12);
  const head = { v: 2, kdf: 'scrypt', N: SCRYPT.N, r: SCRYPT.r, p: SCRYPT.p, salt: salt.toString('base64'), iv: iv.toString('base64'), kid: KID };
  const c = crypto.createCipheriv('aes-256-gcm', scryptKey(pw, salt, SCRYPT), iv); c.setAAD(Buffer.from(JSON.stringify(head)));
  const ct = Buffer.concat([c.update(privateKey.export({ type: 'pkcs8', format: 'der' })), c.final()]);
  return JSON.stringify({ ...head, tag: c.getAuthTag().toString('base64'), ct: ct.toString('base64') }) + '\n';
}
function writeKeyFile(text) { const tmp = KEY + '.tmp'; fs.writeFileSync(tmp, text, { mode: 0o600 }); fs.renameSync(tmp, KEY); }
// Returns the private KeyObject, or throws on a wrong passphrase / damaged file. Upgrades a v1 file to v2 after a good unlock.
function loadKey(pw, upgrade = false) {
  const text = fs.readFileSync(KEY, 'utf8');
  if (text.trimStart().startsWith('{')) {
    const f = JSON.parse(text);
    if (f.v !== 2 || f.kdf !== 'scrypt' || !(f.N >= 1 << 14 && f.N <= 1 << 20) || !(f.r >= 1 && f.r <= 32) || !(f.p >= 1 && f.p <= 16)) throw new Error('unsupported key file');
    const head = { v: f.v, kdf: f.kdf, N: f.N, r: f.r, p: f.p, salt: f.salt, iv: f.iv, kid: f.kid };
    const d = crypto.createDecipheriv('aes-256-gcm', scryptKey(pw, Buffer.from(f.salt, 'base64'), f), Buffer.from(f.iv, 'base64'));
    d.setAAD(Buffer.from(JSON.stringify(head))); d.setAuthTag(Buffer.from(f.tag, 'base64'));
    const der = Buffer.concat([d.update(Buffer.from(f.ct, 'base64')), d.final()]);
    return crypto.createPrivateKey({ key: der, format: 'der', type: 'pkcs8' });
  }
  const key = crypto.createPrivateKey({ key: text, passphrase: pw });
  if (upgrade) {
    const sealed = sealKey(key, pw);
    const back = fs.readFileSync(KEY, 'utf8'); // re-read: only replace if the file is still the one we unlocked
    if (back === text) { writeKeyFile(sealed); loadKey(pw); }
  }
  return key;
}
function sign(privPem, passphrase, payload) {
  const key = loadKey(passphrase);
  const h = b64u(JSON.stringify({ alg: 'ES256', typ: 'QLIC', kid: KID }));
  const p = b64u(JSON.stringify(payload));
  const sig = crypto.sign('sha256', Buffer.from(h + '.' + p), { key, dsaEncoding: 'ieee-p1363' });
  return h + '.' + p + '.' + b64u(sig);
}
function verifyToken(token, spkiB64, did, t) {
  const [h, p, s] = token.trim().split('.');
  if (!s) return { ok: false, why: 'شكل المفتاح غلط' };
  const header = JSON.parse(Buffer.from(h, 'base64url')); const pl = JSON.parse(Buffer.from(p, 'base64url'));
  const pub = crypto.createPublicKey({ key: Buffer.from(spkiB64, 'base64'), format: 'der', type: 'spki' });
  if (!crypto.verify('sha256', Buffer.from(h + '.' + p), { key: pub, dsaEncoding: 'ieee-p1363' }, Buffer.from(s, 'base64url'))) return { ok: false, why: 'التوقيع غلط' };
  if (header.kid !== KID) return { ok: false, why: 'kid مختلف' };
  if (did && pl.did !== did) return { ok: false, why: 'مربوط بهاتف تاني' };
  const st = t < pl.nbf ? 'لسه ما بدأش' : t < pl.exp ? 'شغال' : t < pl.exp + pl.grace_s ? 'فترة سماح' : 'منتهي';
  return { ok: true, payload: pl, status: st };
}
const LIFE_DAYS = 36500;
function planOf(name) {
  const cfg = plans();
  if (name === 'custom') {
    const n = Number(opt('days', ''));
    if (!Number.isInteger(n) || n < 1 || n > LIFETIME_MAX) die('مدة مخصصة: --days عدد أيام صحيح من 1 إلى ' + LIFETIME_MAX);
    return { cfg, plan: { days: n, price: Number(opt('price', 0)), label: n + ' يوم (مخصص)' } };
  }
  const plan = cfg.plans[name];
  if (!plan) die('خطة غير معروفة: ' + name + ' (المتاح: ' + Object.keys(cfg.plans).join(', ') + ', custom)');
  if (opt('price') !== undefined) plan.price = Number(opt('price'));
  return { cfg, plan };
}
const LIFETIME_MAX = LIFE_DAYS;
function isLife(r, t) { return r.exp - t > 50 * 365 * DAY; }
function mint(d, planName, ledger, passphrase, forced) {
  const { cfg, plan } = forced || planOf(planName);
  const t = now(); const rec = ledger.devices[d] || { device: d, lid: 'L-' + crypto.randomBytes(5).toString('hex'), trialUsed: false, seq: 0, exp: 0, history: [] };
  if (isLife(rec, t)) die('الهاتف ده عنده ترخيص مدى الحياة. مفيش حاجة تتجدد.');
  if (plan.trial && rec.trialUsed) die('التجربة اتعملت قبل كده لنفس الهاتف (' + d + '). مفيش تجربة تانية.');
  if (plan.trial && rec.exp > t) die('الهاتف عنده اشتراك شغال. التجربة للهواتف الجديدة بس.');
  const exp = plan.lifetime ? t + LIFE_DAYS * DAY : Math.max(rec.exp, t) + plan.days * DAY;
  const pl = { v: 1, lid: rec.lid, did: d, plan: 'PRO', iat: t, nbf: t - DAY, exp, grace_s: cfg.grace_days * DAY, seq: rec.seq + 1 };
  const token = sign(null, passphrase, pl);
  rec.seq = pl.seq; rec.exp = exp; if (plan.trial) rec.trialUsed = true;
  rec.history.push({ at: date(t), plan: planName, label: plan.label, days: plan.days, price: plan.price, currency: cfg.currency, exp: date(exp), lifetime: !!plan.lifetime, seq: pl.seq, note: opt('note', '') });
  ledger.devices[d] = rec; saveLedger(ledger);
  return { token, exp, plan, rec, life: !!plan.lifetime };
}
function whatsapp(r) {
  return 'السلام عليكم 🌷\nتم تفعيل اشتراك قيّد Pro: ' + r.plan.label + '\n' + (r.life ? 'الصلاحية: مدى الحياة على هذا الهاتف' : 'ينتهي في: \u2066' + date(r.exp) + '\u2069') +
    '\n\nطريقة التفعيل:\n1) افتح التطبيق ثم شاشة حالة النسخة\n2) الصق المفتاح التالي في خانة التفعيل واضغط تفعيل\n\n' + r.token + '\n\nالمفتاح يشتغل على هاتفك فقط. لو غيرت الهاتف كلمنا قبل ما تمسح التطبيق.';
}
function show(r) {
  if (args.includes('--json')) return console.log(JSON.stringify({ ok: true, label: r.plan.label, exp: r.exp, expDate: date(r.exp), life: !!r.life, price: r.plan.price, currency: plans().currency, currencyLabel: cur(plans().currency), token: r.token, message: whatsapp(r) }));
  console.log('\nالخطة: ' + r.plan.label + ' | ' + (r.life ? 'مدى الحياة' : 'ينتهي: ' + date(r.exp)) + ' | السعر المسجل: ' + r.plan.price + ' ' + cur(plans().currency));
  console.log('\n----- انسخ الرسالة دي وابعتها واتساب -----\n' + whatsapp(r) + '\n------------------------------------------\n');
}
function statusOf(r, t, soonDays, grace) {
  if (isLife(r, t)) return 'مدى الحياة';
  if (r.exp > t + soonDays * DAY) return 'شغال';
  if (r.exp > t) return 'قرب ينتهي';
  if (t < r.exp + grace * DAY) return 'فترة سماح';
  return 'منتهي';
}
function report(onlyDevice) {
  const led = loadLedger(); const cfg = plans(); const t = now(); const soon = Number(opt('soon', cfg.expiring_soon_days || 7));
  const rows = Object.values(led.devices).filter((r) => !onlyDevice || r.device === onlyDevice);
  if (args.includes('--json')) {
    const out = rows.map((r) => ({ device: r.device, status: statusOf(r, t, soon, cfg.grace_days), expDate: date(r.exp), life: isLife(r, t), daysLeft: Math.ceil((r.exp - t) / DAY), trialUsed: !!r.trialUsed, moved: r.moved || null, history: r.history }));
    const counts = {}; const m = {}; const bp = {};
    for (const o of out) counts[o.status] = (counts[o.status] || 0) + 1;
    for (const r of rows) for (const h of r.history) { if (h.price) m[h.currency] = (m[h.currency] || 0) + h.price; if (h.plan !== 'move') bp[h.label || h.plan] = (bp[h.label || h.plan] || 0) + 1; }
    const ord = { 'قرب ينتهي': 0, 'فترة سماح': 1, 'منتهي': 2, 'شغال': 3, 'مدى الحياة': 4 };
    out.sort((a, b) => ord[a.status] - ord[b.status] || a.daysLeft - b.daysLeft);
    return console.log(JSON.stringify({ total: rows.length, counts, byPlan: bp, money: Object.entries(m).map(([k, v]) => ({ amount: v, currency: k, label: cur(k) })), rows: out }));
  }
  if (!rows.length) return console.log('السجل فاضي.');
  const cnt = {}; const money = {}; const byPlan = {};
  for (const r of rows) {
    const st = statusOf(r, t, soon, cfg.grace_days); cnt[st] = (cnt[st] || 0) + 1;
    for (const h of r.history) { if (h.price) money[h.currency] = (money[h.currency] || 0) + h.price; if (h.plan !== 'move') byPlan[h.label || h.plan] = (byPlan[h.label || h.plan] || 0) + 1; }
  }
  const order = { 'قرب ينتهي': 0, 'فترة سماح': 1, 'منتهي': 2, 'شغال': 3, 'مدى الحياة': 4 };
  rows.sort((a, b) => order[statusOf(a, t, soon, cfg.grace_days)] - order[statusOf(b, t, soon, cfg.grace_days)] || a.exp - b.exp);
  for (const r of rows) {
    const st = statusOf(r, t, soon, cfg.grace_days); const left = Math.ceil((r.exp - t) / DAY);
    console.log(r.device + '  [' + st + ']  ' + (isLife(r, t) ? 'بدون انتهاء' : 'ينتهي ' + date(r.exp) + (left > 0 ? ' (باقي ' + left + ' يوم)' : '')) + '  تجربة:' + (r.trialUsed ? 'اتعملت' : 'لا') + (r.moved ? '  نُقل إلى ' + r.moved : '') + (r.history.at(-1).note ? '  ملاحظة: ' + r.history.at(-1).note : ''));
    if (onlyDevice) for (const h of r.history) console.log('   ' + h.at + '  ' + (h.label || h.plan) + '  سعر ' + (h.price ?? '-') + ' ' + cur(h.currency) + '  حتى ' + h.exp);
  }
  console.log('\nالإجمالي: ' + rows.length + ' هاتف | ' + Object.entries(cnt).map(([k, v]) => k + ': ' + v).join(' | '));
  console.log('عدد العمليات حسب الخطة: ' + Object.entries(byPlan).map(([k, v]) => k + ': ' + v).join(' | '));
  console.log('المبالغ المسجلة (تقريبية، من السجل بس): ' + (Object.entries(money).map(([k, v]) => v + ' ' + cur(k)).join(' + ') || '0'));
}
async function menu() {
  console.log('\n=== قيّد: إصدار التراخيص (على جهازك فقط) ===');
  if (!fs.existsSync(KEY)) { console.log('مفيش مفتاح خاص لسه. شغل الأول: node qayyid-issuer.mjs keygen'); return; }
  const pw = await pass(false);
  try { loadKey(pw, true); } catch { die('كلمة السر غلط'); }
  process.env.QAYYID_PASSPHRASE = pw;
  for (;;) {
    console.log('\n1) ترخيص جديد   2) تجديد   3) نقل لهاتف جديد   4) تقارير   5) تفاصيل هاتف   6) المفتاح العام   0) خروج');
    const c = (await ask('اختار رقم: ')).trim();
    if (c === '0') return;
    try {
      if (c === '1' || c === '2') {
        const d = normDevice(await ask('رمز الهاتف (من شاشة حالة النسخة): '));
        const cfg = plans(); const keys = Object.keys(cfg.plans);
        keys.forEach((k, i) => console.log((i + 1) + ') ' + cfg.plans[k].label + (cfg.plans[k].lifetime ? '' : ' - ' + cfg.plans[k].days + ' يوم') + ' - سعر ' + cfg.plans[k].price + ' ' + cur(cfg.currency)));
        console.log((keys.length + 1) + ') مدة مخصصة (عدد أيام)');
        const n = Number((await ask('اختار الخطة: ')).trim());
        let forced; let name;
        if (n === keys.length + 1) {
          const days = Number((await ask('عدد الأيام: ')).trim()); const price = Number((await ask('السعر المسجل بالريال اليمني (0 لو مجاني): ')).trim() || 0);
          if (!Number.isInteger(days) || days < 1 || days > LIFETIME_MAX) { console.log('عدد أيام غلط.'); continue; }
          name = 'custom'; forced = { cfg, plan: { days, price, label: days + ' يوم (مخصص)' } };
        } else if (keys[n - 1]) { name = keys[n - 1]; forced = { cfg, plan: cfg.plans[name] }; } else { console.log('اختيار غلط.'); continue; }
        const led = loadLedger();
        if (c === '2' && !led.devices[d]) { console.log('الهاتف ده مش في السجل.'); continue; }
        if (c === '1' && led.devices[d] && led.devices[d].exp > now() && !forced.plan.trial) { console.log('الهاتف عنده اشتراك شغال لحد ' + date(led.devices[d].exp) + '. استخدم 2 (تجديد).'); continue; }
        console.log('هتصدر: ' + forced.plan.label + ' للهاتف ' + d);
        if ((await ask('تأكيد؟ (ن/لا): ')).trim() !== 'ن') { console.log('اتلغى.'); continue; }
        show(mint(d, name, led, pw, forced));
      } else if (c === '3') {
        const from = normDevice(await ask('رمز الهاتف القديم: ')); const to = normDevice(await ask('رمز الهاتف الجديد: '));
        await runMove(from, to, pw);
      } else if (c === '4') report();
      else if (c === '5') report(normDevice(await ask('رمز الهاتف: ')));
      else if (c === '6') console.log('kid=' + KID + '\n' + fs.readFileSync(PUB, 'utf8').trim());
    } catch (e) { console.log('خطأ: ' + e.message); }
  }
}
async function runMove(from, to, pw) {
  const led = loadLedger(); const old = led.devices[from];
  if (!old) die('الهاتف القديم مش في السجل.');
  const t = now(); if (old.exp <= t) die('اشتراك الهاتف القديم منتهي. اعمل ترخيص جديد للهاتف الجديد.');
  const nr = led.devices[to] || { device: to, lid: old.lid, trialUsed: old.trialUsed, seq: 0, exp: 0, history: [] };
  nr.exp = old.exp; nr.trialUsed = nr.trialUsed || old.trialUsed; nr.seq += 1; nr.lid = old.lid;
  const pl = { v: 1, lid: nr.lid, did: to, plan: 'PRO', iat: t, nbf: t - DAY, exp: nr.exp, grace_s: plans().grace_days * DAY, seq: nr.seq };
  const token = sign(null, pw, pl);
  nr.history.push({ at: date(t), plan: 'move', label: 'نقل', from, exp: date(nr.exp), seq: nr.seq, note: opt('note', '') }); old.moved = to;
  led.devices[to] = nr; saveLedger(led);
  show({ token, exp: nr.exp, plan: { label: 'نقل الباقي لهاتف جديد', price: 0 }, life: isLife(nr, t) });
  // --json means stdout is the machine-readable result and nothing else: the human note goes to stderr.
  const moveNote = 'ملحوظة: الهاتف القديم يفضل شغال لحد الانتهاء (مفيش إلغاء من غير إنترنت).';
  if (args.includes('--json')) console.error(moveNote); else console.log(moveNote);
}

async function main() {
  if (cmd === 'keygen') {
    if (fs.existsSync(KEY) && !args.includes('--force')) die('فيه مفتاح خاص موجود في ' + DIR + '. مش هلغيه. (لو متأكد: --force بعد ما تاخد نسخة منه)');
    fs.mkdirSync(DIR, { recursive: true, mode: 0o700 });
    const pw = await pass(true);
    const { privateKey, publicKey } = crypto.generateKeyPairSync('ec', { namedCurve: 'prime256v1' });
    writeKeyFile(sealKey(privateKey, pw));
    const spki = publicKey.export({ type: 'spki', format: 'der' }).toString('base64');
    fs.writeFileSync(PUB, spki + '\n');
    console.log('تم. المفتاح الخاص (مشفر): ' + KEY + '\nخد نسختين احتياطي منه على فلاشتين، وماتبعتوش لحد.\n\nالمفتاح العام (ده الوحيد اللي يتبعت):\nkid=' + KID + '\n' + spki);
  } else if (cmd === 'public') {
    console.log('kid=' + KID + '\n' + fs.readFileSync(PUB, 'utf8').trim());
  } else if (cmd === 'issue' || cmd === 'renew') {
    const d = normDevice(opt('device')); const planName = opt('plan');
    if (!planName) die('حدد الخطة: --plan trial|week|month|quarter|half|year|lifetime|custom (مع custom: --days N)');
    const led = loadLedger(); const { plan } = planOf(planName);
    if (cmd === 'renew' && !led.devices[d]) die('الهاتف ده مش في السجل. استخدم issue للاشتراك الأول.');
    if (cmd === 'issue' && led.devices[d] && !plan.trial && led.devices[d].exp > now() && !args.includes('--yes')) die('الهاتف عنده اشتراك شغال لحد ' + date(led.devices[d].exp) + '. استخدم renew للتجديد (بيضيف على الفترة).');
    show(mint(d, planName, led, await pass(false)));
  } else if (cmd === 'list' || cmd === 'report') {
    report(args.includes('--device') ? normDevice(opt('device')) : null);
  } else if (cmd === 'move') {
    await runMove(normDevice(opt('from')), normDevice(opt('to')), await pass(false));
  } else if (cmd === 'menu' || cmd === undefined) {
    await menu();
  } else if (cmd === 'plans') {
    const c = plans(); console.log(JSON.stringify({ currency: c.currency, currencyLabel: cur(c.currency), grace_days: c.grace_days, plans: c.plans }));
  } else if (cmd === 'check') {
    try { loadKey(await pass(false), true); console.log('ok'); } catch { die('كلمة السر غلط'); }
  } else if (cmd === 'verify') {
    const spki = fs.readFileSync(PUB, 'utf8').trim(); const tok = opt('token'); if (!tok) die('--token مطلوب');
    const r = verifyToken(tok, spki, args.includes('--device') ? normDevice(opt('device')) : null, now());
    console.log(r.ok ? 'صحيح. الحالة: ' + r.status + ' | ينتهي ' + date(r.payload.exp) : 'مرفوض: ' + r.why);
  } else {
    console.log('الأوامر:\n (بدون أمر) / menu         القائمة التفاعلية (الأسهل)\n keygen / public            إنشاء المفاتيح / عرض المفتاح العام\n issue|renew --device كود --plan trial|week|month|quarter|half|year|lifetime|custom [--days N] [--price P] [--note نص]\n move --from قديم --to جديد  نقل الباقي لهاتف جديد\n report [--device كود] [--soon أيام]   التقارير\n verify --token نص [--device كود]\nخيارات: --dir مجلد البيانات | --plans ملف الخطط | --kid k1');
  }
}
main().then(() => { if (RL) RL.close(); });
