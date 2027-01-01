#!/usr/bin/env bash
# Run from the root after testClasses under memory_reserve.py. Java 17 only.
# Both classpaths use this build except for the single named source under comparison.
set -euo pipefail
out=$1
baseline=$2
candidate=$3
mkdir "$out"
workload=scripts/phase_probe/TreePhaseProbe.java
cp -p "$workload" "$out/"
java -version 2> "$out/java.log"
git rev-parse HEAD > "$out/revision"
git diff -- src/main/java/dev/kyoki/unbound/spatial > "$out/production.patch"
classes=build/classes/java/main
sha256sum "$classes"/dev/kyoki/unbound/spatial/*.class > "$out/inputs.sha256"
for variant in A B; do
    source=$baseline
    if [[ $variant = B ]];then source=$candidate;fi
    mkdir "$out/$variant"
    cp "$source" "$out/$variant/GridResidues.java"
    javac -proc:none -J-Xmx128m --release 17 -cp "$classes" -d "$out/$variant" \
        "$out/$variant/GridResidues.java" "$out/TreePhaseProbe.java"
done
for i in 1A 2B 3B 4A 5B 6A 7A 8B; do
    echo "$i"
    java -Xmx192m -XX:ActiveProcessorCount=2 -cp "$out/${i:1}:$classes" \
        dev.kyoki.unbound.spatial.TreePhaseProbe > "$out/$i.log" 2>&1 || { tail -15 "$out/$i.log"; exit 1; }
done
sha256sum --quiet --check "$out/inputs.sha256"
python3 scripts/phase_probe/summary.py "$out" | tee "$out/summary.log"
