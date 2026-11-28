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
        <b>قفل التطبيق (رمز من 4 أرقام)</b>
        {s.pinHash ? <button className="btn bg-slate-100 text-base py-3" onClick={() => setSetting('pinHash', null)}>إلغاء القفل</button> : <>
          <input className="input num text-center" dir="ltr" inputMode="numeric" maxLength={4} placeholder="••••" value={pin} onChange={e => setPin(e.target.value.replace(/\D/g, ''))} />
          <button className="btn bg-navy text-white text-base py-3" disabled={pin.length !== 4} onClick={async () => { await setSetting('pinHash', await sha(pin)); setPin('') }}>تفعيل القفل</button></>}
        <p className="text-xs text-slate-400">البصمة (WebAuthn) غير مفعلة في هذه النسخة.</p>
      </div>
      <div className="card p-4 flex flex-col gap-2">
        <b>الموظفون والصلاحيات</b>
        <p className="text-xs text-slate-500">الكاشير يضيف عمليات فقط. لا يحذف ولا يعدل ولا يرى الإجماليات.</p>
        {staff.map(m => <div key={m.id} className="flex justify-between bg-slate-50 rounded-xl p-2"><span className="num">{m.phone}</span><span>كاشير</span></div>)}
        <input className="input num text-left" dir="ltr" placeholder="هاتف الموظف" value={ph} onChange={e => setPh(e.target.value)} />
        <button className="btn bg-navy text-white text-base py-3" disabled={ph.length < 8} onClick={() => hasFeature(s.plan, 'staff') ? (db.staff.add({ id: uid(), phone: ph, role: 'cashier' }), setPh('')) : nav('/paywall?reason=feature')}>إضافة كاشير (باقة بيزنس)</button>
        <div className="flex items-center justify-between pt-2"><span>عرض التطبيق كـ</span>
          <div className="flex gap-1">{[['owner', 'المالك'], ['cashier', 'كاشير']].map(([k, l]) => <button key={k} onClick={() => setSetting('role', k)} className={`px-3 py-1 rounded-full text-sm ${s.role === k ? 'bg-navy text-white' : 'bg-slate-100'}`}>{l}</button>)}</div></div>
      </div>
      <div className="card p-4 flex flex-col gap-2">
        <b>بياناتك ملكك: نسخة احتياطية وتصدير</b>
        <p className="text-sm text-slate-500">كل بياناتك محفوظة على جهازك أولًا. {s.lastBackup ? <>آخر نسخة احتياطية: <span className="num">{new Date(s.lastBackup).toLocaleDateString('en-GB')}</span></> : 'لم تنزّل نسخة احتياطية بعد.'}</p>
        <button className="btn bg-slate-100 text-base py-3" onClick={downloadJson}>تنزيل نسخة احتياطية (JSON)</button>
        <button className="btn bg-slate-100 text-base py-3" onClick={downloadCsv}>تصدير العمليات (CSV / Excel)</button>
        <label className="btn bg-slate-100 text-base py-3 cursor-pointer">استعادة من نسخة احتياطية
          <input type="file" accept="application/json" hidden onChange={async e => { try { await importAll(JSON.parse(await e.target.files[0].text())); setMsg('تمت الاستعادة') } catch (er) { setMsg('ملف غير صالح') } }} /></label>
      </div>
      <div className="card p-4 flex flex-col gap-2">
        <b>المزامنة</b>
        <div className="text-sm text-slate-500">عمليات بانتظار الرفع: <span className="num">{outbox}</span>{s.lastSync && ` · آخر مزامنة ${new Date(s.lastSync).toLocaleTimeString('en-GB')}`}</div>
        <button className="btn bg-slate-100 text-base py-3" onClick={async () => { const r = await syncNow(); setMsg(r.ok ? (r.demo ? 'وضع تجريبي: لم يتم ضبط Supabase' : 'تمت المزامنة') : 'تعذرت المزامنة: ' + r.reason) }}>مزامنة الآن</button>
        {msg && <p className="text-sm">{msg}</p>}
      </div>
      <div className="card p-4 flex flex-col gap-2">
        <b>أدوات تجريبية</b>
        <div className="flex gap-2 flex-wrap">{['free', 'pro', 'business'].map(p => <button key={p} onClick={() => setSetting('plan', p)} className={`px-3 py-1 rounded-full text-sm ${s.plan === p ? 'bg-navy text-white' : 'bg-slate-100'}`}>باقة {p}</button>)}</div>
        <button className="btn bg-slate-100 text-base py-3" onClick={async () => { if (confirm('مسح كل البيانات وإعادة البيانات التجريبية؟')) { await resetDemo(); location.href = '/' } }}>إعادة البيانات التجريبية</button>
        <button className="btn bg-red-50 text-negd text-base py-3" onClick={() => setSetting('loggedIn', false)}>تسجيل الخروج</button>
      </div>
    </div>
  )
}
