# STATUS

**Phase: 5 repairs, before Phase 6 live implementation. Goal active.**
Kyoki accepted Phase 5 human review on 2026-10-31, reporting broken portal ignition,
severe Normal/Amplified generation waits and visible rebases. Parity remains a blocker.
Stop after Phase 6 machine checks with a fresh rendered paused client; leave its human gate pending.
The earlier `build/` archive was deleted. Older paths below are historical references; fresh evidence is labelled.

## Phase table

| Phase | Machine | Human | Evidence |
|---|---|---|---|
| 0 Ground truth | PASS, 14/0/0 | n/a | gates/results/phase0.json |
| 1 Logical core | PASS, 16/0/0 | n/a | gates/results/phase1.json |
| 2 Pager | PASS, 15/0/0 | n/a | gates/results/phase2.json |
| 3 Frame/rebase | recorded PASS, 16/0/0; limits below | ACCEPTED | acceptance/phase3.md |
| 4 Logical generation | PASS, 16/0/0 | n/a | gates/results/phase4.json; build/gates/phase4/run-ceq_2hc6/ |
| 5 Gameplay | historical PASS; repairs/new P5.8 OPEN | ACCEPTED | acceptance/phase5.md; current evidence below |
| 6 Seamless client | prerequisites only; no live translation/protocol yet | PENDING | build/source-reads/live-rebase-inventory/inventory.md |
| 7 Multiplayer | not started | pending | stop before this phase |
| 8 Soak/release | not started | pending | — |

## Current blocker and next slice

- **P5.8 FAIL/INCOMPLETE:** actual vanilla latency/throughput parity, all four profiles,
  cold/contiguous/reload/request-to-visible, 200 alternating samples at 8/5 and 12/12.
- Historical visible diagnostic `phase5/visible-focused-wtv1r60l/` at872b048 used 313 columns/two GPU frames.
  Cold 51.686s/23.625s; adjacent 1.928s/1.031s (3 samples).
- BIOMES spill fixed replay: cold845 evaluations/845addresses/max1; all adjacent requests unique.
  Related17units/all source sets/JAR pass; `biomes-spill-full-native/`:4actual PASS, translated
  FULL/entities, straddling structures and symbolic FULL; source/runtime drift empty throughout.
- FEATURES replay removed: cold625/625owners/max1; adjacent24/24,25/25,25/25,23/23.
  Projected recipes now release redundant CARVERS centers; native-height fallback remains.
  Trusted native interpolated leaf values reuse existing32KiB table;31 focused units/all source
  sets/JAR pass in `recipe-center-interpolated-focused/`. Native8actual PASS in
  `recipe-center-interpolated-native/`, drift empty; paired parity still fails. Current CPU capture retained in `visible-profile-unbound-bq8x8ksu/`.
- Retained CPU comparison: `phase5/visible-profile-{unbound-022qnefd,vanilla-sfpazu0k}/`, runtime0/
  drift empty. Packed aquifer rollback follows022; shared-stage waits are owner-backed, C2 load significant.
- Complete known native bands now use native LIGHT without private solve/import/edge repair
  when fresh and fully inside both halos. A thin INITIALIZE hook readies source AIR rows before
  the existing native barrier; Amplified high terrain cannot shadow those rows. Custom/clipped/
  loaded cases retain fallback. Native geometry and unsaved neighboring light stay authoritative.
- `phase6/sparse-source-readiness-red/`:2 actual/1 expected sparse-storage failure retained.
  Corrected `sparse-source-readiness-focused/`:37 actual PASS/all source sets/JAR/drift empty.
  `sparse-source-readiness-native/`:4 actual PASS/source/runtime drift empty; complete Amplified
  oracle, Normal unsaved-neighbor oracle and own-NOISE admission. Extra readiness now applies
  only to SKY with finite upper domain/positive extension; native BLOCK/Normal stay sparse.
  Existing exact biome invocation counters now separate from NOISE addresses. Earlier full native
  regression evidence remains in `complete-source-native-regressions/`; parity timing is still OPEN.
- Exact native1/2 sampler-chain traversal:20units/all source sets/JAR pass in
  `phase6/native-chain-focused/`; native8actual PASS in `native-chain-native/`, drift empty.
- Aquifer packed-key experiment rejected after current CPU regression; former native selection restored.
  `aquifer-selection-rollback-focused/`:13actual PASS/all source sets/JAR/drift empty. Seed21units/native8actual PASS in
  `aquifer-seed-native/`, drift empty. Native interpolation23units/all source sets/JAR pass in
  `native-interpolation-focused/`. Lazy population native2actual PASS in
  `population-lazy-native/`; FULL/interpolation8actual PASS in `population-lazy-full-native/`,
  source/runtime drift empty. Fresh paired timing still red; no isolated elapsed gain established. Rollback installed3actual PASS in `aquifer-selection-rollback-native/`, drift empty; paired timing next.
