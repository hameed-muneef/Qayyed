# Product requirements - QAYYID (قَيِّد)

Tagline: "حسابك محفوظ، وحقك مضمون". Source of truth for fixed decisions: the product owner's master prompt (Telegram 32550973 to 32550990, 2026-11-29). Items beyond it are marked [ASSUMPTION]/[OPEN]; see OPEN_DECISIONS.md.

## 1. Vision
A merchant's trusted digital notebook: offline-first debt and bookkeeping for small and medium merchants (Yemen, Egypt, Saudi Arabia, UAE, other Arabic markets). Central question the app answers instantly, offline: **how much do customers owe me, and how much do I owe suppliers, per currency?**

## 2. Fixed decisions (non-negotiable, from the prompt)
Android only, native Kotlin + Jetpack Compose. No registration, no mandatory login, no phone verification, no cloud accounts. All financial data stays on device; no sync; no central database of debts. Everything essential works offline; internet only for subscription verification and optional external services. Never block a financial operation because of connectivity. Entirely new design. Security, backup and recovery designed in from the start.

## 3. Non-goals for v1
Multi-device sync; accounts; web client; multiple branches/employees (BUSINESS, future); automatic currency conversion; automatic message sending; cloud backup upload by the app; payment processing inside the app; iOS.

## 4. Functional requirements
| ID | Requirement |
|---|---|
| FR-1 | Business profile: name, optional logo, phone, country, enabled currencies. Start using the app with no sign-up. |
| FR-2 | Parties: add, edit, archive (never delete), search by name and phone, notes, attachments (images/documents). One party may hold a customer role, a supplier role, or both. |
| FR-3 | Record debt: party, amount, currency (required); description, due date, image (optional). Generates UUID and reference. Balance updates immediately. |
| FR-4 | Record payment: party, amount, currency (required); partial, full, or unallocated; explicit allocation to existing debts (suggested oldest-first, merchant confirms); receipt generated. |
| FR-5 | Reverse/correct: financial entries are never edited or deleted; a reversal entry plus optional replacement entry, all linked and audited. |
| FR-6 | Undo: after a successful save, a visible undo action for a limited time (implemented as an immediate reversal; the pair stays in history, marked as "undone"). [ASSUMPTION: undo window 10 s in UI; afterwards the merchant uses reverse] |
| FR-7 | Balances per party, per currency, per side (receivable/payable), derived from history. Never mixed across currencies. |
| FR-8 | Dashboard: receivables per currency, payables per currency, quick actions (Add debt, Record payment), today's collection, overdue accounts, recent transactions. |
| FR-9 | Daily collection screen: due today, overdue, expected amounts, recently collected, per-customer balance, quick contact actions (call, WhatsApp). |
| FR-10 | Statements (customer and supplier): merchant, party, period, history, debts, payments, previous balance, final balance, currency, generation date, unique reference. PDF and Excel; offline. |
| FR-11 | Local reminders: due-date, overdue, custom; scheduled locally; work offline subject to OS limits. |
| FR-12 | Sharing: WhatsApp click-to-chat with five editable Arabic templates (debt reminder, payment confirmation, statement notification, payment request, friendly overdue reminder); PDF via Android share sheet; Telegram and others via share sheet. Never auto-send. |
| FR-13 | Reports: totals and ageing per currency, collection history, top debtors. Charts minimal. [OPEN: exact reports, D-10] |
| FR-14 | Backup and restore: manual, encrypted, integrity-verified, versioned, portable across devices, SAF destinations, safe restore that never destroys existing data on failure. |
| FR-15 | Security: PIN, biometric, auto-lock, throttling; encrypted database; audit trail. |
| FR-16 | Subscription: FREE/PRO/BUSINESS tiers; signed offline license; one-time device-bound activation keys sent manually (fixed spec, LICENSING_DESIGN); no in-app payment. |
| FR-17 | Settings: currencies, language/digits, theme (light/dark), reminders, security, backup, about/privacy. |
| FR-18 | Currency conversion records (schema and domain rules only in v1 unless OD-8 says otherwise). |

## 5. Non-functional requirements
| ID | Requirement |
|---|---|
| NFR-1 | Money: integer minor units only; no floating point in any financial calculation. |
| NFR-2 | All writes that touch more than one row are single database transactions. Atomic. |
| NFR-3 | Balances deterministic and reconstructable from the entries; any cached balance verifiable. |
| NFR-4 | Responsiveness (targets, to be measured, not yet verified): cold start under 2 s on a mid-range device; dashboard under 200 ms with 100,000 transactions; lists paginated; search under 150 ms at 10,000 parties. |
| NFR-5 | Runs offline completely, including statement, PDF, Excel, backup/restore, reminders. |
| NFR-6 | Accessibility: min 48 dp targets, font scale to 200 percent, contrast WCAG AA, TalkBack labels in Arabic, RTL everywhere. |
| NFR-7 | Reasonable memory on low-end devices; images downscaled; no loading of full histories. |
| NFR-8 | No unnecessary permissions; no financial data in logs/crash reports; no network traffic except approved destinations (license service). |

## 6. Subscription tiers (owner decisions, Telegram 32693977 and 32701615)
| Tier | Content |
|---|---|
| FREE | Up to 30 customers, one currency, basic ledger (debts, payments, allocation, reversal, basic statements), CSV export. Restore from a backup file. |
| PRO | **Advanced PDF**: professional statement with shop name, logo and contact details; choose period, customer or supplier; debt, payment and closing-balance detail; multi-currency with one section per currency; print or share. **Advanced reports**: customer and supplier movement over a period; debt ageing (recent, 30, 60, 90+ days); most overdue customers and total collections over a period; period comparison, currencies kept separate and never summed with an undocumented rate. **Collection tools**: daily due list; editable WhatsApp reminder templates; manual reminder status (not sent, sent, promised to pay, paid); local scheduled reminders, never automatic sending and no paid messaging service. **Formatted Excel** with print-ready layouts. **Additional currencies**. |
| BUSINESS | future: employees, branches, permissions; out of v1 |

Free currency (decided, D-15): the currency of the merchant's country. Country setting: OD-36 (proposal: onboarding, changeable with a warning).

Always free in every plan and state: CSV export, RESTORE from any backup file or Drive copy, reading all data. Creating a backup (manual file, share sheet, Drive; automatic or not) is a paid feature from the Billing release (relayed decision, batch 19, replaces D-5 for backup; wording of the paid tier is a Billing-release decision). The owner said more features may be considered later.

**After expiry (decided):** data stays readable; restore and CSV export always available, backups already stored are kept, creating new backups stops; the ledger is never disabled and balances are never hidden. Recording payments and settling debts for **existing** customers stays allowed even above 30 customers. Only creating **new** customers beyond the free limit and adding a **new** currency are blocked. A currency that was already used is never deleted or hidden; its records stay visible and can be settled. Pro features stop (reports, advanced PDF, collection tools, formatted Excel).

**Commercial terms (decided as a test start, not final):** monthly and yearly licenses; a 14-day Pro trial; a 7-day grace period after license expiry or when verification cannot be completed, after which Pro features stop without touching data. **No final prices**: they wait for a willingness-to-pay test and payment-method fees. Expiry must be verifiable locally, and opening ledger data never depends on the server.

## 7. Acceptance criteria
As listed in section 20 of the master prompt (product, offline, financial integrity, security, subscription, quality). They are adopted verbatim as the release gate; see roadmap Stage I/J.
