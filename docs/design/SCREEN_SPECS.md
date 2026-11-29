# Screen-by-screen specifications

Mockups: [mockups/](mockups/) (sheet numbers in brackets). Draft Arabic copy. States listed per screen; every screen also needs the common states in section 3. Entitlement-gated items say so. [OPEN] items point to OPEN_DECISIONS.

## 1. Navigation
Bottom bar (5): الرئيسية · العملاء · الموردون · التحصيل · المزيد. Depth <= 3 (tab -> profile -> transaction details). Global quick actions: "دين عنده" and "دفع لي" on Home; "+" on lists; "دين عنده"/"دفع لي" (customer) and "دين له عندي"/"ما دفعته له" (supplier) on profiles (party preselected). Add-debt and payment are full-screen flows with the numeric pad, back returns without saving after a "discard?" check only if an amount was typed. Android system back always works. More holds: reports, reminders, backup, security, subscription, appearance, about/privacy, business profile.

## 2. Screens (21 required)
| # | Screen [sheet] | Purpose and content | Primary action | Key states and rules |
|---|---|---|---|---|
| 1 | Splash [01] | Logo, name, tagline; shown while DB opens/migrates | none | If DB key invalid: route to recovery message (restore from backup). Max ~1 s normally. |
| 2 | First launch [01] | Value in 3 lines: data only on phone, offline, encrypted backup in your hands | ابدأ | Secondary: "استرجاع من نسخة" (J8). No permissions asked. |
| 3 | Business profile [01] | Shop name (required), country, phone, currencies (preselected by country) | متابعة | FREE tier: one currency only (OD-2), note shown. Logo later in settings. Validation inline. |
| 4 | Home dashboard [01, 07 dark] | Receivables per currency, payables per currency (separate cards, never summed), quick actions, today's collection summary, recent transactions | دين جديد / تسجيل دفعة | Empty: empty-state with "أضف أول عميل". Many currencies: stacked list, largest first, expandable. Backup-stale banner (OD-23-like). Overdue count in amber. |
| 5 | Customer list [02] | Search (name, phone), filters: all / owe me / overdue; rows with balance per currency | + عميل جديد | Paginated; balances from ledger; archived hidden behind filter. Search is Arabic-normalised. FREE cap 30 new customers: paywall explains (OD-3, D-11). |
| 6 | Supplier list [02] | Same for suppliers; due soon chips | + مورد جديد | A party with both roles appears in both lists, each showing its own side's balance. |
| 7 | Customer profile [02, 07] | Contact (call, WhatsApp), balance per currency (card), actions دين عنده / دفع لي / كشف, history list with type, date, signed amount | دفع لي | Reversed entries shown struck/"ملغى" with link to its reversal. Other-side balance shown if the party is also a supplier. Notes/attachments section. Archive in overflow. |
| 8 | Supplier profile [02] | Mirror of 7 with payable semantics (rust) | ما دفعته له | Same rules. |
| 9 | Add customer [03] | Name (required), phone, role toggles, note | حفظ | Duplicate name/phone warning, never blocked. Role toggles let it also be a supplier. |
| 10 | Add supplier [03] | Same | حفظ | Same. |
| 11 | Add debt [03, 07] | Party (pre-filled or search + inline new), currency chips, amount (numeric pad), optional: note, due date, photo | حفظ: دين عنده (or دين له عندي) | 3 main steps (party, amount+currency, save). Last-used currency preselected. Amount > 0 and under ceiling. Disabled currency not offered. Optional fields collapsed. Result: confirmation sheet with undo. |
| 12 | Record payment [03, 07] | Party, currency, amount, "المبلغ كامل" shortcut, allocation line (oldest first, tap to change; or unallocated) | حفظ: دفع لي (or ما دفعته له) | Overpayment: shows credit remainder text. Allocation limited to same currency and side. Receipt shareable afterwards. |
| 13 | Transaction details [04] | Type, amount, reference, dates, due date, settled/remaining, attachments, audit history | تصحيح / إرسال | Correct opens dialog [08]: cancel entry, or cancel and re-enter. Old values remain visible. Debts with active allocations explain they must be un-allocated first. |
| 14 | Account statement [04] | Period selector, currency, preview of the PDF layout, share PDF, Excel (PRO) | مشاركة PDF | Works offline. One section per currency; opening balance, lines, closing balance, reference S-YYYY-NNNNNN, generation date. Long statements paginate. Loading and failure states. |
| 15 | Daily collection [04] | Overdue and due-today totals per currency, rows with call and WhatsApp buttons, recently collected | واتساب | Totals per currency not summed. Expected collection = outstanding of debts due. WhatsApp opens prefilled editable text; merchant sends. "Enhanced" features gated per D-10. |
| 16 | Reminders [04] | Toggles for due, overdue, notification privacy; upcoming list; custom reminder | + تذكير خاص | Permission rationale then system prompt on first enable (Android 13+). Denied state explains and offers settings. Late-delivery notice. |
| 17 | Reports [05] | Receivable ageing per currency, top debtors, monthly summary | | Scope per D-10; advanced ones PRO. Minimal charts (bars only). |
| 18 | Backup and restore [05] | Last backup, backup now, password/recovery key, restore, history | احفظ نسخة الآن | Success shows file name, size, verified badge. Failure explains reason and that data is unchanged. Restore flow J8 with summary and confirmation. |
| 19 | Security [05] | PIN, biometric, auto-lock, hide in recents, plain-language statement of what protection means | | Change PIN needs old PIN. Throttling state shows remaining delay. Screenshots allowed toggle with warning. |
| 20 | Licence status [05] | Current status and expiry, this phone's code with a copy button, enter-key field. No plan cards, no prices, no "how to get a key" help, no contact or payment text (see LICENSING_DESIGN; mockup [05] still shows the older plan-card flow and must be redrawn), "your data stays accessible" note | (none) | States: FREE, ACTIVE, GRACE (banner), EXPIRED, INVALID, key rejected (already used / unknown), server unreachable (current activation kept). Never claims activation before a verified token. |
| 21 | General settings [06] | Shop profile, currencies, appearance, digits, language (v1 Arabic), about, privacy text | | Privacy text lists exactly what leaves the device (after verification). |

