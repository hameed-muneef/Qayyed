const $ = (id) => document.getElementById(id);
const api = async (path, body) => {
  const r = await fetch(path, body === undefined ? {} : { method: 'POST', headers: { 'Content-Type': 'application/json', 'X-Requested-With': 'qayyid' }, body: JSON.stringify(body) });
  let j = {}; try { j = await r.json(); } catch {}
  if (!r.ok) { const e = new Error(j.error || 'خطأ'); e.status = r.status; throw e; } return j;
};
const D = (d) => '\u2066' + d + '\u2069';
const el = (tag, text, cls) => { const e = document.createElement(tag); if (text !== undefined) e.textContent = text; if (cls) e.className = cls; return e; };
let plans = null;
async function boot() {
  for (const s of ['login', 'setup', 'app', 'lockbtn']) $(s).classList.add('hidden');
  const st = await api('/api/state');
  if (st.loginRequired && !st.authed) return $('login').classList.remove('hidden');
  if (!st.unlocked) {
    $('setup').classList.remove('hidden');
    $('setuptitle').textContent = st.hasKey ? 'فتح المفتاح الخاص' : 'أول مرة: إنشاء المفتاح الخاص';
    $('setuphelp').textContent = st.hasKey ? 'اكتب كلمة السر اللي اخترتها. بتفضل في ذاكرة البرنامج بس لحد ما تقفل.' : 'هيتعمل زوج مفاتيح على جهازك. المفتاح الخاص بيتخزن مشفر بكلمة السر في مجلد البيانات، ومايتبعتش لأي حد. خد نسختين احتياطي من المجلد.';
    $('confirmrow').classList.toggle('hidden', st.hasKey); return;
  }
  $('app').classList.remove('hidden'); $('lockbtn').classList.remove('hidden');
  await loadPlans(); showTab('issue');
}
async function loadPlans() {
  plans = await api('/api/plans'); const sel = $('iplan'); sel.replaceChildren();
  for (const [k, v] of Object.entries(plans.plans)) { const o = el('option', v.label + (v.lifetime ? '' : ' - ' + v.days + ' يوم') + ' - ' + v.price + ' ' + plans.currencyLabel); o.value = k; sel.append(o); }
  const c = el('option', 'مدة مخصصة (عدد أيام)'); c.value = 'custom'; sel.append(c); toggleCustom();
}
const toggleCustom = () => $('customrow').classList.toggle('hidden', $('iplan').value !== 'custom');
function showTab(t) {
  document.querySelectorAll('.pane').forEach((p) => p.classList.add('hidden')); $('t-' + t).classList.remove('hidden');
  document.querySelectorAll('.tab').forEach((b) => b.classList.toggle('on', b.dataset.t === t));
  if (t === 'report') loadReport(); if (t === 'plans') renderPlans(); if (t === 'backup') api('/api/public').then((j) => { $('pub').value = j.text || ''; }).catch(() => {});
}
async function copy(text, msgEl) {
  try { await navigator.clipboard.writeText(text); } catch { const t = el('textarea'); t.value = text; document.body.append(t); t.select(); document.execCommand('copy'); t.remove(); }
  msgEl.textContent = 'تم النسخ'; setTimeout(() => { msgEl.textContent = ''; }, 2500);
}
let last = null;
async function handle(fn, errEl) { errEl.textContent = ''; try { return await fn(); } catch (e) { if (e.status === 401) return boot(); errEl.textContent = e.message; } }
$('dologin').onclick = () => handle(async () => { await api('/api/login', { password: $('lpw').value }); $('lpw').value = ''; await boot(); }, $('lerr'));
$('dosetup').onclick = () => handle(async () => { await api('/api/setup', { passphrase: $('spw').value, confirm: $('spw2').value }); $('spw').value = ''; $('spw2').value = ''; await boot(); }, $('serr'));
$('lock').onclick = async () => { await api('/api/lock', {}); boot(); };
document.querySelectorAll('.tab').forEach((b) => { b.onclick = () => showTab(b.dataset.t); });
$('iplan').onchange = toggleCustom;
$('doissue').onclick = () => handle(async () => {
  const b = { device: $('idev').value, mode: $('imode').value, plan: $('iplan').value, note: $('inote').value };
  if (b.plan === 'custom') { b.days = Number($('idays').value); b.price = Number($('iprice').value || 0); }
  last = await api('/api/issue', b); $('rtitle').textContent = last.label + ' - ' + (last.life ? 'مدى الحياة' : 'ينتهي ' + D(last.expDate)) + ' - سعر مسجل ' + last.price + ' ' + last.currencyLabel;
  $('rmsg').value = last.message; $('result').classList.remove('hidden');
}, $('ierr'));
$('copymsg').onclick = () => last && copy(last.message, $('copied')); $('copykey').onclick = () => last && copy(last.token, $('copied'));
let lastMove = null;
$('domove').onclick = () => handle(async () => { lastMove = await api('/api/move', { from: $('mfrom').value, to: $('mto').value, note: $('mnote').value }); $('mmsg').value = lastMove.message; $('mresult').classList.remove('hidden'); }, $('merr'));
$('copymove').onclick = () => lastMove && copy(lastMove.message, $('merr'));
async function loadReport() {
  const j = await api('/api/report?soon=' + encodeURIComponent($('soon').value || 7)); const s = $('sum'); s.replaceChildren();
  s.append(el('span', 'الإجمالي: ' + j.total + ' هاتف')); for (const [k, v] of Object.entries(j.counts)) s.append(el('span', k + ': ' + v));
  for (const [k, v] of Object.entries(j.byPlan)) s.append(el('span', k + ' × ' + v));
  s.append(el('span', 'المبالغ المسجلة: ' + (j.money.map((m) => m.amount + ' ' + m.label).join(' + ') || '0') + ' (من السجل فقط)'));
  const tb = $('tbl').tBodies[0]; tb.replaceChildren();
  for (const r of j.rows) { const h = r.history[r.history.length - 1]; const tr = el('tr');
    tr.append(el('td', r.device), el('td', r.status, 'st-' + r.status.replace(/ /g, '-')), el('td', r.life ? 'بدون انتهاء' : D(r.expDate)), el('td', r.life ? '-' : (r.daysLeft > 0 ? r.daysLeft + ' يوم' : 'منتهي')), el('td', r.trialUsed ? 'اتعملت' : 'لا'), el('td', (h.label || h.plan) + ' (' + D(h.at) + ')' + (h.note ? ' - ' + h.note : '') + (r.moved ? ' - نُقل' : ''))); tr.firstChild.dir = 'ltr'; tb.append(tr); }
}
$('reload').onclick = loadReport; $('soon').onchange = loadReport;
function planRow(k, v) {
  const tr = el('tr'); const mk = (val, type, w) => { const i = el('input'); i.type = type; i.value = val; if (w) i.style.width = w; const td = el('td'); td.append(i); tr.append(td); return i; };
  const key = mk(k, 'text', '90px'); key.dir = 'ltr'; const label = mk(v.label, 'text'); const days = mk(v.days, 'number', '80px'); const price = mk(v.price, 'number', '90px');
  const sel = el('select'); for (const [val, t] of [['', 'عادي'], ['trial', 'تجربة'], ['lifetime', 'مدى الحياة']]) { const o = el('option', t); o.value = val; sel.append(o); } sel.value = v.trial ? 'trial' : v.lifetime ? 'lifetime' : ''; const td = el('td'); td.append(sel); tr.append(td);
  const del = el('button', 'حذف', 'ghost'); del.onclick = () => tr.remove(); const td2 = el('td'); td2.append(del); tr.append(td2);
  tr.get = () => ({ key: key.value.trim(), v: { label: label.value, days: Number(days.value), price: Number(price.value), trial: sel.value === 'trial', lifetime: sel.value === 'lifetime' } });
  return tr;
}
async function renderPlans() {
  plans = await api('/api/plans'); $('pcur').value = plans.currency; $('pgrace').value = plans.grace_days;
  const tb = $('ptbl').tBodies[0]; tb.replaceChildren(); for (const [k, v] of Object.entries(plans.plans)) tb.append(planRow(k, v));
}
$('addplan').onclick = () => $('ptbl').tBodies[0].append(planRow('new_plan', { label: 'خطة جديدة', days: 30, price: 0 }));
$('saveplans').onclick = () => handle(async () => {
  $('pok').textContent = ''; const out = {}; for (const tr of $('ptbl').tBodies[0].rows) { const g = tr.get(); out[g.key] = g.v; }
  await api('/api/plans', { grace_days: Number($('pgrace').value), currency: $('pcur').value, plans: out }); $('pok').textContent = 'تم الحفظ'; await loadPlans();
}, $('perr'));
boot().catch((e) => { document.body.append(el('p', 'تعذر الاتصال بالبرنامج: ' + e.message, 'err')); });
