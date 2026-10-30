# STATUS (cap: 150 lines — `M2`)

**Phase:** 4 — Worldgen over logical coordinates · **State:** COMPLETE. Phase 5 is next and has not started.
Phase 3 human acceptance remains recorded in `acceptance/phase3.md` (Kyoki, 2026-10-29).

## Phase table

| Phase | Machine | Human gate | Evidence |
|---|---|---|---|
| 0 Ground truth & harness | **PASS** (14 pass, 0 fail, 0 todo) | n/a | `gates/results/phase0.json` |
| 1 Logical core | **PASS** (16 pass, 0 fail, 0 todo) | n/a | `gates/results/phase1.json` |
| 2 Pager | **PASS** (15 pass, 0 fail, 0 todo) | n/a | `gates/results/phase2.json`, `crash_fuzz.json` |
| 3 Frame & rebase engine | recorded **PASS** (16 pass, 0 fail, 0 todo) | **ACCEPTED** (Kyoki) | `acceptance/phase3.md`; coverage/provenance limits below |
| 4 Worldgen over logical coords | **PASS** (16 pass, 0 fail, 0 todo) | n/a | `gates/results/phase4.json`, `build/gates/phase4/run-ceq_2hc6/` |
| 5 Gameplay systems | not started | pending | — |
| 6 Seamless client | not started | pending | — |
| 7 Multiplayer | not started | pending | — |
| 8 Soak & release | not started | pending | — |

## Last gate summary

`GATE 4: PASS (16 pass, 0 fail, 0 todo) | human gate: n/a`

- Command: `python3 scripts/gate.py 4`, Java 17; completed 2026-10-30. Tested HEAD: `b6687201736b864d6a71cdea32384136318040cd`, plus preserved preexisting acceptance/rebase files (gate records `dirty: true`).
- Retained console/result: `build/gates/phase4/run-ceq_2hc6/{gate-console.log,gate-result.json}`. Source manifest: 333 files; final `source-drift.json` is empty.
- Build: 310 unit cases, 0 failures, 0 errors, 0 skipped; `unit-xml/` and `unit-summary.json` in that invocation. Production mixins: **60/60**. Production JAR excludes test code; spatial narrowing check passes.
- Main server reports: `gametest-vkecsd2y/GAMETEST_JUNIT_WRITE.xml` (4 executed cases), `GAMETEST_JUNIT.xml` (17), all PASS. Filtered immediate completions are excluded.
- Benchmark: `build/gates/genperf-e_p7j1_7/`; 200 measured FULL pairs after 16 warm pairs, alternating 100 near-first / 100 far-first. Median near **2799.041 ms**, far **2755.986 ms**, ratio **0.984618 <= 1.10**. Raw samples, summary and executed-only XML retained.

## Phase 4 evidence

All rows refer to the successful frozen invocation above; failures and targeted red/green evidence remain in `WALL_OF_SHAME.md`.

| Check | Passing evidence |
|---|---|
| P4.1 | All 1,000 frame pairs; native straddling piece state, saved initial work, native light barriers/restores, effective SKY serialization, generation callback residence/reload. Independent direct 1,000-pair proof also retained (`phase4-frame-callback-fixed-executed.xml`) |
| P4.2 | 0 and signed 10^6 / 10^9 / 10^12 / 10^30, three independent stores, identical translated chunk/entity output |
| P4.3 | 10,000 boundaries / 628 corners; max production density/climate disagreement 0, reconstructed surface disagreement 0; four real server chart overlaps including negatives/corners |
| P4.4 | 50,000 samples/population; near-vs-vanilla p=0.419272649659449, far-vs-vanilla p=0.8190096563985357 |
| P4.5 | Near/far nonempty starts: villages 225/245, desert pyramids 1501/1465, jungle temples 2503/2504, mineshafts 4148/4117; fixed coverage, all within ±15% |
| P4.6 | Vanilla inner 128 raw-candidate goldens, lazy exact outer rings, bounded 112-block native preferred-biome adjustment (including 10^100 unit cases), fresh native STARTS in tall/partial windows |
| P4.7 | Strict adjacent-slab blocks/biomes/SKY/BLOCK/entities; default VOID at logical Y=±10^6; pristine VOID and safe nonvoid regeneration beside saved edits across two JVMs |
| P4.8 | All 200 matched near/far FULL pairs, median ratio 0.984618; `genperf-e_p7j1_7/summary.json` |

- Registered `unbound:logical` captures immutable generation context before asynchronous work; exact addressing remains in pure Java spatial code. Superregions: 2^20 blocks, 4096-block quintic border blending (D23).
- Canonical private source columns isolate feature inputs/writes and preserve native structure-piece metadata, entities, ticks and lighting before bounded projection (D25/D26).
- Cached light uses native queued boundary reconciliation; saved SKY captures effective native values. Initial generation callbacks remain relative only until native recipient activation; ordinary/established deadlines are unchanged (D24).
- Generator stamp version: **2**. Fresh worlds are allowed; existing user saves were not edited. Natural cliffs are preserved (D21); inner stronghold candidates remain with lazy additional rings (D22).

## Accepted Phase 3 work and remaining limits

- Rebase still journals, parks players in limbo, drains/flushes, commits once in `LiveFrame.commit`, purges/reloads, restores players and deletes the journal. Horizontal stamps translate on read; storage keys use the live frame.
- Recorded P3 evidence includes ten SIGKILL boundaries, 100 horizontal chaos rebases, falling vertical rebase and nonzero-frame reopen. The save-after-commit race was fixed by waiting for storage drain.
- **D19:** vertical slab windows overlap; edits in the overlap margin remain frame-local. This persistence limitation is unchanged.
- **D17:** 4064-block tall dimensions cost roughly 10x memory per chunk; about 1024 tall chunks exhausted a 2-GiB heap. View-distance/memory tuning remains relevant.
- Rebases remain visible through limbo until Phase 6; auto-rebase has a test off switch. Other accepted rebase limits remain in D20.
- P3 chaos covers horizontal axes only; tick assertions are incomplete. Fixtures use ruined portals and sentinel entities. No new all-axis/all-entity preservation claim is made.
- A prior IO-worker `ConcurrentModificationException` remains unexplained; retained in `WALL_OF_SHAME.md`. Phase 4 does not claim to resolve it.
- Live pristine elision is conservative: proven VOID and safe nonvoid baselines only. Default aquifer terrain and uncertain data persist; all eight default-terrain probes were rejected. ARCHIVE tier and HOT residency through the loader remain deferred (D14); outside-envelope handling remains D15.
- Report provenance now uses invocation/lifetime-specific archives and excludes filtered completions. Phase 3's original machine report is retained; its runtime coverage was not expanded by Phase 4.

## Next action

Phase 4 is complete. Begin Phase 5 only as the next work item: logical gameplay anchors/teleport/HUD, Nether/End baselines, portals and void policy. Seamless client transitions remain Phase 6; multiplayer remains Phase 7.
