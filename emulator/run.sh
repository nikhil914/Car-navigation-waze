#!/usr/bin/env bash
# Tests one build of Waze: BUILD is original or patched.
# Expects original*.apk and one patched*.apk in $APKS. Only crash lines of the log are kept in out/.
set -uo pipefail

PKG=com.waze
ACTIVITY=$PKG/.FreeMapAppActivity
APKS=${APKS:-apks}
LOGS=$(mktemp -d)
HERE=$(dirname "$0")
BUILD=${BUILD:-patched}
USE_MAP=${USE_MAP:-false}
SCREEN=${SCREEN:-1024x600}
OUT=out
RESULT=$OUT/result.md
FAILED=0

mkdir -p "$OUT"

shot() { adb exec-out screencap -p > "$OUT/$1.png"; }

alive() { [ -n "$(adb shell pidof $PKG | tr -d '\r')" ]; }

in_front() { [[ $(adb shell dumpsys activity activities) =~ mResumedActivity:[^$'\n']*$PKG/ ]]; }

# Processor time that Waze has used since it started.
cpu_seconds() {
  adb shell "cat /proc/\$(pidof $PKG)/stat" | sed 's/.*) //' | awk '{print int(($12 + $13) / 100)}'
}

state_of() {
  { adb shell settings get system user_rotation; adb shell settings get system accelerometer_rotation
    adb shell dumpsys window | grep -iE "orientation|rotation|cur="
    adb shell dumpsys activity activities | grep -iE "ResumedActivity|requestedOrientation|mLastReportedConfig|OverrideConfig"; } | cut -c1-260 > "$OUT/$1-window.txt"
}

rotate() { adb shell settings put system user_rotation "$1"; }

memory_mb() {
  adb shell dumpsys meminfo $PKG | tr -d '\r' | tee "$OUT/$1-meminfo.txt" |
    awk '/TOTAL PSS:/ {print int($3 / 1024); f = 1; exit} /^ *TOTAL +[0-9]/ {t = $2} END {if (!f && t) print int(t / 1024)}' |
    head -1
}

# Counts Java and native crashes of Waze, and "not responding" events.
crashes() {
  grep -cE "Process: $PKG|ANR in $PKG|Fatal signal .*\(($PKG|com\.waze)" "$1" || true
}

test_build() {
  local name=$1 start_mem map_mem=- drive_mem=- drive_cpu=- cpu back_mem state=running count
  shift
  echo "== $name"
  adb uninstall $PKG > /dev/null 2>&1
  if ! adb install-multiple -g "$@" > "$OUT/$name-install.txt" 2>&1; then
    cat "$OUT/$name-install.txt"
    echo "| $name | install failed | - | - | - | - | - | - |" >> "$RESULT"
    return 1
  fi
  adb logcat -c
  adb logcat > "$LOGS/$name.txt" &
  local log_pid=$!

  # The welcome screen is a portrait one. Waze can skip it when it starts in landscape.
  rotate 0
  adb shell am start -W -n $ACTIVITY | tee "$OUT/$name-start.txt"
  sleep 45
  shot "$name-1-start"
  start_mem=$(memory_mb "$name-start")

  if [ "$USE_MAP" = true ] && alive; then
    python3 "$HERE/sign_in_as_guest.py" "$OUT/$name-screens.txt"
    sleep 20
    adb shell am force-stop $PKG
    rotate 1
    adb shell am start -W -n $ACTIVITY
    sleep 45
    in_front || echo "Waze is not in front after signing in" >> "$RESULT.notes"
    shot "$name-2-map"
    map_mem=$(memory_mb "$name-map")
    state_of "$name-a"
    rotate 0; sleep 5; rotate 1; sleep 8
    state_of "$name-b"
    shot "$name-4-again"
  fi

  adb shell input keyevent KEYCODE_HOME
  sleep 30
  back_mem=$(memory_mb "$name-background")
  alive || state=stopped
  kill $log_pid 2> /dev/null
  wait $log_pid 2> /dev/null

  grep -E " (E AndroidRuntime|F DEBUG|F libc) *:| ANR in |tombstoned|lowmemorykiller|ActivityManager: .*$PKG" "$LOGS/$name.txt" > "$OUT/$name-crashes.txt"
  count=$(crashes "$LOGS/$name.txt")
  echo "| $name | $state | $count | ${start_mem:--} | $map_mem | $drive_mem | $drive_cpu | ${back_mem:--} |" >> "$RESULT"
  [ "$count" -eq 0 ] && [ "$state" = running ]
}

adb wait-for-device
adb shell wm density 160
adb shell settings put system accelerometer_rotation 0
adb shell settings put secure location_providers_allowed +gps
adb shell settings put system screen_off_timeout 1800000
adb emu geo fix 55.2708 25.1972 > /dev/null

{
  echo "### Waze on Android $(adb shell getprop ro.build.version.release | tr -d '\r')"
  echo
  echo "Processor types: $(adb shell getprop ro.product.cpu.abilist | tr -d '\r'). Screen: $SCREEN."
  echo
  echo "| Build | State | Crashes | Start MB | Map MB | Drive MB | Drive processor seconds | Background MB |"
  echo "|---|---|---|---|---|---|---|---|"
} > "$RESULT"

shopt -s nullglob
original=("$APKS"/original*.apk)
patched=("$APKS"/patched*.apk)
if [ ${#patched[@]} -ne 1 ]; then
  echo "Expected one patched*.apk, found ${#patched[@]}"
  exit 1
fi

if [ "$BUILD" = original ]; then
  test_build original "${original[@]}" || FAILED=1
else
  test_build patched "${patched[@]}" || FAILED=1
fi

[ -f "$RESULT.notes" ] && { echo; cat "$RESULT.notes"; } >> "$RESULT"
cat "$RESULT"
exit $FAILED
