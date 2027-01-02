#!/usr/bin/env bash
# Run the complete diagnostic through memory_reserve.py. Requires the M1 test runtime classpath.
set -euo pipefail
[[ $# == 2 || $# == 3 ]] || { echo "expected directory, classpath file and optional trace" >&2; exit 2; }
src=$(dirname "$(realpath "$0")")
out=$(mktemp -d "$(realpath "${1:?evidence directory}")/repair-XXXXXXXX")
echo "$out"
cp=$(cat "${2:?test classpath file}")
export ZIG_LOCAL_CACHE_DIR="$out/local" ZIG_GLOBAL_CACHE_DIR="$out/global"
sha256sum "$src"/{run.sh,repair.zig,RepairQueue.java,RepairTest.java,RepairBench.java,report.py} scripts/jni17.zig >"$out/sources"
git rev-parse HEAD >"$out/revision"
zig version
javac -J-Xmx256m -proc:none --release 17 -cp "$cp" -d "$out" "$src"/{RepairQueue,RepairTest,RepairBench}.java
build() {
    zig build-obj -j1 -fPIC -fstrip -O ReleaseSafe -fllvm -fno-compiler-rt -target x86_64-freestanding-none \
        --dep jni17 -Mroot="$2" -Mjni17=scripts/jni17.zig -femit-bin="$out/$1.o"
    ld.lld --threads=1 -shared -z defs -o "$out/$1.so" "$out/$1.o"
}
run() {
    java -XX:ActiveProcessorCount=2 -Xmx160m -XX:+UseSerialGC -XX:MaxDirectMemorySize=8m -Xcheck:jni \
        -cp "$out:$cp" dev.kyoki.unbound.worldgen.RepairTest "$out/$1.so" > "$out/$1.log" 2>&1
}
# Keep totals plausible while swapping the two packed nibbles.
sed 's/bright\[half\]/bright[1 - half]/g' "$src/repair.zig" > "$out/swapped.zig"
build swapped "$out/swapped.zig"
if run swapped; then echo "undetected nibble swap"; exit 1; fi
grep -E 'AssertionError: wrong (increase|check|counts)' "$out/swapped.log"
build correct "$src/repair.zig"
run correct || { tail -12 "$out/correct.log"; exit 1; }
if grep -qi 'WARNING.*JNI' "$out/correct.log"; then exit 1; fi
sha256sum --quiet -c "$out/sources"
grep '^sections=4443 ' "$out/correct.log"
if [[ $# == 3 ]]; then
    trace=$(realpath "$3")
    test -s "$trace"
    sha256sum "$trace" >"$out/input"
    for trial in 1 2 3; do
        java -XX:ActiveProcessorCount=2 -Xmx192m -XX:+UseG1GC -XX:MaxDirectMemorySize=16m \
            -cp "$out:$cp" dev.kyoki.unbound.worldgen.RepairBench "$out/correct.so" "$trace" > "$out/bench$trial.log"
    done
    sha256sum --quiet -c "$out/sources" "$out/input"
    python3 "$src/report.py" "$out"/bench{1,2,3}.log
fi
