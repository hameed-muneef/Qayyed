import { describe, it, expect } from 'vitest'
import { balancesByCurrency, withRunning, summarize, isOverdue } from '../src/lib/balance'
import { canAddCustomer, hasFeature, FREE_LIMIT } from '../src/lib/plans'
import { reminderText, waLink } from '../src/lib/whatsapp'
const t = (partyId, direction, amount, currency = 'YER', extra = {}) => ({ id: Math.random() + '', partyId, direction, amount, currency, txDate: '2026-11-01', createdAt: Math.random(), ...extra })

describe('balances', () => {
  it('gave adds, took subtracts, per currency', () => {
    const b = balancesByCurrency([t('a', 'gave', 100), t('a', 'took', 30), t('a', 'gave', 5, 'USD')])
    expect(b).toEqual({ YER: 70, USD: 5 })
  })
  it('ignores soft-deleted rows', () => {
    expect(balancesByCurrency([t('a', 'gave', 100), t('a', 'gave', 50, 'YER', { deletedAt: 1 })])).toEqual({ YER: 100 })
  })
  it('running balance follows date order per currency', () => {
    const r = withRunning([t('a', 'took', 40, 'YER', { txDate: '2026-11-03' }), t('a', 'gave', 100, 'YER', { txDate: '2026-11-01' })])
    expect(r.map(x => x.running)).toEqual([100, 60])
  })
  it('summary splits owed to me and what I owe', () => {
    const parties = [{ id: 'c' }, { id: 's' }]
    const s = summarize(parties, [t('c', 'gave', 500), t('c', 'took', 100), t('s', 'took', 300), t('s', 'gave', 50), t('c', 'gave', 9, 'USD')], 'YER')
    expect(s).toMatchObject({ owedToMe: 400, iOwe: 250, net: 150 })
  })
  it('overdue only when balance is positive and a due date passed', () => {
    expect(isOverdue('a', [t('a', 'gave', 100, 'YER', { dueDate: '2026-10-01' })], '2026-11-01')).toBe(true)
    expect(isOverdue('a', [t('a', 'gave', 100, 'YER', { dueDate: '2026-10-01' }), t('a', 'took', 100)], '2026-11-01')).toBe(false)
    expect(isOverdue('a', [t('a', 'gave', 100, 'YER', { dueDate: '2026-12-01' })], '2026-11-01')).toBe(false)
  })
})
describe('plans', () => {
  it('free plan allows 30 customers, blocks the 31st', () => {
    expect(FREE_LIMIT).toBe(30)
    expect(canAddCustomer('free', 29)).toBe(true)
    expect(canAddCustomer('free', 30)).toBe(false)
    expect(canAddCustomer('pro', 500)).toBe(true)
  })
  it('feature gates', () => {
    expect(hasFeature('free', 'pdf')).toBe(false)
    expect(hasFeature('pro', 'pdf')).toBe(true)
    expect(hasFeature('pro', 'staff')).toBe(false)
    expect(hasFeature('business', 'staff')).toBe(true)
  })
})
describe('whatsapp', () => {
  it('uses the exact spec text with Western digits', () => {
    expect(reminderText({ name: 'أحمد', shop: 'محل النور', amount: 1500, currency: 'YER' }))
      .toBe('السلام عليكم أخ أحمد، نود تذكيركم من محل النور عبر تطبيق قَيِّد بأن رصيدكم المستحق هو 1,500 ريال يمني. شاكرين حسن تعاملكم.')
  })
  it('builds a wa.me link with country code', () => {
    expect(waLink('0771234567', 'hi', '967')).toBe('https://wa.me/967771234567?text=hi')
    expect(waLink('+967 77 123 4567', 'x')).toMatch(/^https:\/\/wa\.me\/967771234567/)
  })
})
