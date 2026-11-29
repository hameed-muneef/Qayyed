# Agreed items checklist

Every item the owner has agreed to, with its state. Rule from the owner (Telegram 33017564): build everything discussed, drop nothing. Updated at each increment.
"Built" means code exists and the CI emulator test covered it. "Partly" says what is missing. Nothing here is ticked without that.

- [x] Wording: debt "دين عنده", payment "دفع لي", supplier payment "ما دفعته له", remaining "الدين باقي له عندي" (D-23). Built in all screens.
- [x] Backup and restore screens (file picker, password, recovery key, verify). Partly: system file picker not driven in tests.
- [x] PIN lock and settings (country change with warning, theme). Partly: biometric not built, no Keystore pepper.
- [x] Country setting warning (settings, with audit).
- [x] Dark theme switch exists. Partly: only seen on the settings screen.
- [~] Home redesign with general statistics, no customer list (Telegram 33001182, 33006290, 33008482): totals per currency, net, this month collected and supplier purchases, counts, weekly chart, backup status, recent activity. Partly: overdue amount not built (no due dates are captured yet).
- [ ] Exchange-rate estimate (Telegram 33014479). Spec: SCREEN_SPECS section 8, decisions D-24, OD-37.
- [ ] Collection tab and reminders
- [ ] 30-customer free cap and Pro gating
- [ ] License verifier and activation
- [ ] Reports and PDF statement
- [ ] Formatted Excel export
- [ ] CSV export
- [ ] 10-second undo countdown (Undo button exists, no timer)
- [ ] Call and WhatsApp buttons on the customer profile
- [ ] New transaction flow: always-visible button, customer/supplier first then two actions, live person search by name or phone with Arabic normalization, inline add new (SCREEN_SPECS section 9). Waiting for owner choice of layout A or B.
- [ ] Customers list: tap a person to open the profile with دين عنده / دفع لي on top, statement as a secondary action.
