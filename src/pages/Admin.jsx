import { useLiveQuery } from 'dexie-react-hooks'
import { useState } from 'react'
import { Link } from 'react-router-dom'
import { Users, TrendingUp, Wallet, Activity, Send, Check, X } from 'lucide-react'
import { db, setSetting, getSetting } from '../db'
import { fmt } from '../lib/format'
// Super Admin panel. DEMO: reads the local database plus fixed sample figures for other merchants.
// Production: call the admin_kpis() RPC and update payment_receipts / subscriptions under the is_admin() RLS policies.
const DEMO = { merchants: 1284, dau: 412, mau: 903, mrr: 3860, gmv: 18450000 }
export default function Admin() {
  const receipts = useLiveQuery(() => db.receipts.toArray(), [], [])
  const txs = useLiveQuery(() => db.transactions.toArray(), [], [])
  const [text, setText] = useState('')
  const [sent, setSent] = useState([])
  const approve = async (r, ok) => { await db.receipts.update(r.id, { status: ok ? 'approved' : 'rejected' }); if (ok) await setSetting('plan', r.plan) }
  const K = ({ i, l, v, c }) => <div className="card p-4"><div className="text-slate-500 text-sm flex items-center gap-1">{i}{l}</div><div className={`text-2xl font-bold ${c || ''}`}><span className="num">{v}</span></div></div>
  const gmv = DEMO.gmv
  return (
    <div className="max-w-3xl mx-auto p-4 flex flex-col gap-4">
      <div className="flex justify-between items-center"><h1 className="text-2xl font-bold">لوحة المدير · قَيِّد</h1><Link to="/" className="text-navy-600 underline inline-flex items-center min-h-[44px]">العودة للتطبيق</Link></div>
      <div className="grid grid-cols-2 md:grid-cols-3 gap-3">
        <K i={<Users size={16} />} l="عدد التجار" v={fmt(DEMO.merchants)} />
        <K i={<Activity size={16} />} l="نشطون اليوم" v={fmt(DEMO.dau)} />
        <K i={<Activity size={16} />} l="نشطون هذا الشهر" v={fmt(DEMO.mau)} />
        <K i={<TrendingUp size={16} />} l="دخل الاشتراكات الشهري" v={'$' + fmt(DEMO.mrr)} c="text-posd" />
        <K i={<Wallet size={16} />} l="مجموع المبالغ المسجلة" v={fmt(gmv)} />
        <K i={<Wallet size={16} />} l="إيصالات تنتظر المراجعة" v={receipts.filter(r => r.status === 'pending').length} c="text-amber-600" />
      </div>
      <div className="card p-4"><b>طلبات الاشتراك بالتحويل</b>
        {receipts.length === 0 && <p className="text-slate-600 text-sm mt-2">لا توجد طلبات. أرسل إيصالًا من صفحة الاشتراك لتجرّب.</p>}
        {receipts.map(r => <div key={r.id} className="flex items-center gap-3 border-b py-2">
          <img src={r.img} className="h-14 w-14 object-cover rounded" alt="" />
          <div className="flex-1 text-sm"><b>{r.method}</b> · {r.plan} · <span className="num">${r.amount}</span><div className="text-slate-500">{{ pending: 'تنتظر المراجعة', approved: 'تم التفعيل', rejected: 'مرفوض' }[r.status]}</div></div>
          {r.status === 'pending' && <><button className="btn bg-posb text-white py-2 px-3 text-sm" onClick={() => approve(r, true)}><Check size={16} />تفعيل</button>
            <button className="btn bg-red-50 text-negd py-2 px-3 text-sm" onClick={() => approve(r, false)}><X size={16} /></button></>}
        </div>)}</div>
      <div className="card p-4 flex flex-col gap-2"><b>رسالة لكل التجار</b>
        <textarea className="input" rows={3} placeholder="اكتب الرسالة" value={text} onChange={e => setText(e.target.value)} />
        <button className="btn bg-navy text-white text-base py-3" disabled={!text} onClick={() => { setSent([text, ...sent]); setText('') }}><Send size={18} />إرسال (تجريبي)</button>
        {sent.map((t, i) => <div key={i} className="text-sm bg-slate-50 rounded p-2">{t}</div>)}</div>
    </div>
  )
}
