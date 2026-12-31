#!/bin/sh
# USB mode: the phone's 127.0.0.1:47555 is forwarded to this Mac's port 47555.
# Needs: brew install android-platform-tools, USB debugging on, phone plugged in.
set -e
ADB=$(command -v adb || echo "$HOME/Library/Android/sdk/platform-tools/adb")
"$ADB" reverse tcp:47555 tcp:47555
echo "USB ready. In the phone app tap 'USB cable to Mac'."
