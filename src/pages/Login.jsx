import { useState } from 'react'
import { Phone, Store, ShieldCheck, WifiOff, MessageCircle } from 'lucide-react'
import { LogoMark } from '../components'
import { setSetting } from '../db'
import { CURRENCIES } from '../lib/format'
import { configured, sendOtp, verifyOtp, ensureMerchant } from '../lib/supabase'
// With VITE_SUPABASE_URL/ANON_KEY set: real SMS OTP through Supabase Auth. Otherwise demo mode: any phone, code 123456.
export default function Login() {
  const [step, setStep] = useState(0)
  const [phone, setPhone] = useState('')
  const [code, setCode] = useState('')
  const [err, setErr] = useState('')
  const [busy, setBusy] = useState(false)
  const [user, setUser] = useState(null)
  const [shop, setShop] = useState({ shopName: 'محل البركة', businessType: 'بقالة', country: 'YE', baseCurrency: 'YER' })
  const finish = async () => {
    setBusy(true); setErr('')
    try {
      if (configured && user) await setSetting('merchantId', await ensureMerchant(user.id, { ...shop, phone }))
      for (const [k, v] of Object.entries({ ...shop, phone, loggedIn: true })) await setSetting(k, v)
    } catch (e) { setErr('تعذر إنشاء حساب المحل. تأكد من الإنترنت وحاول مرة أخرى.'); setBusy(false) }
  }
  const sendCode = async () => {
    setErr('')
    if (!configured) return setStep(1)
    setBusy(true)
    try { await sendOtp(phone); setStep(1) } catch (e) { setErr('تعذر إرسال الرمز. تأكد من الرقم (مع رمز الدولة) والإنترنت.') } finally { setBusy(false) }
  }
  const checkCode = async () => {
    setErr('')
    if (!configured) return code === '123456' ? setStep(2) : setErr('الرمز خطأ، جرّب مرة أخرى')
    setBusy(true)
    try { setUser(await verifyOtp(phone, code)); setStep(2) } catch (e) { setErr('الرمز خطأ أو انتهت مدته، جرّب مرة أخرى') } finally { setBusy(false) }
  }
  return (
    <div className="max-w-md mx-auto min-h-screen flex flex-col bg-white shadow-xl">
      <div className="hero text-white px-6 pt-14 pb-20 text-center relative overflow-hidden">
        <div className="absolute -top-10 -left-10 w-40 h-40 rounded-full bg-pos/20 blur-2xl" /><div className="absolute -bottom-10 -right-10 w-44 h-44 rounded-full bg-blue-400/20 blur-2xl" />
        <div className="relative"><div className="inline-block drop-shadow-xl"><LogoMark size={84} radius={0.3} /></div>
          <h1 className="text-4xl font-bold mt-4">قَيِّد</h1>
          <p className="text-slate-200 mt-1">حسابك محفوظ، وحقك مضمون</p>
          <div className="flex justify-center gap-2 mt-5 text-xs flex-wrap">
            <span className="glass rounded-full px-3 py-1.5 flex items-center gap-1"><WifiOff size={13} />يعمل بدون إنترنت</span>
            <span className="glass rounded-full px-3 py-1.5 flex items-center gap-1"><MessageCircle size={13} />تذكير واتساب</span>
            <span className="glass rounded-full px-3 py-1.5 flex items-center gap-1"><ShieldCheck size={13} />بياناتك لك</span></div></div>
      </div>
      <div className="flex-1 -mt-8 bg-white rounded-t-[2rem] px-6 pt-7 pb-8 flex flex-col gap-4 relative">
      {step === 0 && <>
        <label className="font-semibold">رقم الهاتف</label>
        <div className="relative"><Phone className="absolute start-3 top-3.5 text-slate-600" size={20} />
          <input className="input num text-left" style={{ paddingInlineStart: "2.75rem" }} dir="ltr" inputMode="tel" placeholder="+967 7XX XXX XXX" value={phone} onChange={e => setPhone(e.target.value)} /></div>
        {err && <p className="text-negd">{err}</p>}
        <button className="btn bg-navy text-white" disabled={phone.length < 8 || busy} onClick={sendCode}>{busy ? 'لحظة...' : 'أرسل لي الرمز'}</button>
      </>}
      {step === 1 && <>
        <label className="font-semibold">اكتب الرمز الذي وصلك{!configured && ' (للتجربة: 123456)'}</label>
        <input className="input text-center text-2xl tracking-widest num" dir="ltr" inputMode="numeric" maxLength={6} value={code} onChange={e => setCode(e.target.value)} />
        {err && <p className="text-negd">{err}</p>}
        <button className="btn bg-navy text-white" disabled={busy} onClick={checkCode}>تأكيد</button>
      </>}
      {step === 2 && <>
        <div className="flex items-center gap-2 font-bold text-lg"><Store />معلومات محلك</div>
        <input className="input" placeholder="اسم المحل" value={shop.shopName} onChange={e => setShop({ ...shop, shopName: e.target.value })} />
        <input className="input" placeholder="ماذا تبيع؟" value={shop.businessType} onChange={e => setShop({ ...shop, businessType: e.target.value })} />
        <select className="input" value={shop.country} onChange={e => setShop({ ...shop, country: e.target.value })}>
          <option value="YE">اليمن</option><option value="EG">مصر</option><option value="SA">السعودية</option><option value="AE">الإمارات</option></select>
        <select className="input" value={shop.baseCurrency} onChange={e => setShop({ ...shop, baseCurrency: e.target.value })}>
          {Object.entries(CURRENCIES).map(([k, v]) => <option key={k} value={k}>{v.label} ({k})</option>)}</select>
        {err && <p className="text-negd">{err}</p>}
        <button className="btn bg-posb text-white" disabled={busy} onClick={finish}>ابدأ</button>
      </>}
      </div>
    </div>
  )
}
