#!/usr/bin/env bash
# Compile the engine and the desktop test tool with plain javac (JDK 17+).
set -euo pipefail
cd "$(dirname "$0")/.."
rm -rf build/desktop && mkdir -p build/desktop
javac --release 17 -d build/desktop \
  $(find engine/src/main/java desktop/src/main/java -name '*.java')
echo "built: java -cp build/desktop com.navyasree.nsw.desktop.Main photo.jpg outDir [mask.png|-] [widthMm] [colors]"
