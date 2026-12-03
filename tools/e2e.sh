#!/usr/bin/env bash
# End-to-end test on an Android emulator: install, load free servers, connect (WARP, fastest free, countries),
# verify real traffic through the tunnel (exit IP), measure download speed, take screenshots.
set -u
PKG=com.ali.barq
APK=android/app/build/outputs/apk/release/app-release.apk
OUT=e2e-out
mkdir -p "$OUT"

log() { adb logcat -d -s BARQ_E2E:I | grep -v "^-----" ; }
shot() { adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null; }
count() { log | grep -cE "$1" ; }
cmd() { adb shell am start -n $PKG/.ui.MainActivity --es barq_e2e "$1" >/dev/null 2>&1; }
wait_new() { # pattern previous_count timeout -> 0 if a new matching line appears
  local i=0
  while [ $i -lt "$3" ]; do
    [ "$(count "$1")" -gt "$2" ] && return 0
    sleep 2; i=$((i+2))
  done
  return 1
}

adb install -r -g "$APK" || exit 1
adb shell appops set $PKG ACTIVATE_VPN allow
adb logcat -c
adb shell am start -n $PKG/.ui.MainActivity
sleep 12
shot 01-home

echo "### waiting for free server download + ping"
for i in $(seq 1 150); do log | grep -q "PING alive" && break; sleep 2; done
log
cmd tab:1; sleep 3; shot 02-locations
cmd tab:2; sleep 2; shot 02-myservers
cmd tab:3; sleep 2; shot 02-settings
cmd tab:0; sleep 1

run_case() { # name selection
  local exits; exits=$(count "EXIT ip=")
  local ends; ends=$(count "EXIT ip=|NOSERVER|FAIL ")
  echo "### case $1 ($2)"
  local t0; t0=$(date +%s)
  cmd "connect:$2"
  if wait_new "EXIT ip=|NOSERVER|FAIL " "$ends" 240 && [ "$(count 'EXIT ip=')" -gt "$exits" ]; then
    echo "RESULT $1: CONNECTED in $(( $(date +%s) - t0 ))s -> $(log | grep 'EXIT ip=' | tail -1 | sed 's/.*EXIT/EXIT/')"
    local sp; sp=$(count "SPEED")
    cmd speed
    if wait_new "SPEED" "$sp" 70; then echo "RESULT $1: $(log | grep 'SPEED' | tail -1 | sed 's/.*SPEED/SPEED/')"; else echo "RESULT $1: SPEED timeout"; fi
  else
    echo "RESULT $1: NOT CONNECTED after $(( $(date +%s) - t0 ))s -> $(log | grep -E 'NOSERVER|FAIL ' | tail -1 | sed 's/.*BARQ_E2E: //')"
  fi
  sleep 2
  shot "03-$1"
}

run_case warp warp
run_case free-auto free:auto
run_case free-de free:DE
run_case free-us free:US
run_case free-gb free:GB
run_case free-nl free:NL
run_case free-tr free:TR

cmd stop; sleep 4; shot 09-stopped
echo "### all BARQ_E2E lines"
log | tee "$OUT/e2e.txt"
adb logcat -d -b crash > "$OUT/crash.txt" 2>/dev/null
adb logcat -d > "$OUT/logcat.txt" 2>/dev/null
echo "### crash buffer"; head -80 "$OUT/crash.txt"
exit 0
