# Sail Weather for Android

Kotlin and Jetpack Compose, one module. Same behavior as the [iOS app](../ios): the screen reads only from the device, the network only feeds the database.

- `app/src/main/kotlin/.../core`: forecast, sync and database, no screens. The same rules and tests as `ios/SailCore`.
- `app/src/main/kotlin/.../ui`: screens and map.
- Map, font and license texts are copied from `shared/` and `ios/` by Gradle (`sharedAssets`), so they exist once in Git.

Android 8.0 (API 26) or newer. No Google Play Services.

## Build

Needs JDK 17 and the Android SDK (platform 37). Put `sdk.dir=<path of the SDK>` in `local.properties`, or set `ANDROID_HOME`.

```bash
./gradlew :app:assembleDebug
```

## Test

```bash
./gradlew :app:testDebugUnitTest              # logic, no device
LIVE=1 ./gradlew :app:testDebugUnitTest       # also reads the real server
./gradlew :app:connectedDebugAndroidTest      # screens, on an unlocked emulator
./gradlew :app:lintRelease
```

The debug app also accepts fake weather and position. The release has none of this code.

```bash
adb shell am start -S -n io.simplestcode.sailweather/.MainActivity \
  --es fakeWeather ok --es fakePosition -23.1,-44.25 --es databaseName test.sqlite
```

`fakeWeather`: `ok`, `offline`, `slow`, `dropMidway`, `invalid`, `stale`. `fakePosition`: `lat,lon` or `denied`. Also `appearance` (`light`, `dark`), `language` (`en`, `es`, `pt-BR`), `temperatureUnit` (`celsius`, `fahrenheit`) and `--ez resetDatabase true`.

## Sign and publish

```bash
export SAIL_KEYSTORE=<absolute path> SAIL_KEYSTORE_PASSWORD=... SAIL_KEY_ALIAS=... SAIL_KEY_PASSWORD=...
./gradlew :app:bundleRelease
```

The bundle goes to `app/build/outputs/bundle/release/app-release.aab`. Without the four variables it is built unsigned. Raise `versionCode` for each upload. Never put the keystore in this repository.
