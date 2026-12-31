#!/bin/sh
# adb, locked to the emulator. Never talks to a real phone.
exec "$HOME/Library/Android/sdk/platform-tools/adb" -s emulator-5554 "$@"
