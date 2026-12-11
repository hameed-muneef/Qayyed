# Open decisions and assumptions

Status updated after the owner's answers (Nov 29, 2026). Decided items are in section "Decided" and are removed from the open tables. Each remaining item is **[OPEN]** (owner decides) or **[ASSUMPTION]** (working default). "Proposal" is a recommendation, not a decision.

## Decided by the owner

> **Enforcement suspended (11 Dec 2026).** The owner ordered every free-tier gate removed from the app. D-6, D-10, D-11, D-13 and D-15 stay on the record as the plan, but nothing is blocked until the 300-entry counter is built: `CurrencyPolicy.allowed` allows every code, `Store.setCurrencyEnabled` takes every currency, `Store.addParty` takes every customer, and the licence screen gates nothing while still taking a token. See docs/monetization.md section 8.
| ID | Decision | Applied in |
|---|---|---|
| D-1 | At most 2 decimals for every currency (minor exponent 2); display hides `.00`. | LEDGER_AND_DATABASE_DESIGN |
| D-2 | YER is not forced to whole numbers; display precision may later be set per currency without changing the stored value. | LEDGER_AND_DATABASE_DESIGN |
| D-3 | Note and date of a recorded entry may be edited, with an audit record of old value, new value and time. | LEDGER_AND_DATABASE_DESIGN |
| D-4 | Amount, currency and party are never edited after posting. Correct with a reversal entry, then a new correct entry. | LEDGER_AND_DATABASE_DESIGN |
| D-5 | CSV export is free always. (Backup creation became paid, see D-42; restore stays free.) Formatted Excel is PRO (CSV stays free). | PRODUCT_REQUIREMENTS |
| D-6 | Principle after expiry approved: data stays readable and exportable; limits apply to creating new customers beyond 30 and to Pro features. | PRODUCT_REQUIREMENTS, LICENSING_DESIGN |
| D-7 | minSdk 26 (Android 8.0) as the start, to be confirmed after testing libraries and target devices. | SYSTEM_ARCHITECTURE |
| D-8 | PIN: 6 digits by default, 4 digits allowed. | SECURITY_REQUIREMENTS |
| D-9 | License model is a **fixed spec**, see LICENSING_DESIGN section 1. | LICENSING_DESIGN |

| D-10 | Pro definitions: advanced PDF, advanced reports, collection tools, formatted Excel, extra currencies as listed in PRODUCT_REQUIREMENTS section 6 (32701615). | PRODUCT_REQUIREMENTS |
| D-11 | After expiry: payments and settlement on existing customers allowed even above 30; a used currency is never hidden or deleted; only new customers beyond 30 and new currencies are blocked. | PRODUCT_REQUIREMENTS, LICENSING_DESIGN |
| D-12 | Monthly and yearly licenses, 14-day Pro trial, 7-day grace (test start, not final), no final prices yet. Expiry verified locally; the ledger never depends on the server. | LICENSING_DESIGN |
| D-13 | Free tier: 30 customers, one currency, basic ledger, CSV, encrypted backup. | PRODUCT_REQUIREMENTS |
| D-14 | The encrypted backup must restore on a new phone and must not depend on a key kept only on the old phone. | BACKUP_AND_RESTORE_DESIGN |

| D-15 | The free currency after expiry is the currency of the merchant's country, not the first one used. Other used currencies stay visible and settleable (D-11); new currencies need Pro. | PRODUCT_REQUIREMENTS, LICENSING_DESIGN |

