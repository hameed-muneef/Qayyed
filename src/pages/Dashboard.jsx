import { useState, useMemo } from 'react'
import { Avatar, AnimatedNumber, EmptyIllustration } from '../components'
import { Link, useNavigate } from 'react-router-dom'
import { useLiveQuery } from 'dexie-react-hooks'
import { Plus, Search, ArrowDownLeft, ArrowUpRight, UserPlus, Contact, X, MessageCircle, CalendarClock, Sparkles, Users } from 'lucide-react'
import { db, addParty, setSetting } from '../db'
import { reminderText, waLink } from '../lib/whatsapp'
import { summarize, isOverdue } from '../lib/balance'
import { fmt, fmtDate, CURRENCIES, today } from '../lib/format'
import { canAddCustomer, FREE_LIMIT } from '../lib/plans'

const FILTERS = [['all', 'الكل'], ['customer', 'العملاء'], ['supplier', 'الموردون'], ['overdue', 'متأخر'], ['settled', 'مسدد']]

export default function Dashboard({ s }) {
  const parties = useLiveQuery(() => db.parties.toArray(), [], [])
  const txs = useLiveQuery(() => db.transactions.toArray(), [], [])
  const [q, setQ] = useState('')
  const [f, setF] = useState('all')
  const [currency, setCurrency] = useState(s.baseCurrency)
  const [sheet, setSheet] = useState(false)
  const nav = useNavigate()
  const sum = useMemo(() => summarize(parties, txs, currency), [parties, txs, currency])
  const usedCurrencies = useMemo(() => [...new Set([s.baseCurrency, ...txs.map(t => t.currency)])], [txs, s.baseCurrency])
  const canSeeTotals = s.role === 'owner'
  const todayStr = today()
  const day = useMemo(() => {
    const mine = txs.filter(t => !t.deletedAt && t.txDate === todayStr && t.currency === currency)
    const gave = mine.filter(t => t.direction === 'gave').reduce((a, t) => a + t.amount, 0)
    const took = mine.filter(t => t.direction === 'took').reduce((a, t) => a + t.amount, 0)
    const due = parties.map(p => {
      const bal = txs.filter(t => t.partyId === p.id && !t.deletedAt && t.currency === currency).reduce((a, t) => a + (t.direction === 'gave' ? t.amount : -t.amount), 0)
      const dues = txs.filter(t => t.partyId === p.id && !t.deletedAt && t.direction === 'gave' && t.dueDate && t.dueDate <= todayStr).map(t => t.dueDate).sort()
      return { p, bal, first: dues[0] }
    }).filter(r => r.bal > 0 && r.first).sort((a, b) => a.first.localeCompare(b.first))
    return { count: mine.length, gave, took, due }
  }, [txs, parties, currency, todayStr])
  const remind = (r) => window.open(waLink(r.p.phone, reminderText({ name: r.p.name, shop: s.shopName, amount: r.bal, currency }), s.country === 'EG' ? '20' : s.country === 'YE' ? '967' : ''), '_blank')

  const rows = useMemo(() => parties.map(p => {
    const mine = txs.filter(t => t.partyId === p.id && !t.deletedAt).sort((a, b) => b.txDate.localeCompare(a.txDate) || b.createdAt - a.createdAt)
    const bal = {}
    mine.forEach(t => { bal[t.currency] = (bal[t.currency] || 0) + (t.direction === 'gave' ? t.amount : -t.amount) })
    return { p, last: mine[0], bal, overdue: isOverdue(p.id, txs), settled: mine.length > 0 && Object.values(bal).every(v => v === 0) }
  }).filter(r => {
    const t = q.trim().toLowerCase()
    if (t && !(r.p.name.toLowerCase().includes(t) || (r.p.phone || '').includes(t))) return false
    if (f === 'customer' || f === 'supplier') return r.p.kind === f
    if (f === 'overdue') return r.overdue
    if (f === 'settled') return r.settled
    return true
  }).sort((a, b) => (b.last?.createdAt || 0) - (a.last?.createdAt || 0)), [parties, txs, q, f])

  const onPlus = () => canAddCustomer(s.plan, parties.length) ? setSheet(true) : nav('/paywall?reason=limit')

  return (
    <div className="page px-4 pb-40 flex flex-col gap-4 -mt-14 relative z-10">
      {canSeeTotals ? (
        <div className="card p-4 shadow-lg">
          <div className="flex gap-2 mb-4 overflow-x-auto">
            {usedCurrencies.map(c => <button key={c} onClick={() => setCurrency(c)}
              className={`px-4 py-2 min-h-[44px] rounded-full text-sm font-bold transition ${c === currency ? 'bg-navy text-white shadow' : 'bg-slate-100 text-slate-600'}`}>{c}</button>)}
          </div>
          <div className="text-sm text-slate-500">الصافي ({CURRENCIES[currency]?.label})</div>
          <div className={`num-xl ${sum.net >= 0 ? 'text-posd' : 'text-negd'}`}>{sum.net < 0 && <span className="num">-</span>}<AnimatedNumber value={Math.abs(sum.net)} /></div>
          <div className="grid grid-cols-2 gap-3 mt-4">
            <div className="rounded-2xl bg-emerald-50 p-3 border border-emerald-100"><div className="text-sm text-emerald-900 flex items-center gap-1.5"><span className="w-6 h-6 rounded-full bg-pos/20 flex items-center justify-center"><ArrowDownLeft size={14} className="text-posd" /></span>تقبض من العملاء</div>
              <div className="text-2xl font-bold text-posd mt-1"><AnimatedNumber value={sum.owedToMe} /></div></div>
            <div className="rounded-2xl bg-red-50 p-3 border border-red-100"><div className="text-sm text-red-900 flex items-center gap-1.5"><span className="w-6 h-6 rounded-full bg-neg/20 flex items-center justify-center"><ArrowUpRight size={14} className="text-negd" /></span>تدفع للموردين</div>
              <div className="text-2xl font-bold text-negd mt-1"><AnimatedNumber value={sum.iOwe} /></div></div>
          </div>
        </div>
      ) : <div className="card p-4 text-slate-500 text-center">أنت داخل بحساب كاشير: تقدر تسجّل عمليات فقط.</div>}

      {canSeeTotals && txs.length > 0 && (!s.lastBackup || Date.now() - s.lastBackup > 7 * 86400000) && (
        <Link to="/settings" className="rounded-2xl bg-amber-50 border border-amber-200 p-3 text-sm flex items-center gap-2 min-h-[48px]">
          <span className="text-amber-700 font-bold">احفظ نسخة من بياناتك</span><span className="text-slate-600">{s.lastBackup ? 'مرّ أكثر من أسبوع على آخر نسخة.' : 'لم تحفظ نسخة بعد.'}</span></Link>)}
      {canSeeTotals && (
        <div className="card p-4">
          <div className="flex items-center gap-2 font-bold mb-2"><CalendarClock size={20} className="text-navy-600" />اليوم</div>
          {day.count === 0 ? <p className="text-slate-500 text-sm">لم تسجّل شيئًا اليوم بعد. بعد أول عملية يظهر ملخص يومك هنا.</p> :
            <p className="text-sm text-slate-600">سجّلت <b className="num">{day.count}</b> عملية: أعطيت <b className="text-negd num">{fmt(day.gave)}</b> وأخذت <b className="text-posd num">{fmt(day.took)}</b> ({currency})</p>}
          {day.due.length > 0 && <div className="mt-3 border-t pt-3"><div className="text-sm font-semibold mb-1">وقت تحصيل ديونهم</div>
            {day.due.slice(0, 3).map(r => (
              <div key={r.p.id} className="flex items-center gap-2 py-1">
                <Link to={`/party/${r.p.id}`} className="flex-1 min-w-0"><div className="font-bold truncate">{r.p.name}</div>
                  <div className="text-xs text-slate-500">{r.first < todayStr ? 'تأخر منذ ' : 'موعده '}{fmtDate(r.first)}</div></Link>
                <span className="font-bold text-posd"><span className="num">{fmt(r.bal)}</span></span>
                {r.p.phone && <button onClick={() => remind(r)} aria-label={`تذكير ${r.p.name} على واتساب`} className="w-12 h-12 rounded-full bg-posb text-white flex items-center justify-center"><MessageCircle size={22} /></button>}
              </div>))}</div>}
        </div>)}
      {!s.coachDismissed && (
        <div className="rounded-2xl hero text-white p-4 relative shadow-lg">
          <button className="absolute top-2 left-2 w-10 h-10 flex items-center justify-center text-white/70" aria-label="إغلاق" onClick={() => setSetting('coachDismissed', true)}><X size={18} /></button>
          <div className="font-bold flex items-center gap-2 mb-2"><Sparkles size={18} className="text-amber-300" />ابدأ في 3 خطوات</div>
          <ol className="text-sm space-y-1 text-white/90 list-decimal pr-5">
            <li>اضغط الزر الأخضر <b>+</b> وأضف عميلًا</li>
            <li>افتح العميل واضغط <b>أعطيت</b> إذا أخذ بضاعة بدين، أو <b>أخذت</b> إذا دفع لك</li>
            <li>اضغط <b>تذكير واتساب</b> ليدفع لك</li>
          </ol>
          <div className="text-xs mt-2 text-white/70">له = أخضر (دفعة وصلتك). عليه = أحمر (دين جديد).</div>
        </div>)}
      <div className="relative"><Search className="absolute start-3 top-3.5 text-slate-600" size={20} />
        <input className="input" style={{ paddingInlineStart: "2.75rem" }} placeholder="ابحث بالاسم أو الهاتف" value={q} onChange={e => setQ(e.target.value)} /></div>
      <div className="flex gap-2 overflow-x-auto pb-1">
        {FILTERS.map(([k, l]) => <button key={k} onClick={() => setF(k)}
          className={`px-4 py-3 rounded-full whitespace-nowrap font-semibold ${f === k ? 'bg-navy text-white' : 'bg-white border border-slate-200'}`}>{l}</button>)}
      </div>
      {s.plan === 'free' && <div className="text-xs text-slate-500">المجاني: <span className="num">{parties.length}/{FREE_LIMIT}</span> عميل</div>}

      <div className="flex flex-col gap-2">
        {rows.map(({ p, last, bal, overdue }) => (
          <Link key={p.id} to={`/party/${p.id}`} className="card p-3 flex items-center gap-3 min-h-[72px] pressable">
            <Avatar name={p.name} supplier={p.kind === 'supplier'} />
            <div className="flex-1 min-w-0">
              <div className="font-bold truncate">{p.name} {overdue && <span className="text-xs bg-red-100 text-negd rounded px-1.5 mr-1">متأخر</span>}</div>
              <div className="text-sm text-slate-500 truncate">{last ? `${last.description || (last.direction === 'gave' ? 'عليه' : 'له')} · ${fmtDate(last.txDate)}` : 'لا توجد عمليات'}</div>
            </div>
            <div className="text-left">{Object.entries(bal).filter(([, v]) => v !== 0).map(([c, v]) => (
              <div key={c} className={`font-bold ${v > 0 ? 'text-posd' : 'text-negd'}`}><span className="num">{fmt(v)}</span> <span className="text-xs">{c}</span></div>))}
              {Object.values(bal).every(v => v === 0) && <span className="text-slate-600 text-sm">مسدد</span>}</div>
          </Link>))}
        {rows.length === 0 && (parties.length === 0 ?
          <div className="text-center py-10"><EmptyIllustration /><p className="font-bold text-lg mt-2">لا يوجد عملاء بعد</p>
            <p className="text-slate-500 text-sm mb-4">اكتب اسم أول عميل وسجّل دينه. كل شيء يُحفظ في جوالك حتى بدون إنترنت.</p>
            <button className="btn bg-posb text-white mx-auto" onClick={onPlus}><Plus />أضف أول عميل</button></div> :
          <p className="text-center text-slate-600 py-8">لا توجد نتائج</p>)}
      </div>

      <button onClick={onPlus} aria-label="إضافة" className="no-print fixed bottom-24 left-4 w-16 h-16 rounded-full bg-posb text-white shadow-[0_12px_24px_-6px_rgba(5,150,105,.6)] flex items-center justify-center pressable"><Plus size={34} /></button>
      {sheet && <AddSheet onClose={() => setSheet(false)} onDone={(p) => { setSheet(false); nav(`/party/${p.id}`) }} />}
    </div>
  )
}

