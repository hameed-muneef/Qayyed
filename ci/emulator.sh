#!/bin/bash
# Runs on the emulator job: database tests, then the app screen flows, then pulls screenshots.
mkdir -p screens
adb shell rm -rf /data/local/tmp/qscreens
bash ci/release_smoke.sh; smoke=$?
./gradlew :core:database:connectedDebugAndroidTest :app:connectedDebugAndroidTest --stacktrace
code=$?
adb pull /data/local/tmp/qscreens/. screens/ || true
[ $smoke != 0 ] && code=1
exit $code
