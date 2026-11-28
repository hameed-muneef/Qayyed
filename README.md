# قَيِّد (Qayyed): حسابك محفوظ، وحقك مضمون

Offline-first Arabic RTL PWA for shop debt ledgers (React + Vite + Tailwind + Dexie + Lucide).

## Run
    npm install
    npm run dev          # see the terminal for the URL
    npm run build && npm run preview   # PWA/service worker only active in the production build

Demo login: any phone, OTP `123456`. 5 sample customers/suppliers with 12 transactions load on first run.
Settings has a plan switcher (free/pro/business), a role switch (owner/cashier) and a demo reset.
Super Admin panel: `/admin`.

## What is in it
- `supabase/schema.sql`: merchants, customers, transactions, audit_log, staff_permissions, subscriptions, payment_receipts, RLS per merchant, 30-customer trigger, admin_kpis() RPC.
- `src/db.js`: IndexedDB (Dexie) store, audit-logged add/edit/soft-delete, outbox queue.
- `src/sync.js`: background sync to Supabase REST when online (set `VITE_SUPABASE_URL`, `VITE_SUPABASE_ANON_KEY` and wire real auth). Without them it runs in demo mode.
- `src/lib/balance.js`: balances, running balance, summary, overdue. `whatsapp.js`: reminder text and wa.me link. `statement.js`: printable RTL statement (A4 or 80mm thermal) via the print dialog, save as PDF. `plans.js`: limits, features, wallets.
- Pages: Login (phone + OTP + shop profile), PIN lock, Dashboard, Ledger, Paywall (plans, manual wallet transfer + receipt upload), Settings (staff, PIN, sync), Admin.

## Daily-use features
- "اليوم" card: today's totals and who is due or overdue with one-tap WhatsApp reminder.
- Fast entry: amount first, currency chips, "سداد كامل الرصيد", quick description chips, Enter to save, toast with undo.
- Real PDF statement (html2canvas + jsPDF, Arabic shaped by the browser): shares via the system share sheet on phones (WhatsApp) or downloads.
- Your data is always yours: JSON backup, CSV export and restore in Settings. Install banner (Android prompt, iOS hint). Works offline after first load (service worker, production build).
- Free plan keeps manual WhatsApp reminders and export. Pro adds PDF, multi-currency, scheduled reminders.

## Not done / mocked
- OTP is a demo code. Real auth, Stripe/Paymob/Moyasar checkout, push notifications and biometrics (WebAuthn) are not wired.
- Receipts and invoice photos are stored locally as data URLs; upload to Supabase Storage is not wired.
- Admin KPIs other than the receipts queue are sample numbers.
- Tested in desktop Chromium at 390px only, not on a real phone or iOS.
