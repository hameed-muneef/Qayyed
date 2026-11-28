export const CURRENCIES = {
  YER: { label: 'ريال يمني', short: 'ر.ي' },
  EGP: { label: 'جنيه مصري', short: 'ج.م' },
  SAR: { label: 'ريال سعودي', short: 'ر.س' },
  AED: { label: 'درهم إماراتي', short: 'د.إ' },
  USD: { label: 'دولار أمريكي', short: '$' },
}
export const cur = (c) => CURRENCIES[c]?.label || c
// Western digits 0-9 always (en-US), never Arabic-Indic
export const fmt = (n) => new Intl.NumberFormat('en-US', { maximumFractionDigits: 2 }).format(Math.abs(n))
export const fmtDate = (d) => d ? new Date(d).toLocaleDateString('en-GB') : ''
export const today = () => new Date().toISOString().slice(0, 10)
export const uid = () => crypto.randomUUID()
