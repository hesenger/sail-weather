# Licenses

## This project

| Part | License |
|---|---|
| Everything not listed below | [MIT](LICENSE) |
| `data/` (forecast capture) | [GPL-2.0](data/LICENSE), because it includes the C sources of om-file-format |
| The names "Sail Weather by simplestcode", "Vela e Tempo by simplestcode" and "Vela y Tiempo by simplestcode", the app icon (`AppIcon`) and the pictures in `store/` | All rights reserved. Use your own name and icon in a copy of the app |

The apps contain no code from `data/`: they only download the files it publishes.

## From others

| What | Where | License |
|---|---|---|
| Forecast: [ECMWF](https://www.ecmwf.int) through the open data of [Open-Meteo](https://open-meteo.com), cut into regions | Published files, `shared/fixtures` | [CC BY 4.0](ios/App/Resources/Licenses/License-Forecast-CC-BY.txt) |
| Rain measured in Brazil: monitoring network of [CEMADEN/MCTI](https://www.gov.br/cemaden) | Published file `v1/rain.json`, `data/gauges.csv` | [Free to use with credit to the source](http://www2.cemaden.gov.br/pluviometros-automatico/) |
| Rain in the United States, averaged from the radar data of [NOAA MRMS](https://registry.opendata.aws/noaa-mrms-pds/) | Published files `v1/rain-us-*.json` | [Open data, free to use; NOAA asks for credit](https://registry.opendata.aws/noaa-mrms-pds/) |
| Map data: (c) [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors, reduced to coast, large lakes and names | `shared/MapData/basemap.mbtiles`, `shared/basemap` | [ODbL 1.0](ios/App/Resources/Licenses/License-OpenStreetMap-ODbL.txt), also for the reduced file |
| [Protomaps](https://github.com/protomaps/basemaps) tiles, source of the map | `shared/MapData/basemap.mbtiles` | [BSD-3-Clause](ios/App/Resources/Licenses/License-Protomaps.txt) |
| [om-file-format](https://github.com/open-meteo/om-file-format) | `data/internal/om` | [GPL-2.0](data/LICENSE) |
| [MapLibre Native](https://github.com/maplibre/maplibre-native) | Dependency of the iOS app | [BSD-2-Clause and the software it includes](ios/App/Resources/Licenses/License-MapLibre.txt) |
| [GRDB.swift](https://github.com/groue/GRDB.swift) | Dependency of the iOS app | [MIT](ios/App/Resources/Licenses/License-GRDB.txt) |
| [MapLibre Native Android](https://github.com/maplibre/maplibre-native) and its gestures library | Dependency of the Android app | [BSD-2-Clause and the software it includes](android/app/src/main/assets/licenses/License-MapLibre-Android.txt) |
| AndroidX (Compose, Activity, Core, WorkManager and what they need), Kotlin, coroutines and serialization, OkHttp, Okio, Gson, Timber, Guava ListenableFuture, JetBrains annotations, JSpecify | Dependencies of the Android app | [Apache-2.0](android/app/src/main/assets/licenses/License-Apache.txt) |
| [Archivo](https://github.com/Omnibus-Type/Archivo) font | `ios/App/Resources/Fonts`, used by both apps | [OFL 1.1](ios/App/Resources/Licenses/License-Archivo.txt) |
| [Noto Sans](https://github.com/notofonts) font | `shared/MapData/fonts` | [OFL 1.1](ios/App/Resources/Licenses/License-NotoSans.txt) |
| [Phosphor Icons](https://phosphoricons.com) | `ios/App/Resources/Assets.xcassets`, `android/app/src/main/res/drawable` | [MIT](ios/App/Resources/Licenses/License-Phosphor.txt) |

The Gradle wrapper in `android/gradle/wrapper` is Apache-2.0 and is not part of the app.

The apps show the same texts in Settings and details > Licenses.
