#!/usr/bin/env bash
# Run inside an isolated environment with LEAN_PATH set to the rebuilt
# TreeResults closure and its pinned dependencies. See the alignment audit.
set -euo pipefail
cd "$(dirname "$0")"
lean=${LEAN:-lean}
"$lean" --version | grep -F 'version 4.19.0,'
control=${1:?path to the staged ChangedBoundary.lean}
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
export LEAN_PATH="$work:${LEAN_PATH:?set LEAN_PATH to the replay objects}"
"$lean" -j1 -o "$work/ConditionalGrid.olean" ConditionalGrid.lean
"$lean" -j1 -o "$work/AffineGrid.olean" AffineGrid.lean
"$lean" -j1 -o "$work/TowerReduction.olean" TowerReduction.lean
"$lean" -j1 TreeGrid.lean 2>&1 | tee "$work/linked.log"
if grep -Eq 'sorryAx|warning:|error:' "$work/linked.log"; then exit 1; fi
for theorem in Unbound.ConditionalGrid.{reducedTree,treeAlignment,treeDivisor,alternateAlignment,scaledPage,scaledPageWithResidual,gridCannotIdentify,small} JointReview.{common,boundary}; do
    grep -Fxq "'$theorem' depends on axioms: [propext, Classical.choice, Quot.sound]" "$work/linked.log"
done
if "$lean" -j1 "$control" > "$work/control.log" 2>&1; then
    echo "Wrong digit threshold accepted" >&2
    exit 1
fi
cat "$work/control.log"
grep -Fiq 'type mismatch' "$work/control.log"
grep -Fq 'JointReview.common' "$work/control.log"
grep -Fq 'k + 4' "$work/control.log"
grep -Fq 'k + 3' "$work/control.log"
echo "Rejected the altered precision boundary"