- Post-cap audit found no active count checker or additional omitted Phase 5 hooks.
- Population BIOMES-only demand uses full native raw/feature callback proof; unknown graphs retain
  merged reads. `population-biomes-focused/`:7actual PASS/all source sets/JAR; installed
  `population-biomes-native/`:9actual PASS/drift empty. Paired timing red; halo extent unchanged.
- Native staging flight/ground race diagnosed; packet order alone failed. Untimed START_CLIENT_TICK
  motion hold releases before first grant. `staging-motion-compile/`:both client sets compile0; one-pair `visible-focused-ej1mjzev/` complete/drift empty.
- `phase5/vanilla-parity-nzbk0r9_/`:Normal8/5,16warm/6measured+real reload complete/drift empty.
  Generation medians1.8963s/4.4038s favor logical; reload741.0ms/141.3ms FAIL, all generation calls0.
  Reload profile `phase5/server-reload-profile-unbound-yxsjxuu3/`:native LIGHT/edge repair119/308 CPU
  samples across17requests, no private preparation/solve; dispatch fallback sampled.
  `phase5/vanilla-parity-qwlrlxa8/`:3 diagnostic contiguous targets reload from their writer's exact
  coordinates with zero generation. All target leases rejected because 6–7 neighbors are partial;
  no missing owner observed. SKY edge repair shares published section reads, with 4 units and
  6 actual native cases PASS in `phase5/saved-edge-section-{focused,native}/`. Remapped JAR passes M4.
- Latest `phase5/vanilla-parity-mh59o5d_/`:16 warmups/6 measured Normal8/5 contiguous and restart.
  Generation medians282.1ms/101.5ms, reload85.6ms/1.6ms, zero reload generation. P5.8 remains open.
- Shared column reads: 104 routes reduced to 3, 61 unit/both native lifetimes PASS in `phase5/shared-column-read-*/`.
- Latest matched restart `phase5/shared-column-read-parity/`: median 64.7ms/1.35ms, p95 79.4ms/1.78ms, zero generation.
- `phase5/stage-deferred-spill-parity/`: four-profile contiguous median 2.47–3.26× vanilla, deferred spill reverted. Direct structure-reference lookup: 19 unit/8 native PASS in `phase5/native-reference-bounds-*`. D28 exception pending.
- Required 200-sample/all-profile/client parity and complete Phase 5 gate precede Phase 6.

## Current repairs and evidence

| Area | Implemented / evidence under build/gates/phase6 unless noted |
|---|---|
| P5.1/2 | Exact scalable travel/recovery, packet/HUD paging; prior completed gate below |
| P5.3 anchors | Prior two-JVM home/bed/login/lodestone/map persistence retained |
| Recovery compass omission | `recovery-compass-native-red/` reproduces missing logical direction after real death/remote respawn; `recovery-compass-native-green/`:2 actual PASS, source/runtime drift empty; exact symbolic death anchor, native replacement, player-file save/read, return travel and native death controls;3 direction units pass |
| P5.4 ignition | Actual survival flint/charge, both orientations, unsupported/invalid/far frames; normally lit outbound/return travel pass in `canonical-native-green/` |
| P5.5/6 dimensions | Prior Nether/End1000-pair/occupied/restart, native gateways/fight/entity transit, all terrain profiles and symbolic FULL output pass in completed gate |
| P5.7 catch-up | Native furnace/crop oracles, saved elapsed clocks, pending piston events retained |
| Cap follow-through | No mixin limit; M3 retired without renumbering; hooks thin. POI, piston events, containers/maps/raids, spawners, criteria, dimension properties/music, fluid colors, slime predicates, beacons and recovery compass have concrete repairs; historical cap causation is not assumed |
| Shared native template cache | Natural parallel ocean-ruin CME reproduced; per-palette lazy publication fixed. Four focused native concurrency/semantics units +5 native integration cases pass; failed natural client workload now completes in zukcqvl6 |
| Exact climate reuse | Native quart whole-leaf cache, unchanged atlas blend/order;24 related units/5 native cases, then4 sampling-lifetime guard tests pass. Final guard also runs in completed zukcqvl6 |
| Generation allocation/ownership | Shared immutable stages, private ordered feature writes, COW palettes, own-CARVERS admission, completed LIGHT/population spill, coalesced background canonical IO and final-tree publication; targeted evidence/history in WALL_OF_SHAME.md |
| Vertical packed sections | `vertical-palette-focused/`:22/23 PASS (bad marker setup); corrected6 scalar/count/identity cases PASS in `vertical-palette-fixture-corrected/`. Related nine-case native integration passes below; no timing claim |
| Feature postprocessing | `post-prefix-focused/`:20 actual PASS/all source sets/JAR. Primitive native-prefix diff preserves duplicates/order, owned baseline and custom iterator fallback. `post-prefix-native/`:4 actual PASS/source/runtime drift empty; saved pending queue, translated and symbolic FULL/entities |
| Population LIGHT on demand | `population-direct-sky-native/`:4 actual PASS/source/runtime drift empty. Real sunlit animals match eager native NBT/order with zero private solves; shaded animals use one exact fallback. Generic/eager APIs unchanged; translated/symbolic FULL entities retained |
| Native lighting | `light-notification-native/`10 actual PASS; `fresh-light-final-native/`10 actual PASS, independent BLOCK/SKY/restored/fresh/serialization oracles. FULL33/INIT34 fixture residency is explicit; no sleeps/retry-based pass |
| Header/seed allocations | `allocation-removals-focused/`50 units and `allocation-removals-native/`2+8 native cases over2 JVMs PASS;9 saved FULL owners regenerate zero stages, all vertical profiles and symbolic equality retained |

