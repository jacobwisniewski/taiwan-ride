# 島騎 · Taiwan Ride

Native Android 8+ cycling planner with MapLibre and Android language resources. English is the fallback. Traditional Chinese is available through Android app languages on Android 13+.

Select a city, then tap two roads. Switch between Low stress, Balanced and Shortest. Use the arrows to undo or reverse. Tap the stress legend for a breakdown. Open the top-right menu for layers, hazard pins and online directions. The offline road network and routing run on the device. Online directions send coordinates to the public OSRM bike service. The background uses [OpenFreeMap](https://openfreemap.org/) vector tiles with [OpenMapTiles](https://openmaptiles.org/) data. Online map requests disclose the visible area.

The six city extracts cover parts of Taipei, Taichung, Tainan, Kaohsiung, Hualien and Taitung. No intercity routing. Points snap to the closest stored vertex within 180 m. Check both endpoints. Missing roads and disconnected paths can affect the result.

## Estimates

Green represents cycleways and paths explicitly tagged for cycling. Blue represents local roads. Orange represents secondary or tertiary roads, speeds of at least 40 km/h or three lanes. Red represents primary roads, speeds of at least 60 km/h or four lanes. Missing speed or lane tags fall back to road class. These estimates do not measure actual traffic, scooters, junctions, barriers, temporary restrictions or safety. The graph handles common one-way tags but lacks turn restrictions. Personal hazard pins do not change routes.

Dijkstra minimises metres multiplied by the following factors in green, blue, orange and red order.

- Low stress uses 1, 1.25, 5, 18.
- Balanced uses 1, 1.1, 1.7, 3.
- Shortest uses 1 for all classes.

## Build

Use JDK 17 and Android SDK 35. Run `./gradlew testDebugUnitTest` and `./gradlew assembleDebug`. Each push to main runs tests, signs the APK and publishes a versioned GitHub release. The workflow needs SIGN_STORE (base64 PKCS12) and SIGN_PASSWORD. Keep the signing key for future upgrades. Debug and production signatures differ.

## Data

Road extracts and derived databases © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), [ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/). The city files contain the derived databases. To refresh, create an empty directory, run `python3 scripts/download.py DIRECTORY` and then `python3 scripts/pack.py DIRECTORY`. Check each download before release. Taipei station locations come from [Taipei YouBike](https://tcgbusfs.blob.core.windows.net/dotapp/youbike/v2/youbike_immediate.json).

## In-app updates

Install the signed TaiwanRide.apk from [the latest release](https://github.com/jacobwisniewski/taiwan-ride/releases/latest). Release builds check GitHub when the app resumes, six hours after the last successful check. Use **⋮ → Check for updates** at any time. Choose Download to fetch the APK. Android can ask you to allow installs from Taiwan Ride before it displays the installation prompt.

The updater checks the release URL, size, SHA-256 digest, package name, version and signing certificate. Debug builds use a different signing key and cannot install production updates.
