# Yoder Launcher

An Android launcher for car head units, styled after Toyota's factory multimedia screen. It targets
Android 9 (minSdk 28) and is first being built for an Atoto A5L.

## Where it stands

So far it is a full-screen, landscape map that follows your GPS position and, once maps are downloaded
under Software Update, works with no internet connection. The button at the top of the map rail steps through north up,
heading up and 3D. Drag, turn or zoom the map to look around, and the same button brings you back. **Home** shows the map beside audio and weather
cards. The audio card follows whatever is playing on the unit, can play, pause and skip it, and opens it when tapped, once it has
notification access (**Setup > Permissions**); weather is a dummy for now. It sits under a title bar with the clock and status icons; tapping the title switches between Home and a Menu of tiles, where only
**Destination**, **Audio**,
**Apps** and **Setup** do anything so far. **Audio** has a source page; its AM and FM presets and station list work
through [Radio+](https://github.com/edman01/radio-plus-open). Its **Sound** screen has the **Automatic Sound Levelizer**,
which turns the volume up with GPS speed. An **Android Auto** button shows up while a phone
is plugged in, if [Open Headunit](https://github.com/andreknieriem/open-headunit) is installed.

**[Download the latest APK](https://github.com/yoderman/yoder-launcher/releases/latest/download/yoder.apk)**

A newer APK installs over the old one, keeping its data.

- Map drawing: [MapLibre Native](https://github.com/maplibre/maplibre-native), OpenGL ES build
- Map data: [OpenMapTiles](https://openmaptiles.org/) schema, downloaded from
  [yoder-maps](https://github.com/yoderman/yoder-maps). The app only carries a world outline
  (`app/src/main/assets/world.pmtiles`, zoom levels 0 and 1 of the planet pack)
- Map style: [OSM Bright](https://github.com/openmaptiles/osm-bright-gl-style), in
  `app/src/main/assets/bright`

## Setup

**Setup > General** keeps its choices. **Clock** sets the time zone and 24-hour format of Yoder's own clocks (Android
keeps the unit's time). **Language** is English, French or Spanish. **Beep** (off to begin with) beeps on each tap,
**Animation** turns off sliding menus and gliding map views, and **Keyboard Layout** applies to the Wi-Fi keyboard.
The units of measurement and temperature are remembered but not used yet.

## Updating

In the app, **Menu > Setup > General > Software Update** checks the releases of this repository and of
yoder-maps (the only places the app contacts) for a newer APK and newer maps. `release-notes.txt` is what
it shows about a release. An app update installs on its own, before any maps.

**Setup > General > Software Update Setting** turns on a check at start-up and the downloading of maps
(both are off to begin with), and deletes unfinished downloads. A download can be cancelled from the
Software Update page, and carries on from where it stopped next time.

## Building

GitHub Actions builds the APK on every push, and each build from `main` becomes a release.

To build it yourself, with JDK 17 and the Android SDK:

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
