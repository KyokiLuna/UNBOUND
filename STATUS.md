# STATUS (cap: 150 lines — `M2`)

**Phase:** 5 repairs → 6 seamless client · **State:** IN PROGRESS. Kyoki accepted Phase 5 human review; ignition and vanilla-speed generation are repair blockers before Phase 6.
Phase 3 human acceptance remains recorded in `acceptance/phase3.md` (Kyoki, 2026-10-29).

## Phase table

| Phase | Machine | Human gate | Evidence |
|---|---|---|---|
| 0 Ground truth & harness | **PASS** (14 pass, 0 fail, 0 todo) | n/a | `gates/results/phase0.json` |
| 1 Logical core | **PASS** (16 pass, 0 fail, 0 todo) | n/a | `gates/results/phase1.json` |
| 2 Pager | **PASS** (15 pass, 0 fail, 0 todo) | n/a | `gates/results/phase2.json`, `crash_fuzz.json` |
| 3 Frame & rebase engine | recorded **PASS** (16 pass, 0 fail, 0 todo) | **ACCEPTED** (Kyoki) | `acceptance/phase3.md`; coverage/provenance limits below |
| 4 Worldgen over logical coords | **PASS** (16 pass, 0 fail, 0 todo) | n/a | `gates/results/phase4.json`, `build/gates/phase4/run-ceq_2hc6/` |
| 5 Gameplay systems | historical **PASS**; new repairs/P5.8 pending | **ACCEPTED** (Kyoki, 2026-10-31) | `gates/results/phase5.json`, `build/gates/phase5/run-823qk5qw/` |
| 6 Seamless client | paging prerequisites in progress | pending | focused evidence below; no live/no-unload claim |
| 7 Multiplayer | not started | pending | — |
| 8 Soak & release | not started | pending | — |

## Last completed gate (historical; before review defects/new P5.8)

`GATE 5: PASS (15 pass, 0 fail, 0 todo) | human gate: PENDING`

- Command: `python3 scripts/gate.py 5`, Java 17; tested HEAD `ed2b94b59ec7cf1aa0f80d816a37048dcdec94d3`, 2026-10-31. Invocation `build/gates/phase5/run-823qk5qw/`; immutable source/build/unit/native-world artifacts in `frozen-o7r0uarn/`.
- Runner exit 0, source drift `{}`. All eight meta checks and 418 unit tests pass (92 XML files, zero failures/errors/skips). Actual executed native reports contain four writer cases and 24 verification cases, all passing; filtered completions are excluded.
- Nether and End each complete all 1,000 strict fresh FULL chunk/generated-entity frame comparisons and all three 1,024-cell occupied snapshots across positive/negative rebases. The separate native End central-spike pair also matches. Baseline native case: 5575.593s; verification build: 1h41m27s.
- Earlier pair 146/200/474 failures and unsuccessful narrow repairs remain recorded in `WALL_OF_SHAME.md` and frozen archives. Their original full-run histories now pass; later fixture admission alone is never used as pass evidence.

## Phase 5 machine evidence

| Check | Current evidence / remaining work |
|---|---|
| P5.1 | Actual command/player passes signed logical travel through 10^100; injected post-commit travel recovery passes |
| P5.2 | Exact PacketByteBuf round trips pass; real HUD consumer and hold-U client entrypoint implemented |
| P5.3 | Both JVM lifetimes pass: exact login, native bed respawn, home/spawn, held lodestone compass and map persistence; native player membership checked throughout parking |
| P5.4 | Actual survival flint-and-steel/fire-charge matrix passes: both axes, unsupported/invalid frames, far XZ/deep Y and native/End controls; normally lit outbound/return travel passes |
| P5.5 | Native void controls, real 15-second recall and mid-fall unstick pass; native gateway and two-JVM passenger transit pass, including two rollback boundaries |
| P5.6 | Full Nether/End 1,000-pair and occupied 32x32 baselines, two-JVM persistence, native template geometry, all six preset defaults, full-height D2 terrain/bedrock/End-void cases, and exact symbolic FULL chunk/entity comparison at 2^(10^100) pass |
| P5.7 | Native furnace boundary oracle, unchanged reload/two-tick tolerance and 768-crop native distribution oracle pass |
| P5.8 | TODO: matched actual-vanilla cold/contiguous FULL, reload and request-to-visible benchmarks at 8/5 and 12/12; strict latency/throughput parity |
| P5.H | ACCEPTED by Kyoki in chat on 2026-10-31, explicitly authorized transcription; portal ignition and severe Normal/Amplified generation waits remain repair blockers |

