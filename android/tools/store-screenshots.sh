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
  demo clock -e hhmm 0941
  demo notifications -e visible false
  demo battery -e level 100 -e plugged false
  demo network -e wifi "$1" -e level 4 -e fully true
  demo network -e mobile "$1" -e datatype none -e level 4 -e fully true
}
open() {
  "$adb" shell am start -S -W -n "$app/.MainActivity" --es fakePosition "$place" --es databaseName "store-$language.sqlite" \
    --es language "$language" "$@" > /dev/null
}
capture() { "$adb" exec-out screencap -p > "../store/raw/android-$language-$1.png"; }

"$adb" shell settings put global sysui_demo_allowed 1
trap 'demo exit; "$adb" shell settings delete global sysui_demo_allowed > /dev/null' EXIT
status_bar show
for language in "$@"; do
  case "$language" in en) place=25.7,-80.1 ;; es) place=39.5,2.5 ;; pt-BR) place=-22.78,-41.85 ;; *) echo "unknown language $language"; exit 1 ;; esac
  open --es appearance light
  sleep 7
  "$adb" shell input tap 980 674 # Closes the tip about touch and hold.
  sleep 2
  capture light
  "$adb" shell input swipe 540 1290 540 260 500
  sleep 2
  capture hours
  open --es appearance dark
  sleep 4
  capture dark
  status_bar hide
  open --es appearance light --es fakeWeather offline
  sleep 4
  capture offline
  status_bar show
done
