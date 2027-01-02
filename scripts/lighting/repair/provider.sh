#!/usr/bin/env bash
# Run from the repo root. Each job owns its process tree and D55 reservation.
set -euo pipefail
[[ $# == 3 ]] || { echo 'expected evidence parent, test classpath file, D164 library directory' >&2; exit 2; }
out=$(mktemp -d "$(realpath "$1")/provider-XXXXXXXX")
echo "$out"
cp=$(cat "$2")
lib=$(realpath "$3")
src=scripts/lighting/repair
export MALLOC_ARENA_MAX=1
sha256sum --quiet -c "$lib/sources"
sha256sum "$src"/{RepairProbe.inc,RepairQueue.java,LiveRepair.java,stage.py,live_report.py,provider.sh} \
    scripts/lighting/engine/{Check.java,EngineProbe.inc} "$lib"/{correct,swapped}.so "$2" \
    src/main/java/dev/kyoki/unbound/worldgen/{GenerationLightQueue,GenerationLightRestore,GenerationLightSerialization,mixin/LightQueueMixin}.java \
    src/test/java/dev/kyoki/unbound/worldgen/CanonicalWindowLightingTest.java > "$out/sources"
git rev-parse HEAD > "$out/revision"
job() {
    local log=$1 peak=$2
    shift 2
    local args=(python3 scripts/memory_reserve.py --peak-mib "$peak" -- "$@")
    printf '%q ' "${args[@]}" >> "$out/commands"
    echo >> "$out/commands"
    "${args[@]}" > "$out/$log.log" 2>&1
}
compile() {
    local name=$1
    shift
    job "stage-$name" 192 python3 "$src/stage.py" "$out" "$@"
    overlay=$(sed -n '2p' "$out/stage-$name.log")
    [[ $overlay == "$out/"* && -d $overlay ]]
    job "compile-$name" 896 javac -J-Xmx256m -proc:none --release 17 -cp "$cp" -d "$overlay" \
        "$overlay"/*.java "$src"/{RepairQueue,LiveRepair}.java scripts/lighting/engine/Check.java
}
run() {
    local log=$1 library=$2 verify=$3
    shift 3
    job "$log" 1280 java -XX:ActiveProcessorCount=2 -Xmx256m -XX:+UseG1GC -XX:+ExitOnOutOfMemoryError \
        -XX:MaxDirectMemorySize=16m -XX:MaxMetaspaceSize=120m -XX:ReservedCodeCacheSize=48m \
        -Drepair.verify="$verify" -Drepair.library="$lib/$library.so" "$@" \
        -cp "$overlay:$cp" Check worldgen.RepairProbe
}
reject() {
    local name=$1
    if run "$name" "$2" true -XX:TieredStopAtLevel=1; then
        echo "undetected control $name" >&2
        exit 1
    else
        test $? -eq 1
    fi
    grep -Fq "$3" "$out/$name.log"
    grep -Eq '^RAM guard minimum passing sample after slab' "$out/$name.log"
}
compile disabled --disabled
reject disabled correct 'kernel scene 0'
compile trial
reject swapped swapped 'different SKY drain at 1 lane 1'
run exact correct true -XX:TieredStopAtLevel=1
for i in 1 2 3; do run "fork$i" correct false; done
sha256sum --quiet -c "$out/sources"
job summary 192 python3 "$src/live_report.py" "$out"/{exact,fork1,fork2,fork3}.log
cat "$out/summary.log"
