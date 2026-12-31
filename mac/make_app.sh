#!/bin/sh
# Builds "Beam Receiver.app" (double-click to run). Output: mac/Beam Receiver.app
set -e
cd "$(dirname "$0")"
APP="Beam Receiver.app"
rm -rf "$APP"
mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources"
# Universal binary: Apple silicon + Intel.
mkdir -p build
swiftc -O -target arm64-apple-macos12 Sources/CastReceiver/*.swift -o build/BeamReceiver-arm64
swiftc -O -target x86_64-apple-macos12 Sources/CastReceiver/*.swift -o build/BeamReceiver-x86_64
lipo -create build/BeamReceiver-arm64 build/BeamReceiver-x86_64 -output "$APP/Contents/MacOS/BeamReceiver"
[ -f Beam.icns ] || python3 make_icon.py
cp Beam.icns "$APP/Contents/Resources/Beam.icns"
cat > "$APP/Contents/Info.plist" <<'PLIST'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>CFBundleName</key><string>Beam Receiver</string>
  <key>CFBundleDisplayName</key><string>Beam Receiver</string>
  <key>CFBundleIdentifier</key><string>app.beam.receiver</string>
  <key>CFBundleExecutable</key><string>BeamReceiver</string>
  <key>CFBundleIconFile</key><string>Beam</string>
  <key>CFBundlePackageType</key><string>APPL</string>
  <key>CFBundleVersion</key><string>3</string>
  <key>CFBundleShortVersionString</key><string>0.3.0</string>
  <key>LSMinimumSystemVersion</key><string>12.0</string>
  <key>NSHighResolutionCapable</key><true/>
  <key>NSLocalNetworkUsageDescription</key><string>Beam receives your phone screen over your network.</string>
  <key>NSBonjourServices</key><array><string>_beam._tcp</string></array>
</dict></plist>
PLIST
codesign --force --sign - "$APP" >/dev/null 2>&1 || true
echo "Built $(pwd)/$APP"
