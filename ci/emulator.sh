#!/bin/bash
# Runs on the emulator job: database tests, then the app screen flows, then the two-invocation process-death
# check (with a real force-stop between the phases), then pulls screenshots.
mkdir -p screens
adb shell rm -rf /data/local/tmp/qscreens
bash ci/release_smoke.sh; smoke=$?
./gradlew :core:database:connectedDebugAndroidTest :app:connectedDebugAndroidTest \
  -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true --stacktrace
code=$?
# Data has to survive a real process death, and one process cannot show that. Phase one writes through the UI, the host
# force-stops the app, the process is checked to be gone, and phase two reads the data back in a new process. Both phases
# skip inside the connected run above, so this is the only place they really run.
PKG=app.qayyid
TEST_PKG=app.qayyid.test
RUNNER=$TEST_PKG/androidx.test.runner.AndroidJUnitRunner
death=0
if ! adb shell pm list packages | tr -d '\r' | grep -qx "package:$TEST_PKG"; then
  echo "the test APKs are not installed; installing them from the build outputs"
  adb install -r -t $(ls app/build/outputs/apk/debug/*.apk | head -1) || death=1
  adb install -r -t $(ls app/build/outputs/apk/androidTest/debug/*.apk | head -1) || death=1
fi
adb shell am instrument -w -e death host -e class "$PKG.ScreensTest#persistencePhaseOne" "$RUNNER" > death1.txt 2>&1 || death=1
grep -q "^OK (" death1.txt || death=1
adb shell am force-stop $PKG
if adb shell pidof $PKG | tr -d '\r' | grep -q .; then echo "the app process survived the force-stop"; death=1; fi
adb shell am instrument -w -e death host -e class "$PKG.ScreensTest#persistencePhaseTwo" "$RUNNER" > death2.txt 2>&1 || death=1
grep -q "^OK (" death2.txt || death=1
echo "---- phase one"; cat death1.txt; echo "---- phase two"; cat death2.txt
adb pull /data/local/tmp/qscreens/. screens/ || true
[ $smoke != 0 ] && code=1
[ $death != 0 ] && code=1
exit $code
