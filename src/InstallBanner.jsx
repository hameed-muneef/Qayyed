import { useEffect, useState } from 'react'
import { Download, X } from 'lucide-react'
import { setSetting } from './db'
export default function InstallBanner({ s }) {
  const [ev, setEv] = useState(null)
  const standalone = window.matchMedia?.('(display-mode: standalone)').matches || navigator.standalone
  const ios = /iphone|ipad|ipod/i.test(navigator.userAgent)
  useEffect(() => { const h = (e) => { e.preventDefault(); setEv(e) }; window.addEventListener('beforeinstallprompt', h); return () => window.removeEventListener('beforeinstallprompt', h) }, [])
  if (standalone || s.installDismissed || (!ev && !ios)) return null
  return (
    <div className="no-print fixed bottom-36 inset-x-3 max-w-xl mx-auto z-30 bg-white border border-slate-200 rounded-2xl p-3 shadow-lg flex items-center gap-3">
      <Download className="text-navy-600 shrink-0" />
      <div className="flex-1 text-sm">{ev ? 'ضع قَيِّد على شاشة جوالك ليفتح بسرعة ويعمل بدون إنترنت.' : 'لإضافته لشاشتك: اضغط زر المشاركة ثم "إضافة إلى الشاشة الرئيسية".'}</div>
      {ev && <button className="px-4 py-2 rounded-xl bg-navy text-white font-bold min-h-[44px]" onClick={async () => { ev.prompt(); await ev.userChoice; setEv(null) }}>أضِفه</button>}
      <button aria-label="إغلاق" className="w-11 h-11 flex items-center justify-center text-slate-600" onClick={() => setSetting('installDismissed', true)}><X size={18} /></button>
    </div>
  )
}
