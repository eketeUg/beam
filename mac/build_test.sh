#!/bin/sh
# Builds mac/build/BeamTest: the receiver as a plain binary, for the tests (--headless).
set -e
cd "$(dirname "$0")"
mkdir -p build
swiftc -O -import-objc-header Sources/CastReceiver/Bridge.h Sources/CastReceiver/*.swift -o build/BeamTest
echo "Built $(pwd)/build/BeamTest"
