import { db, getSetting, setSetting } from './db'
// Background sync: pushes the local outbox to Supabase (PostgREST upsert) when online.
// Configure VITE_SUPABASE_URL / VITE_SUPABASE_ANON_KEY; the token comes from the Supabase Auth session (see docs/SUPABASE_SETUP.md).
// Without config it runs in demo mode: outbox is marked as synced locally so the UI shows the flow.
import { configured, getAccessToken } from './lib/supabase'
const URL_ = import.meta.env.VITE_SUPABASE_URL
const KEY = import.meta.env.VITE_SUPABASE_ANON_KEY
const toRow = (table, r, merchantId) => table === 'customers'
  ? { id: r.id, merchant_id: merchantId, kind: r.kind, name: r.name, phone: r.phone, updated_at: new Date(r.updatedAt).toISOString() }
  : { id: r.id, merchant_id: merchantId, customer_id: r.partyId, direction: r.direction, amount: r.amount, currency: r.currency,
      description: r.description, tx_date: r.txDate, due_date: r.dueDate || null,
      deleted_at: r.deletedAt ? new Date(r.deletedAt).toISOString() : null, updated_at: new Date(r.updatedAt).toISOString() }
let running = false
export async function syncNow() {
  if (running || !navigator.onLine) return { ok: false, reason: 'offline' }
  running = true
  try {
    const items = await db.outbox.orderBy('seq').toArray()
    if (!items.length) return { ok: true, pushed: 0 }
    const token = await getAccessToken(), merchantId = await getSetting('merchantId')
    for (const it of items) {
      const tableLocal = it.table === 'customers' ? db.parties : db.transactions
      const row = await tableLocal.get(it.rowId)
      if (configured && token && merchantId && row) {
        const res = await fetch(`${URL_}/rest/v1/${it.table}`, {
          method: 'POST',
          headers: { apikey: KEY, Authorization: `Bearer ${token}`, 'Content-Type': 'application/json', Prefer: 'resolution=merge-duplicates' },
          body: JSON.stringify(toRow(it.table, row, merchantId)),
        })
        if (!res.ok) throw new Error('sync failed ' + res.status)
      }
      if (row) await tableLocal.update(it.rowId, { synced: 1 })
      await db.outbox.delete(it.seq)
    }
    await setSetting('lastSync', Date.now())
    return { ok: true, pushed: items.length, demo: !(configured && token) }
  } catch (e) { return { ok: false, reason: String(e) } } finally { running = false }
}
export function startSync() {
  window.addEventListener('online', syncNow)
  setInterval(syncNow, 30000)
  syncNow()
}
