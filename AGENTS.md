# UNBOUND — agent rules

Minecraft 1.20.1 · Fabric · Java 17 · Yarn mappings. Goal: unbounded logical coordinates in all six
directions, simulated by vanilla inside a bounded physical frame. Read `PLAN.md` for the architecture and
`GATES.md` for what "done" means. Do not start work without knowing which phase you are in
(`STATUS.md` says).

## The contract (non-negotiable)

1. **Logical and physical are different things.** Vanilla only ever sees small physical coordinates.
   Everything unbounded lives in `dev.kyoki.unbound.spatial` (pure Java, exact paged/symbolic integers and fractions).
   Never widen vanilla's `BlockPos`/`ChunkPos`. Never convert a logical axis to `double`/`long`
   (checked by `scripts/checks.py bigint-narrowing`).
2. **Arithmetic is not a rebase.** A projection, planner, or serializer passing tests does not mean the
   engine rebases. Never change a live origin without migrating chunks, entities, block entities, ticks
   and persistent state together.
3. **Function before proof machinery.** Get one dumb end-to-end thing working, then widen. Do not build
   per-entity-type bespoke code; use the generic position-bearing-state registry (Phase 3).
4. **Thin hooks.** Logic lives in plain classes; mixins are thin hooks. There is no mixin count limit
   (Kyoki removed it on 2026-10-31; M3 is retired).
5. **Test-only code never ships.** `src/gametest` must not appear in the production JAR (`M4`).
6. **No silent narrowing of scope.** If a requirement cannot be met, record it in `WALL_OF_SHAME.md` and
   tell the user. Do not redefine the gate to match what you built.

## System RAM on the Linux development host (D55)

Leave at least 2 GiB for the system. Run disposable builds, tests and benchmarks through
`python3 scripts/memory_reserve.py --peak-mib N -- COMMAND ...` with a conservative
peak estimate for the whole job, including all workers. For example, use 4096 for a
single Gradle test build or 7168 for paired 3 GiB headless peers. Increase the estimate
for larger jobs. Run jobs sequentially. The supervisor checks before launch and throughout
execution and may kill its own descendants under pressure. Never point it at existing saves.
Keep interrupted results separate from complete evidence. Do not lower the reserve to retry.

## Working loop

1. Read `STATUS.md` (short, capped) and the current phase in `GATES.md`.
2. Pick the smallest slice that moves one gate check from FAIL to PASS.
3. Write the failing test first when a test can express it.
4. Run `python3 scripts/gate.py <phase>` (all checks) or `--only <id>` while iterating.
5. Update `STATUS.md` (check table + one-line evidence pointer). Keep it under 150 lines (`M2`).
6. Commit small, with the gate id in the message (e.g. `P1.5: magnitude round-trip tests`).

## Gate discipline

- A phase is **done** only when `python3 scripts/gate.py <N>` exits 0 and, where `GATES.md` lists a
  human gate, `acceptance/phaseN.md` contains the line `STATUS: ACCEPTED` written by Kyoki.
  Agents may transcribe that line only when Kyoki explicitly instructs them to record Kyoki's approval;
  attribute the approval and preserve any reported defects. Agents never self-approve a human gate.
- A check that is not implemented counts as **FAIL** (`TODO`). Implementing a check is part of the phase.
- Gate results are written to `gates/results/phaseN.json` with the git SHA. Never hand-edit them.
- **Stop at the end of phases 0, 1, 2, 3** and wait for the user's review (see `DECISIONS.md` D5).
  D43 adds mandatory fresh paused client reviews after Phases 5 and 6. Coordinate before visible launches. Require explicit Phase 5 approval in `acceptance/phase5-d34.md` too. Stop before Phase 7.
- Failures stay on record. Add to `WALL_OF_SHAME.md`: what was tried, what failed, evidence, what to
  not retry. Read it before choosing an approach.

## Self-checks before saying "done"

- Re-run the gate; paste the summary line, not a paraphrase.
- Hallucination check: every vanilla class/method/constant you rely on was read from decompiled sources
  (`./gradlew genSources`) or the limits ledger, not recalled.
- Truncation check: files you edited end correctly and compile.
- Drift check: does the change still satisfy rules 1–6 above, and `DECISIONS.md`?

## Reference

- `SALVAGE.md` — what came from attempt 1 and what to ignore. Attempt 1 archive is *reference*, never a
  dependency. Do not re-import dropped (Tier D) code.
- `LIMITS.md` — vanilla coordinate chokepoints with source evidence (built in Phase 0).
- `DECISIONS.md` — decided vs provisional choices. Provisional ones can be changed with a one-line note.
