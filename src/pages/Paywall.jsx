import { useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useLiveQuery } from 'dexie-react-hooks'
import { Check, Crown, Upload } from 'lucide-react'
import { db, setSetting } from '../db'
import { PLANS, WALLETS, FREE_LIMIT } from '../lib/plans'
import { uid } from '../lib/format'

export default function Paywall({ s }) {
  const [sp] = useSearchParams()
  const reason = sp.get('reason')
  const [pick, setPick] = useState({ plan: 'pro', period: 'yearly' })
  const [pay, setPay] = useState(false)
  const receipts = useLiveQuery(() => db.receipts.toArray(), [], [])
  const price = pick.plan === 'pro' ? (pick.period === 'yearly' ? PLANS.pro.yearly : PLANS.pro.monthly) : PLANS.business.monthly
  const wallets = WALLETS[s.country === 'EG' ? 'EG' : 'YE']
  return (
    <div className="p-4 flex flex-col gap-4">
      <div className="rounded-2xl bg-navy text-white p-5 text-center">
        <Crown className="mx-auto text-amber-300" size={40} />
        <h1 className="text-2xl font-bold mt-2">{reason === 'limit' ? `وصلت إلى ${FREE_LIMIT} عميل` : 'ارتقِ بحسابك'}</h1>
        <p className="text-slate-300 mt-1">{reason === 'limit' ? 'حقوقك تكبر مع محلك. فعّل برو وأضف عملاء بلا حدود، ولا تخسر دينًا واحدًا بعد اليوم.' : 'كشوف حساب PDF، تذكيرات واتساب، وعملات متعددة. كل ما يحفظ حقك.'}</p>
        <p className="text-xs text-slate-400 mt-2">الباقة الحالية: {PLANS[s.plan].name}</p>
      </div>
      {['pro', 'business'].map(k => (
        <button key={k} onClick={() => setPick({ ...pick, plan: k })} className={`card p-4 text-right border-2 ${pick.plan === k ? 'border-posb' : 'border-transparent'}`}>
          <div className="flex justify-between"><b className="text-xl">{PLANS[k].name}</b>
            <span className="font-bold"><span className="num">${k === 'pro' ? '5' : '12'}</span> / شهر{k === 'pro' && <span className="text-xs text-posd mr-2">أو <span className="num">$45</span> / سنة (وفّر 25%)</span>}</span></div>
          <ul className="mt-2 text-sm text-slate-600">{PLANS[k].features.map(f => <li key={f} className="flex gap-1"><Check size={16} className="text-posd" />{f}</li>)}</ul>
        </button>))}
      {pick.plan === 'pro' && <div className="flex gap-2">{[['monthly', 'شهري'], ['yearly', 'سنوي']].map(([k, l]) => <button key={k} onClick={() => setPick({ ...pick, period: k })} className={`flex-1 btn text-base py-2 ${pick.period === k ? 'bg-navy text-white' : 'bg-slate-100'}`}>{l}</button>)}</div>}
      <button className="btn bg-posb text-white" onClick={() => setPay(true)}>اشترك الآن · <span className="num">${price}</span></button>
      {pay && <div className="card p-4 flex flex-col gap-3">
        <h2 className="font-bold">طريقة الدفع</h2>
        <button className="btn bg-slate-100 text-base py-3" onClick={() => alert('الدفع بالبطاقة عبر Stripe / Paymob / Moyasar يتطلب تفعيل مفاتيح المزود في الخادم (غير مفعّل في النسخة التجريبية).')}>بطاقة (Stripe / Paymob / Moyasar)</button>
        <div className="font-semibold">أو حوّل يدويًا، ثم ارفع صورة الإيصال:</div>
        {wallets.map(w => <div key={w.id} className="flex justify-between bg-slate-50 rounded-xl p-3"><b>{w.name}</b><span className="num">{w.number}</span></div>)}
        <Receipt wallets={wallets} amount={price} pick={pick} />
      </div>}
      {receipts.length > 0 && <div className="card p-4"><b>طلباتك</b>{receipts.map(r => <div key={r.id} className="text-sm flex justify-between mt-1"><span>{r.plan} · <span className="num">${r.amount}</span></span><span>{{ pending: 'قيد المراجعة', approved: 'مفعّل', rejected: 'مرفوض' }[r.status]}</span></div>)}</div>}
      <button className="text-xs text-slate-400" onClick={() => setSetting('plan', 'free')}>(تجريبي) العودة إلى المجاني</button>
    </div>
  )
}
function Receipt({ wallets, amount, pick }) {
  const [m, setM] = useState(wallets[0].id)
  const [img, setImg] = useState('')
  const [done, setDone] = useState(false)
  const read = (f) => { if (!f) return; const r = new FileReader(); r.onload = () => setImg(r.result); r.readAsDataURL(f) }
  if (done) return <p className="text-posd font-bold text-center">تم إرسال الإيصال. سيتم تفعيل اشتراكك بعد المراجعة.</p>
  return <>
    <select className="input" value={m} onChange={e => setM(e.target.value)}>{wallets.map(w => <option key={w.id} value={w.id}>{w.name}</option>)}</select>
    <label className="btn bg-slate-100 text-base py-3 cursor-pointer"><Upload size={20} />{img ? 'تم اختيار الإيصال' : 'رفع صورة التحويل'}<input hidden type="file" accept="image/*" onChange={e => read(e.target.files[0])} /></label>
    <button className="btn bg-navy text-white" disabled={!img} onClick={async () => { await db.receipts.add({ id: uid(), method: m, plan: pick.plan, period: pick.plan === 'pro' ? pick.period : 'monthly', amount, img, status: 'pending', createdAt: Date.now() }); setDone(true) }}>إرسال الإيصال</button>
  </>
}
