# User journeys

Draft Arabic copy appears in the mockups; wording is subject to OD-21. "Taps" count primary taps after the screen opens.

## J1. First launch (target under 60 seconds, no account)
Splash -> welcome (one screen: what the app does, "ابدأ" ) -> business profile (name required; phone, country, logo optional; currencies preselected from country, editable) -> optional "protect with PIN" (skippable, offered again later) -> dashboard (empty state with one clear action "أضف أول عميل"). No sign-up, no permission requests at this point.

## J2. Add customer, then record a debt (3 main steps)
From dashboard "دين جديد": (1) choose customer (search, or "+ عميل جديد" inline: name only required) -> (2) amount and currency (large numeric pad; last-used currency preselected) -> (3) "حفظ". Optional row "إضافة تفاصيل": note, due date, photo. Result: confirmation with new balance and a visible **undo** (10 s) and "إرسال تأكيد" (WhatsApp).

## J3. Record a payment
"تسجيل دفعة" -> choose party -> amount (button "المبلغ كامل" fills the outstanding) -> "حفظ". Allocation is shown as one line: "سيُسدد: دين 12 نوفمبر 100,000 ثم ..." (oldest first), tap to change or choose "دفعة بدون ربط". Save -> receipt screen -> share. Overpayment shows the remainder as credit (OD-6).

## J4. Daily collection
Dashboard card "تحصيل اليوم" -> list: due today, overdue (by days), each row: name, amount per currency, call and WhatsApp buttons. Tap row -> party profile. Each WhatsApp opens with an editable template; the merchant presses send in WhatsApp.

## J5. Send a statement
Party profile -> "كشف حساب" -> choose period (this month, last 3 months, all, custom) -> preview -> PDF -> share sheet (WhatsApp/Telegram/others). Works offline. Excel from the same screen (PRO).

## J6. Reverse or correct a mistake
Transaction details -> "تصحيح" -> explanation in plain words ("سيبقى القيد القديم ظاهرًا ملغيًا") -> choose "إلغاء القيد" or "إلغاء وتسجيل قيد جديد". Both leave history.

## J7. Back up
More -> النسخ الاحتياطي -> first time: set backup password and see recovery key (must confirm they saved it) -> "احفظ نسخة" -> system file picker (Storage Access Framework) -> success screen with file name, date, size, verified badge. Reminder if no backup for N days (N: OD-23-like setting).

## J8. Restore on a new phone
Install -> welcome has "استرجاع من نسخة" -> pick file -> enter password/recovery key -> app validates **entirely** (header, authentication, schema version, integrity, ledger verification) and shows a summary (business name, counts, date) -> confirm -> restore into a new database; only after success is it swapped in. Failure at any point leaves the previous data untouched and explains why.

## J9. Licence status and activation key
More -> حالة النسخة -> current status and expiry -> this phone's code (copy button) and the key field. The app shows no plan cards, no prices, no "how to get a key" text and no link or contact button on this screen (Google Play Payments policy, rule 4). Any key is obtained outside the app, in a support chat -> enter or paste key -> app contacts the license server once, key is bound to this phone, app works offline afterwards. Renewal: enter the new key; if the server is unreachable the current activation stays and the merchant retries later. Expired: banner, premium features locked per D-11, data and export untouched.

## J10. Security
PIN setup/change, biometric opt-in, auto-lock timing, hide amounts in notifications. Wrong PIN: visible attempts left, then increasing delay. Forgot PIN: only path is restore from backup (data cannot be unlocked without the PIN **if** the PIN guards data; see ADR-005 for what the PIN does and does not protect) [OPEN: forgot-PIN policy].

## J11. Reminders
Entry form due date -> automatic reminder (default per OD-23). Reminders screen lists upcoming, can add a custom one, toggle types. First enabling asks notification permission (Android 13+) with a plain explanation.

## Error and edge journeys (to be designed in detail in Stage B)
Low storage during backup; wrong backup password; corrupted file; license invalid; WhatsApp not installed; notification permission denied; phone clock changed; very large amount typed; duplicate customer name/phone (warn, allow).
