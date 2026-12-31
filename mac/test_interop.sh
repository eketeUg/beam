#!/bin/sh
# Interop test: the Swift receiver (headless) against the Kotlin phone client.
# Checks wrong code, pairing, encrypted packets, tampering and resume without a code.
# Needs: Beam receiver binary (default mac/build/BeamTest), JDK 17+, Gradle 8.7+ (or ./gradlew).
set -u
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
RX="${1:-$ROOT/mac/build/BeamTest}"
GRADLE="${GRADLE:-gradle}"
TESTPORT=5599
LOG="$(mktemp)"
STATE="$(mktemp -d)"

# CLIENT: a prebuilt Kotlin test client (android/core installDist). If unset, build it here.
if [ -z "${CLIENT:-}" ]; then
  (cd "$ROOT/android" && "$GRADLE" :core:installDist -q) || { echo "could not build android/core"; exit 1; }
  CLIENT="$ROOT/android/core/build/install/core/bin/core"
fi

"$RX" --headless --port $TESTPORT >"$LOG" 2>&1 &
RXPID=$!
trap 'kill $RXPID 2>/dev/null; rm -rf "$STATE"' EXIT
sleep 2
CODE=$(grep -m1 '^CODE' "$LOG" | awk '{print $2}')
[ -n "$CODE" ] || { echo "receiver did not start"; cat "$LOG"; exit 1; }

fail=0
expect() { # name, condition result
  if [ "$2" = "0" ]; then echo "ok    $1"; else echo "FAIL  $1"; fail=1; fi
}

"$CLIENT" client 127.0.0.1 $TESTPORT AAAAAAAA "$STATE" >"$STATE/out1" 2>&1
grep -q "RESULT rejected" "$STATE/out1"; expect "wrong code is rejected" $?

# A wrong code may have changed the code only after 3 tries: still the same here.
"$CLIENT" client 127.0.0.1 $TESTPORT "$CODE" "$STATE" >"$STATE/out2" 2>&1
grep -q "RESULT accepted paired=true" "$STATE/out2"; expect "right code pairs" $?
sleep 1
grep -q "PAIRED" "$LOG"; expect "receiver logs the pairing" $?
grep -q "STATS video=3 audio=5 refused=1" "$LOG"; expect "3 video + 5 audio decrypted, 1 tampered packet refused" $?
NEWCODE=$(grep '^CODE' "$LOG" | tail -1 | awk '{print $2}')
[ "$NEWCODE" != "$CODE" ]; expect "code changes after pairing" $?

"$CLIENT" client 127.0.0.1 $TESTPORT - "$STATE" >"$STATE/out3" 2>&1
grep -q "RESULT accepted paired=false" "$STATE/out3"; expect "saved key reconnects without a code" $?
grep -q "RESUMED" "$LOG"; expect "receiver logs the resume" $?

"$CLIENT" client 127.0.0.1 $TESTPORT "$CODE" "$STATE" >"$STATE/out4" 2>&1
# The old code is no longer valid for a NEW phone, but this phone has a saved key, so it still gets in.
grep -q "RESULT accepted" "$STATE/out4"; expect "paired phone still connects" $?

# Phone as display: the Mac encodes a test picture, seals it with the display key, the phone checks it.
for MODE in extend mirror; do
  "$CLIENT" client 127.0.0.1 $TESTPORT - "$STATE" display 20 $MODE >"$STATE/out-$MODE" 2>&1
  grep -q "RESULT display frames=20 sps=true idr=true" "$STATE/out-$MODE"
  expect "display $MODE: 20 encrypted H.264 frames reach the phone, with SPS and a key frame" $?
done
sleep 1
grep -q "^TOUCH 0 0.25 0.50" "$LOG" && grep -q "^TOUCH 2 0.25 0.50" "$LOG"; expect "display: touches from the phone reach the Mac" $?
grep -q "^KEYREQ" "$LOG"; expect "display: key frame request reaches the Mac" $?

[ $fail = 0 ] && echo "all interop checks passed" || { echo "--- receiver log ---"; cat "$LOG"; }
exit $fail
