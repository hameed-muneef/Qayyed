# Agreed items checklist

Every item the owner has agreed to, with its state. Rule from the owner (Telegram 33017564): build everything discussed, drop nothing. Updated at each increment.
"Built" means code exists and the CI emulator test covered it. "Partly" says what is missing. Nothing here is ticked without that.

- [x] Wording: debt "دين عنده", payment "دفع لي", supplier payment "ما دفعته له", remaining "الدين باقي له عندي" (D-23). Built in all screens.
- [x] Backup and restore screens (file picker, password, recovery key, verify). Partly: system file picker not driven in tests.
- [x] PIN lock and settings (country change with warning, theme). Partly: biometric not built, no Keystore pepper.
- [x] Country setting warning (settings, with audit).
- [x] Dark theme switch exists. Partly: only seen on the settings screen.
- [~] Home redesign with general statistics, no customer list (Telegram 33001182, 33006290, 33008482): totals per currency, net, this month collected and supplier purchases, counts, weekly chart, backup status. Recent-movements log removed from Home by owner (Telegram 33200291): Home is statistics only; entries live on customer/supplier profiles. Overdue replaced by debt age buckets (D-27).
- [~] Exchange-rate estimate (Telegram 33014479). Built: FxEstimate (unit-tested, 110,000 case), rates screen under More, Home card. Not built: base currency picker (base = country currency). Rates are kept in app settings, not in the backup (my assumption). Spec: SCREEN_SPECS section 8, decisions D-24, OD-37.
- [ ] Collection tab and reminders
- [ ] 30-customer free cap and Pro gating
- [ ] License verifier and activation
- [ ] Reports and PDF statement
- [ ] Formatted Excel export
- [ ] CSV export
- [ ] 10-second undo countdown (Undo button exists, no timer)
- [ ] Call and WhatsApp buttons on the customer profile
- [~] New transaction flow, two big cards per step (owner message relayed by the parent, 33134226), no hint text; layout A before that: always-visible button, customer/supplier first then two actions, live person search (name, Arabic normalization, part of phone), inline add (SCREEN_SPECS section 9). Built; phone-only inline add goes to the add-person form.
- [~] Customers list: tap a person opens the profile with دين عنده / دفع لي on top. Statement button not built yet.
- [~] Currency chosen per transaction, default country currency, auto-enabled on use, Pro prompt for others (D-26). Built; real Pro/licence not built.
- [ ] Debt age on the Collection tab and reminders based on age (D-27); optional per-customer reminder interval.

- [~] Light calm palette and compact type on Home, lists, profile, new-transaction (mock-e3, mock-f3; approval relayed by the parent as 33136471). Built, see CI screenshots.
