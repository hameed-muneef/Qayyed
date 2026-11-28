import { useState } from 'react'
import { useLiveQuery } from 'dexie-react-hooks'
import { db, setSetting } from '../db'
import { resetDemo } from '../seed'
import { syncNow } from '../sync'
import { hasFeature } from '../lib/plans'
import { CURRENCIES, uid } from '../lib/format'
import { useNavigate } from 'react-router-dom'
import { downloadJson, downloadCsv } from '../lib/backup'
import { importAll } from '../db'
import { signOut, configured, supabase } from '../lib/supabase'
export const sha = async (t) => [...new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode('qayyed:' + t)))].map(b => b.toString(16).padStart(2, '0')).join('')
export default function SettingsPage({ s }) {
  const staff = useLiveQuery(() => db.staff.toArray(), [], [])
  const outbox = useLiveQuery(() => db.outbox.count(), [], 0)
  const [pin, setPin] = useState('')
  const [ph, setPh] = useState('')
  const [msg, setMsg] = useState('')
  const nav = useNavigate()
  return (
    <div className="p-4 flex flex-col gap-4">
      <h1 className="text-xl font-bold">الإعدادات</h1>
      <div className="card p-4 flex flex-col gap-2">
        <b>بيانات المحل</b>
        <input className="input" value={s.shopName} onChange={e => setSetting('shopName', e.target.value)} />
        <select className="input" value={s.baseCurrency} onChange={e => setSetting('baseCurrency', e.target.value)}>{Object.entries(CURRENCIES).map(([k, v]) => <option key={k} value={k}>{v.label}</option>)}</select>
      </div>
      <div className="card p-4 flex flex-col gap-2">
        <b>قفل التطبيق برمز سري (4 أرقام)</b>
        {s.pinHash ? <button className="btn bg-slate-100 text-base py-3" onClick={() => setSetting('pinHash', null)}>إلغاء القفل</button> : <>
          <input className="input num text-center" dir="ltr" inputMode="numeric" maxLength={4} placeholder="••••" value={pin} onChange={e => setPin(e.target.value.replace(/\D/g, ''))} />
          <button className="btn bg-navy text-white text-base py-3" disabled={pin.length !== 4} onClick={async () => { await setSetting('pinHash', await sha(pin)); setPin('') }}>تفعيل القفل</button></>}
        <p className="text-xs text-slate-600">القفل بالبصمة غير متوفر في هذه النسخة.</p>
      </div>
      <div className="card p-4 flex flex-col gap-2">
        <b>الموظفون</b>
        <p className="text-xs text-slate-500">الكاشير يسجّل عمليات فقط. لا يحذف ولا يعدّل ولا يرى مجموع الأرباح.</p>
        {staff.map(m => <div key={m.id} className="flex justify-between bg-slate-50 rounded-xl p-2"><span className="num">{m.phone}</span><span>كاشير</span></div>)}
        <input className="input num text-left" dir="ltr" placeholder="رقم هاتف الموظف" value={ph} onChange={e => setPh(e.target.value)} />
        <button className="btn bg-navy text-white text-base py-3" disabled={ph.length < 8} onClick={() => hasFeature(s.plan, 'staff') ? (db.staff.add({ id: uid(), phone: ph, role: 'cashier' }), setPh('')) : nav('/paywall?reason=feature')}>أضف كاشير (اشتراك بيزنس)</button>
        <div className="flex items-center justify-between pt-2"><span>شاهد التطبيق كما يراه</span>
          <div className="flex gap-1">{[['owner', 'المالك'], ['cashier', 'كاشير']].map(([k, l]) => <button key={k} onClick={() => setSetting('role', k)} className={`px-4 py-2 min-h-[44px] rounded-full text-sm ${s.role === k ? 'bg-navy text-white' : 'bg-slate-100'}`}>{l}</button>)}</div></div>
      </div>
      <div className="card p-4 flex flex-col gap-2">
        <b>بياناتك ملكك: احفظ نسخة منها</b>
        <p className="text-sm text-slate-500">كل بياناتك محفوظة في جوالك. {s.lastBackup ? <>آخر نسخة: <span className="num">{new Date(s.lastBackup).toLocaleDateString('en-GB')}</span></> : 'لم تحفظ نسخة بعد.'}</p>
        <button className="btn bg-slate-100 text-base py-3" onClick={downloadJson}>احفظ نسخة من بياناتك</button>
        <button className="btn bg-slate-100 text-base py-3" onClick={downloadCsv}>حمّل العمليات لـ Excel</button>
        <label className="btn bg-slate-100 text-base py-3 cursor-pointer">استرجع بياناتك من نسخة
          <input type="file" accept="application/json" hidden onChange={async e => { try { await importAll(JSON.parse(await e.target.files[0].text())); setMsg('تم الاسترجاع') } catch (er) { setMsg('هذا الملف ليس نسخة من قَيِّد') } }} /></label>
      </div>
      <div className="card p-4 flex flex-col gap-2">
        <b>الحفظ على الإنترنت</b>
        <div className="text-sm text-slate-500">عمليات تنتظر الحفظ: <span className="num">{outbox}</span>{s.lastSync && ` · آخر حفظ ${new Date(s.lastSync).toLocaleTimeString('en-GB')}`}</div>
        <button className="btn bg-slate-100 text-base py-3" onClick={async () => { const r = await syncNow(); setMsg(r.ok ? (r.demo ? 'وضع التجربة: لم يتم ربط الخادم' : 'تم الحفظ') : 'تعذر الحفظ: ' + r.reason) }}>احفظ الآن</button>
        {msg && <p className="text-sm">{msg}</p>}
      </div>
      <Feedback s={s} />
      <div className="card p-4 flex flex-col gap-2">
        <b>أدوات تجريبية</b>
        <div className="flex gap-2 flex-wrap">{['free', 'pro', 'business'].map(p => <button key={p} onClick={() => setSetting('plan', p)} className={`px-4 py-2 min-h-[44px] rounded-full text-sm ${s.plan === p ? 'bg-navy text-white' : 'bg-slate-100'}`}>باقة {p}</button>)}</div>
        <button className="btn bg-slate-100 text-base py-3" onClick={async () => { if (confirm('سيتم مسح كل بياناتك وإرجاع بيانات التجربة. متأكد؟')) { await resetDemo(); location.href = '/' } }}>إعادة البيانات التجريبية</button>
        <button className="btn bg-red-50 text-negd text-base py-3" onClick={async () => { await signOut(); setSetting('loggedIn', false) }}>تسجيل الخروج</button>
      </div>
    </div>
  )
}

function Feedback({ s }) {
  const [text, setText] = useState('')
  const [done, setDone] = useState(false)
  const send = async () => {
    const row = { id: uid(), text: text.trim(), createdAt: Date.now() }
    await db.feedback.add(row)
    if (configured && s.merchantId) { try { await supabase.from('feedback').insert({ id: row.id, merchant_id: s.merchantId, message: row.text }) } catch {} }
    setText(''); setDone(true); setTimeout(() => setDone(false), 4000)
  }
  return (
    <div className="card p-4 flex flex-col gap-2">
      <b>ما الذي يزعجك أو تتمنى إضافته؟</b>
      <textarea className="input" rows={3} placeholder="اكتب رأيك بكلمات بسيطة" value={text} onChange={e => setText(e.target.value)} />
      <button className="btn bg-navy text-white text-base py-3" disabled={text.trim().length < 3} onClick={send}>إرسال رأيي</button>
      {done && <p className="text-posd text-sm">شكرًا، وصل رأيك.</p>}
    </div>
  )
}
