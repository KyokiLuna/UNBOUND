#!/usr/bin/env python3
"""Phase 0 / check P0.5: build and verify the vanilla-limits ledger from decompiled Minecraft 1.20.1 sources.

    python3 scripts/limits_scan.py --generate    scan the sources jar, write LIMITS.json and LIMITS.md
    python3 scripts/limits_scan.py --verify      re-check every citation line-by-line; exit 0 only if all hold

Citations are (class file, 1-based line, sha256 of the stripped line text). Nothing is trusted from memory:
`--generate` fails if a required topic has no matching source line, and `--verify` fails if any cited line no
longer hashes the same (different mappings/decompiler/version) or if LIMITS.md differs from what LIMITS.json renders.

The sources jar comes from `./gradlew genSources` (Loom cache). `--verify` runs genSources itself if the jar is missing.
Exit codes: 0 PASS, 1 FAIL.
"""
import glob
import hashlib
import json
import os
import re
import subprocess
import sys
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
JSON_PATH = os.path.join(ROOT, "LIMITS.json")
MD_PATH = os.path.join(ROOT, "LIMITS.md")
MC = "1.20.1"
MAPPINGS = "yarn 1.20.1+build.10"
JAR_MARK = "1.20.1-net.fabricmc.yarn.1_20_1.1.20.1+build.10"
M = "net/minecraft/"

# topic id, title, derived (computed from cited constants, flagged DERIVED), rules [(class file, regex)]
TOPICS = [
    ("blockpos-packing", "BlockPos packing widths",
     "SIZE_BITS_X = SIZE_BITS_Z = 1 + floorLog2(smallestEncompassingPowerOfTwo(30,000,000)) = 1 + 25 = 26; "
     "SIZE_BITS_Y = 64 - 26 - 26 = 12 (Y is 12 bits, i.e. 4096 values).",
     [(M + "util/math/BlockPos.java", r"SIZE_BITS_Z = SIZE_BITS_X = 1 \+ MathHelper\.floorLog2"),
      (M + "util/math/BlockPos.java", r"SIZE_BITS_Y = 64 - SIZE_BITS_X - SIZE_BITS_Z"),
      (M + "util/math/BlockPos.java", r"l \|= \(\(long\)x & BITS_X\) << BIT_SHIFT_X")]),
    ("chunkpos-sectionpos-packing", "ChunkPos and ChunkSectionPos packing",
     "ChunkPos packs two full 32-bit ints into a long. ChunkSectionPos packs x:22, y:20, z:22 bits "
     "(section coordinate range +-2^21, i.e. +-33,554,432 blocks horizontally).",
     [(M + "util/math/ChunkPos.java", r"return \(long\)chunkX & 0xFFFFFFFFL"),
      (M + "util/math/ChunkSectionPos.java", r"l \|= \(\(long\)x & 0x3FFFFFL\) << 42"),
      (M + "util/math/ChunkSectionPos.java", r"l \|= \(\(long\)y & 0xFFFFFL\) << 0"),
      (M + "util/math/ChunkSectionPos.java", r"return l \|= \(\(long\)z & 0x3FFFFFL\) << 20")]),
    ("world-bounds", "World bounds and spawnable height",
     "Horizontal block validity is [-30,000,000, 30,000,000); vertical validity is [-20,000,000, 20,000,000).",
     [(M + "world/World.java", r"HORIZONTAL_LIMIT = 30000000"),
      (M + "world/World.java", r"MAX_Y = 20000000"),
      (M + "world/World.java", r"MIN_Y = -20000000"),
      (M + "world/World.java", r"pos\.getX\(\) >= -30000000"),
      (M + "world/World.java", r"return y < -20000000")]),
    ("world-border", "World border limit",
     "Border center clamp is +-29,999,984; the default border's size argument is 59,999,968 (7th constructor parameter, per the cited signature).",
     [(M + "world/border/WorldBorder.java", r"MAX_CENTER_COORDINATES = 2\.9999984E7"),
      (M + "world/border/WorldBorder.java", r"int maxRadius = 29999984"),
      (M + "world/border/WorldBorder.java", r"DEFAULT_BORDER = new Properties"),
      (M + "world/border/WorldBorder.java", r"Properties\(double centerX, double centerZ, double damagePerBlock, double safeZone, int warningBlocks, int warningTime, double size")]),
    ("max-dimension-height", "Maximum dimension height",
     "MAX_HEIGHT = (1 << 12) - 32 = 4064; MAX_COLUMN_HEIGHT = 4064/2 - 1 = 2031; MIN_HEIGHT = 2031 - 4064 + 1 = -2032. "
     "A dimension's min_y must lie in [-2032, 2031] and min_y + height <= 2032.",
     [(M + "world/dimension/DimensionType.java", r"MAX_HEIGHT = \(1 << SIZE_BITS_Y\) - 32"),
      (M + "world/dimension/DimensionType.java", r"MAX_COLUMN_HEIGHT = \(MAX_HEIGHT >> 1\) - 1"),
      (M + "world/dimension/DimensionType.java", r"MIN_HEIGHT = MAX_COLUMN_HEIGHT - MAX_HEIGHT \+ 1"),
      (M + "world/dimension/DimensionType.java", r'fieldOf\("min_y"\)'),
      (M + "world/dimension/DimensionType.java", r"i \+ j > MAX_COLUMN_HEIGHT \+ 1")]),
    ("noise-wrap", "Noise wrap period",
     "Perlin coordinates are wrapped with period 33,554,432 (2^25) before sampling, so vanilla terrain noise is periodic at 2^25 blocks.",
     [(M + "util/math/noise/OctavePerlinNoiseSampler.java", r"3\.3554432E7")]),
    ("entity-position-clamps", "Entity position clamps",
     "Player movement packets are clamped to +-30,000,000 horizontally and +-20,000,000 vertically.",
     [(M + "server/network/ServerPlayNetworkHandler.java", r"MathHelper\.clamp\(d, -3\.0E7, 3\.0E7\)"),
      (M + "server/network/ServerPlayNetworkHandler.java", r"MathHelper\.clamp\(d, -2\.0E7, 2\.0E7\)")]),
    ("movement-packet-limits", "Movement and teleport packet limits",
     "Relative entity moves carry three 16-bit shorts; when a delta does not fit in [-32768, 32767] the server falls back to a "
     "full position packet carrying doubles.",
     [(M + "network/packet/s2c/play/EntityS2CPacket.java", r"protected final short deltaX;"),
      (M + "server/network/EntityTrackerEntry.java", r"l < -32768L \|\| l > 32767L"),
      (M + "network/packet/s2c/play/EntityPositionS2CPacket.java", r"this\.x = buf\.readDouble\(\)")]),
    ("region-file-naming", "Region file naming",
     "Region files are named r.<regionX>.<regionZ>.mca with int region coordinates (chunk coordinate >> 5).",
     [(M + "world/storage/RegionBasedStorage.java", r'"r\." \+ pos\.getRegionX\(\)'),
      (M + "world/storage/RegionBasedStorage.java", r'MCA_EXTENSION = "\.mca"'),
      (M + "util/math/ChunkPos.java", r"return this\.x >> 5")]),
    ("nbt-position-storage", "NBT position storage conventions",
     "Block positions are stored as three NBT ints (X, Y, Z); entity positions are stored as a list of doubles under Pos.",
     [(M + "nbt/NbtHelper.java", r'nbtCompound\.putInt\("X", pos\.getX\(\)\)'),
      (M + "entity/Entity.java", r'nbt\.put\("Pos", this\.toNbtList\(this\.getX\(\), this\.getY\(\), this\.getZ\(\)\)\)')]),
    ("client-chunk-cache", "Client chunk cache indexing",
     "The client stores chunks in a fixed ring array indexed by floorMod of the chunk coordinates by the view diameter.",
     [(M + "client/world/ClientChunkManager.java", r"Math\.floorMod\(chunkZ, this\.diameter\)")]),
    ("void-death", "Void / out-of-world death rule",
     "Entities are sent to tickInVoid when below the dimension's bottom Y minus 64.",
     [(M + "entity/Entity.java", r"this\.getY\(\) < \(double\)\(this\.getWorld\(\)\.getBottomY\(\) - 64\)")]),
]


