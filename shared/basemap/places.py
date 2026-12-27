"""Adds the table `place` to the offline map: the names on it, to be searched without internet.

Usage: python3 places.py basemap.mbtiles index.json
index.json is the public index of the forecast: only places with a forecast are kept.
"""
import json
import math
import sqlite3
import subprocess
import sys
import unicodedata

SPECIAL = str.maketrans({"ø": "o", "ß": "ss", "æ": "ae", "œ": "oe", "ł": "l", "đ": "d", "ð": "d", "þ": "th", "ı": "i", "’": "'"})


def fold(text):
    """Lower case without accents. The apps fold what is typed in the same way."""
    plain = unicodedata.normalize("NFD", text.lower())
    return "".join(c for c in plain if not unicodedata.combining(c)).translate(SPECIAL)


def points(feature):
    if feature["type"] == "FeatureCollection":
        for child in feature["features"]:
            yield from points(child)
    elif feature["geometry"]["type"] == "Point" and feature["properties"].get("name"):
        yield feature["properties"], *feature["geometry"]["coordinates"]


def main(path, index):
    covered = set(json.load(open(index))["tiles"])
    decoded = json.loads(subprocess.run(["tippecanoe-decode", "-Z8", "-z8", "-l", "places", "-l", "water", path],
                                        check=True, capture_output=True).stdout)
    places = {}
    for names, longitude, latitude in points(decoded):
        if f"{math.floor(latitude / 2) * 2:+03d}{math.floor(longitude / 2) * 2:+04d}" in covered:
            # The same point is repeated at the edge of neighbour tiles.
            places[names["name"], round(latitude, 2), round(longitude, 2)] = (names, latitude, longitude)
    with sqlite3.connect(path) as db:
        db.execute("DROP TABLE IF EXISTS place")
        # search has every name, each after a line break, so a match at the start of a name is easy to find.
        db.execute("""CREATE TABLE place (id INTEGER PRIMARY KEY, name TEXT NOT NULL, name_pt TEXT, name_en TEXT, name_es TEXT,
                      search TEXT NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL, rank INTEGER NOT NULL)""")
        for key in sorted(places):
            names, latitude, longitude = places[key]
            local = names["name"]
            # English is the fallback, as on the map. NULL means the same as the local name.
            other = [names.get(f"name:{language}") or names.get("name:en") for language in ("pt", "en", "es")]
            search = "".join("\n" + text for text in dict.fromkeys(fold(name) for name in [local, *other] if name))
            db.execute("INSERT INTO place (name, name_pt, name_en, name_es, search, latitude, longitude, rank) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                       (local, *(name if name != local else None for name in other), search,
                        round(latitude, 4), round(longitude, 4), names.get("population_rank") or 0))
        count = db.execute("SELECT COUNT(*) FROM place").fetchone()[0]
    db.close()
    print(count, "places")
    return count


if __name__ == "__main__":
    sys.exit(0 if main(*sys.argv[1:]) > 5000 else "too few places")
