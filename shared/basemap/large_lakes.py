"""Keeps the large lakes of a decoded tile set (tippecanoe-decode), one GeoJSON feature per line."""
import json
import sys


def features(node):
    if node["type"] == "FeatureCollection":
        for child in node["features"]:
            yield from features(child)
    else:
        yield node


def size(ring):
    """Area in square degrees."""
    return abs(sum(x1 * y2 - x2 * y1 for (x1, y1), (x2, y2) in zip(ring, ring[1:]))) / 2


for feature in features(json.load(sys.stdin)):
    geometry = feature["geometry"]
    if "Polygon" not in geometry["type"] or feature["properties"].get("kind") not in ("lake", "water"):
        continue
    # A tile joins all its lakes in one shape, so each polygon is measured alone.
    for polygon in geometry["coordinates"] if geometry["type"] == "MultiPolygon" else [geometry["coordinates"]]:
        if size(polygon[0]) > 0.01:
            print(json.dumps({"type": "Feature", "properties": {}, "geometry": {"type": "Polygon", "coordinates": polygon}}))