def find_sources_jar():
    pats = [os.path.join(ROOT, ".gradle/loom-cache/minecraftMaven/net/minecraft/minecraft-merged-*/*/*-sources.jar"),
            os.path.expanduser("~/.gradle/caches/fabric-loom/minecraftMaven/net/minecraft/minecraft-merged-*/*/*-sources.jar")]
    for pat in pats:
        for j in sorted(glob.glob(pat)):
            if JAR_MARK in j:
                return j
    return None


def ensure_jar():
    jar = find_sources_jar()
    if jar:
        return jar
    print("sources jar missing; running ./gradlew genSources (takes a few minutes)...", flush=True)
    subprocess.run(["./gradlew", "genSources", "--no-daemon", "--console=plain"], cwd=ROOT, check=False,
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    return find_sources_jar()


def sha(text):
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def read_lines(zf, name):
    return zf.read(name).decode("utf-8", "replace").split("\n")


def scan(jar):
    """Return (ledger dict, errors)."""
    errors, topics = [], []
    with zipfile.ZipFile(jar) as zf:
        names = set(zf.namelist())
        cache = {}
        for tid, title, derived, rules in TOPICS:
            cites = []
            for fname, rx in rules:
                if fname not in names:
                    errors.append(f"{tid}: class file {fname} not in sources jar")
                    continue
                lines = cache.setdefault(fname, read_lines(zf, fname))
                hits = [i for i, l in enumerate(lines, 1) if re.search(rx, l)]
                if not hits:
                    errors.append(f"{tid}: no line matches /{rx}/ in {fname}")
                    continue
                for i in hits[:2]:
                    text = lines[i - 1].strip()
                    cites.append({"file": fname, "line": i, "sha256": sha(text),
                                  "excerpt": (text[:117] + "...") if len(text) > 120 else text})
            topics.append({"id": tid, "title": title, "derived": derived, "citations": cites})
    return {"minecraft": MC, "mappings": MAPPINGS, "topics": topics}, errors


def render(ledger):
    out = ["# LIMITS — vanilla coordinate chokepoints (Minecraft %s, %s)" % (ledger["minecraft"], ledger["mappings"]), "",
           "**Generated by `scripts/limits_scan.py --generate` from LIMITS.json. Do not edit by hand** "
           "(`--verify` fails if this file differs from what the JSON renders, or if any cited line no longer matches its hash).", "",
           "Each citation is `class file:line` in the decompiled Yarn sources (`./gradlew genSources`). "
           "*Derived* lines are arithmetic on cited constants, not citations.", ""]
    for t in ledger["topics"]:
        out += [f"## {t['title']}", "", f"`{t['id']}` · **Derived:** {t['derived']}", "",
                "| Citation | Source line (excerpt) |", "|---|---|"]
        for c in t["citations"]:
            short = c["file"].replace("net/minecraft/", "")
            excerpt = c["excerpt"].replace("|", "\\|")
            out.append(f"| `{short}:{c['line']}` | `{excerpt}` |")
        out.append("")
    out += ["## What this means for UNBOUND", "",
            "- Horizontal and vertical **block** coordinates are hard-bounded by validity checks (+-30M / +-20M), by 26/12-bit packing in "
            "`BlockPos`, and by 22/20/22-bit packing in `ChunkSectionPos`. These bounds exist in vanilla *code paths*, which is why "
            "UNBOUND keeps vanilla on small physical coordinates and holds the unbounded value in the logical layer.",
            "- Terrain noise is periodic at 2^25 blocks; unbounded worldgen needs per-superregion seeding (Phase 4).",
            "- Region files and NBT use 32-bit ints for positions; UNBOUND region storage is separate (Phase 2).",
            "- A dimension's height cannot exceed 4064 and `min_y` lies in [-2032, 2031]; the vertical axis therefore needs the same "
            "window-and-rebase treatment as horizontal (Phase 3c).",
            "- Entity moves beyond a 16-bit delta fall back to full double-precision position packets; physical entity positions must "
            "stay small for those doubles to stay exact (Phase 3 `P3.6`).",
            "- The void rule is tied to the dimension's bottom Y, so an unbounded-Y dimension needs its own out-of-world policy (Phase 5 `P5.5`).",
            ""]
    return "\n".join(out)


def generate():
    jar = ensure_jar()
    if not jar:
        print("FAIL: cannot find or generate the Yarn sources jar")
        return 1
    ledger, errors = scan(jar)
    if errors:
        print("FAIL: ledger incomplete:\n  " + "\n  ".join(errors))
        return 1
    with open(JSON_PATH, "w") as fh:
        json.dump(ledger, fh, indent=1)
        fh.write("\n")
    with open(MD_PATH, "w") as fh:
        fh.write(render(ledger))
    n = sum(len(t["citations"]) for t in ledger["topics"])
    print(f"PASS: wrote LIMITS.json and LIMITS.md ({len(ledger['topics'])} topics, {n} citations)")
    return 0


def verify():
    required = {t[0] for t in TOPICS}
    if not os.path.exists(JSON_PATH):
        print("FAIL: LIMITS.json missing; run --generate")
        return 1
    ledger = json.load(open(JSON_PATH))
    have = {t["id"]: t for t in ledger["topics"]}
    errors = [f"required topic missing or uncited: {tid}" for tid in sorted(required) if not have.get(tid, {}).get("citations")]
    jar = ensure_jar()
    if not jar:
        print("FAIL: cannot find or generate the Yarn sources jar")
        return 1
    checked = 0
    with zipfile.ZipFile(jar) as zf:
        names, cache = set(zf.namelist()), {}
        for t in ledger["topics"]:
            for c in t["citations"]:
                if c["file"] not in names:
                    errors.append(f"{t['id']}: {c['file']} not in sources jar")
                    continue
                lines = cache.setdefault(c["file"], read_lines(zf, c["file"]))
                if c["line"] > len(lines) or sha(lines[c["line"] - 1].strip()) != c["sha256"]:
                    errors.append(f"{t['id']}: {c['file']}:{c['line']} no longer matches its recorded hash")
                checked += 1
    if not os.path.exists(MD_PATH) or open(MD_PATH).read() != render(ledger):
        errors.append("LIMITS.md differs from what LIMITS.json renders (hand edit or stale; re-run --generate)")
    if errors:
        print("FAIL:\n  " + "\n  ".join(errors))
        return 1
    print(f"PASS: {len(required)} topics, {checked} citations re-verified against the sources jar")
    return 0


if __name__ == "__main__":
    if "--generate" in sys.argv:
        sys.exit(generate())
    if "--verify" in sys.argv:
        sys.exit(verify())
    print(__doc__)
    sys.exit(2)
