#!/usr/bin/env bash
# Linux / Java 17 / Zig. All native artifacts stay outside the game.
set -euo pipefail
src=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$src/../.." && pwd)
jdk=${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}
dictionary=false
fixture=()
if [[ ${1:-} == --dictionary ]]; then
    dictionary=true
    fixture=(--dictionary)
    shift
fi
if (( $# == 0 )); then
    echo "Using deterministic test fixture"
fi
mkdir -p "$root/build/ram"
out=$(mktemp -d "$root/build/ram/compare-XXXXXXXX")
echo "Diagnostic output in $out"
export ZIG_LOCAL_CACHE_DIR="$root/build/ram/zig-cache"
export ZIG_GLOBAL_CACHE_DIR="$root/build/ram/zig-global"
zig version
"$jdk/bin/javac" -J-Xmx64m -d "$out" "$src/PackBatch.java" "$src/Dictionary.java"
zig build-lib -dynamic -flld -j1 -O ReleaseFast --dep jni17 -Mroot="$src/pack.zig" \
    -Mjni17="$root/scripts/jni17.zig" -femit-bin="$out/libpack.so"
if (( $# == 0 )); then
    python3 "$src/fixture.py" "${fixture[@]}" > "$out/fixture.bin"
    set -- "$out/fixture.bin"
fi
order=(java zig)
for file in "$@"; do
    path=$(realpath "$file")
    sha256sum "$path" | tee -a "$out/corpus.txt"
    expected=
    for size in 1 16 256; do
        for impl in "${order[@]}"; do
            result=$(cd "$out" && "$jdk/bin/java" -XX:ActiveProcessorCount=2 -Xms32m -Xmx64m \
                -Dpack.dictionary="$dictionary" PackBatch "$impl" "$path" "$size")
            echo "$result" | tee -a "$out/results.txt"
            signature=${result#* sections=}
            signature=${signature%% medianMs=*}
            if [[ "$signature" != *" sum="* || "$signature" != "${expected:-$signature}" ]]; then
                echo "Section count, width or checksum mismatch for $path" >&2
                exit 1
            fi
            expected=$signature
        done
    done
    order=("${order[1]}" "${order[0]}")
done
