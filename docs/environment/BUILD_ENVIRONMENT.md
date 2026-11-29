# Build environment check

Checked 2026-11-29 in the assistant's sandbox (where these documents were produced). Only facts actually observed are listed.

| Item | Observed |
|---|---|
| OS / CPU | Linux x86_64, **1 vCPU** |
| RAM | **about 2 GB** total (about 1.7 GB free) |
| JDK | OpenJDK **11.0.30** only (`/usr/lib/jvm` has 11) |
| Android SDK / `sdkmanager` / `adb` / Gradle / Kotlin compiler | **not installed** |
| KVM (`/dev/kvm`) | **absent** -> no hardware-accelerated emulator |
| Network | reachable: `dl.google.com` (command-line tools zip returned HTTP 200), `services.gradle.org` (redirect), Maven Central (HTTP 200), Adoptium API (redirect) |
| LibreOffice | installed (usable to check generated `.xlsx`/PDF renders in design validation) |
| Python 3 stdlib `sqlite3` | 3.37.2 (used for the ledger design prototype, see below) |

## Conclusion (honest)
- **A full Android build (Compose, AGP 8.x, Room/KSP, R8) is not realistic in this sandbox:** modern Android Gradle Plugin versions require JDK 17, the Compose/KSP toolchain typically needs several GB of heap, there is one CPU core, and no emulator can run without KVM. I **did not attempt** to install the SDK or run Gradle, so I cannot say it is impossible, only that it is impractical and **unverified**.
- Possible here with effort (not attempted): install JDK 17 and Gradle, build the **pure-Kotlin `core:domain` JVM module** and run its unit tests. That covers the highest-value part (financial rules, license verification) but not Room, SQLCipher, Compose, or instrumented tests.
- **Proposed build and test path: GitHub Actions** (Ubuntu runners, JDK 17, Android SDK, Gradle cache, emulator via an x86_64 KVM-enabled runner for instrumented tests) plus a developer machine. Release signing happens only in CI with secrets, never in this sandbox.
- Consequence for the plan: every claim of "builds" or "tests pass" will cite a CI run link. Until CI exists, nothing in the app is claimed verified. Stage D therefore begins with the CI skeleton (empty app, lint, unit test job) before feature code.
- Visual design verification here is limited to HTML/CSS mockups rendered in Chromium (design artefacts, not Compose). Real-device verification of Arabic shaping, RTL and font rendering in Compose and `PdfDocument` is required later and is not possible in this sandbox.

## Design prototype done here
`architecture/prototype/ledger_prototype.sql` and `ledger_prototype_test.py` execute the ledger rules in SQLite 3.37 (not SQLCipher, not Room) and check them against an independent Python oracle. This validates the logic of the invariants and triggers, **not** Android integration. Results are in `LEDGER_AND_DATABASE_DESIGN.md` section 14 once run.
