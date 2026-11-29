# QAYYID issuer (offline licence tool)
Docker + Arabic web GUI: see Dockerfile, docker-compose.example.yml, docs/product/ISSUER_DOCKER_GUIDE_AR.md (server.mjs, gui/). Binds 127.0.0.1 by default; non-loopback needs QAYYID_GUI_PASSWORD (use HTTPS).
Runs only on the owner's computer. Node.js 18+ (no packages). Arabic guide: docs/product/ISSUER_GUIDE_AR.md.
Commands: menu (default, Arabic interactive), keygen, public, issue, renew, move, report, verify. Presets in plans.json: trial, week, month, quarter, half, year, lifetime (100 years, device-bound), plus custom --days.
Data (private key, ledger) lives in ~/qayyid-issuer by default, never in the repo. Env QAYYID_PASSPHRASE / QAYYID_NOW / QAYYID_DIR exist for tests only.
Verified: tokens from this tool are accepted by the app verifier (core/domain IssuerToolInteropTest, throwaway key). Not verified: on a real phone, on Windows/macOS, a real passphrase prompt on Windows terminals.