function AddSheet({ onClose, onDone }) {
  const [v, setV] = useState({ name: '', phone: '', kind: 'customer' })
  const canPick = 'contacts' in navigator && 'ContactsManager' in window
  const pick = async () => {
    try { const [c] = await navigator.contacts.select(['name', 'tel']); if (c) setV({ ...v, name: c.name?.[0] || '', phone: c.tel?.[0] || '' }) } catch {}
  }
  return (
    <div className="fixed inset-0 bg-black/40 z-30 flex items-end" onClick={onClose}>
      <div className="sheet bg-white w-full max-w-xl mx-auto rounded-t-3xl p-5 flex flex-col gap-3" onClick={e => e.stopPropagation()}>
        <div className="flex justify-between items-center"><h2 className="text-xl font-bold flex items-center gap-2"><UserPlus />إضافة عميل أو مورد</h2><button onClick={onClose}><X /></button></div>
        <div className="grid grid-cols-2 gap-2">
          {[['customer', 'عميل'], ['supplier', 'مورد']].map(([k, l]) => <button key={k} onClick={() => setV({ ...v, kind: k })}
            className={`btn ${v.kind === k ? 'bg-navy text-white' : 'bg-slate-100'}`}>{l}</button>)}</div>
        <input className="input" placeholder="الاسم" value={v.name} onChange={e => setV({ ...v, name: e.target.value })} />
        <input className="input num text-left" dir="ltr" inputMode="tel" placeholder="رقم الهاتف" value={v.phone} onChange={e => setV({ ...v, phone: e.target.value })} />
        {canPick && <button className="btn bg-slate-100" onClick={pick}><Contact />اختر من جهات الاتصال</button>}
        <button className="btn bg-navy text-white" disabled={!v.name.trim()} onClick={async () => onDone(await addParty({ ...v, name: v.name.trim() }))}>حفظ</button>
      </div>
    </div>
  )
}
