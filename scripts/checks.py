#!/usr/bin/env python3
"""Check implementations used by gate_defs.py. Exit codes: 0 PASS, 1 FAIL, 3 TODO (not implemented / test absent)."""
import glob
import json
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile
import zlib
from pathlib import Path

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SPATIAL = os.path.join(ROOT, "src/main/java/dev/kyoki/unbound/spatial")
PASS, FAIL, TODO = 0, 1, 3


def out(code, msg):
    print(("PASS: " if code == 0 else "TODO: " if code == 3 else "FAIL: ") + msg)
    return code


def read(path):
    with open(os.path.join(ROOT, path), encoding="utf-8") as fh:
        return fh.read()


# ---------------------------------------------------------------- meta checks
def status_cap(_):
    n = len(read("STATUS.md").splitlines())
    return out(PASS if n <= 150 else FAIL, f"STATUS.md has {n} lines (cap 150)")


def production_jars():
    return [j for j in glob.glob(os.path.join(ROOT, "build/libs/*.jar"))
            if not j.endswith(("-sources.jar", "-dev.jar"))]


def palette_refmap(args):
    """A dev JVM accepts <init>* even when Loom maps it to just one overload."""
    jars = args or production_jars()
    if not jars:
        return out(FAIL, "no remapped production JAR")
    mixin = "dev/kyoki/unbound/worldgen/mixin/GenerationPaletteMixin"
    for jar in jars:
        try:
            with zipfile.ZipFile(jar) as z:
                refs = json.loads(z.read("minecraft-unbound-refmap.json"))
            for group in (refs["mappings"], refs["data"]["named:intermediary"]):
                methods = group[mixin]
                constructors = {key: value for key, value in methods.items() if key.startswith("<init>")}
                target = "L" + methods["net/minecraft/world/chunk/PalettedContainer"] + ";<init>("
                if (len(set(constructors.values())) != 3 or len(constructors) != 3
                        or any(not key.startswith("<init>(") or not value.startswith(target)
                               for key, value in constructors.items())):
                    return out(FAIL, f"{jar} lacks three distinct mapped palette constructors: {constructors}")
        except (OSError, KeyError, ValueError, zipfile.BadZipFile) as error:
            return out(FAIL, f"cannot verify {jar}: {error}")
    return out(PASS, f"three distinct palette constructors in both mappings of {len(jars)} JAR(s)")


# Minecraft 1.20.1 Yarn build 10, intermediary nested classes of DensityFunctionTypes.
# A class-name string still has the named spelling in production. Require real ldc instructions.
DENSITY_TYPES = {
    "LogicalNoise": {6924, 6931, 6934, 6937, 6938, 6940, 6944, 6945},
    "GenerationQuartCache": {6923, 6927, 6937, 6938, 6940},
}


def density_remap(args):
    jars = args or production_jars()
    if not jars:
        return out(FAIL, "no remapped production JAR")
    for jar in jars:
        try:
            with zipfile.ZipFile(jar) as archive:
                manifest = json.loads(archive.read("fabric.mod.json"))
                lines = archive.read(manifest["accessWidener"]).decode().splitlines()
            if lines[0].split() != ["accessWidener", "v2", "intermediary"]:
                return out(FAIL, f"{jar} lacks an intermediary access widener")
            opened = {parts[2] for line in lines if len(parts := line.split()) >= 3
                      and parts[:2] == ["accessible", "class"]}
            for owner, suffixes in DENSITY_TYPES.items():
                needed = {f"net/minecraft/class_6916$class_{i}" for i in suffixes}
                if missing := needed - opened:
                    return out(FAIL, f"{jar} missing density class access {sorted(missing)}")
                if owner == "LogicalNoise":
                    needed.add("net/minecraft/class_5822")  # public InterpolatedNoiseSampler
                code = subprocess.run(["javap", "-J-Xmx64m", "-J-XX:ActiveProcessorCount=1",
                                       "-classpath", jar, "-p", "-c", "dev.kyoki.unbound.worldgen." + owner],
                                      text=True, capture_output=True, check=True, timeout=30).stdout
                literals = set(re.findall(r"\bldc(?:_w)?\s+#\d+\s+// class (\S+)", code))
                if "java/lang/Class.getSimpleName:" in code or not needed <= literals:
                    return out(FAIL, f"{jar} {owner} uses name dispatch or lacks {sorted(needed - literals)}")
        except (OSError, KeyError, IndexError, ValueError, zipfile.BadZipFile, subprocess.SubprocessError) as error:
            return out(FAIL, f"cannot verify density dispatch in {jar}: {error}")
    return out(PASS, f"mapped terrain and climate class literals and access in {len(jars)} JAR(s)")


