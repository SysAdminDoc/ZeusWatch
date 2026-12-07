<p align="center">
  <img src="icon.png" width="152" alt="ZeusWatch radar and lightning logo">
</p>

<h1 align="center">ZeusWatch</h1>

<p align="center"><strong>Weather, with a second opinion.</strong></p>

<p align="center">Compare forecast models side by side and decide which weather sources you trust.</p>

![Version](https://img.shields.io/badge/version-1.30.0-1677FF)
![License](https://img.shields.io/badge/license-LGPL--3.0-2EA44F)
![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-3DDC84?logo=android&logoColor=white)
![Wear OS](https://img.shields.io/badge/Wear%20OS-companion-00BFA5?logo=wearos&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4.21-7F52FF?logo=kotlin&logoColor=white)

<p align="center">
  <a href="https://ko-fi.com/X8K126YVER">
    <img height="42" src="https://storage.ko-fi.com/cdn/kofi2.png?v=3" alt="Buy me a coffee on Ko-fi" />
  </a>
</p>

<p align="center">
  <sub><em>If ZeusWatch helps you make sense of the forecast, a coffee helps me keep its weather sources and app current.</em></sub>
</p>

[![ZeusWatch Today and Compare screens](docs/screenshots/zeuswatch-hero.png)](docs/screenshots/zeuswatch-hero.png)

Most weather apps turn uncertain model data into one confident answer. ZeusWatch shows you where that answer came from. Put two places or two providers side by side to see where the models disagree, then pick the sources you trust. The core app works without an account or an API key, and there's no subscription.

**[Download ZeusWatch](https://github.com/SysAdminDoc/ZeusWatch/releases/latest)** · [See the product](#product-tour) · [Build it](#build-from-source) · [Read the privacy policy](#privacy)

## Why ZeusWatch

| Feature | What it does |
|---|---|
| **Forecast comparison** | Puts two locations side by side and shows how Open-Meteo, ECMWF AIFS, MET Norway and your other sources agree. |
| **Source visibility** | Lets you choose forecast, radar and alert providers. Provider health and redacted diagnostics explain missing or stale data. |
| **A dense dashboard** | 37 weather cards you can reorder, 72 hourly points and a 16-day outlook, all on a few screens. |
| **Private core use** | No ads and no analytics. Forecasts work without an account, and cached data stays available offline. |

It's meant for people who want more than one temperature tile. Travel planning, outdoor work, photography and storm watching all fit, and so does anyone who already checks two weather apps.

## Product tour

| Today | Compare | Radar |
|:---:|:---:|:---:|
| [![Today screen with current conditions, hourly weather, and detailed cards](docs/screenshots/phone-home.png)](docs/screenshots/phone-home.png) | [![Compare screen showing two locations and three forecast models](docs/screenshots/phone-compare.png)](docs/screenshots/phone-compare.png) | [![Radar screen centered on the current location](docs/screenshots/phone-radar.png)](docs/screenshots/phone-radar.png) |

| Hourly | Daily | Settings |
|:---:|:---:|:---:|
| [![Hourly screen with a temperature graph and 72-hour table](docs/screenshots/phone-hourly.png)](docs/screenshots/phone-hourly.png) | [![Daily screen with a compact 16-day forecast](docs/screenshots/phone-daily.png)](docs/screenshots/phone-daily.png) | [![Settings screen with appearance and weather controls](docs/screenshots/phone-settings.png)](docs/screenshots/phone-settings.png) |

| First run | Live warning |
|:---:|:---:|
| [![First-run screen for choosing location behavior](docs/screenshots/phone-onboarding.png)](docs/screenshots/phone-onboarding.png) | [![Today screen showing a live flash flood warning and heavy showers](docs/screenshots/phone-warning.png)](docs/screenshots/phone-warning.png) |

Setup asks about location and units first, then how dense you want the dashboard. There's no account to create.

The screenshots come from a signed release build running on live weather data.

## What makes it different

### Check model agreement

Compare shows two places at once and names the model behind each forecast. The provider agreement card looks at the next 24 hours and flags real differences in temperature or rain risk. Confidence bands can come from ICON, Google WeatherNext 2 or ECMWF AIFS-ENS.

### Read the forecast quickly

- Today puts current conditions, short-range changes, warnings and your chosen cards on one screen.
- Hourly covers up to 72 hours with a chart, rain probability, wind and compact rows.
- Daily keeps all 16 days in one compact table.
- Colors follow the weather, and the plain dark theme is still there if you'd rather have it.

### Choose the source

You pick forecast, air quality, radar and alert sources separately, and each saved location can keep its own choices. When a regional service is down, ZeusWatch falls back to another one. The provider health panel logs what happened without exposing coordinates, URLs or keys.

### Keep the dashboard yours

You can show, hide and reorder all 37 home cards, and set your own units, alert thresholds, icon style, theme and providers. A settings export carries those choices to another device.

## Download

Most current Android phones should use the standard `arm64-v8a` APK.

| Package | Use it for |
|---|---|
| [`ZeusWatch-v1.30.0-standard-arm64-v8a.apk`](https://github.com/SysAdminDoc/ZeusWatch/releases/latest/download/ZeusWatch-v1.30.0-standard-arm64-v8a.apk) | Current Android phones with Google Play Services |
| `ZeusWatch-v1.30.0-standard-armeabi-v7a.apk` | Older 32-bit Android phones |
| `ZeusWatch-v1.30.0-standard-universal.apk` | One standard APK for either phone architecture |
| [`ZeusWatch-v1.30.0-freenet-arm64-v8a.apk`](https://github.com/SysAdminDoc/ZeusWatch/releases/latest/download/ZeusWatch-v1.30.0-freenet-arm64-v8a.apk) | Current phones without proprietary Google dependencies |
| `ZeusWatch-v1.30.0-freenet-armeabi-v7a.apk` | Older 32-bit phones without Google dependencies |
| `ZeusWatch-v1.30.0-freenet-universal.apk` | One Google-free APK for either phone architecture |
| [`ZeusWatch-v1.30.0-wear.apk`](https://github.com/SysAdminDoc/ZeusWatch/releases/latest/download/ZeusWatch-v1.30.0-wear.apk) | Wear OS companion |

Every release has all seven signed APKs, `SHA256SUMS.txt`, provenance data and the open-source notices. You'll find the whole set on the [latest release page](https://github.com/SysAdminDoc/ZeusWatch/releases/latest).

For Obtainium, use one of these filters:

```text
^ZeusWatch-v[0-9.]+-standard-arm64-v8a\.apk$
^ZeusWatch-v[0-9.]+-freenet-arm64-v8a\.apk$
^ZeusWatch-v[0-9.]+-wear\.apk$
```

### Verify a download

Release signing certificate SHA-256:

```text
FB:03:10:AA:52:0F:6C:C6:EB:DA:04:61:71:9E:A9:22:40:EA:2B:4A:A1:D0:15:79:A9:D1:8A:F5:A9:5F:A7:CD
```

Check hashes and signatures before installing:

```bash
sha256sum -c SHA256SUMS.txt
apksigner verify --verbose --print-certs ZeusWatch-v1.30.0-standard-arm64-v8a.apk
apksigner verify --verbose --print-certs ZeusWatch-v1.30.0-freenet-arm64-v8a.apk
apksigner verify --verbose --print-certs ZeusWatch-v1.30.0-wear.apk
```

The provenance file records the source commit, toolchain versions, APK hashes, certificate fingerprint and the verification commands used for that release.

## Forecasts, maps, and alerts

### Forecast sources

| Source | Coverage |
|---|---|
| **Open-Meteo and its model catalog** | Global forecasts, ensembles, history, air quality, pollen, and short-range rain data |
| **MET Norway** | Global forecast option |
| **Environment Canada** | Canadian forecasts and warnings |
| **Finnish Meteorological Institute** | HARMONIE forecasts for Finland and nearby regions |
| **GeoSphere Austria** | INCA nowcasts for Austria and the Alpine region |
| **Bright Sky** | DWD-based German forecasts |
| **OpenWeatherMap and Pirate Weather** | Optional key-based fallback sources |

Alerts come from NWS, MeteoAlarm, JMA, Environment Canada, Hong Kong Observatory, BMKG and WMO SWIC. ZeusWatch picks one by country, or you can choose it yourself. For mainland France and Corsica, Météo-France Vigilance gives warnings by department when you pick it under Settings > Data Sources.

### Radar choices

- **Windy Radar** is the default interactive global view.
- **LibreWXR Native** adds high-resolution FOSS playback, nowcast tiles, lightning and overlays.
- **RainViewer Native** plays back past radar on the native MapLibre map.
- **NWS Radar (US)** opens the official NOAA/NWS regional radar.
- **NWS Radar Lite (US)** keeps the official view usable on slower connections.

Lightning data from Blitzortung is informational and not for protection of life or property. Strikes can show up late, and some are missing or inaccurate. Always follow official warnings and local emergency guidance.

### Alerts and planning

ZeusWatch handles severe weather warnings, your own threshold rules, driving hazards, pollen thresholds and weather-related health cues. A route planner samples weather along a straight-line corridor or an imported GPX track. Its timing is an estimate and isn't meant for navigation.

## Phone, watch, and widgets

The Wear OS companion shows current conditions, hourly and daily forecasts, warnings, a tile and complications. The watch reads the phone's cached data first and fetches its own forecast when the phone isn't reachable.

### Widgets (Jetpack Glance)

| Widget | Size | What it shows |
|---|---:|---|
| **Small** | 2x1 | Temperature, icon, location, and high or low |
| **Medium** | 3x2 | Current conditions and a three-day forecast |
| **Large** | 4x3 | Current conditions, hourly weather, and five daily rows |
| **Forecast Strip** | 4x1 | Current temperature and the next five hourly points |
| **Saved Cities** | 4x3 | Conditions across saved locations |
| **Temperature** | 1x1 | Temperature and weather icon |
| **Compact** | 2x1 | Temperature, icon, and daily high or low |
| **Daily Forecast** | 4x2 | A seven-day outlook |

The app also has a live weather wallpaper, Smartspacer data, Gadgetbridge broadcasts and shareable weather cards.

---

## Privacy

ZeusWatch has no ads and no analytics SDK. Core forecasts need no account. Location access is requested only when you choose current-location weather, and the app uses foreground-only location. Saved places and forecast caches stay on the device.

The optional features work like this:

- Community weather reports use anonymous Firebase Authentication and send the report content you submit.
- API keys for optional providers are encrypted on the device with Tink AEAD.
- Exported provider diagnostics leave out coordinates, URLs and keys.
- The `freenet` flavor removes Firebase and Google Play Services dependencies.

## Integrations and data access

- `zeuswatch://` deep links open locations, radar, settings and weather views.
- A read-only `content://com.sysadmindoc.nimbus.provider.weather/` provider shares cached data with tools such as Tasker and KWGT once the caller has the required permission.
- Settings can be exported and imported without the provider API keys.
- Share targets can send a formatted forecast or a rendered weather image.

## Architecture

| Area | Implementation |
|---|---|
| Interface | Jetpack Compose with Material 3 and weather-adaptive themes |
| Networking | Retrofit, OkHttp, Kotlin serialization, and Open-Meteo FlatBuffers support |
| Storage | Room Database (v5), DataStore, encrypted API-key storage, and provider-aware caches |
| Maps | MapLibre native radar plus provider WebViews where required |
| Background work | WorkManager for forecasts, widgets, warnings, and companion sync |
| Companion surfaces | Glance widgets, Wear OS tiles and complications, Smartspacer, and Gadgetbridge |
| Brand archive | Approved master and twelve original logo directions under `assets/brand` |

**Stack:** Gradle 9.9.1, Android Gradle Plugin 9.5.1, Kotlin 2.4.21, Jetpack Compose 2026.12.00, Hilt 2.60.1, Retrofit 3.0.0, OkHttp 5.5.1, Room 2.8.5, DataStore 1.3.0, MapLibre 13.7.1, Glance 1.2.0, WorkManager 2.12.0, Lottie 6.7.1, Coil 3.6.3, Firebase Firestore 34.18.0.

## Build from source

Requirements:

- Android Studio with Android Gradle Plugin 9.5 support
- JDK 17 or newer
- Android SDK Platform 37.2

Build a debug APK:

```bash
git clone https://github.com/SysAdminDoc/ZeusWatch.git
cd ZeusWatch
./gradlew assembleStandardDebug
```

Run the complete local check set:

```bash
./gradlew localQualityGate
```

To build signed release packages, add `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD` for your keystore to `local.properties`, then run:

```bash
./gradlew clean assembleStandardRelease assembleFreenetRelease :wear:assembleRelease
python tools/stage_release_assets.py
```

## Contributing

Issues and focused pull requests are welcome. Please run `./gradlew localQualityGate` before sending a change. Provider behavior and safety wording should be backed by the upstream service's documentation.

## License and attribution

ZeusWatch is licensed under [LGPL-3.0](LICENSE).

Forecast and map data remain subject to their providers' terms. Major sources include Open-Meteo, MET Norway, Environment Canada, DWD through Bright Sky, RainViewer, Windy, NOAA/NWS, MeteoAlarm, JMA, Météo-France, and Blitzortung. The French department outlines come from IGN's ADMIN EXPRESS under Licence Ouverte 2.0. The native maps draw on OpenFreeMap basemaps (OpenMapTiles schema, OpenStreetMap data), with VersaTiles as the backup. Weather icons use Meteocons by Bas Milius under the MIT License.
