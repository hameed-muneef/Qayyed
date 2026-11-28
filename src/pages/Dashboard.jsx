import { useState, useMemo } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { useLiveQuery } from 'dexie-react-hooks'
import { Plus, Search, ArrowDownLeft, ArrowUpRight, UserPlus, Contact, X } from 'lucide-react'
import { db, addParty } from '../db'
import { summarize, isOverdue } from '../lib/balance'
import { fmt, fmtDate, CURRENCIES } from '../lib/format'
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
    <div className="p-4 flex flex-col gap-4">
      {canSeeTotals ? (
        <div className="card p-4">
          <div className="flex gap-1 mb-3 overflow-x-auto">
            {usedCurrencies.map(c => <button key={c} onClick={() => setCurrency(c)}
              className={`px-3 py-1 rounded-full text-sm font-semibold ${c === currency ? 'bg-navy text-white' : 'bg-slate-100 text-slate-600'}`}>{c}</button>)}
          </div>
          <div className="grid grid-cols-2 gap-3">
            <div className="rounded-xl bg-emerald-50 p-3"><div className="text-sm text-emerald-800 flex items-center gap-1"><ArrowDownLeft size={16} />لك عند العملاء</div>
              <div className="text-2xl font-bold text-pos"><span className="num">{fmt(sum.owedToMe)}</span></div></div>
            <div className="rounded-xl bg-red-50 p-3"><div className="text-sm text-red-800 flex items-center gap-1"><ArrowUpRight size={16} />عليك للموردين</div>
              <div className="text-2xl font-bold text-neg"><span className="num">{fmt(sum.iOwe)}</span></div></div>
          </div>
          <div className="mt-3 flex justify-between items-center border-t pt-3">
            <span className="font-semibold">صافي المركز ({CURRENCIES[currency]?.label})</span>
            <span className={`text-xl font-bold ${sum.net >= 0 ? 'text-pos' : 'text-neg'}`}><span className="num">{sum.net < 0 ? '-' : ''}{fmt(sum.net)}</span></span>
          </div>
        </div>
      ) : <div className="card p-4 text-slate-500 text-center">حساب كاشير: الإجماليات مخفية. يمكنك إضافة العمليات فقط.</div>}

      <div className="relative"><Search className="absolute start-3 top-3.5 text-slate-400" size={20} />
        <input className="input" style={{ paddingInlineStart: "2.75rem" }} placeholder="ابحث بالاسم أو الهاتف" value={q} onChange={e => setQ(e.target.value)} /></div>
      <div className="flex gap-2 overflow-x-auto pb-1">
        {FILTERS.map(([k, l]) => <button key={k} onClick={() => setF(k)}
          className={`px-4 py-2 rounded-full whitespace-nowrap font-semibold ${f === k ? 'bg-navy text-white' : 'bg-white border border-slate-200'}`}>{l}</button>)}
      </div>
      {s.plan === 'free' && <div className="text-xs text-slate-500">الباقة المجانية: <span className="num">{parties.length}/{FREE_LIMIT}</span> عميل</div>}

      <div className="flex flex-col gap-2">
        {rows.map(({ p, last, bal, overdue }) => (
          <Link key={p.id} to={`/party/${p.id}`} className="card p-3 flex items-center gap-3">
            <div className={`w-12 h-12 rounded-full flex items-center justify-center font-bold text-lg ${p.kind === 'supplier' ? 'bg-amber-100 text-amber-700' : 'bg-blue-100 text-navy-600'}`}>{p.name[0]}</div>
            <div className="flex-1 min-w-0">
              <div className="font-bold truncate">{p.name} {overdue && <span className="text-xs bg-red-100 text-neg rounded px-1.5 mr-1">متأخر</span>}</div>
              <div className="text-sm text-slate-500 truncate">{last ? `${last.description || (last.direction === 'gave' ? 'عليه' : 'له')} · ${fmtDate(last.txDate)}` : 'لا توجد عمليات'}</div>
            </div>
            <div className="text-left">{Object.entries(bal).filter(([, v]) => v !== 0).map(([c, v]) => (
              <div key={c} className={`font-bold ${v > 0 ? 'text-pos' : 'text-neg'}`}><span className="num">{fmt(v)}</span> <span className="text-xs">{c}</span></div>))}
              {Object.values(bal).every(v => v === 0) && <span className="text-slate-400 text-sm">مسدد</span>}</div>
          </Link>))}
        {rows.length === 0 && <p className="text-center text-slate-400 py-8">لا توجد نتائج</p>}
      </div>

      <button onClick={onPlus} aria-label="إضافة" className="no-print fixed bottom-20 left-4 w-16 h-16 rounded-full bg-pos text-white shadow-lg flex items-center justify-center"><Plus size={34} /></button>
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
      <div className="bg-white w-full max-w-xl mx-auto rounded-t-3xl p-5 flex flex-col gap-3" onClick={e => e.stopPropagation()}>
        <div className="flex justify-between items-center"><h2 className="text-xl font-bold flex items-center gap-2"><UserPlus />إضافة حساب</h2><button onClick={onClose}><X /></button></div>
        <div className="grid grid-cols-2 gap-2">
          {[['customer', 'عميل'], ['supplier', 'مورد']].map(([k, l]) => <button key={k} onClick={() => setV({ ...v, kind: k })}
            className={`btn ${v.kind === k ? 'bg-navy text-white' : 'bg-slate-100'}`}>{l}</button>)}</div>
        <input className="input" placeholder="الاسم" value={v.name} onChange={e => setV({ ...v, name: e.target.value })} />
        <input className="input num text-left" dir="ltr" inputMode="tel" placeholder="رقم الهاتف" value={v.phone} onChange={e => setV({ ...v, phone: e.target.value })} />
        {canPick && <button className="btn bg-slate-100" onClick={pick}><Contact />استيراد من جهات الاتصال</button>}
        <button className="btn bg-navy text-white" disabled={!v.name.trim()} onClick={async () => onDone(await addParty({ ...v, name: v.name.trim() }))}>حفظ</button>
      </div>
    </div>
  )
}
