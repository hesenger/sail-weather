"""Checks the text colors in Palette.swift against the panel and tile backgrounds (WCAG contrast ratio)."""
import pathlib
import re
import sys

source = (pathlib.Path(__file__).parent.parent / "App/Sources/Palette.swift").read_text()
colors = {m[0]: (m[1], m[2]) for m in re.findall(r"let (\w+) = color\(light: 0x(\w{6}), dark: 0x(\w{6})\)", source)}


def luminance(value):
    parts = [int(value[i:i + 2], 16) / 255 for i in (0, 2, 4)]
    r, g, b = [p / 12.92 if p <= 0.03928 else ((p + 0.055) / 1.055) ** 2.4 for p in parts]
    return 0.2126 * r + 0.7152 * g + 0.0722 * b


def ratio(a, b):
    high, low = sorted((luminance(a), luminance(b)), reverse=True)
    return (high + 0.05) / (low + 0.05)


failed = False
for mode, index in (("light", 0), ("dark", 1)):
    for name in ("text", "label", "action", "good", "warning", "error"):
        worst = min(ratio(colors[name][index], colors[b][index]) for b in ("panel", "tile"))
        ok = worst >= 7
        failed |= not ok
        print(f"{mode:5} {name:8} {worst:5.1f}:1 {'ok' if ok else 'LOW'}")
# Bold numbers on the wind and rain fields.
for mode, index in (("light", 0), ("dark", 1)):
    for name, number in (("windLight", "FFFFFF"), ("windModerate", "000000"), ("windStrong", "FFFFFF"),
                         ("rainLight", ("000000", "FFFFFF")[index]), ("rainModerate", "000000"), ("rainHeavy", "FFFFFF")):
        value = ratio(number, colors[name][index])
        failed |= value < 4.5
        print(f"{mode:5} {name:12} {value:5.1f}:1 {'ok' if value >= 4.5 else 'LOW'}")
sys.exit(failed)
