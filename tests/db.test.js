import { describe, it, expect, beforeEach } from 'vitest'
import { db, addParty, addTx, editTx, deleteTx, undoCreate, exportAll, importAll } from '../src/db'
import { syncNow } from '../src/sync'
beforeEach(async () => { await Promise.all([db.parties, db.transactions, db.audit, db.outbox, db.settings].map(t => t.clear())) })

describe('offline store + outbox', () => {
  it('every write is queued in the outbox and audit-logged', async () => {
    const p = await addParty({ name: 'علي', phone: '1', kind: 'customer' })
    const t = await addTx({ partyId: p.id, direction: 'gave', amount: '250', currency: 'YER' })
    expect(t.amount).toBe(250)
    await editTx(t.id, { amount: 300 })
    await deleteTx(t.id)
    expect(await db.outbox.count()).toBe(4)
    const acts = (await db.audit.toArray()).map(a => a.action).sort()
    expect(acts).toEqual(['create', 'delete', 'update'])
    expect((await db.transactions.get(t.id)).deletedAt).toBeTruthy()
  })
  it('sync (demo mode) drains the outbox and marks rows synced', async () => {
    const p = await addParty({ name: 'علي', kind: 'customer' })
    await addTx({ partyId: p.id, direction: 'took', amount: 10, currency: 'EGP' })
    const r = await syncNow()
    expect(r).toMatchObject({ ok: true, pushed: 2, demo: true })
    expect(await db.outbox.count()).toBe(0)
    expect((await db.parties.get(p.id)).synced).toBe(1)
  })
  it('undo of an unsynced transaction removes it completely', async () => {
    const p = await addParty({ name: 'x', kind: 'customer' })
    const t = await addTx({ partyId: p.id, direction: 'gave', amount: 5, currency: 'YER' })
    await undoCreate(t.id)
    expect(await db.transactions.get(t.id)).toBeUndefined()
    expect(await db.audit.where('txId').equals(t.id).count()).toBe(0)
    expect((await db.outbox.toArray()).some(o => o.rowId === t.id)).toBe(false)
  })
  it('undo of an already synced transaction soft-deletes with audit', async () => {
    const p = await addParty({ name: 'x', kind: 'customer' })
    const t = await addTx({ partyId: p.id, direction: 'gave', amount: 5, currency: 'YER' })
    await syncNow()
    await undoCreate(t.id)
    expect((await db.transactions.get(t.id)).deletedAt).toBeTruthy()
  })
  it('export then import restores data, and never exports the PIN hash', async () => {
    const p = await addParty({ name: 'م', kind: 'supplier' })
    await addTx({ partyId: p.id, direction: 'took', amount: 77, currency: 'SAR' })
    await db.settings.put({ key: 'pinHash', value: 'secret' })
    const dump = await exportAll()
    expect(JSON.stringify(dump)).not.toContain('secret')
    await db.parties.clear(); await db.transactions.clear()
    await importAll(JSON.parse(JSON.stringify(dump)))
    expect(await db.parties.count()).toBe(1)
    expect((await db.transactions.toArray())[0].amount).toBe(77)
  })
  it('rejects a file that is not a Qayyed backup', async () => {
    await expect(importAll({ foo: 1 })).rejects.toThrow()
  })
})
