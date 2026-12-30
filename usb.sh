#!/bin/sh
# USB mode: phone's 127.0.0.1:5555 is forwarded to this Mac's port 5555.
# Needs: brew install android-platform-tools, USB debugging on, phone plugged in.
set -e
ADB=$(command -v adb || echo "$HOME/Library/Android/sdk/platform-tools/adb")
"$ADB" reverse tcp:5555 tcp:5555
echo "USB ready. In the phone app tap 'Start casting (USB)'."
