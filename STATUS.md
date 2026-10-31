# STATUS (cap: 150 lines — `M2`)

**Phase:** 5 — Gameplay systems · **State:** IN PROGRESS. Phase 4 is complete; stop at Phase 5 human review with a fresh client ready.
Phase 3 human acceptance remains recorded in `acceptance/phase3.md` (Kyoki, 2026-10-29).

## Phase table

| Phase | Machine | Human gate | Evidence |
|---|---|---|---|
| 0 Ground truth & harness | **PASS** (14 pass, 0 fail, 0 todo) | n/a | `gates/results/phase0.json` |
| 1 Logical core | **PASS** (16 pass, 0 fail, 0 todo) | n/a | `gates/results/phase1.json` |
| 2 Pager | **PASS** (15 pass, 0 fail, 0 todo) | n/a | `gates/results/phase2.json`, `crash_fuzz.json` |
| 3 Frame & rebase engine | recorded **PASS** (16 pass, 0 fail, 0 todo) | **ACCEPTED** (Kyoki) | `acceptance/phase3.md`; coverage/provenance limits below |
| 4 Worldgen over logical coords | **PASS** (16 pass, 0 fail, 0 todo) | n/a | `gates/results/phase4.json`, `build/gates/phase4/run-ceq_2hc6/` |
| 5 Gameplay systems | **FAIL** (9 pass, 6 fail, 0 todo; shared native prerequisite) | **PENDING** (Kyoki review required) | `build/gates/phase5/` |
| 6 Seamless client | not started | pending | — |
| 7 Multiplayer | not started | pending | — |
| 8 Soak & release | not started | pending | — |

## Last gate summary

`GATE 5: FAIL (9 pass, 6 fail, 0 todo) | human gate: PENDING`

- Command: `python3 scripts/gate.py 5`, Java17; frozen HEAD `d617c7d`. Invocation `build/gates/phase5/run-1ctakdpp/`; source/build/unit artifacts and empty source drift retained in `frozen-y455r4cm/`.
- All8meta checks and417actual units pass (92XML,0failed/skipped); exactly4writer cases pass. After the saved native baseline failure was confirmed, its JVM was deliberately stopped withSIGTERM; no final verifyXML or completed verify lifetime is claimed.
- Saved native failure book proves new `nether FULL frame pair 146: generated NBT differs in [sections]`, executionindex2 (thirdentry), A(1027,1016)/B(-7165,9208). Exactly70BLOCK nibbles differ, allA>B,maxdelta6; blocks/biomes/SKY/otherNBT match. `frozen-y455r4cm/pair146-analysis/` retains every value. Current nine-neighbor saved records are absent; older geometry controls suggest an enclosed-lava light leak, not yet a proven current cause.
- Originalpair200 now passes its exact68entry replay (`single-sw13nn0x/`,653.585s). The71entry replay also passes but the complete gate still reproduces474; narrow replay success does not establish full-volume success.
- Earlier lease-handoff diagnosis was corrected from native failure books. Completion-owned leases retain independent red/green evidence; later fixture admission alone never proves a lease defect.

## Phase 5 progress (targeted evidence; full gate failed as recorded above)

| Check | Current evidence / remaining work |
|---|---|
| P5.1 | Actual command/player passes signed logical travel through 10^100; injected post-commit travel recovery passes |
| P5.2 | Exact PacketByteBuf round trips pass; real HUD consumer and hold-U client entrypoint implemented |
| P5.3 | Both JVM lifetimes pass: exact login, native bed respawn, home/spawn, held lodestone compass and map persistence; native player membership checked throughout parking |
| P5.4 | 100,000 exact portal round trips pass; actual far Nether/End block collisions and dragon-fight pause/resume pass |
| P5.5 | Native void controls, real 15-second recall and mid-fall unstick pass; native gateway and two-JVM passenger transit pass, including two rollback boundaries |
| P5.6 | Earlier Nether/End four-pair and occupied2x2 smokes and restart persistence pass. Generic HOME and symbolic FULL targeted proofs pass; originalpair200 replay is green; full baseline now fails at thirdpair146BLOCK light, with no completed verifyXML in the latest run |
| P5.7 | Native furnace boundary oracle, unchanged reload/two-tick tolerance and 768-crop native distribution oracle pass |
| P5.H | PENDING. Isolated fresh survival review client compiles; launch only after machine checks, then stop for Kyoki |

