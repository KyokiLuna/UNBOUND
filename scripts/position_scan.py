#!/usr/bin/env python3
"""Phase 3a evidence: which vanilla entity / block-entity types can store absolute positions in NBT?

Reads the decompiled Yarn sources jar (same one limits_scan.py uses), maps every registered EntityType and
BlockEntityType id to its class chain, and collects from each class's NBT *write* methods:
  - every string key written (putInt("X", ..), put("Pos", ..), ...)
  - position-typed helpers used in those methods (BlockPos / GlobalPos / Vec3d / Brain / codecs / Optional<BlockPos> ...)
Output: src/main/resources/data/unbound/position_scan.json  (generated, committed; --verify recomputes and diffs).

This is *evidence*, not the classification. The classification lives in position_registry.json and is checked against
this evidence by PositionRegistryCoverageTest: every key that looks positional here must be covered by a rewrite rule there.
"""
import json, os, re, sys, zipfile, glob

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "src/main/resources/data/unbound/position_scan.json")
RULES = os.path.join(ROOT, "src/main/resources/data/unbound/position_rules.json")
REGISTRY = os.path.join(ROOT, "src/main/resources/data/unbound/position_registry.json")

WRITE_METHODS = ("writeCustomDataToNbt", "writeNbt", "writeData", "writeCustomNbt", "writeComponents", "writeNbtWithoutId", "saveAdditional")
HELPER_PAT = re.compile(r"\b(BlockPos|GlobalPos|Vec3d|Vec3i|ChunkPos|ChunkSectionPos|Brain|Codec|NbtHelper\.fromBlockPos|toNbtList|putIntArray|BlockBox|BlockPos\.CODEC|Optional<BlockPos>|GlobalPos\.CODEC)\b")
KEY_PAT = re.compile(r'\.(?:put(?:Int|Long|Double|Float|Short|Byte|Boolean|String|UuidArray|IntArray|LongArray|ByteArray)?|putUuid|putBlockPos|putCompound|remove|add|get(?:Int|Long|Double|Float|Short|Byte|Boolean|String|Compound|List|IntArray|LongArray|ByteArray|UuidArray)?|contains|containsUuid|getUuid|getOrCreateSubNbt|getSubNbt)\(\s*"([^"]+)"')
CONST_PAT = re.compile(r'static final String ([A-Z0-9_]+)\s*=\s*"([^"]+)"')
CONST_USE = re.compile(r'\.(?:put[A-Za-z]*|get[A-Za-z]*|contains[A-Za-z]*|remove|getOrCreateSubNbt|getSubNbt)\(\s*([A-Z][A-Z0-9_]+)\b')
POSITIONAL_KEY = re.compile(r"(?i)^(x|y|z|pos|position|.*pos|.*_pos|home.*|hive.*|flower.*|bound[xyz]?|tile[xyz]|sleeping[xyz]|.*target.*|.*beam.*|exit.*|.*portal.*|.*spawn[xyz]?|.*anchor.*|leash|treasure.*|travel.*|.*center.*|.*origin.*|boundingbox|bb|chunk[xz]|.*coords?.*|.*location.*|.*dest.*|.*waypoint.*|.*lodestone.*|.*bed.*|.*job.*|.*meeting.*|.*memories.*|brain|.*ticks?|.*structure.*|.*start.*|.*end.*)$")


def find_sources_jar():
    pats = [os.path.join(ROOT, ".gradle/loom-cache/minecraftMaven/net/minecraft/minecraft-merged-*/*/*-sources.jar"),
            os.path.expanduser("~/.gradle/caches/fabric-loom/minecraftMaven/net/minecraft/minecraft-merged-*/*/*-sources.jar")]
    for p in pats:
        hits = sorted(glob.glob(p))
        if hits:
            return hits[0]
    sys.exit("sources jar missing: run ./gradlew genSources")


class Sources:
    def __init__(self, jar):
        self.z = zipfile.ZipFile(jar)
        self.index = {}
        for n in self.z.namelist():
            if n.endswith(".java"):
                self.index.setdefault(os.path.basename(n)[:-5], []).append(n)
        self.cache = {}
        self.nested = {}  # inner simple name -> outer class file (e.g. TextDisplayEntity -> DisplayEntity)

    def text(self, cls):
        if cls in self.nested:
            return self.text(self.nested[cls])
        if cls in self.cache:
            return self.cache[cls]
        names = self.index.get(cls)
        if not names:
            self.cache[cls] = None
            return None
        # prefer net/minecraft/entity or block/entity
        names.sort(key=lambda n: (("/entity/" not in n), n))
        t = self.z.read(names[0]).decode("utf-8", "replace")
        self.cache[cls] = t
        return t


