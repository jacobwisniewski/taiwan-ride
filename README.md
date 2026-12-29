# 島騎 · Taiwan Ride

Native Android 8+ cycling planner with MapLibre and Android language resources. English is the fallback. Traditional Chinese is available through Android app languages on Android 13+.

Zoom in and tap a road. Pan and zoom to your destination. Tap a second road to calculate the route. Tap another road to extend it. To insert a stop, tap the route line and then tap the desired location. Drag a pin to move it or tap it to move or remove it. Each stop is a separate leg. The planner does not check turn restrictions across leg boundaries. Switch between Low stress, Balanced and Shortest. Undo, redo or clear the route from the top-right controls. Tap the stress legend for a breakdown. Open the top-right menu for Streets or Satellite, traffic stress, terrain, hazard pins and GPX export. The offline road network and routing run on the device. The background uses [OpenFreeMap](https://openfreemap.org/) vector tiles with [OpenMapTiles](https://openmaptiles.org/) data. Online map requests disclose the visible area.

One offline graph covers Taiwan, including intercity roads and offshore islands. The overview shows coastlines and principal roads. Zoom to level 11 for stress colours and 12 for local streets. Ferry links are excluded. Allow 140 MB for the extracted routing cache. Points snap to the closest stored vertex within 180 m. Check both endpoints. Missing roads and disconnected paths can affect the result.

## Estimates

Green represents cycleways and paths explicitly tagged for cycling. Blue represents local roads. Orange represents secondary or tertiary roads, speeds of at least 40 km/h or three lanes. Red represents primary roads, speeds of at least 60 km/h or four lanes. Missing speed or lane tags fall back to road class. These estimates do not measure actual traffic, scooters, junctions, barriers, temporary restrictions or safety. The graph handles common one-way tags and mapped via-node turn restrictions. It omits via-way and conditional rules. Personal hazard pins do not change routes.

Edge-based A* tracks the incoming road segment at each junction. The route cost combines distance with turn penalties. Distance weights follow the green, blue, orange and red order.

- Low stress uses 1, 1.25, 5, 18.
- Balanced uses 1, 1.1, 1.7, 3.5.
- Shortest uses 1 for all classes.

Low stress and Balanced penalise changes of direction, turns onto busy roads, left turns across traffic, U-turns and likely crossings. Mapped traffic signals reduce the crossing penalty. Balanced applies 60% of the turn cost. Shortest ignores penalties but respects supported restrictions.

Tap the stress legend for estimated turns, difficult junctions, crossings and the longest distance between turns. Changes of road name alone do not count as turns. The counts use mapped geometry and road classes. Some intersections lack signal or lane information.

## Build

Use JDK 17 and Android SDK 35. Run `./gradlew testDebugUnitTest` and `./gradlew assembleDebug`. Each push to main runs tests, signs the APK and publishes a versioned GitHub release. The workflow needs SIGN_STORE (base64 PKCS12) and SIGN_PASSWORD. Keep the signing key for future upgrades. Debug and production signatures differ.

## Data

Road extracts and derived databases © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), [ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/). The national database uses the [Geofabrik Taiwan extract](https://download.geofabrik.de/asia/taiwan.html) dated 2026-12-27. To refresh, install osmium, numpy, scipy and shapely. Run both scripts with the downloaded PBF path as the argument, then update the dated cache filename in Main.java. The pack excludes some access classes and components smaller than 30 nodes. Tracks can be unpaved. Satellite imagery is provided by [Esri World Imagery](https://www.arcgis.com/home/item.html?id=10df2279f9684e4a9f6a7f08febac2a9) and requires an internet connection.

## In-app updates

Install the signed TaiwanRide.apk from [the latest release](https://github.com/jacobwisniewski/taiwan-ride/releases/latest). Release builds check GitHub when the app resumes, six hours after the last successful check. Use **⋮ → Check for updates** at any time. Choose Download to fetch the APK. Android can ask you to allow installs from Taiwan Ride before it displays the installation prompt.

The updater checks the release URL, size, SHA-256 digest, package name, version and signing certificate. Debug builds use a different signing key and cannot install production updates.

## Compare rides

After planning an offline ride, the selected button shows totals and the other buttons show signed differences. The compact elevation preview stays visible for each planned ride. Tap the preview or chevron to expand the full elevation profile and trip statistics, and tap again to collapse. Each alternative shows the differences in riding time, distance and estimated total ascent. Distances above 1,000 m use kilometres. The orange marks on the elevation graph show climbs above 8% over a 100 m window.

Open **⋮ → Terrain** to select Balanced (default), Prefer flat or Ignore hills. The first two options increase the cost of steep climbs and, to a lesser extent, steep descents. Shortest always uses distance alone. For each leg, the planner rejects an alternative if it adds more high-stress riding than the larger of 100 m or 2% of the original high-stress distance. Prefer flat can fall back to Balanced. No setting guarantees a flat route.

Offline riding time includes hills for all settings. The model assumes 105 kg for the rider, bike and bags, 110 W at the wheel, still air and no stops. Estimated speeds range from 3 to 32 km/h.

Elevation samples come from [Mapzen Terrain Tiles on AWS](https://registry.opendata.aws/terrain-tiles/), with global GMTED2010 and SRTM terrain data courtesy of the U.S. Geological Survey and ETOPO1 data from NOAA. See [source credits](https://github.com/tilezen/joerd/blob/master/docs/attribution.md). After rebuilding the road pack, run `python3 scripts/elevation.py` and then `python3 scripts/grades.py` with NumPy and SciPy installed. The second script limits elevation spikes with a 20% slope envelope and stores directional gradients in 0.5% steps. The script interpolates zoom 11 heights at road vertices. A 5 m reversal threshold reduces noise. Terrain elevations may differ from road elevations, especially on bridges, near cliffs and in tunnels.

## Garmin course export

Plan a ride, select the desired profile and choose **⋮ → Export GPX**. Save the file, then select **Open GPX → Connect**. In Garmin Connect, choose a cycling course type, save the course and use **Send to Device**. If Connect is unavailable, [import the saved file on Garmin Connect Web](https://support.garmin.com/en-US/?faq=wKuZXCaZRP4mWPX5aRz5h5).

The GPX 1.1 file contains one track in travel order. Offline tracks include terrain elevations. Online directions export geometry only. The file has no fabricated timestamps or turn instructions.

## Places

Tap **Places** to combine categories or hide all pins. Select OK to apply. Established campsites (green) and community-reported wild camping (amber) are separate categories. Water, toilets and showers, and shelters start hidden. Tap a numbered group to zoom in. Counts above 99 appear as 99+. A single pin shows the source and lets you start a route or append a stop. Offline stops must be within 180 m of a routable vertex. Confirm the actual entrance before riding.

The offline file contains 22,444 unique records derived from [OpenStreetMap contributors](https://www.openstreetmap.org/copyright) under [ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/) and the Taiwan Tourism Administration [campground directory](https://data.gov.tw/dataset/132066) under [OGDL 1.0](https://data.gov.tw/license). Overlapping campgrounds and nearby duplicates are merged; 155 merged records credit both sources. The OSM portion is available under ODbL in the repository. Check access, current opening and permission with the operator. A shelter is not a campsite.

The bundled waypoint index adds 1,180 Komoot cycling highlights and 181 Rolling Around locations. These include 69 unverified wild camping reports. A pin does not establish permission to camp. The index contains coordinates, categories, names and sources. The companion photo index links to 3,342 community photos at 1,180 places. It excludes contributor profiles, descriptions and image files. Tap a place to browse its photos or open the spot in Google Maps. At zoom 11 and above, up to 16 visible sights can show previews. Disable photo pins in Places to load photos only on tap. The original hosts receive image requests. Viewed photos can be used offline until the device clears the cache. Existing local packs take priority to avoid duplicate pins and retain local photos.

The offline notes index includes dated Komoot tips and Rolling Around comments. Tap a long comment to read the full text. It uses English translations when available. Rolling Around votes appear as up and down counts. These are historical reports and may be out of date.

Run `python3 scripts/places.py DIRECTORY` to regenerate the open asset from the normalized GeoJSON extracts. Run `python3 scripts/places.py DIRECTORY --index` to generate the location, photo and note indexes from Community.jsonl, the Komoot and Rolling Around GeoJSON extracts and both komoot/highlights.json and rollingaround/waypoints.json. The optional local build flag `-PcommunityFile=/absolute/path/to/Community.jsonl` includes the full private pack. Keep that file and private APKs outside the public repository.