- Proofs: `build/gates/phase5/{activation-green-nether-probe-executed.xml,native-gateway-crop-settled-probe-executed.xml}`; restart archives `build/gates/gametest-{v4gudsay,3w0pbg3t}/`; earlier failures retained.
- Nether/End feature windows preserve native height 256 above their 128-block noise shapes; focused projection/profile and private 42-chunk halo tests pass. Live frame bounds are unchanged.
- Final End smoke: `build/gates/phase5/single-cjd3a75x/executed.xml` (76.251s); FULL33 fixture residency and bounded native readiness diagnostics retain the original comparisons.
- Production mixins remain 60/60 after consolidating shared native targets. The review helper is a separate source set, excluded from the shipped JAR.
- D27: template-local geometry correction uses content/pager stamp 3 while retaining atlas seed version 2; accepted terrain and position-derived random identities remain stable. Unchanged focused native fixture: red `single-1xk4a9c6/`, green `single-00stlz8i/`; 12 focused units and review compilation pass. Full-scale proof pending.
- Fresh Phase 5 worlds are the supported review path; prior saves are untouched. Existing P3 and D19 limitations below remain explicit.

## Phase 4 evidence

All rows refer to `build/gates/phase4/run-ceq_2hc6/` (frozen source `b668720`); failures and targeted red/green evidence remain in `WALL_OF_SHAME.md`.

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
- Historical accepted generator stamp: **2** (current content revision4 / atlas identity2). Fresh worlds are allowed; existing user saves were not edited. Natural cliffs are preserved (D21); inner stronghold candidates remain with lazy additional rings (D22).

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

## Expanded user requirements (2026-10-30)

- No logical build floor/ceiling in +/-Y for any preset; all bedrock removed; no void damage.
- Default Overworld and all Nether presets generate varied negative-Y terrain; Nether also generates positive-Y terrain in every preset. Amplified Overworld additionally generates positive-Y terrain. End islands/arena remain, with harmless vertical void.
- Replace BigInteger/BigDecimal implementation ceilings, fixed codec fields and HUD total-size caps with exact scalable paged/symbolic values, streaming persistence/transport and bounded display work. Do not merely raise constants.
- Implement real focused slices before broad verification; preserve prior failing evidence. Terrain/numeric changes are in progress, not proved complete.
- Exact backend committed `98fbc59`: focused33 pure spatial cases pass; 18/20 first integrated cases pass, then the two diagnosed HUD/cave-corner regressions pass in a focused6-case run (`expanded-focused-{second,third}.log`). Frame and paged-store reopening pass.
- Kyoki approved square outer stronghold rings (D22) for practical exact symbolic lookup; vanilla128 remain. Native `single-mkr63q8f/` exits0: five executed cases (four requested plus harness) pass, including actual symbolic survival placement/saved frame+player, logical HOME, six-preset decode and breakable fountain respawn. Large view10 shutdown cost is retained; future fixture distances match review2.

- Current focused47-unit run passes (0 failed/skipped), including actual stronghold dispatch, >2GiB sparse log recovery, and preset codecs (`expanded-adapters-unit-xml/`). Native/review compilation passes. Exact-node weak keys remove cascading graph retention; seven core cases pass2.601s (`exact-weak-key-fixed/`). Three native lighting units pass (`expanded-interner-light-focused.log`); Amplified completes its unchanged FULL assertions; interrupted symbolic generation is retained. Captured borrow/grid regression passes1.331s after exact interval/base fixes (`exact-borrow-fixed/`); completed native symbolic FULL proof passes on f56df0c (`single-0nfwz86q/`,634.173s; two executed cases including harness). Captured position seeds pass9 direct-oracle cases and2 context/ore cases (`exact-position-seed-fixed/`, `expanded-position-context-unit-xml/`), preserving hash/Y semantics while reusing sparse offsets. Final14 placement/halo/context units and native/review compilation pass (`expanded-captured-placement-unit-xml/`);12 pure captured-grid/Anvil units pass.

- No-sky lighting now omits discarded SKY tasks/backing arrays while retaining compact BLOCK zeros. Four lighting cases pass9.737s, including the unchanged real-SKY native PRE/column-enable regression (`no-sky-lighting-unit-xml/`); this alone does not prove the residency OOM fixed.

- Native sample retirement is now real ticket aging/unload/light teardown between comparisons, yielding for entity unloads before the next sample. Focused red fails136.188s at the retirement assertion (`single-a8hnl53o/`); green passes419.416s (`single-xy2c1dp_/`), including4strict pairs/dimension, native End spike and occupied2x2 rebases both directions. Full1000/32x32 volume remains pending; no physical-disk durability is inferred from retirement alone.

- Feature recipes now have a conservative32MiB retained-byte budget per isolation alongside the existing4096entry cap; oversized recipes recompute deterministically. Four focused native-data/cache cases pass8.421s (`recipe-byte-budget-unit-xml/`), including complete contribution reconstruction after eviction. Full native proof remains required.

- Live HPROF accounts for all10033holders:6470ready unload callbacks in five earlier worlds,1354active A/B and2209primary spawn holders (`frozen-un67eb_v/heap-owner-analysis/FINDINGS.md`). Accelerated TestServer starves native unload queues at/below2000items. Current comparison retirement now gives all idle charts a native unload window; unchanged focused regression fails18.502s before and passes22.727s after (`single-m32_b6mf/`, `single-scj4yd34/`). Occupied/forced charts and primary spawn stay resident; no production ticket deletion/cache purge.

