#!/usr/bin/env python3
"""Prepare an offline diagnostic copy of a confirmed b2e0c53 packaged world on Linux."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import shutil
import stat
import sys
import tempfile

CREATOR = "11f76a2a32ab69621b67e3e76c0c8f9f16152aee6059dbd5e678aef33fed47b5"
OWNER = "unbound-storage-owner"
DENSITY = b"density_v1 packaged_v11\n"
STORES = {"unbound-slabs-v4", "unbound-sections-v2", "unbound-pager"}


def digest(path):
    checksum = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(65536), b""):
            checksum.update(block)
    return checksum.hexdigest()


def intent(source, key):
    if not re.fullmatch(r"[a-z0-9_.-]+:[a-z0-9_./-]+", key):
        raise ValueError(f"Invalid dimension key {key}")
    namespace, name = key.split(":")
    if any(part in ("", ".", "..") for part in (namespace, *name.split("/"))):
        raise ValueError(f"Ambiguous path for {key}")
    if key in ("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end"):
        raise ValueError(f"Special native save path requires separate verification for {key}")
    directory = source / "dimensions" / namespace / name
    marker = directory / OWNER
    if (directory / (OWNER + ".tmp")).exists():
        raise ValueError(f"Incomplete owner at {directory}")
    if sum((directory / store).is_dir() for store in STORES) != 1:
        raise ValueError(f"Expected exactly one UNBOUND layout at {directory}")
    prefix = (key + "\n").encode("ascii")
    if marker.exists():
        previous = marker.read_bytes()
        if not previous.startswith(prefix) or not previous.endswith(b"\n") or b"density_v1" in previous:
            raise ValueError(f"Conflicting or versioned owner at {directory}")
        policy = previous[len(prefix):]
        if policy and not policy.startswith((b"noise_v1 11 ", b"flat_v1 11 ")):
            raise ValueError(f"Unrecognized policy at {directory}")
    elif namespace == "unbound" and "dimensions/unbound" not in source.as_posix():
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


def copy_world(source, dest, jar, keys):
    if sys.platform != "linux":
        raise ValueError("Session lock verification currently requires Linux")
    import fcntl
    if not keys or len(keys) != len(set(keys)) or digest(jar) != CREATOR:
        raise ValueError("Supply distinct confirmed dimension keys and the exact packaged b2e0c53 JAR")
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
            if path.name in STORES or path.name in (OWNER, OWNER + ".tmp", "unbound-coordinate-identity",
                                                    "unbound-sections.json", "unbound-frame.json"):
                dimensions.add(path.parent.relative_to(source))
            if stat.S_ISREG(info.st_mode) and info.st_nlink == 1:
                total += info.st_size
            elif not stat.S_ISDIR(info.st_mode):
                raise ValueError(f"Linked or special file in source at {path}")
        if shutil.disk_usage(dest.parent).free < total + (4 << 30):
            raise ValueError("Insufficient disk space for a copy with 4 GiB left free")
        records = [intent(source, key) for key in keys]
        missing = dimensions - {relative.parent for relative, _ in records}
        if missing:
            raise ValueError(f"Unconfirmed UNBOUND storage in {sorted(map(str, missing))}")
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
