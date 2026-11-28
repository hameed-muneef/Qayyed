import Dexie from 'dexie'
import { uid, today } from './lib/format'
export const db = new Dexie('qayyed')
db.version(1).stores({
  settings: 'key',
  parties: 'id, kind, name, phone, updatedAt, synced',
  transactions: 'id, partyId, txDate, currency, updatedAt, synced',
  audit: 'id, txId, at',
  staff: 'id, phone',
  receipts: 'id, status',
  outbox: '++seq, table, rowId',
})
db.version(2).stores({ feedback: 'id, createdAt' })
export const getSetting = async (k, d = null) => (await db.settings.get(k))?.value ?? d
export const setSetting = (k, value) => db.settings.put({ key: k, value })
const stamp = (o) => ({ ...o, updatedAt: Date.now(), synced: 0 })
const queue = (table, rowId, op = 'upsert') => db.outbox.add({ table, rowId, op, at: Date.now() })

export async function addParty({ name, phone, kind }) {
  const p = stamp({ id: uid(), name, phone, kind, createdAt: Date.now() })
  await db.transaction('rw', db.parties, db.outbox, async () => { await db.parties.add(p); await queue('customers', p.id) })
  return p
}
export async function addTx(data, actor = 'owner') {
  const t = stamp({ id: uid(), createdAt: Date.now(), txDate: today(), ...data, amount: Number(data.amount) })
  await db.transaction('rw', db.transactions, db.audit, db.outbox, async () => {
    await db.transactions.add(t)
    await db.audit.add({ id: uid(), txId: t.id, action: 'create', actor, at: Date.now(), after: t })
    await queue('transactions', t.id)
  })
  return t
}
export async function editTx(id, patch, actor = 'owner') {
  await db.transaction('rw', db.transactions, db.audit, db.outbox, async () => {
    const before = await db.transactions.get(id)
    const after = stamp({ ...before, ...patch, amount: Number(patch.amount ?? before.amount) })
    await db.transactions.put(after)
    await db.audit.add({ id: uid(), txId: id, action: 'update', actor, at: Date.now(), before, after })
    await queue('transactions', id)
  })
}
export async function deleteTx(id, actor = 'owner') {
  // soft delete, always audit-logged
  await db.transaction('rw', db.transactions, db.audit, db.outbox, async () => {
    const before = await db.transactions.get(id)
    await db.transactions.put(stamp({ ...before, deletedAt: Date.now() }))
    await db.audit.add({ id: uid(), txId: id, action: 'delete', actor, at: Date.now(), before })
    await queue('transactions', id, 'upsert')
  })
}

// Undo a just-created transaction. If it never synced, remove it completely; otherwise soft-delete (audit-logged).
export async function undoCreate(id) {
  const t = await db.transactions.get(id)
  if (!t) return
  if (!t.synced) {
    await db.transaction('rw', db.transactions, db.audit, db.outbox, async () => {
      await db.transactions.delete(id)
      await db.audit.where('txId').equals(id).delete()
      await db.outbox.where('rowId').equals(id).delete()
    })
  } else await deleteTx(id)
}
// Full local backup / restore (user's data is always exportable)
export async function exportAll() {
  const data = {}
  for (const n of ['parties', 'transactions', 'audit', 'staff', 'receipts']) data[n] = await db[n].toArray()
  data.settings = (await db.settings.toArray()).filter(s => !['pinHash', 'accessToken'].includes(s.key))
  return { app: 'qayyed', version: 1, exportedAt: new Date().toISOString(), ...data }
}
export async function importAll(json) {
  if (json?.app !== 'qayyed') throw new Error('هذا الملف ليس نسخة من قَيِّد')
  await db.transaction('rw', db.parties, db.transactions, db.audit, async () => {
    await db.parties.bulkPut(json.parties || []); await db.transactions.bulkPut(json.transactions || []); await db.audit.bulkPut(json.audit || [])
  })
}