## Last complete gate — historical, before review defects/new P5.8

`GATE 5: PASS (15 pass, 0 fail, 0 todo) | human gate: PENDING`

- Java17, command `python3 scripts/gate.py 5`, tested ed2b94b59ec7cf1aa0f80d816a37048dcdec94d3.
  Archive `build/gates/phase5/run-823qk5qw/`, frozen-o7r0uarn; runner0/source drift empty.
- 418 unit tests,4 actual native writer cases/24 verifier cases pass. Filtered complete() entries
  are excluded. Nether and End each include1000 strict FULL/generated-entity pairs and three
  occupied1024-cell photographs. Full build1h41m27s; baseline native case5575.593s.
- Phase4 archive run-ceq_2hc6 retains1000 frame pairs, magnitudes through10^30,10000 seam
  boundaries/628 corners (zero density/climate/surface disagreement), real overlaps, biome/structure/
  stronghold/vertical checks,200 near/far pairs (median ratio0.984618). Atlas seed version2;
  current content/pager revision4. Natural cliffs and square lazy outer stronghold rings approved.

## Accepted decisions and limits that remain open

- Existing saves untouched; fresh worlds are allowed. Four original dirty files remain byte-identical
  to `build/gates/phase6/user-changes-before.json`: phase3 acceptance/result and RebaseFixture/RebaseGameTest.
- Logical axes remain exact paged/symbolic values in spatial; vanilla physical positions stay bounded.
  No logical build floor/ceiling or bedrock barriers, no void damage. Normal Overworld extends
  underground; Amplified also extends upward; Nether extends both ways; End terrain plus vertical void.
- Canonical storage format2, section owners/body/header/roof/catalog/clocks and saved-light leases
  have targeted/native/restart proofs. **D19 is not closed:** occupied live translation still absent.
- Production/full-height worlds still use4064 blocks;1536 canonical paging is opt-in until safe
  live translation exists. D17 bulk A/B uses512 blocks, not254-section production volume.
- Approved new window1536[-768,768), six256 pages, shift256 at absY128; prefetch64 plus velocity/
  measured latency. Retain five pages, prepare incoming strip fully, fence unsaved edits and old jobs.
  Logical Y unit2048 unchanged; frame page offset/storage versions separate; no automatic save conversion.
- Accepted P3 still journals, parks in limbo, drains/flushes, commits, purges/reloads and restores.
  It is **not seamless**. Chaos covers horizontal axes only; tick comparisons remain incomplete.
  The older unexplained IO-worker CME is distinct from the diagnosed/fixed native template race.
- Pristine elision stays conservative; uncertain/default aquifer terrain persists. ARCHIVE/HOT loader
  integration and outside-envelope cases retain D14/D15 limits. No broadened completion claims.

## Phase 6 work after the Phase 5 gate

- First one real horizontal retained-working-set transaction, then signed XYZ/diagonals: chunks,
  holders/entities/passengers/containers/tickets/light/ticks/POIs/tracking/registered state retain
  identities and exact state. Async incoming preparation and old-job fences; one server commit,
  no movement limbo, teleport, unload/reload or synchronous whole-world save; crash old-or-new.
- Audit `build/source-reads/runtime-height-gameplay-audit/`: live Phantom targets and Drowned Y plane
  need generic in-place bindings; saved NBT is insufficient. Client precipitation needs owning chart.
  Native sky-darkness and cloud-plane/phase hooks also need authoritative client-frame coordinates.
- Ordered transaction/predecessor/ack protocol, bounded deltas, stale/duplicate/order tests and
  movement/interaction fences. Client translates current/previous positions, meshes/chunks,
  particles/sounds/projectiles/leashes without mesh-clearing origin setters.
- Twenty real scripted transactions plus automatic crossings, camera residual<=0.001, visible
  coverage/no entity pops, all approved gameplay/movement modes, vertical edits/restart recovery.
  Actual vanilla renderer, Sodium0.5.13, Sodium+Iris1.7.6 remain pending; final rendered paused review.
- Full failure history and detailed evidence: `WALL_OF_SHAME.md`. Never substitute this summary
  or focused replays for complete gates and required human acceptance.
