import { useLiveQuery } from 'dexie-react-hooks'
import { db } from './db'
export function useSettings() {
  const rows = useLiveQuery(() => db.settings.toArray(), [])
  if (!rows) return null
  const s = Object.fromEntries(rows.map(r => [r.key, r.value]))
  return { plan: 'free', role: 'owner', baseCurrency: 'YER', shopName: 'محل البركة', country: 'YE', ...s }
}
