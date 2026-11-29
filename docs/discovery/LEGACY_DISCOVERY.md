# Legacy discovery (Phase 0)

Scope: what exists in the repository `hameed-muneef/Qayyed`, used **as a reference for requirements only**. Nothing from it is inherited automatically.

## Repository inspection (done 2026-11-29)
- `main` contains only a one-line `README.md` ("# Qayyed"), commit `cf1434e`. No tags. No CI workflows (`.github/` absent).
- The previous product was a **React + Vite + Tailwind + Dexie (IndexedDB) PWA**, not an Android app, kept on branch `feature/qayyed-pwa-mvp` (PR #1). No Android build configuration exists anywhere (no Gradle, no manifest).
- Per product-owner instruction (Telegram 32555540) PR #1 was closed unmerged and that branch deleted on 2026-11-29. Final head: `2eeb7eddcc331d8b1e7b52ea1e6ae5aaa6aee01f` (restorable from the closed PR page or by recreating a branch from this SHA).
- No uncommitted user changes were present when the new branch was created.

## What the legacy product did (for requirements reference)
| Area | Legacy behaviour | Disposition in QAYYID |
|---|---|---|
| Ledger | Parties (customer/supplier as one exclusive `kind`), transactions with direction `gave`/`took`, amount stored as JS **floating-point number**, running balance computed on the fly per currency | Rebuild. Integer minor units, party roles not exclusive, explicit payments and allocations. Sign convention idea (per-currency, derived balance) is kept conceptually. |
| Edits and deletes | Edit allowed; delete = soft-delete (`deletedAt`); audit table with before/after | Rebuild: immutable financial fields, reversal entries, hash-chained audit. |
| Currencies | Per-transaction currency, per-currency totals, no conversion | Same principle kept; formalised. |
| Plans | free (30 customers), pro, business; limits enforced client-side (plus a Postgres trigger in the optional backend) | Replaced by signed offline license. Client-only checks are bypassable; see LICENSING_DESIGN. |
| Payment workflow | Wallet payment instructions + receipt upload, admin approves manually. Wallet account numbers in the code were **placeholders** | Concept kept (manual review). Real payment accounts: OD-22. |
| Accounts | Phone OTP login (demo mode accepted any phone/OTP), optional Supabase accounts and sync | **Removed**: contradicts "no registration, no cloud sync". |
| Admin | `/admin` page with demo/mock KPIs | Redesign separately; must not see merchant data. Demo data must be labelled. |
| Reminders | WhatsApp text via `wa.me` link, fixed Arabic template | Kept as one of five templates, editable before sending. |
| Statement | HTML-to-PDF in browser | Rebuild natively. |
| Backup | JSON backup/CSV export, unencrypted | Rebuild: encrypted, authenticated, versioned. |
| PIN | 4-digit PIN, hash stored in IndexedDB | Rebuild with throttling and Keystore binding. |
| Tests | 15 Vitest tests (balance maths, plan limit, outbox, undo, backup, WhatsApp text); tested in desktop Chromium only | Not reusable as is; they inform test cases. |

## Existing technical debt / security limitations (legacy)
Floating-point money; client-side-only plan enforcement; unencrypted local storage and backups; weak PIN storage design; demo login path; admin page not backed by real authorisation; no CI; never run on a real Android device. None of these carry over.

## Reusable knowledge (after validation)
Per-currency independent balances; "overdue = positive balance and an unpaid dated debt past due" (needs redefinition with explicit allocations, OD-5); WhatsApp number normalisation idea (strip `+`/`00`, default country code); the lesson that Arabic numerals and phone numbers need LTR isolation inside RTL text.
