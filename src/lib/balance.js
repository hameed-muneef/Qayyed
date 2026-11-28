// Sign convention: gave (أعطيت / عليه) = +amount, took (أخذت / له) = -amount.
// Net > 0: the party owes the merchant (green). Net < 0: the merchant owes the party (red).
export const signed = (t) => (t.direction === 'gave' ? t.amount : -t.amount)

export function balancesByCurrency(txs) {
  const m = {}
  for (const t of txs) if (!t.deletedAt) m[t.currency] = (m[t.currency] || 0) + signed(t)
  return m
}
export function withRunning(txs) {
  const run = {}
  return [...txs].filter(t => !t.deletedAt)
    .sort((a, b) => a.txDate.localeCompare(b.txDate) || a.createdAt - b.createdAt)
    .map(t => { run[t.currency] = (run[t.currency] || 0) + signed(t); return { ...t, running: run[t.currency] } })
}
export function summarize(parties, txs, currency) {
  const by = {}
  for (const t of txs) if (!t.deletedAt && t.currency === currency) by[t.partyId] = (by[t.partyId] || 0) + signed(t)
  let owedToMe = 0, iOwe = 0
  for (const p of parties) {
    const b = by[p.id] || 0
    if (b > 0) owedToMe += b; else iOwe += -b
  }
  return { owedToMe, iOwe, net: owedToMe - iOwe, byParty: by }
}
export function isOverdue(partyId, txs, now = new Date().toISOString().slice(0, 10)) {
  const mine = txs.filter(t => t.partyId === partyId && !t.deletedAt)
  const bal = mine.reduce((s, t) => s + signed(t), 0)
  return bal > 0 && mine.some(t => t.direction === 'gave' && t.dueDate && t.dueDate < now)
}
