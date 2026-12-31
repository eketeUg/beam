#!/bin/sh
# Builds Beam.dmg: a disk image with "Beam Receiver.app" next to an Applications shortcut,
# so people install by dragging one onto the other.
# Usage: ./make_dmg.sh [output path]   (default: build/Beam.dmg)
set -eu
cd "$(dirname "$0")"
APP="Beam Receiver.app"
OUT="${1:-build/Beam.dmg}"

[ -d "$APP" ] || ./make_app.sh

STAGE="$(mktemp -d)"
trap 'rm -rf "$STAGE"' EXIT
ditto "$APP" "$STAGE/$APP"
ln -s /Applications "$STAGE/Applications"

mkdir -p "$(dirname "$OUT")"
rm -f "$OUT"
hdiutil create -quiet -volname "Beam" -srcfolder "$STAGE" -fs HFS+ -format UDZO -ov "$OUT"
echo "Built $OUT"
