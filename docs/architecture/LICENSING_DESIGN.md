# License design: one-time, device-bound activation keys

Status: **the model in section 1 is a fixed spec** (owner decision, Telegram 32693977). Details in sections 2 to 9 are my design proposals that implement it. Monthly and yearly licenses, a 14-day Pro trial and a 7-day grace period are decided as a test start (D-12); **final prices**, server hosting and the distribution channel are not decided (OD-9, OD-13, OD-24); trial mechanism is D-18. Nothing is implemented. This replaces the earlier receipt-upload and admin-approval flow.

## 1. Fixed spec (owner)
1. Each key is used **once only**.
2. Each key is bound to **one device** at its first successful activation.
3. When the subscription ends, the merchant is sent a **new key**.
4. The new key **renews the subscription on the same device**.
5. A license cannot be moved to another phone automatically.
6. No online payment and no complex subscription system inside the app.
7. Keys are sent **manually** by WhatsApp or another agreed channel.
8. After activation the app works **offline**, with a **grace period** for license checking.
9. Customer and debt data stay fully local and never reach the license server.
10. The server **rejects key reuse even if the app was deleted or reinstalled**.
11. Renewal must be designed so that **a temporarily unreachable server never loses the current activation**.

## 2. Key and token
- **Activation key**: random, high-entropy, typed or pasted by the merchant, grouped for reading (for example 5 groups of 5 characters from an unambiguous alphabet, about 100+ bits). Generated and stored (hashed) only on the server. The key itself is not a signed license; it is a one-time voucher. Exact format: proposal, owner may change.
- **License token**: after the server accepts a key it returns a signed token, stored locally. ES256 (ECDSA P-256) as in ADR-013, public key embedded in the app, private key only on the server.
```
payload: { "v":1, "lid":"<license uuid>", "did":"<device id hash>", "plan":"PRO",
           "iat":..., "nbf":..., "exp":..., "grace_s":..., "seq":<renewal counter> }
```
No personal data and no business data in the token or in any request.

## 3. Device identity (technical risk, needs verification)
Rule 10 means the binding must survive uninstall and reinstall, so a random id stored inside the app is not enough (it disappears on uninstall; the earlier design used it). Candidate: `did = SHA-256(ANDROID_ID || app salt)`. From Android 8 `ANDROID_ID` is scoped per app signing key, user and device and is normally kept across uninstall and reinstall of the same signed app, but it changes on factory reset and can differ between different signing keys. **This behaviour is not verified here** (no Android SDK, no device). Verification is a Stage D/H task on real devices, including reinstall, factory reset, work profile and a different signing key. If it fails the test, the fallback is that reinstall needs support to re-issue (conflicts with rule 10 only in the safe direction: the key stays burned, support decides). Never use IMEI or serial (permissions, privacy, not available to normal apps).

Consequences: a backup restored on a new phone gets a different `did`, so the license is not valid there (rule 5). Moving phones is a manual support case (OD-14).

## 4. Server behaviour (the server is required)
State per key: `UNUSED -> BOUND(did, lid)`, never back. Redeem request: `{ key, did, app_version }` over HTTPS.
- Key unknown: reject. Key `UNUSED`: bind to `did` in one atomic transaction, create license, return token.
- Key already `BOUND` to the **same** `did` and same request: **idempotent**, return the same token again (so a lost response or a reinstall on the same device does not burn the key).
- Key `BOUND` to a **different** `did`: reject (rule 10). This holds forever, including after reinstall.
- Rate limiting and lockout on repeated bad keys; keys never logged in plain text.
The server holds: key hashes, license ids, device id hashes, plan, dates, app version. Nothing else.

## 5. Renewal without losing activation (rule 11)
A renewal key is a new key bound to the **same** device, extending the license. Rules:
1. The app keeps the **current valid token** until a new token has been received, signature-verified and written; only then it replaces it (write new, fsync, switch pointer; never delete first).
2. Redeeming a renewal key is idempotent per (key, `did`), so the merchant can retry after a timeout.
3. If the server is unreachable, nothing changes: the current token stays active and the merchant sees "تعذر الاتصال، حاول لاحقاً". The renewal key stays unused on the server and can be entered later, also after the old token has expired (within or after grace).
4. The new token's `exp` is computed by the server as `max(old exp, now) + period`, so renewing early loses no paid days and renewing late does not backdate.
5. The server accepts a renewal key only for the `did` that holds the license (`lid`), identified by the old token or by `did`.
6. The app never asks the server to validate an existing license in order to keep working. Offline validation is local (section 6).

