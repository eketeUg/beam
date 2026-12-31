#!/bin/sh
# Builds "Beam Receiver.app" (double-click to run). Output: mac/Beam Receiver.app
set -e
cd "$(dirname "$0")"
APP="Beam Receiver.app"
# Version: BEAM_VERSION (CI passes the tag) or the VERSION file at the repo root.
VERSION="$(printf '%s' "${BEAM_VERSION:-$(cat ../VERSION)}" | tr -d ' \n' | sed 's/^v//')"
echo "$VERSION" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+$' || { echo "bad version '$VERSION'"; exit 1; }
BUILD="$(echo "$VERSION" | awk -F. '{ print $1 * 10000 + $2 * 100 + $3 }')"
rm -rf "$APP"
mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources"
# Universal binary: Apple silicon + Intel.
mkdir -p build
# macOS 13+: ScreenCaptureKit (phone as display). Bridge.h declares Apple's virtual display classes.
H="-import-objc-header Sources/CastReceiver/Bridge.h"
swiftc -O -target arm64-apple-macos13 $H Sources/CastReceiver/*.swift -o build/BeamReceiver-arm64
swiftc -O -target x86_64-apple-macos13 $H Sources/CastReceiver/*.swift -o build/BeamReceiver-x86_64
lipo -create build/BeamReceiver-arm64 build/BeamReceiver-x86_64 -output "$APP/Contents/MacOS/BeamReceiver"
[ -f Beam.icns ] || python3 make_icon.py
cp Beam.icns "$APP/Contents/Resources/Beam.icns"
cat > "$APP/Contents/Info.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>CFBundleName</key><string>Beam Receiver</string>
  <key>CFBundleDisplayName</key><string>Beam Receiver</string>
  <key>CFBundleIdentifier</key><string>app.beam.receiver</string>
  <key>CFBundleExecutable</key><string>BeamReceiver</string>
  <key>CFBundleIconFile</key><string>Beam</string>
  <key>CFBundlePackageType</key><string>APPL</string>
  <key>CFBundleVersion</key><string>$BUILD</string>
  <key>CFBundleShortVersionString</key><string>$VERSION</string>
  <key>LSMinimumSystemVersion</key><string>13.0</string>
  <key>NSHighResolutionCapable</key><true/>
  <key>NSLocalNetworkUsageDescription</key><string>Beam receives your phone screen over your network.</string>
  <key>NSBonjourServices</key><array><string>_beam._tcp</string></array>
</dict></plist>
PLIST
codesign --force --sign - "$APP" >/dev/null 2>&1 || true
echo "Built $(pwd)/$APP"
