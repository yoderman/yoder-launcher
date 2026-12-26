#!/usr/bin/env bash
# Builds the offline OpenMapTiles map of the Colorado Springs area from OpenStreetMap data. Needs Docker.
set -euo pipefail

cd "$(dirname "$0")/.."
mkdir -p map-data
docker run --rm --user "$(id -u):$(id -g)" -e JAVA_TOOL_OPTIONS=-Xmx6g -v "$PWD/map-data:/data" \
  ghcr.io/onthegomap/planetiler:0.10.2 \
  --download --osm_url=https://download.geofabrik.de/north-america/us/colorado-latest.osm.pbf --bounds=-105.15,38.62,-104.50,39.15 --languages=en \
  --output=/data/colorado-springs.mbtiles --force
ls -l map-data/colorado-springs.mbtiles
