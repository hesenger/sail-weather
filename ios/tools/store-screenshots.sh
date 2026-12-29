#!/bin/bash
# Captures the store pictures and the home screen on both simulators into ../store/raw/, with the system in each language.
# Restarts the simulators, one at a time, to change their language, and puts the original one back. Fails if any picture is wrong.
# Build first: xcodebuild build-for-testing ... -derivedDataPath DerivedData
# Usage: tools/store-screenshots.sh [language ...]   (default: en es pt-BR)   ONLY=ipad or ONLY=iphone takes the pictures of one device.
set -uo pipefail
cd "$(dirname "$0")/.."
[ $# -gt 0 ] || set -- en es pt-BR
mkdir -p ../store/raw
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

speak() { # simulator, locale, languages...
  local id="$1" locale="$2"; shift 2
  xcrun simctl spawn "$id" defaults write -g AppleLanguages -array "$@"
  xcrun simctl spawn "$id" defaults write -g AppleLocale "$locale"
  xcrun simctl shutdown "$id"
  xcrun simctl bootstatus "$id" -b > /dev/null
}

shoot() { # result name, tests...
  local result="$1"; shift
  TEST_RUNNER_STORE="$language" xcodebuild test-without-building -project SailWeather.xcodeproj -scheme SailWeather -derivedDataPath DerivedData \
    -destination "platform=iOS Simulator,id=$id" -collect-test-diagnostics never -resultBundlePath "$result.xcresult" \
    "${@/#/-only-testing:SailWeatherUITests/StoreScreenshots/}" > "$result.log" 2>&1 || failed=1
  grep -E "Test Case.*(passed|failed|skipped)|error:" "$result.log" | sed "s/^/$name $language: /"
  xcrun xcresulttool export attachments --path "$result.xcresult" --output-path "$result" > /dev/null
  python3 - "$result" "../store/raw/$name" <<'P'
import json, shutil, sys
source, target = sys.argv[1:3]
for test in json.load(open(f"{source}/manifest.json")):
    for item in test["attachments"]:
        if not item["suggestedHumanReadableName"].startswith(("en-", "es-", "pt-BR-", "home-")):
            continue # Added by Xcode after a failure.
        shutil.copy(f"{source}/{item['exportedFileName']}", f"{target}-{item['suggestedHumanReadableName'].split('_')[0]}.png")
P
}

run() ( # simulator, name, languages... In a subshell, so the original language comes back even after an interruption.
  id="$1" name="$2" failed=0; shift 2
  was_on="$(xcrun simctl list devices booted | grep -c "$id" || true)"
  xcrun simctl bootstatus "$id" -b > /dev/null
  old_languages=()
  while read -r language; do old_languages+=("$language"); done < <(xcrun simctl spawn "$id" defaults export -g - \
    | plutil -extract AppleLanguages json -o - - | python3 -c 'import json, sys; print(*json.load(sys.stdin), sep="\n")')
  old_locale="$(xcrun simctl spawn "$id" defaults read -g AppleLocale)"
  [ ${#old_languages[@]} -gt 0 ] && [ -n "$old_locale" ] || { echo "$name: could not read its language"; exit 1; }
  trap 'xcrun simctl status_bar "$id" clear; speak "$id" "$old_locale" "${old_languages[@]}"; [ "$was_on" != 0 ] || xcrun simctl shutdown "$id"' EXIT
  trap 'exit 130' INT TERM
  for language in "$@"; do
    case "$language" in en) locale=en_US ;; es) locale=es_ES ;; pt-BR) locale=pt_BR ;; *) echo "unknown language $language"; exit 1 ;; esac
    rm -f "../store/raw/$name-$language-"*.png
    speak "$id" "$locale" "$language"
    # Removes only this app, so the iPad window starts at full size.
    xcrun simctl uninstall "$id" io.simplestcode.sailweather
    xcrun simctl status_bar "$id" override --time "$(date +%-H:41)" --batteryState charged --batteryLevel 100 --wifiBars 3 --cellularBars 4 --operatorName ""
    shoot "$work/$name-$language" testCapture testNameUnderTheIcon
    # Beside Maps comes after the others: the window keeps its half of the screen.
    [ "$name" = iphone ] || shoot "$work/$name-$language-maps" testBesideMaps
    xcrun simctl terminate "$id" io.simplestcode.sailweather 2> /dev/null || true
    data="$(xcrun simctl get_app_container "$id" io.simplestcode.sailweather data)"
    sqlite3 "$(find "$data" -name store.sqlite)" "UPDATE sync_state SET last_success_at = last_success_at - 10800, last_attempt_at = last_attempt_at - 10800;
      UPDATE forecast_area SET downloaded_at = downloaded_at - 10800;" || failed=1
    xcrun simctl status_bar "$id" override --dataNetwork hide --wifiMode failed --wifiBars 0 --cellularMode searching --cellularBars 0
    shoot "$work/$name-$language-offline" testOffline
  done
  exit $failed
)
failed=0
for device in "ipad Sail iPad Air 11 M4" "iphone iPhone Air"; do
  [ -z "${ONLY:-}" ] || [ "$ONLY" = "${device%% *}" ] || continue
  run "$(xcrun simctl list devices | sed -nE "s/^ *${device#* } \(([0-9A-F-]+)\).*/\1/p" | head -1)" "${device%% *}" "$@" || failed=1
done
[ $failed = 0 ] && echo "every picture is right" || { echo "FAILED: do not use the pictures"; exit 1; }
