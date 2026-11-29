# Licence issuing: options and recommendation (proposal, nothing built)

Status: **owner chose Option C (Telegram 34127518); Option A tool is built in tools/issuer (see its README)**. Original text: proposal for the owner's decision (his Telegram request 34033124 to think through the key server and activation logic). It extends LICENSING_DESIGN.md; the eleven rules in its section 1 are the starting spec (they were recorded from the owner's earlier messages via the parent; the owner should confirm them when he picks an option). The app side is already built and CI-tested: it verifies a signed ES256 token bound to the phone's device id, offline, with a 7-day grace and a clock-rollback guard. **The app has an empty public-key list today, so no real token activates Pro until the owner makes a key pair (section 5).**

## 1. What has to be decided
Who creates the licence token, and how the merchant gets it. The token format and the app do not change between the options below.

## 2. Option A: offline issuer tool, run by the owner (no server)
Flow: merchant opens the licence screen, which shows the phone's device code, and sends it to the owner by WhatsApp. The owner pays attention to payment (outside the app), runs a small command-line tool on his own computer with the code, plan and period, and gets a token text. He sends it back by WhatsApp. The merchant pastes it into the activation field. Works offline from then on.
- Issuing from the device code: the token carries `did` = that device id, signed with the owner's private key. It works only on that phone.
- One-time and device-bound: a token is useless on any other phone (the app checks `did`). Entering it again on the same phone is harmless. Reinstalling the app on the same phone keeps working (same device id), so no key is "burnt".
- Renewal and expiry: the tool keeps a small ledger file (licence id, device code, expiry, notes). A renewal is a new token for the same device code with expiry = max(old expiry, today) + period. Old token is replaced only after the new one verifies, so a failed paste never loses the current activation (already built). After expiry: 7-day grace, then free rules, data untouched.
- Lost phone or new device: the merchant sends the new device code, the owner decides (free or paid move) and issues a new token for it, and marks the old one as moved in the ledger. The old phone cannot be switched off remotely.
- Revocation: not possible offline. The limit of abuse is one period plus grace, so keep periods short (monthly, or yearly only for trusted merchants). Honest-user enforcement only, as LICENSING_DESIGN section 9 says.
- Trial: a 14-day token issued the same way; the ledger refuses a second trial for the same device code. A factory reset or another phone gets around it. Accepted.
- Cost: 0. Effort: about 1 day (tool + round-trip test against the app's verifier, plus a "send my code" share button in the app). Security: the private key sits on the owner's computer; if it leaks, anyone can mint Pro.
- Fits the spec: rules 1 to 9 and 11 yes; rule 10 (a reinstall cannot reuse a key) holds by device binding rather than by a server memory.

## 3. Option B: minimal licence server
A tiny service (for example a Cloudflare Worker with a small database, or a Supabase function): the owner creates one-time keys in advance; the merchant types a key, the app sends key + device code over HTTPS, the server binds the key to that device once and returns the signed token. The private key lives as a server secret.
- Gains: keys can be sold before the device code is known; a key can really be voided before use; the server can refuse a second trial centrally and keep an online revocation list; the owner needs no tool at the moment of sale if he pre-makes keys.
- Costs: effort about 3 to 5 days (server, admin script, network code in the app, tests, outage handling). Hosting about 0 to 5 USD a month plus a domain (about 10 USD a year). The app would need the INTERNET permission, which it does not have today, so the "your data never leaves the phone" promise needs one careful extra sentence (only the key and a hashed device code leave). Security: an online attack surface that holds the signing key, and uptime and backup become the owner's job. An outage blocks new activations and renewals but never existing users (offline checks).
- Revocation is still weak: it only works when the phone goes online and the app checks, and the app should keep working offline.

## 4. Option C (recommended): A now, B later if sales justify it
Start with Option A: it is free, ships fast, keeps the app fully offline, and covers every fixed rule. Add the server later as just another issuer, because the token format and the app verifier stay the same. The only app change then is an optional "enter a key" path with the network call. Decide B when the merchant count makes manual WhatsApp issuing a chore (rough guide: more than a few dozen renewals a month) or when pre-sold keys are needed.

## 5. The key pair (all options)
- The owner generates it on his own computer with the tool's `keygen` command: ES256 (ECDSA P-256). The **private key never goes through chat, email, the repo or any agent**. It is stored encrypted with a passphrase and backed up offline in two places; losing it means no more renewals until a new public key ships in an app update and every merchant is re-issued.
- Only the **public key** (a short text) is sent to me and embedded in the app as `kid = k1`. The repo secret scan stays on.
- Rotation: a new pair gets `k2`; an app update lists both; tokens carry the `kid`.
- Leak response: ship an app update that drops the old `kid`, re-issue to paying merchants.

## 6. Unverified and open
- The device id is derived from ANDROID_ID, which normally survives reinstall but changes on a factory reset. Not verified on real devices.
- Google Play policy for manual keys is unverified (the first distribution is a direct APK).
- Owner decisions needed: option (A, B or C); who runs the issuing; prices and periods (OD-9); lost-phone policy (free or paid re-issue); whether a server is acceptable given the INTERNET permission change.
