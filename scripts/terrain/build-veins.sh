#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
mkdir -p build/terrain
export ZIG_LOCAL_CACHE_DIR="$PWD/build/ram/zig-cache"
export ZIG_GLOBAL_CACHE_DIR="$PWD/build/ram/zig-global"
zig build-lib -dynamic -O ReleaseSafe scripts/terrain/veins.zig -femit-bin="$PWD/build/terrain/libveins.so"
sha256sum build/terrain/libveins.so