- Proofs: `build/gates/phase5/{activation-green-nether-probe-executed.xml,native-gateway-crop-settled-probe-executed.xml}`; restart archives `build/gates/gametest-{v4gudsay,3w0pbg3t}/`; earlier failures retained.
- Nether/End feature windows preserve native height 256 above their 128-block noise shapes; focused projection/profile and private 42-chunk halo tests pass. Live frame bounds are unchanged.
- Final End smoke: `build/gates/phase5/single-cjd3a75x/executed.xml` (76.251s); FULL33 fixture residency and bounded native readiness diagnostics retain the original comparisons.
- No mixin count limit (Kyoki removed it, 2026-10-31); M3 retired. Hooks remain thin. Review/test code stays outside the production JAR.
- D27: template-local geometry correction retained atlas seed version 2; current content/pager revision is 4. Native authored entities and self references pass in the completed gate. Earlier red/green remains in `single-{1xk4a9c6,00stlz8i}/`.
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

- No logical build floor/ceiling in +/-Y for any preset, no bedrock barriers, no void damage. Vanilla operates inside the bounded physical frame; rebases extend logical building.
- Default Overworld has varied underground strata below its original band. Every Nether preset generates varied terrain above and below its original band. Amplified Overworld additionally generates positive-Y terrain. End islands/arena remain with harmless vertical void. Full-height native cases pass in the completed gate.
- Exact paged/symbolic integers and fractions replace logical BigInteger/BigDecimal ceilings; persistence/codec/HUD transport pages values without a fixed total coordinate field cap. Display work remains bounded. Full native chunk/entity snapshots match at 2^(10^100); focused units include >2GiB sparse-log recovery, exact bit paging, portal scaling and canonical seed dispatch.
- Kyoki approved square outer stronghold rings for practical exact symbolic lookup (D22); vanilla's inner 128 candidates remain. Six default world presets decode. Native Superflat custom layers and Single Biome customization apply only to the hidden primary world; the debug gallery does not promise complete native Debug options/tick identity.
- Production/full-height and persistence worlds retain 4064 blocks / 254 sections. **D17 bulk A/B baselines use a 512-block window [-128,384), 32 sections**, retaining native Nether/End feature bands. Their 1,000-pair/32x32 result does not claim that same bulk volume at 254 sections.
- Native sample retirement services real ticket aging/unloads in idle charts. Original seeded 1,000 targets remain grouped in 4x4 tiles with FULL 3x3 neighborhoods; occupied photographs keep player tickets. The complete gate passes on a 3-GiB native heap; recipe retention has a 32-MiB byte budget with deterministic recomputation.
- BLOCK lighting now installs queued imports then revalidates positive light and actual emitters in owned real 3x3 geometry, including initialized empty LIGHT_ONLY sections. Compact zeros and excluded-Y authoritative halos are preserved; native decreases/increases and the original LIGHT future/ticket remain. All nine focused native-oracle regressions and the full integration pass. Red/green: `build/gates/phase5/obsolete-cage/{removed-air-source-red-xml,owned-real-air-green-xml}/`.
- Earlier failed attempts, corrected lease diagnosis, setup errors and interrupted runs remain in `WALL_OF_SHAME.md`; no focused replay is substituted for the completed gate. Four original user-dirty files remain untouched.

## Current implementation goal

Fix Phase 5 ignition and actual vanilla generation parity, then finish Phase 6 machine checks with a fresh paused review client. Stop before Phase 7; Phase 6 human acceptance stays pending.

