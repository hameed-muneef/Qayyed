#!/bin/bash
# Prints the permissions declared by the built release APK and fails if one that the privacy policy and the Play Data safety form
# say the app never uses is present. Run after ./gradlew :app:assembleRelease. Needs the Android SDK build-tools (aapt2).
set -u
# Every release APK, not the first one: with ABI splits there are two, and checking one of two reads as covered when it
# is not. If the number of APKs ever changes, say so here rather than silently checking fewer.
APKS=$(ls app/build/outputs/apk/release/*.apk 2>/dev/null)
[ -n "$APKS" ] || { echo "PERMISSION CHECK FAIL: no release APK found"; exit 1; }
COUNT=$(printf '%s\n' "$APKS" | wc -l | tr -d ' ')
[ "$COUNT" = "2" ] || { echo "PERMISSION CHECK FAIL: expected 2 release APKs (arm64-v8a, armeabi-v7a), found $COUNT: $APKS"; exit 1; }
for APK in $APKS; do
AAPT2=$(ls "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/nonexistent}}"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -1)
[ -n "$AAPT2" ] || { echo "PERMISSION CHECK FAIL: aapt2 not found (set ANDROID_HOME)"; exit 1; }
OUT=$("$AAPT2" dump permissions "$APK") || { echo "PERMISSION CHECK FAIL: aapt2 failed"; exit 1; }
echo "$OUT"
BAD=$(echo "$OUT" | grep -E 'android\.permission\.(INTERNET|ACCESS_NETWORK_STATE|ACCESS_WIFI_STATE|ACCESS_FINE_LOCATION|ACCESS_COARSE_LOCATION|READ_CONTACTS|WRITE_CONTACTS|CAMERA|RECORD_AUDIO|READ_EXTERNAL_STORAGE|WRITE_EXTERNAL_STORAGE|READ_MEDIA_|READ_PHONE_STATE|READ_SMS|SEND_SMS|CALL_PHONE|SCHEDULE_EXACT_ALARM|USE_EXACT_ALARM)' || true)
if [ -n "$BAD" ]; then echo "PERMISSION CHECK FAIL: permissions the policy says the app does not use:"; echo "$BAD"; exit 1; fi
echo "PERMISSION CHECK OK (no network, location, contacts, camera, microphone or storage permission)"
done
