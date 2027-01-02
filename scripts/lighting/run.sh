#!/usr/bin/env bash
# Run from the project root after the clipboardClasspath Gradle task.
set -euo pipefail
src=scripts/lighting
dir=$(mktemp -d "${1:?existing evidence directory}/light-XXXXXXXX")
echo "$dir"
cp build/gates/phase5/clipboard-classpath.txt "$dir/cp"
export ZIG_LOCAL_CACHE_DIR="$dir/zig-local" ZIG_GLOBAL_CACHE_DIR="$dir/zig-global"
guard() {
    local label=$1 peak=$2
    shift 2
    local args=(python3 scripts/memory_reserve.py --peak-mib "$peak" -- "$@")
    printf '%q ' "${args[@]}" >> "$dir/commands.txt"
    echo >> "$dir/commands.txt"
    "${args[@]}" > "$dir/$label.log" 2>&1 || { tail -20 "$dir/$label.log"; return 1; }
}
{ date; git rev-parse HEAD; git status --short; uname -srmo; sha256sum "$src/"*.* scripts/jni17.zig "$dir/cp"; } > "$dir/inputs"
guard java 256 java -version
guard zig 256 zig version
entry=SkyBatch
kernel="$src/sky.zig"
failure=section
success='exact sections=4096 events='
sources=("$src/SkyBatch.java")
if [[ ${2:-} == group ]]; then
    entry=SkyGroup
    kernel="$src/group.zig"
    failure=group
    success='exact groups=256 sections=4096 events='
    sources+=("$src/SkyGroup.java")
elif [[ $# != 1 ]]; then
    echo 'expected evidence directory and optional group' >&2
    exit 1
fi
build_kernel() {
    if [[ $entry == SkyGroup ]]; then
        guard "$1" 1280 prlimit --as=1073741824 -- zig build-lib -dynamic -flld -j1 -O ReleaseSafe \
            --dep jni17 -Mroot="$2" -Mjni17=scripts/jni17.zig -femit-bin="$3"
    else
        guard "$1" 2048 zig build-lib -dynamic -O ReleaseSafe -femit-bin="$3" "$2"
    fi
}
guard compile 1024 javac -J-Xmx384m -proc:none --release 17 -cp "$(cat "$dir/cp")" -d "$dir" "${sources[@]}"
args=(java -XX:ActiveProcessorCount=2 -Xmx128m -XX:+UseSerialGC -cp "$dir:$(cat "$dir/cp")" "$entry")
guard reference 768 "${args[@]}" java
# Deliberately swap the east/west event bits. The reference must detect the wrong queue.
sed 's/side\[dir\]/side[if (dir >= 2) 5 - dir else dir]/' "$kernel" > "$dir/wrong.zig"
cmp -s "$kernel" "$dir/wrong.zig" && exit 1
build_kernel altered "$dir/wrong.zig" "$dir/wrong.so"
if guard negative 768 "${args[@]}" check "$(realpath "$dir/wrong.so")"; then exit 1; fi
grep -Fq "java.lang.AssertionError: $failure " "$dir/negative.log"
# Keep the returned count and all visible results correct, but touch one unused slot.
sed '/return @intCast(count);/i\    if (count < batch.events.len) batch.events[count] ^= 1;' "$kernel" > "$dir/extra.zig"
cmp -s "$kernel" "$dir/extra.zig" && exit 1
build_kernel extra "$dir/extra.zig" "$dir/extra.so"
if guard negative-write 768 "${args[@]}" check "$(realpath "$dir/extra.so")"; then exit 1; fi
grep -Fq 'java.lang.AssertionError: unexpected write at ' "$dir/negative-write.log"
build_kernel kernel "$kernel" "$dir/libsky.so"
guard exact 768 "${args[@]}" check "$(realpath "$dir/libsky.so")"
grep -F "$success" "$dir/exact.log"
guard cost 768 python3 "$src/measure.py" "$dir" "${@:2}"
tail -11 "$dir/cost.log"
if [[ $entry == SkyGroup ]]; then
    guard cost-long 768 python3 "$src/measure.py" "$dir" group-long
    tail -11 "$dir/cost-long.log"
fi
