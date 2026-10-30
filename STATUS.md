# STATUS (cap: 150 lines — `M2`)

**Phase:** 4 — Worldgen over logical coordinates · **State:** implementation started; Phase 3 human acceptance is recorded in `acceptance/phase3.md` (2026-10-29).
Update this file with evidence pointers, not prose. Run `python3 scripts/gate.py <N>` and paste the summary line.

## Phase table

| Phase | Machine | Human gate | Evidence |
|---|---|---|---|
| 0 Ground truth & harness | **PASS** (14 pass, 0 fail, 0 todo) | n/a | `gates/results/phase0.json` |
| 1 Logical core | **PASS** (16 pass, 0 fail, 0 todo) | n/a | `gates/results/phase1.json` |
| 2 Pager | **PASS** (15 pass, 0 fail, 0 todo) | n/a | `gates/results/phase2.json`, `crash_fuzz.json` |
| 3 Frame & rebase engine | recorded **PASS** (16 pass, 0 fail, 0 todo) | **ACCEPTED** (Kyoki) | `acceptance/phase3.md`; report-provenance gaps below |
| 4 Worldgen over logical coords | in progress | n/a | `GATES.md` P4.1–P4.8 |
| 5 Gameplay systems | not started | pending | — |
| 6 Seamless client | not started | pending | — |
| 7 Multiplayer | not started | pending | — |
| 8 Soak & release | not started | pending | — |

## Last gate summary

`GATE 4: FAIL (11 pass, 5 fail, 0 todo) | human gate: n/a` — `build/gates/phase4/run-j32lb7df/`, 2026-10-30. Previous Phase 3 machine PASS and human acceptance remain recorded separately.

- Stamp-based translate-on-read: every stored chunk carries the physical chunk it was written at; reads shift by the difference. Storage key comes from the live frame.
- Rebase flow: journal, park players in `unbound_limbo:limbo`, clear forced chunks, drain, flush, commit, purge, re-force, restore, delete journal. Single commit point `LiveFrame.commit`.
- Killed (SIGKILL) and recovered at all 10 journal boundaries (P3.5). 100 random rebases (P3.3). Vertical rebase while falling (P3.7). Reopen at nonzero frame, 8/8 loops (P3.4).
- Real bug found and fixed: a chunk save queued before a rebase could run after the commit and land under the wrong key (~1 in 4 reopen runs). `drain()` now waits until the chunk storage reports nothing pending.
- Production mixins: see M3 line in the gate output (budget 60).

## Phase 4 decisions (Kyoki, 2026-10-29)

- Fresh worlds are allowed; existing saves are not migration targets.
- Preserve natural cliffs; P4.3 measures artificial seam discontinuities (D21).
- Preserve vanilla's first 128 stronghold candidates and extend rings outward (D22).

## Known gaps (not hidden)

- Vertical slab windows overlap in logical Y; edits in the overlap margin are frame-local (D19).
- Tall dimensions cost ~10x memory per chunk; heap ran out at -Xmx2g with ~1024 tall chunks (D17).
- A visible rebase parks players in a limbo dimension for its duration (no seamless client until Phase 6).
- Auto-rebase has an off switch (`RebaseEngine.setAutoEnabled`), used by tests.
- One unexplained `ConcurrentModificationException` in an IO worker seen in two gate runs (not failing; see `WALL_OF_SHAME.md`).
- Phase 3 fixtures use ruined portals (not villages) and compare sentinel entities only (see `WALL_OF_SHAME.md`).
- Void and safe-nonvoid live elision/restart tests passed (`run-0nyk5vul`); default aquifer terrain and uncertain chunks persist. Immutable baselines exclude pending work/entities/BEs/referenced starts. All eight default-terrain probe candidates were conservatively rejected. ARCHIVE tier not built; edge writes beyond +-30M dropped (D15).
- Latest Java 17 build/unit verification: 307 cases, 0 failed, 0 skipped (`build/gates/phase4/run-ac6f0qab/unit-xml/`).
- Gate report provenance fixed: unique invocation/lifetime archives, explicit checker routing, filtered completions excluded; 9 Python regressions pass. Main Phase 3 report is archived.
- P3 chaos uses horizontal axes only; tick assertions are incomplete. These are coverage gaps, not new proof of all-axis/tick preservation.

## Next action

Direct1,000framepairs PASS on cbad4b7 (1209.777s), zero source drift333files; all former failures covered. Freeze production and run python3 scripts/gate.py4, including final-source statistics/restarts/benchmark. Phase4 is not complete until that full gate passes.

## Phase 4 evidence

