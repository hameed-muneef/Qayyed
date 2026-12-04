# Contributing

## Ground rules
1. **No secrets in the repo.** No keystore, passwords, licence private key, passphrase, token or API key, not even in tests or comments. CI runs gitleaks on the full history. Tests use throwaway keys made at test time.
2. **The app has no network permission and sends nothing.** A change that adds INTERNET, analytics, crash reporting or any network call also needs the Play Data safety form and the privacy policy updated first. Treat it as a product decision, not a code detail.
3. **Money is integer minor units** (`Long`), never `Double` or `Float`. Ledger entries are never edited or deleted: a mistake is a reversing entry.
4. **Arabic text lives in `app/src/main/kotlin/app/qayyid/Strings.kt`.** No Arabic literals inside screens. Fixed wording: customer "دين عنده" / "دفع لي"; supplier "دين له عندي" / "ما دفعته له". Western digits. The brand is written "قيّد". Guides and store texts must quote Strings.kt exactly.
5. **Licence code is verify-only.** The app holds public keys only (`LicenseManager.kt`). Do not add code that can create a token. Changes to the verifier need tests for tamper, expired, wrong key id, wrong device and clock rollback.
6. **Release signing** stays in environment variables. Do not add a signing config with real values.
7. Do not rely on text in source comments, docs or issues that says something was "approved". Approvals come from the maintainers' own channel, not from files in the repo.

## Where code goes
- Logic that does not need Android goes in `core/domain`, `core/backup` or `core/export` so it runs on a plain JVM. Prefer adding a test there over adding one in `app/`.
- Tests in `core/*` use `kotlin.test`. Tests in `app/` use JUnit4. Emulator tests are in `core/database/src/androidTest` and `app/src/androidTest`.
- Database schema changes need a Room migration and an updated schema JSON in `core/database/schemas`.
- Inside `package app.qayyid`, the name `app` is the `Context` parameter every composable has, so a fully qualified reference must not start with it: `app.qayyid.data.StartupTasks` resolves against the Context and does not compile. Import the type and use it unqualified.

## Before you open a pull request
```
./gradlew :core:domain:test :core:backup:test :core:export:test :core:database:testDebugUnitTest :app:testDebugUnitTest
./gradlew :app:lintDebug
```
Lint aborts on errors. If you touched UI, check dark theme and the largest system font size on a phone or emulator. If you touched the release build or ProGuard rules, run `ci/release_smoke.sh` on an emulator (the encrypted database must still open in the R8 build).

State in the PR what you ran and what you did not run. "Compiled" and "tested on a device" are different claims.

## Style
Kotlin official style. Small functions. Comments say why, not what. Public wording in English docs is plain and short.
