#!/bin/sh
# Installs Beam Receiver for Mac from the latest GitHub release.
#
#   curl -fsSL https://raw.githubusercontent.com/eketeUg/beam/main/install.sh | sh
#
# What it does, step by step:
#   1. Downloads Beam-Receiver-mac.zip and SHA256SUMS from the latest release.
#   2. Checks the zip against its checksum. Stops if they differ.
#   3. Quits a running Beam Receiver, then copies the app to /Applications.
#
# Options (environment variables):
#   BEAM_DEST   install folder (default /Applications)
#   BEAM_BASE   download location (default: the latest GitHub release)
set -eu

REPO="eketeUg/beam"
APP="Beam Receiver.app"
DEST="${BEAM_DEST:-/Applications}"
BASE="${BEAM_BASE:-https://github.com/$REPO/releases/latest/download}"

say() { printf '%s\n' "$*"; }
fail() { say "Error: $*" >&2; exit 1; }

[ "$(uname -s)" = "Darwin" ] || fail "Beam Receiver is a Mac app. On Android, install Beam-phone.apk or Beam-TV.apk."

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

say "Downloading Beam Receiver..."
curl -fsSL -o "$TMP/beam.zip" "$BASE/Beam-Receiver-mac.zip" || fail "download failed. Check your internet connection."
curl -fsSL -o "$TMP/SHA256SUMS" "$BASE/SHA256SUMS" 2>/dev/null \
  || fail "the latest release has no SHA256SUMS file, so the download cannot be checked. Use a release from v0.3.0 on: https://github.com/$REPO/releases"

expected="$(awk '$2 == "Beam-Receiver-mac.zip" || $2 == "*Beam-Receiver-mac.zip" { print $1 }' "$TMP/SHA256SUMS")"
actual="$(shasum -a 256 "$TMP/beam.zip" | awk '{ print $1 }')"
[ -n "$expected" ] || fail "the checksum file does not list Beam-Receiver-mac.zip."
[ "$expected" = "$actual" ] || fail "checksum mismatch. The download is broken or was changed. Nothing was installed."
say "Checksum OK."

ditto -x -k "$TMP/beam.zip" "$TMP/unpacked"
[ -d "$TMP/unpacked/$APP" ] || fail "the download does not contain $APP."

# Quit a running copy so it can be replaced.
if pgrep -x BeamReceiver >/dev/null 2>&1; then
  say "Quitting the running Beam Receiver..."
  osascript -e 'quit app "Beam Receiver"' >/dev/null 2>&1 || pkill -x BeamReceiver || true
  sleep 1
fi

SUDO=""
if [ ! -w "$DEST" ]; then
  say "Your password is needed to write to $DEST."
  SUDO="sudo"
fi
$SUDO mkdir -p "$DEST"
$SUDO rm -rf "$DEST/$APP"
$SUDO ditto "$TMP/unpacked/$APP" "$DEST/$APP"

version="$(defaults read "$DEST/$APP/Contents/Info.plist" CFBundleShortVersionString 2>/dev/null || echo "?")"
say ""
say "Installed Beam Receiver $version in $DEST."
say "Open it from Launchpad or Spotlight, or run:  open \"$DEST/$APP\""
