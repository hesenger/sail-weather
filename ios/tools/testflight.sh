#!/bin/bash
# Archives the app and sends it to App Store Connect, where it appears in TestFlight.
# Needs a paid Apple Developer team in Xcode > Settings > Accounts, and the app created in App Store Connect.
# Needs the ASC_ variables of store/publish.py too.
# Usage: tools/testflight.sh TEAM_ID
set -euo pipefail
team="${1:?usage: testflight.sh TEAM_ID}"
cd "$(dirname "$0")/.."
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
version="$(sed -nE 's/.*MARKETING_VERSION = ([0-9.]+);.*/\1/p' SailWeather.xcodeproj/project.pbxproj | head -1)"
# 1, 2, 3 and so on in each version. The first build of 1.0 used the date, so 1.0 goes on from that number.
build="$(python3 ../store/next_build.py "$version")"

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
echo "Sent $version, build $build"
