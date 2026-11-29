# QAYYID issuer (offline licence tool)
Runs only on the owner's computer. Node.js 18+ (no packages). Arabic guide: docs/product/ISSUER_GUIDE_AR.md.
Commands: keygen, public, issue, renew, move, list, verify. Plans and placeholder prices: plans.json (not owner-approved, OD-9).
Data (private key, ledger) lives in ~/qayyid-issuer by default, never in the repo. Env QAYYID_PASSPHRASE / QAYYID_NOW / QAYYID_DIR exist for tests only.
Verified: tokens from this tool are accepted by the app verifier (core/domain IssuerToolInteropTest, throwaway key). Not verified: on a real phone, on Windows/macOS, a real passphrase prompt on Windows terminals.
