# Development

## Publishing a release

Releases are signed with a private key. Keep a safe copy of it and never commit it: without this key,
updates cannot be installed over the app. To create one:

```bash
keytool -genkeypair -v -keystore release.keystore -alias deadreckoning -keyalg RSA -keysize 4096 -validity 10000
```

Add these GitHub repository secrets once: `RELEASE_KEYSTORE_BASE64` (`base64 -w0 release.keystore`),
`RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`.

For each release:

1. Raise `versionCode` and `versionName` in `app/build.gradle`.
2. Push a tag with the same number, for example `v3.1` for `versionName '3.1'`. GitHub builds, signs and
   publishes the APK.

The app proposes an update when the latest release has a higher number than its own. Pre-releases and
other tags are ignored.

## Code map

| Package | Content |
|---|---|
| `sensor/` | `DeadReckoningEngine` (position, distance), `SensorPipeline`, step and heading detection |
| `service/` | `TrackingService`: sensors, GPS, autosave |
| `activity/`, `view/` | screens and drawing |
| `layer/` | layer stack, its storage, drawing and list |
| `map/`, `vector/` | map sources, offline areas, vector tiles |
| `plan/` | image import, tiling, scale and georeferencing |
| `storage/`, `record/` | trips and GPX, sensor logs |
| `update/` | check for a newer version |

"Record raw sensor data" in the Calibration tab writes logs to
`Android/data/io.github.saturnxiii.deadreckoning/files/sensorlogs/`. `SensorLog.replay(...)` runs them
again in a unit test, to compare settings without walking again.
