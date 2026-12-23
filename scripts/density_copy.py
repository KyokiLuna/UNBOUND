#!/usr/bin/env python3
"""Prepare an offline diagnostic copy from a confirmed packaged 5.7.8 or b2e0c53 world on Linux."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import stat
import sys
import tempfile

CREATOR = "11f76a2a32ab69621b67e3e76c0c8f9f16152aee6059dbd5e678aef33fed47b5"
PUBLISHED_578 = "eae9069bb1e3c5c698eb85c5b8c25ce01155c84b0163167c717f2c97c9ac21b4"
OWNER = "unbound-storage-owner"
IDENTITY = "unbound-coordinate-identity"
LAYOUT = "unbound-sections.json"
JOURNAL = "unbound-rebase-journal.json"
MARKERS = {OWNER, IDENTITY, LAYOUT, JOURNAL, "unbound-frame.json", "unbound-returns.json"}
PENDING = {JOURNAL} | {name + ".tmp" for name in MARKERS}
DENSITY = b"density_v1 packaged_v11\n"
STORES = {"unbound-slabs-v4", "unbound-sections-v2", "unbound-pager"}
# Match DimensionDirectory.storage, including temporary marker and store names.
RESERVED = MARKERS | STORES | {"region", "entities", "poi", "data", "unbound-frame-values",
                               "unbound-return-values", "unbound-gateway-links"}
RESERVED = RESERVED | {name + ".tmp" for name in RESERVED}


def digest(path):
    checksum = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(65536), b""):
            checksum.update(block)
    return checksum.hexdigest()


def distinct_fields(pairs):
    fields = dict(pairs)
    if len(fields) != len(pairs):
        raise ValueError("Duplicate storage layout field")
    return fields


def require_layout(directory):
    """Check SectionStorageFormat's original layout and identity before assigning provenance."""
    for kind in ("region", "entities", "poi"):
        for path in (directory / kind).rglob("*"):
            if path.name.endswith((".mca", ".mcc")):
                raise ValueError(f"Native region data in logical dimension at {path}")
    stores = [store for store in STORES if (directory / store).is_dir()]
    if len(stores) != 1:
        raise ValueError(f"Expected exactly one UNBOUND layout at {directory}")
    identity = directory / IDENTITY
    version = identity.read_bytes() if identity.exists() else b"1\n"
    marker = directory / LAYOUT
    if stores[0] == "unbound-pager":
        if version != b"1\n" or marker.exists():
            raise ValueError(f"Conflicting legacy layout at {directory}")
        return
    if not marker.is_file():
        raise ValueError(f"Missing section layout at {directory}")
    data = json.loads(marker.read_bytes(), object_pairs_hook=distinct_fields)
    if not isinstance(data, dict) or set(data) != {"format", "bottomY", "height"} or any(
            type(value) is not int for value in data.values()):
        raise ValueError(f"Invalid section layout at {directory}")
    expected = {2: ("unbound-sections-v2", b"1\n"), 3: ("unbound-sections-v2", b"2\n"),
                4: ("unbound-slabs-v4", b"2\n")}
    if expected.get(data["format"]) != (stores[0], version):
        raise ValueError(f"Storage identity or layout mismatch at {directory}")
    bottom, height = data["bottomY"], data["height"]
    if height <= 0 or bottom % 16 or height % 16 or bottom < -2032 or bottom + height > 2032:
        raise ValueError(f"Invalid physical storage window at {directory}")


def intent(source, key, creator):
    if not re.fullmatch(r"[a-z0-9_.-]+:[a-z0-9_./-]+", key):
        raise ValueError(f"Invalid dimension key {key}")
    namespace, name = key.split(":")
    if any(part in ("", ".", "..") for part in (namespace, *name.split("/"))):
        raise ValueError(f"Ambiguous path for {key}")
    if key in ("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end"):
        raise ValueError(f"Special native save path requires separate verification for {key}")
    directory = source / "dimensions" / namespace / name
    marker = directory / OWNER
    if creator == PUBLISHED_578 and (namespace != "unbound" or marker.exists()):
        raise ValueError(f"Storage ownership at {directory} is incompatible with the published 5.7.8 build")
    require_layout(directory)
    prefix = (key + "\n").encode("ascii")
    if marker.exists():
        previous = marker.read_bytes()
        if not previous.startswith(prefix) or not previous.endswith(b"\n"):
            raise ValueError(f"Conflicting or versioned owner at {directory}")
        policy = previous[len(prefix):]
        # Registry identifiers can themselves contain the word density_v1.
        if any(line.startswith(b"density_") for line in policy.splitlines()):
            raise ValueError(f"Already versioned density at {directory}")
        if policy and not policy.startswith((b"noise_v1 11 ", b"flat_v1 11 ")):
            raise ValueError(f"Unrecognized policy at {directory}")
    elif namespace == "unbound" and ("dimensions", "unbound") not in zip(source.parts, source.parts[1:]):
        previous = prefix
    else:
        raise ValueError(f"Missing owner for {key}")
    return marker.relative_to(source), previous + DENSITY


