#!/bin/sh
# tap.sh "Text on screen": taps the center of the first emulator element whose text matches. Emulator only.
E="$(dirname "$0")/e.sh"
"$E" shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
B=$("$E" shell cat /sdcard/ui.xml | tr '>' '\n' | grep -F "text=\"$1\"" | head -1 | grep -oE 'bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' | grep -oE '[0-9]+')
[ -n "$B" ] || { echo "not found: $1"; exit 1; }
set -- $B
X=$(( ($1 + $3) / 2 )); Y=$(( ($2 + $4) / 2 ))
"$E" shell input tap $X $Y
echo "tapped $X,$Y"