## 3. Common states for every screen
Loading (skeleton, never a blocking spinner for local data), empty (illustration, one sentence, one action) [06], error (what happened, what is safe, next action) [06], offline (no banner needed: offline is normal; only license screens mention connectivity), locked (lock screen, amounts hidden in recents), low storage (explain before writing), very large font scale, small 320 dp width, landscape (works, not optimised).

## 4. Interaction rules
Save confirmation: confirmation sheet with check, new balance, undo (10 s), share [08]. Undo creates an immediate reversal (audited). Destructive wording uses "إلغاء القيد" not "حذف". No deletion of financial records anywhere. Number input via in-app pad to avoid keyboard digit/locale problems. Phone numbers always shown LTR-isolated.

## 5. Messaging templates (editable before sending, never auto-sent)
Five templates (debt reminder, payment confirmation, statement notification, payment request, friendly overdue reminder); placeholders {name} {shop} {amount} {currency} {date}. The legacy reminder wording is a starting point only; final wording: OD-21. Country code handling for `wa.me` by business country (assumption: 967 YE, 20 EG, 966 SA, 971 AE).

## 6. Not designed yet (Stage B follow-ups)
Landscape/tablet; attachment viewer; PIN/lock screen visuals; restore wizard step visuals; license import by file/code; admin dashboard (separate product); onboarding for existing PWA users (none assumed, OD-25); accessibility review with TalkBack on a device.

## 7. Copy update (owner, Telegram 32999100)
Customer side: debt = "دين عنده", payment = "دفع لي", remaining = "الدين باقي عنده". Supplier side (mirrored by me in the same style, not given by the owner except the payment label): debt = "دين له عندي", payment = "ما دفعته له" (owner), remaining = "الدين باقي له عندي" (owner). Implemented in `Strings.kt` (`debtWord`, `paymentWord`, `remainingWord`). Home buttons use the customer wording; the add screen switches to the supplier wording when the supplier chip is chosen. Still draft until native review (OD-21).

## 8. Exchange-rate estimate (owner request, Telegram 33014479)
Shown only when 2 or more currencies are in use. Display only: it never changes a balance or an entry.
- Rates screen (More > Exchange rates): for each non-base currency one field "1 <currency> = ___ <base>", with the date it was last set. Editable any time. Base currency picker, default = the shop's country currency.
- Home: one extra card "الإجمالي التقديري" under the per-currency cards, labeled "تقدير بسعر الصرف الذي أدخلته" with the base currency. Per-currency totals stay visible above it. A currency with no rate is left out and the card says so.
- Example to test: 10,000 YER + 200 USD at 1 USD = 500 YER shows 110,000 YER.
- Math: integer minor units, rate stored as an integer scaled by 10^6, round half away from zero once per currency, then add.

## 9. New transaction flow (owner, Telegram 33042889, 33044961, 33047908; agreed in chat, layout A vs B still open)
A button "＋ عملية جديدة" always visible on Home opens a short flow:
1. Customer or supplier (two choices).
2. Two actions that fit: customer = "دين عنده" / "دفع لي"; supplier = "دين له عندي" / "ما دفعته له".
3. Pick the person with live search: name or phone, suggestions from the first letters or digits. Name matching ignores Arabic diacritics and treats أ إ آ ا, ى ي, ة ه as the same; phone matching works on any part of the number (digits only). When nothing matches, an inline "add new" row creates the person with the typed text and continues.
4. Amount on the number pad, optional note, save (existing confirmation and undo).

## 10. Currency per transaction and debt age (D-26, D-27)
- Amount screen: currency chips, default = country currency; a locked chip for currencies the plan does not include; tapping it explains that extra currencies are in the paid plan.
- Exchange-rate estimate (section 8): the base currency defaults to the country currency; a currency is listed on the rates screen once it appears in the books (automatically enabled by use).
- Home: card "عمر الديون عند العملاء" with four rows (حتى ٣٠ يوم, ٣١ إلى ٦٠, ٦١ إلى ٩٠, أكثر من ٩٠) per currency; a note says it is an estimate. The Collection tab will list customers by oldest unpaid debt (to build).
