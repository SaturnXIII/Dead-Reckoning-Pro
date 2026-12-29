# Dead Reckoning Pro

<p align="center">
  <img src="docs/screenshots/cover.png" width="280" alt="Dead Reckoning Pro: find your way, even without GPS" />
</p>

*A GPS-free navigation app for Android (BETA) that uses pedestrian dead reckoning (PDR) to track your position when GPS is unavailable. Built with Android, OSMDroid, and sensor fusion algorithms.*

*Created with AI assistance*

**[Download the APK](https://github.com/SaturnXIII/Dead-Reckoning-Pro/releases/latest)** (Android 5.1 or newer)

---

## Screenshots

<p align="center">
  <img src="docs/screenshots/recording.png" width="200" alt="GPS track in blue, estimated track in orange" />
  <img src="docs/screenshots/way-back-dark.png" width="200" alt="Way back to the start, dark theme" />
  <img src="docs/screenshots/image-map.png" width="200" alt="An image used as the map" />
  <img src="docs/screenshots/layers.png" width="200" alt="Map layers" />
</p>
<p align="center">
  <img src="docs/screenshots/markers.png" width="200" alt="Marker symbols" />
  <img src="docs/screenshots/offline-area.png" width="200" alt="Saving an area for offline use" />
  <img src="docs/screenshots/trip.png" width="200" alt="Trip page" />
  <img src="docs/screenshots/trips.png" width="200" alt="List of trips" />
</p>

---

## New Features (v3.0)

- **Offline maps**: save any area of the world on the phone
- **Your own maps**: import any map as an image (park map, hiking map, old map, photo) and walk on it
- **Layers**: stack maps, images, GPX routes and past trips
- **Better no-GPS mode**: turning the phone no longer turns the track with manual turns
- **Way back**: an arrow and the distance to your starting point
- **Markers**: 24 symbols, tap one to edit or delete it
- **Trip page**: map, speed, heights and 3D view
- **Settings**: dark theme, language (English, French, Russian), update check

Full list in the [changelog](CHANGELOG.md).

## Features

- **GPS tracking**, then **dead reckoning** with your steps and the compass when the signal is lost
- **Manual mode**: arrows and a 360° dial when the compass is unreliable
- **Calibration** of your stride, by hand or learned from GPS
- **Background tracking**, even with the screen off
- **Trip history** with GPX and CSV export
- Works without Google Play services

---

## Usage

1. Open the app and tap **Start**
2. To walk without GPS, tap the status at the top of the map and turn **Use GPS** off
3. Long-press the map to correct your position ("I am here")
4. Tap **Finish** to save the trip

To use your own map: layers button, **Add**, then choose an image. Give a distance you know on it, or show
two of its points on the world map.

> Version 3.0 installs next to 2.0. Export your trips from 2.0 before uninstalling it.

---

## Build

JDK 17 and the Android SDK (platform 36) are required.

```bash
git clone https://github.com/SaturnXIII/Dead-Reckoning-Pro
cd Dead-Reckoning-Pro
./gradlew assembleDebug
```

Publishing a release and code map: [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md)

---

## Contributing

Contributions are welcome: fork the repository, create a branch and open a pull request.

## Credits & License

**Original project**: [nisargnp/DeadReckoning](https://github.com/nisargnp/DeadReckoning)

**Maps**: © OpenStreetMap contributors, OpenFreeMap © OpenMapTiles, © IGN

**Libraries**: OSMDroid, Google Play Services Location, Material Components and Icons, Gson

**License**: Open Source - Feel free to contribute and modify!

---

**Note**: Without GPS, the position is an estimate that drifts over time. Do not rely on it for your safety.
