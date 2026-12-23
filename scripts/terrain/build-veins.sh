#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
jdk=${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}
mkdir -p build/terrain
export ZIG_LOCAL_CACHE_DIR="$PWD/build/ram/zig-cache"
export ZIG_GLOBAL_CACHE_DIR="$PWD/build/ram/zig-global"
zig build-lib -dynamic -lc -O ReleaseFast -I"$jdk/include" -I"$jdk/include/linux" \
    scripts/terrain/veins.zig scripts/terrain/veins_jni.c -femit-bin="$PWD/build/terrain/libveins.so"
sha256sum build/terrain/libveins.so
