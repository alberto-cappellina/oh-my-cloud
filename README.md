<p align="center"><img src="docs/logo.svg" width="128" alt="Oh My Cloud! logo"></p>

<h1 align="center">Oh My Cloud!</h1>

<p align="center">A minimal, hyperlocal weather app for Android, built with Kotlin and Jetpack Compose.</p>

<p align="center">
  <img src="docs/1-now.png" width="200" alt="Current conditions and next 2 hours">
  <img src="docs/2-week.png" width="200" alt="Week forecast with day detail">
  <img src="docs/3-places.png" width="200" alt="Saved places">
  <img src="docs/4-night.png" width="200" alt="Night view">
</p>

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

## Weather data

The app works out of the box with [Open-Meteo](https://open-meteo.com/) (CC BY 4.0), no key needed.
City search always uses Open-Meteo.

Optionally, forecasts can come from [Pirate Weather](https://pirateweather.net/), with minute-by-minute
precipitation for the next hour. It needs your own free API key:

1. Sign up at [pirateweather.net](https://pirateweather.net/), log in and subscribe to the **Forecast API**
   (the free plan is enough for personal use). A new key can take up to 20 minutes to start working.
2. Copy `.env.example` to `.env` in the project root and paste your key:
   ```properties
   PIRATE_WEATHER_KEY=your-key-here
   ```
3. Build again (`./gradlew installDebug`). The screen footer shows which source is in use.

If the key is missing, invalid or out of quota, the app falls back to Open-Meteo.

> **Keep the key private.** `.env` is gitignored, but the key is compiled into the APK and can be
> extracted from it: build the app for yourself and don't share an APK that contains your key.

## License

[MIT](LICENSE)
