#!/usr/bin/env bash
# Installs the APK on a running emulator, draws the map offline and saves screenshots.
set -euo pipefail

apk=$1
out=$2
package=io.github.yoderman.yoderlauncher.maptest
mkdir -p "$out"
trap 'adb logcat -d > "$out/logcat.txt"' EXIT

fail() {
  echo "FAIL: $1"
  shot failure || true
  # The app's own messages, MapLibre's (Mbgl) and any crash, without the system's chatter.
  adb logcat -d | grep -E "YoderMapTest|Mbgl|AndroidRuntime|DEBUG  *:|libc  *:|EGL|$package" | tail -150 || true
  exit 1
}
shot() { adb exec-out screencap -p > "$out/$1.png"; }
idle_count() { adb logcat -d -s YoderMapTest | grep -c "Map idle" || true; }
wait_idle() { # Waits until the map has finished drawing more often than $1 times.
  for _ in $(seq 45); do
    [ "$(idle_count)" -gt "$1" ] && return
    sleep 2
  done
  fail "the map did not finish drawing"
}

adb shell wm size 1024x600
adb shell wm density 160
adb shell svc wifi disable
adb shell svc data disable
adb install -g "$apk" # -g grants location, so no permission dialog covers the map.
sleep 5
adb logcat -c

adb shell am start -W -n "$package/io.github.yoderman.yoderlauncher.MapTestActivity"
wait_idle 0
shot 1-start

before=$(idle_count)
for _ in 1 2 3; do
  adb shell input swipe 800 300 250 200 600
done
wait_idle "$before"
shot 2-panned

# Relaunch, which reuses the map file copied on first launch.
before=$(idle_count)
adb shell am force-stop "$package"
adb shell am start -W -n "$package/io.github.yoderman.yoderlauncher.MapTestActivity"
wait_idle "$before"
shot 3-relaunched

adb shell pidof "$package" > /dev/null || fail "the app is not running"
if adb logcat -d | grep -E "FATAL EXCEPTION|Fatal signal|Map failed"; then fail "the app reported an error"; fi
adb logcat -d -s YoderMapTest
echo PASS