def jar_clean(_):
    jars = production_jars()
    if not jars:
        return out(FAIL, "no production jar in build/libs (run the build first)")
    bad = []
    for j in jars:
        with zipfile.ZipFile(j) as z:
            bad += [n for n in z.namelist() if any(marker in n.lower() for marker in (
                    "gametest", "unbound_test", "/review/", "unbound_review", "/perf/",
                    "unbound_perf", "unbound_native_perf", "unbound_vanilla_perf"))]
    return out(FAIL if bad else PASS, f"test-mod entries in jar: {bad[:5]}" if bad else f"{len(jars)} jar(s) clean")


NARROW = re.compile(r"\.(longValue|intValue|doubleValue|floatValue|shortValue|byteValue)\s*\(")


def bigint_narrowing(_):
    hits = []
    for f in glob.glob(os.path.join(SPATIAL, "**/*.java"), recursive=True):
        for i, line in enumerate(open(f, encoding="utf-8"), 1):
            if NARROW.search(line) and "UNBOUND-ALLOW:" not in line:
                hits.append(f"{os.path.relpath(f, ROOT)}:{i}")
    return out(FAIL if hits else PASS, f"narrowing calls: {hits[:10]}" if hits else "no narrowing in spatial/ (vacuous if empty)")


def ids_in_gates_md():
    ids = set()
    for line in read("GATES.md").splitlines():
        m = re.match(r"\|\s*((?:M\d+)|(?:P\d\.(?:\d+|H)))\s*\|", line)
        if m:
            ids.add(m.group(1))
    return ids


def docs_sync(_):
    sys.path.insert(0, os.path.join(ROOT, "scripts"))
    import gate_defs
    defs = {c[0] for c in gate_defs.META} | {c[0] for ph in gate_defs.PHASES.values() for c in ph}
    docs = ids_in_gates_md()
    missing_doc, missing_defs = sorted(defs - docs), sorted(docs - defs)
    if missing_doc or missing_defs:
        return out(FAIL, f"in defs not docs: {missing_doc}; in docs not defs: {missing_defs}")
    return out(PASS, f"{len(defs)} check ids agree")


def pending_review(phase):
    records = [f"acceptance/phase{phase}.md"]
    if phase == 5:
        records.append("acceptance/phase5-d34.md")
    for record in records:
        try:
            if "STATUS: ACCEPTED" not in read(record).splitlines():
                return record
        except OSError:
            return record
    return None


def prior_gates(args):
    sys.path.insert(0, os.path.join(ROOT, "scripts"))
    import gate_defs
    n = int(args[0])
    if n == 0:
        return out(PASS, "phase 0 has no predecessor")
    p = os.path.join(ROOT, "gates/results", f"phase{n-1}.json")
    if not os.path.exists(p):
        return out(FAIL, f"gates/results/phase{n-1}.json missing: run `gate.py {n-1}` first")
    with open(p, encoding="utf-8") as report:
        res = json.load(report)
    if not res.get("machine_complete"):
        return out(FAIL, f"phase {n-1} is not machine-complete")
    if n == 6:
        # A historical machine_complete flag predates the current Phase 5 contract.
        required = {cid for cid, _, _ in gate_defs.meta_for(5) + gate_defs.PHASES[5]
                    if not cid.endswith(".H")}
        rows = res.get("checks")
        if not isinstance(rows, list) or any(not isinstance(row, dict) for row in rows):
            return out(FAIL, "phase 5 has no complete machine check report")
        missing = sorted(cid for cid in required
                         if [row.get("status") for row in rows if row.get("id") == cid] != ["PASS"])
        if missing:
            return out(FAIL, f"phase 5 needs exactly one pass per current check, review {missing}")
    if (n - 1) in gate_defs.HUMAN_PHASES and (record := pending_review(n - 1)):
        return out(FAIL, f"phase {n-1} awaits human acceptance ({record})")
    return out(PASS, f"phase {n-1} passed at {res.get('git_sha', '?')[:10]}")


def no_disabled(_):
    pat = re.compile(r"@Disabled|Assumptions\.|assumeTrue|assumeFalse")
    hits = []
    for f in glob.glob(os.path.join(ROOT, "src/**/*.java"), recursive=True):
        for i, line in enumerate(open(f, encoding="utf-8"), 1):
            if pat.search(line):
                hits.append(f"{os.path.relpath(f, ROOT)}:{i}")
    return out(FAIL if hits else PASS, f"skipped-test markers: {hits[:10]}" if hits else "no skipped tests")


