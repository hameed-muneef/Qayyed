import { useState, useMemo } from 'react'
import { useParams, Link, useNavigate } from 'react-router-dom'
import { useLiveQuery } from 'dexie-react-hooks'
import { ArrowRight, Phone, MessageCircle, FileText, Camera, Trash2, Pencil, X, History } from 'lucide-react'
import { db, addTx, editTx, deleteTx, undoCreate } from '../db'
import { showToast } from '../toast'
import { withRunning, balancesByCurrency } from '../lib/balance'
import { fmt, fmtDate, today, CURRENCIES, cur } from '../lib/format'
import { reminderText, waLink } from '../lib/whatsapp'
import { openStatement, shareOrDownloadPdf } from '../lib/statement'
import { hasFeature } from '../lib/plans'

export default function Ledger({ s }) {
  const { id } = useParams()
  const nav = useNavigate()
  const party = useLiveQuery(() => db.parties.get(id), [id])
  const txs = useLiveQuery(() => db.transactions.where('partyId').equals(id).toArray(), [id], [])
  const audit = useLiveQuery(() => db.audit.toArray(), [], [])
  const [form, setForm] = useState(null) // {direction, edit?}
  const [showAudit, setShowAudit] = useState(false)
  const [pdfBusy, setPdfBusy] = useState(false)
  const rows = useMemo(() => withRunning(txs).reverse(), [txs])
  const bal = balancesByCurrency(txs)
  const owner = s.role === 'owner'
  if (!party) return null
  const goPaywall = () => nav('/paywall?reason=feature')
  const remind = (c, v) => {
    const text = reminderText({ name: party.name, shop: s.shopName, amount: v, currency: c })
    window.open(waLink(party.phone, text, s.country === 'EG' ? '20' : s.country === 'YE' ? '967' : ''), '_blank')
  }
  const owed = Object.entries(bal).filter(([, v]) => v > 0)
  return (
    <div className="page pb-36">
      <div className="bg-navy text-white p-4 pb-5">
        <Link to="/" className="flex items-center gap-1 text-slate-300 text-sm mb-2"><ArrowRight size={16} />رجوع</Link>
        <div className="flex items-center justify-between">
          <div><h1 className="text-2xl font-bold">{party.name}</h1>
            <div className="text-slate-300 text-sm">{party.kind === 'supplier' ? 'مورد' : 'عميل'} · <span className="num">{party.phone}</span></div></div>
          <div className="flex gap-2">
            {party.phone && <a href={`tel:${party.phone}`} className="w-11 h-11 rounded-full bg-white/15 flex items-center justify-center" aria-label="اتصال"><Phone size={20} /></a>}
            {party.phone && <a href={waLink(party.phone, '', s.country === 'EG' ? '20' : '967')} target="_blank" rel="noreferrer" className="w-11 h-11 rounded-full bg-posb flex items-center justify-center" aria-label="واتساب"><MessageCircle size={20} /></a>}
          </div>
        </div>
        <div className="mt-4">{Object.keys(bal).length === 0 && <div className="text-slate-300">لا توجد عمليات</div>}
          {Object.entries(bal).map(([c, v]) => (
            <div key={c} className="flex items-baseline gap-2"><span className={`text-3xl font-bold ${v > 0 ? 'text-emerald-300' : v < 0 ? 'text-red-300' : 'text-slate-300'}`}><span className="num">{fmt(v)}</span></span>
              <span>{cur(c)}</span><span className="text-sm text-slate-300">{v > 0 ? 'يجب أن يدفع لك' : v < 0 ? 'يجب أن تدفع له' : 'لا يوجد دين'}</span></div>))}</div>
      </div>

      <div className="p-4 flex gap-2 flex-wrap no-print">
        {owed.map(([c, v]) => <button key={c} className="btn bg-emerald-50 text-emerald-800 text-base py-3" onClick={() => remind(c, v)}><MessageCircle size={20} />إرسال تذكير واتساب ({c})</button>)}
        <button className="btn bg-slate-100 text-base py-3" disabled={pdfBusy} onClick={async () => {
          if (!hasFeature(s.plan, 'pdf')) return goPaywall()
          setPdfBusy(true); try { const r = await shareOrDownloadPdf({ shop: { name: s.shopName, logo: s.logo }, party, txs }); if (r === 'downloaded') showToast({ text: 'تم حفظ كشف الحساب في جوالك' }) } catch { showToast({ text: 'لم نتمكن من تجهيز الملف. حاول مرة أخرى' }) } finally { setPdfBusy(false) } }}><FileText size={20} />{pdfBusy ? 'لحظة...' : 'إرسال كشف الحساب PDF'}</button>
        {hasFeature(s.plan, 'pdf') && <button className="btn bg-slate-100 text-base py-3" onClick={() => openStatement({ shop: { name: s.shopName, logo: s.logo }, party, txs, thermal: true })}>طباعة على طابعة الإيصالات</button>}
      </div>

      <div className="px-4 flex flex-col gap-2">
        {rows.map(t => (
          <div key={t.id} className="card p-3">
            <div className="flex justify-between items-start gap-2">
              <div className="flex-1"><div className="font-semibold">{t.description || (t.direction === 'gave' ? 'عليه' : 'له')}</div>
                <div className="text-xs text-slate-500">{fmtDate(t.txDate)}{t.dueDate && ` · موعد الدفع ${fmtDate(t.dueDate)}`}</div>
                {t.photo && <img src={t.photo} alt="فاتورة" className="h-16 mt-2 rounded-lg" />}</div>
              <div className="text-left"><div className={`font-bold ${t.direction === 'gave' ? 'text-negd' : 'text-posd'}`}><span className="num">{fmt(t.amount)}</span> {t.currency}</div>
                <div className="text-xs text-slate-500">المتبقي <span className="num">{fmt(t.running)}</span></div></div>
            </div>
            <div className="flex gap-1 mt-1 text-slate-500 no-print">
              {owner && <button aria-label="تعديل" className="w-11 h-11 flex items-center justify-center" onClick={() => setForm({ direction: t.direction, edit: t })}><Pencil size={18} /></button>}
              {owner && <button aria-label="حذف" className="w-11 h-11 flex items-center justify-center" onClick={async () => { await deleteTx(t.id); showToast({ text: 'تم حذف العملية', actionLabel: 'تراجع', onAction: () => db.transactions.update(t.id, { deletedAt: null, synced: 0 }) }) }}><Trash2 size={18} /></button>}
            </div>
          </div>))}
        {owner && <button className="text-sm text-slate-500 flex items-center gap-1 mt-2" onClick={() => setShowAudit(!showAudit)}><History size={16} />سجل التعديلات</button>}
        {showAudit && audit.filter(a => rows.some(r => r.id === a.txId) || a.before?.partyId === id).sort((a, b) => b.at - a.at).map(a => (
          <div key={a.id} className="text-xs text-slate-500 border-b py-1">{new Date(a.at).toLocaleString('en-GB')} · {{ create: 'إضافة', update: 'تعديل', delete: 'حذف' }[a.action]} · {a.actor}</div>))}
      </div>

      <div className="no-print fixed bottom-[60px] inset-x-0 max-w-xl mx-auto p-3 grid grid-cols-2 gap-3 bg-white/95 backdrop-blur border-t">
        <button className="btn bg-negb text-white min-h-[60px]" onClick={() => setForm({ direction: 'gave' })}>أعطيت / عليه</button>
        <button className="btn bg-posb text-white min-h-[60px]" onClick={() => setForm({ direction: 'took' })}>أخذت / له</button>
      </div>
      {rows.length === 0 && <div className="text-center text-slate-500 py-10"><p className="font-bold text-lg">لا توجد عمليات بعد</p><p className="text-sm">اضغط أعطيت إذا أخذ بضاعة بدين، أو أخذت إذا دفع لك.</p></div>}
      {form && <TxForm s={s} party={party} balance={bal} init={form} onClose={() => setForm(null)} onGoPay={goPaywall} />}
    </div>
  )
}

