#!/usr/bin/env bash
# Installs the APK on a running emulator, draws the map offline and saves screenshots.
set -euo pipefail

apk=$1
out=$2
package=io.github.yoderman.yoderlauncher
mkdir -p "$out"
trap 'adb logcat -d > "$out/logcat.txt"' EXIT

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

# Temporary: screenshots of the new Setup screens.
tap() {
  sleep 3
  adb shell rm -f /sdcard/ui.xml
  for _ in 1 2 3 4 5; do
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || true
    adb shell ls /sdcard/ui.xml > /dev/null 2>&1 && break
    sleep 3
  done
  xy=$(adb exec-out cat /sdcard/ui.xml | python3 -I -c '
import sys,re
from xml.dom.minidom import parseString
for n in parseString(sys.stdin.read()).getElementsByTagName("node"):
    if n.getAttribute("text").lower()==sys.argv[1].lower():
        a,b,c,d=map(int,re.findall(r"\d+",n.getAttribute("bounds"))); print((a+c)//2,(b+d)//2); break
' "$1")
  if [ -z "$xy" ]; then echo "MISSING $1"; shot "missing-$1"; return 0; fi
  adb shell input tap $xy
  sleep 3
}
sleep 8
adb shell input tap 964 556; sleep 5; shot 4-home
adb shell input tap 60 30; sleep 3; shot 4-menu
tap Setup; shot 5-setup-en
tap Beep; tap Clock; shot 6-clock; tap "24-Hour Time Format"; shot 7-clock-24
tap "Time Zone"; shot 8-zones; tap Pacific; shot 9-pacific; adb shell input keyevent BACK
tap Language; tap "Français"; shot 10-general-fr
adb shell input swipe 700 500 700 150 400; sleep 2; shot 11-general-fr-2
adb shell input keyevent BACK; sleep 2; shot 12-menu-fr
tap Audio; shot 13-audio-fr; adb shell input keyevent BACK
tap "Réglages"; tap Langue; tap "Español"; shot 14-general-es; tap Reloj; shot 15-clock-es

for f in "$out"/*.png; do
  echo "IMG $(basename "$f" .png)"
  convert "$f" -resize 800 -quality 65 jpg:- | base64 -w 3000
  echo IMGEND
done
adb shell pidof "$package" > /dev/null || fail "the app is not running"
if adb logcat -d | grep -E "FATAL EXCEPTION|Fatal signal|Map failed"; then fail "the app reported an error"; fi
adb logcat -d -s YoderMap
echo PASS
