#!/bin/bash
# Builds the offline basemap bundled with the app. Runs on the Mac.
# Requires: brew install pmtiles tippecanoe
# Usage: shared/basemap/build-basemap.sh YYYYMMDD   (a build listed at maps.protomaps.com/builds)
# Data: (c) OpenStreetMap contributors, ODbL. Tiles: Protomaps basemap. Fonts: Noto Sans, OFL.
set -euo pipefail
build="${1:?usage: build-basemap.sh YYYYMMDD}"
root="$(cd "$(dirname "$0")/.." && pwd)"
out="$root/MapData"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

# Zoom 8 is enough: the map only shows where the boat is.
pmtiles extract "https://build.protomaps.com/$build.pmtiles" "$work/region.pmtiles" \
  --region="$root/basemap/region.geojson" --maxzoom=8 --download-threads=16
# The whole world, only for the overview before the first GPS fix.
pmtiles extract "https://build.protomaps.com/$build.pmtiles" "$work/world.pmtiles" --maxzoom=2

# Coast, cities and the names of seas and bays, in the languages of the app.
tile-join -f -pk -q -Z 3 -o "$work/base.mbtiles" -l earth -l places -l water \
  -j '{"water":["==","$type","Point"],"places":["==","kind","locality"]}' \
  -y kind -y name -y name:pt -y name:en -y name:es -y population_rank "$work/region.pmtiles"
tile-join -f -pk -q -o "$work/world.mbtiles" -l earth -y kind "$work/world.pmtiles"
# Small lakes would triple the size, so keep only the large ones.
tile-join -f -pk -q -Z 6 -z 6 -o "$work/water6.mbtiles" -l water -y kind "$work/region.pmtiles"
tippecanoe-decode "$work/water6.mbtiles" | python3 "$root/basemap/large_lakes.py" \
  | tippecanoe -f -q -P -Z 0 -z 8 -l lakes -o "$work/lakes.mbtiles"
tile-join -f -pk -q -o "$out/basemap.mbtiles" "$work/base.mbtiles" "$work/world.mbtiles" "$work/lakes.mbtiles"
# The names on the map, to be searched.
curl -sf -o "$work/index.json" https://sailweather-data.simplestcode.io/v1/index.json
python3 "$root/basemap/places.py" "$out/basemap.mbtiles" "$work/index.json"

for font in "Noto Sans Regular" "Noto Sans Medium"; do
  mkdir -p "$out/fonts/$font"
  for range in 0-255 256-511 8192-8447; do
    curl -sf -o "$out/fonts/$font/$range.pbf" "https://protomaps.github.io/basemaps-assets/fonts/${font// /%20}/$range.pbf"
  done
done