- Baseline batches preserve exactly the original first1000seeded targets and ordinals, retaining only FULL33 neighborhoods in one4x4tile until comparison, then native retirement. No block/entity ticking is enabled. Occupied photographs receive native unload windows without removing player tickets. Final focused native run `single-bz2skmi8/` exits0: harness, idle-chart regression23.404s and four adjacent strict pairs/dimension plus central End spike/occupied2x2 both-direction proof325.394s. Full1000/32x32 remains required.

- Harness lease red/green: `activeFixtureLeaseDoesNotExpire` fails0.348s on clock expiry (`single-3at9y0nv/`) and passes0.354s unchanged on native completion ownership (`single-u1nvqzq6/`); each archive has exactly2actual cases including server boot. The real GameTestState now owns admission until completion/failure; old heartbeat age is diagnostic only. Production code and the413-case unit inputs are unchanged.

- Focused lighting repair: fresh standalonepair200 passes39.112s and minimal cachedhistory passes58.131s (not originalfailure reproductions). A real native emission oracle fails9.142s before repair: newly projected east light never reaches an already-lit west column. BLOCK-only native propagation now passes all5lighting cases10.050s, including unchanged SKY/clipping guards. Original68execution prefix still fails on that first repair (`single-qr6qge09/`,652.608s).

- Queued-donor regression: correct donor arrays can be visible through `getLightSection` while native mutable storage is weak. Whole65536target field fails before repair (`queued-donor-edge-unit-actual-red-xml/`). Force only allocated, genuinely queued donor levels through the native increase; published fields are never forced. Six lighting cases pass9.498s (`queued-donor-edge-unit-source-event-xml/`), including full darkening after an actual source-change notification and queued/unallocated guard. Runtime bytecode, unlike CFR output, executes increases before queued installation. Unchanged original68pair replay passes (`single-sw13nn0x/`, actual boot+replay cases); full1000/32x32 gate remains required.

- Queued-target import regression genuinely fails on4796363 at whole-field index10943expected1/actual0 (`queued-target-import-unit-red-xml/`). A single BLOCK engine update now installs imports before edge scans; forced BLOCK sources and their two field exposures are removed. All7native-lighting units pass (`queued-target-import-unit-flush-green-xml/`), preserving SKY/clipping, full darkening and unallocated-import guards. Original71entry replay passes (`single-id9jgr_l/`, exactlyboot+replay executed), including200/474; complete gate still required.

- Source lifecycle regressions now fail independently before repair: disabled-but-initialized donor and pre-lit fresh donor plateau (`initialized-donor-and-fresh-plateau-actual-red-xml/`,8cases/2fails). Restore now activates real3x3 BLOCK source columns after imports, guarded by LIGHT_AND_DATA; fresh projections reconcile outward BLOCK boundaries. All8lighting cases pass10.072s (`initialized-donor-and-fresh-plateau-green-xml/`), including completefield/darkening, orphan-column guard, excluded-Ysources and unchangedSKY. Full integration remains required.

- Obsolete-neighbor light now has independent native red/green evidence: the unchanged48-block fixture fails both fresh and restored paths on the prior implementation (`obsolete-cage/final-fixture-red-xml/`) and all9lighting cases pass11.127s after real3x3positive-field/emitter rechecks (`obsolete-cage/final-green-xml/`). Native/review compilation passes. Excluded-Y light halos stay authoritative, compactzero sections skip scanning; actual geometry and SKY remain unchanged. The earlier no-SKY fixture incorrectly projected light into empty geometry and now includes its real floor/emitter. Full native proof remains required.

- Peer review found that real LIGHT_ONLY air and initialized empty columns also require revalidation. A removed native glowstone field now reproduces this independently: both paths fail before correction (`obsolete-cage/removed-air-source-red-xml/`, targetindex3071expected0/actual1), then all9cases pass9.964s (`owned-real-air-green-xml/`) with every existing neighbor field matching the native oracle. Native/review compilation passes; final read-only source review has no outstanding concrete issue. The intervening full gate was deliberately stopped during M1, before native startup, exit-15/drift{} (`frozen-h_cbxa8p/`); no new gate result or complete unit run is claimed.

## Next action

Run the complete Phase5 gate on final owned-air revalidation. Original3entry replay plus strict unmodified snapshots of all9existing FULL neighbors passes71.588s (`single-4frmyyl8/`, exactlyboot+replay executed); all9lighting units pass. That native replay predates the owned-air correction; final full1000sample/32x32 native timing remains unproved. Earlier focused cases were insufficient; full1000sample/32x32 counts and all snapshot fields remain required. Bulk A/B uses512blocks under D17 (32sections, not254); production/full-height and persistence worlds retain4064blocks. Then launch the fresh review client and stop for Kyoki; do not start Phase6. Seamless transitions remain Phase6; multiplayer remains Phase7.
