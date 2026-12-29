# Changelog

## 3.1 (versionCode 4)

### Added
- Coordinates can be typed or pasted to start a recording without GPS, or to correct the position on
  the way (issue 1): decimal degrees, degrees and minutes, or degrees, minutes and seconds. They are
  under the position status at the top of the map, which also shows where you are, to write down or
  to send to someone.
- The point can also be chosen on the map, under a cross, instead of being typed.
- The coordinates of a place can be copied: on a long press on the map, on a marker, and while a
  marker is being added or changed.


## 3.0 (versionCode 3)

**This is a new application for Android** (`io.github.saturnxiii.deadreckoning`, new signing key):
it installs next to 2.0. Export your trips from 2.0 before uninstalling it.

### Fixed
- The calibrated stride length is now used for tracking and the step screen.
- The GPS trace is recorded and gives the distance (car and bike trips are no longer empty).
- A theme change no longer stops the recording or stacks two maps.
- The saved step count matches the displayed one; autosaves include distance, steps and end time.
- A failed save is reported instead of "Trip saved".
- "No GPS" stays on when a recording starts.
- Crashes on Android 5.1 / 6.0.
- Left and right turns were swapped.
- With manual turns, turning the phone before the first arrow no longer turns the track.
- Steps are no longer lost when the arm swings with the phone in hand.
- The direction is right when the phone does not point forward (pocket, bag): learned from GPS.
- Moving during a pause (bus, train) is not counted.
- Stride learning ignores the steps made before the first GPS fix.
- GPX files no longer contain a wrong altitude: it is left out when unknown.
- GPS works without Google Play services (GrapheneOS and similar).
- "I am here" chosen before starting is kept when GPS is on.
- Renaming or deleting the trip being recorded is not undone by the autosave.
- The map shows the credits of its source.

### Added
- Layers: online maps, offline maps, images and routes can be stacked, reordered, hidden and made
  transparent. Any map or image can be the main map.
- Images can be placed with two or more points (scale and direction are then computed) and are drawn
  in full sharpness.
- Save any place in the world for offline use: frame it, choose the detail, resume after a lost
  connection. OpenStreetMap data drawn on the phone, sharp at every zoom, with a dark version and names
  in your language; IGN map and aerial photos for France.
- Vector MBTiles files (OpenMapTiles layers) can be imported.
- Your track is a layer: hide it, make it transparent, move it. Past trips can be added as layers.
- End of a recording: name the trip, keep it, go on with it after a stop by mistake, or delete it.
- A page for each trip: map, distance, time, speed, heights, sharing, 3D. Unnamed trips are called
  after their day and time.
- The estimated part of a track is drawn with orange dots (or in the colours of the height: Settings →
  Track colours). Trips recorded before this version do not know which parts were estimated.
- Way back to the start: a large arrow with the distance and the side.
- Trips are listed by month, with a thumbnail and the distance of each month.
- New opening screen; the help is shown at the first start.
- OpenTopoMap, IGN map and IGN aerial photos (France).
- Settings: theme, language, dark map, map that turns with you, screen kept on, vibration, GPS source.
- Permissions are explained and asked at the first opening, and reachable in the settings.
- Pause and stop from the notification; an interrupted recording can be resumed.
- The estimated part of a track is adjusted when GPS comes back; vibration when it is lost or found.
- Any map in image format (park map, hand-drawn map, photo...): import (very large ones too), set the scale with a known distance,
  place yourself (optional), measure, follow the recording on the image or draw it over the map.
- Offline maps (raster MBTiles), GPX route to follow, way back to the start.
- Automatic dead reckoning when GPS is lost, uncertainty circle, "I am here" correction.
- Magnetic declination, stride adapted to cadence and learned from GPS.
- Share trips as GPX/CSV, rename, statistics.
- Sensor recording and replay; unit and screen tests.
- French translation.
- Checks for a newer version once a day (can be turned off) or on request in the settings.

### Changed
- Markers on the map have one of 24 symbols in their pin instead of an emoji; those already placed are
  kept with the matching symbol. Tap a marker to change or delete it.
- Sensors, GPS and recording run in a foreground service.
- targetSdk 36; releases are signed with a key from GitHub Secrets and published on `v*` tags only.
- No clear-text traffic, fewer permissions.
- Map while recording: numbers, time, "Pause" and "Finish" in a panel at the bottom, heights when the
  numbers are tapped, state of the position in words at the top. "No GPS" and manual turns moved there.
- Four tabs, always visible: Map, Trips, Calibration, Settings. The step counters are in the settings.
- Lighter map screen: marker and clear moved to a menu, turn arrows only for manual turns.
- More readable dark theme.
- Android's step detector is the default counting mode when the phone has one.
