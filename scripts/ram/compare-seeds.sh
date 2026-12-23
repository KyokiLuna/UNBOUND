#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
source_dir=src/main/java/dev/kyoki/unbound/spatial
classes=build/classes/java/main
test -f "$classes/dev/kyoki/unbound/spatial/ExactInteger.class" || {
    echo "Compile main classes with JDK 17 before comparing seeds." >&2
    exit 1
}
base=$(git rev-parse --verify "${1:-d24aa7c}^{commit}")
mkdir -p build/ram
dir=$(mktemp -d build/ram/seed-retention-XXXXXXXX)
echo "Output in $dir"
echo "$base" > "$dir/baseline"
for version in base current; do
    mkdir "$dir/$version"
    for name in GenerationAtlas.java GenerationSeed.java; do
        if [[ $version == base ]]; then
            git show "$base:$source_dir/$name" > "$dir/$version/$name"
        else
            cp "$source_dir/$name" "$dir/$version/"
        fi
    done
    python3 scripts/memory_reserve.py --peak-mib 640 -- javac -J-Xmx128m -J-XX:ActiveProcessorCount=3 \
        -cp "$classes" -d "$dir/$version" "$dir/$version/"*.java scripts/ram/SeedRetention.java
done
for mode in LEGACY COMPACT_NUMERIC; do
    for version in current base; do
        output="$dir/$version/$mode.bin"
        python3 scripts/memory_reserve.py --peak-mib 1280 -- java -XX:ActiveProcessorCount=3 -Xmx768m \
            -cp "$dir/$version:$classes" SeedRetention "$mode" "$output" 2>&1 | tee "$dir/$version/$mode.log"
        test "$(stat -c %s "$output")" -eq 131072
    done
    cmp "$dir/base/$mode.bin" "$dir/current/$mode.bin"
    echo "PASS $mode 16384 identical seeds"
done
