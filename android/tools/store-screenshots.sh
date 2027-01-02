#!/bin/bash
# Captures the Google Play pictures on the running, unlocked emulator (1080 x 2220) into ../store/raw/, with the real forecast.
# Build and install the debug app first: ./gradlew :app:installDebug
# Usage: tools/store-screenshots.sh [language ...]   (default: en es pt-BR)
set -euo pipefail
cd "$(dirname "$0")/.."
[ $# -gt 0 ] || set -- en es pt-BR
adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb"
app=io.simplestcode.sailweather

demo() { "$adb" shell am broadcast -a com.android.systemui.demo -e command "$@" > /dev/null; }
status_bar() { # show or hide the signal
  demo enter
  demo clock -e hhmm "$(date +%H41)"
  demo notifications -e visible false
  demo battery -e level 100 -e plugged false
  demo network -e wifi "$1" -e level 4 -e fully true
  demo network -e mobile "$1" -e datatype none -e level 4 -e fully true
}
open() {
  "$adb" shell am start -S -W -n "$app/.MainActivity" --es fakePosition "$place" --es databaseName "store-$language.sqlite" \
    --es language "$language" --es temperatureUnit "$([ "$language" = en ] && echo fahrenheit || echo celsius)" "$@" > /dev/null
}
capture() { "$adb" exec-out screencap -p > "../store/raw/android-$language-$1.png"; }

"$adb" shell input keyevent KEYCODE_WAKEUP
"$adb" shell wm dismiss-keyguard
"$adb" shell dumpsys window | grep -q isKeyguardShowing=false || { echo "unlock the emulator first"; exit 1; }
"$adb" shell settings put global sysui_demo_allowed 1
old_clock="$("$adb" shell settings get system time_12_24 | tr -d '\r')"
trap 'demo exit; "$adb" shell settings delete global sysui_demo_allowed > /dev/null
  if [ "$old_clock" = null ]; then "$adb" shell settings delete system time_12_24 > /dev/null; else "$adb" shell settings put system time_12_24 "$old_clock"; fi' EXIT
status_bar show
for language in "$@"; do
  case "$language" in en) place=26.2,-80.0 ;; es) place=42.1,3.3 ;; pt-BR) place=-28.5,-48.8 ;; *) echo "unknown language $language"; exit 1 ;; esac
  "$adb" shell settings put system time_12_24 "$([ "$language" = en ] && echo 12 || echo 24)"
  status_bar show
  open --es appearance light
  sleep 7
  "$adb" shell input tap 980 674 # Closes the tip about touch and hold.
  sleep 2
  capture light
  "$adb" shell input swipe 540 1290 540 260 500
  sleep 2
  capture hours
  open --es appearance dark
  sleep 8
  capture dark
  status_bar hide
  open --es appearance light --es fakeWeather offline
  sleep 4
  capture offline
  status_bar show
done
