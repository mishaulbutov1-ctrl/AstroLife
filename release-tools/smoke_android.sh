#!/usr/bin/env bash
set -euo pipefail
pkg=com.astrolife.app
mkdir -p qa-android
adb install -r release-out/AstroLife.apk
for run in 1 2; do
  adb shell am force-stop "$pkg"
  adb logcat -c
  adb shell am start -W -n "$pkg/.MainActivity" | tee "qa-android/start-$run.txt"
  grep -q 'Status: ok' "qa-android/start-$run.txt"
  for ((i=0;i<30;i++)); do
    adb logcat -d -s AstroLifeStartup:I '*:S' > "qa-android/ui-$run.txt"
    if grep -q 'UI_READY' "qa-android/ui-$run.txt"; then break; fi
    sleep 2
  done
  sleep 10
  adb logcat -d > "qa-android/logcat-$run.txt"
  adb shell dumpsys activity activities > "qa-android/activity-$run.txt"
  adb shell pidof "$pkg" > "qa-android/pid-$run.txt"
  grep -q 'UI_READY' "qa-android/ui-$run.txt"
  ! grep -q 'Startup failed' "qa-android/ui-$run.txt"
  grep -E 'topResumedActivity|mResumedActivity' "qa-android/activity-$run.txt" | grep -q "$pkg"
  if grep -A 6 'FATAL EXCEPTION' "qa-android/logcat-$run.txt" | grep -q "Process: $pkg"; then exit 1; fi
  adb exec-out screencap -p > "qa-android/screenshot-$run.png"
done
