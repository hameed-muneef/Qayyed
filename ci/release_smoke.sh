#!/bin/bash
# Proof that the R8-shrunk release build still opens the encrypted (SQLCipher) database.
# Signs with a THROWAWAY keystore made here (also exercises the QAYYID_* signing variables). Nothing is stored in the repo.
set -u
D=$(mktemp -d)
PW="ci-throwaway-$RANDOM$RANDOM"
keytool -genkeypair -keystore "$D/t.jks" -alias t -keyalg RSA -keysize 2048 -validity 2 -storepass "$PW" -keypass "$PW" -dname "CN=ci" >/dev/null 2>&1 || { echo "SMOKE FAIL: keytool"; exit 1; }
export QAYYID_KEYSTORE_FILE="$D/t.jks" QAYYID_KEYSTORE_PASSWORD="$PW" QAYYID_KEY_ALIAS=t QAYYID_KEY_PASSWORD="$PW"
./gradlew :app:assembleRelease --stacktrace || { echo "SMOKE FAIL: assembleRelease"; exit 1; }
APK=$(ls app/build/outputs/apk/release/*.apk | head -1)
echo "release apk: $APK"
$ANDROID_HOME/build-tools/*/apksigner verify "$APK" 2>/dev/null | head -2 || true
adb install -r "$APK" || { echo "SMOKE FAIL: install"; exit 1; }
adb logcat -c
adb shell am start -W -n app.qayyed/app.qayyid.MainActivity
sleep 20
adb shell uiautomator dump /sdcard/rel.xml >/dev/null 2>&1
adb pull /sdcard/rel.xml /tmp/rel.xml >/dev/null 2>&1
adb logcat -d > /tmp/rel_logcat.txt
mkdir -p screens; cp /tmp/rel.xml screens/release_smoke_ui.xml 2>/dev/null; cp /tmp/rel_logcat.txt screens/release_smoke_logcat.txt
adb exec-out screencap -p > screens/release_smoke.png 2>/dev/null
adb uninstall app.qayyed >/dev/null 2>&1
rc=0
if grep -q "FATAL EXCEPTION" /tmp/rel_logcat.txt; then echo "SMOKE FAIL: crash in release build"; grep -A8 "FATAL EXCEPTION" /tmp/rel_logcat.txt | head -20; rc=1; fi
if grep -q "تعذر فتح قاعدة البيانات" /tmp/rel.xml; then echo "SMOKE FAIL: database did not open in the release build"; rc=1; fi
if ! grep -q 'package="app.qayyed"' /tmp/rel.xml; then echo "SMOKE FAIL: app not on screen"; rc=1; fi
[ $rc = 0 ] && echo "SMOKE OK: release build started, no crash, database opened (no error screen)"
exit $rc