# ---------------------------------------------------------------- phase 0
EXPECTED = {
    "minecraft_version": "1.20.1", "yarn_mappings": "1.20.1+build.10",
    "loader_version": "0.15.11", "fabric_version": "0.92.2+1.20.1",
}


def toolchain(_):
    props = dict(l.strip().split("=", 1) for l in read("gradle.properties").splitlines() if "=" in l and not l.startswith("#"))
    errs = [f"{k}={props.get(k)!r} want {v!r}" for k, v in EXPECTED.items() if props.get(k) != v]
    if "gradle-8.8-" not in read("gradle/wrapper/gradle-wrapper.properties"):
        errs.append("gradle wrapper is not 8.8")
    b = read("build.gradle")
    if "version '1.6.12'" not in b:
        errs.append("loom is not 1.6.12")
    if "options.release = 17" not in b:
        errs.append("release is not 17")
    return out(FAIL if errs else PASS, "; ".join(errs) if errs else "toolchain matches pinned set")


def junit_cases(directory):
    """Yield (classname, name, status) from every TEST-*.xml / junit.xml under a directory."""
    files = glob.glob(os.path.join(ROOT, directory, "**/*.xml"), recursive=True)
    for f in files:
        try:
            root = ET.parse(f).getroot()
        except ET.ParseError:
            continue
        for tc in root.iter("testcase"):
            status = "pass"
            if tc.find("failure") is not None or tc.find("error") is not None:
                status = "fail"
            elif tc.find("skipped") is not None:
                status = "skip"
            yield tc.get("classname", ""), tc.get("name", ""), status


def summarize(cases):
    cases = list(cases)
    return cases, sum(1 for c in cases if c[2] == "fail"), sum(1 for c in cases if c[2] == "skip")


def junit_count(args):
    mn = int(args[args.index("--min") + 1]) if "--min" in args else 1
    cases, bad, skip = summarize(junit_cases("build/test-results/test"))
    if not cases:
        return out(FAIL, "no unit test results (did the build run?)")
    ok = len(cases) >= mn and bad == 0 and skip == 0
    return out(PASS if ok else FAIL, f"{len(cases)} cases, {bad} failed, {skip} skipped (min {mn})")


def junit_directory():
    token = os.environ.get('UNBOUND_CLIPBOARD_BUILD')
    if token is None:
        return Path(ROOT)/'build/test-results/test'
    from clipboard import units
    reports = Path(os.environ['UNBOUND_GAMETEST_REPORTS']).resolve(strict=True)
    units.require(reports.parent, token)
    return reports.parent/'units/xml'


def junit_passed(args):
    code = PASS
    # A display suite such as DebugCoordinateTextTest cannot prove CoordinateTextTest ran.
    results = list(junit_cases(junit_directory()))
    for name in args:
        cases = [c for c in results if c[0] == name or c[0].rsplit(".", 1)[-1] == name]
        if not cases:
            return out(TODO, f"test class {name} not present")
        if any(c[2] != "pass" for c in cases):
            code = FAIL
    return out(code, f"{', '.join(args)}")


def junit_methods(args):
    """Require tests together in one Gradle report. Bare names denote zero-argument methods."""
    if len(args) < 2:
        return out(FAIL, "expected a fully qualified class and required test methods")
    suite, *methods = args
    path = junit_directory() / f"TEST-{suite}.xml"
    try:
        report = ET.parse(path).getroot()
    except FileNotFoundError:
        return out(TODO, f"missing {path.name}")
    except (ET.ParseError, OSError) as error:
        return out(FAIL, f"cannot read {path.name}: {error}")
    cases = report.findall("testcase")
    if (report.tag != "testsuite" or report.get("name") != suite
            or report.get("tests") != str(len(cases)) or len(report.findall(".//testcase")) != len(cases)
            or any(report.get(key) != "0" or report.find(".//" + tag) is not None
                   for key, tag in (("failures", "failure"), ("errors", "error"), ("skipped", "skipped")))):
        return out(FAIL, f"incomplete or unsuccessful suite in {path.name}")
    names = {case.get("name") for case in cases}
    if (len(names) != len(cases) or not all(names)
            or any(case.get("classname") != suite for case in cases)):
        return out(FAIL, f"wrong class, missing name or duplicate case in {path.name}")
    missing = [name for name in methods if (name if name.endswith(")") else name + "()") not in names]
    if missing:
        return out(TODO, f"{suite} missing {', '.join(missing)}")
    return out(PASS, f"{suite} passed all {len(methods)} required methods")


