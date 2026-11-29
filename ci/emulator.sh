#!/bin/bash
# Runs on the emulator job: database tests, then the app screen flows, then pulls screenshots.
mkdir -p screens
adb shell rm -rf /data/local/tmp/qscreens
./gradlew :core:database:connectedDebugAndroidTest :app:connectedDebugAndroidTest --stacktrace
code=$?
adb pull /data/local/tmp/qscreens/. screens/ || true
exit $code
