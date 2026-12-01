#!/usr/bin/env bash
# Cold start, A/B, on one emulator.
#
# The earlier numbers compared two builds on two runners and were not interleaved, so a difference between them could
# have been the runner, the emulator image, or the order. This runs both builds on the same device, in alternating
# blocks, each launch from a force-stopped app and a dropped page cache, and reports the median of each block.
#
# usage: coldstart_ab.sh before.apk after.apk outdir
set -euo pipefail

BEFORE=${1:?path to the before APK}
AFTER=${2:?path to the after APK}
OUT=${3:-coldstart}
ROUNDS=${ROUNDS:-3}
LAUNCHES=${LAUNCHES:-3}
PKG=app.qayyid
ACT=$PKG/.MainActivity

mkdir -p "$OUT"
rm -f "$OUT/ab.csv" "$OUT/ab.txt"

adb wait-for-device
# root is what allows dropping the page cache between launches, so one build cannot warm the other's pages
adb root >/dev/null 2>&1 || true
adb wait-for-device
adb shell settings put global window_animation_scale 0 >/dev/null 2>&1 || true
adb shell settings put global transition_animation_scale 0 >/dev/null 2>&1 || true
adb shell settings put global animator_duration_scale 0 >/dev/null 2>&1 || true

install_apk() { # $1 apk
  adb uninstall "$PKG" >/dev/null 2>&1 || true
  adb install -r -g "$1" >/dev/null
  # dexopt and first-run work are not cold start: two warm launches, then force-stop, before anything is measured
  for _ in 1 2; do
    adb shell am start -W -n "$ACT" >/dev/null 2>&1 || true
    adb shell am force-stop "$PKG"
    sleep 1
  done
}

measure_block() { # $1 label
  local i total
  for i in $(seq 1 "$LAUNCHES"); do
    adb shell am force-stop "$PKG"
    adb shell sync >/dev/null 2>&1 || true
    adb shell 'echo 3 > /proc/sys/vm/drop_caches' >/dev/null 2>&1 || true
    sleep 2
    total=$(adb shell am start -W -n "$ACT" 2>/dev/null | tr -d '\r' | awk -F': ' '/^TotalTime/{print $2}' | head -1)
    if [ -z "${total:-}" ]; then echo "launch failed for $1"; exit 1; fi
    echo "$1,$total" >> "$OUT/ab.csv"
    adb shell am force-stop "$PKG"
    sleep 1
  done
}

for r in $(seq 1 "$ROUNDS"); do
  echo "== round $r"
  install_apk "$BEFORE"; measure_block before
  install_apk "$AFTER";  measure_block after
done

{
  echo "cold start, milliseconds, TotalTime from am start -W, force-stop and dropped cache before each launch"
  echo "rounds $ROUNDS, launches per block $LAUNCHES, one emulator, alternating blocks"
  echo
  for label in before after; do
    vals=$(awk -F, -v l="$label" '$1==l{print $2}' "$OUT/ab.csv" | sort -n)
    n=$(echo "$vals" | wc -l | tr -d ' ')
    med=$(echo "$vals" | awk -v n="$n" 'NR==int((n+1)/2){print; exit}')
    echo "$label: n=$n median=$med ms  samples: $(echo "$vals" | tr '\n' ' ')"
  done
} | tee "$OUT/ab.txt"