def junit_classes(args):
    pkg = args[args.index("--pkg") + 1]
    mn = int(args[args.index("--min") + 1])
    cases = [c for c in junit_cases("build/test-results/test") if f".{pkg}." in c[0]]
    classes = {c[0] for c in cases}
    if not classes:
        return out(TODO, f"no test classes in package {pkg}")
    bad = [c for c in cases if c[2] != "pass"]
    mc = int(args[args.index("--min-cases") + 1]) if "--min-cases" in args else 0
    ok = len(classes) >= mn and len(cases) >= mc and not bad
    return out(PASS if ok else FAIL,
               f"{len(classes)} classes (min {mn}), {len(cases)} cases (min {mc}) in {pkg}, {len(bad)} not passing")


def gametest_run_failed():
    """Invocation-scoped status; a different run's global rc/report is never evidence."""
    return os.environ.get("UNBOUND_GAMETEST_RUN_STATUS") not in (None, "PASS")


def gametest_count(args):
    if gametest_run_failed():
        return out(FAIL, "this runGametest invocation failed (see its GAMETEST_RUN.log)")
    reports = os.environ.get("UNBOUND_GAMETEST_REPORTS")
    if not reports:
        return out(FAIL, "no explicit GameTest archive; run gate.py or set UNBOUND_GAMETEST_REPORTS")
    mn = int(args[args.index("--min") + 1]) if "--min" in args else 1
    cases, bad, skip = summarize(junit_cases(reports))
    if not cases:
        return out(FAIL, f"no executed GameTests in archive {reports}")
    ok = len(cases) >= mn and bad == 0 and skip == 0
    return out(PASS if ok else FAIL, f"{len(cases)} GameTests, {bad} failed (min {mn})")


def gametest_passed(args):
    import checkerboard_replay
    import coordinate_receipts
    import extension_replay
    if gametest_run_failed():
        return out(FAIL, "this runGametest invocation failed (see its GAMETEST_RUN.log)")
    reports = os.environ.get("UNBOUND_GAMETEST_REPORTS")
    if not reports:
        return out(FAIL, "no explicit GameTest archive; run gate.py or set UNBOUND_GAMETEST_REPORTS")
    cases = list(junit_cases(reports))
    code, missing = PASS, []
    for name in args:
        # The GameTest report lowercases names as "<class>.<method>"; match the method exactly, ignoring case.
        want = name.lower()
        match = [c for c in cases if c[1].lower() == want or c[1].lower().endswith("." + want)]
        if not match:
            missing.append(name)
        elif any(c[2] != "pass" for c in match):
            code = FAIL
        elif (want in (coordinate_receipts.SIGNED.lower(), extension_replay.METHOD.lower())
              or want in checkerboard_replay.FIXTURES):
            try:
                if want == coordinate_receipts.SIGNED.lower():
                    coordinate_receipts.require_signed(Path(reports))
                elif want == extension_replay.METHOD.lower():
                    extension_replay.require(Path(reports))
                else:
                    checkerboard_replay.require(Path(reports), want)
            except (OSError, ValueError, KeyError, TypeError, EOFError, zlib.error, ET.ParseError) as error:
                return out(FAIL, f"invalid {name} restart evidence: {error}")
    if missing and code == PASS:
        return out(TODO, f"GameTests not present: {missing}")
    return out(code, f"{', '.join(args)}" + (f" (absent: {missing})" if missing else ""))


def nether_inventory(_):
    import extension_inventory
    reports = os.environ.get("UNBOUND_GAMETEST_REPORTS")
    if not reports or gametest_run_failed():
        return out(FAIL, "no successful GameTest archive for the translated Nether pair")
    try:
        verify = ET.parse(os.path.join(reports, 'GAMETEST_JUNIT.xml'))
        cases = [case for case in verify.iter('testcase')
                 if case.get('name', '').lower().split('.')[-1] == 'genuppernetherfull']
        if len(cases) != 1 or any(cases[0].find(tag) is not None for tag in ('failure', 'error', 'skipped')):
            return out(FAIL, 'missing or unsuccessful genUpperNetherFull in verification lifetime')
        with open(os.path.join(reports, extension_inventory.NETHER_FILE), encoding='utf-8') as source:
            extension_inventory.verify_nether_pair(json.load(source))
    except (OSError, ValueError, KeyError, TypeError, ET.ParseError) as error:
        return out(FAIL, f"invalid translated Nether inventory: {error}")
    return out(PASS, "both translated Nether plans match all 91 vanilla assignments and each other")