def parent_of(text, cls):
    m = re.search(r"\bclass\s+" + re.escape(cls) + r"(?:<[^{]*?>)?\s+extends\s+([A-Za-z0-9_]+)", text)
    return m.group(1) if m else None


def method_bodies(text, names):
    """Yield (name, body) for every method whose name is in names (brace matched)."""
    out = []
    for m in re.finditer(r"\b(" + "|".join(names) + r")\s*\(([^)]*)\)\s*(?:throws [A-Za-z, ]+)?\{", text):
        i = m.end()
        depth = 1
        while i < len(text) and depth:
            c = text[i]
            if c == "{": depth += 1
            elif c == "}": depth -= 1
            i += 1
        out.append((m.group(1), text[m.end():i]))
    return out


# classes whose NBT is written by a collaborator rather than by the entity / block entity class chain itself
COLLABORATORS = {
    "SculkCatalystBlockEntity": ["SculkSpreadManager"],
    "SculkSensorBlockEntity": ["Vibrations", "Vibration", "VibrationSelector"],
    "SculkShriekerBlockEntity": ["Vibrations", "Vibration", "VibrationSelector"],
    "AllayEntity": ["Vibrations", "Vibration", "VibrationSelector"],
    "WardenEntity": ["Vibrations", "Vibration", "VibrationSelector"],
    "BeehiveBlockEntity": ["BeeEntity"],
}


def scan_class(src, cls):
    chain, c = [], cls
    seen = set()
    while c and c not in seen and src.text(c) is not None:
        seen.add(c)
        chain.append(c)
        c = parent_of(src.text(c), c)
    per = {}
    for k in chain:
        keys, helpers = set(), set()
        t = src.text(k)
        consts = dict(CONST_PAT.findall(t))
        # keys: every NBT accessor in the class (write AND read side), constants resolved
        keys.update(KEY_PAT.findall(t))
        keys.update(consts[c] for c in CONST_USE.findall(t) if c in consts)
        for name, body in method_bodies(t, WRITE_METHODS):
            helpers.update(h for h in HELPER_PAT.findall(body))
        if keys or helpers:
            per[k] = {"keys": sorted(keys), "helpers": sorted(helpers)}
    for extra in COLLABORATORS.get(cls, []):
        t = src.text(extra)
        if t is None:
            continue
        keys = set(KEY_PAT.findall(t)) | {v for k2, v in CONST_PAT.findall(t)}
        keys |= set(re.findall(r'(?:optionalFieldOf|fieldOf)\("([^"]+)"', t))
        per[extra + " (collaborator)"] = {"keys": sorted(keys), "helpers": []}
        chain.append(extra + " (collaborator)")
    return chain, per


def structure_keys(src):
    """Every NBT key used by structure pieces and starts (net/minecraft/structure, world/gen/structure)."""
    out = {}
    for name in sorted(src.index):
        for path in src.index[name]:
            if not (path.startswith("net/minecraft/structure/") or path.startswith("net/minecraft/world/gen/structure/")):
                continue
            t = src.z.read(path).decode("utf-8", "replace")
            ks = set(KEY_PAT.findall(t)) | set(re.findall(r'(?:optionalFieldOf|fieldOf)\("([^"]+)"', t))
            consts = dict(CONST_PAT.findall(t))
            ks |= {consts[c] for c in CONST_USE.findall(t) if c in consts}
            if ks:
                out[name] = sorted(ks)
    return out


def registered(src, file, pattern):
    t = src.z.read(file).decode()
    out = {}
    for m in re.finditer(pattern, t):
        cls = m.group(2)
        if "." in cls:  # nested class such as DisplayEntity.TextDisplayEntity
            outer, inner = cls.split(".")[0], cls.split(".")[-1]
            src.nested[inner] = outer
            cls = inner
        out[m.group(1)] = cls
    return out


def memory_modules(src):
    """MemoryModuleType registrations with their codec text; positional if the codec mentions a position type."""
    t = src.text("MemoryModuleType")
    out = {}
    for m in re.finditer(r'register\("([a-z_0-9]+)"(?:,\s*([^;]*?))?\);', t):
        codec = m.group(2) or ""
        out[m.group(1)] = {"persistent": bool(codec), "positional": bool(re.search(r"GlobalPos|BlockPos|Vec3d|Vec3i|ChunkPos", codec)), "codec": codec.strip()[:80]}
    return out