- Focused production-backed checks: atlas/rings/strata 14 cases; feature noise 2; stronghold adapter 2; pristine classifier 7; entity constructors 5; tick ordering 4. Zero failures/skips in their latest targeted runs (`build/gates/phase4-*.log`).
- First live probes found repeated stronghold discovery, lifecycle mismatch and unstable vanilla tick serialization; diagnosed and fixed in production. Failed logs and raw snapshots retained (`WALL_OF_SHAME.md`). No Phase 4 gate is claimed complete yet.
- Isolated feature-owner probe PASS (22.556 s); complete source-column projection now passes strict adjacent-slab block/biome/SKY/BLOCK/entity overlap (67.671 s, `build/gates/phase4-canonical-vertical-live-junit.xml`). Source review exposed missing mutated structure-piece metadata; generic geometry/metadata correction in progress.
- Focused canonical source/ownership/baseline suite: 41 tests, zero failures/skips; includes 640 village API equivalence cases (28 nonempty / 612 rejected), `build/gates/phase4-canonical-source-focused-xml/`.
- Structure metadata/environment/geometry suite: 14 tests, zero failures/skips; archaeology seed tests: 2 PASS. Safe nonvoid elision/regeneration beside saved edits PASS (17.631 s); second-JVM proof pending. Strict real four-chunk temple comparison PASS (33.639 s, `build/gates/phase4-logical-temple-live-junit.xml`).
- First completion gate stopped intentionally (143) during M1 after source audit found missing early projected STARTS and omitted monument room reconstruction. Both fixed; focused native monument/projection/metadata/pristine suite: 24 cases, zero failures/skips (`build/gates/phase4-monument-reference-focused-fixed-xml/`). Interrupted gate: `build/gates/phase4/run-xmbxrkoz/`.

| Check | Current evidence (full gate pending) |
|---|---|
| P4.1 | Direct1,000pairs PASS (1209.777s), cbad4b7, zero drift; native lifecycle/light regressions PASS; formal whole gate pending |
| P4.2 | Latest live test PASS: 0 and signed 10^6/10^9/10^12/10^30 in three independent stores; invocation has other failures |
| P4.3 | Latest kernel and live overlaps PASS: 10,000 boundaries/628 corners; zero field/height disagreement, four server charts |
| P4.4 | Focused PASS: 50,000 samples/population, near p=0.41927265, far p=0.81900966 |
| P4.5 | Focused PASS (5m10s): exact village optimization retains all fixed counts; `build/gates/phase4-structure-optimized-xml/` |
| P4.6 | Inner goldens, lazy rings, bounded native outer adjustment and exact charts PASS; latest live fresh STARTS PASS |
| P4.7 | Vertical/void generation + safe-nonvoid restart PASS; reverted-VOID two-JVM elision now PASS (`phase4-void-sky-fixed/`), unchanged conservative classifier |
| P4.8 | PASS: 200 matched FULL pairs, median far/near 1.029335 (`genperf-xkbefs3m`); near 2652.427 ms / far 2730.236 ms, source e5fc3a7 |

- Statistical evidence: `build/gates/phase4-production-statistics-fixed.log`, `phase4-structure-optimized.log`; failure/probe evidence: `WALL_OF_SHAME.md`. Production mixins: 60/60; spatial narrowing check passes.

- Cached FULL restoration now reconciles block-light boundaries on the native executor without regenerating edited/slab data; actual native red/green and complete projected SKY/BLOCK guard: `build/gates/phase4-restored-light-{wrapper-red,fixed}-executed.xml`, `phase4-restored-light-halo-fixed-xml/` (2 cases, zero failures/skips).

- Sparse native light allocation now has deterministic production serialization; actual gradient/geometry/two-FULL-load red/green: `build/gates/phase4-sparse-light-{red,fixed}-executed.xml`. Native values are retained; comparison bytes are not normalized.

- Actual SKY boundary/empty-column fixes: `build/gates/phase4-sky-native-{red,fixed}-executed.xml`, `phase4-empty-column-sky-red-executed.xml`, `phase4-sky-clipped-guard-fixed-xml/`; no private regeneration or test-output normalization.

- Callback-delay fix and stable FULL33 old/new native proof: `build/gates/phase4-pending-neighbor-ticket-{red,fixed}-executed.xml`; seven native scheduler units in `phase4-pending-neighbor-tick-unit-fixed-xml/`.

- Complete direct frame proof: `build/gates/phase4-frame-callback-fixed-{log,executed.xml,source-manifest.json,source-drift.json}` (1,000pairs, executed report only, zero source drift); formal full gate still required.