# ---------------------------------------------------------------- later phases
BANNED = ["DragonFightAddresses", "EndCrystalAddresses", "MeleeTargetPosition", "NativeArrowBaseReadProjection",
          "NativeExactWorldWorkLayout", "NativeLightAddresses", "NativeChunkSkyLightLayout", "ClientCloudCoordinates",
          "ClientRingCoordinates", "HudChunkSample", "PoiDestinationCoordinates"]


def banned_files(_):
    hits = [b for b in BANNED if os.path.exists(os.path.join(SPATIAL, b + ".java"))]
    if not os.path.isdir(SPATIAL):
        return out(TODO, "spatial/ not imported yet (Phase 1)")
    return out(FAIL if hits else PASS, f"banned files present: {hits}" if hits else "no Tier-D files in spatial/")


def spatial_pure(_):
    if not os.path.isdir(SPATIAL):
        return out(TODO, "spatial/ not imported yet (Phase 1)")
    bad = []
    for f in glob.glob(os.path.join(SPATIAL, "**/*.java"), recursive=True):
        for i, line in enumerate(open(f, encoding="utf-8"), 1):
            m = re.match(r"\s*import\s+(?:static\s+)?([\w.]+)", line)
            if m and not m.group(1).startswith("java.") and not m.group(1).startswith("dev.kyoki.unbound.spatial."):
                bad.append(f"{os.path.relpath(f, ROOT)}:{i} {m.group(1)}")
    return out(FAIL if bad else PASS, f"impure imports: {bad[:8]}" if bad else "spatial imports only java.* and itself")


def pager_isolation(_):
    pager = os.path.join(ROOT, "src/main/java/dev/kyoki/unbound/pager")
    if not os.path.isdir(pager):
        return out(TODO, "pager/ not created yet (Phase 2)")
    pat = re.compile(r"RegionFile|\.mca|RegionBasedStorage|StorageIo")
    bad = []
    for f in glob.glob(os.path.join(ROOT, "src/main/java/**/*.java"), recursive=True):
        if f.startswith(pager):
            continue
        for i, line in enumerate(open(f, encoding="utf-8"), 1):
            if pat.search(line) and "UNBOUND-ALLOW:" not in line:
                bad.append(f"{os.path.relpath(f, ROOT)}:{i}")
    return out(FAIL if bad else PASS, f"region access outside pager/: {bad[:8]}" if bad else "region access confined to pager/")


def decision_recorded(args):
    key = args[0]
    m = re.search(rf"^\|\s*{key}\s*\|.*$", read("DECISIONS.md"), re.M)
    if not m:
        return out(FAIL, f"{key} not found in DECISIONS.md")
    return out(PASS if "MEASURED" in m.group(0) else FAIL, f"{key} row {'has' if 'MEASURED' in m.group(0) else 'lacks'} a MEASURED value")


def human_gate(args):
    n = int(args[0])
    if record := pending_review(n):
        return out(FAIL, f"{record} awaits human acceptance")
    return out(PASS, f"phase {n} ACCEPTED")


def docs_present(_):
    return out(TODO, "user docs not written yet (Phase 8)")


def reproducible(_):
    return out(TODO, "reproducible-build check not implemented yet (Phase 8)")


COMMANDS = {
    "status-cap": status_cap, "jar-clean": jar_clean, "palette-refmap": palette_refmap, "density-remap": density_remap,
    "bigint-narrowing": bigint_narrowing, "docs-sync": docs_sync, "prior-gates": prior_gates,
    "no-disabled": no_disabled, "toolchain": toolchain, "junit-count": junit_count,
    "junit-passed": junit_passed, "junit-methods": junit_methods, "junit-classes": junit_classes,
    "gametest-count": gametest_count,
    "gametest-passed": gametest_passed, "nether-inventory": nether_inventory, "banned-files": banned_files, "spatial-pure": spatial_pure,
    "pager-isolation": pager_isolation, "decision-recorded": decision_recorded, "human-gate": human_gate,
    "docs-present": docs_present, "reproducible": reproducible,
}

if __name__ == "__main__":
    if len(sys.argv) < 2 or sys.argv[1] not in COMMANDS:
        print("usage: checks.py <" + "|".join(sorted(COMMANDS)) + "> [args]")
        sys.exit(2)
    sys.exit(COMMANDS[sys.argv[1]](sys.argv[2:]))
