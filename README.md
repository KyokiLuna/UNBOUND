# Minecraft UNBOUND

Fabric mod for Minecraft 1.20.1 that gives the world unbounded logical coordinates in all six directions, by simulating a bounded
physical frame and rebasing it. Attempt 2 (clean restart; see `SALVAGE.md`).

## Where things are

| File | Purpose |
|---|---|
| `PLAN.md` | Architecture, phase map, completion statements, risks |
| `GATES.md` | The checks that define "done" for every phase |
| `STATUS.md` | Current phase and gate evidence (capped at 150 lines) |
| `DECISIONS.md` | Decided vs provisional choices |
| `LIMITS.md` | Vanilla coordinate chokepoints with source citations (Phase 0) |
| `WALL_OF_SHAME.md` | Failed approaches; read before choosing one |
| `SALVAGE.md` | What was taken from attempt 1 and what was dropped |
| `AGENTS.md` / `CLAUDE.md` | Rules for coding agents |
| `acceptance/` | Human acceptance records (Kyoki only) |

## Commands

```
./gradlew build                      # compile + unit tests (JDK 17+; wrapper pins Gradle 8.8)
./gradlew runGametest                # headless dedicated server running GameTests
python3 scripts/gate.py 0            # run Phase 0 gate (writes gates/results/phase0.json)
python3 scripts/gate.py 1 --only P1.5
python3 scripts/gate.py --list
```

Never use the system `gradle`: Loom 1.6.12 does not load on Gradle 8.14 (see `WALL_OF_SHAME.md`).
