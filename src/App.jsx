import { Routes, Route, Navigate, NavLink, useLocation } from 'react-router-dom'
import { useState } from 'react'
import { Home, Settings as Cog, Crown, ShieldCheck, WifiOff, Cloud } from 'lucide-react'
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
  const tab = ({ isActive }) => `flex flex-col items-center text-xs font-semibold flex-1 min-h-[56px] justify-center py-3 ${isActive ? 'text-navy-600' : 'text-slate-400'}`
  return (
    <div className="max-w-xl mx-auto min-h-screen pb-20 relative">
      <div className="no-print bg-navy text-white px-4 py-2 flex justify-between items-center text-sm">
        <span className="font-bold">قَيِّد <span className="font-normal text-slate-300 mr-2 hidden min-[420px]:inline">حسابك محفوظ، وحقك مضمون</span></span>
        <span className="flex items-center gap-1 text-xs">{online ? <><Cloud size={16} className="text-pos" />متصل</> : <><WifiOff size={16} className="text-amber-300" />بدون إنترنت، بياناتك محفوظة</>}</span>
      </div>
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
      <nav className="no-print fixed bottom-0 inset-x-0 bg-white border-t z-20 border-slate-200 flex max-w-xl mx-auto">
        <NavLink to="/" end className={tab}><Home size={22} />الرئيسية</NavLink>
        <NavLink to="/paywall" className={tab}><Crown size={22} />الاشتراك</NavLink>
        <NavLink to="/settings" className={tab}><Cog size={22} />الإعدادات</NavLink>
        <NavLink to="/admin" className={tab}><ShieldCheck size={22} />لوحة المدير</NavLink>
      </nav>
    </div>
  )
}
