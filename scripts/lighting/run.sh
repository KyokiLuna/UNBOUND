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
{ date; git rev-parse HEAD; git status --short; uname -srmo; sha256sum "$src/"*.* "$dir/cp"; } > "$dir/inputs"
guard java 256 java -version
guard zig 256 zig version
guard compile 1024 javac -J-Xmx384m -proc:none --release 17 -cp "$(cat "$dir/cp")" -d "$dir" "$src/SkyBatch.java"
args=(java -XX:ActiveProcessorCount=2 -Xmx128m -XX:+UseSerialGC -cp "$dir:$(cat "$dir/cp")" SkyBatch)
guard reference 768 "${args[@]}" java
# Deliberately swap the east/west event bits. The reference must detect the wrong queue.
sed 's/side\[dir\]/side[if (dir >= 2) 5 - dir else dir]/' "$src/sky.zig" > "$dir/wrong.zig"
cmp -s "$src/sky.zig" "$dir/wrong.zig" && exit 1
guard altered 2048 zig build-lib -dynamic -O ReleaseSafe -femit-bin="$dir/wrong.so" "$dir/wrong.zig"
if guard negative 768 "${args[@]}" check "$(realpath "$dir/wrong.so")"; then exit 1; fi
grep -Fq 'java.lang.AssertionError: section ' "$dir/negative.log"
# Keep the returned count and all visible results correct, but touch one unused slot.
sed '/return @intCast(count);/i\    if (count < batch.events.len) batch.events[count] ^= 1;' "$src/sky.zig" > "$dir/extra.zig"
cmp -s "$src/sky.zig" "$dir/extra.zig" && exit 1
guard extra 2048 zig build-lib -dynamic -O ReleaseSafe -femit-bin="$dir/extra.so" "$dir/extra.zig"
if guard negative-write 768 "${args[@]}" check "$(realpath "$dir/extra.so")"; then exit 1; fi
grep -Fq 'java.lang.AssertionError: unexpected write at ' "$dir/negative-write.log"
guard kernel 2048 zig build-lib -dynamic -O ReleaseSafe -femit-bin="$dir/libsky.so" "$src/sky.zig"
guard exact 768 "${args[@]}" check "$(realpath "$dir/libsky.so")"
grep -F 'exact sections=4096 events=' "$dir/exact.log"
guard cost 768 python3 "$src/measure.py" "$dir"
tail -11 "$dir/cost.log"
