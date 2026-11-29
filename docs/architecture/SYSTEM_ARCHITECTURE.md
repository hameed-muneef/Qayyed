# System architecture

Status: proposal for review. Nothing is built. Stack per master prompt: Kotlin, Android SDK, Jetpack Compose, Material 3 (custom design system), Clean Architecture, MVVM, Coroutines/Flow, Room over SQLite with encryption, Android Keystore, BiometricPrompt, WorkManager, JUnit, Android UI testing.

## 1. Context
```
  Merchant device (all financial data lives here)             QAYYID license service (separate, optional)
  +-----------------------------------------+                +----------------------------------+
  | QAYYID app  <-> encrypted local DB      |  HTTPS only:   | plan requests, receipt review,   |
  |            <-> encrypted attachments    | -------------> | license signing (private key),   |
  |            <-> user-chosen backup files |  install id,   | admin dashboard                  |
  +-----------------------------------------+  receipt image | NO ledger data, NO customer lists|
      |  share sheet / wa.me / tel:                         +----------------------------------+
      v  WhatsApp, Telegram, files (merchant-initiated)
```
The only app-initiated network traffic is to the license service, and only for: license request/refresh, receipt submission (merchant-initiated). Destinations will be listed in the security audit.

## 2. Layering (Clean Architecture, dependencies point inward)
`presentation (Compose screens + ViewModels)` -> `domain (pure Kotlin: models, use cases, repository interfaces, ledger rules)` <- `data (Room/SQLCipher, repositories, file IO)`; `core:security`, `core:backup`, `core:export` implement domain interfaces. Rules enforced in code review and with a Gradle dependency check:
- UI never touches Room types or DAOs.
- `domain` has **no Android dependency** (JVM module) so financial logic runs in fast local tests.
- Data layer maps entities to domain models; domain exposes `Flow` for observation and `suspend` functions returning typed `Result`.

## 3. Modules (kept small on purpose; see ADR-002)
```
app/                 Application, navigation host, DI wiring, manifest, flavors
core/domain/         JVM module: model/, repository/ (interfaces), usecase/, ledger/ (rules, verifier)
core/data/           Room database, DAOs, entities, mappers, repository implementations, migrations
core/security/       Keystore wrapper, PIN verifier, app-lock, DB key manager, license signature verification
core/backup/         backup writer/reader, crypto envelope, validator
core/export/         PDF and XLSX generation, share/FileProvider helpers
core/design/         theme, tokens, components, icons, fonts
core/common/         small utilities (dates, money formatting, Arabic normalisation)
feature/dashboard, customers (parties), transactions, statements, collection, reminders, reports, backup, settings, subscription, onboarding
```
Features start as packages inside `app` and become Gradle modules only if build time or boundaries demand it (a 1-2 person project does not need 20 modules). Package names illustrative until OD-28.

## 4. Key runtime flows
- **Record debt:** Screen -> ViewModel -> `RecordDebtUseCase` -> `LedgerRepository.record(...)` (Room `@Transaction`: entry, counter, cache, audit) -> Flow emits -> dashboard updates. Failure returns `Result.Failure(DomainError)`, shown as plain Arabic message; nothing partial persists.
- **App start:** Keystore unwrap DB key -> open encrypted DB -> run migrations (with pre-migration copy) -> verify ledger in background -> show lock screen if enabled (UI gate; see ADR-005).
- **Reminders:** WorkManager periodic daily worker computes due/overdue and posts notifications; also rebuilt after reboot/restore. Exact alarms avoided (needs special permission).
- **Export:** WorkManager (expedited where allowed) writes PDF/XLSX to app cache, exposes via FileProvider URI with temporary grant, share sheet; files deleted afterwards.
- **Backup:** streaming encrypt of DB snapshot + attachments to a SAF-provided `OutputStream` (details in BACKUP_AND_RESTORE_DESIGN).
- **License:** read token from DB, verify signature with embedded public key, compare time (with grace and clock-rollback guard), expose `Entitlements` flow to features.

## 5. Navigation
Single-activity, Compose Navigation, bottom bar with 5 destinations (Home, Customers, Suppliers, Collection, More), at most 3 levels deep. Add-debt/payment as full-screen flows reachable from Home, party profile and a global quick-action. Details in SCREEN_SPECS.

## 6. Build, flavors, configs
Product flavors `staging`, `production` (different application id suffix, license-service URL and public key) crossed with `debug`/`release`. No secrets in the repo: signing keys and tokens in CI secrets; the app contains only a **public** key. R8 minification on release, `allowBackup=false` and data-extraction rules excluding everything. Network security config: HTTPS only, no cleartext; debug flavor may add a user-CA exception only for debug builds.

## 7. Testability
Domain and ledger run as plain JVM tests; Room/SQLCipher tests are instrumented (native libraries); UI tests with Compose test APIs; see TEST_STRATEGY.

## 8. Build feasibility
See environment/BUILD_ENVIRONMENT.md. Short version: not buildable in the current assistant sandbox; GitHub Actions is the proposed build/test path.

## minSdk
minSdk 26 (Android 8.0) per owner decision D-7, to be confirmed after testing libraries and target devices. Android 7 and older are not supported.
