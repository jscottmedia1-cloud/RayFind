# RayFind

RayFind is an Android app for logging what the cellular network around you looks like and spotting readings that seem out of place. As you move around, it records GPS position together with the serving cell's details, then gives a rough estimate of where the cell is transmitting from. You can compare that estimate with known tower locations.

> **Project status: community project, looking for maintainers.**
> RayFind isn't on Google Play. It's published here so anyone can build it, install it on their own phone, and improve it. Pull requests, forks and new maintainers are all welcome. See [Ideas for contributors](#ideas-for-contributors).

## What it does

- Records **waypoints**: your GPS position plus the serving cell's details (Cell ID, PCI, TAC, EARFCN/band, MCC/MNC, operator, RSRP signal strength). Save them manually, or turn on auto-save every 30 s.
- Draws a **signal ring** around each waypoint. The ring's radius is a distance guess based on signal strength.
- **Transmitter position estimate:** select 3–4 waypoints from the same cell and tap *Calculate*. The app fits the rings with weighted least squares (`Trilateration.kt`). The result is **rough**: signal strength gives only a loose distance, so expect errors of a few hundred metres. If the waypoints are in a line (for example along one road), a purple pin shows the mirror position on the other side. Add a waypoint off the line to tell them apart.
- **Optional upload** to a RayFind server, so data can be shown on a shared map (see [Server](#server-optional)):
  - Waypoints are sent **with no ID and no timestamp**.
  - A calculated tower is sent with your **HashKey**, a random 12-character key the app makes on first run. Use it on the website to see or delete your own towers. Treat it like a password.
- **Clear all data** deletes everything stored on the phone.

## Responsible use

RayFind reports **cellular anomalies**: readings that don't match what you'd expect. An anomaly is **not** confirmation of an IMSI-catcher or any other device, and the app can't identify who operates a transmitter. Position estimates are approximate. Use the app for personal awareness and research only. Don't use it to confront, follow or harass anyone, and follow the laws where you live.

## Requirements

- An Android phone running **Android 11 or newer**, with a SIM card.
- **Google Play Services on the phone** for the map. The map uses Google Maps; location itself uses Android's built-in service and doesn't need Google.
- To build: [Android Studio](https://developer.android.com/studio) (recent version). Gradle and the JDK 21 toolchain are downloaded automatically.

## Install without building

Each push to `master` is built automatically by GitHub Actions:

1. Open the **Actions** tab → the latest **Build APK** run → download **RayFind-debug-apk** from *Artifacts* (you need to be signed in to GitHub).
2. Unzip it, copy `app-debug.apk` to your phone and open it. Android asks you to allow installs from that app (browser or file manager). Allow it once.

Prebuilt APKs may also be attached to [Releases](../../releases).

**The automatic builds don't include a Maps key, so the map is blank in them.** Recording waypoints, the signal list and *Calculate* still work. For a working map, build it yourself with your own key (below).

## Build from source

```bash
git clone https://github.com/jscottmedia1-cloud/RayFind.git
```

Open the folder in Android Studio, let Gradle sync, then press **Run** with your phone connected (USB debugging on).

From the command line:

```bash
./gradlew assembleDebug        # Windows: gradlew.bat assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

### Settings in `local.properties`

Nothing private is stored in this repository. Put your own values in `local.properties` in the project root. Android Studio creates that file, and Git ignores it. All values are optional:

```properties
# Google Maps SDK for Android key. Without it the app works but the map is blank.
MAPS_API_KEY=

# Upload server (defaults to https://rayfind.vip/api) and its key.
# With no key, uploads are switched off and the app is fully offline.
RAYFIND_API_URL=https://rayfind.vip/api
RAYFIND_API_KEY=
```

**Getting a Maps key:** in the [Google Cloud Console](https://console.cloud.google.com/google/maps-apis/credentials), create a project, enable **Maps SDK for Android**, create an API key, and restrict it to *Android apps* with package `vip.rayfind.app` and your debug SHA-1. To get the SHA-1, open the *Gradle* panel in Android Studio and run `app → Tasks → android → signingReport`. Google requires a billing account, but light map use falls within the free tier.

## Server (optional)

The app uploads to `RAYFIND_API_URL` with the header `X-API-Key: <RAYFIND_API_KEY>`:

| Endpoint | Body (JSON) |
|---|---|
| `POST /submit_waypoints.php` | `{"waypoints":[{lat,lng,rsrp,ci,mcc,mnc,tac,pci,earfcn,band,operator}, ...]}` |
| `POST /submit.php` | `{"hash_key", "method", "cell":{ci,mcc,mnc,tac,pci,earfcn,band,operator}, "estimate":{lat,lng}}` |

A 2xx response means success. The public server at rayfind.vip only accepts uploads with its key. To collect your own data, run a server that accepts these two requests and point `RAYFIND_API_URL` at it.

## Project layout

```
app/src/main/java/com/example/RayFindAlpha/
├── MainActivity.kt     Map UI (Jetpack Compose), permissions, location
├── MainViewModel.kt    Cell info collection, selection, calculate
├── ResultsScreen.kt    Waypoint list / selection
├── Trilateration.kt    Position estimate from signal rings (plain Kotlin, unit-tested)
├── TowerUploader.kt    Optional upload to a server
├── HashKey.kt          Per-install random key
└── Data.kt             Data classes
app/src/test/.../TrilaterationTest.kt
```

## Ideas for contributors

- **Replace Google Maps with OpenStreetMap** (osmdroid or MapLibre). The app would then need no API key, would run on phones without Google Play Services, and could be listed on F-Droid.
- **Calibrate the distance model:** `RING_REF_DBM` and `RING_PATH_LOSS_N` in `MainActivity.kt` are rough guesses. Field data from known towers would improve every estimate.
- Use neighbour cells, timing advance and 5G NR readings, not just the serving LTE cell.
- Compare readings against public cell databases (e.g. BeaconDB, OpenCelliD) to flag unknown or moved cells.
- Save waypoints to storage so they survive closing the app; export to CSV or KML.
- Publish signed builds on Releases, F-Droid or Google Play.

## Contributing

Fork the repo, make a branch, and open a pull request. Please don't commit API keys, keystores, `local.properties` or personal location data.

## License

Copyright (C) 2025-2026 jscottmedia1-cloud and RayFind contributors

This program is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version. See [LICENSE](LICENSE).
