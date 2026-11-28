# قَيِّد (Qayyed): حسابك محفوظ، وحقك مضمون

Offline-first Arabic (RTL) PWA for shop debt ledgers, for merchants in Yemen, Egypt and the Gulf.
React + Vite + Tailwind + Dexie (IndexedDB) + Lucide. Optional Supabase backend.

## Quick start (no accounts needed)
    npm install
    npm run dev            # demo mode: any phone number, OTP code 123456
    npm test               # 15 tests: balance math, plan limit, outbox/sync, undo, backup/restore, WhatsApp text
    npm run build && npm run preview   # service worker (install, offline) only runs in the production build

5 sample customers/suppliers with 12 transactions load on first run. Settings has a plan switcher (free / pro / business), an owner/cashier view switch and a demo reset. Super Admin page: `/admin`.

## What is in it
- **Ledger**: dashboard totals per currency, search and filters, customer/supplier ledger with running balance, audit-logged edit and delete, undo after saving.
- **Daily use**: "اليوم" card (today's totals, who is due or overdue, one-tap WhatsApp reminder), first-run guide, backup reminder after 7 days.
- **Sharing**: WhatsApp reminder with the exact spec text, real PDF statement (share sheet on phones, download on desktop), thermal print.
- **Plans**: free up to 30 customers, paywall at customer 31 and on paid features, manual wallet payment with receipt upload (Kuraimi, Jawwali, OneCash, Vodafone Cash, InstaPay).
- **Team**: cashier role that can only add transactions. PIN lock.
- **Your data is yours**: JSON backup, CSV export and restore, always free.
- **Backend (optional)**: `supabase/schema.sql` (tables, RLS, limit trigger, admin KPIs, feedback), real phone OTP login and push sync behind env vars. See `docs/SUPABASE_SETUP.md`. Deploy notes: `docs/DEPLOY.md`.

## Project layout
    src/db.js            offline store, audit log, outbox, backup/restore
    src/sync.js          background push sync (demo mode when Supabase is not configured)
    src/lib/             balance math, plans, WhatsApp, statement/PDF, backup, supabase client
    src/pages/           Login, Lock, Dashboard, Ledger, Paywall, Settings, Admin
    supabase/            schema.sql, seed.sql notes
    tests/               vitest suites

## Not done yet
- Card payments (Stripe/Paymob/Moyasar) and push notifications need provider accounts and a server.
- Pull sync (changes from another device), Storage upload of photos/receipts, admin page wired to live data.
- Biometric unlock. Scheduled automatic reminders (Pro) are listed on the plan but not built.
- Tested in desktop Chromium only (not on real Android or iPhone). The Supabase code path is untested against a live project.
