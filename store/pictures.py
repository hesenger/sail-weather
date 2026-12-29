"""Puts a title above each captured picture and writes the sizes the App Store and Google Play accept.

Usage: python3 store/pictures.py [iphone|ipad|android ...]   (default: all)
Run after ios/tools/store-screenshots.sh and android/tools/store-screenshots.sh. Needs Google Chrome and ImageMagick.
"""
import base64
import pathlib
import subprocess
import sys
import tempfile
from concurrent.futures import ThreadPoolExecutor

root = pathlib.Path(__file__).resolve().parent
raw, out = root / "raw", root / "screenshots"
chrome = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
font = base64.b64encode((root.parent / "ios/App/Resources/Fonts/Archivo.ttf").read_bytes()).decode()

TITLES = {
    "light": {"en": "Wind at a glance", "es": "El viento, de un vistazo", "pt-BR": "O vento em um olhar"},
    "hours": {"en": "The next hours, hour by hour", "es": "Las próximas horas, una a una", "pt-BR": "As próximas horas, uma a uma"},
    "dark": {"en": "Dark at night, for your eyes", "es": "Oscura de noche, para tus ojos", "pt-BR": "Escuro à noite, para seus olhos"},
    "maps": {"en": "Beside your charts", "es": "Junto a tus cartas", "pt-BR": "Ao lado das suas cartas"},
    "offline": {"en": "Works offline", "es": "Funciona sin conexión", "pt-BR": "Funciona sem internet"},
}
ORDER = {"light": 1, "hours": 2, "dark": 3, "maps": 4, "offline": 5}
# Canvas, picture width, title size, and the other sizes made from it.
DEVICES = {
    "iphone": ((1260, 2736), 1050, 92, {"iphone-large": (1260, 2736), "iphone-medium": (1206, 2622)}),
    "ipad": ((2752, 2064), 2400, 104, {"ipad-13": (2752, 2064)}),
    "android": ((1080, 1920), 780, 76, {"android-phone": (1080, 1920)}),
}
CORNERS = {"iphone": "90px 90px", "ipad": "44px 44px", "android": "56px 56px"}


def render(device, language, shot):
    (width, height), picture, size, targets = DEVICES[device]
    dark = shot == "dark"
    image = base64.b64encode((raw / f"{device}-{language}-{shot}.png").read_bytes()).decode()
    html = f"""<meta charset=utf-8><style>
@font-face{{font-family:A;src:url(data:font/ttf;base64,{font});font-weight:100 900}}
*{{margin:0}}body{{width:{width}px;height:{height}px;overflow:hidden;background:{'#06121b' if dark else '#0033a0'};
display:flex;flex-direction:column;align-items:center}}
h1{{flex:1;display:flex;align-items:center;font:750 {size}px/1.12 A;color:#fff;text-align:center;padding:0 80px;text-wrap:balance}}
img{{width:{picture}px;display:block;border-radius:{CORNERS[device]} 0 0}}</style>
<h1>{TITLES[shot][language]}</h1><img src="data:image/png;base64,{image}">"""
    with tempfile.TemporaryDirectory() as work:
        page, shotfile = pathlib.Path(work, "p.html"), pathlib.Path(work, "p.png")
        page.write_text(html)
        command = [chrome, "--headless=new", "--hide-scrollbars", "--force-device-scale-factor=1", f"--user-data-dir={work}/profile",
                   f"--window-size={width},{height}", f"--screenshot={shotfile}", page.as_uri()]
        for attempt in range(3):  # Chrome sometimes stops when the machine is busy.
            if subprocess.run(command, capture_output=True, timeout=60).returncode == 0 and shotfile.exists():
                break
        else:
            sys.exit(f"Chrome failed: {device} {language} {shot}")
        for name, (w, h) in targets.items():
            target = out / language / name / f"{ORDER[shot]}-{shot}.png"
            target.parent.mkdir(parents=True, exist_ok=True)
            subprocess.run(["magick", shotfile, "-resize", f"{w}x{h}!", "-alpha", "off", target], check=True)


devices = sys.argv[1:] or list(DEVICES)
jobs = [(d, l, s) for d in devices for s in TITLES for l in TITLES[s] if (raw / f"{d}-{l}-{s}.png").exists()]
for old in (picture for d in devices for name in DEVICES[d][3] for picture in out.glob(f"*/{name}/*.png")):
    old.unlink()
with ThreadPoolExecutor(4) as pool:
    list(pool.map(lambda job: render(*job), jobs))
print(len(jobs), "pictures")
