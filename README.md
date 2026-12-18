# Oh My Cloud!

A minimal, hyperlocal weather app for Android, built with Kotlin and Jetpack Compose.

## Features

- Current conditions with a flat weather icon (sun or moon by time of day), feels-like, wind, humidity, UV, dew point, pressure, visibility and cloud cover
- Precipitation for the next 2 hours in 15-minute steps, with a plain-language summary
- **Rain alerts**: a notification 15–30 minutes before rain starts at the selected place
- Next 24 hours timeline with selectable metric (temperature, feels like, rain chance, wind, humidity, UV)
- 7-day forecast; tap a day for its summary, sunrise/sunset and hourly timeline
- Saved places, city search and current location
- Pull to refresh, auto refresh every 10 minutes
- Edge-to-edge, adaptive layouts for tablets and foldables (book and tabletop postures)
- English and Italian

## Build

Requires the Android SDK (compileSdk 36) and JDK 17.

```sh
./gradlew installDebug
```

Release builds are signed with a key described in a `keystore.properties` file at the project root (not committed):

```properties
storeFile=/path/to/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

## Data

Forecasts and geocoding by [Open-Meteo](https://open-meteo.com/) (CC BY 4.0). No API key needed.

## License

[MIT](LICENSE)
