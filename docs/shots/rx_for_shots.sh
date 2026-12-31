#!/bin/sh
# Runs a headless Beam receiver for 300 seconds (for screenshots and emulator tests), then stops it.
# PORT=47599 sh rx_for_shots.sh   uses another port (when a real Beam Receiver already has 47555).
cd "$(dirname "$0")/../.."
./mac/build/BeamTest --headless --port "${PORT:-47555}" &
PID=$!
sleep 300
kill $PID 2>/dev/null
echo "receiver stopped"