def write_owner(path, data):
    with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as stream:
        stream.write(data)
        stream.flush()
        os.fsync(stream.fileno())
    os.replace(stream.name, path)


def require_disjoint_storage(owners):
    # Paths are relative to the save. Only an actual ancestor dimension reserves
    # the next component, so siblings and gaps in a namespace remain independent.
    for child in owners:
        for part in (child, *child.parents):
            if part.parent in owners and part.name in RESERVED:
                raise ValueError(f"Dimension {child} overlaps storage at {part.parent}")


def copy_world(source, dest, jar, keys):
    if sys.platform != "linux":
        raise ValueError("Session lock verification currently requires Linux")
    import fcntl
    creator = digest(jar)
    if not keys or len(keys) != len(set(keys)) or creator not in (CREATOR, PUBLISHED_578):
        raise ValueError("Supply distinct confirmed dimension keys and the published 5.7.8 or packaged b2e0c53 JAR")
    if dest.is_symlink() or dest.exists():
        raise FileExistsError(dest)
    source, dest = source.resolve(strict=True), dest.resolve()
    if dest.is_relative_to(source) or not (source / "level.dat").is_file():
        raise ValueError("Expected a separate new destination and a complete source world")
    # Java FileChannel.tryLock holds a process-wide exclusive record lock. Never reopen
    # session.lock while copying because closing another descriptor can release our lock.
    with os.fdopen(os.open(source / "session.lock", os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK), "rb") as lock:
        if not stat.S_ISREG(os.fstat(lock.fileno()).st_mode):
            raise ValueError("Invalid session lock")
        fcntl.lockf(lock, fcntl.LOCK_SH | fcntl.LOCK_NB)
        total = 0
        dimensions = set()
        for path in source.rglob("*"):
            info = path.lstat()
            if path.name in PENDING:
                raise ValueError(f"Resolve interrupted storage on a separate recovery copy first at {path}")
            if path.name in STORES or path.name in MARKERS:
                dimensions.add(path.parent.relative_to(source))
            if stat.S_ISREG(info.st_mode) and info.st_nlink == 1:
                total += info.st_size
            elif not stat.S_ISDIR(info.st_mode):
                raise ValueError(f"Linked or special file in source at {path}")
        if shutil.disk_usage(dest.parent).free < total + (4 << 30):
            raise ValueError("Insufficient disk space for a copy with 4 GiB left free")
        records = [intent(source, key, creator) for key in keys]
        owners = {relative.parent for relative, _ in records}
        missing = dimensions - owners
        if missing:
            raise ValueError(f"Unconfirmed UNBOUND storage in {sorted(map(str, missing))}")
        require_disjoint_storage(owners)
        # Leave incomplete copies outside the world list until every owner is ready.
        metadata = ("level.dat_old", "level.dat")
        def skip(path, _):
            return (*metadata, "session.lock") if Path(path) == source else ()
        shutil.copytree(source, dest, ignore=skip)
        for relative, data in records:
            write_owner(dest / relative, data)
        for name in metadata:
            if (source / name).is_file():
                with tempfile.NamedTemporaryFile(dir=dest, delete=False) as stream:
                    with (source / name).open("rb") as saved:
                        shutil.copyfileobj(saved, stream)
                    stream.flush()
                    os.fsync(stream.fileno())
                os.replace(stream.name, dest / name)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("destination", type=Path)
    parser.add_argument("--creator-jar", type=Path, required=True)
    parser.add_argument("--confirmed-packaged-dimension", action="append", required=True,
                        help="Repeat for every logical dimension independently confirmed to use this packaged build")
    args = parser.parse_args()
    try:
        copy_world(args.source, args.destination, args.creator_jar, args.confirmed_packaged_dimension)
    except (OSError, ValueError) as error:
        parser.error(str(error))
    print(f"Diagnostic copy prepared at {args.destination}. Verify FULL terrain and edits before use.")
