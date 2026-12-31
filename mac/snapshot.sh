#!/bin/sh
# Saves the Mac receiver's welcome screen to docs/shots/mac-welcome.png. Quits by itself.
set -e
cd "$(dirname "$0")"
./make_app.sh | tail -1
"./Beam Receiver.app/Contents/MacOS/BeamReceiver" --snapshot ../docs/shots/mac-welcome.png --port 47557
