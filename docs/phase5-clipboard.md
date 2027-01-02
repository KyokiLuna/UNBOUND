# P5.13 evidence map

This is a source audit at f711985 for [P5.13](../GATES.md).
The check remains TODO. Each row needs a successful run for the selected build.
Do not pool old archives, partial diagnostic runs or synthetic chart visits.

## Coordinate copy paths

The production keyboard writes in `src/main/java/dev/kyoki/unbound/` are listed below.

| Input | Position captured | Writer and consumer |
|---|---|---|
| Inspector Copy axis and Copy XYZ | Inspector's exact HUD position at open and selected axis at click | `CoordinateInspectorScreen.copyExact` → `CoordinateClipboard.copy` → quoted axis or command. Paste replaces only the selected axis or all XYZ. |
| F3+C | Bound player origin plus the player's physical position at keypress | `KeyboardMixin` → `UnboundClient.copyLogicalPosition` → the same XYZ writer. Verify through native keyboard readback and paste. |
| F3+I and Shift+F3+I | Logical frame plus the selected block or fractional entity position before the NBT reply | `InspectionClipboard.copy` → `CoordinateText.inspect` → `CoordinateClipboard.publish`. Paste takes only the position. The command dispatcher separately checks the native action. |

All three use the client keyboard writer and immediate readback. An independent
process must also read the native selection. Save axis exports a file.
HUD previews and paths are never valid substitutes. Recheck the inventory
when adding a keyboard hook, clickable copy action or direct clipboard write.

## Evidence required together

The table names source assertions and the artifacts to inspect. A listed
test method alone makes no claim about an executed build.

| Requirement | Fixture and decisive assertion | Evidence |
|---|---|---|
| Signed integers, exact negative sub-block floors, fractions, symbols, sparse decimals and invalid previews | CoordinateTextTest, CoordinatePasteTest and CoordinateClipboardTest compare exact positions and reject clipped prefixes even if the remaining digits are valid. Check exact grammar, trailing input, paths, previews and incomplete actions. | P5.2 Gradle test XML and X11 readbacks |
| D104, D114, D117 encoding and allocation | CoordinatePasteTest checks independent signed envelopes for all three Base64 tails, tiny residuals, altered high bytes, alternative padding and encodings with valid checksums. On the third 70,000-digit pass require combined allocation under 32 MiB, writer under 8 MiB and paste under 14,000,000 B (also under 15 MiB). ExactDecimalTest covers signed translations, endpoint sharing, comparisons, canonical bytes and malformed runs. | P5.2 XML with allocation counter enabled |
| Native boundaries and retained text after write failure | IsolatedClipboardTest.exportBoundary checks 65,535, 65,536 and 65,537 bytes. largeSelections checks axis and XYZ over 256 KiB and 1 MiB. changedHighBytes checks all six retained mutations against both parsers. Require independent xclip, identical readback and clipped input rejection. | Fresh private-display test XML and console |
| D106 signed and checkerboard restart inputs | coordinate_receipts.signed_lifetime freezes 16 files before reload. require_signed and checkerboard_replay.require check one passing method per lifetime, dimensions, unchanged Y, route uniqueness, quarter-step return and both saved/reopened column comparisons. | Same P5.1 archive with two XMLs, four column captures and 52 selections |
| D116 packaged parser | PackagedCoordinateReplay checks class origin, commands, separate axes, exact Y and scaling both ways. packaged_coordinate_replay.py requires 52 selections, 208 rejected clipped fields, 156 rejected clipped arguments and failure on a shape-preserving route swap. | inputs.json, read.log, negative.log and verified.json for the selected JAR |
| Signed boundary copies, placement and structures | signedCrossings compares eight signed poses and their scaled counterparts with server selections. signedOwner checks floors, fractions, sectors, section, region, slot, slab, digest and cell origins at spacings 17, 27, 34 and 4,096. diagonalPaste resumes from parsed axes for 272 poses and 1,088 reads. | 16 signed receipt markers and diagonal count in X11 XML |
| Reopened checkerboards | reopenedBoard and boardOwner check the writer pose and eight steps for each of two boards, in source and Nether space. readSource checks independent and receipt-based XYZ and axes, including clipped input. Verify west borrow, Y, slot, slab and routing. | 36 board receipt markers from the same archive |
| End center, vertical edges and named charts | endCenterEdges checks X and Z at −1,024 and +1,040 with distant low-word matches (96 poses). endBoardEdges checks quarter steps at both vertical edges, section, region, three translated frames and grid cell (60 poses). scaledChartSelections checks 64 named poses and 256 reads. pageEdges checks 80 selections across signed chunk and 256-block page carries. | X11 case markers. P5.11 separately requires live movement, persistence and independent numerical entry. |
| Equivalent products and signed owner persistence | productSelections reads previous edits through XYZ, writes via axes and reopens four owners. signedOwnerEdges checks 48 slots, 192 reads, 24 owners and bodies, exact edited commands and no neighbor or unscoped leakage. | X11 owner markers and separate packaged_storage_replay.py cross-version summary |
| Lifecycle and asynchronous publication | CoordinateClipboardTest, ClipboardLifetimeTest, ClientHudTest, HudStreamsTest, HudPageTransportTest and PasteSessionTest check selection capture, cancellation, failures, owner retirement, resumed tokens, connection isolation and delayed credit. PagedValueStoreTest covers durable reopen and failed read retry. | P5.2 XML and X11 placementDuringCopy |
| Inspection ownership and data | InspectionClipboardTest, InspectionArgumentTest, InspectionCoordinateTest, inspectFilteredData and exactInspectionDispatch check both native parsers, control characters, whitespace, formatting, escapes, Unicode and syntax refusal. ClipboardReplay.verifyEntity checks distinct server and client tags and strips UUID, Pos and Dimension. InspectionDelays.finish checks counts and retired checks final bytes. | P5.1 and P5.2 plus rendered reply, write, miss, removed, reused-id, block and block-entity markers in order before shutdown |
| Paste transport under interruption | CoordinateUploadTest and PasteSessionTest check credits, replay, malformed pages, timeout, revocation and cancellation. CoordinatePasteReplay.runReplay and runIsolation check two live uploads, permission loss, same-pose invalidation, stale START, uninterrupted peer and exact retry destinations. teleportCommandDispatch exercises real command execution. | P5.1 coordinatePasteTravel, coordinatePasteIsolation and teleportCommandDispatch, plus P5.2 XML |
| Confirm, cancel, restart and dimension changes | ClipboardReplay checks actual inspector, keyboard, server and HUD, retention across disconnect, three views over two corrections, delayed START, CREDIT and DECODE with one terminal reply each via PasteDelays.finished, End arrival, restart F3+C and Overworld return. | clipboard/rendered.py valid_result, launch.json, rendered.log and clipboard-result.txt with three ordered integrated saves and clean exit |

