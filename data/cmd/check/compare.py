#!/usr/bin/env python3
"""Compare tiles with the Open-Meteo API at random points. Usage: compare.py OUT_FOLDER [points]"""
import gzip, json, math, random, struct, sys, urllib.error, urllib.request
from datetime import datetime, timezone
from pathlib import Path

out = Path(sys.argv[1]); count = int(sys.argv[2]) if len(sys.argv) > 2 else 30
index = json.loads((out / "index.json").read_text())
run = datetime.fromisoformat(index["run"].replace("Z", "+00:00"))
folder = out / run.strftime("%Y%m%dT%H%MZ")
SCALE = [10, 10, 10, 10, 50, 1, 10]
random.seed(7)

def load(name):
    b = gzip.decompress((folder / f"{name}.bin").read_bytes())
    magic, t, s, w, side, hours, nv, _ = struct.unpack_from("<4sqhhHHHH", b)
    assert magic == b"SWD1" and t == int(run.timestamp())
    n = side * side; values = []; p = struct.calcsize("<4sqhhHHHH")
    for v in range(nv):
        lo, hi = b[p:p + n * hours], b[p + n * hours:p + 2 * n * hours]; p += 2 * n * hours
        prev = [0] * n; rows = []
        for h in range(hours):
            for i in range(n):
                prev[i] = (prev[i] + lo[h * n + i] + 256 * hi[h * n + i]) & 0xFFFF
            rows.append([None if x == 0x8000 else (x - 65536 if x > 32767 else x) / SCALE[v] for x in prev])
        values.append(rows)
    assert p == len(b)
    return s, w, side, hours, values

def api(host, path, points, model, names, hours):
    end = datetime.fromtimestamp(run.timestamp() + 3600 * (hours - 1), timezone.utc)
    q = (f"https://{host}.open-meteo.com/v1/{path}?latitude={','.join(f'{a:.4f}' for a, _ in points)}"
         f"&longitude={','.join(f'{b:.4f}' for _, b in points)}&models={model}&hourly={','.join(names)}"
         f"&elevation={','.join(['nan'] * len(points))}"  # the files have the value of the model, not corrected by altitude
         f"&wind_speed_unit=ms&cell_selection=nearest&timeformat=unixtime"
         f"&start_hour={run:%Y-%m-%dT%H:%M}&end_hour={end:%Y-%m-%dT%H:%M}")
    try:
        r = json.load(urllib.request.urlopen(q, timeout=40))
    except urllib.error.HTTPError as e:
        reason = e.read().decode()
        if "No data is available" in reason: return None
        sys.exit(f"{host}: {e.code} {reason[:300]}")
    r = r if isinstance(r, list) else [r]
    for x in r: x["hourly"]["at"] = (x["latitude"], x["longitude"])
    return [x["hourly"] for x in r]

for host, model in (("api", "ecmwf_ifs"), ("marine-api", "ecmwf_wam")):
    m = json.load(urllib.request.urlopen(f"https://{host}.open-meteo.com/data/{model}/static/meta.json", timeout=20))
    print(model, "API run", datetime.fromtimestamp(m["last_run_initialisation_time"], timezone.utc), "| files", run)

picks = []
for name in random.sample(index["tiles"], min(count, len(index["tiles"]))):
    s, w, side, hours, v = load(name)
    y, x = random.randrange(side), random.randrange(side)
    v += load(name + "-air")[4]
    picks.append((s + y / 10, w + x / 10, [[v[k][h][y * side + x] for h in range(hours)] for k in range(8)]))
pts = [(a, b) for a, b, _ in picks]
wind = api("api", "forecast", pts, "ecmwf_ifs", ["wind_speed_10m", "wind_direction_10m", "wind_gusts_10m", "precipitation", "temperature_2m"], hours)
NAMES = ["wave_height", "wave_direction", "wave_period"]
sea = [i for i, (_, _, t) in enumerate(picks) if t[4][0] is not None]
land = [i for i in range(len(picks)) if i not in sea]
got = api("marine-api", "marine", [pts[i] for i in sea], "ecmwf_wam", NAMES, hours)
if got is None: sys.exit("the API has no waves at a point where the tiles do")
empty = {n: [None] * hours for n in NAMES}
wave = [empty] * len(picks)
for i, w in zip(sea, got): wave[i] = w
checked = land[:5]
wrong = [pts[i] for i in checked if api("marine-api", "marine", [pts[i]], "ecmwf_wam", NAMES, hours) is not None]
print(f"{len(sea)} sea points, {len(land)} land points; {len(checked)} land points checked, API disagrees at {wrong}")
errors = {k: [] for k in ("u", "v", "gust", "rain", "wave", "wave dir", "period", "temp")}; mismatch = 0
for (a, b, t), wi, wa in zip(picks, wind, wave):
    for h in range(hours):
        sp, d = wi["wind_speed_10m"][h], wi["wind_direction_10m"][h]
        u = None if sp is None else -sp * math.sin(math.radians(d)); vv = None if sp is None else -sp * math.cos(math.radians(d))
        ref = [u, vv, wi["wind_gusts_10m"][h], wi["precipitation"][h], wa["wave_height"][h], wa["wave_direction"][h], wa["wave_period"][h], wi["temperature_2m"][h]]
        for k, (key, r) in enumerate(zip(errors, ref)):
            x = t[k][h]
            if h == 0 and k in (2, 3): continue
            if (x is None) != (r is None): mismatch += 1; continue
            if x is None: continue
            e = abs(x - r); errors[key].append(min(e, 360 - e) if key == "wave dir" else e)
def nearest(lat, lon):
    dy = 180 / 2560.5; y0 = int(1279 - (lat - dy / 2) / dy); found = []
    for y in (y0, y0 + 1):
        n = 20 + 4 * (y if y < 1280 else 2559 - y)
        p = (1279 - y) * dy + dy / 2, round(lon / 360 * n) * 360 / n
        found.append(((p[0] - lat) ** 2 + (p[1] - lon) ** 2, p))
    return min(found)[1]
for (a, b, t), wi in zip(picks, wind):
    n = nearest(a, b); q = wi["at"]
    worst = max(abs(t[2][h] - wi["wind_gusts_10m"][h]) for h in range(1, hours))
    if worst > 0.11 or abs(n[0] - q[0]) + abs(n[1] - q[1]) > 0.01:
        print(f"point {a:.1f},{b:.1f} tile uses {n[0]:.4f},{n[1]:.4f} API uses {q[0]:.4f},{q[1]:.4f} gust difference {worst:.1f}")
for k, e in errors.items():
    e.sort(); print(f"{k:9} n={len(e):4} median={e[len(e)//2]:.3f} p95={e[int(len(e)*.95)]:.3f} max={e[-1]:.3f}" if e else f"{k} empty")
print("present in only one source:", mismatch)
