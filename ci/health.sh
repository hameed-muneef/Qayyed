#!/bin/bash
# Device health, measured rather than asserted: cold start, what the app leaves running when it is not in front, and
# what the battery and CPU counters say about a package nobody has opened. Runs on the emulator after the flow suite,
# against the installed debug app. Every number is written to stdout and to the CI artifact; a number that cannot be
# taken on this image is printed as "unavailable" with the reason, never as "fine".
set -u
PKG=app.qayyid
ACT=$PKG/.MainActivity
out() { echo "$@"; }

out "== device health, $(date -u +%FT%TZ)"
out "== build: $(adb shell getprop ro.build.version.sdk | tr -d '\r') sdk, $(adb shell getprop ro.product.model | tr -d '\r')"

# ---- cold start: five runs from a killed process, report every one and the median ----
adb shell am force-stop $PKG >/dev/null 2>&1
starts=""
for i in 1 2 3 4 5; do
  adb shell am force-stop $PKG >/dev/null 2>&1
  sleep 1
  t=$(adb shell am start -W -n $ACT 2>/dev/null | tr -d '\r' | awk -F': ' '/TotalTime/{print $2}')
  out "cold_start_${i}_ms=${t:-unavailable}"
  [ -n "${t:-}" ] && starts="$starts $t"
done
if [ -n "$starts" ]; then
  out "cold_start_median_ms=$(echo $starts | tr ' ' '\n' | sort -n | awk '{a[NR]=$1} END{print a[int((NR+1)/2)]}')"
fi

# ---- what is still running once the app is backgrounded: nothing of ours should be ----
adb shell am start -n $ACT >/dev/null 2>&1; sleep 3
adb shell input keyevent KEYCODE_HOME >/dev/null 2>&1; sleep 5
out "== backgrounded, 5s after HOME"
out "-- services"; adb shell dumpsys activity services $PKG 2>/dev/null | grep -iE "ServiceRecord|app\.qayyid" | head -5
out "-- alarms";   adb shell dumpsys alarm 2>/dev/null | grep -i "app\.qayyid" | head -5
out "-- wake locks"; adb shell dumpsys power 2>/dev/null | grep -iE "app\.qayyid|Wake Locks: size" | head -5
out "-- jobs";     adb shell dumpsys jobscheduler 2>/dev/null | grep -i "app\.qayyid" | head -5
out "-- processes"; adb shell ps -A 2>/dev/null | grep -i "app\.qayyid" | head -5

# ---- killed: the package must leave nothing behind ----
adb shell am force-stop $PKG >/dev/null 2>&1; sleep 3
out "== killed"
out "-- processes after force-stop: $(adb shell ps -A 2>/dev/null | grep -ci 'app\.qayyid')"
out "-- alarms after force-stop: $(adb shell dumpsys alarm 2>/dev/null | grep -ci 'app\.qayyid')"

# ---- battery and CPU for the package, over the few minutes this job has (not hours: say so) ----
adb shell dumpsys batterystats --reset >/dev/null 2>&1
adb shell am start -n $ACT >/dev/null 2>&1; sleep 2
adb shell input keyevent KEYCODE_HOME >/dev/null 2>&1
sleep 60
out "== batterystats after 60s idle, app opened once then backgrounded"
adb shell dumpsys batterystats $PKG 2>/dev/null | grep -iE "^\s*(Uid|Wakeups|Time on battery|CPU|Mobile|Wifi)|wakeup|Estimated power|mAh" | head -20
out "-- cpu for the uid: $(adb shell dumpsys cpuinfo 2>/dev/null | grep -i 'app\.qayyid' | head -2)"

# ---- memory: what the process holds after a cold start and one trip through the app ----
out "== meminfo (Pss) after start"
adb shell dumpsys meminfo $PKG 2>/dev/null | grep -iE "TOTAL PSS|TOTAL:" | head -3
