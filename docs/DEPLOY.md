# Deploy notes

The app is a static site. Build it and host the `dist` folder over HTTPS (required for the service worker, install and offline mode).

    npm install
    npm test
    npm run build      # output in dist/

## Vercel, Netlify or Cloudflare Pages
- Build command `npm run build`, output directory `dist`.
- Set `VITE_SUPABASE_URL` and `VITE_SUPABASE_ANON_KEY` as environment variables in the host settings. They are baked in at build time, so redeploy after changing them.
- Single-page app routing: `vercel.json` and `public/_redirects` are included so deep links like `/party/123` and `/admin` work.

## After deploying, check
1. Open the site on a phone, load it once online, then turn on airplane mode and reload: it must still open.
2. Android Chrome shows an install banner; on iPhone use Share > Add to Home Screen.
3. Log in, add a transaction, open Settings: the unsynced counter should drop to 0 when online.

## Before selling
- Protect `/admin` properly: it is a demo page with sample figures. Gate it on the `admins` table and use `admin_kpis()`.
- Add the payment provider (Stripe, Paymob or Moyasar) server side. Keys must never be in the front end.
- Add a privacy policy and terms page, and confirm your SMS provider supports your target countries.
- Back up the database (Supabase has scheduled backups on paid plans).
