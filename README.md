# Qayyid (قيّد)

Offline-first Arabic debt and bookkeeping app for small merchants. Native Android, Kotlin, Jetpack Compose. No account, no server, no network permission: the books live on the phone in an encrypted database.

Branch `feature/qayyid-v1`. Version in `app/build.gradle.kts` is 1.0.0 (versionCode 1). Nothing in this README is a promise about a release date.

## What it does
- Customers (they owe you) and suppliers (you owe them), debts, payments, cancel with a reversing entry, 10-second undo.
- Collection list by age of debt, optional daily 9:00 reminder.
- Statements as CSV, PDF and Excel. Encrypted backup file (`.qyb`) with a password and a recovery key.
- PIN lock, optional fingerprint, dark theme, Western digits, right-to-left.
- Free plan: up to 30 customers and the country currency. Pro is unlocked by an offline signed token (no payment code in the app).

## Repository map
| Path | What is in it |
|---|---|
| `app/` | Android app: screens (`ui/`), wiring and Android services (`data/`), all Arabic text in `Strings.kt` |
| `core/domain/` | Pure Kotlin: money, ledger rules, licence verifier, PIN lockout, reminders rules, FX estimate. JVM tests only |
| `core/database/` | Room + SQLCipher database, repository, audit chain, backup service, database swap on restore |
| `core/backup/` | `.qyb` container format: PBKDF2, AES-256-GCM chunks, recovery key. Pure Kotlin |
| `core/export/` | CSV and Excel (xlsx) statement writers. Pure Kotlin. The PDF is drawn in `app/` |
| `tools/issuer/` | Offline licence issuing tool (Node.js, Docker GUI). Runs on the owner's computer, not part of the app |
| `ci/` | Emulator scripts used by CI |
| `docs/` | Design, decisions, release and guides. Start at [docs/README.md](docs/README.md) and [docs/architecture/OVERVIEW.md](docs/architecture/OVERVIEW.md) |

## Build and test
Needs JDK 17. The app module also needs the Android SDK (compileSdk 36, targetSdk 36, minSdk 26). Gradle 8.11.1 through the wrapper.

```
# pure Kotlin modules, plain JDK, no Android SDK
./gradlew :core:domain:test :core:backup:test :core:export:test -PdomainOnly=true

# everything that CI runs on the JVM
./gradlew :core:domain:test :core:backup:test :core:export:test :core:database:testDebugUnitTest :app:testDebugUnitTest

# lint and debug APK
./gradlew :app:lintDebug :app:assembleDebug

# release build (R8 and resource shrinking). Unsigned unless the four signing variables are set
./gradlew :app:assembleRelease :app:bundleRelease
```
Release signing reads only these environment variables: `QAYYID_KEYSTORE_FILE`, `QAYYID_KEYSTORE_PASSWORD`, `QAYYID_KEY_ALIAS`, `QAYYID_KEY_PASSWORD`. If any is missing the release build is left unsigned. Never commit a keystore or password. See [docs/release/UPLOAD_KEYSTORE_GUIDE_AR.md](docs/release/UPLOAD_KEYSTORE_GUIDE_AR.md).

### Compiling a change without a full run: `ci/ktcheck.py`
Five compile errors on 14-15 Dec 2026 each cost a forty-minute CI run - an unresolved name, a member that does not
exist on a type, a bare type name with no import, a function called as a member of the test rule, and a nullable
receiver. `ci/ktcheck.py` runs the Kotlin embeddable compiler directly, over the module's whole source set, against
the classpath the module compiles against, and answers in about forty seconds:

```
JAVA_HOME=<jdk17> ./gradlew --offline -q :app:writeCompileClasspath   # once per commit; records the commit it wrote
python3 ci/ktcheck.py app/src/main                                    # the app's own sources
python3 ci/ktcheck.py app/src/androidTest --refresh                   # main + the instrumented sources
```
It refuses a classpath written at a different commit rather than compiling against a stale one. It cannot catch what
a full build decides rather than the compiler - resource ids beyond the generated `R`, manifest merging, R8 and
shrinking, a dependency present at compile time and missing at runtime, Lint's rules - and it does not run the tests.
It needs free memory (the instrumented pass uses a 1.4 GB heap); with a Gradle daemon resident the JVM is killed.

## Rules for changes
See [CONTRIBUTING.md](CONTRIBUTING.md). Short version: no secrets, no licence private key anywhere in the repo, new Arabic text only in `Strings.kt`, and the docs must match it.

The earlier web prototype was retired on 2026-11-29 (see [legacy discovery](docs/discovery/LEGACY_DISCOVERY.md)).
