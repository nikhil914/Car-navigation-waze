#!/usr/bin/env bash
# Tests one build of Waze: BUILD is original, patched, or separate, which installs next to the original.
# Expects original*.apk and one patched*.apk in $APKS. Only crash lines of the log are kept in out/.
set -uo pipefail

APKS=${APKS:-apks}
LOGS=$(mktemp -d)
HERE=$(dirname "$0")
BUILD=${BUILD:-patched}
PKG=com.waze
[ "$BUILD" = separate ] && PKG=io.github.nikhil914.waze
ACTIVITY=$PKG/com.waze.FreeMapAppActivity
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

# The screen is wider than it is high, so its own rotation is landscape.
lock_landscape() {
  adb shell settings put system accelerometer_rotation 0
  adb shell settings put system user_rotation 0
}

memory_mb() {
  adb shell dumpsys meminfo $PKG | tr -d '\r' | tee "$OUT/$1-meminfo.txt" |
    awk '/TOTAL PSS:/ {print int($3 / 1024); f = 1; exit} /^ *TOTAL +[0-9]/ {t = $2} END {if (!f && t) print int(t / 1024)}' |
    head -1
}

# Counts Java and native crashes of Waze, and "not responding" events.
crashes() {
  grep -cE "Process: $PKG|ANR in $PKG|Fatal signal .*\($PKG" "$1" || true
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

  lock_landscape
  adb shell am start -W -n $ACTIVITY | tee "$OUT/$name-start.txt"
  sleep 45
  shot "$name-1-start"
  start_mem=$(memory_mb "$name-start")

  if [ "$USE_MAP" = true ] && alive; then
    # Waze sometimes opens on an empty map instead of the welcome screen.
    if ! python3 "$HERE/sign_in_as_guest.py" "$OUT/$name-screens.txt"; then
      echo "No welcome screen on the first start" >> "$RESULT.notes"
      adb shell am force-stop $PKG
      adb shell am start -W -n $ACTIVITY
      sleep 45
      python3 "$HERE/sign_in_as_guest.py" "$OUT/$name-screens-2.txt" ||
        echo "No welcome screen on the second start" >> "$RESULT.notes"
    fi
    sleep 20
    adb shell am force-stop $PKG
    lock_landscape
    adb shell am start -W -n $ACTIVITY
    sleep 45
    in_front || echo "Waze is not in front after signing in" >> "$RESULT.notes"
    shot "$name-2-map"
    map_mem=$(memory_mb "$name-map")
    cpu=$(cpu_seconds)
    python3 "$HERE/drive.py" "$HERE/route.txt" 150 &
    local drive_pid=$!
    for i in 1 2 3 4 5; do
      sleep 28
      shot "$name-3-drive-$i"
    done
    drive_mem=$(memory_mb "$name-drive")
    wait $drive_pid
    drive_cpu=$(($(cpu_seconds) - cpu))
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
elif [ "$BUILD" = separate ]; then
  adb install-multiple -g "${original[@]}"
  adb shell am start -W -n com.waze/.FreeMapAppActivity
  sleep 30
  test_build separate "${patched[@]}" || FAILED=1
  adb shell pm list packages | grep waze | tee "$OUT/installed.txt"
  adb shell monkey -p com.waze -c android.intent.category.LAUNCHER 1 > /dev/null
  sleep 20
  shot original-beside-separate
  [ "$(wc -l < "$OUT/installed.txt")" -eq 2 ] || FAILED=1
else
  test_build patched "${patched[@]}" || FAILED=1
fi

[ -f "$RESULT.notes" ] && { echo; cat "$RESULT.notes"; } >> "$RESULT"
cat "$RESULT"
exit $FAILED
