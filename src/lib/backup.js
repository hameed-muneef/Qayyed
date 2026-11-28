import { exportAll } from '../db'
import { setSetting } from '../db'
const save = (blob, name) => { const a = document.createElement('a'); a.href = URL.createObjectURL(blob); a.download = name; a.click(); setTimeout(() => URL.revokeObjectURL(a.href), 2000) }
export async function downloadJson() {
  const d = await exportAll()
  save(new Blob([JSON.stringify(d, null, 2)], { type: 'application/json' }), `qayyed-backup-${new Date().toISOString().slice(0, 10)}.json`)
  await setSetting('lastBackup', Date.now())
}
export async function downloadCsv() {
  const d = await exportAll()
  const name = Object.fromEntries(d.parties.map(p => [p.id, p.name]))
  const q = (v) => `"${String(v ?? '').replace(/"/g, '""')}"`
  const rows = [['التاريخ', 'الاسم', 'النوع', 'المبلغ', 'العملة', 'التفاصيل', 'موعد الدفع']].concat(
    d.transactions.filter(t => !t.deletedAt).map(t => [t.txDate, name[t.partyId], t.direction === 'gave' ? 'عليه' : 'له', t.amount, t.currency, t.description, t.dueDate || '']))
  save(new Blob(['\ufeff' + rows.map(r => r.map(q).join(',')).join('\n')], { type: 'text/csv;charset=utf-8' }), 'qayyed-transactions.csv')
  await setSetting('lastBackup', Date.now())
}
