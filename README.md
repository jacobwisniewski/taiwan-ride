# 島騎 · Taiwan Ride

Android 8+ cycling planner. Select a city, then tap two points on its coloured network. Switch between 低壓力 (low stress), 平衡 (balanced) and 最短 (shortest). Use ⇄ to reverse and ↶ to undo. 關閉底圖 hides online tiles. The coloured network and all three profiles run on the device. 線上導航 sends coordinates to the public OSRM bike service for an independent route with instructions. Map tiles request the visible area from OpenStreetMap.

The six city extracts cover parts of Taipei, Taichung, Tainan, Kaohsiung, Hualien and Taitung. No intercity routing. Points snap to the closest stored vertex within 180 m. Check both endpoints. Missing roads and disconnected paths can affect the result.

## Estimates

Green represents cycleways and paths explicitly tagged for cycling. Blue represents local roads. Orange represents secondary or tertiary roads, speeds of at least 40 km/h or three lanes. Red represents primary roads, speeds of at least 60 km/h or four lanes. Missing speed or lane tags fall back to road class. These estimates do not measure actual traffic, scooters, junctions, barriers, temporary restrictions or safety. The graph handles common one-way tags but lacks turn restrictions. Personal hazard pins do not change routes.

Dijkstra minimises metres multiplied by the following factors in green, blue, orange and red order.

- Low stress uses 1, 1.25, 5, 18.
- Balanced uses 1, 1.1, 1.7, 3.
- Shortest uses 1 for all classes.

## Build

Use JDK 17 and Android SDK 35. Run `node scripts/test.cjs` and `./gradlew assembleDebug`. Each push to main runs tests, signs the APK and publishes a versioned GitHub release. The workflow needs SIGN_STORE (base64 PKCS12) and SIGN_PASSWORD. Keep the signing key for future upgrades. Debug and production signatures differ.

## Data

Road extracts and derived databases © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), [ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/). The city files contain the derived databases. To refresh, create an empty directory, run `python3 scripts/download.py DIRECTORY` and then `python3 scripts/pack.py DIRECTORY`. Check each download before release. Taipei station locations come from [Taipei YouBike](https://tcgbusfs.blob.core.windows.net/dotapp/youbike/v2/youbike_immediate.json). Leaflet 1.9.4 includes its BSD license in src/main/assets/LICENSE.
