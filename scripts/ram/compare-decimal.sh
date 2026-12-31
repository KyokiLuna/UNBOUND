#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
source_file=src/main/java/dev/kyoki/unbound/spatial/DecimalPowerBinary.java
classes=build/classes/java/main
test -f "$classes/dev/kyoki/unbound/spatial/VerticalTerrain.class" || {
    echo "Compile main classes with JDK 17 before comparing terrain." >&2
    exit 1
}
base=$(git rev-parse --verify "${1:-5ac6866}^{commit}")
mkdir -p build/ram
dir=$(mktemp -d build/ram/decimal-terrain-XXXXXXXX)
echo "Output in $dir"
echo "$base" > "$dir/baseline"
mkdir "$dir/base" "$dir/current"
git show "$base:$source_file" > "$dir/base/DecimalPowerBinary.java"
cp "$source_file" "$dir/current/"
for version in base current; do
    python3 scripts/memory_reserve.py --peak-mib 640 -- javac -J-Xmx192m -J-XX:ActiveProcessorCount=3 \
        -cp "$classes" -d "$dir/$version" "$dir/$version/DecimalPowerBinary.java" scripts/ram/DecimalTerrain.java
done
for coordinate in '10^(10^100)' 1234; do
    for order in 'base current' 'current base'; do
        for version in $order; do
            prefix="$dir/$version/$coordinate-${order%% *}-first"
            python3 scripts/memory_reserve.py --peak-mib 896 -- java -XX:ActiveProcessorCount=3 \
                -Xmx384m -XX:+UseSerialGC -cp "$dir/$version:$classes" DecimalTerrain "$coordinate" \
                "$prefix.bin" 2>&1 | tee "$prefix.log"
            cmp "$dir/base/$coordinate-base-first.bin" "$prefix.bin"
        done
    done
    echo "PASS $coordinate 4096 identical terrain records in both orders"
done
