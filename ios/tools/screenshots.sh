#!/bin/bash
# Runs every UI test on both simulators at the same time and exports the screenshots to screenshots/.
# Build first: xcodebuild build-for-testing ... -derivedDataPath DerivedData
set -uo pipefail
cd "$(dirname "$0")/.."
rm -rf screenshots && mkdir -p screenshots
rename() {
  python3 - "$1" <<'P'
import json, os, sys
folder = sys.argv[1]
for test in json.load(open(f"{folder}/manifest.json")):
    for item in test["attachments"]:
        name = item["suggestedHumanReadableName"].split("_")[0]
        os.replace(f"{folder}/{item['exportedFileName']}", f"{folder}/{name}.png")
P
}
run() {
  local id="$1" name="$2"
  # Removes only this app, so the iPad window starts at full size.
  xcrun simctl uninstall "$id" io.simplestcode.sailweather
  xcodebuild test-without-building -project SailWeather.xcodeproj -scheme SailWeather -derivedDataPath DerivedData \
    -destination "platform=iOS Simulator,id=$id" -collect-test-diagnostics never -resultBundlePath "screenshots/$name.xcresult" > "screenshots/$name.log" 2>&1
  echo "$name exit $?"
  grep -E "Test Case.*(passed|failed|skipped)|error:" "screenshots/$name.log" | sed "s/^/$name: /"
  xcrun xcresulttool export attachments --path "screenshots/$name.xcresult" --output-path "screenshots/$name" > /dev/null
  rename "screenshots/$name"
}
run "$(xcrun simctl list devices | sed -nE 's/.*Sail iPad Air 11 M4 \(([0-9A-F-]+)\).*/\1/p')" ipad &
run "$(xcrun simctl list devices | sed -nE 's/.*iPhone Air \(([0-9A-F-]+)\).*/\1/p')" iphone &
wait
