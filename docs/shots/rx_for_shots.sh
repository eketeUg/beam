#!/bin/sh
# Runs a headless Beam receiver for 120 seconds (for README screenshots), then stops it.
cd "$(dirname "$0")/../.."
./mac/build/BeamTest --headless --port 47555 &
PID=$!
sleep 300
kill $PID 2>/dev/null
echo "receiver stopped"
