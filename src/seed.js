import { db, setSetting, getSetting } from './db'
const d = (n) => new Date(Date.now() - n * 86400000).toISOString().slice(0, 10)
const P = (id, name, phone, kind) => ({ id, name, phone, kind, createdAt: Date.now(), updatedAt: Date.now(), synced: 1 })
let n = 0
const T = (partyId, direction, amount, currency, description, ago, due) => ({
  id: 't' + ++n, partyId, direction, amount, currency, description, txDate: d(ago), dueDate: due ? d(-due) : null,
  createdAt: Date.now() + n, updatedAt: Date.now(), synced: 1 })
export async function seedDemo() {
  if (await getSetting('seeded')) return
  await db.parties.bulkPut([
    P('p1', 'أبو خالد المقطري', '+967771234567', 'customer'),
    P('p2', 'سوبرماركت النور', '+967733456789', 'customer'),
    P('p3', 'محمد السيد', '01012345678', 'customer'),
    P('p4', 'شركة الأمل للجملة', '+967712345000', 'supplier'),
    P('p5', 'مؤسسة الخليج للتوريدات', '+966501234567', 'supplier'),
  ])
  await db.transactions.bulkPut([
    T('p1', 'gave', 150000, 'YER', 'كرتون زيت + سكر', 20, -10),
    T('p1', 'gave', 80000, 'YER', 'أرز 10 كيس', 9, -3),
    T('p1', 'took', 100000, 'YER', 'دفعة نقدية', 4),
    T('p2', 'gave', 420000, 'YER', 'بضاعة شهر نوفمبر', 15, 5),
    T('p2', 'gave', 50, 'USD', 'سلعة مستوردة', 7),
    T('p2', 'took', 20, 'USD', 'تحويل جزئي', 2),
    T('p3', 'gave', 3500, 'EGP', 'مواد تنظيف', 12, 7),
    T('p3', 'took', 3500, 'EGP', 'سداد كامل', 3),
    T('p4', 'took', 900000, 'YER', 'استلام بضاعة آجل', 18),
    T('p4', 'gave', 300000, 'YER', 'دفعة للمورد', 6),
    T('p5', 'took', 1200, 'SAR', 'شحنة مكسرات', 10),
    T('p5', 'gave', 400, 'SAR', 'سداد جزء', 1),
  ])
  await setSetting('seeded', true)
}
export async function resetDemo() {
  await Promise.all([db.parties, db.transactions, db.audit, db.outbox, db.receipts, db.staff, db.settings].map(t => t.clear()))
  await seedDemo()
}
