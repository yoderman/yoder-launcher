# Yoder Launcher

An Android launcher for car head units, styled after Toyota's factory multimedia screen. It targets
Android 9 (minSdk 28) and is first being built for an Atoto A5L.

## Where it stands

Right now the app is only a **map**: a full-screen, north-up map of the Colorado Springs area that
works with no internet connection and follows your GPS position. Drag the map to look around, and tap
**Follow me** to return. The corner readout shows the frame rate while the map moves.

- Map drawing: [MapLibre Native](https://github.com/maplibre/maplibre-native), OpenGL ES build
- Map data: [OpenMapTiles](https://openmaptiles.org/) schema, made from the Geofabrik Colorado extract
  with [Planetiler](https://github.com/onthegomap/planetiler) (`ci/make-map.sh`)
- Map style: [OSM Bright](https://github.com/openmaptiles/osm-bright-gl-style), in
  `app/src/main/assets/bright`

## Building

GitHub Actions builds the APK on every push, then opens it on an Android 9 emulator at 1024x600.
Download the APK from the run's **apk** artifact.

To build it yourself, with JDK 17, the Android SDK and Docker:

    ci/make-map.sh
    ./gradlew assembleRelease

The first build downloads the map fonts, and checks them against a fixed checksum.

## Signing

Never commit a signing key or its password; this repository is public. Builds use a throwaway key
unless these repository secrets are set: `SIGNING_KEY_BASE64`, `SIGNING_KEY_ALIAS` and
`SIGNING_KEY_PASSWORD`. An app signed with one key can't be updated by a build signed with another, so
uninstall the old one first.

## Credits

Map data © [OpenMapTiles](https://www.openmaptiles.org/) ©
[OpenStreetMap contributors](https://www.openstreetmap.org/copyright). The map must always show this
credit.

The fonts (Open Sans) and copy of OSM Bright come from the
[TileServer GL](https://github.com/maptiler/tileserver-gl) test data.
