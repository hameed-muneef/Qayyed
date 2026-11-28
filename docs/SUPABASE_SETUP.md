# Supabase setup (step by step)

You need a free Supabase account. The app works without it (demo mode). Do these steps only when you want real accounts and cloud backup.
Costs: Supabase has a free tier. Real SMS codes need an SMS provider (Twilio, MessageBird, Vonage or TextLocal), which is paid per message and needs its own account. Not set up by this repo.

## 1. Create the project
1. Create a project in the Supabase dashboard. Pick the region closest to your merchants.
2. Open **SQL Editor**, paste all of `supabase/schema.sql`, run it. It creates the tables, row level security (each merchant sees only their own rows), the 30-customer limit trigger for the free plan, and the `admin_kpis()` function.
3. Check **Authentication > Policies**: every table should show RLS enabled.

## 2. Phone login (OTP)
1. **Authentication > Providers > Phone**: enable it and choose an SMS provider, then add its credentials.
2. For testing without sending SMS, Supabase lets you define test phone numbers with fixed codes in the same Phone provider settings (check the current dashboard wording; it may differ by version).
3. Phone numbers must include the country code, for example +967... or +20....

## 3. Storage (invoice photos and payment receipts)
Create two private buckets: `invoices` and `receipts`. Add a policy so a user can read and write only files under a folder named with their merchant id. Photos are still stored locally in this version; uploading them to these buckets is not wired yet.

## 4. Environment variables
Settings > API: copy the Project URL and the **anon public** key (never the service_role key) into `.env.local`:

    VITE_SUPABASE_URL=https://YOUR-PROJECT.supabase.co
    VITE_SUPABASE_ANON_KEY=YOUR-ANON-KEY

Restart `npm run dev`. The login screen now sends a real SMS code, creates the `merchants` row after the first login, and the sync engine pushes customers and transactions to your database when online.

## 5. Make yourself a Super Admin
Sign in once in the app so your user exists, then in the SQL Editor:

    insert into admins (user_id) select id from auth.users where phone = 'YOUR_PHONE_WITHOUT_PLUS';

The `/admin` page in this version still shows sample numbers; wiring it to `admin_kpis()` and the receipts table is the next step.

## 6. Manual subscription activation (receipt flow)
Merchants upload a transfer receipt. As admin, review it in `payment_receipts`, then set `status = 'approved'` and update the merchant:

    update merchants set plan = 'pro', plan_expires_at = now() + interval '1 year' where id = 'MERCHANT_ID';

## Known limits of the sync engine
- It pushes only (device to cloud). It does not yet pull changes made on another device, so use one device per merchant until pull sync is added.
- It pushes customers and transactions. The audit log and staff table stay local for now.
- If the server rejects a row (for example the free plan limit), that item stays in the queue and is retried.
- The real Supabase path has not been tested against a live project in this repo. Test it with a throwaway project first.
