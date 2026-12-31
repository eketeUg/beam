#!/bin/sh
# Load test for the Mac receiver: floods it with encrypted video frames over localhost and
# reports how fast it reads them. Usage: sh mac/bench_receiver.sh [receiver binary] [count] [size]
# Needs the Kotlin test client (android/core installDist), set CLIENT= to use a prebuilt one.
set -u
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
RX="${1:-$ROOT/mac/build/BeamTest}"
COUNT="${2:-3000}"
SIZE="${3:-30000}"
TESTPORT=5601
LOG="$(mktemp)"
STATE="$(mktemp -d)"
CLIENT="${CLIENT:-$ROOT/android/core/build/install/core/bin/core}"

"$RX" --headless --port $TESTPORT >"$LOG" 2>&1 &
RXPID=$!
trap 'kill $RXPID 2>/dev/null; rm -rf "$STATE"' EXIT
sleep 2
CODE=$(grep -m1 '^CODE' "$LOG" | awk '{print $2}')
[ -n "$CODE" ] || { echo "receiver did not start"; cat "$LOG"; exit 1; }

"$CLIENT" client 127.0.0.1 $TESTPORT "$CODE" "$STATE" flood "$COUNT" "$SIZE" | grep flood
sleep 2
grep STATS "$LOG" || echo "(receiver still reading)"
