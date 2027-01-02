# Forecast capture

Cuts coastal tiles of wind, gust, rain, wave and air temperature forecasts out of the open data
files published by [Open-Meteo](https://github.com/open-meteo/open-data)
(ECMWF IFS and WAM, 9 km). Covers Brazil, the United States and Europe.

    go run . -regions br,us,eu -hours 73 -out out
    python3 cmd/check/compare.py out 60   # compare with the Open-Meteo API

Only the needed byte ranges are downloaded. A run is written completely before
`index.json` points to it.

Tiles cover 2 x 2 degrees with a point every 0.1 degree, using the closest
model point. Waves over land are missing, never zero. Gust and rain describe
the hour before each time.

The scheduled job `../.github/workflows/forecast.yml` publishes to
`https://sailweather-data.simplestcode.io/v1/index.json` and
`v1/runs/<run>/<tile>.bin`, through the small upload gate in [`worker/`](../worker).

The format of the files is in [shared/forecast-format.md](../shared/forecast-format.md).

Weather data by Open-Meteo.com and ECMWF, CC BY 4.0. Code under GPL-2.0, as
`internal/om` includes the C sources of om-file-format.

## Measured rain

`rain.go` reads what the rain gauges of CEMADEN measured in the last hour in the Brazilian states with a
coast, and publishes `v1/rain.json`. It runs before the forecast, and a problem with it never stops the
forecast. `gauges.csv` has the place of each gauge; `go run ./cmd/gauges` refreshes it.

Source: monitoring network of CEMADEN/MCTI. They ask that every use names them.

`radar.go` does the same for the United States, with the rain of the last hour that the weather radars of NOAA
estimate (MRMS, open data, a new grid every 2 minutes). It needs the public index, which says which tiles
have a coast, and publishes one file for the Pacific, one for the Gulf and one for the Atlantic.

## History

After each run is published, `record.go` keeps what was forecast at a few places with an official
weather station (Angra dos Reis, Paraty and Marambaia, in Brazil): the values sent to the apps and the
wind of the other models. It goes to a private bucket, as `<run>.json`, and the apps never read it. It
will show how often the forecast is right.
