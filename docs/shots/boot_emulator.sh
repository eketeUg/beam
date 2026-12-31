#!/bin/sh
# Starts the Android emulator without a window (used to take README screenshots).
# Every adb call targets emulator-5554 so a real phone on USB is never touched.
SDK="$HOME/Library/Android/sdk"
LOG="${KIROCREW_SCRATCH:-/tmp}/emulator.log"
"$SDK/emulator/emulator" -avd Medium_Phone_API_36.1 -no-window -no-audio -no-snapshot -no-boot-anim \
  -port 5554 -gpu swiftshader_indirect >"$LOG" 2>&1 &
ADB="$SDK/platform-tools/adb -s emulator-5554"
sleep 5
if ! grep -q "Android emulator" "$LOG"; then echo "emulator did not start"; cat "$LOG"; exit 1; fi
$ADB wait-for-device
i=0
while [ "$($ADB shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" != "1" ]; do
  i=$((i+1)); [ $i -gt 150 ] && { echo "boot timeout"; tail -5 "$LOG"; exit 1; }
  sleep 2
done
echo booted