- Approved paging:1536 blocks[-768,768), pages/shifts256, trigger128, prefetch64/velocity lookahead. Logical2048-sector units remain. Canonical ownership replaces D19 only when native integration passes; existing saves remain untouched.
- `canonical-native-green/executed.xml`:10 actual native cases pass, including complete ignition, normally lit travel, original three-entry Nether cached-light replay/all9neighbors, copied-datafix login, POI lifecycle, pending piston events and canonical overlap/page clocks. Filtered completions excluded; logs and compiled inputs retained.
- Reuse/parallel stages, compact independent palettes, recorded feature writes, completed light/population reuse and exact seed-header reuse are implemented. JFR identified repeated seed hashing and thread-local churn; focused identities pass, small matched diagnostics still miss vanilla parity; P5.8 remains open.
- Cap audit: native player-file/POI/event/map/container and raid hooks repaired; stored foreign-dimension anchors retained. Map landmark ownership has5focused passing cases; historical landmark maps lacking trusted logical metadata stay viewable but frozen. Live transaction wiring, client prediction and runtime AI remain Phase6 work.
- Canonical1536 native overlap and per-page simulation pass in the opt-in first format. Format2 now integrates immutable section bodies, roof summaries, column headers and structure catalogs under one published root; no production activation or general D19 closure claim yet.
- `cow-boundary-biome-focused/unit-xml/`:42tests,0failures/errors/skips; includes format2 COW/body/catalog recovery, native SKY summaries, cached proofs, scope cleanup and container contexts. Native version2 overlap/page clocks pass in `cow-native-and-parity-diagnostic/native-executed.xml`; its read-only container smoke timed out behind the fixture lock, now removed. Distant-roof/restart light proofs still pending.
- `fresh-light-blend-focused/unit-xml/`:77tests,0failures/errors/skips; native roof deletion, nine-owner baseline/reopen, cached lighting and bit-exact sampling pass; main/GameTest/review compile. `native-and-absence-diagnostic/native-executed.xml`:4actual native cases pass, including installed container factory, FULL frame and strict Nether replay. Sample1 timing diagnostic improved substantially but still misses cold vanilla parity; no P5.8 verdict. Production defaults remain legacy4064 pending full canonical light ownership.
- `palette-readers-focused/unit-xml/`:18tests pass after removing the native exclusive guard from immutable copies. `fresh-nine-restart/`:both native JVMs clean; actual nine-column FULL/save/reload passes with zero generation stages on reload. Initial stalled native run retained; vanilla parity and live migration remain open.
- `sky-raid-handoff-focused/unit-xml/`:65tests/64pass; raid/foreign anchors/native sampler reuse pass. Amplified oracle readiness mismatch retained; corrected `sky-domain-targeted/` has6lighting passes and main/GameTest/review compile. Native raid lifecycle passes in `raid-native/executed.xml`; no live transaction claim.
- `feature-cow-focused/unit-xml/`:22tests pass, including actual OreFeature eager/COW equality, parallel owner isolation and metadata/queue independence. First-write section copying now replaces eager neighbor terrain clones; `cow-native-checkpoint/executed.xml`:boot plus4actual native frame/Nether-light/page-overlap/page-clock cases pass; 4m50s total, including real saves/unloads. Unsaved-neighbor SKY proof and vanilla parity remain open.
- `offset-cow-performance-diagnostic/`: all16writer groups complete,2measured pairs/1warmup; cold Normal4.3–5.9s vsnative0.9–1.2s. Not P5.8 evidence. JFR pins739/2124CPU samples to biome-only feature enumeration promoting neighbors to full terrain; exact hook/native order tests pass. Later Normal8/5 cold diagnostic6pairs/4warmups still measures median5402.565ms versus vanilla890.031ms; no parity verdict (`projected-blender-normal-diagnostic/`).
- `sky-decrease-focused/unit-xml/`:20tests/19pass; strict clipped SKY oracle expected6/actual0. Both import orders now checked; `biome-sky-completion-focused/` has29/30pass, exposing actual excluded lower-halo opacity loss (SKY0→13). `boundary-spawn-blender-focused/`:58pass; `boundary-native-control-focused/`:25pass; `boundary-parallel-readers-focused/`:14pass. Both geometry halos now accompany native SKY repair, with private encoding copies; `fresh-nine-edited-restart/`: original9save/restart zero-generation PASS; edited9reload RED(private_noise501) retained. Corrected complete5x5 saved-halo setup passes both lifetimes in `complete-halo-edited-restart/`, including edited roof/shadow and zero reload generation.
- Spawn-view cap audit: native setters now share exact logical authority with getters/angles and dimension-local packets; natural mob exclusion uses exact block-center distance at remote coordinates.4focused tests pass; `spawn-blender-native/` contains exactly3actual native passes (boot, spawn getter/packet agreement, projected-Blender/native controls).
- Additional cap audit found missing logical-Overworld native special spawners and discarded explicit sleep/time/weather mutations; restored native hooks have3focused passes and actual constructor/time/weather/trader checks pass in `async-gameplay-native/`. Native semantic dimension-predicate fixture passes (`dimension-predicates-native/`,2actualcases inclboot); genuine travel/advancement recovery and server biome-query repairs now pass focused checks. Runtime sculk listener owners and active End-fight anchors remain inventoried for Phase6.
- Completed POPULATION cache has6focused passes (`population-cache-focused/`). Async FEATURES/INITIALIZE roots use the existing native workers with inline descending dependencies; source/frame kernels pass, including actual fresh FULL chunk+entity equality across two frames in `async-gameplay-native/` (exactly3actual cases, all PASS). `async-feature-normal-diagnostic/`:6cold Normal pairs/4warmups, medians4694.833ms logical/1038.771ms vanilla; strict parity still FAIL. No full P5.8 verdict.
- Canonical IO now retains any-write fencing on the recipient and validates exact neighbor geometry/SKY witnesses; metadata-only neighbor saves no longer discard completed lighting. Actual delayed-worker4tests pass (`async-feature-lease-focused/`); genuine body changes still reject stale publication.
- `all-density-memo-focused/`:7sampling passes with unchanged32KiB budget; `all-density-normal-diagnostic/`:6cold Normal pairs/4warmups, medians3077.753ms logical/1038.626ms vanilla (~2.96x), still FAILs required parity. Current JFR isolated another biome-only placement lookup promoting CARVERS; the precise region hook now passes native FULL equality, timing pending.
- `location-biome-memo-focused/`:19unit passes with main/GameTest/review compile. `semantic-travel-native/executed.xml`:exactly6actual passes (boot, native criterion/grants, FULL equality, normally lit travel, ignition, injected recovery). Exact remembered Nether entry and idempotent successful-journey grants persist in pending travel records; parking legs never grant. `location-ranges-native/`:boot+actual signed/page/canonical-Y coordinate predicate and physical geometry controls PASS. Runtime server biome sampling/locate matches generated palettes across profiles and signed/symbolic frames.
- `public-dependency-focused/`:22passes. Projected public stages now authorize singleton input from the actual preceding chunk future, reuse private structure references and keep native/legacy/LIGHT dependencies. `public-dependency-native/`:exactly5actual passes (boot, strict FULL frame, unchanged Nether3-entry/all9replay, edited canonical overlap, native Blender controls). Nether map rotation has2actual native-method unit passes. `public-dependency-normal-diagnostic/`:6cold pairs/4warmups, medians1853.574ms logical/1173.002ms vanilla (~1.58x), still misses parity; public STARTS529→9, privateNOISE49 unchanged.
- `runtime-climate-focused/`:19unit passes; native fixture initially fails compile on ambiguous inherited glow-squid overload, corrected game/review/resources compile passes. `completed-carvers-biomes-focused/`:19passes, including exact weather fast path, CARVERS→BIOMES native palette/reference/piece ownership and sampler isolation. `runtime-climate-native/`:exactly6actual cases PASS (boot, strict FULL frame, complete Nether replay, native sea/spawn, runtime Voronoi, native ice/snow/rain).
- `completed-carvers-normal-diagnostic/`:6cold pairs/4warmups, logical1876.435ms vs in-mod native1092.016ms (~1.72x), no clear gain. Existing controls still pay inactive production hooks; clean native-control extension of the existing benchmark is in progress. No P5.8 or pristine-vanilla parity claim.
- `height-memo-clean-control-focused/`:9unit passes; main/GameTest/review/native-control compile and production JAR exclusion pass. Native STARTS retries now reuse immutable height/column answers within one 32KiB worker scope; output equality, independent columns, scope cleanup and memory bounds pass. No speed claim yet.
- `population-readers-focused/`:population recipients reuse completed immutable section palettes through existing COW views; native block/fluid/height/biome reads allocate no copied sections, first writes and entities stay independent. Lighting and feature halos remain unchanged; timing benefit unmeasured.
- `leaf-identity-corrected/`:native density-cache keys retain the original record equality/hash while hashing their immutable source tree only once; native map reuse and existing production blend/climate/noise comparisons pass. Initial fixture compile failure on protected Beardifier is retained; no production access change or timing claim.
- Isolated native control now works in `phase5/vanilla-parity-urppmeev/`:four actual server lifetimes (native/logical writer+restart),6actual cases total PASS; both reloads execute zero generation stages. Matched3GiB Java runtimes alternate nonce-owned requests with idle peer threads stopped. Sample1/warmup0 is INCOMPLETE, not P5.8; client path remains unexecuted. Runner26focused Python tests pass; test/probe code stays outside production JAR.
- `native-chart-light-focused/`:38tests PASS; allsourceSets/JAR compile, JAR exclusion/exact-coordinate checks PASS. Verified native charts skip redundant CURRENT remapping; unknown graphs retain prior scope. Light-only shells omit population metadata; lazy extension matches scalar block/biome/heightmaps. `native-chart-light-native/`:exactly4actual native cases PASS (boot, FULL frame equality, complete Nether light replay, edited canonical overlap/return).
- Isolated warmed Normal8/5 diagnostic `phase5/vanilla-parity-38_hd0lt/` completes4lifetimes/6actual cases;6measured pairs/16warmups. Cold medians logical3889.684ms/native4206.133ms, but p9511561.989/4320.672ms and throughput0.213/0.239chunks/s FAIL parity. Saved reloads execute zero generation, yet medians1992.815/139.182ms also FAIL. Subset INCOMPLETE; no P5.8 pass.
- Exact replay `phase5/vanilla-parity-ckgo3h9w/`:6actual cases PASS, sourceDrift{}; cold(4480,4224) produces151privateNOISE calls/120unique/31repeated addresses. Of120unique,71lie outside the normal7x7 feature input footprint. Test-only address counters and diagnostic ordinal replay have27Python passes. Metadata-prefix/pristine-stage reuse and saved-window read reuse are next; no timing benefit claimed.
- `metadata-reload-fixtures-corrected/`:100/101PASS; final `metadata-native-graph-focused/green-unit-xml/`:3/3PASS corrects its sole guard failure (inert Property class tokens/FluidState). AllsourceSets/JAR compile and JAR exclusion PASS. Exact-window heightmaps, shared reads, fenced saved-light reuse and stale body/tick/clock admission are implemented; full parity remains open.
- `metadata-reload-native/`:exactly6actual cases PASS, sourceDrift{}, Gradle exit0. Boot, FULL frame equality, native temple prefix/full NBT, native mineshaft full80owners vs selected6 with real hps mutation, complete Nether3-entry/all9light replay, and edited canonical page shift/return all pass. Native private stages reuse pristine recipe centers within existing budgets; unknown callback graphs retain full metadata generation. Exact replay `phase5/vanilla-parity-nd9ziewh/` has6actual passes/sourceDrift{}: privateNOISE60unique/0repeats versus prior151calls/120unique/31repeats. First-JIT cold8076.426ms/native2225.482ms; reload559.966/422.181ms, zero generation. Diagnostic INCOMPLETE; parity and Phase6 remain open.
- `static-hooks-witness-focused/unit-xml/`:39tests PASS, allsourceSets/resources/JAR compile. Exact dedicated spawn protection, logical dimension music and saved-LIGHT validated-source transfer have focused coverage; `static-hooks-native/executed.xml`:boot and actual first/repeat native+logical End credits/ack/inventory/home PASS; gateway landing assertion FAIL after moving discovery to real logicalEnd, diagnosis pending. Static omissions are concrete; historical cap causation is unproven.
- Fresh1536 defaults remain disabled until occupied page translation exists; old auto1536/2048 is unsafe for that window. Exactly±128 requires tie/last-shift ownership to prevent page bounce. Stored-page preparation does not fence unsaved live edits or prepare wholly unknown columns yet.
- Four original user-dirty files remain byte-for-byte intact (fingerprints `phase6/user-changes-before.json`). No active review client is claimed. No expensive completed gate rerun until relevant changes settle.
