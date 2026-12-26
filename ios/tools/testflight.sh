#!/bin/bash
# Archives the app and sends it to App Store Connect, where it appears in TestFlight.
# Needs a paid Apple Developer team in Xcode > Settings > Accounts, and the app created in App Store Connect.
# Usage: tools/testflight.sh TEAM_ID
set -euo pipefail
team="${1:?usage: testflight.sh TEAM_ID}"
cd "$(dirname "$0")/.."
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
build="$(date -u +%Y%m%d%H%M)" # Every upload needs a higher number.

# Signed only below, for the store: a development signature would need a registered device.
xcodebuild archive -quiet -project SailWeather.xcodeproj -scheme SailWeather -destination 'generic/platform=iOS' \
  -archivePath "$work/SailWeather.xcarchive" CODE_SIGNING_ALLOWED=NO DEVELOPMENT_TEAM="$team" CURRENT_PROJECT_VERSION="$build"
cat > "$work/options.plist" <<P
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
<key>method</key><string>app-store-connect</string>
<key>destination</key><string>upload</string>
<key>signingStyle</key><string>automatic</string>
<key>teamID</key><string>$team</string>
<key>manageAppVersionAndBuildNumber</key><false/>
</dict></plist>
P
xcodebuild -exportArchive -archivePath "$work/SailWeather.xcarchive" -exportOptionsPlist "$work/options.plist" \
  -exportPath "$work/export" -allowProvisioningUpdates
echo "Sent build $build"
