#!/usr/bin/env bash
# Run from the repo root. The complete primitive-array experiment is a single
# supervised sequential job. Discard all partial output after any interruption.
set -euo pipefail
out=$(mktemp -d "$(realpath "${1:?existing evidence directory}")/transfer-XXXXXXXX")
echo "$out"
python3 scripts/memory_reserve.py --peak-mib 512 -- bash -euo pipefail -s -- "$out" >"$out/run.log" 2>&1 <<'SERIES' || { rc=$?; tail -15 "$out/run.log"; exit "$rc"; }
out=$1
src=scripts/lighting
probe="$src/transfer"
export MALLOC_ARENA_MAX=2 ZIG_LOCAL_CACHE_DIR="$out/local" ZIG_GLOBAL_CACHE_DIR="$out/global"
java_opts=(-XX:ActiveProcessorCount=1 -XX:+UseSerialGC -XX:ReservedCodeCacheSize=16m
           -XX:MaxMetaspaceSize=40m -Xss512k -Xshare:off -XX:-UseCompressedClassPointers
           -XX:-UseCompressedOops -XX:VMThreadStackSize=512 -XX:CompilerThreadStackSize=512
           -Xmx48m -XX:MaxDirectMemorySize=8m)
run() {
    local tag=$1
    shift
    local cmd=(prlimit --as=486539264 -- "$@")
    printf '%q ' "${cmd[@]}" >> "$out/commands.txt"
    echo >> "$out/commands.txt"
    "${cmd[@]}" > "$out/$tag.log" 2>&1
}
cpu=$(awk '/^Cpus_allowed_list:/ {print $2}' /proc/self/status | cut -d, -f1 | cut -d- -f1)
build() {
    run "$1" taskset --cpu-list "$cpu" zig build-obj -j1 -fPIC -fstrip -O ReleaseSafe \
        -fllvm -fno-compiler-rt -target x86_64-freestanding-none --dep group -Mroot="$probe/root.zig" \
        --dep jni17 -Mgroup="$2" -Mjni17=scripts/jni17.zig -femit-bin="$out/$1.o"
    run "link-$1" ld.lld --threads=1 -shared -z defs -o "$out/$1.so" "$out/$1.o"
    run "symbols-$1" nm -D --defined-only "$out/$1.so"
    grep -q ' T Java_SkyGroup_borrow$' "$out/symbols-$1.log"
    grep -q ' T Java_SkyGroup_scan$' "$out/symbols-$1.log"
}
control() {
    if run "negative-$1" java "${java_opts[@]}" -Xcheck:jni -cp "$out/main" SkyGroup "$out/$1.so"; then
        echo "undetected control $1" >&2
        exit 1
    else
        test $? -eq 1
    fi
    grep -Fq "java.lang.AssertionError: $2" "$out/negative-$1.log"
}
sha256sum "$probe/"{run.sh,SkyGroup.java,root.zig,report.py} "$src/group.zig" scripts/jni17.zig > "$out/sources"
git rev-parse HEAD > "$out/revision"
run version zig version
run runtime java "${java_opts[@]}" -version
run compile javac "${java_opts[@]/#/-J}" -proc:none --release 17 -d "$out/main" "$probe/SkyGroup.java"
sed 's/side\[dir\]/side[if (dir >= 2) 5 - dir else dir]/' "$src/group.zig" > "$out/wrong.zig"
sed '/return @intCast(count);/i\    if (count < batch.events.len) batch.events[count] ^= 1;' "$src/group.zig" > "$out/extra.zig"
build wrong "$out/wrong.zig"
control wrong "wrong ordered event"
build extra "$out/extra.zig"
control extra "unused span write"
build check "$src/group.zig"
rm -rf -- "$out/global" "$out/local"
run exact java "${java_opts[@]}" -Xcheck:jni -cp "$out/main" SkyGroup "$out/check.so"
grep -F 'sections=4096 events=3239663' "$out/exact.log"
if grep -q 'WARNING.*JNI' "$out/exact.log"; then exit 1; fi
sha256sum "$out/main/"*.class "$out/check.so" > "$out/binaries"
mkdir "$out/paired"
for tag in A1 B1 B2 A2 B3 A3 A4 B4; do
    arm=staged
    if [[ $tag == B* ]]; then arm=borrowed; fi
    run "paired/$tag" java "${java_opts[@]}" -cp "$out/main" SkyGroup "$out/check.so" "$arm"
done
sha256sum --quiet -c "$out/sources" "$out/binaries"
run report python3 "$probe/report.py" "$out/paired"
grep '^scene ' "$out/report.log"
SERIES
cat "$out/run.log"
