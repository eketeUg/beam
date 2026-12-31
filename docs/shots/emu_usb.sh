#!/bin/sh
# Points the emulator's "USB cable to Mac" mode at a test receiver on PORT (default 47599).
# Emulator only (adb -s emulator-5554), so a real phone is never touched.
E="$(dirname "$0")/e.sh"
"$E" reverse tcp:47555 "tcp:${PORT:-47599}"
"$E" reverse --list