const CHIPS = ['بضاعة', 'دفعة نقدية', 'تحويل', 'فاتورة']
function TxForm({ s, party, init, balance, onClose, onGoPay }) {
  const e = init.edit
  const [v, setV] = useState({ amount: e?.amount ?? '', currency: e?.currency ?? s.baseCurrency, description: e?.description ?? '', txDate: e?.txDate ?? today(), dueDate: e?.dueDate ?? '', photo: e?.photo ?? '' })
  const [more, setMore] = useState(!!(e?.dueDate || e?.photo))
  const gave = init.direction === 'gave'
  const photo = (file) => { if (!file) return; const r = new FileReader(); r.onload = () => setV(x => ({ ...x, photo: r.result })); r.readAsDataURL(file) }
  const owedNow = Math.max(0, balance?.[v.currency] || 0)
  const save = async (ev) => {
    ev?.preventDefault()
    const data = { partyId: party.id, direction: init.direction, ...v, amount: Number(v.amount) }
    if (e) { await editTx(e.id, data, s.role); showToast({ text: 'تم حفظ التعديل' }) }
    else {
      const t = await addTx(data, s.role)
      showToast({ text: `تم تسجيل ${fmt(data.amount)} ${data.currency} ${gave ? 'عليه' : 'له'}`, actionLabel: 'تراجع', onAction: () => undoCreate(t.id), ms: 8000 })
    }
    onClose()
  }
  const changeCur = (c) => (c !== s.baseCurrency && !hasFeature(s.plan, 'multicurrency')) ? onGoPay() : setV({ ...v, currency: c })
  return (
    <div className="fixed inset-0 bg-black/40 z-30 flex items-end" onClick={onClose}>
      <form onSubmit={save} className="sheet bg-white w-full max-w-xl mx-auto rounded-t-3xl p-5 flex flex-col gap-3 max-h-[92vh] overflow-y-auto" onClick={ev => ev.stopPropagation()}>
        <div className="flex justify-between items-center"><h2 className={`text-xl font-bold ${gave ? 'text-negd' : 'text-posd'}`}>{gave ? 'أعطيت / عليه' : 'أخذت / له'} · {party.name}</h2>
          <button type="button" aria-label="إغلاق" className="w-11 h-11 flex items-center justify-center" onClick={onClose}><X /></button></div>
        <input className="input num text-4xl font-bold text-center py-4" dir="ltr" inputMode="decimal" placeholder="0" autoFocus aria-label="المبلغ" value={v.amount} onChange={ev => setV({ ...v, amount: ev.target.value.replace(/[^\d.]/g, '') })} />
        <div className="flex gap-2 overflow-x-auto" role="group" aria-label="العملة">
          {Object.keys(CURRENCIES).map(c => <button type="button" key={c} onClick={() => changeCur(c)} className={`px-4 py-3 rounded-full font-semibold whitespace-nowrap ${v.currency === c ? 'bg-navy text-white' : 'bg-slate-100'}`}>{c}{c !== s.baseCurrency && !hasFeature(s.plan, 'multicurrency') ? ' 🔒' : ''}</button>)}
        </div>
        {!gave && owedNow > 0 && <button type="button" className="btn bg-emerald-50 text-posd text-base py-3" onClick={() => setV({ ...v, amount: String(owedNow) })}>سداد كل المتبقي: <span className="num">{fmt(owedNow)}</span></button>}
        <input className="input" placeholder="ملاحظة (اختياري)" aria-label="ملاحظة" value={v.description} onChange={ev => setV({ ...v, description: ev.target.value })} />
        <div className="flex gap-2 flex-wrap">{CHIPS.map(c => <button type="button" key={c} onClick={() => setV({ ...v, description: c })} className="px-3 py-2 rounded-full bg-slate-100 text-sm">{c}</button>)}</div>
        <button type="button" className="text-sm text-navy-600 font-semibold text-right py-2" onClick={() => setMore(!more)}>{more ? 'إخفاء' : 'خيارات أكثر: التاريخ، موعد الدفع، صورة الفاتورة'}</button>
        {more && <>
          <div className="grid grid-cols-2 gap-2">
            <label className="text-sm">التاريخ<input type="date" className="input num" value={v.txDate} onChange={ev => setV({ ...v, txDate: ev.target.value })} /></label>
            {gave && <label className="text-sm">موعد الدفع<input type="date" className="input num" value={v.dueDate} onChange={ev => setV({ ...v, dueDate: ev.target.value })} /></label>}
          </div>
          <label className="btn bg-slate-100 text-base py-3 cursor-pointer"><Camera size={20} />{v.photo ? 'غيّر صورة الفاتورة' : 'صوّر الفاتورة'}
            <input type="file" accept="image/*" capture="environment" hidden onChange={ev => photo(ev.target.files[0])} /></label>
          {v.photo && <img src={v.photo} className="h-24 rounded-lg object-cover" alt="" />}</>}
        <button type="submit" className={`btn text-white min-h-[60px] ${gave ? 'bg-negb' : 'bg-posb'}`} disabled={!(Number(v.amount) > 0)}>حفظ</button>
      </form>
    </div>
  )
}
