"""Compare two isolated OreSnapshot GameTest archives. Never counts as D34 timing evidence."""
import argparse
import hashlib
import json
from pathlib import Path
import xml.etree.ElementTree as ET

from extension_inventory import NETHER_FILE, verify_nether_pair
from minecraft_console import runtime_failure

WRITE = {"serverbootsandrunstests", "genregisteredextensionpatchfull"}
VERIFY = WRITE | {"genregisteredextensionorefull", "gendeepoverworldfull", "genuppernetherfull",
                  "genamplifiedupperfull", "gendefaultupperfull", "genendverticalvoidfull"}
PROFILES = {"overworld", "nether", "normal", "amplified", "end", "scattered"}
RECORDS = {"board-flora", "board-fungi", "board-mushrooms", "board-pillars", "board-vines",
           "ember-mushrooms", "embers", "fire", "glowstone", "patch", "springs"}


def check_log(log, zig):
    saved = log.find("ThreadedAnvilChunkStorage: All dimensions are saved")
    shutdown = log.find("Game test server shutting down")
    if runtime_failure(log) or not 0 < saved < shutdown:
        raise ValueError("Missing clean GameTest shutdown")
    options = log.splitlines()[0].split()
    if "-Dunbound.test.oreSnapshots=true" not in options:
        raise ValueError("Missing snapshot option")
    loaded = log.find("UNBOUND_ZIG_VEINS loaded ")
    batch = log.find("UNBOUND_ZIG_VEINS first batch on ")
    if zig and not 0 < loaded < batch < saved:
        raise ValueError("Zig must run before the server saves")
    if zig:
        library = log[loaded:].splitlines()[0].removeprefix("UNBOUND_ZIG_VEINS loaded ")
        flags = [arg for arg in options if arg.startswith("-Dunbound.zig.veins=")]
        if not Path(library).is_absolute() or flags != ["-Dunbound.zig.veins=" + library]:
            raise ValueError("Native library must match the launch option")
    if not zig and ("UNBOUND_ZIG_VEINS" in log or "-Dunbound.zig.veins=" in log):
        raise ValueError("Java control used the native library")
    return library if zig else None


def check_terrain(log, zig):
    first = log.find("UNBOUND_VERTICAL_FULL:")
    if first < 0 or (zig and not 0 <= log.find("UNBOUND_ZIG_VEINS first batch on ") < first):
        raise ValueError("No evidence of the selected engine before the first terrain result")


def check_cases(root, expected):
    cases = list(root.iter("testcase"))
    names = {case.get("name", "").split(".")[-1].lower() for case in cases}
    if names != expected or len(cases) != len(expected) or any(len(case) for case in cases):
        raise ValueError("Missing, duplicate, extra or unsuccessful test")


def patch(data):
    pid, _, records = data.partition(b"\n")
    if not pid.isdigit() or not all(b"\n" + marker in records for marker in (b"P ", b"O ")):
        raise ValueError("Missing patch writer or placement records")
    return records


def require_equal(left, right):
    changed = sorted(k for k in left.keys() | right.keys() if left.get(k) != right.get(k))
    if changed:
        raise ValueError("Different evidence: " + ", ".join(changed))


def read_arm(reports, zig):
    launch = reports.with_name(reports.name + "-launch")
    data = {}
    for phase, suffix, expected in (("write", "_WRITE", WRITE), ("verify", "", VERIFY)):
        check_cases(ET.parse(reports / f"GAMETEST_JUNIT{suffix}.xml").getroot(), expected)
        log = (launch / f"{phase}-console.log").read_text()
        library = check_log(log, zig)
        if phase == "write":
            writer_library = library
        else:
            if library != writer_library:
                raise ValueError("Native library changed across restart")
            check_terrain(log, zig)
        # Only the arm-local working directory and opt-in library may differ.
        options = [arg for arg in log.splitlines()[0].split() if not arg.startswith("-Dunbound.zig.veins=")]
        data[f"{phase}/options"] = " ".join(options).encode()
        command = json.loads((launch / f"{phase}-gameplay-command.json").read_text())
        if f"-Dunbound.test.phase={phase}" not in command:
            raise ValueError("Mismatched server lifetime")
        data[f"{phase}/command"] = json.dumps(command).replace(str(launch), "<launch>").encode()
        inputs = launch / f"{phase}-launch-inputs"
        argfiles = [Path(arg[1:]) for arg in command if arg.startswith("@")]
        if len(argfiles) != 1 or argfiles[0].parent != inputs or argfiles[0].suffix != ".args":
            raise ValueError("Missing isolated JVM argument file")
        for name in (argfiles[0].name, "launch.cfg", "log4j.xml", "remapClasspath.txt"):
            data[f"{phase}/{name}"] = (inputs / name).read_bytes().replace(bytes(launch), b"<launch>")

    snapshots = launch / "runtime" / "ore-snapshots"
    if {p.name for p in snapshots.iterdir()} != {f"{profile}.nbt" for profile in PROFILES}:
        raise ValueError("Missing or extra snapshot")
    for path in snapshots.iterdir():
        payload = path.read_bytes()
        if not payload.startswith(b"\x0a\0\0") or len(payload) < 16:
            raise ValueError(f"Invalid NBT header in {path}")
        data[path.name] = payload

    world = launch / "runtime" / "world"
    names = {f"extension-{name}.txt" for name in RECORDS} | {"extension-inventory.json", NETHER_FILE}
    if {p.name for p in world.glob("extension-*")} != names - {NETHER_FILE}:
        raise ValueError("Incomplete or unexpected extension records")
    for name in names:
        raw = (world / name).read_bytes()
        if not raw:
            raise ValueError(f"Empty record {name}")
        data[name] = patch(raw) if name == "extension-patch.txt" else raw
    if (reports / NETHER_FILE).read_bytes() != data[NETHER_FILE]:
        raise ValueError("Archived Nether inventory changed")
    verify_nether_pair(json.loads(data[NETHER_FILE]))
    return data


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("control", type=Path)
    parser.add_argument("trial", type=Path)
    args = parser.parse_args()
    if args.control.samefile(args.trial):
        raise ValueError("Independent report directories required")
    control = read_arm(args.control.resolve(), False)
    trial = read_arm(args.trial.resolve(), True)
    require_equal(control, trial)
    for name, data in sorted(control.items()):
        print(name, len(data), hashlib.sha256(data).hexdigest())
    print("PASS: five FULL snapshots, scattered positions and all extension records match")


if __name__ == "__main__":
    main()
