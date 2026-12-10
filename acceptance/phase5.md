# Phase 5 — human acceptance: survival at distance

Only Kyoki writes the status line. Agents must not edit it.

STATUS: ACCEPTED

## What to do

1. Play a normal survival session at X/Z around 10^12 in the Overworld: mine, build, farm, fight.
2. Use Nether and End portals; confirm ×8 scaling and return to the same place.
3. Set spawn with a bed; die; confirm respawn. Use a lodestone compass and a map; note any documented limitation.
4. Fall into the void; use unstick (command and keybind). Confirm the recall prompt appears after the configured time.
5. Leave a farm running, travel far away, return: crops/furnaces advanced by elapsed time.
6. Check deep Overworld terrain, Nether terrain above/below its original band, and upper Amplified terrain in a fresh Amplified world. Build above/below the old limits; confirm there is no bedrock or automatic void damage. End islands and dragon arena should remain, surrounded vertically by harmless void.
7. Press I to inspect exact coordinates. With cheats enabled, try a quoted symbolic address such as `/unbound tp "2^(2147483648)+37" 100 "-2^(2147483648)-19"`; confirm bounded HUD text, exact bit paging, building and save/reopen. Large travel can show the existing transition screen.

## Record

- Date: 2026-10-31
- Build / commit: production `ed2b94b`; fresh review launcher through `da66a16`.
- Approval: Kyoki explicitly instructed the agent to record human acceptance in the chat review; this line transcribes that approval rather than an agent assessment.
- Reported working: redstone, entity AI, bows, doors and beds; other mechanics behaved correctly once loading/transitions finished.
- Open defects: Nether portals cannot be lit, so Nether exploration was blocked; Normal and Amplified generation/waits were far slower than vanilla. These remain Phase 5 repair blockers before Phase 6.
- Next review: ordinary movement/rebases must be seamless; deliberate travel may retain vanilla-style transitions and comparable waits. Kyoki approved vertical paging and removed the mixin count restriction.

## Prerelease review on 2026-12-01

- Kyoki accepted Phase 5 after playing the packaged prerelease with Iris 1.7.6 and Sodium 0.5.13. Kyoki reported that the extra generation wait felt consistent with vanilla given the asynchronous generation and GPU offload.
- Kyoki tested at X 40,000,000 and Y −4,000, built at Y 355, and confirmed mob AI, arrows, redstone, water and ore generation.
- The installed `minecraft-unbound-0.0.1-phase5.jar` matches the packaged build by SHA-256 `b58528f7a08855d81e59bf00a7c68f2d20e570844ea8638cbfef046c05df4012`. The production client log confirms the two renderer versions and Vulkan terrain computation on the AMD GPU.
- Kyoki declared Phase 5 done for the prerelease and authorized work to continue into Phase 6. The full machine timing matrix remains a separate record under D28.

## Skylands follow-up on 2026-12-02

- In the packaged Phase 5.3 client, Kyoki approved the skylands appearance and confirmed clouds worked.
- Kyoki reported finding lapis, coal, copper and redstone. Kyoki asked for the final ore touch-up and continuation into the next phase.
- Phase 5.4 preserves the Overworld ore output and makes extension Nether debris rarer. This balance change has focused machine evidence. The full P5.8 timing matrix remains open.

## v1 performance decision on 2026-12-10

- Kyoki accepted the measured performance for v1 and deferred further improvement to v2. D36 records the scope. The full P5.8 measurement matrix and D35 gameplay regressions remain outstanding.
- The accepted discussion used the matched cold receipts at `build/gates/phase5/post-carver-cold.3BQgsYEI/`. They include physical GPU terrain consumption in all four presets and retain the elapsed and resource differences.
