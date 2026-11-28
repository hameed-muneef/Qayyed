import { Routes, Route, Navigate, NavLink, useLocation } from 'react-router-dom'
import { useState } from 'react'
import { Home, Settings as Cog, Crown, ShieldCheck, WifiOff, Cloud } from 'lucide-react'
import { LogoMark } from './components'
import { useSettings } from './useSession'
import Login from './pages/Login'
import Lock from './pages/Lock'
import Dashboard from './pages/Dashboard'
import Ledger from './pages/Ledger'
import Paywall from './pages/Paywall'
import SettingsPage from './pages/Settings'
import Admin from './pages/Admin'
import { useOnline } from './useOnline'
import { useToast, hideToast } from './toast'
import InstallBanner from './InstallBanner'

export default function App() {
  const s = useSettings()
  const [unlocked, setUnlocked] = useState(false)
  const loc = useLocation()
  const online = useOnline()
  const toast = useToast()
  if (!s) return null
  if (loc.pathname.startsWith('/admin')) return <Admin />
  if (!s.loggedIn) return <Login />
  if (s.pinHash && !unlocked) return <Lock hash={s.pinHash} onOk={() => setUnlocked(true)} />
  const tab = ({ isActive }) => `flex flex-col items-center gap-0.5 text-xs font-semibold flex-1 min-h-[60px] justify-center py-2 transition ${isActive ? 'text-navy-600' : 'text-slate-600'}`
  return (
    <div className="max-w-xl mx-auto min-h-screen pb-20 relative">
      <header className={`no-print hero text-white px-4 pt-3 ${loc.pathname === '/' ? 'pb-16' : 'pb-3'}`}>
        <div className="flex justify-between items-center">
          <span className="flex items-center gap-2"><LogoMark size={32} radius={0.3} /><span className="font-bold text-lg">قَيِّد</span></span>
          <span className="glass rounded-full px-3 py-1.5 flex items-center gap-1.5 text-xs font-semibold">{online ? <><Cloud size={15} className="text-pos" />متصل</> : <><WifiOff size={15} className="text-amber-300" />بدون إنترنت، بياناتك محفوظة</>}</span>
        </div>
        {loc.pathname === '/' && <div className="mt-3"><div className="text-slate-300 text-sm">أهلًا بك</div><div className="text-2xl font-bold leading-tight">{s.shopName}</div></div>}
      </header>
      <Routes>
        <Route path="/" element={<Dashboard s={s} />} />
        <Route path="/party/:id" element={<Ledger s={s} />} />
        <Route path="/paywall" element={<Paywall s={s} />} />
        <Route path="/settings" element={<SettingsPage s={s} />} />
        <Route path="*" element={<Navigate to="/" />} />
      </Routes>
      <InstallBanner s={s} />
      {toast && <div className="toast no-print fixed bottom-36 inset-x-3 max-w-xl mx-auto z-40 bg-navy text-white rounded-2xl px-4 py-3 flex items-center justify-between gap-3 shadow-xl" role="status">
        <span className="font-semibold">{toast.text}</span>
        {toast.actionLabel && <button className="px-4 py-2 rounded-xl bg-white/15 font-bold min-h-[44px]" onClick={() => { toast.onAction?.(); hideToast() }}>{toast.actionLabel}</button>}
      </div>}
      <nav className="no-print fixed bottom-0 inset-x-0 bg-white/95 backdrop-blur border-t z-20 border-slate-200 flex max-w-xl mx-auto shadow-[0_-8px_24px_-16px_rgba(15,23,42,.25)]">
        <NavLink to="/" end className={tab}><span className="flex items-center justify-center w-14 h-8 rounded-full transition [.active_&]:bg-blue-100"><Home size={22} /></span>الرئيسية</NavLink>
        <NavLink to="/paywall" className={tab}><span className="flex items-center justify-center w-14 h-8 rounded-full transition [.active_&]:bg-blue-100"><Crown size={22} /></span>الاشتراك</NavLink>
        <NavLink to="/settings" className={tab}><span className="flex items-center justify-center w-14 h-8 rounded-full transition [.active_&]:bg-blue-100"><Cog size={22} /></span>الإعدادات</NavLink>
        <NavLink to="/admin" className={tab}><span className="flex items-center justify-center w-14 h-8 rounded-full transition [.active_&]:bg-blue-100"><ShieldCheck size={22} /></span>لوحة المدير</NavLink>
      </nav>
    </div>
  )
}
