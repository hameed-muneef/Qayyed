# Implementation roadmap

Follows the prompt's required execution order (stages A to J) with approval gates. Branch plan from the prompt; each stage ends with a report (what was done, files, decisions, tests with results, limitations, security findings, remaining work, branch/commit). **Effort numbers are not given: they would be invented; estimates to be made after Stage C with the owner.**

## Branching
`main` stays untouched until the owner approves a release. Integration branch `develop` is proposed after the documents are approved. Work happens on `feature/qayyid-*` branches (foundation, design-system, database, financial-ledger, security, backup, reports, sharing, subscriptions), small commits, PR-style review, version tags per stage (`v0.x`), release branches when preparing builds. `feature/qayyid-v1` is the documentation/design branch.

## Stages and gates
| Stage | Content | Exit gate (owner approval needed) |
|---|---|---|
| A Discovery (done in draft) | Repo inspection, legacy analysis, requirements, open decisions | Owner answers blocking decisions in OPEN_DECISIONS |
| B Design | Identity, design system, mockups for all 21 required screens, journeys, navigation review; **validate with a few real merchants**; native Arabic copy review | Approved mockups and copy |
| C Architecture | Ledger/DB design finalised (prototype tested), backup and licence designs, ADR verification of SQLCipher/Tink/Argon2/Play policy, threat model review | ADRs "Accepted"; OD-2..4, 6..8, 16, 17, 28 answered (OD-1, 5, 15 decided) |
| D Foundation | Gradle project, CI pipeline first (build, unit tests, lint, scans, flavors), design system in Compose, Room + encryption, domain layer with full ledger test suite (property tests vs oracle) | CI green; ledger test report; no UI features yet |
| E Core features | Parties, debts, payments, allocation, reversal/undo, statements data, dashboard, collection, reports (scope per D-10) | Journeys J1-J6 pass UI tests; performance benchmarks vs targets |
| F Security | App lock, biometrics, key management, audit chain, backup/restore with fault-injection tests | Backup/restore corpus passes; security tests pass |
| G Productivity | Reminders, PDF, Excel, WhatsApp templates, Telegram/share sheet | Offline test suite passes; real-device checks of PDF Arabic |
| H Subscription | Local license verification, request flow, minimal license service and admin dashboard (separate repo/design), Play policy decision (OD-24) | Licence matrix tests; admin cannot access financial data (by design and by test) |
| I QA | Full suite, performance on 100k entries, security audit (`SECURITY_AUDIT_REPORT.md`), fix critical/high | No open critical/high defects |
| J Release | Staging and production builds, signing in CI, release notes, install and recovery docs | All prompt section 20 criteria met and documented |

## Stage D, first concrete steps (once approved)
(Step 1 scaffold is on the branch: Gradle wrapper, `core:domain`, empty Compose `app`, `.github/workflows/ci.yml`. The domain test passed locally on JDK 11; the app module, lint, APK build and the workflow itself have NOT run yet.)
1. Create Gradle skeleton + GitHub Actions (JDK 17, SDK cache) and prove a green empty build on CI.
2. `core:domain` with `Money`, ledger rules, verifier, tests + oracle scripts.
3. Room schema, triggers, DB tests on CI emulator.
4. Design tokens and base components in Compose, screenshot tests.

## Dependencies on the owner (cannot proceed past without)
Answers to the OD items marked blocking; real payment accounts and prices for Stage H; hosting decision for the licence service; a native Arabic reviewer; test devices or access to a CI minute budget; confirmation of application id and signing-key custody plan (keystore for Play/APK signing must be kept offline and backed up; losing it prevents updates).
