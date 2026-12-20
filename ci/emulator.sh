#!/bin/bash
# Runs on the emulator job: database tests, then the app screen flows, then the two-invocation process-death
# check (with a real force-stop between the phases), then pulls screenshots.
mkdir -p screens
adb shell rm -rf /data/local/tmp/qscreens
# Recreated at once: a filtered run skips the phases that used to create it, and then every dump and screenshot a case writes
# fails with "failed to stat remote object /data/local/tmp/qscreens/." and the pull has nothing to collect (run 49412986837).
adb shell mkdir -p /data/local/tmp/qscreens
# A filtered run (workflow_dispatch input `filter`) is the fast signal for one flow: only that class or method runs, and
# the release smoke and the process-death phases are skipped, because they test something else and cost minutes.
FILTER_ARGS=()
QUICK=0
if [ -n "$QAYYID_TEST_FILTER" ]; then
  echo "filtered run: $QAYYID_TEST_FILTER (release smoke and process-death phases skipped)"
  FILTER_ARGS=(-Pandroid.testInstrumentationRunnerArguments.class="$QAYYID_TEST_FILTER")
  QUICK=1
fi
# The suite runs as three shards in parallel jobs (ci.yml, matrix shard 0..2). The split is the runner's own: numShards and
# shardIndex, so no case is named by hand and none can be left out of a hand-written list. The workflow checks the three shards
# together against the single job's case count, because a shard set that runs fewer cases is the failure that looks green.
# The release smoke runs in shard 0 only: it installs and removes the release APK, and three devices doing that at once on three
# separate runners gains nothing.
SHARD_ARGS=()
if [ -n "${QAYYID_SHARD_COUNT:-}" ] && [ -n "${QAYYID_SHARD_INDEX:-}" ]; then
  SHARD_ARGS=(-Pandroid.testInstrumentationRunnerArguments.numShards="$QAYYID_SHARD_COUNT" -Pandroid.testInstrumentationRunnerArguments.shardIndex="$QAYYID_SHARD_INDEX")
  echo "shard $QAYYID_SHARD_INDEX of $QAYYID_SHARD_COUNT: ${SHARD_ARGS[*]}"
