import { fmt, cur } from './format'
export function reminderText({ name, shop, amount, currency }) {
  return `السلام عليكم أخ ${name}، نود تذكيركم من ${shop} عبر تطبيق قَيِّد بأن رصيدكم المستحق هو ${fmt(amount)} ${cur(currency)}. شاكرين حسن تعاملكم.`
}
export function waLink(phone, text, defaultCc = '') {
  let p = String(phone || '').replace(/[^\d+]/g, '').replace(/^\+/, '').replace(/^00/, '')
  if (defaultCc && p.startsWith('0')) p = defaultCc + p.slice(1)
  return `https://wa.me/${p}?text=${encodeURIComponent(text)}`
}
