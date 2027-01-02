# Sail Weather

Is this weekend good for sailing? Wind, rain, waves and temperature around your boat, on iPhone, iPad and Android. Free, no ads, no account, and nothing about you is collected.

[Site](https://simplestcode.io/sail-weather/) · [Privacy](https://simplestcode.io/sail-weather/privacy/) · [App Store](https://apps.apple.com/app/id6852300001) · [Google Play](https://play.google.com/store/apps/details?id=io.simplestcode.sailweather)

<p>
  <img src="store/screenshots/en/iphone-medium/1-light.png" width="240" alt="Wind and gust now, with the boat on the map">
  <img src="store/screenshots/en/iphone-medium/2-hours.png" width="240" alt="The next hours, hour by hour">
  <img src="store/screenshots/en/iphone-medium/3-dark.png" width="240" alt="Dark mode">
</p>

Some of the best weather models in the world are open data. They are just not easy to read. This project is a simple way to reach them.

## Architecture

There is no application server and no server database. A scheduled job turns the open data into small static files, and the app downloads the ones it needs.

```mermaid
flowchart LR
  A["ECMWF models<br/>open data by Open-Meteo<br/>(AWS)"] -->|only the bytes needed| B["data/<br/>Go program<br/>(GitHub Actions)"]
  F["Rain gauges in Brazil (CEMADEN),<br/>radars in the United States (NOAA)"] -->|rain in the last hour| B
  B -->|write| C["worker/<br/>clock and upload gate<br/>(Cloudflare Worker)"]
  C -.->|starts, every 10 minutes| B
  C --> D[("Public files<br/>(Cloudflare R2)")]
  D -->|read| E["ios/<br/>app + SQLite<br/>+ offline map"]
```

1. **Capture.** ECMWF runs its models four times a day. Every 10 minutes, the Worker starts a Go program on GitHub Actions, which looks for a new run. It reads only the parts it needs of the global files and cuts the coasts of Brazil, the United States and Europe into regions of 2 by 2 degrees: 417 regions, 43 MB per run, in under a minute. Each time, it also reads the rain measured in the last hour by the gauges of the Brazilian coast and by the weather radars of the United States.
2. **Publish.** The same tiny Worker, the only one that can write, stores the files in R2. `index.json` is written last, so a run is visible only when it is complete. Old runs are deleted after 4 days. What was forecast at three places is kept in a private bucket, to be compared with the measurements.
3. **Read.** The app checks `index.json`, downloads the 4 regions around the boat (about 350 KB per run) and replaces the saved forecast in one transaction.
4. **Show.** The screen reads only from the device: forecast in SQLite, map inside the app. It opens at once, with or without internet, and always shows how old the forecast is.

The server never learns the position of the boat, only which regions were asked for.

## Running on free services

| Service | What it does | Free limit | Used |
|---|---|---|---|
| Open-Meteo open data on AWS | Source of the forecast | Public | Reads each run once |
| GitHub Actions | Runs the capture | Free for public repositories | Less than 1 minute per check |
| Cloudflare Workers | Starts the capture and receives the files | 100,000 requests a day | About 2,400 a day |
| Cloudflare R2 storage | Keeps 4 days of runs | 10 GB | About 0.6 GB |
| Cloudflare R2 writes | | 1 million a month | About 70,000 |
| Cloudflare R2 reads | Serves the app | 10 million a month | 1 per check, and the files that are not in the cache. Traffic is free |

Free does not mean slow or fragile here:

- **Fast.** The files are static and served by the global network of Cloudflare, from a location near the user. A forecast file already in the cache of that location arrives in under 0.1 s (measured in Brazil), without touching R2.
- **Available.** There is no server of ours to crash, restart or scale. Reading the forecast depends only on Cloudflare, the same network behind a large part of the web. The free plan has no contractual guarantee, so the app does not depend on it to open.
- **Safe to fail.** If the capture stops or there is no internet, the app keeps working with the last forecast and says how old it is.

The number of users changes only the last line. What does cost money is the domain and the Apple Developer Program.

## Folders

| Folder | Content |
|---|---|
| [`ios/`](ios) | iPhone and iPad app: SwiftUI, GRDB and MapLibre. The logic is in the `SailCore` package |
| [`android/`](android) | Android app: Kotlin, Jetpack Compose and MapLibre |
| [`data/`](data) | Go program that captures and cuts the forecast |
| [`worker/`](worker) | Cloudflare Worker that starts the capture and receives the files |
| [`shared/`](shared) | [Format of the forecast files](shared/forecast-format.md), offline map and test files, for any app |
| [`store/`](store) | Texts and pictures of the App Store and Google Play |

## Running

```bash
# App logic, on a Mac
cd ios/SailCore && swift test

# App: open ios/SailWeather.xcodeproj in Xcode 27 and run it on a simulator.
# On a device, first put DEVELOPMENT_TEAM = <your team> in ios/Local.xcconfig.

# Capture, without publishing anything (needs Go and a C compiler)
cd data && go run . -regions br -hours 24 -out out
```

## Use the data

The files are public, with no key and no sign-up. Start at [index.json](https://sailweather-data.simplestcode.io/v1/index.json) and read the [format](shared/forecast-format.md). Credit Open-Meteo and ECMWF for the forecast, CEMADEN for the rain in Brazil and NOAA for the rain in the United States.

## Limits

A forecast is an estimate. The models have one point about every 9 km and do not see small bays or local gusts. Do not use this project as the only source for safety decisions.

## License

[MIT](LICENSE), except for `data/`, which is [GPL-2.0](data/LICENSE). The name and the icon are not included. Everything used from others is in [LICENSES.md](LICENSES.md).