def build():
    jar = find_sources_jar()
    src = Sources(jar)
    ents = registered(src, "net/minecraft/entity/EntityType.java", r'EntityType\.register\("([a-z_0-9]+)",\s*Builder\.create\(([A-Za-z0-9_.]+)::new')
    bes = registered(src, "net/minecraft/block/entity/BlockEntityType.java", r'BlockEntityType\.create\("([a-z_0-9]+)",\s*Builder\.create\(([A-Za-z0-9_.]+)::new')
    # player is registered with a null factory
    ents.setdefault("player", "PlayerEntity")
    res = {"jar": os.path.basename(jar), "memory_modules": memory_modules(src), "structure_keys": structure_keys(src), "entities": {}, "block_entities": {}}
    for kind, table in (("entities", ents), ("block_entities", bes)):
        for id_, cls in sorted(table.items()):
            chain, per = scan_class(src, cls)
            allkeys = sorted({k for v in per.values() for k in v["keys"]})
            res[kind][id_] = {
                "class": cls,
                "chain": chain,
                "keys": allkeys,
                "positional_keys": [k for k in allkeys if POSITIONAL_KEY.match(k)],
                "helpers": {c: v["helpers"] for c, v in per.items() if v["helpers"]},
            }
    return res


def classify(res):
    """Merge scan evidence with the hand-written rules: every type is either NONE (reviewed, cited) or PATHS (rules that apply)."""
    rules = json.load(open(RULES))
    rule_keys, rule_by_key = set(), {}
    for r in rules["deep"]:
        ks = r.get("keys") or ([r["key"]] if "key" in r else ["x", "y", "z"])
        for k in ks:
            rule_keys.add(k); rule_by_key.setdefault(k, set()).add(r["id"])
    allowed = rule_keys | set(rules["benign"]) | set(rules["noise_keys"]) | set(rules["compound_parts"])
    out = {"rules_file": "position_rules.json", "scan_file": "position_scan.json", "entities": {}, "block_entities": {}, "unreviewed": {}}
    for kind in ("entities", "block_entities"):
        for id_, v in res[kind].items():
            hit = sorted(set(v["keys"]) & rule_keys)
            unrev = sorted(set(v["keys"]) - allowed)
            if unrev:
                out["unreviewed"][kind + ":" + id_] = unrev
            rule_ids = sorted({rid for k in hit for rid in rule_by_key[k]})
            universal = {"entity-pos"} if kind == "entities" else {"be-root"}
            specific = [r for r in rule_ids if r not in universal]
            out[kind][id_] = {
                "class": v["class"],
                "classification": "specific" if specific else ("universal" if hit else "none"),
                "universal_rules": sorted(set(rule_ids) & universal),
                "rules": specific,
                "keys_matching_rules": hit,
                "evidence": "%s; %d NBT keys read across chain %s; %s" % (
                    v["class"], len(v["keys"]), "->".join(v["chain"]),
                    ("positional keys beyond the universal one: " + ", ".join(k for k in hit if k not in ("Pos", "x", "y", "z"))) if specific else "only the universal position (%s) is positional; every other key reviewed benign (position_rules.json)" % ("Pos" if kind == "entities" else "x,y,z")),
            }
    return out


def main():
    res = build()
    text = json.dumps(res, indent=1, sort_keys=True) + "\n"
    reg = classify(res)
    regtext = json.dumps(reg, indent=1, sort_keys=True) + "\n"
    if "--verify" in sys.argv:
        cur = open(OUT).read() if os.path.exists(OUT) else ""
        curreg = open(REGISTRY).read() if os.path.exists(REGISTRY) else ""
        if reg["unreviewed"]:
            print("unreviewed NBT keys (add to position_rules.json after reading the source): %s" % json.dumps(reg["unreviewed"]), file=sys.stderr)
            sys.exit(1)
        if cur != text or curreg != regtext:
            print("position_scan.json is stale; run scripts/position_scan.py", file=sys.stderr)
            sys.exit(1)
        print("position_scan.json up to date: %d entity types, %d block entity types" % (len(res["entities"]), len(res["block_entities"])))
        return
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    open(OUT, "w").write(text)
    open(REGISTRY, "w").write(regtext)
    if reg["unreviewed"]:
        print("WARNING unreviewed keys:", json.dumps(reg["unreviewed"]))
    print("wrote", OUT, "%d entity types, %d block entity types" % (len(res["entities"]), len(res["block_entities"])))


if __name__ == "__main__":
    main()
