"""Checks the limits of the texts in store/texts/, which mirror App Store Connect. Usage: python3 store/metadata.py"""
import pathlib

LIMITS = {"name": 30, "subtitle": 30, "promotional_text": 170, "description": 4000, "keywords": 100}

for folder in sorted((pathlib.Path(__file__).parent / "texts").iterdir()):
    for field, limit in LIMITS.items():
        text = (folder / f"{field}.txt").read_text().strip()
        assert 0 < len(text) <= limit, f"{folder.name} {field}: {len(text)}/{limit}"
        print(folder.name, field, f"{len(text)}/{limit}")
