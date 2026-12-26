#!/usr/bin/env python3
"""Prints the next build number of a version: one more than the last one in App Store Connect, or 1 for a new version.
Usage: python3 store/next_build.py 1.0   (needs the same ASC_ variables as publish.py)"""
import sys

from publish import BUNDLE, call, token

call.token = token()
app = call("GET", f"/v1/apps?filter[bundleId]={BUNDLE}")[0]["id"]
# Uploads count even while they are processed, and also those that failed.
sent = [int(upload["attributes"]["cfBundleVersion"]) for upload in call("GET", f"/v1/apps/{app}/buildUploads?limit=200")
        if upload["attributes"]["cfBundleShortVersionString"] == sys.argv[1]]
trains = call("GET", f"/v1/preReleaseVersions?filter[app]={app}&filter[version]={sys.argv[1]}")
sent += [int(build["attributes"]["version"]) for train in trains for build in call("GET", f"/v1/preReleaseVersions/{train['id']}/builds?limit=200")]
print(max(sent, default=0) + 1)
