#!/bin/bash
# Captures the store pictures on both simulators, in the three languages, into ../store/raw/.
# Build first: xcodebuild build-for-testing ... -derivedDataPath DerivedData
set -uo pipefail
cd "$(dirname "$0")/.."
rm -rf ../store/raw && mkdir -p ../store/raw
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
run() {
  local id="$1" name="$2"
  xcrun simctl status_bar "$id" override --time 9:41 --batteryState charged --batteryLevel 100 --wifiBars 3 --cellularBars 4 --operatorName ""
  TEST_RUNNER_STORE=1 xcodebuild test-without-building -project SailWeather.xcodeproj -scheme SailWeather -derivedDataPath DerivedData \
    -destination "platform=iOS Simulator,id=$id" -collect-test-diagnostics never -resultBundlePath "$work/$name.xcresult" \
    -only-testing:SailWeatherUITests/StoreScreenshots 2>&1 | grep -E "Test Case.*(passed|failed|skipped)|error:" | sed "s/^/$name: /"
  xcrun simctl status_bar "$id" clear
  xcrun xcresulttool export attachments --path "$work/$name.xcresult" --output-path "$work/$name" > /dev/null
  python3 - "$work/$name" "../store/raw/$name" <<'P'
import json, shutil, sys
source, target = sys.argv[1:3]
for test in json.load(open(f"{source}/manifest.json")):
    for item in test["attachments"]:
        shutil.copy(f"{source}/{item['exportedFileName']}", f"{target}-{item['suggestedHumanReadableName'].split('_')[0]}.png")
P
}
run "$(xcrun simctl list devices | sed -nE 's/.*Sail iPad Air 11 M4 \(([0-9A-F-]+)\).*/\1/p')" ipad &
run "$(xcrun simctl list devices | sed -nE 's/.*iPhone Air \(([0-9A-F-]+)\).*/\1/p')" iphone &
wait