fi
if [ "$QUICK" = 0 ] && { [ -z "${QAYYID_SHARD_INDEX:-}" ] || [ "$QAYYID_SHARD_INDEX" = "0" ]; }; then bash ci/release_smoke.sh; smoke=$?; else smoke=0; fi
# The release smoke installs the release APK, which is signed with another key than the debug build the connected tasks
# install. It removes it at its last line, but a smoke that stops earlier leaves it behind, and the debug install then
# fails with INSTALL_FAILED_UPDATE_INCOMPATIBLE and the connected run starts zero tests. Whatever the smoke did, start
# the connected run from a device that holds neither app. The package is app.qayyed (the activity class is app.qayyid).
# The uninstall is not trusted on its own word: it is redirected, so a run where it did nothing looks exactly like one where
# it worked, and the connected run then installs nothing, runs zero tests and is easy to read as green. So it is done, then
# checked, then retried once, then checked again, and a device that still holds the package fails the step with the list it
# is holding instead of starting a run that tests nothing.
uninstall_and_verify() {
  pkg="$1"
  adb uninstall "$pkg" >/dev/null 2>&1 || true
  if adb shell pm list packages "$pkg" 2>/dev/null | tr -d '\r' | grep -qx "package:$pkg"; then
    echo "the uninstall of $pkg did not take; retrying once"
    adb uninstall "$pkg" >/dev/null 2>&1 || true
    sleep 2
  fi
  if adb shell pm list packages "$pkg" 2>/dev/null | tr -d '\r' | grep -qx "package:$pkg"; then
    echo "::error title=Device still holds $pkg::the release smoke's package survived two uninstalls, so the connected run would start zero tests with INSTALL_FAILED_UPDATE_INCOMPATIBLE (see the package list in this step's log)"
    echo "packages still on the device after the uninstalls:"
    adb shell pm list packages 2>/dev/null | tr -d '\r' | sort
    return 1
  fi
  return 0
}
uninstall_and_verify app.qayyed || exit 1
uninstall_and_verify app.qayyed.test || exit 1
# QAYYID_REPEAT (workflow_dispatch input `repeat`, default 1) runs the connected tests that many times in this one job. The
# assertions are the same every time; a test that fails in any repeat fails the job, and every repeat keeps its own reports
# (repeat-results/N) and its own wall-clock time (repeat-results/times.txt), so a flaky test is named with the repeat it failed in.
REPEAT="${QAYYID_REPEAT:-1}"
case "$REPEAT" in ''|*[!0-9]*) REPEAT=1 ;; esac
[ "$REPEAT" -lt 1 ] && REPEAT=1
# One repeat gets QAYYID_REPEAT_TIMEOUT_MINUTES (default 45; that was a 30-minute suite, and the suite is now 204 device cases at
# 45-50 minutes, so ci.yml sets 80 - the default here is only the fallback for a caller that sets nothing). A repeat that sits past it is
# stopped, its reports and logcat are still pulled, and the job gives up with exit 124 instead of waiting for the job cap.
# A timeout is not a test failure: it has its own line in repeat-results/times.txt, its own file (timeout.txt) and its own
# annotation, so nobody reads a hang as a failing test.
LIMIT_MIN="${QAYYID_REPEAT_TIMEOUT_MINUTES:-45}"
case "$LIMIT_MIN" in ''|*[!0-9]*) LIMIT_MIN=45 ;; esac
[ "$LIMIT_MIN" -lt 1 ] && LIMIT_MIN=45
LIMIT_SEC=$(( LIMIT_MIN * 60 ))
timed_out=0
code=0
mkdir -p repeat-results
for i in $(seq 1 "$REPEAT"); do
  start=$(date +%s)
  # Each repeat starts from an empty screenshot folder, so repeat-results/N/screens holds only that repeat's own images.
  adb shell rm -rf /data/local/tmp/qscreens
  # Every repeat starts from the app's own data cleared (not the test package): the repeats must not share a PIN, a book or a cashbook.
  mkdir -p "repeat-results/$i"
  # The app is not installed on repeat 1 (it was uninstalled above, and the connected task installs it), so there is nothing to clear:
  # a missing package is a clean state and is recorded as that. On later repeats the app is installed (leaveApksInstalledAfterRun),
  # and a clear that does not print Success is recorded. It never skips gradle: the tests still run, and the repeat is failed after.
  clear_failed=0
  clear_out=$(adb shell pm clear app.qayyed 2>&1 | tr -d '\r')
  if [ "$clear_out" = "Success" ]; then
    echo "repeat $i: pm clear app.qayyed Success" >> "repeat-results/$i/pm_clear.txt"
  elif [ "$i" = 1 ] && ! adb shell pm list packages app.qayyed 2>/dev/null | tr -d '\r' | grep -qx "package:app.qayyed"; then
    echo "repeat $i: app.qayyed not installed yet, nothing to clear (clean state)" >> "repeat-results/$i/pm_clear.txt"
  else
    clear_failed=1
    echo "repeat $i: pm clear app.qayyed FAILED (output: $clear_out); the repeats would share app data, this repeat is failed after its tests ran" | tee -a "repeat-results/$i/pm_clear.txt" repeat-results/times.txt
  fi
  # One logcat file per repeat (repeat-results/N/logcat.txt): a failure is read from the run itself, not from a tail. The buffer is
  # made large and emptied first so the file holds this repeat only.
  adb logcat -G 16M >/dev/null 2>&1 || true
  adb logcat -c >/dev/null 2>&1 || true
  if [ "$REPEAT" = 1 ]; then RERUN=(); else RERUN=(--rerun); fi
  # timeout -k: TERM at the limit, KILL 60 seconds later if gradle ignores it. Exit 124 is the timeout, 137 is the KILL.
  # A filter names app test classes, so a filtered run runs the app's connected task alone: the filter was being passed to
  # :core:database too, which has no such class and failed with "Failed loading specified test class" before a single app test
  # ran (run 49409850370). The full run keeps both tasks.
  if [ -n "$QAYYID_TEST_FILTER" ]; then
    GRADLE_TASKS=(:app:connectedDebugAndroidTest "${RERUN[@]}")
  else
    GRADLE_TASKS=(:core:database:connectedDebugAndroidTest "${RERUN[@]}" :app:connectedDebugAndroidTest "${RERUN[@]}")
  fi
  timeout -k 60 "$LIMIT_SEC" ./gradlew "${GRADLE_TASKS[@]}" \
    -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true "${FILTER_ARGS[@]}" "${SHARD_ARGS[@]}" --stacktrace
  rc=$?
  elapsed=$(( $(date +%s) - start ))
  this_timeout=0
  if [ $rc = 124 ] || { [ $rc = 137 ] && [ "$elapsed" -ge "$LIMIT_SEC" ]; }; then this_timeout=1; fi
  if [ $this_timeout = 1 ]; then
    timed_out=1
    code=1
    echo "repeat $i of $REPEAT: TIMEOUT after $elapsed seconds (limit $LIMIT_MIN minutes, exit $rc). The run was stopped; this is a timeout, not a test failure." | tee -a repeat-results/times.txt repeat-results/timeout.txt
    echo "::error title=Instrumented tests timed out::repeat $i of $REPEAT passed the $LIMIT_MIN minute limit and was stopped (exit $rc). This is a hang or a slow run, not a failing test; see repeat-results/$i/logcat.txt."
    # The gradle daemon keeps running after its client is killed: stop it, and stop the instrumentation on the device.
    timeout 120 ./gradlew --stop >/dev/null 2>&1 || true
    timeout 60 adb shell am force-stop app.qayyed >/dev/null 2>&1 || true
    timeout 60 adb shell am force-stop app.qayyed.test >/dev/null 2>&1 || true
  else
    [ $rc != 0 ] && code=1
    echo "repeat $i of $REPEAT: gradle exit $rc, $elapsed seconds" | tee -a repeat-results/times.txt
  fi
  [ "$clear_failed" = 1 ] && code=1
  # A timed-out repeat always keeps its reports and logcat, whatever REPEAT is. The pulls are bounded too: a wedged device
  # must not hang the step that exists to get the evidence out.
  if [ "$REPEAT" != 1 ] || [ $this_timeout = 1 ]; then
    mkdir -p "repeat-results/$i"
    cp -r core/database/build/outputs/androidTest-results "repeat-results/$i/database" 2>/dev/null || true
    cp -r app/build/outputs/androidTest-results "repeat-results/$i/app" 2>/dev/null || true
    timeout 180 adb pull /data/local/tmp/qscreens/. "repeat-results/$i/screens/" >/dev/null 2>&1 || true
    timeout 180 adb logcat -d -v threadtime > "repeat-results/$i/logcat.txt" 2>/dev/null || true
  fi
  # Give up after a timeout: the next repeat would start on a device that just wedged, and the evidence is already out.
  [ $this_timeout = 1 ] && break