## 6. Local verification (pure function in `core:domain`, JVM-testable)
1. Parse and reject unknown `alg`, `typ`, `v`. Select public key by `kid`. Verify signature. Check `did` equals this device.
2. Clock-rollback guard: `now' = max(system time, last_seen_time)` with a persisted high-water mark; there is no backwards tolerance (owner decision): a backwards clock never extends entitlement, and a one-off forward jump keeps the later time (known lockout case M3).
3. State: `FREE` (no token) | `ACTIVE` (`nbf <= now' < exp`) | `GRACE` (`exp <= now' < exp + grace_s`) | `EXPIRED` | `INVALID` (treated as FREE).
No network needed. Grace is 7 days (D-12), applied after expiry or when the license cannot be verified (for example a clock rollback), then Pro features stop and data is untouched. `grace_s` = 604800 in issued tokens. In `GRACE` ACTIVE rules apply plus a visible banner and an easy "enter new key" action.

## 7. Entitlements and expiry (D-6)
FREE rules apply to creating new customers beyond 30, adding a new currency and Pro features only (D-11). Payments and settlement on existing customers are allowed above 30; a used currency is never hidden or deleted. The ledger never depends on the server and opening data never needs a license check. Always allowed in every state: open the app, read every record, record payments and settle debts on existing customers, even above 30 (D-11), CSV export, encrypted backup and restore, basic statements. Existing data above 30 customers is never hidden or deleted. Formatted Excel is PRO (D-5).

## 8. Manual delivery
Admin (or the owner) creates keys in a small tool, sends one by WhatsApp or another channel after being paid outside the app. No receipt upload, no payment screen. A key sent to the wrong person is a leak: the first one to redeem wins; the tool must allow voiding an unused key. Admin tool access control and audit are part of OD-13. WhatsApp sending is manual in v1 (no WhatsApp Business API assumed).

## 9. Limits and threats
- Honest-user enforcement only. A rooted device, patched APK or clock tricks can defeat offline checks; do not claim DRM.
- Key sharing before redemption: first redeemer wins; mitigated by voiding and by sending keys individually.
- Server outage: existing users unaffected (offline); new activations and renewals wait. Server availability and backup of the key database are Stage H requirements.
- Leaked private key: forged tokens. KMS or equivalent, key rotation via `kid`.
- Device-id behaviour on Android is **unverified** (section 3). Google Play policy for this manual model is **unverified** (OD-24).
- Privacy: the server sees a device-id hash and an IP address per request; the privacy text must say so.

## 10. Tests required
Valid; tampered payload; wrong key; wrong `did`; unknown `kid`; `nbf` future; expired; grace boundaries to the second; clock rolled back or forward; huge `exp`; malformed base64; key reuse on same device (idempotent); key reuse on another device (rejected); reinstall on same device; renewal while server unreachable (old token still ACTIVE); renewal response lost then retried; renewal after grace; crash between receiving and storing a new token (old token intact); downgrade with 31+ customers keeps data and blocks only new customers; key rotation with two keys.

## 11. Plans and trial
Trial (D-18): a trial key is issued like any key (single use, manual delivery, 14 days of Pro), and the server records the device id hash so the same device cannot get a second trial key redeemed. A merchant on a different phone could still get one; accepted, since keys are handed out manually. Distribution (D-16): direct APK first. Server (D-19): small worker or local program, only key hashes, license ids and device id hashes.
Free currency after expiry or without a license: the merchant's country currency (D-15, country setting OD-36). Other currencies already used stay visible and settleable.

License period: monthly or yearly, set by the server when a key is issued (the key carries the plan and period server-side). Trial: 14 days of Pro for a new installation (D-12); how it starts and how repeats are limited is D-18. Tests to add: trial start, trial end into grace, grace end, yearly and monthly renewals extending from `max(old exp, now)`.

## 12. ما بعد الإصدار: what changes if Play Billing is added later
First Play release: free-only, with a neutral "رمز التفعيل" field and no mention of plans, prices, payment or contacting anyone to unlock (Google Play Payments policy, rule 4: https://support.google.com/googleplay/android-developer/answer/9858738?hl=en-GB). Details of the later option are in PLAY_BILLING_DESIGN.md (delivered separately). If Billing is added, these change:
- App: a Play purchase button with the price from Google; entitlement becomes "valid Play purchase OR valid token"; cached result with a grace window. The app stops being consumption-only, so no wording about outside purchases is allowed anywhere in it.
- Strings: new neutral purchase strings, to be approved as a list first. planGrace and planExpired wording needs re-review.
- Manifest and CI: the Billing permission appears (CI permission check p32 allowlist must be edited on purpose); whether INTERNET stays absent is UNVERIFIED until a real build is checked.
- Play listing: Play product and price shown by Google; the listing still must not mention codes or outside sale.
- Privacy policy and Data safety: re-answer both (purchases are handled by Google; a backend would change them a lot). The privacy text "حاليًا لا يغادر الهاتف أي شيء" must be reviewed.
- Support: the token chat procedure stays outside the app; double-payment handling and Play refunds need a written rule.
- Tests: fake purchase source on the JVM; real purchase on a Play test track with a Yemeni phone first (payment methods for Yemen are UNVERIFIED).
