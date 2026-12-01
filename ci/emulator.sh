#!/bin/bash
# Runs on the emulator job: database tests, then the app screen flows, then the two-invocation process-death
# check (with a real force-stop between the phases), then pulls screenshots.
mkdir -p screens
# DIAG ONLY: this branch exists to reproduce one hang, so a plain push runs just that flow.
export QAYYID_TEST_FILTER="${QAYYID_TEST_FILTER:-app.qayyid.ScreensTest#mainFlows}"
adb shell rm -rf /data/local/tmp/qscreens
# A filtered run (workflow_dispatch input `filter`) is the fast signal for one flow: only that class or method runs, and
# the release smoke and the process-death phases are skipped, because they test something else and cost minutes.
FILTER_ARGS=()
QUICK=0
if [ -n "$QAYYID_TEST_FILTER" ]; then
  echo "filtered run: $QAYYID_TEST_FILTER (release smoke and process-death phases skipped)"
  FILTER_ARGS=(-Pandroid.testInstrumentationRunnerArguments.class="$QAYYID_TEST_FILTER")
  QUICK=1
fi
if [ "$QUICK" = 0 ]; then bash ci/release_smoke.sh; smoke=$?; else smoke=0; fi
if [ "$QUICK" = 1 ]; then
  # DIAG: capture the Java thread dump of the app while it is stuck. adb root is fine on this image and lets us read /data/anr.
  adb root >/dev/null 2>&1 || true; sleep 3
  # Only start dumping once the test app exists, then keep going for ten minutes so the dumps land inside the hang.
  ( n=0; while [ "$n" -lt 60 ]; do sleep 10; P=$(adb shell pidof app.qayyid 2>/dev/null | tr -d '\r'); if [ -n "$P" ]; then adb shell kill -3 "$P" >/dev/null 2>&1; n=$((n+1)); fi; done ) &
  WATCH=$!
  # DIAG: the app's own layout counters and click log, streamed to the host so nothing rolls out of the device buffer.
  ( adb logcat -v threadtime -s QAYYID_LAYOUT:W QAYYID_CLICK:W > screens/layout.txt 2>/dev/null ) &
  LOGCAT=$!
  # DIAG: is the screen drawing at all while it will not settle? Five samples a second of the frame counters, on the device
  # so the sample rate is real. A total that keeps climbing means measure/layout runs every frame; a frozen one means the
  # request was posted and no frame ever came.
  adb shell 'i=0; while [ $i -lt 1800 ]; do if [ -n "$(pidof app.qayyid 2>/dev/null)" ]; then printf "%s %s\n" "$(date +%H:%M:%S.%N)" "$(dumpsys gfxinfo app.qayyid 2>/dev/null | grep -m1 "Total frames rendered")" >> /data/local/tmp/gfx.txt; fi; i=$((i+1)); sleep 0.2; done' >/dev/null 2>&1 &
  GFX=$!
  ./gradlew :app:connectedDebugAndroidTest \
    -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true "${FILTER_ARGS[@]}" --stacktrace
else
  ./gradlew :core:database:connectedDebugAndroidTest :app:connectedDebugAndroidTest \
    -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true "${FILTER_ARGS[@]}" --stacktrace
fi
code=$?
# DIAG: what the device says when a flow stops moving. Main-thread stack, ANRs, and the app's own click log.
[ -n "${WATCH:-}" ] && kill $WATCH 2>/dev/null
[ -n "${GFX:-}" ] && kill $GFX 2>/dev/null
[ -n "${LOGCAT:-}" ] && kill $LOGCAT 2>/dev/null
adb pull /data/local/tmp/gfx.txt screens/gfx.txt >/dev/null 2>&1 || true
adb shell ls -lt /data/anr/ > screens/anr_list.txt 2>/dev/null || true
for f in $(adb shell ls -t /data/anr/ 2>/dev/null | tr -d '\r' | head -8); do adb pull "/data/anr/$f" "screens/anr_$f" >/dev/null 2>&1 || true; done
adb logcat -d -v threadtime > screens/logcat.txt 2>/dev/null || true
adb shell "cat /data/anr/traces.txt 2>/dev/null" > screens/anr_traces.txt 2>/dev/null || true
adb shell dumpsys activity processes > screens/processes.txt 2>/dev/null || true
# Device health numbers (cold start, what survives backgrounding and a kill, battery, memory). Measured, written to the
# artifact; see ci/health.sh for what each line means and what this image cannot measure.
bash ci/health.sh 2>&1 | tee screens/health.txt || true
if [ "$QUICK" = 1 ]; then
  adb pull /data/local/tmp/qscreens/. screens/ || true
  exit $code
fi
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