## Frozen private replay

Run `python3 scripts/clipboard/run.py --receipts REPORTS` from the
checkout. The launcher requests 4,096 MiB under D55. Use the same
P5.1 directory as the packaged coordinate reader. The private X11
process validates a snapshot of all 74 inputs before launching Gradle.
Each of the three Java receipt variables points to that snapshot.
An absent file fails before the clipboard opens.

Keep `inputs.json`, `server/`, `gradle.log` and `xml/` in the new
`build/gates/phase5/native-clipboard-*/` directory. The test must
print the digest of the fresh manifest, which includes a random run
identifier, source hashes and archive hashes. Require one passing
method, all 52 receipt markers in order, current fixture counts and
unchanged inputs before writing `verified.json`. The digest ties a
report to this launch. It cannot establish which JAR wrote an old
archive. Retain the matching P5.1 launch and packaging evidence.

At f711985, D55 initially declined both the Python controls and
the X11 diagnostic. Keep `build/gates/phase5/research/f711985/continuation/x11/`
for the refusals and the previous XML. That XML had 52 true markers
and still failed the new run identifier check.

### D122 replay results

The D122 run used the [two P5.1 server lifetimes](phase5-coverage.md#p51-restart-on-d122)
in `run-oaxudd7z/gametest-owglj904`. All paths below are relative to
`build/gates/phase5/`. The packaged reader and private X11 reader used
the same archive. The former loaded the remapped Gradle JAR. The latter
rebuilt named classes with a test-only source set.

- `packaged-coordinates-t3gzht8p` matched 52 selections, rejected 208
  clipped fields, 156 clipped arguments and the route swap.
- `native-clipboard-_mkcdytq` matched 16 signed and 36 checkerboard
  selections in order. Each board matched 32,512 independently checked
  cells and both saved column captures were unchanged after restart.
  The private reader rejected six non-ASCII mutations, checked the
  three lengths around 65,536 and read 1,217,185 characters for the
  largest axis and 1,217,289 for XYZ. It reopened 48 edited selections
  across 24 signed owners. The run marker matches the SHA-256 of
  inputs.json. See verified.json and the one-case Gradle XML.
- `research/f711985/continuation/resume-1535/clip-python.log` records
  three Python controls including absent inputs, report substitution,
  archive changes and interruption after XML publication. The guard
  recorded a minimum 8,490 MiB after slab during the X11 run.

The Xvfb process reported already occupied display sockets and an AMD
device query warning. Its selected socket passed the private process
ownership check. The test used GLFW without a rendering context.
It supplies no hardware rendering verdict. A subsequent standalone
synthetic run passed in resume-1535/clip-synthetic.log, including a
1,217,289-character XYZ selection. It used no server receipts.

### D125 restart records

Start with a successful M1 build including GameTest classes and the
production JAR. Use an unchanged checkout and set
`UNBOUND_PARITY_LOW_MEMORY=1`, `UNBOUND_COMPACT_GAMETEST=1`,
`JAVA_TOOL_OPTIONS=-XX:ActiveProcessorCount=4`, `MALLOC_ARENA_MAX=2` and
`UNBOUND_GRADLE_ARGS="--offline --max-workers=1 -Dorg.gradle.jvmargs=-Xmx512m"`.
Use an available Xvfb and xclip for the last stage. Run sequentially,
replacing RUN with the absolute Evidence directory printed by the first job.

```sh
python3 scripts/memory_reserve.py --peak-mib 3584 -- python3 scripts/clipboard_chain.py server
python3 scripts/memory_reserve.py --peak-mib 1024 -- python3 scripts/clipboard_chain.py package RUN
python3 scripts/memory_reserve.py --peak-mib 4096 -- python3 scripts/clipboard_chain.py native RUN
```

The first job runs M4, P5.1 and P5.2. It checks the effective classpath
before each Java process starts. The writer and verifier each record
the frozen launch inputs, command and console. Check the build before
and after each process. Bind the verifier to the writer, then bind the
74 replay inputs and gate logs to both launches in `server.json`.
[D129](phase5-coverage.md#d129-signed-scheduler-records) adds 16 scheduler
records to the original 58 inputs. The 52 clipboard selections stay the same.
The packaged reader uses the remapped JAR. The named clipboard test
uses a new private X11 server and a copy of the replay inputs. Require
the same server record and unchanged packaged output files when running
the native stage. Only a successful reader writes its stage record.

These records detect stale or mixed runs. They do not authenticate every
dependency or prove a reproducible remap. The rendered client now has
an additional [D154 stage](#d154-rendered-restart-selections).
Standalone gate checks consume M1 XML. [D173](#d173-isolated-clipboard-prerequisites) isolates the linked replay.

### D125 results on D124 lighting

At 9dc4bd4 the JAR matched the [D124 digest](phase5-performance-priorities.md#d124-build-evidence).
Under `build/gates/phase5/coordinate-chain-kjeno65f`, M4, P5.1 and P5.2
passed. See `gametest-whij8j0_` and its sibling launch directory. The
10 writer and 20 verifier cases include both command paths, the injected
travel recovery failure and 392 outbound plus 776 restart steps across
eight signed routes. Each of the two checkerboards matched its own
32,512 cells on reopen. The largest writer backlog was 28,003 ms,
the verifier's 2,843 ms. These batch warnings do not measure active TPS.

`packaged-coordinates-nnobtp0o` matched all 52 selections and rejected
208 clipped fields, 156 clipped arguments and the swapped destinations.
See `research/026f65e/chain/` for the 172 script tests, command list,
route counts, server and package logs. The 4,096 MiB native stage was
refused before launch. No combined verdict.

In `research/9dc4bd4/standalone-x11/`, a separate javac job compiled
the same isolated test. A single JUnit Platform JVM with a 768 MiB heap
and a new private Xvfb ran it without Gradle. D55 supervised the compiler
at 1,024 MiB and the JVM plus display at 2,048 MiB. All 52 server selections
and 13 additional controls matched in order where required. The standalone
reader rechecked the server and package records, private copy, source
files, test classes and run identifier. See standalone.py, console.log and
diagnostic.log. The X server reported listener conflicts before finding a
private display and an AMD probe failed. The socket owner check succeeded.
This run produced no Gradle XML or native.json. Keep it as supplemental
clipboard evidence only.

## Remaining acceptance work

Keep the ordinary X11 diagnostic for independent synthetic checks.
Missing server inputs cannot earn receipt credit. Use a fresh isolated
display and a fresh XML destination. Reject mixed, missing, repeated,
out-of-order, skipped or changed evidence. Compare selected source and
artifact hashes across all processes before combining results. A named
test run and a remapped packaged run exercise different code paths.
The standalone Brigadier string reader cannot establish server dispatch.

There is no complete build-bound aggregate yet. Real multi-client input,
platform limits beyond the tested X11 cases, new server lifetimes,
current packaged and rendered replays and affected performance remain
open. The private 30 FPS rendered diagnostic cannot satisfy D57 or
replace the separate D43 review.

### Rendered D122 clients

On 2027-01-01 the disposable offline Sodium/Iris client in
`build/gates/phase5/package-0hry7_ff/` ran the remap with SHA-256
`76257091c5b428239781e06f7fcf4fe495e92a2dad74bdb3bbd13d85af31ca1a`.
The three integrated lifetimes ended with all dimensions saved and
the client exited 0. See launch.json, rendered.log, clipboard-result.txt
and `research/f711985/continuation/resume-1535/rendered.log`.
This fixture deliberately uses the older separate logical dimensions.
It logged bounded vanilla dimensions. Only the [separate primary
fixture](phase5-coverage.md#p512-integrated-primary-on-d122) tests enrollment.

The private X11 replay checked F3+C, F3+I block and server entity,
Shift+F3+I local entity, stale inspection cancellation, single-axis
and XYZ paste, the HUD and server. It copied back 70,162 characters
and preserved a 70,094-character Z through replacement of X. F3+C
returned 70,164 characters after restart and 70,162 after the End
restart. The replay rejected stale confirmation, verified two corrections,
refused delayed START, CREDIT and DECODE and returned to the Overworld.
Peak sampled high water was 1,655,224 KiB. Software rendering and
the missing local menu assets preclude a graphics or performance verdict.

### Replay provenance

The first clipboard replay above preceded the new launcher check.
A matching launch.json alone allowed a stale commit, a different
production JAR, four missing roles and an extra Iris file.
`resume-1535/replay-provenance-red.log` records those seven failures.
Require the current commit, the exact remapped production digest,
one of each dependency and the staged helper. Check before launch
and after exit and require unchanged launch bytes. See
replay-provenance-green.log, all-python-final.log (165 tests) and the
subsequent primary run. The staged helper digest is checked against
the original manifest. This does not prove it came from a clean build
or validate every dependency on the classpath.

### D139 queued copy cancellation

A canceled direct copy or superseded inspection could still serialize
an obsolete selection on the worker. D139 reads only cancellation and
the volatile inspection ticket there. Even a skipped task returns to
the serial client queue. Recheck ownership and cancellation before
writing and verify exact native readback as before. A running formatter
can still finish if cancellation arrives after it starts. Stale view
checks stay on the client. No wire encoding changed.

See `build/gates/phase5/research/d12eb46/clipboard/`. The two new
checks reproduced the problem in failure.log and redgate.log.
All 94 P5.2 tests passed directly. The gate lacked Gradle XML and
the first 192 MiB compiler ran out of heap. Preserve gradunit.log.
Run testClasses with 384 MiB heap separately, then Gradle test with
a 224 MiB daemon and one 288 MiB worker under explicit native caps
and a 1,536 MiB D55 job budget. See commands.txt, second.gradle,
classes.log, separate.log and current/. The 18 fresh reports contained
94 successes and zero failures or skips. Minimum RAM after slab was
3,789 MiB. Existing mapping and deprecation warnings remain.
Both new lifetime tests passed in the same report.

ClipboardCost.java measured the worker runnable only. Six warmups,
20 measured iterations per mode per JVM in before / fixed / fixed /
before order. Use a signed TREE(3) offset, negative rational and a
70,000-digit fractional tail. Check no canceled publication, empty
queues and exact live paste. Median worker allocation in summary.log
fell from 6,978,312 bytes to zero after direct cancellation and from
8,197,680 to zero after inspection replacement. Successful copies
allocated 6,978,312 bytes both ways. This excludes admission, client
work and readback. It cannot determine gameplay RSS.

The private X11 diagnostic replayed a snapshot of all 74 original
[D129 inputs](phase5-coverage.md#d129-signed-scheduler-records).
All 52 selections and 14 controls passed with development classes.
The new case kept intervening clipboard text, skipped the obsolete
inspection and read the 70,260-character replacement via xclip.
See native.log and x/standalone.py, input.json and console.log.
Busy display sockets and a failed AMD probe preceded successful
private display ownership checks. The separate packaged parser
read the same historical archive and rejected 208 clipped fields,
156 clipped arguments and the route swap. See
packaged-coordinates-hopk92m9. The D125 combined run remains open.

The remapped binary SHA-256 was
`b7b740fc79ad1ab84f601e23da2973561000201f218e847efdc4f258516229e4`.
Sources SHA-256 was
`f0aca63c66f6637c6aed108929bd17f3766aa1d3926132cc4898a0c991313782`.
Both archives passed integrity checks. Raw class bytes differed after
remapping. Compare both clipboard classes with javap -p -c -s after
normalizing constant pool references. The instructions matched, as
did the source file. See code.sh, check.py and checked.log. Another
60 measured calls with only the harness and production JAR reproduced
the zero-allocation worker results and verified the 20 successful
commands. See jarcopy.log and jarconfirm.log.

All 186 Python tests passed. P5.2, M2 and M4–M8 passed individually
against the updated checkout. M4 and density-remap checked the new
binary. D55 declined the combined clipboard server, M1, P5.8 and
full Phase 5 before launch. Keep fresh rendered and network validation
and the D43 review open.

### D147 assembling exact selections

The inspector and F3+C share CoordinateClipboard.copy. F3+I queues
an exact command through InspectionClipboard. Workers format a
captured position before the client checks ownership, writes the
native selection and reads it back. D139 avoided formatting retired
copies. For a live selection the compact writer used to grow a
64-byte buffer, then join the prefix and encoded string and copy
the result into a quoted selection. Inspection copied the whole
destination again to attach its native action.

Keep the prefix separate until the final concatenation. Start the
private buffer with 64 bytes for small inputs. At five or more runs
estimate another 14 bytes per run, enough for two three-byte signed
endpoints with tags, widths, run marker and digit. Limit the initial
reservation to 1 MiB. Growth still works for wider endpoints and
larger payloads. A compact exponent with one run still starts with
64 bytes regardless of scale. Retain the canonical binary encoder,
CRC, unpadded URL Base64, independent parser verification and quoting.
There is no shared mutable buffer and no change in selection lifetime.

The first version added allocation for a common literal XYZ.
Use the existing exact plain decimal conversion only after verifying
a dense floor of at most 192 magnitude bits, a non-rational run
representation and at most 64 decimal places. A negative floor plus
the positive fraction gives the exact signed value. No rounding
or bounded conversion of a symbolic coordinate is involved.

Under build/gates/phase5/research/0e417f9/selection/ the initial
red.log measured 6,974,344 bytes for a quoted axis, 6,983,256 for
XYZ and 8,202,584 for inspection. The first change met the new
5 MiB targets, then failed the ordinary allocation check with 11,408
bytes in limits.log. The final plain.log passed 66 tests in ten
suites. The new limit cases check six signed floors at scales 0–65
against separately constructed BigDecimal sums and compact prefix
expectations. For the 70,000-digit input compare each output with
independently framed bytes, check paste and reject truncation.
Both gate report controls failed before adding the required methods.
All 56 report tests passed afterwards.

Write.java checks text and paste before timing. Each process ran
16 warmup and 24 measured rounds with rotated selection order.
Use one writer call for each large value and 128 per short sample.
The first comparison used eight fresh JVMs in ABBA BAAB order.
The final trial repeated the four B positions against the recorded
four A controls. Compare medians of fork medians and nearest-rank
fork p95s. The process schedule and shared host make these timing
figures provisional. See profile.log and plainProfile.log.

| Selection | Allocated bytes before → after | Median µs before → after | p95 µs before → after |
|---|---:|---:|---:|
| 70,000-digit axis | 6,974,232 → 4,637,792 | 10,032 → 9,365 | 10,596 → 9,924 |
| Large XYZ | 6,978,140 → 4,641,312 | 10,132 → 9,407 | 10,984 → 10,167 |
| Large inspection | 8,197,496 → 4,641,552 | 10,273 → 9,392 | 11,041 → 10,119 |
| Ordinary axis | 2,192 → 1,136 | 0.87 → 0.46 | 1.32 → 1.38 |
| Ordinary XYZ | 10,416 → 3,900 | 4.52 → 1.18 | 6.46 → 2.81 |
| Ordinary inspection | 10,776 → 4,148 | 4.92 → 1.52 | 10.88 → 9.07 |
| Sparse axis | 1,208 → 944 | 0.97 → 0.59 | 1.62 → 1.46 |
| Sparse XYZ | 5,116 → 4,464 | 2.97 → 1.65 | 4.54 → 3.60 |
| Sparse inspection | 5,544 → 4,704 | 3.77 → 1.96 | 8.85 → 9.68 |

Two p95s rose. The harness excludes native and worker handoff costs.
It cannot establish gameplay RAM, generation parity or frame rate.

**Consumer checks.** focused.log omitted Fabric Loader's JUnit
integration and missed the transformed Keyboard method. The full
18-class Fabric process exhausted 160 MiB heap in hud.log. D55
refused the three-class launch in keyboard.log. Run the actual
CoordinateClipboardTest alone with Fabric Loader, two processors,
a 96 MiB heap, 64 MiB metaspace, 8 MiB direct, 16 MiB code and the
existing 544 MiB native allowance. keyboardOnly.log passed all five
tests including keyboard injection. This is separate from the 66
direct tests. The old Gradle report correctly fails P5.2 in
run-i3ughpbw/P5_2.log because neither new method is present.

For an independent compatibility check, verify all 74 inputs from
the D139 private archive against packaged-coordinates-hopk92m9.
Check both saved and reopened columns and signed reports. Build
spatial-only diagnostic archives from the same named classes, changing
only the CoordinateText family. Run PackagedCoordinateReplay with
each archive alone. Both readers matched all 52 selections and
rejected 208 clipped fields and 156 clipped arguments. The new reader
rejected the swapped route at board-1. See isolated.py, archived.log,
archive-red.log, archive-plain.log and swapped.log. These archives
are unsuitable for installation or a release verdict.

D55 refused the full private test in native.log. Split the new
transport diagnostic into three sequential processes under D55.

1. Selection.java reconstructs 208 texts from all 52 historical
   records and checks each against its archived text. Add all three
   axes, XYZ and an inspection for each input from Write.java.
2. In a fresh socket-verified Xvfb display, Transfer.java writes each
   text using the actual Minecraft Clipboard, verifies GLFW readback
   and pumps events until a new xclip process saves its own read.
   Check every byte. The display uses a hidden window with no graphics
   context. Busy display sockets and a denied AMD query were logged.
3. In a new JVM, regenerate every expected string. Parse the xclip
   files, check replacements against the independent base axes
   and reject the last-character truncation of every input.

All 223 passed, including the 1,219,120-character inspection.
See relay/, relayWrite.log, relayDisplay.log and relayRead.log.
The transport JVM used 32 MiB heap, 4 MiB direct, 16 MiB metaspace,
12 MiB code and 544 MiB other allowance plus 128 MiB for display
and helpers. This split excludes worker scheduling, complete
terminal-state checks, native NBT execution and server gameplay.

The D125 XML reader previously accepted missing results for four
large selections, one inspection replacement and two escaped-data
inspections. Pin their fixture lengths alongside the original 14
controls. Each line must occur once. Before the change all 21
mutations escaped detection in nativeRed.log. All 189 Python tests
passed in allScripts.log. markers.log confirmed all 21 markers in
D139's original console. This retrospective check does not count
as a fresh native replay. Keep the combined chain and D43 open.

M2 and M4–M8 passed separately. M4 inspected an earlier JAR.
D55 declined the interleaved timing repeat, M1, the full Gradle
clipboard replay, P5.8 and full Phase 5 before launch.

### D154 rendered restart selections

After M1 run the clipboardClasspath command in the
[private staging instructions](phase5-resume.md)
under D55 with 4096 MiB. This builds the review classes and production
JAR and captures the classpath before the D125 server stage. Follow
[D125](#d125-restart-records) through native on the same revision. Then
use the same absolute RUN path, with local Prism 1.20.1 assets and
xdotool available. The rendered step stages its own new offline package.

```sh
python3 scripts/memory_reserve.py --peak-mib 5120 -- python3 scripts/clipboard_chain.py rendered RUN
python3 scripts/memory_reserve.py --peak-mib 1024 -- python3 scripts/clipboard_chain.py verify RUN
```

Recheck the two GameTest launches, gate logs, package controls,
independent X11 XML and native archive. Bind the ordered selection bytes
to the digest of native.json, which links the two earlier receipts and
their run identifiers. The review helper reads this file once after
the integrated Overworld return. For each command and three quoted
axes, write and read the private keyboard, check exact parser results
and reject clipped inputs. Verify forward and reverse Nether scaling,
then restore the return command. Require the one matching console
receipt before PASS, a saved shutdown and a successful process exit.
Recheck the package and reader files before publishing rendered.json.
Verification detects subsequent changes to the inputs or logs. These
local hashes are consistency checks, not authentication.

Local evidence in build/gates/phase5/research/29067de/clipboard/.
Three missing checks failed in red.log. In mapped.log the two review
classes compiled against the named game. Fields.java used an in-memory
keyboard with the archived d12eb46/clipboard/x/server inputs and
1db2d57/powers/spatial.jar. In fields.log 52 selections round-tripped,
208 fields matched and 208 clipped fields failed. Wrong digest, changed
readback, route label, incomplete archive, command mismatch and swapped
Nether destination all failed. The 91 focused tests in focused.log
include synthetic lifecycle and file mutation controls. No rendered
game or current remap was exercised. D55 refused clipboardClasspath,
M1, full script discovery, P5.8 and Phase 5. P5.13 is still TODO.

### D160 independent restart positions

Generate the exact expected bytes for P5.1 before accepting the signed
and checkerboard selections. Two internally consistent copies of a wrong
axis can otherwise pass a shape check. Keep the Java parser, live
movement and X11 requirements. This check covers 52 fixture positions
only. It does not establish general equality or continuous entry from an
arbitrary coordinate.

For each sign at 2^63, 2^4096, 10^4120 and 2^65538 − 1, start one
block below the signed edge. The last writer move adds 1/4 block to X.
Use Python integers in units of 1/32 block. Divide only X and Z by
eight for the Nether record. Encode the writer's literal, dense or
shared radix representation from these independently computed values.
For a radix value, split the magnitude into dyadic bit spans and identify
shared subtrees by their width and exact bits. This finite writer is
independent of the Java implementation and does not expand any named
chart.

On the direct and tagged checkerboards let G = 10^(10^100). The
writer starts at (G, G + 80, −G + 131072 + 8). Derive the offsets for
four quarter steps west and four back to the east. Use
G/8 = 125 × 10^(10^100 − 3) for scaled horizontal components.
Apply signed floor division to the local offset before encoding the
positive fractional remainder. Require the canonical decimal runs,
CRC32C, unpadded URL-safe Base64, destination and quotes on each axis.
Check the command and all three individual selections byte for byte.

The runner also detects the executed signed case from the filtered
XML when no method list is supplied. Require exactly one success
in each lifetime if either ran. Freeze the writer before restart.

Evidence in `build/gates/phase5/research/5ff8082/signed/` on January 2.
The prior reader accepted five corruptions in red.log, including
exchanged signs, a wrong fraction and a clipped compact token.
boardRed.log accepted both swaps of the Nether return walk.
unfilteredRed.log showed four failures including the missing writer
capture. See defects.log, boardAfter.log and integration.log after
repair. Nine coordinate and board tests, ten focused GameTest runner
tests and four private clipboard reader tests passed separately.

The archived d12eb46 writer and reader matched 52 commands and 156
axes, 144 compact and 12 literal, totaling 99,433 bytes. Both complete
reopened column captures matched the saved bytes with 32,512 biome
cells each. See archive.log. The earlier D154 input file matched all
208 fields in order in renderer.log. This comparison used files only.
Rebuild and repeat the full server, packaged, X11 and rendered chain
before acceptance.

### D166 independent route swap

At 2e09b2f, the fresh server, M4, P5.1 and P5.2 succeeded in
`build/gates/phase5/coordinate-chain-w9wur3i8/`. The packaged Java
reader accepted the real 52 selections. The driver then stopped
during setup of the swapped Nether walk in packaged-coordinates-tszo14vm.
D160 had started checking the exact independent pose even on the
deliberately wrong copy. The negative test still expected only a
structural check from Python.

Keep both checks. Require all real selections to pass unmodified.
Swap steps 1 and 2 and the corresponding return steps 6 and 7 in a
separate directory. The independent checker must first validate
the structure of both walks and then reject board-1.nether as the
first incorrect position. Require the packaged reader to reject the
same control at board-1's scaled destination. Reject an unexpectedly
accepted swap, a different error, or the wrong failing step. The
verification record requires both results.

See `build/gates/phase5/research/2e09b2f/live/` for redSwap.log,
scripts.log and swapRescue.log. The new control reproduced the
failure before the fix. The focused parser replay against that same
archive succeeded in packaged-coordinates-ykkqig2p, including both
swap rejections, 208 clipped fields and 156 clipped arguments. That
parser run has a changed driver and cannot complete the older chain.

### D168 checkerboard block light across restart

The fresh combined clipboard chain on d595236 stopped at P5.1.
In `build/gates/phase5/coordinate-chain-n2yl321p/`, M4 passed.
Both Java processes completed successfully, yet P5_1.log rejected
the direct checkerboard at decompressed byte 6,065,535. The archive
is gametest-ef55eev6. No experimental lighting overlays were active.
Keep this failure separate from the D166 parser replay.

In `build/gates/phase5/research/2e09b2f/live/`, statsboard.py
and statsBoard.log decode the original files. The direct board
differed at 2,398 positions, all in BLOCK, none in SKY, block
states, palette or sampled biomes. The first was air at physical
(15, −1716, 8), level 0 before save and 10 on reopen. All affected
positions are in the east column at X 2 through 15. Of these,
2,003 were dark before save. The tagged board matched. Proximity
to the east face suggests incoming light. It does not identify a
specific faulty task, missing source or publication order.

Strengthen both lifetimes in CheckerboardReplay. Keep the same
native barriers, captures and byte comparison. After closing each
capture, compare its original BLOCK values with a new, empty
BLOCK-only provider fed from the two columns and their one-chunk
halo. Include all 12 initialized geometry owners, unwrapping FULL
columns for emitter enumeration. A level-15 source can contribute
positive light up to 14 steps away. No additional tickets, edits,
saved arrays, relighting of the live world or retries on mismatch.
The two providers share Minecraft propagation code. The fresh
calculation independently checks installation and publication,
without proving the underlying propagation rules themselves.

In the same research directory, boardOracleA.log and the two
boardOracleA-launch console logs cover a focused two-lifetime
run with the new check. Each board matched the 12-owner reference
at all 2,080,768 positions per lifetime. boardOracleAread.log
independently verified both lifetime pairs, including 32,512 biome
samples per board. The direct digest again began 5ce82764, as in
the reopened side of the failed chain. The writer in that chain
began 4ed19e8c. This focused test includes only the two board
selectors and the harness. The original P5.1 failure remains open.

**East neighbor controls.** Two separate diagnostic writers built
private variants of the reference after the live capture. The variants
are archived as CheckerboardReplay.east and CheckerboardReplay.halo.
Neither variant is part of a gate. In boardBlind/write-console.log
and boardHalo/write-console.log, withholding sources in (1,0) changed
2,398 samples relative to full propagation. Compare the six raw fields
in boardHalo/runtime against both archived lifetimes with halo.py,
digestHalo.log and haloResidual.log. Only the first row uses all
geometry and emitters.

| Reference inputs | Differences from failed writer | Differences from reopen |
|---|---:|---:|
| All 12 owners | 2,398 | 0 |
| Withhold (1,0) sources | 331 | 2,398 |
| Omit (1,0) geometry and sources | 331 | 2,398 |
| Withhold (1,0) and (1,−1) sources | 1,267 | 3,271 |
| Withhold (1,0) and (1,1) sources | 625 | 2,692 |
| Omit the entire eastern neighbor strip | 1,561 | 3,565 |

The all-owner solve matched every archived reopened BLOCK level.
Withholding just the east sources changed the exact same set of
positions as the failure. Of those positions, 2,067 matched the
failed writer. The other 331 had strictly intermediate levels in
the failed writer, in physical sections −40, −39, 77 and 78.
A completely absent donor alone fails to reproduce those levels.
Trace the east donor through initialization, projected imports,
secondary propagation and publication. Establish which state the
server was reading at capture before changing production ordering.
The unmodified reference was restored and rebuilt in restoredBuild.log.

### D169 fresh light import ordering

On January 2 a private writer at cbb4820 captured the 12 initialized
geometry owners after the direct board observation. The fresh solve
passed. See `build/gates/phase5/research/cbb4820/east/` for geom.log,
geometry/runtime/geometry.gz, fields.py and fields.log. The reader
checked the names of all captured block states after decoding the
Minecraft state IDs. Its first attempt initialized registry keys too
early. Calling WorldgenSampling.registries first fixed that setup.
The resulting provider matched all 2,080,768 archived reopened BLOCK
values. Each lifetime's original bytes are separate inputs.

With the donor previously lit, clearing the middle field and hiding
the donor during the scan reproduced the failed writer including
all 331 intermediate levels. See retrytest.log. Removing geometry
was unnecessary. In sidetest.log, queuing the east dark import and
running the west scan before the east repair also reproduced the
writer. The center is in the western scan's 3×3 halo. Its eastern
neighbor is outside it. The scan can remove support with no eastern
source available to restore the full gradient until the next batch.

**Paired control.** In paired/EastReplay.java and pairedtest.log,
use native providers with UNBOUND's server writer configuration
and the captured blocks. Initialize and repair center then west.
Stage the east extension import, reconcile one western column and
observe both board columns before and after the delayed east PRE.
Vary western Z across −1, 0 and 1, a fresh western import versus
rescan, and an explicit donor disable versus no disable. In all 12
schedules the old split reproduced every failed writer level. The
combined task matched the reopened field at every position in all
12 intermediate observations. All 24 final observations matched
the reopened reference. The experiment reproduces a sufficient
ordering. The failed writer did not record its exact executor trace.

**Production change.** The pinned ServerLightingProvider sends
section status and arrays at priority zero, while checkBlock uses
the chunk's completed level. runTasks also splits at 1,000 entries.
Prepare owned source copies and bounded extension policy on the
generation worker. Install statuses, arrays, enables and cutoff from
one existing projected PRE callback. In that callback use the
underlying native engines, preserving the order in LightingProvider.
Going through the server facade again would enqueue a second set
of commands. The existing batch performs reconciliation before the
native solve and POST. Retain saved-light restore and the existing
source, edit and publication checks. No speed or memory gain is
credited from the reduction in task submissions.

red.xml records the new small regression on split delivery, with
level 0 instead of 13. green.xml reached the later edit but the
initialized ProtoChunk lacked a lighting provider. Attach the native
provider and use the chunk's own edit callbacks for removal and
replacement. The projected source test also requires zero writes
to either engine before the task runs.

focused.log and focused/ contain the successful repeat of both
lighting classes, the GameTest compilation and remapped JAR build.
The six focused meta checks M2 and M4 through M8 passed individually.
The full server and clipboard chain must use the same commit and JAR.

On fa2f095 both fresh lifetimes in coordinate-chain-l_a2ccio passed.
In gametest-0w5w374c both 32,512-biome captures reopened byte for byte
and passed the independent BLOCK solve. See independent.log. The
chain stopped at P5.1 because the previous focused Gradle invocation
left no XML for ExactIntegerTest. Do not reuse this run as a sealed
server receipt.

The full build in run-6cwccosk restored all 1,321 tests with zero
failures or skips. See M1.log and M1-index.html in the D169 research
directory. In checkArchive.log the unmodified gate commands for P5.1
and P5.2 passed independently with this XML and the existing archive.
That recheck includes all 19 travel selectors. A new run must still
bind the build, both server lifetimes and all three readers together.

#### Fresh linked replay on ca54441

On January 2 the complete run in
`build/gates/phase5/coordinate-chain-49jzp830/` passed. The receipt
pins ca54441bfda39007b10d60610d96ad32c0575874 and the JAR SHA-256
0834d089d0fe53f464215240949fb46fd922ad714ed05e1b49206e2122857dcd.
M4, P5.1 and P5.2 passed in order. gametest-ghh0d6_u includes
the two fresh captures, both independent twelve-owner BLOCK solves
and both byte-identical reopens with eight steps each. The injected
players-restored failure belonged to logicalTravelRecoveryAtomic,
which passed. The eight signed paths recorded 49 writer and 97
verifier steps apiece.

The packaged reader matched 52 selections, rejected 208 clipped
fields and 156 clipped arguments, and caught the swapped route.
native-clipboard-u707b_mn bound the independent X11 reader to the same
inputs. package-mv4z3vks/rendered.log in build/gates/phase5 records
208 fields after the Overworld return, 70,164 characters for restart
F3+C, three stale response rejections and normal saved shutdown.

See boundClasspath.log through boundVerify.log in the D169 research
directory. The final verifier reported
`Verified 52 server selections through the packaged, X11 and rendered readers`.
All stages ran sequentially under D55 in disposable directories.
The display was private Xvfb. This covers the D125, D154 and D166
linked replay. P5.13 still needs the full copy-path and movement
matrix. No hardware performance or human acceptance is inferred.

### D173 isolated clipboard prerequisites

The D169 failure at fa2f095 depended on the last Gradle test selection.
The linked replay now reads its class and method selectors from P5.1
and P5.2. Before spending either server lifetime it runs those classes
once with one worker, a new output directory, no build cache and a
fresh build token. The task records the actual runtime classpath.
The regular test task retains its own reports and the full M1 gate.

Require exactly one XML file per selected class, all required methods,
positive case counts and zero errors, skips or failures. Check all three
large round trips above 1 Mi characters and the final allocation limits
of under 8 MiB for copy, 14,000,000 bytes for paste and 32 MiB combined.
Require all three mixed writers below 5 MiB each. The ordinary literal
copy assertion remains below 8 KiB. These are caller allocations,
independent of process RSS.

The receipt covers the class list, Gradle log, launch record and every
XML file. Each lifetime checks the receipt before and after execution.
The second launch must match the first receipt. The sealed server and
subsequent readers recheck the same evidence. A bound check cannot
fall back to the shared test directory.

Under `build/gates/phase5/research/217aec9/real/`, unitTrial.log records
299 passing tests from 43 classes in unit-replay-i70wgobu. All 236
existing XML reports retained identical hashes. CoordinatePasteTest
recorded 1,219,082 characters, 4,641,672 bytes for copy and 13,635,600
for paste on the last pass. The three mixed writers allocated 4,637,864,
4,641,008 and 4,641,256 bytes. The verifier rejected a changed XML file.
redReceiptSwap.log reproduced the previously undetected replacement
of the whole receipt between servers. The regression now rejects it.
The earlier ca54441 replay remains separate from this validation.

unitLatest.log repeats the 299 tests on a second fresh Gradle run
(unit-replay-wouq0i38) with the same mutation rejection and intact
shared directory. At 348dbf7 boundClasspath.log passed. D55 declined
the 5,024 MiB server job before launch with 7,750 MiB usable against
8,096 MiB required. See boundServer.log. Neither the new server run
nor its downstream readers have a verdict. In the same research
directory realP5.8.log and realall.log record the separate refusals
of the 8,704 MiB comparison and full gate jobs.

#### D173 fresh linked replay at 44e0cbb

On January 2, 2027, the new run in
`build/gates/phase5/coordinate-chain-n1o2u20_/` used candidate JAR
`0834d089d0fe53f464215240949fb46fd922ad714ed05e1b49206e2122857dcd`.
The raw guard and stage logs are under
`build/gates/phase5/research/44e0cbb/batch/`. The linked prerequisites
ran 299 tests in 43 classes. The two GameTest launches under
gametest-1_j5iull-launch used the same build and isolated unit receipt.
M4, P5.1 and P5.2 passed. All 19 P5.1 selectors ran, including both
teleport paths, paste isolation, recovery and occupied return.
The travel-placed, forced-restored, players-restored and occupied
rebase errors in the verifier log are injected recovery cases.

The eight signed routes recorded 49 writer steps and 97 reader
steps each. Each of two checkerboards checked 2,080,768 BLOCK samples
against twelve geometry owners before saving and again after restart.
Both complete two-column captures matched, including 32,512 biome
samples per board. The package read 52 selections, rejected all
208 clipped fields and 156 clipped arguments and rejected the route
swap. A named chart visit does not establish numerical entry.

The writer logged catch-up of 2,642, 15,414 and 6,990 ms. The largest
followed BoardAtlas capture, synchronous save and flush. The log
does not isolate those costs. Preserve the warnings. This deliberately
blocking fixture cannot establish sustained TPS or D57 frame pacing.

native-clipboard-51a7ogl9 passed on private X11, including 1,088
signed diagonal readbacks, axis and XYZ over 1 Mi characters, and
the 65,535 through 65,537 byte boundaries. The integrated run in
package-9c1qk70o **failed** in lifetime two. It acknowledged both
same-pose corrections and rejected delayed START. After releasing
the delayed CREDIT it timed out at step 45 without a terminal receipt.
No successful rendered receipt or combined verdict was issued.

### D175 correction racing a paste cancellation

The client can see a new HUD view and send CANCEL while the previous
transfer still owns a credit. On the server a placement already retired
that view. If CANCEL wins the race with END_SERVER_TICK, the old
handler called remove directly. That closed the upload without the
empty reply that PasteSession.check would have sent on the next tick.
The missing terminal result matches the D173 timeout. That client log
does not establish the ordering of the original server packets.

The real Fabric regression in coordinatePasteTravel requests an
identical-pose correction while holding a credit. It delivers CANCEL
in the same turn, waits for the next view and requires exactly one
terminal rejection. A second correction waits for the tick rejection
before delivering CANCEL. Also check silent cancellation while the
view is current, an unrelated transfer ID, no unintended movement,
and exact arrival on the subsequent multi-page retry.

On the server thread check the transfer ID before querying authority.
For a retired view the existing check closes the upload and sends its
terminal result through the same connected-player guard as expiration.
A current transfer still closes silently. The session's closed flag
guards late callbacks. Retain disconnect, replacement and stop cleanup.
The wire protocol, permission checks, tick callback and timeouts stay
unchanged.

In `build/gates/phase5/research/44e0cbb/batch/`, cancelRed.log and
cancel-ym6r59kj/executed.xml reproduce the missing rejection.
cancelGreen.log and cancel-1tqlfp4x/executed.xml are the focused retry.
Use the filtered XML for scope. The raw harness marks unselected cases
complete too.
