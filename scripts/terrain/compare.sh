#!/usr/bin/env bash
# Run after compileJava, through scripts/memory_reserve.py.
set -euo pipefail
cd "$(dirname "$0")/../.."
jdk=${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}
mkdir -p build/terrain
out=$(mktemp -d "$PWD/build/terrain/compare-XXXXXXXX")
echo "$out"
export ZIG_LOCAL_CACHE_DIR="$PWD/build/ram/zig-cache"
export ZIG_GLOBAL_CACHE_DIR="$PWD/build/ram/zig-global"
zig version
"$jdk/bin/javac" -J-Xmx96m -cp build/classes/java/main -d "$out" scripts/terrain/TerrainBatch.java
zig build-lib -dynamic -lc -O ReleaseFast -I"$jdk/include" -I"$jdk/include/linux" \
    scripts/terrain/grid.zig scripts/terrain/grid_jni.c -femit-bin="$out/libterrain.so"
"$jdk/bin/java" -XX:ActiveProcessorCount=2 -Xms96m -Xmx128m -cp "$out:build/classes/java/main" \
    TerrainBatch "$out/libterrain.so" | tee "$out/results.txt"
