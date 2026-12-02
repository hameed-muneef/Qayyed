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
- [x] Collection tab and reminders. CI-verified: tab, FIFO age buckets, the due list, a real notification posted once a day (emulator test). Partly: the More-screen switch is built but not yet driven in a test; snooze and per-customer interval not built; Android 13+ permission prompt and the 09:00 alarm not seen on a real device.
- [x] 30-customer free cap and Pro gating. CI-verified: 31st customer refused, suppliers and existing customers not limited, Pro lifts it. Partly: no way to buy or get Pro yet.
- [~] License verifier and activation. Verifier (ES256, device id, grace, clock rollback) is unit-tested and the licence screen rejects a junk token on the emulator. Owner chose the offline issuer tool, no server (Telegram 34127518): tools/issuer built (Docker web GUI, menu, presets incl. lifetime, reports, WhatsApp text), interop-tested against the verifier with a throwaway key (CI result to confirm). Not done: the owner public key is missing (OD-13), so no real token can activate Pro; no key-redeem server (deferred by choice); tool not tried on Windows/macOS or with a real phone; ANDROID_ID across reinstall not verified.
- [~] Reports and PDF statement. Statement PDF (Android PdfDocument, Arabic RTL, repeating header, Western digits) is built and rendered back on the emulator. Digits: Western (123) everywhere, decided by the owner (Telegram 34016109, relayed by the parent); no Arabic-Indic option. Not done: period picker, reports screen.
- [~] Formatted Excel export (Pro). Built: hand-written OOXML writer (no library), RTL sheet, real numeric amount cells, frozen header, fit-to-page, opening line, Pro-gated button. Unit-tested (zip + XML parse). Not verified: opened in real Excel or Sheets; file save through the system picker. Not built: period filter.
- [x] CSV export: one file per currency, UTF-8 BOM, Arabic currency names, plain 2-decimal amounts, formula guard, file name pattern. Unit-tested in CI; profile buttons built. Not done: the actual file picker save was not driven in a test; period filter.
- [~] 10-second undo countdown: built ("تراجع (n)"). The screenshot of the countdown was not reviewed.
- [~] Call and WhatsApp buttons on the profile: built and visible on the emulator. Not verified on a real device.
- [~] New transaction flow, two big cards per step (owner message relayed by the parent, 33134226), no hint text; layout A before that: always-visible button, customer/supplier first then two actions, live person search (name, Arabic normalization, part of phone), inline add (SCREEN_SPECS section 9). Built; phone-only inline add goes to the add-person form.
- [~] Customers list: tap a person opens the profile with دين عنده / دفع لي on top. Statement buttons (table and PDF, per currency) built.
- [~] Currency chosen per transaction, default country currency, auto-enabled on use, Pro prompt for others (D-26). Built; real Pro/licence not built.
- [ ] Debt age on the Collection tab and reminders based on age (D-27); optional per-customer reminder interval.

- [~] Light calm palette and compact type on Home, lists, profile, new-transaction (mock-e3, mock-f3; approval relayed by the parent as 33136471). Built, see CI screenshots.

## Update 2026-11-29 (state on feature/qayyid-v1, CI-proven only where stated)

- [x] Android 16 target: compileSdk/targetSdk 36 (AGP 8.10.1, Gradle 8.11.1), minSdk 26. CI emulators API 30 and 36 green on 979f8cf; 16 KB page-size zipalign check passes. Not tested: real Android 16 device, large-screen behaviour beyond one emulator size.
- [x] Database key recovery (ADR-005): recovery path if the key is lost, unit and emulator tests green. Not tested: real key loss on a device.
- [x] Issuer tool hardening: scrypt + AES-GCM key file, v1 upgrade, wrong-try pause, idle auto-lock; checked in the issuer-docker CI job. Not done: base image digest pin.
- [x] Neutral licence wording and free-only first release (no price or tier text, no developer line in About).
- [x] Reversal word "إلغاء قيد" in the statement CSV/xlsx/PDF. Docs USER_JOURNEYS, SCREEN_SPECS, DESIGN_SYSTEM still say "تصحيح" (to update).
- [~] WhatsApp: share statement file (explicit tap, one-time warning, no INTERNET) and customer reminder button. CI covers the share intent, URI bytes, cache-only exposure and the no-WhatsApp failure. NOT tested: real WhatsApp, Arabic rendering inside WhatsApp, the dialog on a device.
- [~] Statement PDF render check (API 36): Arabic shaping, RTL, page numbers viewed on pages 1 and 3 of the long file; no boxes seen.
- [~] Font 2.0 dark and largest amount 99,999,999,999.99: test added, screenshots to be reviewed from CI.
- [~] Reminder section "من أذكّره اليوم" on the Collection screen (30 days, changeable in More > Settings, stepper 5 to 365). Built, CI emulator test covers listing, the add-number line, the no-WhatsApp failure and the resend confirm. The old full list stays below it, so rows appear twice (accepted by the owner for now). The 9am notification uses the same threshold (owner, 36324562). Not tested: real WhatsApp.
- [~] Repayment badge: domain logic and unit tests only, no UI and no strings applied yet. Numbers (3 paid debts, floor 7 days, x1/x2, cap 90, grace 3) are draft judgment, not owner decisions.
- [ ] Reports page hidden in release 1. Credit limit (needs Room v2 and a migration) not started; risk assessment owed.
- Release 2 only: backup to Drive or any destination (paid), restore stays free. Nothing of it is in release 1.
- Unverified: AA contrast, real Excel, fingerprint prompt on an emulator, reboot on a device, release signing, applicationId app.qayyed (owner decision; permanent once published).
