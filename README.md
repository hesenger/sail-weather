# sail-weather-data

Cuts coastal tiles of wind, gust, rain and wave forecasts out of the open data
files published by [Open-Meteo](https://github.com/open-meteo/open-data)
(ECMWF IFS and WAM, 9 km). Covers Brazil, the United States and Europe.

    go run . -regions br,us,eu -hours 73 -out out
    python3 cmd/check/compare.py out 60   # compare with the Open-Meteo API

Only the needed byte ranges are downloaded. A run is written completely before
`index.json` points to it.

Tiles cover 2 x 2 degrees with a point every 0.1 degree, using the closest
model point. Waves over land are missing, never zero. Gust and rain describe
the hour before each time.

The scheduled job `.github/workflows/forecast.yml` publishes to
`https://sailweather-data.simplestcode.io/v1/index.json` and
`v1/runs/<run>/<tile>.bin`, through the small upload gate in `worker/`.

## Reading the data

Anyone may read the files. Runs are deleted after 4 days, so start from
`index.json`: `run` is the time the model started, `tiles` the names available.
A tile is named by its south and west corner, for example
`v1/runs/20261225T1800Z/-24-046.bin`.

A tile is a gzip file, little endian:

| Bytes | Content |
|---|---|
| 0-3 | `SWD1` |
| 4-11 | run, Unix seconds (int64) |
| 12-15 | south, west in degrees (2 x int16) |
| 16-21 | points per side, hours, variables (3 x uint16) |
| 22-23 | zero |
| 24- | the variables, one after the other |

Each variable has `hours x side x side` int16 values, ordered by hour, then row
from south to north, then column from west to east. Each value is stored as the
difference from the same point one hour before (modulo 65536; the first hour
from zero). All low bytes come first, then all high bytes. After adding up,
-32768 means missing.

| Variable | Divide by | Unit |
|---|---|---|
| wind u, wind v (10 m) | 10 | m/s |
| gust | 10 | m/s |
| rain | 10 | mm |
| wave height | 50 | m |
| wave direction | 1 | degrees |
| wave period | 10 | s |

Weather data by Open-Meteo.com and ECMWF, CC BY 4.0. Code under GPL-2.0, as
`internal/om` includes the C sources of om-file-format.