| D-16 | Distribution starts with a direct APK (link or WhatsApp). Google Play is looked at later, because Play may require its own billing, which conflicts with manual keys. | LICENSING_DESIGN |
| D-17 | Wallet and payment account numbers are later configuration; they block nothing now. | LICENSING_DESIGN |
| D-18 | The 14-day trial is a one-time trial key, sent manually, bound to the device; the server prevents repeats (no local-only trial). | LICENSING_DESIGN |
| D-19 | License server: a cheap Cloudflare worker or a small local program (owner's words; hosting not final). Holds no customer data. Prices later. | LICENSING_DESIGN |
| D-20 | Branch history cleanup: new clean branch `feature/qayyid-v1` from main with the current docs and scaffold; the old branch is deleted with a normal delete. Old head feb898a. | n/a |
| D-40 | Support and privacy contact lines (owner): phone and WhatsApp +967770428433 and +201150635538; emails cairoyemen@gmail.com and hameedmuneef2014@gmail.com. Not yet shown in the app: no placeholder existed, and an About/Help line needs approved Arabic wording. | About screen, privacy text |
| D-41 | Developer name: exactly "Hameed Moneef" (Latin spelling), per Hameed on 2026-11-29. Replaces the earlier "Lubb Labs" name, which was taken. A name only, not a claim of a registered company. The About screen currently shows no developer line; adding one needs an approved Arabic string and Main's go-ahead. |

Note on D-6: the message said the 30-customer limit would be clarified "below", but no clarification text was in the message. Until the owner says otherwise OD-3 stays as proposed (active customers count; archived and suppliers do not).

## Still open (owner)
Prices (OD-9),  the final license server host (OD-13); distribution beyond the first APK (OD-24), plus the items in the tables.

| ID | Question | Proposal |
|---|---|---|
| OD-36 | How the country is set. Proposal (not decided): chosen at onboarding in the business profile, changeable in settings. Changing it changes which currency is free, so it should warn and be logged in the audit trail. Also needed: the country-to-currency list (YER, EGP, SAR, AED are known; other Arab countries need a mapping) and what happens when the merchant works in a currency that is not their country currency. | See left. |

## Needs an answer before Stage C/D (data model and foundation)
| ID | Question | Proposal | Blocks |
|---|---|---|---|
| OD-2 | FREE tier is "single currency". Which one, chosen when? Can it be changed? Are existing records in another currency still shown after downgrade? | Chosen at business setup; change allowed only while no entries exist in it; see OD-10 for downgrade. | Currency settings |
| OD-3 | 30-customer limit: do archived customers count? A party that is both customer and supplier? Do suppliers count? | Count active parties having a customer role; archived do not count; suppliers do not count. | Licensing |
| OD-4 | Human-readable reference format. | `D-000123` debts, `P-000123` payments, `R-000123` reversals, `S-2026-000045` statements; per-installation counters. Must be unique per installation only (no sync). | Ledger schema |
| OD-6 | Overpayment display. | Remainder stays an unallocated credit on that account (shown "رصيد لصالح العميل"); never auto-converted to a payable. | Ledger rules |
| OD-7 | Are write-offs, discounts or manual adjustments in v1? | Not in v1. Schema reserves `ADJUSTMENT` entry type. | Scope |
| OD-8 | Currency conversion: UI in v1, or schema-only? Names of "market contexts" (e.g. Aden vs Sana'a rates)? | Schema and domain rules in v1; no UI until the owner defines the workflow and context names. | Scope |
| OD-28 | Spelling and ids: product text "QAYYID", legacy repo/app used "Qayyed". Application id. | Application id `app.qayyed` (owner decision 2026-12-02; permanent once published). Source package stays `app.qayyid`. | Foundation |
| OD-31 | Single business profile in v1. | Yes (multi-branch is BUSINESS, future). | Scope |

## Needs an answer before Stage F/H (security, backup, licensing)
| ID | Question | Proposal |
|---|---|---|
| OD-9 | **Prices only** (monthly and yearly). Durations decided (D-12). | None invented. Waits for a willingness-to-pay test and payment-method fees. |
| OD-13 | License server (now required: it redeems and binds keys) and admin dashboard: technology, hosting, who operates, where receipt images are stored, retention. | Small separate service, separate repo; no merchant financial data. Not decided; Supabase reuse is possible but the legacy schema contains merchant tables that must **not** be reused. |
| OD-14 | Device replacement. Fixed: no automatic transfer. Open: the manual support process (proof, how many transfers). | Support revokes the old binding and issues a new key; limits to be defined. |
| OD-16 | Backup KDF: Argon2id (needs a vetted library) vs PBKDF2-HMAC-SHA256 (platform, weaker against GPUs). | Argon2id if the dependency is acceptable (ADR-007); else PBKDF2 with >= 600,000 iterations. |
| OD-17 | Recovery mechanism: password only, or password plus printable recovery key? | Both: password required, generated recovery key offered (ADR-007). |
| OD-18 | SQLCipher: licence terms, maintenance status, Android 15/16 KB page-size support. | **Not verified.** Verify in Stage C before ADR-004 is final. |
| OD-32 | Auto-lock default. | 1 minute after leaving the app, configurable (immediate, 1, 5, 15 min, never). |
| OD-26 | Usage statistics for the admin dashboard: which events, opt-in or not. | None collected unless owner defines; install id + plan + app version only. Must be disclosed in privacy text. |

## Product, UX and market
| ID | Question | Proposal |
|---|---|---|
| OD-19 | Digits: Latin (0-9) or Arabic-Indic. | Latin default (matches legacy and common local usage), setting to switch. |
| OD-20 | Languages. | Arabic only in v1; strings externalised so English can be added. |
| OD-21 | Arabic terminology and dialect (Yemeni vs Egyptian vs MSA). Which words for "owed to me"/"I owe". | MSA-leaning plain words; native-speaker review of every string before release. Mockups use draft copy. |
| OD-23 | Reminder defaults (time of day, how many days before due, notification privacy). | 09:00 local, 1 day before + on due date + overdue weekly; amounts hidden on lock screen by default. |
| OD-24 | Distribution (no in-app payment is fixed, which reduces but does not remove Play-policy risk): Google Play, or APK direct? Play policy may require Google Play Billing for digital subscriptions, which conflicts with manual wallet receipts. | **Not verified.** Check current Play policy in Stage H. Affects whether payment flow can exist inside the app. |
| OD-25 | Any real data to migrate from the legacy PWA? | Assumed none (demo/seed data only). |
| OD-27 | BUSINESS tier (employees, branches) | Out of scope for v1; only keep audit `actor` field. |
| OD-29 | A party who is both customer and supplier: separate or netted view? | Separate receivable and payable accounts, never auto-netted; party screen shows both. |
| OD-33 | Dark theme default. | Follow system, with manual override. |

## Working assumptions (no answer needed unless wrong)
- A1: One business per installation; one device; no multi-user.
- A2: Android phone form factor first; tablets work but are not specially designed.
- A3: Backups are user-initiated, plus gentle reminders; no automatic upload ever.
- A4: Sample data in mockups is fictional.
- A5: Dates in Gregorian calendar; Hijri display not in v1.

## Implementation decisions (backup stage)
- D-21: Backup KDF = PBKDF2-HMAC-SHA256 (own implementation, 600k iterations default, stored in header). OD-16 closed. Source: my choice to avoid a native dependency; owner may still ask for Argon2id later (format version bump).
- D-22: Backup file = logical rows (JSON lines) in an AES-256-GCM chunked container with password + recovery-key wraps; PIN and phone keys are not included. Per D-14.
- D-23: Debt and payment wording (owner): customer "دين عنده" / "دفع لي"; supplier payment "ما دفعته له"; remaining "الدين باقي له عندي". My choices for what he did not state: supplier debt "دين له عندي", customer remaining "الدين باقي عنده", Home quick buttons use the customer wording, history rows use the wording of their side, save buttons read "حفظ: <wording>". Owner may change any of these.

## Home and exchange rates
- D-24: Home shows statistics only, no customer list (owner). Overdue amount is not built because due dates are not captured yet.
- OD-37: Is the exchange-rate estimate a Pro feature? Likely, because multi-currency is Pro. Owner to decide.
- OD-38: Backup warning on Home turns amber after 7 days. Assumption, not an owner decision.
- D-25: Layout A approved (owner): always-visible "＋ عملية جديدة" button on Home, Customers and Suppliers; flow = customer/supplier, the two fitting actions, person search, amount.
- D-26: OD-36 resolved by the owner: the currency is chosen per transaction on the amount screen, default = the country currency. Using a currency in a transaction switches it on automatically; changing country never blocks entries. Free plan = country currency (plus currencies the books already use); other currencies show a Pro prompt. The licence verifier is not built, so the app is a fixed free plan for now (Entitlement.pro = false). Open: the list of currencies beyond the four country currencies (no USD yet), and what "Pro" costs (OD-9).
- D-27: No due-date field on debts (owner). "Overdue" is replaced by debt age: buckets 0-30, 31-60, 61-90, 90+ days, estimated by taking payments off the oldest debts first. Collection list and reminders will be based on debt age (to build). Optional per-customer reminder interval only if simple.
- D-28 (was OD-39, accepted by the owner): Aging is an estimate that mirrors the payment-allocation rule; if allocations are ever edited by hand the Home numbers may differ from the statement. Owner to confirm that is acceptable.
- D-42 (owner decision): creating a backup (manual, share sheet, Drive, automatic) is a paid feature from the Billing release. Restore stays free forever; stored backups are never deleted by the app. Release 1 (owner chose option A on 2026-11-29): manual backup stays in release 1 and is not gated; no text anywhere may call backup free or free forever; the gate arrives only with the Billing release. Restore and CSV stay free always.
- D-43 (2026-12-03): a debt that holds both a hand row and a wallet row from the same payment loses its "from the wallet" label when the payment's distribution is saved unchanged (the two rows become one hand row). Label only; totals, held credit and owed amounts are identical. Accepted for now; revisit only if the owner sees it. Test: WalletMovementTest.aDebtWithBothAHandRowAndAWalletRowKeepsItsTotalsOnAnUnchangedSave.
- D-44 (2026-12-03): a live placement in an incoming box file does not revive a row voided on this phone; the merchant re-places it himself. The rule exists because a file arriving from a partner must never silently undo a withdrawal the merchant made on his own phone, which is exactly the kind of silent change that makes him distrust the books. Consequence, stated so nobody later "fixes" it into a silent revive: after a merchant clears his placements to unstick a refused file, the two phones may differ by that amount until he places it again, and his own screen shows the money open. Tests: SharedBoxWalletTest.clearingThePlacementsOnThatPaymentLetsTheSameFileThroughAfterwards asserts the file lands and the difference in both directions.
