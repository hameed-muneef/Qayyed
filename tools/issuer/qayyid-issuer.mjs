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
const date = (t) => new Date(t * 1000).toISOString().slice(0, 10);

function ask(q, hidden) {
  return new Promise((res) => {
    const rl = readline.createInterface({ input: process.stdin, output: process.stdout, terminal: true });
    if (hidden) { rl._writeToOutput = (s) => { if (s.includes(q)) rl.output.write(s); }; }
    rl.question(q, (a) => { rl.close(); if (hidden) console.log(''); res(a); });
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
  if (!/^[0-9a-f]{20}$/.test(d)) die('كود الهاتف لازم يكون 20 حرف وأرقام (0-9 و a-f) زي ما هو ظاهر في شاشة الاشتراك.');
  return d;
}
function sign(privPem, passphrase, payload) {
  const key = crypto.createPrivateKey({ key: privPem, passphrase });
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
function mint(d, planName, ledger, passphrase) {
  const cfg = plans(); const plan = cfg.plans[planName];
  if (!plan) die('خطة غير معروفة: ' + planName + ' (المتاح: ' + Object.keys(cfg.plans).join(', ') + ')');
  const t = now(); const rec = ledger.devices[d] || { device: d, lid: 'L-' + crypto.randomBytes(5).toString('hex'), trialUsed: false, seq: 0, exp: 0, history: [] };
  if (planName === 'trial' && rec.trialUsed) die('التجربة اتعملت قبل كده لنفس الهاتف (' + d + '). مفيش تجربة تانية.');
  if (planName === 'trial' && rec.exp > t) die('الهاتف عنده اشتراك شغال. التجربة للهواتف الجديدة بس.');
  const base = Math.max(rec.exp, t);
  const exp = base + plan.days * DAY;
  const pl = { v: 1, lid: rec.lid, did: d, plan: 'PRO', iat: t, nbf: t - DAY, exp, grace_s: cfg.grace_days * DAY, seq: rec.seq + 1 };
  const token = sign(fs.readFileSync(KEY, 'utf8'), passphrase, pl);
  rec.seq = pl.seq; rec.exp = exp; if (planName === 'trial') rec.trialUsed = true;
  rec.history.push({ at: date(t), plan: planName, days: plan.days, price: plan.price, currency: cfg.currency, exp: date(exp), seq: pl.seq, note: opt('note', '') });
  ledger.devices[d] = rec; saveLedger(ledger);
  return { token, exp, plan, rec };
}

async function main() {
  if (cmd === 'keygen') {
    if (fs.existsSync(KEY) && !args.includes('--force')) die('فيه مفتاح خاص موجود في ' + DIR + '. مش هلغيه. (لو متأكد: --force بعد ما تاخد نسخة منه)');
    fs.mkdirSync(DIR, { recursive: true, mode: 0o700 });
    const pw = await pass(true);
    const { privateKey, publicKey } = crypto.generateKeyPairSync('ec', { namedCurve: 'prime256v1' });
    fs.writeFileSync(KEY, privateKey.export({ type: 'pkcs8', format: 'pem', cipher: 'aes-256-cbc', passphrase: pw }), { mode: 0o600 });
    const spki = publicKey.export({ type: 'spki', format: 'der' }).toString('base64');
    fs.writeFileSync(PUB, spki + '\n');
    console.log('تم. المفتاح الخاص (مشفر): ' + KEY + '\nخد نسختين احتياطي منه على فلاشتين، وماتبعتوش لحد.\n\nالمفتاح العام (ده الوحيد اللي يتبعت):\nkid=' + KID + '\n' + spki);
  } else if (cmd === 'public') {
    console.log('kid=' + KID + '\n' + fs.readFileSync(PUB, 'utf8').trim());
  } else if (cmd === 'issue' || cmd === 'renew') {
    const d = normDevice(opt('device')); const planName = opt('plan');
    if (!planName) die('حدد الخطة: --plan trial|monthly|yearly');
    const led = loadLedger();
    if (cmd === 'renew' && !led.devices[d]) die('الهاتف ده مش في السجل. استخدم issue للاشتراك الأول.');
    if (cmd === 'issue' && led.devices[d] && planName !== 'trial' && led.devices[d].exp > now() && !args.includes('--yes')) die('الهاتف عنده اشتراك شغال لحد ' + date(led.devices[d].exp) + '. استخدم renew للتجديد (بيضيف على الفترة).');
    const r = mint(d, planName, led, await pass(false));
    console.log('الخطة: ' + r.plan.label + ' | ينتهي: ' + date(r.exp) + ' | السعر المسجل: ' + r.plan.price + '\nابعت النص ده للتاجر واتساب (سطر واحد):\n\n' + r.token + '\n');
  } else if (cmd === 'list') {
    const led = loadLedger(); const t = now();
    for (const r of Object.values(led.devices)) console.log(r.device + '  ينتهي ' + date(r.exp) + (r.exp > t ? '' : '  (منتهي)') + '  تجربة:' + (r.trialUsed ? 'اتعملت' : 'لا') + '  عمليات:' + r.history.length + (r.moved ? '  نُقل إلى ' + r.moved : ''));
    if (!Object.keys(led.devices).length) console.log('السجل فاضي.');
  } else if (cmd === 'move') {
    const from = normDevice(opt('from')); const to = normDevice(opt('to')); const led = loadLedger(); const old = led.devices[from];
    if (!old) die('الهاتف القديم مش في السجل.');
    if (old.exp <= now()) die('اشتراك الهاتف القديم منتهي. اعمل issue عادي للجديد.');
    const t = now(); const pw = await pass(false);
    const nr = led.devices[to] || { device: to, lid: old.lid, trialUsed: old.trialUsed, seq: 0, exp: 0, history: [] };
    nr.exp = old.exp; nr.trialUsed = nr.trialUsed || old.trialUsed; nr.seq += 1; nr.lid = old.lid;
    const pl = { v: 1, lid: nr.lid, did: to, plan: 'PRO', iat: t, nbf: t - DAY, exp: nr.exp, grace_s: plans().grace_days * DAY, seq: nr.seq };
    const token = sign(fs.readFileSync(KEY, 'utf8'), pw, pl);
    nr.history.push({ at: date(t), plan: 'move', from, exp: date(nr.exp), seq: nr.seq, note: opt('note', '') }); old.moved = to;
    led.devices[to] = nr; saveLedger(led);
    console.log('نقل الباقي (ينتهي ' + date(nr.exp) + ') للهاتف الجديد. ملحوظة: الهاتف القديم يفضل شغال لحد الانتهاء (مفيش إلغاء بدون نت).\n\n' + token + '\n');
  } else if (cmd === 'verify') {
    const spki = fs.readFileSync(PUB, 'utf8').trim(); const tok = opt('token'); if (!tok) die('--token مطلوب');
    const r = verifyToken(tok, spki, args.includes('--device') ? normDevice(opt('device')) : null, now());
    console.log(r.ok ? 'صحيح. الحالة: ' + r.status + ' | ينتهي ' + date(r.payload.exp) : 'مرفوض: ' + r.why);
  } else {
    console.log('الأوامر:\n keygen                          إنشاء زوج المفاتيح (مرة واحدة)\n public                          عرض المفتاح العام\n issue  --device كود --plan trial|monthly|yearly [--note نص]\n renew  --device كود --plan monthly|yearly\n move   --from كود-قديم --to كود-جديد    نقل الباقي لهاتف جديد\n list                            السجل\n verify --token نص [--device كود]\nخيارات: --dir مجلد البيانات | --plans ملف الأسعار | --kid k1');
  }
}
main();