done
if [ "$timed_out" = 1 ]; then
  # The release smoke ran before the connected tests and its result is still owed; a timeout does not hide it. The process-death
  # phases are skipped: they need a healthy device and the connected run just showed it is not one.
  [ $smoke != 0 ] && echo "release smoke also failed (exit $smoke)"
  timeout 180 adb pull /data/local/tmp/qscreens/. screens/ >/dev/null 2>&1 || true
  exit 124
fi
if [ "$QUICK" = 1 ]; then
  adb pull /data/local/tmp/qscreens/. screens/ || true
  exit $code
fi
# Data has to survive a real process death, and one process cannot show that. Phase one writes through the UI, the host
# force-stops the app, the process is checked to be gone, and phase two reads the data back in a new process. Both phases
# skip inside the connected run above, so this is the only place they really run.
PKG=app.qayyed
TEST_PKG=app.qayyed.test
RUNNER=$TEST_PKG/androidx.test.runner.AndroidJUnitRunner
death=0
if ! adb shell pm list packages | tr -d '\r' | grep -qx "package:$TEST_PKG"; then
  echo "the test APKs are not installed; installing them from the build outputs"
  adb install -r -t $(ls app/build/outputs/apk/debug/*.apk | head -1) || death=1
  adb install -r -t $(ls app/build/outputs/apk/androidTest/debug/*.apk | head -1) || death=1
fi
# Bounded: am instrument -w waits for the runner forever, so a test that never returns would hang the step that is
# supposed to report it. A phase past 15 minutes is a failure here, and the force-stop below still runs.
timeout 900 adb shell am instrument -w -e death host -e class "app.qayyid.ScreensTest#persistencePhaseOne" "$RUNNER" > death1.txt 2>&1 || death=1
grep -q "^OK (" death1.txt || death=1
adb shell am force-stop $PKG
if adb shell pidof $PKG | tr -d '\r' | grep -q .; then echo "the app process survived the force-stop"; death=1; fi
timeout 900 adb shell am instrument -w -e death host -e class "app.qayyid.ScreensTest#persistencePhaseTwo" "$RUNNER" > death2.txt 2>&1 || death=1
grep -q "^OK (" death2.txt || death=1
echo "---- phase one"; cat death1.txt; echo "---- phase two"; cat death2.txt
timeout 180 adb pull /data/local/tmp/qscreens/. screens/ || true
[ $smoke != 0 ] && code=1
[ $death != 0 ] && code=1
exit $code
