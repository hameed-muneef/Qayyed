#!/bin/bash
# Fails when the licence PUBLIC key in the app is still blank (no token would verify in that build).
f=app/src/main/kotlin/app/qayyid/data/LicenseManager.kt
v=$(grep -E 'private const val K1_PUBLIC_SPKI_B64' "$f" | sed -E 's/.*= *"([^"]*)".*/\1/')
if [ -z "$v" ]; then echo "RELEASE BLOCKED: LicenseKeys.K1_PUBLIC_SPKI_B64 is blank (OD-13). Paste the owner's public key first."; exit 1; fi
echo "public key present (${#v} chars)"
