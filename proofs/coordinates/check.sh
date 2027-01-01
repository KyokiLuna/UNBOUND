#!/usr/bin/env bash
# Independent candidate-family arithmetic only. No dependencies on the paper's code.
set -euo pipefail
cd "$(dirname "$0")/../.."
lean=${LEAN:-lean}
src=proofs/coordinates/ConditionalGrid.lean
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
"$lean" --version
sha256sum "$src"
export LEAN_PATH="$work${LEAN_PATH:+:$LEAN_PATH}"
"$lean" -j1 -o "$work/TowerReduction.olean" proofs/coordinates/TowerReduction.lean 2>&1 | tee "$work/tower.log"
if grep -Eq 'sorryAx|warning:|error:' "$work/tower.log"; then exit 1; fi
grep -Fq "'Unbound.TowerReduction.grahamGrid' depends on axioms:" "$work/tower.log"
"$lean" -j1 proofs/coordinates/AffineGrid.lean 2>&1 | tee "$work/affine.log"
if grep -Eq 'sorryAx|warning:|error:' "$work/affine.log"; then exit 1; fi
grep -Fxq "'Unbound.affineWithResidual' depends on axioms: [propext, Quot.sound]" "$work/affine.log"
"$lean" -j1 -o "$work/ConditionalGrid.olean" "$src" 2>&1 | tee "$work/checked.log"
if grep -Eq 'sorryAx|warning:|error:' "$work/checked.log"; then exit 1; fi
grep -q "'Unbound.ConditionalGrid.towerAlignment' depends on axioms:" "$work/checked.log"
"$lean" -j1 proofs/coordinates/TowerThreshold.lean 2>&1 | tee "$work/threshold.log"
if grep -Eq 'sorryAx|warning:|error:' "$work/threshold.log"; then exit 1; fi
grep -Fxq "'Unbound.TowerThreshold.indexTranslation' does not depend on any axioms" "$work/threshold.log"
grep -Fxq "'Unbound.TowerThreshold.stableHeight' depends on axioms: [propext, Classical.choice, Quot.sound]" "$work/threshold.log"

# A chart anchored at remainder zero would silently pick the wrong page.
sed 's/x % 1536 = 1023/x % 1536 = 0/' "$src" > "$work/Wrong.lean"
if "$lean" -j1 "$work/Wrong.lean" > "$work/rejection.log" 2>&1; then
    echo "Unexpected acceptance of zero phase" >&2
    exit 1
fi
grep -q 'omega could not prove the goal' "$work/rejection.log"
echo "Rejected the zero-phase control"
python3 scripts/test_conditional_grid.py
