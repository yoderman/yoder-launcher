#!/usr/bin/env bash
# Installs the APK on a running emulator, draws the map offline and saves screenshots.
set -euo pipefail

apk=$1
out=$2
package=io.github.yoderman.yoderlauncher
mkdir -p "$out"
trap 'adb logcat -d > "$out/logcat.txt"; for f in "$out"/*.png; do echo "IMG $(basename "$f" .png)"; convert "$f" -resize 800 -quality 65 jpg:- | base64 -w 3000; echo IMGEND; done' EXIT

fail() {
  echo "FAIL: $1"
  shot failure || true
  # The app's own messages, MapLibre's (Mbgl) and any crash, without the system's chatter.
  adb logcat -d | grep -E "YoderMap|Mbgl|AndroidRuntime|DEBUG  *:|libc  *:|EGL|$package" | tail -150 || true
  exit 1
}
shot() { adb exec-out screencap -p > "$out/$1.png"; }
idle_count() { adb logcat -d -s YoderMap | grep -c "Map idle" || true; }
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

adb shell am start -W -n "$package/io.github.yoderman.yoderlauncher.MapActivity"
wait_idle 0
shot 1-start

before=$(idle_count)
for _ in 1 2 3; do
  adb shell input swipe 800 300 250 200 600
done
wait_idle "$before"
shot 2-panned

# Relaunch, to check it comes back up.
before=$(idle_count)
adb shell am force-stop "$package"
adb shell am start -W -n "$package/io.github.yoderman.yoderlauncher.MapActivity"
wait_idle "$before"
shot 3-relaunched

# Temporary: screenshots of the new Setup screens, by position on a 1024x600 screen.
t() { adb shell input tap "$1" "$2"; sleep "${4:-4}"; shot "$3"; }
back() { adb shell input keyevent BACK; sleep 4; shot "$1"; }
sleep 8
t 964 556 04-home; t 60 42 05-menu; t 401 435 06-setup; t 600 143 07-clock; t 600 371 08-clock24
t 600 143 09-zones; t 600 447 10-mountain; back 11-general
t 600 219 12-languages; t 600 371 13-general-fr 10
adb shell input swipe 700 500 700 150 600; sleep 3; shot 14-general-fr-2
back 15-menu-fr; t 401 213 16-audio-fr; back 17-menu-fr
t 401 435 18-setup-fr; t 600 219 19-languages-fr; t 600 447 20-general-es 10; t 600 143 21-clock-es

adb shell pidof "$package" > /dev/null || fail "the app is not running"
if adb logcat -d | grep -E "FATAL EXCEPTION|Fatal signal|Map failed"; then fail "the app reported an error"; fi
adb logcat -d -s YoderMap
echo PASS
