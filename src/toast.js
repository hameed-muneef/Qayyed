import { useEffect, useState } from 'react'
let listeners = [], current = null, timer
export function showToast(t) { // { text, actionLabel, onAction, ms }
  current = { ...t, id: Date.now() }; listeners.forEach(l => l(current))
  clearTimeout(timer); timer = setTimeout(() => { current = null; listeners.forEach(l => l(null)) }, t.ms || 6000)
}
export function hideToast() { clearTimeout(timer); current = null; listeners.forEach(l => l(null)) }
export function useToast() {
  const [t, set] = useState(current)
  useEffect(() => { listeners.push(set); return () => { listeners = listeners.filter(x => x !== set) } }, [])
  return t
}
