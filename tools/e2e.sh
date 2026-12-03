#!/usr/bin/env bash
# End-to-end test on an Android emulator: install, load free servers, connect (WARP, fastest free, a country),
# record the exit IP reported through the tunnel, and take screenshots.
set -u
PKG=com.ali.barq
APK=android/app/build/outputs/apk/release/app-release.apk
OUT=e2e-out
mkdir -p "$OUT"

log() { adb logcat -d -s BARQ_E2E:I | grep -v "^-----" ; }
shot() { adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null; }
count() { log | grep -c "$1" ; }
wait_for() { # pattern previous_count timeout
  local i=0
  while [ $i -lt "$3" ]; do
    local c; c=$(count "$1")
    if [ "$c" -gt "$2" ]; then return 0; fi
    if log | grep -qE "FAIL|NOSERVER" && [ "$(log | grep -cE 'FAIL|NOSERVER')" -gt "${FAILS:-0}" ]; then return 1; fi
    sleep 2; i=$((i+2))
  done
  return 1
}
cmd() { adb shell am start -n $PKG/.ui.MainActivity --es barq_e2e "$1" >/dev/null; }

adb install -r -g "$APK" || exit 1
adb shell appops set $PKG ACTIVATE_VPN allow
adb logcat -c
adb shell am start -n $PKG/.ui.MainActivity
sleep 10
shot 01-home

echo "### waiting for free server download + ping"
for i in $(seq 1 120); do log | grep -q "PING alive" && break; sleep 2; done
log
cmd tab:1; sleep 3; shot 02-locations
cmd tab:0; sleep 1

run_case() { # name selection
  local before; before=$(count "EXIT ip=")
  FAILS=$(log | grep -cE "FAIL|NOSERVER")
  echo "### case $1 ($2)"
  local t0=$(date +%s)
  cmd "connect:$2"
  if wait_for "EXIT ip=" "$before" 150; then
    echo "RESULT $1: OK in $(( $(date +%s) - t0 ))s -> $(log | grep 'EXIT ip=' | tail -1)"
  else
    echo "RESULT $1: FAILED after $(( $(date +%s) - t0 ))s"
  fi
  sleep 4
  shot "03-$1"
}

run_case warp warp
run_case free-auto free:auto
TOP=$(log | grep -o 'PING alive.*' | tail -1)
run_case free-de free:DE
run_case free-us free:US

cmd stop; sleep 4; shot 09-stopped
echo "### all BARQ_E2E lines"
log | tee "$OUT/e2e.txt"
adb logcat -d -b crash > "$OUT/crash.txt" 2>/dev/null
adb logcat -d > "$OUT/logcat.txt" 2>/dev/null
echo "### crash buffer"; cat "$OUT/crash.txt" | head -80
grep "RESULT" -h "$OUT"/*.txt 2>/dev/null || true
exit 0
