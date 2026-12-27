# Yoder Launcher

An Android launcher for car head units, styled after Toyota's factory multimedia screen. It targets
Android 9 (minSdk 28) and is first being built for an Atoto A5L.

## Where it stands

So far it is a full-screen, landscape map of the Colorado Springs area that works with no internet
connection and follows your GPS position. The button at the top of the map rail steps through north up,
heading up and 3D. Drag, turn or zoom the map to look around, and the same button brings you back. **Home** shows the map beside audio and weather
cards (dummies for now), under a title bar with the clock and status icons; tapping the title switches between Home and a Menu of tiles, where only
**Destination** does anything so far.

**[Download the latest APK](https://github.com/yoderman/yoder-launcher/releases/latest/download/yoder.apk)**

A newer APK installs over the old one, keeping its data.

- Map drawing: [MapLibre Native](https://github.com/maplibre/maplibre-native), OpenGL ES build
- Map data: [OpenMapTiles](https://openmaptiles.org/) schema, made from the Geofabrik Colorado extract
  with [Planetiler](https://github.com/onthegomap/planetiler) (`ci/make-map.sh`)
- Map style: [OSM Bright](https://github.com/openmaptiles/osm-bright-gl-style), in
  `app/src/main/assets/bright`

## Updating

In the app, **Menu > Setup > General > Software Update** checks this repository's releases, the only
thing the app ever contacts, and hands a newer APK to Android's installer. `release-notes.txt` is what
it shows about a release.

## Building

GitHub Actions builds the APK on every push, and each build from `main` becomes a release.

To build it yourself, with JDK 17, the Android SDK and Docker:

    ci/make-map.sh
    ./gradlew assembleRelease

The first build downloads the map fonts, and checks them against a fixed checksum.

## Signing

Never commit a signing key or its password; this repository is public. Releases are signed with a
PKCS12 key, alias `yoder`, held in the repository secrets `SIGNING_KEY_BASE64` and `SIGNING_PASSWORD`.
Keep a copy of both: an installed app can't be updated by a build signed with a different key.

## Credits

Map data © [OpenMapTiles](https://www.openmaptiles.org/) ©
[OpenStreetMap contributors](https://www.openstreetmap.org/copyright). The app shows this
credit on the map for five seconds after it starts, and keeps it, with the other credits and the
licenses, under Setup > General > Software Information.

The app and map use [Yoder Sans](https://github.com/yoderman/yoder-sans) (SIL OFL 1.1). Open Sans,
for the map characters Yoder Sans lacks, and the copy of OSM Bright come from the
[TileServer GL](https://github.com/maptiler/tileserver-gl) test data.
