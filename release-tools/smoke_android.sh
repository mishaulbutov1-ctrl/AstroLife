#!/usr/bin/env bash
set -euo pipefail
pkg=com.astrolife.app
mkdir -p qa-android
fail() { echo "AstroLife smoke test: $*" >&2; exit 1; }
collect() {
  local run="$1"
  adb logcat -d -s AstroLifeStartup:I '*:S' > "qa-android/ui-$run.txt" || true
  adb logcat -d > "qa-android/logcat-$run.txt" || true
  adb shell dumpsys activity activities > "qa-android/activity-$run.txt" || true
  adb shell pidof "$pkg" > "qa-android/pid-$run.txt" || true
  adb exec-out screencap -p > "qa-android/screenshot-$run.png" || true
}
adb install -r release-out/AstroLife.apk
for run in 1 2; do
  adb shell am force-stop "$pkg"
  adb logcat -c
  if ! adb shell am start -W -n "$pkg/.MainActivity" | tee "qa-android/start-$run.txt"; then
    collect "$run"; fail "run $run: am start failed"
  fi
  if ! grep -q 'Status: ok' "qa-android/start-$run.txt"; then
    collect "$run"; fail "run $run: launch status not ok"
  fi
  for ((i=0;i<30;i++)); do
    adb logcat -d -s AstroLifeStartup:I '*:S' > "qa-android/ui-$run.txt"
    if grep -Eq 'Startup failed|UI_READY' "qa-android/ui-$run.txt"; then break; fi
    sleep 2
  done
  if ! grep -q 'Startup failed' "qa-android/ui-$run.txt"; then sleep 10; fi
  collect "$run"
  if grep -q 'Startup failed' "qa-android/ui-$run.txt"; then
    cat "qa-android/ui-$run.txt" >&2; fail "run $run: native startup exception"
  fi
  grep -q 'UI_READY' "qa-android/ui-$run.txt" || fail "run $run: UI_READY missing"
  grep -Eq '[0-9]+' "qa-android/pid-$run.txt" || fail "run $run: app process missing"
  if ! grep -E 'topResumedActivity|mResumedActivity' "qa-android/activity-$run.txt" | grep "$pkg" >/dev/null; then
    fail "run $run: app is not in foreground"
  fi
  if grep -A 12 'FATAL EXCEPTION' "qa-android/logcat-$run.txt" | grep -F "Process: $pkg," >/dev/null; then
    fail "run $run: fatal exception"
  fi
  echo "AstroLife smoke test: run $run passed"
done
