import { useEffect, useRef, useState } from 'react'
import { Truck } from 'lucide-react'
import { fmt } from './lib/format'

export function LogoMark({ size = 40, radius = 0.28 }) {
  return (
    <svg width={size} height={size} viewBox="0 0 64 64" aria-hidden="true">
      <defs>
        <linearGradient id="lg" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stopColor="#1E3A8A" /><stop offset="1" stopColor="#0F172A" /></linearGradient>
      </defs>
      <rect width="64" height="64" rx={64 * radius} fill="url(#lg)" />
      <path d="M18 14h22a6 6 0 0 1 6 6v30H24a6 6 0 0 1-6-6V14z" fill="#fff" opacity=".1" />
      <path d="M22 33l8 8 14-17" fill="none" stroke="#10B981" strokeWidth="6" strokeLinecap="round" strokeLinejoin="round" />
      <path d="M20 49h24" stroke="#EF4444" strokeWidth="4" strokeLinecap="round" />
    </svg>
  )
}

const TINTS = [['bg-blue-100', 'text-navy-600'], ['bg-emerald-100', 'text-emerald-800'], ['bg-amber-100', 'text-amber-800'], ['bg-rose-100', 'text-rose-800'], ['bg-violet-100', 'text-violet-800'], ['bg-cyan-100', 'text-cyan-800']]
export function Avatar({ name = '', supplier = false, size = 48 }) {
  const h = [...name].reduce((a, c) => a + c.charCodeAt(0), 0)
  const [bg, fg] = TINTS[h % TINTS.length]
  return (
    <div className="relative shrink-0" style={{ width: size, height: size }}>
      <div className={`w-full h-full rounded-full flex items-center justify-center font-bold ${bg} ${fg}`} style={{ fontSize: size * 0.42 }}>{name.trim()[0] || '؟'}</div>
      {supplier && <span className="absolute -bottom-1 -left-1 w-5 h-5 rounded-full bg-white shadow flex items-center justify-center"><Truck size={12} className="text-amber-700" /></span>}
    </div>
  )
}

// Counts smoothly from the previous value when it changes (no animation on first render or with reduced motion).
export function AnimatedNumber({ value }) {
  const [shown, setShown] = useState(value)
  const prev = useRef(value)
  useEffect(() => {
    if (prev.current === value) return
    const from = prev.current; prev.current = value
    if (window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) { setShown(value); return }
    const t0 = performance.now(); let raf
    const step = (t) => { const k = Math.min(1, (t - t0) / 450); setShown(from + (value - from) * (1 - Math.pow(1 - k, 3))); if (k < 1) raf = requestAnimationFrame(step) }
    raf = requestAnimationFrame(step)
    return () => cancelAnimationFrame(raf)
  }, [value])
  return <span className="num">{fmt(Math.round(shown))}</span>
}

export function EmptyIllustration({ kind = 'people', size = 120 }) {
  return (
    <svg width={size} height={size} viewBox="0 0 120 120" aria-hidden="true" className="mx-auto">
      <circle cx="60" cy="62" r="46" fill="#E2E8F0" opacity=".55" />
      <rect x="30" y="26" width="52" height="68" rx="8" fill="#fff" stroke="#CBD5E1" strokeWidth="2" />
      <rect x="30" y="26" width="12" height="68" rx="6" fill="#0F172A" />
      <path d="M52 44h22M52 54h22M52 64h14" stroke="#CBD5E1" strokeWidth="3" strokeLinecap="round" />
      {kind === 'people' ? <>
        <circle cx="86" cy="80" r="16" fill="#10B981" /><path d="M79 80l5 5 9-10" fill="none" stroke="#fff" strokeWidth="4" strokeLinecap="round" strokeLinejoin="round" />
      </> : <>
        <circle cx="86" cy="80" r="16" fill="#F8FAFC" stroke="#CBD5E1" strokeWidth="2" /><path d="M86 72v16M78 80h16" stroke="#10B981" strokeWidth="4" strokeLinecap="round" />
      </>}
      <circle cx="26" cy="96" r="6" fill="#EF4444" opacity=".85" /><circle cx="34" cy="102" r="4" fill="#10B981" opacity=".85" />
    </svg>
  )
}
