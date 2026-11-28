import { useState } from 'react'
import { sha } from './Settings'
export default function Lock({ hash, onOk }) {
  const [pin, setPin] = useState('')
  const [bad, setBad] = useState(false)
  const press = async (d) => {
    const n = (pin + d).slice(0, 4); setPin(n); setBad(false)
    if (n.length === 4) { if (await sha(n) === hash) onOk(); else { setBad(true); setTimeout(() => setPin(''), 300) } }
  }
  return (
    <div className="min-h-screen bg-navy text-white flex flex-col items-center justify-center gap-6 p-6">
      <h1 className="text-2xl font-bold">اكتب الرمز السري</h1>
      <div className="flex gap-3">{[0, 1, 2, 3].map(i => <span key={i} className={`w-4 h-4 rounded-full ${i < pin.length ? (bad ? 'bg-neg' : 'bg-pos') : 'bg-white/30'}`} />)}</div>
      <div className="grid grid-cols-3 gap-4" dir="ltr">
        {[1, 2, 3, 4, 5, 6, 7, 8, 9, '', 0, '⌫'].map((d, i) => d === '' ? <span key={i} /> :
          <button key={i} className="w-20 h-20 rounded-full bg-white/10 text-3xl font-bold active:bg-white/30"
            onClick={() => d === '⌫' ? setPin(pin.slice(0, -1)) : press(String(d))}>{d}</button>)}
      </div>
    </div>
  )
}
